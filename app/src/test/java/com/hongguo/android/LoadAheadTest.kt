package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadAheadTest {
    private val ready = FeedState(items = listOf(DramaCard("1", "剧", "", 1, "")), hasMore = true, loaded = true)

    @Test fun loadsOnlyWithinTheReadAheadDistance() {
        assertTrue(shouldLoadAhead(ready, LoadAheadItems))
        assertTrue(shouldLoadAhead(ready, 0))
        assertFalse(shouldLoadAhead(ready, LoadAheadItems + 1))
    }

    @Test fun preloadsOnlyTheCoversBelowTheVisiblePosition() {
        val items = (0 until 20).map { DramaCard("$it", "剧", if (it == 12) "" else "c$it", 1, "") }
        assertEquals((10 until 19).map { "c$it" }.filter { it != "c12" }, upcomingCovers(items, 10))
        assertTrue(upcomingCovers(items, 0).isEmpty())
        assertEquals("c0", upcomingCovers(items, 500).first())
    }

    @Test fun recommendationFollowsLastVisibleDramaInFeedOrderIncludingRankedHeader() {
        val items = (0 until 10).map { DramaCard("id$it", "剧", "", 1, "") }
        assertEquals(items[5], nextRecommendationAfterVisible(items, listOf("search", "id4", "heading")))
        assertEquals(items[8], nextRecommendationAfterVisible(items, listOf("id7", "id5", "id6")))
        assertNull(nextRecommendationAfterVisible(items, listOf("heading", "footer")))
        assertNull(nextRecommendationAfterVisible(items, listOf("id9", "footer")))
    }

    @Test fun doesNotRequestWhileBusyFinishedEmptyOrFailed() {
        assertFalse(shouldLoadAhead(ready.copy(loadingMore = true), 0))
        assertFalse(shouldLoadAhead(ready.copy(loading = true), 0))
        assertFalse(shouldLoadAhead(ready.copy(hasMore = false), 0))
        assertFalse(shouldLoadAhead(ready.copy(items = emptyList()), 0))
        assertFalse("a failed page waits for the retry button", shouldLoadAhead(ready.copy(error = "失败"), 0))
    }

    @Test fun calendarRequestsEachNewCursorAtTheSameReadAheadDistance() {
        val firstPage = ready.copy(nextOffset = 18)
        assertEquals(18, calendarLoadAheadOffset(firstPage, 0))
        assertEquals(36, calendarLoadAheadOffset(firstPage.copy(nextOffset = 36), 0))
        assertNull(calendarLoadAheadOffset(firstPage, -1))
        assertNull(calendarLoadAheadOffset(firstPage.copy(loadingMore = true), 0))
        assertNull(calendarLoadAheadOffset(firstPage.copy(error = "失败"), 0))
        assertNull(calendarLoadAheadOffset(firstPage.copy(hasMore = false), 0))
    }
}
