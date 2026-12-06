package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerLevelControlsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun sideButtonsAreLandscapeOnlyAndAdjustLevelsWithoutPaging() {
        val episodes = (1..2).map { Episode(it.toString(), it, "第 $it 集") }
        val detail = DramaDetail("levels-fixture", "亮度与音量测试", "", "", episodes)
        val state = HongguoUiState(detail = detail, playerOpen = true)
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent { HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) } }
        }

        val audio = requireNotNull(compose.activity.getSystemService(AudioManager::class.java))
        val stream = AudioManager.STREAM_MUSIC
        val maxVolume = audio.getStreamMaxVolume(stream)
        val initialVolume = audio.getStreamVolume(stream)
        val brightness = compose.onNodeWithTag("player_brightness")
        val brightnessSlider = compose.onNodeWithTag("player_brightness_slider")
        val volume = compose.onNodeWithTag("player_volume")
        val volumeSlider = compose.onNodeWithTag("player_volume_slider")
        try {
            rotate(landscape = false)
            brightness.assertDoesNotExist()
            volume.assertDoesNotExist()

            rotate(landscape = true)
            brightness.assertIsDisplayed().performTouchInput { click() }
            val level = .62f
            brightnessSlider.assertIsDisplayed().performSemanticsAction(SemanticsActions.SetProgress) { it(level) }
            compose.runOnIdle { assertEquals(level, compose.activity.window.attributes.screenBrightness, .001f) }

            volume.assertIsDisplayed().performTouchInput { click() }
            brightnessSlider.assertDoesNotExist()
            volumeSlider.assertIsDisplayed()
            if (!audio.isVolumeFixed && maxVolume > 0) {
                val currentVolume = audio.getStreamVolume(stream)
                val targetVolume = if (currentVolume > 0) currentVolume - 1 else 1
                volumeSlider.performSemanticsAction(SemanticsActions.SetProgress) { it(targetVolume.toFloat() / maxVolume) }
                compose.waitUntil(3_000) { audio.getStreamVolume(stream) == targetVolume }
            }

            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            volumeSlider.assertDoesNotExist()

            brightness.assertIsDisplayed().performTouchInput { click() }
            brightnessSlider.performTouchInput { swipeUp(startY = center.y, endY = -height * 2f) }
            compose.onNodeWithText("第 1 集 / 共 2 集").assertIsDisplayed()

            volume.performTouchInput { click() }
            volumeSlider.assertIsDisplayed()
            rotate(landscape = false)
            brightness.assertDoesNotExist()
            volume.assertDoesNotExist()
            brightnessSlider.assertDoesNotExist()
            volumeSlider.assertDoesNotExist()
        } finally {
            if (audio.getStreamVolume(stream) != initialVolume) audio.setStreamVolume(stream, initialVolume, 0)
        }
    }

    private fun rotate(landscape: Boolean) {
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == orientation }
    }
}
