package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerMoreDanmakuTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsOpenAndScrollFromMoreInPortraitAndLandscape() {
        val detail = DramaDetail("danmaku-fixture", "弹幕设置测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true)
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
            }
        }

        for ((requested, expected) in listOf(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
        )) {
            compose.activityRule.scenario.onActivity { it.requestedOrientation = requested }
            compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }

            compose.onNodeWithTag("player_more").assertIsDisplayed().performTouchInput { click() }
            val settings = compose.onNodeWithTag("player_more_danmaku_settings")
            settings.performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_danmaku_panel").assertIsDisplayed()
            compose.onNodeWithTag("player_danmaku_tab_block").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_danmaku_block_input").performScrollTo().assertIsDisplayed()

            compose.onNodeWithText("返回").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            settings.performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithText("完成").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()
        }
    }
}
