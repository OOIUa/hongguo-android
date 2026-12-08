// SPDX-License-Identifier: GPL-3.0-only
// Models adapted from tsukiyo-zero/hongguoTV 34c7930. AppPhoneLogin adapted from hongguoTV PhoneLogin.kt at f22bb3f
// (2026-11-03, TV 0.1.17–0.1.19), itself adapted from charlie901208/HGTV feat/phone-login.
package com.hongguo.account.protocol

import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

object PhoneLogin {
    /**
     * [canRetryCode]: the server definitely rejected this code, so the user may type a different one in the same session.
     * [needsWebsite]: the platform asks for a verification only the official page can show, such as a slider.
     */
    class Failure(message: String, val errorCode: Int? = null, val canRetryCode: Boolean = false,
                  val needsWebsite: Boolean = false) : Exception(message)
    data class Sent(val maskedMobile: String, val retrySeconds: Int)

    fun format(countryCode: String, number: String): String {
        val country = countryCode.trim().removePrefix("+")
        val digits = number.filterNot { it.isWhitespace() || it == '-' }
        require(country.matches(Regex("[0-9]{1,4}")) && digits.matches(Regex("[0-9]{5,15}"))) { "请输入有效手机号" }
        return "+$country $digits"
    }

    fun parse(raw: String): String {
        val value = raw.trim().replace(Regex("[()\\-]"), "")
        if (value.startsWith("+")) {
            val parts = value.split(Regex("\\s+"), limit = 2)
            require(parts.size == 2) { "国际手机号请使用 +区号 手机号 格式" }
            return format(parts[0], parts[1])
        }
        val number = value.filterNot(Char::isWhitespace)
        require(number.matches(Regex("1[3-9][0-9]{9}"))) { "请输入有效手机号" }
        return format("86", number)
    }

    fun mask(formatted: String): String {
        val parts = formatted.trim().split(Regex("\\s+"), limit = 2)
        val country = if (parts.size == 2 && parts[0].startsWith("+")) parts[0] else "+86"
        val digits = parts.last()
        val body = when {
            digits.length >= 7 -> digits.take(3) + "****" + digits.takeLast(4)
            digits.length >= 5 -> digits.take(2) + "****" + digits.takeLast(2)
            else -> return "你的手机"
        }
        return if (country == "+86") body else "$country $body"
    }
}

/**
 * SMS login over the official App's passport channel; the website channel now demands a slider before sending.
 * One instance is one login attempt. A slider request stops the attempt with [PhoneLogin.Failure.needsWebsite].
 *
 * The device registered for this installation is used for both passport requests and for the
 * session obtained by verifying the code. Every code is sent at most once to the SMS login route.
 */
internal class AppPhoneLogin(http: OkHttpClient, private val registeredDevice: DeviceRegister.Registered,
    private val base: HttpUrl = PASSPORT.toHttpUrl(),
    private val clock: () -> Long = System::currentTimeMillis) {
    private val transport = ProtocolTransport(http)
    private val submittedCodes = mutableSetOf<String>()
    private var mobile = ""
    private var ticket = ""
    private var sent = false
    private var nextSmsAt = 0L
    @Volatile private var cancelled = false

    fun cancel() {
        cancelled = true
        transport.cancelAll()
    }

    fun send(number: String): PhoneLogin.Sent {
        check(clock() >= nextSmsAt) { "请等待短信冷却后再试" }
        val formatted = PhoneLogin.parse(number)
        mobile = formatted.removePrefix("+86 ")
        sent = false
        ticket = ""
        submittedCodes.clear()
        val reply = call("/passport/mobile/send_code/v1/", mapOf("mobile" to mobile, "type" to LOGIN_CODE_TYPE), form = false).body
        val data = reply.optJSONObject("data") ?: JSONObject()
        if (!accepted(reply, data)) throw failure(data)
        ticket = data.str("mobile_ticket")
        val retry = data.optInt("retry_time", 60).coerceIn(1, 3600)
        nextSmsAt = clock() + retry * 1000L
        sent = true
        return PhoneLogin.Sent(PhoneLogin.mask(formatted), retry)
    }

    fun verify(code: String): AccountCredentials {
        check(sent) { "请先重新获取验证码" }
        require(code.matches(Regex("[0-9]{4,8}"))) { "请输入 4—8 位验证码" }
        if (!submittedCodes.add(code)) throw PhoneLogin.Failure("这个验证码已提交过，请输入新的验证码", canRetryCode = true)
        sent = false
        val reply = call("/passport/mobile/sms_login/",
            mapOf("mobile" to mobile, "code" to code, "type" to LOGIN_CODE_TYPE, "mobile_ticket" to ticket), form = true)
        val data = reply.body.optJSONObject("data") ?: JSONObject()
        if (!accepted(reply.body, data)) {
            val failure = failure(data)
            if (failure.canRetryCode) {
                data.str("mobile_ticket").takeIf { it.isNotBlank() }?.let { ticket = it }
                sent = true
            }
            throw failure
        }
        if (reply.cookies["sessionid"].isNullOrBlank() && reply.cookies["sessionid_ss"].isNullOrBlank()) {
            throw PhoneLogin.Failure("登录没有成功，平台没有下发登录态")
        }
        val session = reply.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        val deviceCookie = registeredDevice.cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }
        return AccountCredentials(session, registeredDevice.deviceId, registeredDevice.installId, registeredDevice.device,
            normalizeAppDeviceCookie(deviceCookie), AccountCredentialSource.APP)
    }

    private fun accepted(reply: JSONObject, data: JSONObject) = reply.str("message") == "success" &&
        data.optInt("error_code") == 0 && !data.has(VERIFY_FIELD) && data.str("captcha").isBlank()

    /** Raw provider text is never shown. */
    private fun failure(data: JSONObject): PhoneLogin.Failure {
        val code = data.optInt("error_code", -1)
        val verification = data.has(VERIFY_FIELD)
        val captcha = data.str("captcha").isNotBlank()
        val needsWebsite = verification || captcha || code == 1105
        val message = if (verification) "红果要求完成滑块验证，本次登录未完成"
            else if (captcha) "红果要求额外验证，本次登录未完成"
            else when (code) {
                1102, 1202 -> "验证码有误，请检查后重新输入"
                1, 1103, 1104 -> "验证码已失效，请重新获取后再试"
                1105 -> "红果要求额外验证，本次登录未完成"
                1106, 1107 -> "请求过于频繁，请稍后再试"
                1203 -> "错误次数过多或验证码已过期，请重新获取验证码"
                else -> "手机号登录失败，请稍后重试"
            }
        return PhoneLogin.Failure("$message（错误码 $code）", code, !needsWebsite && (code == 1102 || code == 1202), needsWebsite)
    }

    private class Reply(val body: JSONObject, val cookies: Map<String, String>)

    private fun call(path: String, params: Map<String, String>, form: Boolean): Reply {
        val device = LinkedHashMap(VendorConstants.device).apply {
            putAll(registeredDevice.device)
            put("device_id", registeredDevice.deviceId)
            put("iid", registeredDevice.installId)
            for (key in listOf("version_code", "manifest_version_code", "update_version_code", "pv_player")) put(key, "73932")
            put("version_name", "7.3.9.32")
        }
        val passport = mapOf("aid" to "8662", "app_name" to "novelread", "device_platform" to "android") + params.filterValues { it.isNotBlank() }
        val payload = if (form) Signer.encode(passport).toByteArray() else null
        // The official App identifies the device outside the query; sending these two here is judged an abnormal device.
        val query = VendorConstants.queryDevice(device).filterKeys { it != "device_id" && it != "iid" }
        val signed = Signer(device = device).sign(base.resolve(path)!!.toString(), if (form) query else query + passport, payload)
        val request = Request.Builder().url(signed.url)
        signed.headers.forEach { (key, value) -> request.header(key, value) }
        // The passport continues with this session's mobile_ticket and registered device.
        if (payload != null) request.post(payload.toRequestBody("application/x-www-form-urlencoded".toMediaType()).oneShot())
        return transport.execute(request.build(), beforeExecute = {
            if (cancelled || Thread.currentThread().isInterrupted) throw CancellationException()
        }) { response ->
            val cookies = linkedMapOf<String, String>()
            response.headers("Set-Cookie").forEach { line ->
                val pair = line.substringBefore(';')
                val name = pair.substringBefore('=').trim()
                val value = pair.substringAfter('=', "").trim()
                if (name in SESSION_COOKIES && value.isNotEmpty()) cookies[name] = value
            }
            Reply(parseObject(cloudResponse(response)), cookies)
        }
    }

    companion object {
        /** The official App's passport host; `is.snssdk.com` answers SMS login with 2046. */
        private const val PASSPORT = "https://security.snssdk.com"
        private const val LOGIN_CODE_TYPE = "24"
        private const val VERIFY_FIELD = "verify_center_decision_conf"
        private val SESSION_COOKIES = setOf("sessionid", "sessionid_ss")
    }
}
