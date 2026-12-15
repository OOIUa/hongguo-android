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
    fun pastingAnInternationalPhoneSelectsTheRegionBeforeMainlandLengthLimits() {
        for (selected in listOf("86", "886", "852")) {
            for (raw in listOf("+886 912-345-678", "00886912345678", "+886912345678")) {
                assertEquals("886" to "912345678", regionalPhoneInput(raw, selected))
            }
            for (raw in listOf("+886 (09)12-345-678", "00886 0912 345 678")) {
                val (code, digits) = regionalPhoneInput(raw, selected)
                assertEquals("886", code)
                assertEquals("0912345678", digits)
                assertEquals("+886 0912345678", PhoneLogin.parse(formattedPhoneForSend(digits, code)))
            }
        }
        assertEquals("86" to "13800138000", regionalPhoneInput("+86 138-0013-8000", "886"))
        assertEquals("86" to "13800138000", regionalPhoneInput("138001380009", "86"))
        assertEquals("13800138000", formattedPhoneForSend("13800138000", "86"))
    }

    @Test
    fun localNumbersAndRegionChangesKeepAllDigitsAndAvoidDuplicateCountryCodes() {
        for (local in listOf("912345678", "0912345678")) {
            assertEquals("886" to local, regionalPhoneInput(local, "886"))
            assertEquals("886" to local, regionalPhoneInput("886$local", "886"))
            // The bare prefix may be pasted before opening the region picker.
            val (_, draft) = regionalPhoneInput("886$local", "86")
            assertEquals(local, regionalPhoneDigits(draft, "886"))
        }
        assertEquals("85212345", regionalPhoneDigits("85212345", "852"))
        val longNumber = "1234567890123"
        assertEquals(longNumber, regionalPhoneDigits(longNumber, "86"))
        val carried = "1380013800012"
        assertEquals("86" to carried.dropLast(1), regionalPhoneInput(carried.dropLast(1), "86", previous = carried))
        assertFalse(isValidRegionalPhone(longNumber, "86"))
        assertEquals(longNumber, regionalPhoneDigits(longNumber, "852"))
        assertFalse(isValidRegionalPhone(longNumber, "852"))
        val (region, unrecognized) = regionalPhoneInput("+354 765 4321", "886")
        assertFalse(isValidRegionalPhone(unrecognized, region))
        assertEquals("7654321", regionalPhoneDigits(unrecognized, "354"))
    }

    @Test
    fun internationalRegionsSharePhoneLengthRulesIncludingCustomCountryCodes() {
        assertEquals(PhoneLogin.internationalLengths.keys + "86", PhoneRegions.map { it.code }.toSet())
        for ((region, limits) in PhoneLogin.internationalLengths) {
            assertFalse(region, isValidRegionalPhone("9".repeat(limits.first - 1), region))
            assertTrue(region, isValidRegionalPhone("9".repeat(limits.first), region))
            assertTrue(region, isValidRegionalPhone("9".repeat(limits.last), region))
            assertFalse(region, isValidRegionalPhone("9".repeat(limits.last + 1), region))
        }
        assertEquals(9..10, PhoneLogin.internationalLength("886"))
        assertTrue(isValidRegionalPhone("123456789012", "354"))
        assertFalse(isValidRegionalPhone("1234567890123", "354"))
        assertFalse(isValidRegionalPhone("123456789", "0886"))
        assertFalse(isValidRegionalPhone("123456789", "12345"))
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
