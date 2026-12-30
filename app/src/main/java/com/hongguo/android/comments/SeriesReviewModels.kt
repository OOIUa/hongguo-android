// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.comments

import com.hongguo.account.protocol.str
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One series-level review shown on the drama's detail page. */
data class SeriesReview(
    val id: String,
    val author: String,
    val text: String,
    /** Server timestamp in seconds; 0 when the payload carries none. */
    val createdAt: Long,
    val likes: Long,
    /** The reviewer's score, normally 0..10; 0 when absent. */
    val score: Double,
)

/** One page of series reviews plus the server's continuation cursor. */
data class SeriesReviewPage(
    val items: List<SeriesReview>,
    val total: Int?,
    val nextOffset: Int,
    val hasMore: Boolean,
)

/** The website's series-scoped comments have their own total and cursor, independent of episode comments. */
internal object SeriesReviewPages {
    private const val MAX_TEXT = 2000
    private const val MAX_OFFSET = 1_000_000
    private val ID = Regex("[0-9]{6,30}")

    fun validate(seriesId: String, offset: Int) {
        require(seriesId.matches(ID) && seriesId.any { it != '0' }) { "剧集编号无效" }
        require(offset in 0..MAX_OFFSET) { "评论页码无效" }
    }

    fun parse(root: JSONObject, seriesId: String, offset: Int): SeriesReviewPage {
        validate(seriesId, offset)
        if (root.opt("isSuccess") != true) throw IOException("剧评请求失败")
        val data = root.optJSONObject("data") ?: throw IOException("剧评数据缺失")
        if (!matches(root, seriesId) || !matches(data, seriesId)) throw IOException("剧评与当前剧集不符")
        val hasMore = data.opt("has_more") as? Boolean ?: throw IOException("剧评分页状态缺失")
        // Only total_count counts series reviews. Neither the voter count nor the loaded rows do.
        val total = data.str("total_count").toIntOrNull()?.takeIf { it >= 0 }
        val rows = data.optJSONArray("items")
            ?: if (data.isNull("items") && total == 0 && !hasMore) JSONArray() else throw IOException("剧评列表缺失")
        if (rows.length() > 50) throw IOException("剧评列表超出单页上限")
        val seen = HashSet<String>()
        val items = ArrayList<SeriesReview>()
        for (index in 0 until rows.length()) {
            val row = rows.optJSONObject(index) ?: continue
            if (!matches(row, seriesId)) continue
            val id = row.str("id")
            if (!id.matches(ID) || id.all { it == '0' }) continue
            val text = (row.opt("content") as? String)?.trim()?.take(MAX_TEXT).orEmpty()
            if (text.isEmpty() || !seen.add(id)) continue
            val created = row.str("create_time").toLongOrNull()?.coerceAtLeast(0L) ?: 0L
            items += SeriesReview(
                id = id,
                author = (row.opt("user_name") as? String)?.trim()?.take(60).orEmpty().ifEmpty { "红果用户" },
                text = text,
                createdAt = if (created > 10_000_000_000L) created / 1000 else created,
                likes = row.str("digg_count").toLongOrNull()?.coerceAtLeast(0L) ?: 0L,
                score = row.optDouble("rating").takeIf { it in 1.0..10.0 } ?: 0.0,
            )
        }
        val next = if (data.isNull("next_offset")) offset + rows.length() else data.str("next_offset").toIntOrNull() ?: offset
        val progressed = rows.length() > 0 && next in (offset + 1)..MAX_OFFSET
        return SeriesReviewPage(
            items = items,
            total = total,
            nextOffset = if (progressed) next else offset,
            hasMore = hasMore && progressed,
        )
    }

    private fun matches(value: JSONObject, seriesId: String): Boolean =
        (value.isNull("series_id") || value.str("series_id") == seriesId) &&
            (value.isNull("group_id") || value.str("group_id") == seriesId) &&
            (value.isNull("scope") || value.str("scope") == "series")
}

/** Solid badge tiers for the score shown in place of an avatar. */
internal enum class ReviewScoreTier { GRAY, YELLOW, ORANGE, RED }

/** Display helpers are pure so they can be checked on the JVM. */
internal object SeriesReviewFormat {
    private val AUTO_NAME = Regex("^用户(\\d+)$")

    /** 1–4 gray, 5–6 yellow, 7–8 orange, 9–10 red. */
    fun scoreTier(score: Double): ReviewScoreTier = when {
        score >= 9.0 -> ReviewScoreTier.RED
        score >= 7.0 -> ReviewScoreTier.ORANGE
        score >= 5.0 -> ReviewScoreTier.YELLOW
        else -> ReviewScoreTier.GRAY
    }

    /** Shorten auto-generated user names while keeping the last four digits. */
    fun displayName(author: String): String {
        val name = author.trim()
        val match = AUTO_NAME.matchEntire(name) ?: return name
        return "红果用户 ${match.groupValues[1].takeLast(4)}"
    }

    fun score(value: Double): String =
        if (!value.isFinite() || value <= 0.0) "" else DecimalFormat("0.#").format(value)

    /** Detail-page counters: 8480 万, 59 万; the caller adds the metric name. */
    fun compactWan(value: Long): String {
        if (value <= 0L) return ""
        return when {
            value >= 100_000_000L -> "${(value + 50_000_000L) / 100_000_000L} 亿"
            value >= 10_000L -> "${(value + 5_000L) / 10_000L} 万"
            else -> value.toString()
        }
    }

    fun time(seconds: Long, nowSeconds: Long = System.currentTimeMillis() / 1000L): String {
        if (seconds <= 0L) return ""
        val diff = (nowSeconds - seconds).coerceAtLeast(0L)
        return when {
            diff < 60L -> "刚刚"
            diff < 3_600L -> "${diff / 60L} 分钟前"
            diff < 86_400L -> "${diff / 3_600L} 小时前"
            diff < 86_400L * 30L -> "${diff / 86_400L} 天前"
            else -> SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(seconds * 1000L))
        }
    }
}
