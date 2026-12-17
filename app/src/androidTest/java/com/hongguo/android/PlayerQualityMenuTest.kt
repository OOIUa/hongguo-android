package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerQualityMenuTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun qualityChoicesInPortraitAndAutoRecoveryActionInLandscape() {
        val detail = DramaDetail("quality-fixture", "清晰度测试", "", "", listOf(Episode("1", 1, "第一集")))
        val screen = mutableStateOf(HongguoUiState(detail = detail, playerOpen = true))
        rotate(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT)
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(screen.value, model) }
            }
        }

        compose.onNodeWithTag("player_quality").assertDoesNotExist()
        compose.onNodeWithTag("player_more").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithTag("player_more_quality_auto").assertIsSelected()
        for (option in listOf("auto", "480p", "720p", "1080p")) {
            compose.onNodeWithTag("player_more_quality_$option").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithContentDescription("关闭").performScrollTo().assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()

        // Supply the state an unavailable stream would produce. The menu stays usable with no decoder.
        val error = "本集没有 1080p 片源"
        compose.runOnIdle { screen.value = screen.value.copy(playbackQuality = "1080p", playbackError = error) }
        compose.onNodeWithTag("player_more").performTouchInput { click() }
        compose.onNodeWithTag("player_more_quality_1080p").performScrollTo().assertIsSelected()
        compose.onNodeWithTag("player_more_quality_auto").assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithContentDescription("关闭").performScrollTo().performTouchInput { click() }

        rotate(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE)
        compose.onNodeWithTag("media_status").assertTextContains(error).assertIsDisplayed()
        openQuickMenu()
        for (option in listOf("auto", "1080p", "720p", "480p")) {
            compose.onNodeWithTag("player_quality_$option").performScrollTo().assertIsDisplayed()
        }
        compose.onNodeWithTag("player_quality_scrim").performTouchInput { click(Offset(width * .1f, height * .25f)) }
        compose.onNodeWithTag("player_quality_list").assertDoesNotExist()
        openQuickMenu()
        compose.onNodeWithTag("player_quality_1080p").assertIsSelected()
        compose.onNodeWithTag("player_quality_auto").performScrollTo().assertIsDisplayed().performTouchInput { click() }
        compose.onNodeWithTag("player_quality_list").assertDoesNotExist()
    }

    private fun openQuickMenu() {
        compose.onNodeWithTag("player_quality").assertIsDisplayed().performTouchInput { click() }
        val panel = compose.onNodeWithTag("player_quality_list").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val controls = compose.onNodeWithTag("player_quality").fetchSemanticsNode().boundsInRoot
        assertTrue("Quality menu must leave its button visible", panel.bottom <= controls.top)
        assertTrue("Quality picker should point at its button", controls.center.x in panel.left..panel.right)
    }

    private fun rotate(requested: Int, expected: Int) {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = requested }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }
        compose.waitForIdle()
    }
}
