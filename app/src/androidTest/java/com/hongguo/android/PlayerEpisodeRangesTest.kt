// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerEpisodeRangesTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var selected by mutableIntStateOf(0)
    private var chosen = -1

    @Test fun thirtyEpisodesKeepTheSimpleGridAndCachedStatus() {
        showChooser(count = 30, current = 29)
        compose.onNodeWithTag("player_episode_ranges").assertDoesNotExist()
        val last = compose.onNodeWithTag("player_episode_29").assertIsDisplayed().assertIsSelected()
        assertEquals("已缓存", last.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        last.performClick()
        compose.runOnIdle { assertEquals(29, chosen) }
    }

    @Test fun sidePanelTracksCurrentEpisodeAndTheShortFinalRange() {
        showChooser(count = 64, current = 29, sidePanel = true)
        compose.onNodeWithTag("player_episode_range_0").assertTextEquals("1-30").assertIsSelected()
        compose.runOnIdle { selected = 30 }
        compose.onNodeWithTag("player_episode_range_1").assertTextEquals("31-60").assertIsSelected()
        compose.onNodeWithTag("player_episode_30").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("player_episode_range_2").assertTextEquals("61-64").performClick().assertIsSelected()
        compose.onNodeWithTag("player_episode_63").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(63, chosen) }
    }

    @Test fun longSeriesOpensAtCurrentRangeAndJumpsWithoutChangingPlayback() {
        showChooser(count = 274, current = 273)
        val tabs = compose.onNodeWithTag("player_episode_ranges")
        val grid = compose.onNodeWithTag("player_episode_list")
        compose.onNodeWithTag("player_episode_range_9").assertIsDisplayed().assertIsSelected().assertTextEquals("271-274")
        compose.onNodeWithTag("player_episode_273").assertIsDisplayed().assertIsSelected()
        tabs.performScrollToIndex(0)
        compose.onNodeWithTag("player_episode_range_1").performClick().assertIsSelected()
        val first = compose.onNodeWithTag("player_episode_30").assertIsDisplayed()
        assertEquals(grid.fetchSemanticsNode().boundsInRoot.top, first.fetchSemanticsNode().boundsInRoot.top, 1f)
        compose.runOnIdle { assertEquals(-1, chosen) }
        // Normal grid scrolling can still cross range boundaries without another tab click.
        grid.performScrollToIndex(240)
        compose.onNodeWithTag("player_episode_range_8").assertIsDisplayed().assertIsSelected()
        compose.onNodeWithTag("player_episode_241").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(241, chosen) }
    }

    @Test fun playedNumbersStayClickableAndRespectCurrentAndDownloadedStates() {
        val history = LibraryEntry(DramaCard("series", "选集测试", "", 5, ""), "ep4", 4, previousEpisodeIds = listOf("ep1", "ep5"))
        showChooser(count = 5, current = 3, history = history)
        fun status(i: Int): String? {
            val config = compose.onNodeWithTag("player_episode_$i").fetchSemanticsNode().config
            return if (SemanticsProperties.StateDescription in config) config[SemanticsProperties.StateDescription] else null
        }
        assertEquals("已播放", status(0))
        assertEquals(null, status(1))
        assertEquals(null, status(3))
        compose.onNodeWithTag("player_episode_3").assertIsSelected()
        assertEquals("已播放，已缓存", status(4))
        compose.onNodeWithTag("player_episode_0").performClick()
        compose.runOnIdle { assertEquals(0, chosen) }
    }

    private fun showChooser(count: Int, current: Int, sidePanel: Boolean = false, history: LibraryEntry? = null) {
        val episodes = (1..count).map { Episode("ep$it", it, "第 $it 集") }
        val detail = DramaDetail("series", "选集测试", "", "", episodes)
        selected = current
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                EpisodeChooser(
                    detail, selected, modifier = Modifier.width(280.dp).height(290.dp),
                    maxGridHeight = if (sidePanel) null else 110.dp,
                    downloadedEpisodeIds = setOf(episodes.last().id),
                    history = history,
                ) { chosen = it }
            }
        }
    }
}
