// SPDX-License-Identifier: GPL-3.0-only
// Adapted from tsukiyo-zero/hongguoTV kotlin-tv/core RelatedWorks.kt and ContentRepository.kt at f22bb3f (2026-11-03).
package com.hongguo.account.protocol

import java.io.InterruptedIOException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject

/** The 相关作品 cell of the reading plan: other seasons and same-IP works. Anonymous, signed and read-only. */
class RelatedWorksClient internal constructor(http: OkHttpClient, private val hosts: List<HttpUrl>) {
    constructor(http: OkHttpClient) : this(http, HOSTS.map { it.toHttpUrl() })
    private val transport = ProtocolTransport(http)

    fun cancelAll() = transport.cancelAll()

    fun related(id: String): List<RelatedWork> {
        require(id.matches(ID)) { "作品编号无效" }
        var failure: Exception? = null
        for (host in hosts) {
            try {
                return RelatedWorks.parse(parseObject(read(host, id)), id)
            } catch (cancelled: InterruptedIOException) {
                throw cancelled
            } catch (problem: AccountProtocolException) {
                failure = problem
            }
        }
        throw failure ?: AccountProtocolException("相关作品暂不可用")
    }

    private fun read(host: HttpUrl, id: String): String {
        val device = VendorConstants.registrationDevice().apply {
            put("device_id", ANONYMOUS_DEVICE_ID); put("iid", ANONYMOUS_INSTALL_ID)
            for (key in listOf("version_code", "manifest_version_code", "update_version_code", "pv_player")) put(key, "72232")
            put("version_name", "7.2.2.32")
        }
        val signed = Signer(device = device).sign(host.toString().trimEnd('/') + PATH, VendorConstants.queryDevice(device) + mapOf("scene" to "10",
            "from" to "detail_page_more_related", "book_id" to id, "new_search_middle_page" to "false",
            "bookstore_tab_type" to "0", "query_history_removed" to "false", "user_is_login" to "0", "bookstore_tab" to "0",
            "search_middle_page_version" to "0", "pad_column_detail" to "0", "hot_word_exchange" to "false",
            "device_level" to "3", "limit" to "0", "offset" to "0", "is_horizontal_screen" to "false",
            "reader_single_col_from_ip_strategy" to "false"))
        val request = Request.Builder().url(signed.url)
        signed.headers.forEach { (key, value) -> request.header(key, value) }
        return transport.execute(request.build()) { cloudResponse(it, RESPONSE_LIMIT) }
    }

    companion object {
        internal const val PATH = "/reading/bookapi/plan/v:version/"
        private const val ANONYMOUS_DEVICE_ID = "1905892595378490"
        private const val ANONYMOUS_INSTALL_ID = "1905892595382586"
        private const val RESPONSE_LIMIT = 8 * 1024 * 1024
        private val ID = Regex("[0-9]{1,30}")
        private val HOSTS = listOf("https://api5-normal-sinfonlinec.fqnovel.com", "https://api5-normal-hl.fqnovel.com",
            "https://api5-normal-lf.fqnovel.com")
    }
}

/** Only the current season has no related card. */
internal data class SeasonChoice(val number: Int, val work: RelatedWork?)

object RelatedWorks {
    /** Observed on 2026-11-04: 1004/1007 and 1/1002 are the on-line/upcoming pairs of the two playable drama families. */
    private val ONLINE_TYPES = setOf(1, 1004)
    private val UPCOMING_TYPES = setOf(1002, 1007)
    private val SEASON_DIGITS = Regex("第(\\d{1,3})[季部]")
    private val SEASON_CHINESE = Regex("第([一二两三四五六七八九十]{1,4})[季部]")
    private val SEASON_LABEL = Regex("""第[0-9零〇一二两三四五六七八九十百千万]+[季部]""")
    private val SAME_IP = Regex("""同\s*IP""", RegexOption.IGNORE_CASE)
    private const val MAX_SEASON = 999 // Same three-digit limit as SEASON_DIGITS.

    internal fun parseSeasonNumber(text: String): Int {
        SEASON_DIGITS.find(text)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it > 0 }?.let { return it }
        val cn = SEASON_CHINESE.find(text)?.groupValues?.get(1) ?: return 0
        return parseChineseNumber(cn)
    }

    private fun parseChineseNumber(text: String): Int {
        fun digit(c: Char): Int = when (c) {
            '一' -> 1; '二', '两' -> 2; '三' -> 3; '四' -> 4; '五' -> 5
            '六' -> 6; '七' -> 7; '八' -> 8; '九' -> 9; else -> -1
        }
        val ten = text.indexOf('十')
        if (ten < 0) return if (text.length == 1) digit(text[0]).coerceAtLeast(0) else 0
        val tens = when (ten) {
            0 -> 1
            1 -> digit(text[0]).takeIf { it > 0 } ?: return 0
            else -> return 0
        }
        val rest = text.substring(ten + 1)
        val ones = when (rest.length) {
            0 -> 0
            1 -> digit(rest[0]).takeIf { it > 0 } ?: return 0
            else -> return 0
        }
        return tens * 10 + ones
    }

    internal fun parse(root: JSONObject, currentId: String): List<RelatedWork> {
        if (root.optInt("code", -1) != 0) throw AccountProtocolException("相关作品暂不可用")
        val cells = root.optJSONArray("data") ?: throw AccountProtocolException("相关作品数据格式已变化")
        return cells.objects().filter { it.optInt("show_type") == 547 || it.str("cell_name") == "相关作品" }
            .flatMap { it.optJSONArray("video_data")?.objects().orEmpty() }
            .mapNotNull { row ->
                val id = row.str("series_id")
                val title = row.str("title")
                val type = row.optInt("content_type")
                val upcoming = type in UPCOMING_TYPES
                val episodes = row.optInt("episode_cnt").coerceAtLeast(0)
                if (id == currentId || !id.matches(Regex("[0-9]{1,30}")) || title.isBlank()) return@mapNotNull null
                if (!upcoming && (type !in ONLINE_TYPES || row.optBoolean("disable_play") || episodes == 0)) return@mapNotNull null
                val tag = row.optJSONObject("tag_info")?.str("text").orEmpty().trim()
                val rawIndex = row.str("season_index").toIntOrNull()?.takeIf { it in 1..MAX_SEASON }
                val seasonNumber = when {
                    SAME_IP.containsMatchIn(tag) -> 0
                    else -> parseSeasonNumber(tag).takeIf { it > 0 }
                        ?: rawIndex
                        ?: parseSeasonNumber(title)
                }
                val season = tag.ifBlank { seasonNumber.takeIf { it > 0 }?.let { "第${it}季" }.orEmpty() }
                RelatedWork(Series(id, title, cleanUrl(row.str("cover")), row.str("video_desc"),
                    if (upcoming) "待上线" else "全 $episodes 集"), season, upcoming, seasonNumber, episodes,
                    studio = row.str("copyright").trim())
            }.distinctBy { it.series.id }.take(30)
    }

    /** Zero means no label. Conflicting or invalid labels must not trigger gap inference. */
    private fun labelledSeason(text: String): Int? {
        var number = 0
        for (label in SEASON_LABEL.findAll(text)) {
            val parsed = parseSeasonNumber(label.value)
            if (parsed == 0 || (number != 0 && number != parsed)) return null
            number = parsed
        }
        return number
    }

    /** The plan omits the current work. With N distinct seasons, only one of 1..N+1 can be missing. */
    private fun inferredCurrent(numbers: Set<Int>): Int? {
        if (numbers.isEmpty() || numbers.size >= MAX_SEASON) return null
        val range = 1..(numbers.size + 1)
        if (numbers.any { it !in range }) return null
        return range.firstOrNull { it !in numbers }
    }

    internal fun seasonChoices(currentId: String, currentTitle: String, works: List<RelatedWork>): List<SeasonChoice> {
        val byId = mutableMapOf<String, Int>()
        val seasons = mutableMapOf<Int, RelatedWork>()
        for (work in works) {
            val id = work.series.id
            val number = work.seasonNumber
            if (id.isBlank() || id == currentId || number !in 1..MAX_SEASON || SAME_IP.containsMatchIn(work.season)) continue
            for (text in listOf(work.season, work.series.title)) {
                val label = labelledSeason(text) ?: return emptyList()
                if (label != 0 && label != number) return emptyList()
            }
            val previous = byId.put(id, number)
            if (previous != null) {
                if (previous != number) return emptyList()
                continue
            }
            if (seasons.put(number, work) != null) return emptyList()
        }
        if (seasons.isEmpty()) return emptyList()
        val label = labelledSeason(currentTitle) ?: return emptyList()
        val current = if (label > 0) label else inferredCurrent(seasons.keys) ?: return emptyList()
        if (current in seasons) return emptyList()
        return (seasons.keys + current).sorted().map { SeasonChoice(it, seasons[it]) }
    }

    /** Autoplay still requires the immediate successor of a single gap. */
    fun nextSeason(works: List<RelatedWork>): RelatedWork? {
        val seasons = works.filter { it.seasonNumber > 0 }.associateBy { it.seasonNumber }
        val current = inferredCurrent(seasons.keys) ?: return null
        return seasons[current + 1]
    }
}
