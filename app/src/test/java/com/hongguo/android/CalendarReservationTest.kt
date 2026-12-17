package com.hongguo.android

import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.protocol.Series
import com.hongguo.account.protocol.UpcomingRankEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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

    @Test fun confirmationIsBoundToAReadyGuestOrAnAuthenticatedOwner() {
        val guest = AccountState()
        val signedIn = guest.copy(sessionStatus = AccountSessionStatus.LOGGED_IN)
        val restoring = guest.copy(sessionStatus = AccountSessionStatus.RESTORING)
        val action = guest.reservationAction("11", null, "session", null, true)
        assertTrue(action.enabled)
        assertFalse(action.reserved)
        assertEquals("本机预约", action.label)
        assertFalse(guest.reservationAction("11", null, "session", null, false).enabled)
        assertFalse(guest.reservationAction("11", null, "session", "owner", true).enabled)
        assertFalse(restoring.reservationAction("11", null, "session", null, true).enabled)
        assertFalse(signedIn.reservationAction("11", null, "session", null, true).enabled)
        assertTrue(signedIn.reservationAction("11", null, "session", "owner", true).enabled)
    }

    @Test fun matchingReservationsUseTheirOriginalIdentifiersForCancellation() {
        val playable = DramaCard("22", "已上线作品", "", 12, "")
        val cloud = playable.copy(id = "reservation:11")
        val local = AccountState(
            sessionStatus = AccountSessionStatus.LOGGED_IN,
            localReservationIds = mapOf(playable.id to "11"),
        )
        val deviceOnly = local.reservationAction("11", playable, "session", "owner", true)
        assertEquals("本机", deviceOnly.sourceLabel)
        assertEquals("11", deviceOnly.localId)
        assertNull(deviceOnly.cloudCard)
        val merged = local.copy(cloudReservationCards = mapOf(playable.id to cloud))
        val both = merged.reservationAction(playable.id, playable, "session", "owner", true)
        assertTrue(both.enabled)
        assertEquals("本机和账号", both.sourceLabel)
        assertEquals("11", both.localId)
        assertSame(cloud, both.cloudCard)
        val writing = merged.copy(reservationBusyIds = setOf("11"))
        assertFalse(writing.reservationAction(playable.id, playable, "session", "owner", true).enabled)
        val cloudOnly = local.copy(localReservationIds = emptyMap())
            .reservationAction("11", cloud, "session", "owner", true)
        assertNull(cloudOnly.localId)
        assertSame(cloud, cloudOnly.cloudCard)
    }
}
