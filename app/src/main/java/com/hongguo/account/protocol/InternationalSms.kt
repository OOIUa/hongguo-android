// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import java.security.SecureRandom
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

/** Non-mainland Passport requests only. See docs/ACCOUNT_INTEGRATION.md for the protocol reference. */
internal object InternationalSms {
    val BASE = "https://api5-normal-lq.fqnovel.com".toHttpUrl()
    private const val VERSION_CODE = "73532"
    private val formType = "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
    private val random = SecureRandom()
    private val deviceKeys = setOf(
        "ac", "aid", "app_name", "channel", "device_brand", "device_platform", "device_type",
        "dpi", "language", "os", "os_api", "os_version", "resolution", "ssmix", "cdid", "openudid",
    )

    /** A malformed status is inconclusive even in a success envelope. */
    fun status(reply: JSONObject, data: JSONObject): Int? {
        fun JSONObject.errorCode() = if (has("error_code")) str("error_code").toIntOrNull() else 0
        val nested = data.errorCode()
        return if (nested == 0) reply.errorCode() else nested
    }

    fun needsVerification(data: JSONObject): Boolean =
        data.str("captcha").isNotBlank() || (data.optJSONArray("verify_ways")?.length() ?: 0) > 0 ||
            (data.str("sms_code_key").isNotBlank() && data.str("encrypt_uid").isNotBlank())

    /** Only the form uses this grouping. The local part keeps its leading zero, if present. */
    internal fun wirePhone(formatted: String): String {
        val prefix = formatted.substringBefore(' ')
        val digits = formatted.substringAfter(' ')
        val width = PhoneLogin.internationalLength(prefix.drop(1)).last
        val groups = when (width) {
            10, 11 -> listOf(digits.take(3)) + digits.drop(3).chunked(4)
            else -> digits.chunked(if (width % 4 == 0) 4 else 3)
        }
        return prefix + groups.joinToString(" ")
    }

    private fun form(mobile: String, code: String?): ByteArray {
        val values = sortedMapOf(
            "account_sdk_source" to "app",
            "passport_support_flow" to "captcha,verify",
            "mix_mode" to "1",
            "mobile" to WebLogin.mix(wirePhone(mobile)),
        )
        if (code == null) {
            values["auto_read"] = "0"
            values["unbind_exist"] = "34"
            values["type"] = WebLogin.mix("24")
        } else {
            values["code"] = WebLogin.mix(code)
        }
        return Signer.encode(values).toByteArray()
    }

    fun request(url: HttpUrl, registered: DeviceRegister.Registered, mobile: String, code: String?, now: Long): Request {
        val body = form(mobile, code)
        val device = VendorConstants.device + registered.device
        val params = device.filterKeys { it in deviceKeys }.toSortedMap().apply {
            put("device_id", registered.deviceId)
            put("iid", registered.installId)
            put("version_code", VERSION_CODE)
            put("manifest_version_code", VERSION_CODE)
            put("update_version_code", VERSION_CODE)
            put("version_name", "7.3.5.32")
        }
        // Sign the sorted, form-encoded query exactly as sent. Ticket selection is entirely local.
        val encoded = Signer.encode(params).replace("*", "%2A").replace("%20", "+")
        val ts = (now / 1000).toInt()
        val signer = Signer(random = random::nextDouble)
        val ticket = (now..now + 255).firstOrNull { signer.branch("_rticket=$it&$encoded", body, ts) == 2 }
            ?: error("无法生成请求签名")
        val query = "_rticket=$ticket&$encoded"
        val trace = be32(now.toInt()).hex() + "10" + ByteArray(8).also(random::nextBytes).hex()
        val cookies = registered.cookies + ("install_id" to registered.installId)
        return Request.Builder()
            .url(url.newBuilder().encodedQuery(query).build())
            .post(body.toRequestBody(formType).oneShot())
            .header("User-Agent", "com.phoenix.read/$VERSION_CODE " + VendorConstants.videoUa(device).substringAfter(' '))
            .header("Accept", "application/json")
            .header("Cookie", normalizeAppDeviceCookie(cookies.entries.joinToString("; ") { "${it.key}=${it.value}" }))
            .header("X-XS-From-Web", "0")
            .header("Sdk-Version", "2")
            .header("Passport-Sdk-Version", "5051452")
            .header("X-SS-DP", "8662")
            .header("X-Tt-Store-Region", cookies["store-region"].orEmpty().ifBlank { "cn" })
            .header("X-Tt-Store-Region-Src", "did")
            .header("X-Vc-Bdturing-Sdk-Version", "4.0.3.cn")
            .header("Lc", "101")
            .header("X-Khronos", ts.toString())
            .header("X-SS-Req-Ticket", ticket.toString())
            .header("X-Argus", le32(ts).base64())
            .header("X-Ladon", be32(ts).base64())
            .header("X-Helios", signer.helios(ts))
            .header("X-Gorgon", gorgon(query, body, ts, random.nextInt(65536)))
            .header("X-SS-STUB", digest("MD5", body).hex().uppercase())
            .header("X-TT-Trace-Id", "00-$trace-${trace.take(16)}-01")
            .build()
    }

    /** This Passport variant uses standard RC4 swaps. The shared app signer uses a different permutation. */
    internal fun gorgon(query: String, body: ByteArray, ts: Int, nonce: Int): String {
        val bodyHash = if (body.isEmpty()) ByteArray(4) else digest("MD5", body).copyOf(4)
        val bytes = digest("MD5", query.toByteArray()).copyOf(4) + bodyHash + ByteArray(4) + le32(67503104) + be32(ts)
        val key = intArrayOf(0x4a, 0x40, 0x16, nonce ushr 8, 0x47, 0x6c, 1, nonce and 255)
        val state = IntArray(256) { it }
        var j = 0
        fun swap(i: Int, offset: Int) {
            j = (j + state[i] + offset) and 255
            val old = state[i]
            state[i] = state[j]
            state[j] = old
        }
        for (i in state.indices) swap(i, key[i % key.size])
        j = 0
        for (i in bytes.indices) {
            swap(i + 1, 0)
            val mask = state[(state[i + 1] + state[j]) and 255]
            bytes[i] = (bytes[i].u() xor mask).toByte()
        }
        for (i in bytes.indices) {
            val rotated = (bytes[i].u() shl 4) or (bytes[i].u() ushr 4)
            val next = bytes[(i + 1) % bytes.size].u()
            val reversed = Integer.reverse(rotated xor next) ushr 24
            bytes[i] = (reversed xor 20).inv().toByte()
        }
        return (byteArrayOf(0x84.toByte(), 4, nonce.toByte(), (nonce ushr 8).toByte(), 0x40, 1) + bytes).hex()
    }
}
