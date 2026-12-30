// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.comments

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class SeriesReviewPagesTest {
    private val series = "7719494300257504318"
    private fun row(id: String = "7722222222222222222") = JSONObject()
        .put("id", id)
        .put("content", "好看")
        .put("user_name", "观众甲")
        .put("create_time", "1795461371")
        .put("digg_count", "3")
        .put("rating", 10)

    private fun payload(rows: JSONArray = JSONArray().put(row()), total: Any = "1479", hasMore: Boolean = true) =
        JSONObject().put("isSuccess", true).put("data", JSONObject()
            .put("total_count", total)
            .put("rating_count", 5061)
            .put("comment_cnt", 266)
            .put("has_more", hasMore)
            .put("next_offset", 20)
            .put("items", rows))

    @Test fun parsesWebsiteReviewsAndOnlyUsesTheSeriesReviewTotal() {
        val rows = JSONArray().put(row()).put(row("7722222222222222223")
            .put("user_name", "").put("create_time", 1_795_461_371_000L).put("digg_count", 12).put("rating", 11))
        val page = SeriesReviewPages.parse(payload(rows), series, 0)
        assertEquals(1479, page.total)
        assertEquals(20, page.nextOffset)
        assertTrue(page.hasMore)
        assertEquals(2, page.items.size)
        assertEquals(SeriesReview("7722222222222222222", "观众甲", "好看", 1_795_461_371L, 3, 10.0), page.items.first())
        assertEquals(SeriesReview("7722222222222222223", "红果用户", "好看", 1_795_461_371L, 12, 0.0), page.items.last())
        assertEquals(5338, SeriesReviewPages.parse(payload(total = 5338), series, 0).total)
    }

    @Test fun missingInvalidAndZeroCountsAreDistinct() {
        val sparse = payload()
        sparse.getJSONObject("data").remove("total_count")
        assertNull(SeriesReviewPages.parse(sparse, series, 0).total)
        for (bad in listOf(JSONObject.NULL, -1, 1.5, true, "5万", "999999999999999999999")) {
            assertNull(SeriesReviewPages.parse(payload(total = bad), series, 0).total)
        }
        val empty = payload(JSONArray(), total = "0", hasMore = false)
        for (value in listOf(JSONArray(), JSONObject.NULL, null)) {
            empty.getJSONObject("data").put("items", value)
            val page = SeriesReviewPages.parse(empty, series, 0)
            assertEquals(0, page.total)
            assertTrue(page.items.isEmpty())
            assertFalse(page.hasMore)
        }
    }

    @Test fun fallbackCursorUsesRawRowsEvenIfEveryRowWasFiltered() {
        val rows = JSONArray()
            .put(row().put("id", JSONObject.NULL))
            .put(row().put("group_id", "7719494300257504319"))
            .put(row().put("series_id", "7719494300257504319"))
            .put(row().put("content", "  "))
            .put(row().put("scope", "episode"))
        val response = payload(rows)
        response.getJSONObject("data").remove("next_offset")
        val filtered = SeriesReviewPages.parse(response, series, 20)
        assertEquals(25, filtered.nextOffset)
        assertTrue(filtered.items.isEmpty())
        assertTrue(filtered.hasMore)
        rows.put(row()).put(row())
        val mixed = SeriesReviewPages.parse(response, series, 20)
        assertEquals(27, mixed.nextOffset)
        assertEquals(1, mixed.items.size)
        assertEquals(1479, mixed.total)
    }

    @Test fun honoursTheServerCursorAndStopsOnAnInvalidCursorOrEmptyPage() {
        val response = payload()
        response.getJSONObject("data").put("next_offset", "40")
        assertEquals(40, SeriesReviewPages.parse(response, series, 20).nextOffset)
        for (invalid in listOf(0, 20, 1_000_001, false, "bad")) {
            response.getJSONObject("data").put("next_offset", invalid)
            val page = SeriesReviewPages.parse(response, series, 20)
            assertFalse(page.hasMore)
            assertEquals(20, page.nextOffset)
        }
        assertFalse(SeriesReviewPages.parse(payload(JSONArray()), series, 0).hasMore)
        assertFalse(SeriesReviewPages.parse(payload(hasMore = false), series, 0).hasMore)
    }

    @Test fun rejectsErrorsMalformedPagesAndWrongSeries() {
        fun reject(root: JSONObject) {
            assertThrows(IOException::class.java) { SeriesReviewPages.parse(root, series, 0) }
        }
        reject(JSONObject("""{"code":0,"data":{"comment_cnt":266,"comment":[]}}"""))
        reject(payload().put("isSuccess", false))
        reject(payload().put("isSuccess", "true"))
        reject(payload().put("data", JSONObject.NULL))
        for ((key, invalid) in listOf("series_id" to "7719494300257504319", "group_id" to "other", "scope" to "episode")) {
            reject(payload().put(key, invalid))
            reject(payload().apply { getJSONObject("data").put(key, invalid) })
        }
        for (invalid in listOf(null, JSONObject.NULL, "bad", JSONObject())) {
            reject(payload().apply { getJSONObject("data").put("items", invalid) })
            reject(payload().apply { getJSONObject("data").put("has_more", invalid) })
        }
        assertThrows(IllegalArgumentException::class.java) { SeriesReviewPages.parse(payload(), "abc", 0) }
    }

    @Test
    fun formatsRelativeTimesAndScores() {
        val now = 1_800_000_000L
        assertEquals("", SeriesReviewFormat.time(0, now))
        assertEquals("刚刚", SeriesReviewFormat.time(now - 5, now))
        assertEquals("3 分钟前", SeriesReviewFormat.time(now - 180, now))
        assertEquals("2 小时前", SeriesReviewFormat.time(now - 7_200, now))
        assertEquals("4 天前", SeriesReviewFormat.time(now - 4 * 86_400, now))
        assertTrue(SeriesReviewFormat.time(now - 40L * 86_400, now).matches(Regex("\\d{4}-\\d{2}-\\d{2}")))
        assertEquals("8.6", SeriesReviewFormat.score(8.6))
        assertEquals("10", SeriesReviewFormat.score(10.0))
        assertEquals("", SeriesReviewFormat.score(0.0))
        assertEquals("", SeriesReviewFormat.score(Double.NaN))
        assertEquals("8480 万", SeriesReviewFormat.compactWan(84_802_243))
        assertEquals("59 万", SeriesReviewFormat.compactWan(587_483))
        assertEquals("1 亿", SeriesReviewFormat.compactWan(100_000_000))
        assertEquals("9999", SeriesReviewFormat.compactWan(9_999))
        assertEquals("", SeriesReviewFormat.compactWan(0))
        assertEquals("红果用户 5538", SeriesReviewFormat.displayName("用户24875538"))
        assertEquals("红果用户 4230", SeriesReviewFormat.displayName("用户97844230"))
        assertEquals("红果用户 123", SeriesReviewFormat.displayName("用户123"))
        assertEquals("我不喜欢吃糖", SeriesReviewFormat.displayName("我不喜欢吃糖"))
        assertEquals(ReviewScoreTier.RED, SeriesReviewFormat.scoreTier(10.0))
        assertEquals(ReviewScoreTier.RED, SeriesReviewFormat.scoreTier(9.0))
        assertEquals(ReviewScoreTier.ORANGE, SeriesReviewFormat.scoreTier(8.9))
        assertEquals(ReviewScoreTier.ORANGE, SeriesReviewFormat.scoreTier(7.0))
        assertEquals(ReviewScoreTier.YELLOW, SeriesReviewFormat.scoreTier(6.9))
        assertEquals(ReviewScoreTier.YELLOW, SeriesReviewFormat.scoreTier(5.0))
        assertEquals(ReviewScoreTier.GRAY, SeriesReviewFormat.scoreTier(4.9))
        assertEquals(ReviewScoreTier.GRAY, SeriesReviewFormat.scoreTier(4.0))
        assertEquals(ReviewScoreTier.GRAY, SeriesReviewFormat.scoreTier(0.0))
    }
}
