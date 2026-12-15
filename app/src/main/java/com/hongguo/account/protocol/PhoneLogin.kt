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

    // Length of the local part, excluding the country code. A user-entered leading zero counts.
    internal val internationalLengths = mapOf(
        "852" to 8..8, "853" to 8..8, "886" to 9..10,
        "1" to 10..10, "81" to 9..11, "82" to 8..11, "65" to 8..8, "60" to 9..10,
        "62" to 10..13, "95" to 9..10, "63" to 7..10, "84" to 9..10, "855" to 8..9,
        "971" to 9..9, "44" to 9..11, "61" to 9..10, "49" to 10..12,
    )

    internal fun internationalLength(countryCode: String): IntRange =
        internationalLengths[countryCode] ?: 5..(15 - countryCode.length)

    fun format(countryCode: String, number: String): String {
        val country = countryCode.trim().removePrefix("+")
        val digits = number.filterNot { it.isWhitespace() || it == '-' }
        require(country.matches(Regex("[1-9][0-9]{0,3}"))) { "请输入有效区号" }
        if (country == "86") {
            require(digits.matches(Regex("1[3-9][0-9]{9}"))) { "请输入有效手机号" }
        } else {
            require(digits.length in internationalLength(country) && digits.all { it in '0'..'9' }) { "请输入有效手机号" }
        }
        return "+$country $digits"
    }

    fun parse(raw: String): String {
        val value = raw.trim().replace(Regex("[()\\-]"), "")
        if (value.startsWith("+")) {
            val parts = value.split(Regex("\\s+"), limit = 2)
            require(parts.size == 2) { "国际手机号请使用 +区号 手机号 格式" }
            return format(parts[0], parts[1])
        }
        return format("86", value)
    }

    fun mask(formatted: String): String {
        val parts = formatted.trim().split(Regex("\\s+"), limit = 2)
        val country = if (parts.size == 2 && parts[0].startsWith("+")) parts[0] else "+86"
        val digits = parts.last()
        val body = when {
            digits.length >= 8 -> digits.take(3) + "****" + digits.takeLast(4)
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
    private val base: HttpUrl? = null,
    private val clock: () -> Long = System::currentTimeMillis) {
    private val transport = ProtocolTransport(http)
    private val submittedCodes = mutableSetOf<String>()
    private var mobile = ""
    private val international get() = mobile.startsWith('+')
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
        val reply = call().body
        val data = reply.optJSONObject("data") ?: JSONObject()
        failure(reply, data, sending = true)?.let { throw it }
        if (!international) ticket = data.str("mobile_ticket")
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
        val reply = call(code)
        val data = reply.body.optJSONObject("data") ?: JSONObject()
        failure(reply.body, data, sending = false)?.let { failure ->
            if (failure.canRetryCode) {
                if (!international) data.str("mobile_ticket").takeIf { it.isNotBlank() }?.let { ticket = it }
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

    /** Raw provider text is never shown. */
    private fun failure(reply: JSONObject, data: JSONObject, sending: Boolean): PhoneLogin.Failure? {
        val status = if (international) InternationalSms.status(reply, data) else data.optInt("error_code")
        val verification = data.has(VERIFY_FIELD) || (international && reply.has(VERIFY_FIELD))
        val captcha = data.str("captcha").isNotBlank() ||
            (international && (InternationalSms.needsVerification(data) || InternationalSms.needsVerification(reply)))
        if (reply.str("message") == "success" && status == 0 && !verification && !captcha &&
            (!international || reply.optJSONObject("data") != null)) return null
        val code = if (international) status?.takeUnless { it == 0 } else data.optInt("error_code", -1)
        val needsWebsite = verification || captcha || code == 1105
        val message = if (verification) "红果要求完成滑块验证，本次登录未完成"
            else if (captcha) "红果要求额外验证，本次登录未完成"
            else when (code) {
                1102, 1202 -> "验证码有误，请检查后重新输入"
                1, 1103, 1104 -> "验证码已失效，请重新获取后再试"
                1105 -> "红果要求额外验证，本次登录未完成"
                1106, 1107 -> "请求过于频繁，请稍后再试"
                1203 -> "错误次数过多或验证码已过期，请重新获取验证码"
                else -> if (international && sending) "获取验证码失败" else "手机号登录失败，请稍后重试"
            }
        val detail = if (code == null) message else "$message（错误码 $code）"
        return PhoneLogin.Failure(detail, code, !needsWebsite && (code == 1102 || code == 1202), needsWebsite)
    }

    private class Reply(val body: JSONObject, val cookies: Map<String, String>)

    private fun mainlandRequest(path: String, code: String?): Request {
        val form = code != null
        val params = if (code == null) mapOf("mobile" to mobile, "type" to LOGIN_CODE_TYPE)
            else mapOf("mobile" to mobile, "code" to code, "type" to LOGIN_CODE_TYPE, "mobile_ticket" to ticket)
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
        val url = (base ?: PASSPORT.toHttpUrl()).resolve(path)!!
        val signed = Signer(device = device).sign(url.toString(), if (form) query else query + passport, payload)
        val request = Request.Builder().url(signed.url)
        signed.headers.forEach { (key, value) -> request.header(key, value) }
        // The passport continues with this session's mobile_ticket and registered device.
        if (payload != null) request.post(payload.toRequestBody("application/x-www-form-urlencoded".toMediaType()).oneShot())
        return request.build()
    }

    private fun call(code: String? = null): Reply {
        val path = if (code == null) "/passport/mobile/send_code/v1/" else "/passport/mobile/sms_login/"
        val request = if (international) {
            InternationalSms.request((base ?: InternationalSms.BASE).resolve(path)!!, registeredDevice, mobile, code, clock())
        } else mainlandRequest(path, code)
        return transport.execute(request, beforeExecute = {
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
