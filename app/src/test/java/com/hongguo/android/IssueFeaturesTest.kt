package com.hongguo.android

import com.hongguo.account.protocol.CloudAccountClient
import com.hongguo.account.protocol.PhoneLogin
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IssueFeaturesTest {

    @Test
    fun danmakuBlocklistParsesDeduplicatesCapsAndMatchesCaseInsensitive() {
        val parsed = DanmakuPrefs.parseBlockedInput("剧透，Spoiler、水军; 剧透\n\n广告")
        assertEquals(listOf("剧透", "Spoiler", "水军", "剧透", "广告"), parsed)

        val normalized = DanmakuPrefs.normalizeBlockedWords(parsed + listOf("SPOILER", "  "))
        assertEquals(listOf("剧透", "Spoiler", "水军", "广告"), normalized)

        assertTrue(DanmakuPrefs.isBlocked("这里有个大剧透！", normalized))
        assertTrue(DanmakuPrefs.isBlocked("no spoiler please", normalized))
        assertFalse(DanmakuPrefs.isBlocked("好好看啊", normalized))

        val encoded = DanmakuPrefs.encodeBlockedWords(normalized)
        assertEquals(normalized, DanmakuPrefs.decodeBlockedWords(encoded))

        val overLimit = (1..250).map { "word$it" }
        val capped = DanmakuSettings(blockedWords = overLimit).normalized().blockedWords
        assertEquals(DanmakuPrefs.MAX_BLOCKED_WORDS, capped.size)
        assertEquals("word1", capped.first())
        assertEquals("word200", capped.last())
    }

    @Test
    fun searchHistoryRecordsNewestFirstDeduplicatesAndCapsAt15() {
        var history = emptyList<String>()
        for (i in 1..20) {
            history = recordSearchHistory(history, "关键词$i")
        }
        assertEquals(15, history.size)
        assertEquals("关键词20", history.first())
        assertEquals("关键词6", history.last())

        val promoted = recordSearchHistory(history, " 关键词10 ")
        assertEquals(15, promoted.size)
        assertEquals("关键词10", promoted.first())
        assertEquals(1, promoted.count { it == "关键词10" })
    }

    @Test
    fun internationalPhoneRegionsParseValidateAndMask() {
        assertEquals("91234567", regionalPhoneDigits("+852 9123-4567", "852"))
        assertTrue(isValidRegionalPhone("91234567", "852"))
        assertFalse(isValidRegionalPhone("1234", "852"))
        assertEquals("+852 91234567", formattedPhoneForSend("91234567", "852"))
        assertEquals("+852 912****4567", PhoneLogin.mask(PhoneLogin.parse("+852 91234567")))
        assertEquals("138****8000", PhoneLogin.mask(PhoneLogin.parse("13800138000")))
        assertEquals("+1 415****0199", PhoneLogin.mask(PhoneLogin.parse("+1 4155550199")))
    }

    @Test
    fun releaseLabelIncludesClockTimeWhenPresentAndHeadingComputesCountdown() {
        // 2026-11-20 12:00:00 +08:00
        val now = 1_795_147_200_000L
        // 2026-11-21 10:30:00 +08:00 -> +10h30m from midnight 1_795_190_400_000L
        val atTenThirty = 1_795_190_400_000L + (10 * 3600 + 30 * 60) * 1000L
        assertEquals("预计11月21日 10:30上线", releaseLabel("", atTenThirty, now))
        assertEquals("明日上线 · 11月21日", releaseDateHeading("", atTenThirty, now))
        assertEquals("今日上线 · 11月20日", releaseDateHeading("", now, now))
        assertEquals("上线时间待公布", releaseDateHeading("", 0L, now))
    }

    @Test
    fun parseReservationsExtractsNestedScheduleTimeAndSubInfo() {
        val raw = JSONObject().put(
            "data",
            JSONObject().put(
                "subscribe_items",
                JSONArray().put(
                    JSONObject()
                        .put("item_id", "7701234567890")
                        .put("name", "测试待上线短剧")
                        .put("is_online", false)
                        .put(
                            "subscribe_data",
                            JSONObject()
                                .put("series_id", "7701234567890")
                                .put("title", "测试待上线短剧")
                                .put("schedule_publish_time", 1_795_190_400L)
                                .put("sub_info", "预计11月21日上线"),
                        ),
                ),
            ),
        )
        val rows = CloudAccountClient.parseReservations(raw, online = false)
        assertEquals(1, rows.size)
        assertEquals(1_795_190_400_000L, rows[0].publishAt)
        assertEquals("预计11月21日上线", rows[0].publishText)
    }
}
