// SPDX-License-Identifier: GPL-3.0-only
// Adapted from tsukiyo-zero/hongguoTV kotlin-tv/core RecommendationFeed.kt at
// 97c5b1d15d (2026-10-30). Path and card shape referenced there from Xanerix/guoapp.
// Signed-in query and host rotation synchronized from the same file at f22bb3f (2026-11-03, TV 0.1.19).
// Offset stride from hongguoTV PR #59 (open on 2026-11-04), rechecked here with an anonymous request.
// Signed registered identity, 7.4.3.32 context and the bookmall/cell/change continuation synchronized from
// hongguoTV TV 0.1.26, commits 3d319a6 and 62910e0 (2026-11-06), GPL-3.0-only — RecommendationFeed.kt.
package com.hongguo.account.protocol

import com.hongguo.api.service.AppSource
import com.hongguo.api.service.PlaybackDevice
import com.hongguo.api.util.Crypto
import com.hongguo.api.util.Json
import java.security.MessageDigest
import java.util.UUID
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject

/** 官方推荐卡片的曝光统计元数据，仅在内存用于向推荐服务回报曝光过滤信号，不落盘。 */
data class GuessImpression(
    val groupId: String,
    val recommendInfo: String,
    val contentType: Int = 1,
    val showType: Int = 407,
)

data class GuessCard(
    val series: Series,
    val episodeCount: Int,
    val impression: GuessImpression? = null,
    val firstEpisodeVid: String = "",
)

/** 官方单列推荐首屏声明的续刷单元；只含协议分页标识，不含凭据。 */
data class GuessFlow(val cellId: String, val planId: String, val versionTag: String)

internal data class GuessCheckpoint(
    val session: String,
    val offset: Int,
    val flow: GuessFlow,
    val unsigned: Boolean,
    val deviceKey: String,
    val pendingRecFilterInfo: List<String>,
)

/**
 * Server pagination of one browse round. [GuessFeedClient.page] advances it by the protocol in
 * use: the entry tab by the rows it served, the cell continuation by the server's own next_offset.
 * [identity] is the registered anonymous identity the session belongs to; when it changes the entry is read again.
 */
class GuessCursor {
    /** Server-issued records pending on this session, kept as whole JSON objects. */
    internal val pendingRecFilterInfo = linkedSetOf<String>()
    var session = ""
        set(value) {
            if (field != value) pendingRecFilterInfo.clear()
            field = value
        }
    var offset = 0
    var flow: GuessFlow? = null
    /** A signed request was answered with an explicit 110: keep the original unsigned form for this round. */
    var unsigned = false
    /** Shown series ids, sent as filter_ids on both entry and cell continuation. */
    var filterIds: List<String> = emptyList()
    /** Recently shown group ids, sent as recent_impr_gid when available. */
    var recentImprGids: List<String> = emptyList()
    /** Per-round UUID matching official video_feed session_uuid. */
    var sessionUuid: String = UUID.randomUUID().toString().lowercase()
    /** Pull-refresh hint: entry uses client_req_type=1026 (PullRefresh) when set. */
    var pullRefresh: Boolean = false
    internal var identity: PlaybackDevice.Identity? = null
    internal var restoredDeviceKey: String? = null
        private set
    /** Extra requests for an empty first page can only use the existing server session. */
    internal var continueSessionOnly = false
    val hasProgress get() = session.isNotEmpty() || offset > 0 || flow != null

    fun restartServer() { session = ""; offset = 0; flow = null; restoredDeviceKey = null }

    internal fun checkpoint(): GuessCheckpoint? {
        val currentFlow = flow ?: return null
        if (session.isEmpty() || offset !in 0..GuessFeedClient.MAX_OFFSET) return null
        return GuessCheckpoint(session, offset, currentFlow, unsigned, restoredDeviceKey ?: deviceKey(identity),
            pendingRecFilterInfo.toList())
    }

    internal fun restore(checkpoint: GuessCheckpoint) {
        session = checkpoint.session
        offset = checkpoint.offset
        flow = checkpoint.flow
        unsigned = checkpoint.unsigned
        restoredDeviceKey = checkpoint.deviceKey
        pendingRecFilterInfo.clear()
        pendingRecFilterInfo.addAll(checkpoint.pendingRecFilterInfo)
    }

    internal fun bindIdentity(current: PlaybackDevice.Identity?) {
        identity = current
        restoredDeviceKey = null
    }
}

private fun deviceKey(identity: PlaybackDevice.Identity?): String {
    if (identity == null) return ""
    val ids = listOf(identity.deviceId, identity.iid, identity.cdid).joinToString("\u0000")
    return Crypto.hex(MessageDigest.getInstance("SHA-256").digest(ids.toByteArray()))
}

/**
 * One server batch. [restarted] means the server pagination was dropped (rejected, host rotated or identity
 * changed), so this batch is a new offset-0 round. [served] counts the rows the server sent before filtering.
 */
data class GuessBatch(val items: List<GuessCard>, val session: String, val restarted: Boolean = false, val served: Int = 0)

/**
 * Official App 书城「猜你喜欢」流（bookmall tab_type=16）。No exposure/click/finish reporting.
 *
 * Signed form (hongguoTV 0.1.26): the registered anonymous identity shared by recommendations,
 * the full App signature, version 7.4.3.32 and the registration cookies. Signed in, the account's own login cookie
 * replaces the registration cookies. An explicit 110 on a signed request switches the round back to the original
 * unsigned form (account cookie only; hongguoTV measured on 2026-11-03 that the account's own device_id / iid
 * is answered with 110). Without a registered identity the unsigned form is used directly.
 *
 * When the entry declares `bottom_unlimited` with template 7 and a valid cell and plan, later batches use
 * `bookmall/cell/change/v1/` with the server's next_offset, as the official 7.4.3.32 single-column feed does.
 *
 * A non-zero `code` is retried on the next host from offset 0. HTTP and network failures are not retried.
 */
class GuessFeedClient internal constructor(
    http: OkHttpClient,
    private val hosts: List<HttpUrl>,
    private val identities: () -> PlaybackDevice.Identity? = PlaybackDevice::recommendation,
    private val forget: (PlaybackDevice.Identity) -> Unit = PlaybackDevice::forgetRecommendation,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    constructor(http: OkHttpClient) : this(http, HOSTS.map { it.toHttpUrl() })
    private val transport = ProtocolTransport(http)
    private val reportTransport = ProtocolTransport(http)

    fun cancelAll() = transport.cancelAll()

    fun page(credentials: AccountCredentials?, cursor: GuessCursor): GuessBatch {
        require(cursor.offset in 0..MAX_OFFSET) { "猜你喜欢分页超出范围" }
        credentials?.let { checkCookie(it.cookie) }
        var restarted = false
        hosts.forEachIndexed { attempt, host ->
            if (attempt > 0) { cursor.restartServer(); restarted = true }
            val identity = if (cursor.unsigned) null else identities()
            // 服务端分页会话随注册身份使用；换身份后重读入口，去重记录由调用方保留。
            val savedDevice = cursor.restoredDeviceKey
            val changedDevice = savedDevice?.let { it != deviceKey(identity) }
                ?: (identity !== cursor.identity && identity?.sameDevice(cursor.identity) != true)
            if (changedDevice && cursor.hasProgress) {
                if (cursor.continueSessionOnly) throw AccountProtocolException("猜你喜欢会话已变化，请刷新")
                cursor.restartServer(); restarted = true
            }
            cursor.bindIdentity(identity)
            val flow = cursor.flow
            val path = if (flow == null) PATH else CELL_PATH
            val sentRecFilterInfo = cursor.pendingRecFilterInfo.toList()
            fun buildRequest(filterCap: Int): Request {
                val params = params(credentials, cursor.session, cursor.offset, signed = identity != null)
                params["client_template"] = "7"
                if (cursor.sessionUuid.isNotBlank()) params["session_uuid"] = cursor.sessionUuid
                if (flow == null && cursor.pullRefresh && cursor.offset == 0) {
                    params["client_req_type"] = PULL_REFRESH_REQ_TYPE
                }
                if (flow != null) {
                    params.putAll(cellParams(flow, cursor.filterIds, filterCap))
                } else if (cursor.filterIds.isNotEmpty()) {
                    params["filter_ids"] = selectFilterIds(cursor.filterIds, filterCap).joinToString(",")
                }
                if (cursor.recentImprGids.isNotEmpty()) {
                    params["recent_impr_gid"] = cursor.recentImprGids.takeLast(RECENT_IMPR_LIMIT).joinToString(",")
                }
                if (sentRecFilterInfo.isNotEmpty()) {
                    params["rec_filter_info_list"] = sentRecFilterInfo.joinToString(",", "[", "]")
                }
                val request = Request.Builder().header("X-XS-From-Web", "0").header("Sdk-Version", "2")
                if (identity == null) {
                    val url = host.resolve(path)!!.newBuilder()
                    params.forEach { (key, value) -> url.addQueryParameter(key, value) }
                    request.url(url.build()).header("User-Agent", userAgentFor(params["device_type"])).header("Accept", "application/json")
                    credentials?.let { request.header("Cookie", it.cookie) }
                } else {
                    val signed = AppSource.signRecommendation(host.resolve(path)!!.toString(), identity, params,
                        credentials?.cookie, clock())
                    request.url(signed.url)
                    signed.headers.forEach { (key, value) -> request.header(key, value) }
                }
                return request.build()
            }

            var filterCap = FILTER_LIMIT
            val wireReply = try {
                executePage(buildRequest(filterCap), savedDevice != null)
            } catch (error: AccountProtocolException) {
                val canShrinkFilter = (error.errorCode == 414 || error.errorCode == 400) &&
                    cursor.filterIds.size > FALLBACK_FILTER_LIMIT
                if (canShrinkFilter) {
                    filterCap = FALLBACK_FILTER_LIMIT
                    executePage(buildRequest(filterCap), savedDevice != null)
                } else {
                    // 签名请求被软拦截（200/0B）时换掉这个推荐身份，从入口在下一主机重读。
                    if (cursor.continueSessionOnly || identity == null || !error.emptyResponse || attempt == hosts.lastIndex) throw error
                    forget(identity)
                    return@forEachIndexed
                }
            }
            val code = Json.optInt(wireReply["code"], -1)
            if (code != 0 && attempt < hosts.lastIndex && !cursor.continueSessionOnly) {
                if (identity != null && code == 110) cursor.unsigned = true
                return@forEachIndexed
            }
            val batch = parseWire(wireReply, cell = flow != null)
            if (cursor.continueSessionOnly && batch.session.isNotEmpty() && batch.session != cursor.session)
                throw AccountProtocolException("猜你喜欢会话已变化，请刷新")
            when {
                flow != null -> {
                    val next = Json.optLong(Json.optObj(wireReply["data"])?.get("next_offset"), -1L)
                    if (next <= cursor.offset || next > 1_000_000)
                        throw AccountProtocolException("猜你喜欢续页游标未前进，请刷新")
                    cursor.offset = next.toInt()
                }
                else -> {
                    val discovered = cellFlowWire(wireReply)
                    if (discovered != null) { cursor.flow = discovered; cursor.offset = 0 }
                    else cursor.offset += maxOf(1, batch.served)
                }
            }
            cursor.session = batch.session.ifBlank { cursor.session }
            // Keep submitted records when the page has no usable cards.
            if (batch.items.isNotEmpty()) cursor.pendingRecFilterInfo.removeAll(sentRecFilterInfo)
            if (cursor.session.isNotEmpty()) {
                cursor.pendingRecFilterInfo.addAll(recFilterInfo(wireReply, cell = flow != null))
            }
            return batch.copy(restarted = restarted)
        }
        throw AccountProtocolException("猜你喜欢暂不可用，请稍后刷新")
    }

    private fun executePage(request: Request, resumed: Boolean): Map<String, Any?> =
        transport.execute(request, timeoutMillis = RESUMED_SESSION_TIMEOUT_MS.takeIf { resumed }) {
            parseReply(cloudResponse(it, RESPONSE_LIMIT))
        }

    /**
     * 上报官方单列推荐的曝光过滤统计（POST /reading/distribution/recommend_stat/report/v1/，scene=1 FilterImpression）。
     * 尽力而为：仅在有注册身份且有可上报项时发送，任何异常均静默忽略，绝不阻塞推荐展示。
     */
    fun reportImpressions(credentials: AccountCredentials?, impressions: List<GuessImpression>): Boolean {
        if (impressions.isEmpty()) return false
        val identity = try { identities() } catch (_: Exception) { null } ?: return false
        val cookie = credentials?.cookie?.takeIf { runCatching { checkCookie(it) }.isSuccess }
        val host = hosts.firstOrNull() ?: return false
        val urlBase = host.resolve(REPORT_STAT_PATH)?.toString() ?: return false
        var reportedAny = false
        impressions.distinctBy { it.groupId }.chunked(REPORT_BATCH_SIZE).forEach { chunk ->
            val nowMs = clock()
            val payload = mapOf(
                "scene" to STAT_SCENE_FILTER_IMPRESSION,
                "stat_data" to chunk.map { item ->
                    mapOf(
                        "recommend_info" to item.recommendInfo,
                        "group_id" to item.groupId,
                        "candidate_data_type" to CANDIDATE_VIDEO_SERIES,
                        "content_type" to item.contentType,
                        "show_type" to item.showType,
                        "stat_item_type" to STAT_ITEM_SERIES_VIDEO,
                        "client_time" to nowMs,
                    )
                },
            )
            val bodyBytes = Json.stringify(payload).toByteArray(Charsets.UTF_8)
            val ok = runCatching {
                val signed = AppSource.signRecommendation(urlBase, identity, emptyMap(), bodyBytes, cookie, nowMs)
                val request = Request.Builder()
                    .url(signed.url)
                    .post(bodyBytes.toRequestBody(JSON_MEDIA_TYPE).oneShot())
                signed.headers.forEach { (key, value) -> request.header(key, value) }
                reportTransport.execute(request.build(), timeoutMillis = REPORT_TIMEOUT_MS) { response ->
                    val text = cloudResponse(response, 256 * 1024)
                    val parsed = parseReply(text)
                    Json.optInt(parsed["code"], -1) == 0
                }
            }.getOrDefault(false)
            if (ok) reportedAny = true
        }
        return reportedAny
    }

    companion object {
        internal const val PATH = "/reading/bookapi/bookmall/tab/v1/"
        internal const val CELL_PATH = "/reading/bookapi/bookmall/cell/change/v1/"
        internal const val REPORT_STAT_PATH = "/reading/distribution/recommend_stat/report/v1/"
        internal const val MAX_OFFSET = 600
        private const val RESUMED_SESSION_TIMEOUT_MS = 3_000L
        private const val REPORT_TIMEOUT_MS = 5_000L
        private const val REPORT_BATCH_SIZE = 30
        private const val PULL_REFRESH_REQ_TYPE = "1026"
        private const val STAT_SCENE_FILTER_IMPRESSION = 1
        private const val CANDIDATE_VIDEO_SERIES = 9
        private const val STAT_ITEM_SERIES_VIDEO = 1
        private const val RECENT_IMPR_LIMIT = 30
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        /**
         * Matches RecommendationHistory.LIMIT (540): live probes verified the upstream gateway accepts 540
         * filter_ids (≈12.6 KiB URL) with HTTP 200 and eliminates top-of-pool repeats after session resets.
         */
        internal const val FILTER_LIMIT = 540
        internal const val FALLBACK_FILTER_LIMIT = 240
        private val HOSTS = listOf(
            "https://api5-normal-sinfonlinea.fqnovel.com",
            "https://api5-normal-hl.fqnovel.com",
            "https://api5-normal-lf.fqnovel.com",
        )
        private const val USER_AGENT = "com.dragon.read/73532 (Linux; U; Android 16; zh_CN; 25053RT47C)"
        private fun userAgentFor(deviceType: String?): String {
            val raw = deviceType?.takeIf { it.isNotBlank() } ?: return USER_AGENT
            val model = com.hongguo.api.playback.AndroidPlaybackProfile.Hardware.headerModel(
                com.hongguo.api.playback.AndroidPlaybackProfile.Hardware.reportedValue(raw),
            )
            return if (model == "25053RT47C") USER_AGENT
            else "com.dragon.read/73532 (Linux; U; Android 16; zh_CN; $model)"
        }
        /** The mall tab ships full episode lists per card (≈1.4 MiB for 3 cards); the 2 MiB account cap is too small. */
        private const val RESPONSE_LIMIT = 16 * 1024 * 1024
        private val DEVICE_KEYS = setOf("channel", "device_platform", "os", "ssmix", "device_type", "device_brand",
            "language", "os_api", "os_version", "resolution", "dpi", "ac")
        private val NUMERIC_ID = Regex("[1-9][0-9]{0,29}")
        private val SERIES_ID = Regex("[0-9]{1,24}")
        private val EPISODE_VID = Regex("[0-9]{1,30}")

        /**
         * Keeps all filter IDs within [limit]. When truncation is needed, preserves both the earliest
         * head-of-pool items (most likely to reappear after a session reset) and the most recent items.
         */
        internal fun selectFilterIds(filterIds: List<String>, limit: Int = FILTER_LIMIT): List<String> {
            if (limit <= 0) return emptyList()
            val cleaned = filterIds.filter { it.matches(NUMERIC_ID) }.distinct()
            if (cleaned.size <= limit) return cleaned
            val headCount = limit / 2
            val tailCount = limit - headCount
            return cleaned.take(headCount) + cleaned.takeLast(tailCount)
        }

        internal fun params(credentials: AccountCredentials?, session: String, offset: Int, signed: Boolean = false) =
            linkedMapOf(
                "aid" to "8662", "app_name" to "novelread", "channel" to "update_64", "device_platform" to "android",
                "os" to "android", "ssmix" to "a", "device_type" to "25053RT47C", "device_brand" to "Redmi",
                "language" to "zh", "os_api" to "36", "os_version" to "16", "resolution" to "1280*2772",
                "dpi" to "520", "ac" to "wifi",
            ).apply {
                if (credentials == null) {
                    com.hongguo.api.playback.AndroidPlaybackProfile.localHardware()?.let { hw ->
                        put("device_type", hw.model)
                        put("device_brand", hw.brand)
                    }
                } else {
                    putAll(credentials.device.filterKeys { key -> key in DEVICE_KEYS })
                }
                val version = if (signed) AppSource.RECOMMENDATION_VERSION_CODE else "73532"
                put("version_code", version)
                put("version_name", if (signed) AppSource.RECOMMENDATION_VERSION_NAME else "7.3.5.32")
                put("manifest_version_code", version); put("update_version_code", version)
                put("tab_type", "16"); put("bottom_tab_type", "7"); put("landing_bottom_tab_type", "7")
                put("offset", offset.toString())
                put("client_req_type", if (offset == 0) "1" else "2")
                put("_rticket", System.currentTimeMillis().toString())
                if (session.isNotEmpty()) put("session_id", session)
            }

        internal fun cellParams(flow: GuessFlow, filterIds: List<String>, limit: Int = FILTER_LIMIT) = linkedMapOf(
            "cell_id" to flow.cellId, "plan_id" to flow.planId, "version_tag" to flow.versionTag,
            "client_template" to "7", "change_type" to "0", "client_req_type" to "2",
            "filter_ids" to selectFilterIds(filterIds, limit).joinToString(","),
        )

        private fun recommendTab(result: JSONObject) =
            result.optJSONObject("data")?.optJSONArray("tab_item")?.objects()?.firstOrNull { it.str("tab_type") == "16" }

        private fun recommendTabWire(reply: Map<String, Any?>): Map<String, Any?>? =
            Json.optArr(Json.optObj(reply["data"])?.get("tab_item")).mapNotNull(Json::optObj)
                .firstOrNull { Json.optStr(it["tab_type"]).trim() == "16" }

        private fun parseReply(text: String): Map<String, Any?> = try {
            Json.optObj(Json.parse(text)) ?: throw AccountProtocolException("账号接口返回格式异常")
        } catch (_: Json.JsonException) {
            throw AccountProtocolException("账号接口返回格式异常")
        }

        private fun extractFirstEpisodeVid(videoObj: Map<String, Any?>, detail: Map<String, Any?>): String {
            val list = Json.optArr(detail["video_list"]).ifEmpty { Json.optArr(videoObj["video_list"]) }
            var bestVid = ""
            var bestIndex = Int.MAX_VALUE
            for (raw in list) {
                val ep = Json.optObj(raw) ?: continue
                val vid = Json.optStr(ep["vid"]).trim()
                if (!vid.matches(EPISODE_VID)) continue
                val idx = Json.optInt(ep["vid_index"], Int.MAX_VALUE)
                if (bestVid.isEmpty() || (idx > 0 && idx < bestIndex)) {
                    bestVid = vid
                    bestIndex = if (idx > 0) idx else bestIndex
                    if (bestIndex == 1) return bestVid
                }
            }
            if (bestVid.isNotEmpty()) return bestVid
            val direct = Json.optStr(videoObj["vid"]).trim().ifBlank { Json.optStr(detail["vid"]).trim() }
            return if (direct.matches(EPISODE_VID)) direct else ""
        }

        private fun extractFirstEpisodeVid(videoObj: JSONObject, detail: JSONObject?): String {
            val list = detail?.optJSONArray("video_list") ?: videoObj.optJSONArray("video_list")
            var bestVid = ""
            var bestIndex = Int.MAX_VALUE
            if (list != null) {
                for (i in 0 until list.length()) {
                    val ep = list.optJSONObject(i) ?: continue
                    val vid = ep.str("vid")
                    if (!vid.matches(EPISODE_VID)) continue
                    val idx = ep.optInt("vid_index", Int.MAX_VALUE)
                    if (bestVid.isEmpty() || (idx > 0 && idx < bestIndex)) {
                        bestVid = vid
                        bestIndex = if (idx > 0) idx else bestIndex
                        if (bestIndex == 1) return bestVid
                    }
                }
            }
            if (bestVid.isNotEmpty()) return bestVid
            val direct = videoObj.str("vid").ifBlank { detail?.str("vid").orEmpty() }
            return if (direct.matches(EPISODE_VID)) direct else ""
        }

        // Use the wire tree here because Android's JSONObject can convert large numeric IDs to strings.
        private fun recFilterInfo(reply: Map<String, Any?>, cell: Boolean): Set<String> = buildSet {
            val data = Json.optObj(reply["data"]) ?: return@buildSet
            val section = if (cell) Json.optObj(data["cell_view"]) else recommendTabWire(reply)
            val nodes = ArrayDeque<Map<String, Any?>>()
            section?.let(nodes::addLast)
            while (nodes.isNotEmpty()) {
                val node = nodes.removeFirst()
                Json.optObj(node["rec_filter_info"])?.let { add(Json.stringify(it)) }
                Json.optObj(Json.optObj(node["cell_extra_data"])?.get("rec_filter_info"))?.let { add(Json.stringify(it)) }
                Json.optArr(node["cell_data"]).mapNotNull(Json::optObj).forEach(nodes::addLast)
                Json.optArr(node["video_data"]).mapNotNull(Json::optObj).forEach(nodes::addLast)
                Json.optObj(node["video_detail"])?.let(nodes::addLast)
            }
        }

        /** Direct wire-tree cellFlow extraction, avoiding a deep JSONObject copy of 1.4+ MiB responses. */
        internal fun cellFlowWire(reply: Map<String, Any?>): GuessFlow? {
            val tab = recommendTabWire(reply) ?: return null
            if (!Json.optBool(tab["bottom_unlimited"], false) || Json.optInt(tab["client_template"], -1) != 7) return null
            val firstCell = Json.optArr(tab["cell_data"]).firstOrNull()?.let(Json::optObj)
            val cellId = firstCell?.let {
                Json.optStr(it["cell_id_str"]).trim().ifBlank { Json.optStr(it["cell_id"]).trim() }
            }.orEmpty()
            val planId = Json.optStr(tab["bookstore_id"]).trim()
            val version = Json.optStr(tab["version_tag"]).trim()
            if (!cellId.matches(NUMERIC_ID) || !planId.matches(NUMERIC_ID) || version.length > 4096 ||
                version.any { it == '\r' || it == '\n' || it.code < 32 }) return null
            return GuessFlow(cellId, planId, version)
        }

        /** Single-pass wire-tree parser for both entry and cell continuation replies (no JSONObject deep-copy). */
        internal fun parseWire(reply: Map<String, Any?>, cell: Boolean): GuessBatch {
            val code = Json.optInt(reply["code"], -1)
            if (code != 0) throw AccountProtocolException(
                if (cell) "猜你喜欢续刷暂不可用（错误码 $code），请稍后刷新" else "猜你喜欢暂不可用（错误码 $code），请稍后刷新",
                code,
            )
            val session: String
            val rootCells: List<Map<String, Any?>>
            if (cell) {
                val data = Json.optObj(reply["data"]) ?: throw AccountProtocolException("猜你喜欢续刷数据格式已变化")
                val view = Json.optObj(data["cell_view"]) ?: throw AccountProtocolException("猜你喜欢续刷单元缺失")
                session = Json.optStr(data["session_id"]).trim()
                rootCells = if (view.containsKey("cell_data")) listOf(view) else listOf(mapOf("cell_data" to listOf(view)))
            } else {
                val tab = recommendTabWire(reply) ?: throw AccountProtocolException("猜你喜欢数据格式已变化")
                session = Json.optStr(tab["session_id"]).trim()
                rootCells = Json.optArr(tab["cell_data"]).mapNotNull(Json::optObj)
            }
            if (session.length > 4096 || session.any { it == '\r' || it == '\n' || it.code < 32 })
                throw AccountProtocolException("猜你喜欢分页标记无效")

            val seenIds = LinkedHashSet<String>()
            val items = ArrayList<GuessCard>()
            var served = 0
            for (cellObj in rootCells) {
                val cellShowType = Json.optInt(cellObj["show_type"], 0)
                for (cardObj in Json.optArr(cellObj["cell_data"]).mapNotNull(Json::optObj)) {
                    val showType = Json.optInt(cardObj["show_type"], cellShowType).takeIf { it > 0 } ?: 407
                    val cardRecFilter = Json.optObj(cardObj["rec_filter_info"])
                        ?: Json.optObj(Json.optObj(cardObj["cell_extra_data"])?.get("rec_filter_info"))
                    val cardRecInfo = Json.optStr(cardObj["recommend_info"]).trim()
                    for (videoObj in Json.optArr(cardObj["video_data"]).mapNotNull(Json::optObj)) {
                        served++
                        val detail = Json.optObj(videoObj["video_detail"]) ?: emptyMap()
                        val row = if (detail.isNotEmpty()) detail else videoObj
                        val id = Json.optStr(row["series_id"]).trim().ifBlank { Json.optStr(row["book_id"]).trim() }
                        val title = Json.optStr(row["series_title"]).trim()
                            .ifBlank { Json.optStr(row["book_name"]).trim() }
                            .ifBlank { Json.optStr(row["title"]).trim() }
                        if (!id.matches(SERIES_ID) || title.isBlank() || !seenIds.add(id)) continue
                        val cover = cleanUrl(Json.optStr(row["series_cover"]).trim().ifBlank { Json.optStr(row["cover"]).trim() })
                        val intro = Json.optStr(row["series_intro"]).trim().ifBlank { Json.optStr(row["video_desc"]).trim() }
                        val episodeCount = Json.optInt(row["episode_cnt"], 0).coerceAtLeast(0)
                        val firstVid = extractFirstEpisodeVid(videoObj, detail)
                        val impression = if (id.matches(NUMERIC_ID)) {
                            val recFilter = Json.optObj(videoObj["rec_filter_info"])
                                ?: Json.optObj(detail["rec_filter_info"]) ?: cardRecFilter
                            val groupId = Json.optStr(videoObj["recommend_group_id"]).trim()
                                .ifBlank { Json.optStr(detail["recommend_group_id"]).trim() }
                                .ifBlank { Json.optStr(recFilter?.get("rec_group_id")).trim() }
                                .ifBlank { id }
                            val recInfo = Json.optStr(videoObj["recommend_info"]).trim()
                                .ifBlank { Json.optStr(detail["recommend_info"]).trim() }
                                .ifBlank { cardRecInfo }
                            if (groupId.isBlank() && recInfo.isBlank()) null
                            else {
                                val contentType = Json.optInt(row["content_type"], Json.optInt(videoObj["content_type"], 1))
                                    .takeIf { it > 0 } ?: 1
                                GuessImpression(groupId, recInfo, contentType, showType)
                            }
                        } else null
                        items += GuessCard(Series(id, title, cover, intro), episodeCount, impression, firstVid)
                    }
                }
            }
            return GuessBatch(items, session, served = served)
        }

        /** Only an explicitly enabled single-column continuation with complete identifiers is used. */
        internal fun cellFlow(result: JSONObject): GuessFlow? {
            val tab = recommendTab(result) ?: return null
            if (!tab.optBoolean("bottom_unlimited") || tab.optInt("client_template", -1) != 7) return null
            val cellId = tab.optJSONArray("cell_data")?.optJSONObject(0)?.let { it.str("cell_id_str").ifBlank { it.str("cell_id") } }.orEmpty()
            val planId = tab.str("bookstore_id")
            val version = tab.str("version_tag")
            if (!cellId.matches(NUMERIC_ID) || !planId.matches(NUMERIC_ID) || version.length > 4096 ||
                version.any { it == '\r' || it == '\n' || it.code < 32 }) return null
            return GuessFlow(cellId, planId, version)
        }

        /** Normalizes a cell continuation reply into the entry shape so parsing and episode hints stay the same. */
        internal fun parseCell(result: JSONObject): GuessBatch {
            val code = result.optInt("code", -1)
            if (code != 0) throw AccountProtocolException("猜你喜欢续刷暂不可用（错误码 $code），请稍后刷新", code)
            val data = result.optJSONObject("data") ?: throw AccountProtocolException("猜你喜欢续刷数据格式已变化")
            val view = data.optJSONObject("cell_view") ?: throw AccountProtocolException("猜你喜欢续刷单元缺失")
            val cell = if (view.has("cell_data")) view else JSONObject().put("cell_data", JSONArray().put(view))
            val tab = JSONObject().put("tab_type", 16).put("session_id", data.str("session_id"))
                .put("cell_data", JSONArray().put(cell))
            // has_more=false on this reply still brings new works; the pager's request cap and dedupe end the round.
            return parse(JSONObject().put("code", 0).put("data", JSONObject().put("tab_item", JSONArray().put(tab))))
        }

        internal fun parse(result: JSONObject): GuessBatch {
            val code = result.optInt("code", -1)
            if (code != 0) throw AccountProtocolException("猜你喜欢暂不可用（错误码 $code），请稍后刷新", code)
            val tab = recommendTab(result) ?: throw AccountProtocolException("猜你喜欢数据格式已变化")
            val session = tab.str("session_id")
            if (session.length > 4096 || session.any { it == '\r' || it == '\n' || it.code < 32 })
                throw AccountProtocolException("猜你喜欢分页标记无效")
            val videoRows = tab.optJSONArray("cell_data")?.objects().orEmpty().flatMap { cell ->
                cell.optJSONArray("cell_data")?.objects().orEmpty().flatMap { card ->
                    card.optJSONArray("video_data")?.objects().orEmpty()
                }
            }
            // No 30-card cap: a large batch keeps every valid work after the thirtieth (hongguoTV 3d319a6).
            val items = videoRows.mapNotNull { videoObj ->
                val detail = videoObj.optJSONObject("video_detail")
                val row = detail ?: videoObj
                val id = row.str("series_id").ifBlank { row.str("book_id") }
                val title = row.str("series_title").ifBlank { row.str("book_name") }.ifBlank { row.str("title") }
                if (!id.matches(SERIES_ID) || title.isBlank()) null
                else GuessCard(
                    Series(id, title, cleanUrl(row.str("series_cover").ifBlank { row.str("cover") }),
                        row.str("series_intro").ifBlank { row.str("video_desc") }),
                    row.optInt("episode_cnt").coerceAtLeast(0),
                    firstEpisodeVid = extractFirstEpisodeVid(videoObj, detail),
                )
            }.distinctBy { it.series.id }
            return GuessBatch(items, session, served = videoRows.size)
        }
    }
}
