// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class WatchHeatmapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val today = LocalDate.of(2026, 12, 9)
    private val stats = WatchStatsSnapshot(mapOf(
        today to 5 * 60_000L,
        today.minusDays(1) to 20 * 60_000L,
        today.minusDays(2) to 10 * 60_000L,
        today.minusWeeks(1) to 60 * 60_000L,
    ))

    @Test fun heatmapShowsStatsAndLetsTheUserInspectPastDays() {
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                WatchStatsContent(stats, today, onBack = {})
            }
        }
        compose.onNodeWithTag("watch_stats_today").assertTextContains("5分钟")
        compose.onNodeWithText("35分钟").assertExists()
        compose.onNodeWithText("3 天").assertExists()
        compose.onNodeWithText("1小时35分钟").assertExists()
        compose.onNodeWithTag("my_watch_heatmap_next").assertIsNotEnabled()
        compose.onNodeWithTag("my_watch_heatmap_cell_108").assertHasNoClickAction()
        compose.onNodeWithTag("my_watch_heatmap_cell_106").performScrollTo().performClick()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("20分钟")
        compose.onNodeWithTag("my_watch_heatmap_previous").performScrollTo().performClick()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("10分钟")
        compose.onNodeWithTag("my_watch_heatmap_next").performClick()
        compose.onNodeWithTag("my_watch_heatmap_cell_106").assertIsSelected()
        compose.onNodeWithTag("my_watch_heatmap_cell_0").performScrollTo().performClick()
        compose.onNodeWithTag("my_watch_heatmap_previous").assertIsNotEnabled()
        compose.onNodeWithTag("my_watch_heatmap_today").performScrollTo().performClick()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("5分钟")
        compose.onNodeWithText("仅记录在本机").assertDoesNotExist()
    }

    @Test fun narrowEmptyScreenKeepsTheLastColumnSelectableWithoutAFooter() {
        compose.setContent {
            HongguoTheme(applyToWindow = false, dark = true) {
                Box(Modifier.widthIn(max = 280.dp)) {
                    WatchStatsContent(WatchStatsSnapshot(), today, onBack = {})
                }
            }
        }
        compose.onNodeWithTag("watch_stats_today").assertTextContains("0分钟")
        compose.onNodeWithTag("my_watch_heatmap_cell_107").assertIsSelected()
        compose.onNodeWithTag("my_watch_heatmap_cell_106").performScrollTo().performClick().assertIsSelected()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("未观看")
        compose.onNodeWithText("仅记录在本机").assertDoesNotExist()
        compose.onNodeWithText("含首页试看", substring = true).assertDoesNotExist()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun televisionMovesByDayAndWeekAndCanReturnToToday() {
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                WatchStatsContent(stats, today, onBack = {}, television = true)
            }
        }
        val grid = compose.onNodeWithTag("my_watch_heatmap")
        grid.performKeyInput { pressKey(Key.DirectionLeft) }
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("1小时")
        grid.performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("my_watch_heatmap_cell_99").assertIsSelected()
        grid.performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("20分钟")
        grid.performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("my_watch_heatmap_cell_107").assertIsSelected()
        grid.performKeyInput { pressKey(Key.DirectionLeft) }
        grid.performKeyInput { pressKey(Key.Enter) }
        compose.onNodeWithTag("my_watch_heatmap_cell_107").assertIsSelected()
    }
}
