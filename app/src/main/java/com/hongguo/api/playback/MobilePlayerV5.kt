// SPDX-License-Identifier: GPL-3.0-only
// Model contract from N3urda/hongguoTV 6672b55, including issue 61 device_level=1.
package com.hongguo.api.playback

import com.hongguo.api.core.PlayerSign
import java.io.ByteArrayOutputStream
import java.net.URI
import java.util.zip.GZIPOutputStream
import org.json.JSONArray
import org.json.JSONObject

object MobilePlayerV5 {
    private const val MULTI_BASE = "https://api5-normal-sinfonlinea.fqnovel.com/novel/player/multi_video_model/"
    const val ENDPOINT = MULTI_BASE + "player/v1/"
    const val LEGACY_ENDPOINT = MULTI_BASE + "v1/"
    const val PRELOAD_ENDPOINT = "https://reading.snssdk.com/novel/player/multi_video_model/preload/v1"
    const val PRELOAD_CONTENT_TYPE = "1004"
    const val ALBUM_CHILD_TYPE = 1001
    enum class AlbumRoute { PRELOAD, PLAYER, SINGLE }
    const val SINGLE_TAB_ENDPOINT =
        "https://api5-normal-sinfonlinea.fqnovel.com/reading/bookapi/video_tab/video_model/v1/"

    const val SINGLE_ENDPOINT = "https://api5-normal-sinfonlinea.fqnovel.com/novel/player/video_model/v1/"

    /** video_tab 属于 player 签名族，走 v5 无正文 GET。 */
    const val TAB_ENDPOINT =
        "https://api5-normal-sinfonlineb.fqnovel.com/reading/bookapi/video_tab/multi_video_model/v1/"

    private val signer = Signer(mobileV5 = true)
    data class Request(val url: String, val headers: Map<String, String>, val body: ByteArray)

    /** 无正文 GET 请求（video_tab），调用方自行以 GET 发送。 */
    data class TabRequest(val url: String, val headers: Map<String, String>)

    /**
     * 官方播放 query 的完整设备上下文（2026-11-24 对齐 lvguo-tv 的可用形态）。
     *
     * 此前只发 21 个参数，缺 resolution / dpi / os_api / rom_version / host_abi /
     * dragon_device_type / compliance_status / player_so_load 等分量。签名本身合法，
     * 但上游把这些当作「设备画像不完整」，同样回 200 + 0 字节。这里按官方顺序补齐；
     * 注册下发 klink_egdi 时附带（空值不写，避免污染签名串）。
     */
    private fun deviceQuery(
        deviceId: String,
        iid: String,
        cdid: String,
        egdi: String?,
        hardware: AndroidPlaybackProfile.Hardware,
    ): LinkedHashMap<String, String> {
        val values = linkedMapOf<String, String>()
        for ((key, value) in AndroidPlaybackProfile.query(hardware)) {
            if (key == "channel") values["cdid"] = cdid
            values[key] = value
        }
        values["iid"] = iid
        values["device_id"] = deviceId
        if (!egdi.isNullOrEmpty()) values["klink_egdi"] = egdi
        return values
    }

    /** Core 1.1.9 的单集 GET 使用布尔文本，兼容接口继续使用 0/1。 */
    @JvmStatic @JvmOverloads
    fun requestVideoTab(
        id: String,
        deviceId: String,
        iid: String,
        cdid: String,
        now: Long,
        egdi: String? = null,
        single: Boolean = false,
        hardware: AndroidPlaybackProfile.Hardware = AndroidPlaybackProfile.DEFAULT_HARDWARE,
    ): TabRequest {
        require(listOf(id, deviceId, iid).all { it.matches(Regex("[0-9]{1,30}")) })
        val values = deviceQuery(deviceId, iid, cdid, egdi, hardware)
        values.putAll(
            linkedMapOf(
                "video_id" to id, "video_id_type" to "0", "device_level" to "1",
                "need_all_video_definition" to if (single) "true" else "1",
                "need_mp4_align" to if (single) "false" else "0",
                "use_os_player" to if (single) "false" else "0", "video_platform" to "1024",
                "source" to "0", "from_video_id" to "",
            )
        )
        val signed = signer.signPlaybackGet(if (single) SINGLE_TAB_ENDPOINT else TAB_ENDPOINT, values, now)
        return TabRequest(
            signed.url,
            signed.headers + mapOf("User-Agent" to hardware.userAgent(), "Accept" to "application/json"),
        )
    }

    private fun batchPayload(id: String, contentType: String, deviceLevel: Int): JSONObject {
        val options = JSONObject()
            .put("detail_page_version", 0)
            .put("device_level", deviceLevel)
            .put("disable_digg_stat", false)
            .put("disable_video_relate_book", false)
            .put("need_all_video_definition", true)
            .put("need_mp4_align", false)
            .put("use_os_player", false)
            .put("use_server_dns", false)
            .put("video_platform", 1024)
        return JSONObject().put("biz_param", options)
            .put("mixed_video_id_map", JSONObject().put(contentType, JSONArray().put(id)))
    }

    /** 请求体参考 jackotom/hongguo-drama v9.9.2 preloadRequest。仅查询当前分集，沿用当前播放会话。 */
    @JvmStatic
    fun requestPreload(
        id: String, deviceId: String, iid: String, cdid: String, now: Long, egdi: String?,
        hardware: AndroidPlaybackProfile.Hardware,
    ): Request {
        require(listOf(id, deviceId, iid).all { it.matches(Regex("[0-9]{1,30}")) })
        val query = deviceQuery(deviceId, iid, cdid, egdi, hardware)
        val payload = batchPayload(id, PRELOAD_CONTENT_TYPE, 2).put("dr_scene", "preload")
        return compressedRequest(PRELOAD_ENDPOINT, query, payload, now, hardware)
    }

    @JvmStatic @JvmOverloads
    fun request(
        id: String,
        deviceId: String,
        iid: String,
        cdid: String,
        now: Long,
        egdi: String? = null,
        legacy: Boolean = false,
        hardware: AndroidPlaybackProfile.Hardware = AndroidPlaybackProfile.DEFAULT_HARDWARE,
    ): Request {
        require(listOf(id, deviceId, iid).all { it.matches(Regex("[0-9]{1,30}")) })
        val query = deviceQuery(deviceId, iid, cdid, egdi, hardware)
        val payload = batchPayload(id, "1", 1)
        if (legacy) {
            payload.put("video_id", id).put("content_type", 1)
        } else {
            payload.put("dr_scene", "player")
            payload.getJSONObject("biz_param").put("caller_scene", "player")
        }
        return compressedRequest(if (legacy) LEGACY_ENDPOINT else ENDPOINT, query, payload, now, hardware)
    }

    /** Album metadata uses 1003, but playback only accepts the child series ID under 1001. */
    @JvmStatic
    fun requestAlbumChild(
        route: AlbumRoute, id: String, deviceId: String, iid: String, cdid: String, now: Long, egdi: String?,
        hardware: AndroidPlaybackProfile.Hardware,
    ): Request {
        require(id.matches(Regex("[1-9][0-9]{0,29}")) && listOf(deviceId, iid).all { it.matches(Regex("[0-9]{1,30}")) })
        if (route == AlbumRoute.SINGLE) return singleRequest(id, deviceId, iid, cdid, now, egdi, hardware, albumChild = true)
        val preload = route == AlbumRoute.PRELOAD
        val payload = batchPayload(id, ALBUM_CHILD_TYPE.toString(), if (preload) 2 else 1)
            .put("dr_scene", if (preload) "preload" else "player")
        if (!preload) payload.getJSONObject("biz_param").put("caller_scene", "player")
        val query = deviceQuery(deviceId, iid, cdid, egdi, hardware)
        return compressedRequest(if (preload) PRELOAD_ENDPOINT else ENDPOINT, query, payload, now, hardware)
    }

    /** 单集协议参考 Amor5207/lvguo-core 1.1.7 (59c02cc)，沿用本地播放请求组件。 */
    @JvmStatic @JvmOverloads
    fun requestSingle(
        id: String, deviceId: String, iid: String, cdid: String, now: Long, egdi: String?,
        hardware: AndroidPlaybackProfile.Hardware = AndroidPlaybackProfile.DEFAULT_HARDWARE,
    ): Request = singleRequest(id, deviceId, iid, cdid, now, egdi, hardware, albumChild = false)

    private fun singleRequest(
        id: String, deviceId: String, iid: String, cdid: String, now: Long, egdi: String?,
        hardware: AndroidPlaybackProfile.Hardware, albumChild: Boolean,
    ): Request {
        require(listOf(id, deviceId, iid).all { it.matches(Regex("[0-9]{1,30}")) })
        val options = JSONObject()
            .put("detail_page_version", 0)
            .put("device_level", 1)
            .put("need_all_video_definition", true)
            .put("need_mp4_align", false)
            .put("use_os_player", false)
            .put("use_server_dns", false)
            .put("video_platform", 3)
        val payload = JSONObject().put("biz_param", options).put("video_id", id)
        if (albumChild) {
            payload.put("content_type", ALBUM_CHILD_TYPE)
            options.put("device_level", 3).put("disable_digg_stat", false).put("source", 9).put("from_video_id", "")
        }
        val request = compressedRequest(SINGLE_ENDPOINT, deviceQuery(deviceId, iid, cdid, egdi, hardware), payload, now, hardware)
        // PlayerSign 与压缩请求必须使用相同的最终查询串、正文及时间戳。
        val query = URI.create(request.url).rawQuery
        val headers = PlayerSign.headers(query, request.body, now, deviceId)
        headers["x-ss-req-ticket"] = query.substringAfter("_rticket=").substringBefore('&')
        return request.copy(headers = headers + request.headers)
    }

    private fun compressedRequest(
        endpoint: String, query: LinkedHashMap<String, String>, payload: JSONObject, now: Long,
        hardware: AndroidPlaybackProfile.Hardware,
    ): Request {
        val output = ByteArrayOutputStream()
        GZIPOutputStream(output).use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val body = output.toByteArray()
        val signed = signer.signPlayback(endpoint, query, body, now)
        val headers = signed.headers + mapOf("User-Agent" to hardware.userAgent(),
            "Accept" to "application/json", "Content-Encoding" to "gzip")
        return Request(signed.url, headers, body)
    }
}
