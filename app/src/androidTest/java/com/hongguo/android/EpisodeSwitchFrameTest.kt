// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.android.danmaku.DanmakuSettings
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Delay the second source deterministically. A retained PlayerView alone does not rule out an opaque cover. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class EpisodeSwitchFrameTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun manualJumpKeepsThePictureUntilReplacementOrError() {
        val file = File.createTempFile("episode-switch", ".mp4", compose.activity.cacheDir)
        try {
            writeDownloadFixtureMp4(file)
            val episodes = (1..64).map { Episode("episode-$it", it, "第 $it 集") }
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            val state = mutableStateOf(HongguoUiState(
                detail = DramaDetail("switch", "换集验证", "", "", episodes),
                playerOpen = true, autoPlayNext = false, resumePlayWhenReady = false, episodePosition = 0,
                video = PreparedVideo(episodes.first().id, file.absolutePath, 1),
                firstFrameRendered = true, danmaku = DanmakuSettings(enabled = false),
            ))
            compose.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state.value, model) }
            }
            compose.waitUntil(8_000) { compose.onNodeWithTag("player_view").isDisplayed() }
            val player = compose.runOnIdle {
                compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().mapNotNull { it.player }.single()
            }
            compose.waitUntil(8_000) { compose.runOnIdle { player.playbackState == Player.STATE_READY } }
            compose.mainClock.advanceTimeBy(500)
            val before = pictureLevel()
            assertTrue("The fixture must paint a non-black frame: $before", before > 40)

            val portrait = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
            // In portrait the label is a child of the clickable episode picker.
            val label = compose.onNodeWithTag("player_episode_label", useUnmergedTree = true)
            fun startSwitch(position: Int) {
                compose.runOnIdle {
                    val old = state.value
                    state.value = old.copy(episodePosition = position, video = null, preparing = true,
                        firstFrameRendered = false, episodeTransitionToken = old.episodeTransitionToken + 1)
                }
                compose.mainClock.advanceTimeBy(550)
                compose.waitUntil(5_000) { compose.onNodeWithTag("episode_placeholder_${position + 1}").isDisplayed() }
                compose.onNodeWithTag("media_status").assertDoesNotExist()
                compose.onNodeWithText("第 ${position + 1} 集").assertDoesNotExist()
                if (portrait) label.assertDoesNotExist()
                else compose.onNodeWithText("第 ${position + 1} 集 / 共 64 集").assertDoesNotExist()
                val held = pictureLevel()
                assertTrue("Previous picture must remain on screen: $before vs $held", abs(before - held) < 15)
            }

            startSwitch(63)
            compose.runOnIdle {
                state.value = state.value.copy(video = PreparedVideo(episodes.last().id, file.absolutePath, 2),
                    preparing = false)
            }
            compose.waitUntil(8_000) {
                compose.runOnIdle { player.currentMediaItem?.mediaId == "2" && player.playbackState == Player.STATE_READY }
            }
            compose.onNodeWithTag("episode_placeholder_64").assertIsDisplayed()
            compose.runOnIdle { state.value = state.value.copy(firstFrameRendered = true) }
            compose.onNodeWithTag("episode_placeholder_64").assertDoesNotExist()
            if (portrait) label.assertTextEquals("64 / 64")
            else compose.onNodeWithText("第 64 集 / 共 64 集").assertIsDisplayed()
            compose.runOnIdle {
                assertSame(player, compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().single().player)
            }
            startSwitch(62)
            compose.runOnIdle { state.value = state.value.copy(preparing = false, playbackError = "片源不可用") }
            compose.onNodeWithTag("episode_placeholder_63").assertDoesNotExist()
            compose.onNodeWithTag("media_status").assertTextEquals("片源不可用").assertIsDisplayed()
            compose.onNodeWithTag("retry_playback").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(300)
            assertTrue("Never show an unrelated episode behind a playback error", pictureLevel() < 15)
        } finally {
            file.delete()
        }
    }

    // Sample the composited window, including its SurfaceView, away from the central controls.
    private fun pictureLevel(): Int {
        compose.waitForIdle()
        val shot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val pixels = shot.copy(Bitmap.Config.ARGB_8888, false)
        shot.recycle()
        return try {
            Color.green(pixels.getPixel(pixels.width / 4, pixels.height / 2))
        } finally {
            pixels.recycle()
        }
    }
}
