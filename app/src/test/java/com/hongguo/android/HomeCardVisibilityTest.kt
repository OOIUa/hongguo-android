// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeCardVisibilityTest {
    private val home = FeedState(items = (1..8).map { DramaCard("$it", "剧$it", "", 1, "") }, loaded = true)

    @Test fun onlyActiveHomeChannelsReportCards() {
        val state = HongguoUiState(home = home)
        for (feed in listOf(HomeFeed.GUESS, HomeFeed.LIVE_ACTION, HomeFeed.COMIC)) {
            assertTrue(state.copy(homeFeed = feed).canReportHomeCards())
        }
        assertFalse(state.copy(homeFeed = HomeFeed.RECOMMEND).canReportHomeCards())
        assertFalse(state.copy(home = FeedState()).canReportHomeCards())
        assertFalse(state.copy(tab = AppTab.SEARCH).canReportHomeCards())
        assertFalse(state.copy(selectedCard = home.items.first()).canReportHomeCards())
        assertFalse(state.copy(playerOpen = true).canReportHomeCards())
        assertFalse(state.copy(themeOnboardingPending = true).canReportHomeCards())
    }

    @Test fun clippedRowsAndPostersUseFeedOrderAndExcludePrefetchAndHeaders() {
        val positions = buildMap<String, Int> {
            addVisibleCard("home_search", 0, 20, -4, 100)
            addVisibleCard("8", 100, 60, -4, 100)
            addVisibleCard("7", 75, 60, -4, 100)
            addVisibleCard("6", 30, 60, -4, 100)
            addVisibleCard("5", 20, 0, -4, 100)
            addVisibleCard("2", -24, 20, -4, 100)
            addVisibleCard("1", -20, 30, -4, 100)
        }
        assertEquals(listOf("1", "6", "7"), home.visibleCardIds(positions))
    }
}
