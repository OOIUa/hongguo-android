// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.comments

import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.ProtocolTransport
import com.hongguo.account.protocol.appRequestCookie
import com.hongguo.account.protocol.cloudResponse
import com.hongguo.account.protocol.oneShot
import com.hongguo.account.protocol.parseObject
import com.hongguo.account.protocol.validIdentifier
import com.hongguo.api.core.PlayerSign
import com.hongguo.api.playback.AndroidPlaybackProfile
import com.hongguo.api.playback.Signer
import com.hongguo.api.service.PlaybackDevice
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

internal class EpisodeCommentClient(
    http: OkHttpClient,
    private val anonymousIdentity: () -> PlaybackDevice.Identity? = PlaybackDevice::recommendation,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val transport = ProtocolTransport(http)
    private val signer = Signer(mobileV5 = true)

    fun cancelAll() = transport.cancelAll()

    fun page(seriesId: String, episodeId: String, cursor: String?, credentials: AccountCredentials?,
             checkSession: () -> Unit): EpisodeCommentPage {
        val body = EpisodeCommentProtocol.listBody(seriesId, episodeId, cursor)
        val root = execute(EpisodeCommentProtocol.listPath(episodeId), body, credentials, checkSession)
        return EpisodeCommentProtocol.page(root, seriesId, episodeId, cursor)
    }

    fun send(seriesId: String, episodeId: String, text: String, credentials: AccountCredentials,
             checkSession: () -> Unit): EpisodeComment? {
        val body = EpisodeCommentProtocol.sendBody(seriesId, episodeId, text)
        val root = execute(EpisodeCommentProtocol.SEND_PATH, body, credentials, checkSession)
        return EpisodeCommentProtocol.postedComment(root, seriesId, episodeId)
    }

    private fun execute(path: String, body: ByteArray, credentials: AccountCredentials?, checkSession: () -> Unit): JSONObject {
        val device: PlaybackDevice.Identity = if (credentials != null) {
            val savedModel = credentials.device["device_type"]?.takeIf { it.isNotBlank() }
            val hardware = if (savedModel != null) {
                val brand = credentials.device["device_brand"]?.takeIf { it.isNotBlank() } ?: AndroidPlaybackProfile.BRAND
                val manufacturer = credentials.device["device_manufacturer"]?.takeIf { it.isNotBlank() }
                    ?: if (brand == "Redmi") "Xiaomi" else brand
                AndroidPlaybackProfile.Hardware(savedModel, brand, manufacturer)
            } else {
                AndroidPlaybackProfile.DEFAULT_HARDWARE
            }
            PlaybackDevice.Identity(credentials.deviceId, credentials.installId, credentials.device["cdid"].orEmpty(),
                appRequestCookie(credentials), credentials.device["klink_egdi"], hardware)
        } else {
            anonymousIdentity() ?: throw AccountProtocolException("暂时无法连接匿名评论服务，请稍后重试。")
        }
        if (!validIdentifier(device.deviceId) || !validIdentifier(device.iid)) {
            throw AccountProtocolException("评论服务的设备资料无效，请稍后重试。")
        }
        checkSession()
        val request = signedRequest(path, body, device)

        val sending = path == EpisodeCommentProtocol.SEND_PATH
        // Do not replay a send after a lost or malformed reply: the server may have accepted it already.
        return try {
            transport.execute(request, beforeExecute = checkSession) { response ->
                if (response.code != 200) {
                    throw AccountProtocolException("评论服务暂时不可用（HTTP ${response.code}）。", response.code,
                        businessRefusal = response.code in setOf(400, 401, 403, 404, 429))
                }
                parseObject(cloudResponse(response))
            }
        } catch (error: AccountProtocolException) {
            if (sending && !error.businessRefusal) throw EpisodeCommentSendUnconfirmedException()
            throw error
        }
    }

    private fun signedRequest(path: String, body: ByteArray, device: PlaybackDevice.Identity): Request {
        val hardware = device.hardware ?: AndroidPlaybackProfile.DEFAULT_HARDWARE
        val profile = AndroidPlaybackProfile.query(hardware).apply {
            put("device_id", device.deviceId)
            put("iid", device.iid)
            if (device.cdid.isNotEmpty()) put("cdid", device.cdid)
            if (device.egdi.isNotEmpty()) put("klink_egdi", device.egdi)
        }
        val clock = now()
        val host = EpisodeCommentProtocol.HOST
        val signed = signer.signPlayback("https://$host$path", profile.toSortedMap(), body, clock)
        val url = signed.url.toHttpUrl()
        check(url.scheme == "https" && url.host == host && url.port == 443 && url.encodedPath == path &&
            url.username.isEmpty() && url.password.isEmpty()) { "评论请求地址无效。" }
        val query = checkNotNull(url.encodedQuery) { "评论请求参数无效。" }
        val headers = PlayerSign.headers(query, body, clock, device.deviceId)
        headers.putAll(signed.headers)
        headers["x-ss-req-ticket"] = checkNotNull(url.queryParameter("_rticket")) { "评论请求时间戳无效。" }

        return Request.Builder().url(url)
            .post(body.toRequestBody("application/json; charset=utf-8".toMediaType()).oneShot())
            .apply {
                headers.forEach { (name, value) -> header(name, value) }
                header("User-Agent", hardware.userAgent())
                header("Accept", "application/json")
                header("Comment-Source", "4")
                header("Server-Channel", "18")
                header("Sdk-Version", "2")
                header("x-xs-from-web", "0")
                if (device.cookie.isNotEmpty()) header("Cookie", device.cookie)
            }.build()
    }
}
