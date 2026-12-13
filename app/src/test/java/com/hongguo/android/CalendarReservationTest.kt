package com.hongguo.android

import com.hongguo.account.protocol.Series
import com.hongguo.account.protocol.UpcomingRankEntry
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CalendarReservationTest {
    private fun eligible(tags: String, id: String = "7500000000000000001") =
        UpcomingRankEntry(Series(id, "测试", tags = tags), 1, "", "").isLiveActionReservation()

    @Test fun onlyExplicitLiveActionCardsUseTheCalendarRequest() {
        assertTrue(eligible("真人剧 · 古装 · 都市"))
        assertTrue(eligible("真人剧"))
        for (tags in listOf("", "都市", "漫剧", "AI剧", "都市 · 真人剧", "真人剧 · AI剧", "真人剧 · 漫剧")) {
            assertFalse(tags, eligible(tags))
        }
    }

    @Test fun invalidOrLossyIdsDoNotOfferAWrite() {
        for (id in listOf("", "0", "-1", "01", "1.0", "9223372036854775808")) {
            assertFalse(id, eligible("真人剧", id))
        }
    }
}
