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
import org.json.JSONObject

/** 书城首页单列信息流。与双列频道、榜单的 tab_type 不同。 */
enum class GuessTab(val value: String) {
    RECOMMEND("16"), LIVE_ACTION("39"), COMIC("36");

    internal val label get() = when (this) {
        RECOMMEND -> "猜你喜欢"
        LIVE_ACTION -> "真人剧"
        COMIC -> "漫剧"
    }
}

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
    /** 本卡片的原始推荐过滤信息，仅在所属频道使用。 */
    val filterInfo: String? = null,
    val studio: String = "",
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
class GuessCursor(val tab: GuessTab = GuessTab.RECOMMEND) {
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
    /** IDs selected by this tab's pager, sent on both entry and cell continuation. */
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
 * Official single-column home feeds. A page request never sends an impression report.
 *
 * Signed form (hongguoTV 0.1.26): the registered anonymous identity shared by recommendations,
 * the full App signature, version 7.4.3.32 and the registration cookies. Signed in, the account's own login cookie
 * replaces the registration cookies. An explicit 110 on a signed request switches the round back to the original
 * unsigned form (account cookie only; hongguoTV measured on 2026-11-03 that the account's own device_id / iid
 * is answered with 110). Without a registered identity the unsigned form is used directly.
 *
 * The recommendation tab declares `bottom_unlimited` with template 7. Live action and comic entries can
 * omit these flags. The continuation uses the selected cell and plan with the server's next_offset.
 *
 * A non-zero `code` is retried on the next host from offset 0. HTTP 400/414 permits one shorter GET
 * on the same host, without changing the session or offset.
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
        require(cursor.offset in 0..MAX_OFFSET) { "${cursor.tab.label}分页超出范围" }
        credentials?.let { checkCookie(it.cookie) }
        var restarted = false
        var shorterRequest = false
        hosts.forEachIndexed { attempt, host ->
            if (attempt > 0) { cursor.restartServer(); restarted = true }
            val identity = if (cursor.unsigned) null else identities()
            // 服务端分页会话随注册身份使用；换身份后重读入口，去重记录由调用方保留。
            val savedDevice = cursor.restoredDeviceKey
            val changedDevice = savedDevice?.let { it != deviceKey(identity) }
                ?: (identity !== cursor.identity && identity?.sameDevice(cursor.identity) != true)
            if (changedDevice && cursor.hasProgress) {
                if (cursor.continueSessionOnly) throw AccountProtocolException("${cursor.tab.label}会话已变化，请刷新")
                cursor.restartServer(); restarted = true
            }
            cursor.bindIdentity(identity)
            val flow = cursor.flow
            val path = if (flow == null) PATH else CELL_PATH
            val records = boundedRecFilters(cursor.pendingRecFilterInfo)
            fun buildRequest(): Request {
                val filterCap = if (shorterRequest) FALLBACK_FILTER_LIMIT else FILTER_LIMIT
                val params = params(credentials, cursor.session, cursor.offset, signed = identity != null, tab = cursor.tab)
                // The official channel entry omits this hint.  It is declared for the
                // recommendation entry and for every cell continuation.
                if (flow != null || cursor.tab == GuessTab.RECOMMEND) params["client_template"] = "7"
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
                if (!shorterRequest && records.isNotEmpty()) {
                    params["rec_filter_info_list"] = records.joinToString(",", "[", "]")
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

            val wireReply = try {
                executePage(buildRequest(), savedDevice != null)
            } catch (error: AccountProtocolException) {
                val canShrinkFilter = !shorterRequest && (error.errorCode == 414 || error.errorCode == 400) &&
                    (records.isNotEmpty() || cursor.filterIds.size > FALLBACK_FILTER_LIMIT)
                if (canShrinkFilter) {
                    shorterRequest = true
                    executePage(buildRequest(), savedDevice != null)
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
            val batch = parseWire(wireReply, cell = flow != null, tab = cursor.tab)
            if (cursor.continueSessionOnly && batch.session.isNotEmpty() && batch.session != cursor.session)
                throw AccountProtocolException("${cursor.tab.label}会话已变化，请刷新")
            when {
                flow != null -> {
                    val next = Json.optLong(Json.optObj(wireReply["data"])?.get("next_offset"), -1L)
                    if (next <= cursor.offset || next > 1_000_000)
                        throw AccountProtocolException("${cursor.tab.label}续页游标未前进，请刷新")
                    cursor.offset = next.toInt()
                }
                else -> {
                    val discovered = cellFlowWire(wireReply, cursor.tab)
                    if (discovered != null) { cursor.flow = discovered; cursor.offset = 0 }
                    else cursor.offset += maxOf(1, batch.served)
                }
            }
            cursor.session = batch.session.ifBlank { cursor.session }
            // The session setter already discarded the old records if the server rolled over.
            val retained = if (batch.items.isEmpty()) cursor.pendingRecFilterInfo.toList() else emptyList()
            val received = if (cursor.session.isNotEmpty())
                recFilterInfo(wireReply, cell = flow != null, tab = cursor.tab) else emptySet()
            cursor.pendingRecFilterInfo.clear()
            cursor.pendingRecFilterInfo.addAll(boundedRecFilters(retained + received))
            return batch.copy(restarted = restarted)
        }
        throw AccountProtocolException("${cursor.tab.label}暂不可用，请稍后刷新")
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
        // The official client uses the versionless endpoints for both channel entry and cell
        // continuation.  The old /v1/ paths add avoidable latency and are not the requests used
        // by the current app for tab_type 39 and 36.
        internal const val PATH = "/reading/bookapi/bookmall/tab/v"
        internal const val CELL_PATH = "/reading/bookapi/bookmall/cell/change/v"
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
        internal const val REC_FILTER_QUERY_BYTES = 4 * 1024
        private const val MAX_FILTER_RECORDS = 64 // Same upper bound as a saved checkpoint.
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

        /** Keep the newest whole JSON records that fit, then send them in their original order. */
        private fun boundedRecFilters(records: Collection<String>): List<String> {
            var remaining = REC_FILTER_QUERY_BYTES - 6 // Encoded '[' and ']'.
            val newest = linkedSetOf<String>()
            for (record in records.toList().asReversed()) {
                if (record.length > remaining || record in newest) continue
                // Conservative for both query encoders. Count %XX for every non-alphanumeric UTF-8 byte
                // except the three punctuation marks always passed through by both encoders.
                val bytes = record.toByteArray(Charsets.UTF_8).fold(0) { size, byte ->
                    val c = byte.toInt().toChar()
                    size + if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9' || c in "-_.") 1 else 3
                }
                if (bytes > remaining) continue
                newest.add(record)
                remaining -= bytes + 3 // Reserve an encoded comma before another record.
                if (newest.size == MAX_FILTER_RECORDS || remaining <= 0) break
            }
            return newest.toList().asReversed()
        }

        internal fun params(credentials: AccountCredentials?, session: String, offset: Int, signed: Boolean = false,
                            tab: GuessTab = GuessTab.RECOMMEND) =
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
                put("tab_type", tab.value); put("bottom_tab_type", "7"); put("landing_bottom_tab_type", "7")
                put("offset", offset.toString())
                put("client_req_type", when {
                    offset != 0 -> "2"
                    tab == GuessTab.RECOMMEND -> "1"
                    else -> "4"
                })
                put("_rticket", System.currentTimeMillis().toString())
                if (session.isNotEmpty()) put("session_id", session)
            }

        internal fun cellParams(flow: GuessFlow, filterIds: List<String>, limit: Int = FILTER_LIMIT) = linkedMapOf(
            "cell_id" to flow.cellId, "plan_id" to flow.planId, "version_tag" to flow.versionTag,
            "client_template" to "7", "change_type" to "0", "client_req_type" to "2",
            "filter_ids" to selectFilterIds(filterIds, limit).joinToString(","),
        )

        private fun rows(value: Any?): List<Map<String, Any?>> =
            Json.optObj(value)?.let { listOf(it) } ?: Json.optArr(value).mapNotNull(Json::optObj)

        private fun entryTab(reply: Map<String, Any?>, tab: GuessTab): Map<String, Any?>? =
            rows(Json.optObj(reply["data"])?.get("tab_item")).firstOrNull { Json.optStr(it["tab_type"]).trim() == tab.value }

        private fun parseReply(text: String): Map<String, Any?> = try {
            Json.optObj(Json.parse(text)) ?: throw AccountProtocolException("账号接口返回格式异常")
        } catch (_: Json.JsonException) {
            throw AccountProtocolException("账号接口返回格式异常")
        }

        // A collection's preview is not a playable catalogue. Wait for its verified child IDs.
        private fun requiresCatalogue(row: Map<String, Any?>): Boolean = when (Json.optInt(row["content_type"], 0)) {
            1003, 1001 -> true
            else -> row["album_info"] != null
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

        private fun cards(cell: Map<String, Any?>): List<Map<String, Any?>> =
            if ("cell_data" in cell) rows(cell["cell_data"]) else listOf(cell)

        private fun filterRecord(node: Map<String, Any?>): Map<String, Any?>? =
            Json.optObj(node["rec_filter_info"]) ?: Json.optObj(Json.optObj(node["cell_extra_data"])?.get("rec_filter_info"))

        private fun numericId(vararg values: Any?): String? = values.firstNotNullOfOrNull { value ->
            Json.optStr(value).trim().takeIf { it.matches(NUMERIC_ID) }
        }

        // Keep server records in their original numeric representation, within the selected tab only.
        private fun recFilterInfo(reply: Map<String, Any?>, cell: Boolean, tab: GuessTab): Set<String> = buildSet {
            val data = Json.optObj(reply["data"]) ?: return@buildSet
            val section = if (cell) Json.optObj(data["cell_view"]) else entryTab(reply, tab)
            val nodes = ArrayDeque<Map<String, Any?>>()
            section?.let(nodes::addLast)
            while (nodes.isNotEmpty()) {
                val node = nodes.removeFirst()
                Json.optObj(node["rec_filter_info"])?.let { add(Json.stringify(it)) }
                Json.optObj(Json.optObj(node["cell_extra_data"])?.get("rec_filter_info"))?.let { add(Json.stringify(it)) }
                rows(node["cell_data"]).forEach(nodes::addLast)
                rows(node["video_data"]).forEach(nodes::addLast)
                Json.optObj(node["video_detail"])?.let(nodes::addLast)
            }
        }

        internal fun cellFlowWire(reply: Map<String, Any?>, tab: GuessTab = GuessTab.RECOMMEND): GuessFlow? {
            val root = entryTab(reply, tab) ?: return null
            val requireFlags = tab == GuessTab.RECOMMEND
            if (!Json.optBool(root["bottom_unlimited"], !requireFlags) ||
                Json.optInt(root["client_template"], if (requireFlags) -1 else 7) != 7) return null
            // Preserve the recommendation tab's first-cell rule, even on an empty first page.
            // The comic tab can start with a non-video header that has its own cell ID.
            val cells = rows(root["cell_data"])
            val content = when (tab) {
                GuessTab.RECOMMEND -> cells.firstOrNull()
                GuessTab.LIVE_ACTION, GuessTab.COMIC -> cells.firstOrNull { cell ->
                    cards(cell).any { rows(it["video_data"]).isNotEmpty() }
                }
            } ?: return null
            val cellId = numericId(content["cell_id_str"], content["cell_id"]) ?: return null
            val planId = numericId(root["bookstore_id"]) ?: return null
            val version = Json.optStr(root["version_tag"]).trim()
            if (version.length > 4096 || version.any { it.code < 32 }) return null
            return GuessFlow(cellId, planId, version)
        }

        /** Parse the selected tab or one continuation directly from the wire tree. */
        internal fun parseWire(reply: Map<String, Any?>, cell: Boolean, tab: GuessTab = GuessTab.RECOMMEND): GuessBatch {
            val code = Json.optInt(reply["code"], -1)
            if (code != 0) throw AccountProtocolException(
                "${tab.label}${if (cell) "续刷" else ""}暂不可用（错误码 $code），请稍后刷新", code,
            )
            val session: String
            val rootCells: List<Map<String, Any?>>
            if (cell) {
                val data = Json.optObj(reply["data"]) ?: throw AccountProtocolException("${tab.label}续刷数据格式已变化")
                val view = Json.optObj(data["cell_view"]) ?: throw AccountProtocolException("${tab.label}续刷单元缺失")
                // Continuations usually omit tab_type. Reject a conflicting echo before advancing the cursor.
                for (node in listOf(data, view)) {
                    val returnedTab = Json.optStr(node["tab_type"]).trim()
                    if (returnedTab.isNotEmpty() && returnedTab != tab.value)
                        throw AccountProtocolException("${tab.label}续刷频道不匹配，请刷新")
                }
                session = Json.optStr(data["session_id"]).trim()
                rootCells = listOf(view)
            } else {
                val root = entryTab(reply, tab) ?: throw AccountProtocolException("${tab.label}数据格式已变化")
                session = Json.optStr(root["session_id"]).trim()
                rootCells = rows(root["cell_data"])
            }
            if (session.length > 4096 || session.any { it == '\r' || it == '\n' || it.code < 32 })
                throw AccountProtocolException("${tab.label}分页标记无效")

            val seenIds = LinkedHashSet<String>()
            val items = ArrayList<GuessCard>()
            var served = 0
            for (cellObj in rootCells) {
                val cellShowType = Json.optInt(cellObj["show_type"], 0)
                for (cardObj in cards(cellObj)) {
                    val showType = Json.optInt(cardObj["show_type"], cellShowType).takeIf { it > 0 } ?: 407
                    val cardRecFilter = filterRecord(cardObj)
                    val cardRecInfo = Json.optStr(cardObj["recommend_info"]).trim()
                    for (videoObj in rows(cardObj["video_data"])) {
                        served++
                        val detail = Json.optObj(videoObj["video_detail"]) ?: emptyMap()
                        val id = numericId(detail["series_id"], videoObj["series_id"], detail["book_id"], videoObj["book_id"])
                            ?: continue
                        val title = Json.optStr(detail["series_title"]).trim()
                            .ifBlank { Json.optStr(videoObj["series_title"]).trim() }
                            .ifBlank { Json.optStr(detail["book_name"]).trim() }
                            .ifBlank { Json.optStr(videoObj["book_name"]).trim() }
                            .ifBlank { Json.optStr(detail["title"]).trim() }
                            .ifBlank { Json.optStr(videoObj["title"]).trim() }
                        if (!id.matches(SERIES_ID) || title.isBlank() || !seenIds.add(id)) continue
                        val row = if (detail.isNotEmpty()) detail else videoObj
                        val cover = cleanUrl(Json.optStr(row["series_cover"]).trim().ifBlank { Json.optStr(row["cover"]).trim() })
                        val intro = Json.optStr(row["series_intro"]).trim().ifBlank { Json.optStr(row["video_desc"]).trim() }
                        val episodeCount = Json.optInt(row["episode_cnt"], 0).coerceAtLeast(0)
                        val firstVid = if (requiresCatalogue(cardObj) || requiresCatalogue(videoObj) || requiresCatalogue(detail)) ""
                            else extractFirstEpisodeVid(videoObj, detail)
                        val recFilter = filterRecord(videoObj) ?: filterRecord(detail) ?: cardRecFilter
                        val groupId = numericId(videoObj["recommend_group_id"], detail["recommend_group_id"],
                            recFilter?.get("rec_group_id")) ?: id.takeIf { tab == GuessTab.RECOMMEND }
                        val impression = groupId?.let {
                            val recInfo = Json.optStr(videoObj["recommend_info"]).trim()
                                .ifBlank { Json.optStr(detail["recommend_info"]).trim() }
                                .ifBlank { cardRecInfo }
                            val contentType = Json.optInt(row["content_type"], Json.optInt(videoObj["content_type"], 1))
                                .takeIf { it > 0 } ?: 1
                            GuessImpression(it, recInfo, contentType, showType)
                        }
                        items += GuessCard(Series(id, title, cover, intro), episodeCount, impression, firstVid,
                            filterInfo = recFilter?.let { Json.stringify(it) },
                            studio = Json.optStr(videoObj["copyright"]).trim().ifBlank { Json.optStr(detail["copyright"]).trim() })
                    }
                }
            }
            return GuessBatch(items, session, served = served)
        }

        internal fun cellFlow(result: JSONObject, tab: GuessTab = GuessTab.RECOMMEND): GuessFlow? =
            cellFlowWire(parseReply(result.toString()), tab)

        internal fun parseCell(result: JSONObject, tab: GuessTab = GuessTab.RECOMMEND): GuessBatch =
            parseWire(parseReply(result.toString()), cell = true, tab = tab)

        internal fun parse(result: JSONObject, tab: GuessTab = GuessTab.RECOMMEND): GuessBatch =
            parseWire(parseReply(result.toString()), cell = false, tab = tab)
    }
}
