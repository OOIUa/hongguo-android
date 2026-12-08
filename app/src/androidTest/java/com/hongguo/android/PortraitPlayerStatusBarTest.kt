package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortraitPlayerStatusBarTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun hidesOnlyStatusBarOnEntryAndAfterClosingMore() {
        val detail = DramaDetail("status-bar-fixture", "状态栏测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true, portraitHideStatusBar = true)
        var showPlayer by mutableStateOf(false)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) {
                    if (showPlayer) EpisodePlayerScreen(state, model)
                }
            }
        }
        compose.waitUntil(8_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        }
        awaitSystemBars(statusBarVisible = true)

        compose.runOnIdle { showPlayer = true }
        val more = compose.onNodeWithTag("player_more")
        more.assertIsDisplayed()
        awaitSystemBars(statusBarVisible = false)

        more.performClick()
        val sheet = compose.onNodeWithTag("player_more_sheet")
        sheet.assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
        sheet.assertDoesNotExist()
        awaitSystemBars(statusBarVisible = false)

        compose.runOnIdle { showPlayer = false }
        awaitSystemBars(statusBarVisible = true)
    }

    @Test fun fullScreenRotationHidesBothBarsAndRestoresPortraitImmersive() {
        val detail = DramaDetail("rotation-fixture", "全屏切换测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true, portraitHideStatusBar = true)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
            }
        }
        awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
        awaitSystemBars(statusBarVisible = false)

        compose.activityRule.scenario.onActivity { it.requestPlayerFullScreen(true) }
        awaitOrientation(Configuration.ORIENTATION_LANDSCAPE)
        awaitSystemBars(statusBarVisible = false, navigationBarVisible = false)

        compose.onNodeWithTag("player_exit_full_screen").assertIsDisplayed().performClick()
        awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
        awaitSystemBars(statusBarVisible = false)
    }

    private fun awaitOrientation(orientation: Int) {
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == orientation }
    }

    private fun awaitSystemBars(statusBarVisible: Boolean, navigationBarVisible: Boolean = true) {
        compose.waitUntil(5_000) {
            compose.runOnIdle {
                val insets = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                insets != null && insets.isVisible(WindowInsetsCompat.Type.statusBars()) == statusBarVisible &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars()) == navigationBarVisible
            }
        }
    }
}
