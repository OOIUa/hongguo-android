// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.Series
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.DramaCard
import com.hongguo.android.DramaDetail
import com.hongguo.android.Episode
import com.hongguo.android.HongguoTheme
import com.hongguo.android.HongguoUiState
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvSeasonPickerTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val detail = DramaDetail("101", "测试剧第1季", "", "",
        (1..41).map { Episode((1000 + it).toString(), it, "第${it}集") })
    private val second = RelatedWork(Series("102", "测试剧第2季"), "第2季", upcoming = false,
        seasonNumber = 2, episodeCount = 20)
    private val events = mutableListOf<String>()

    private fun open(position: Int, player: Boolean, related: List<RelatedWork> = listOf(second)) {
        val account = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        val state = HongguoUiState(
            selectedCard = DramaCard(detail.id, detail.title, "", detail.episodes.size, ""),
            detail = detail, episodePosition = position, playerOpen = player, related = related,
        )
        var visible by mutableStateOf(true)
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                if (visible) TvEpisodeChooser(
                    state, account,
                    dismiss = { events.add("closed"); visible = false },
                    select = { events.add("episode:$it") },
                    playSeason = { source, work -> events.add("season:$source:${work.series.id}") },
                )
            }
        }
    }

    @Test fun detailRemoteSkipsCurrentSeasonAndClosesBeforeSwitching() {
        open(position = 0, player = false)
        compose.onNodeWithTag("season_selector").assertExists()
        compose.onNodeWithTag("season_1").assertExists()
        compose.onNodeWithTag("tv_episode_1").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("season_2").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("tv_episode_1").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("closed", "season:101:102"), events) }
    }

    @Test fun playerRemoteCanReachSeasonsFromTheLastRowOfAMiddlePage() {
        open(position = 39, player = true)
        for (number in listOf(40, 35, 30, 25)) {
            compose.onNodeWithTag("tv_episode_$number").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        }
        compose.onNodeWithTag("season_2").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("season_selector").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("closed", "season:101:102"), events) }
    }

    @Test fun singleSeasonKeepsCurrentPageAndEpisodeSelection() {
        open(position = 20, player = true, related = emptyList())
        compose.onNodeWithTag("season_selector").assertDoesNotExist()
        compose.onNodeWithTag("tv_episode_21").assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("tv_episode_22").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithTag("tv_episode_22").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("closed", "episode:21"), events) }
    }
}
