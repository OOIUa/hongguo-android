package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class WatchHeatmapTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun heatmapShowsStatsAndLetsTheUserInspectPastDays() {
        val today = LocalDate.of(2026, 12, 9)
        val stats = WatchStatsSnapshot(mapOf(
            today to 5 * 60_000L,
            today.minusDays(1) to 20 * 60_000L,
            today.minusDays(2) to 10 * 60_000L,
        ))
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                WatchHeatmapCard(stats = stats, today = today)
            }
        }

        compose.onNodeWithTag("my_watch_heatmap").assertExists()
        compose.onNodeWithText("观看热力图").assertExists()
        compose.onNodeWithText("今日 5分钟").assertExists()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("今天 · 5分钟")

        compose.onNodeWithTag("my_watch_heatmap_cell_106").performClick()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("昨天 · 20分钟")
        compose.onNodeWithTag("my_watch_heatmap_today").assertExists().performClick()
        compose.onNodeWithTag("my_watch_heatmap_day").assertTextContains("今天 · 5分钟")

        compose.onNodeWithTag("my_watch_heatmap_next").assertIsNotEnabled()
        compose.onNodeWithTag("my_watch_heatmap_cell_108").assertHasNoClickAction()
    }
}
