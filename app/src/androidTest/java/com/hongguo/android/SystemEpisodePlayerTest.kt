// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.setContent
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.danmaku.DanmakuSettings
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class SystemEpisodePlayerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun currentPlayer() = compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>()
        .mapNotNull { it.player as? ExoPlayer }.singleOrNull()

    @Test fun missingLocalMediaReturnsOnceAtTheOriginalPosition() {
        val missing = File(compose.activity.cacheDir, "missing-${System.nanoTime()}.mp4")
        val video = PreparedVideo("1", missing.absolutePath, 2)
        val initial = SystemPlayerHandoff(12_345, play = false)
        val returned = mutableListOf<SystemPlayerHandoff>()
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) {
                    SystemEpisodePlayer(video, 1, initial, HongguoUiState(video = video), model) { returned += it }
                }
            }
        }
        compose.waitUntil(8_000) { compose.runOnIdle { returned.isNotEmpty() } }
        compose.runOnIdle { assertEquals(listOf(initial.copy(system = false)), returned) }
    }

    @Test fun switchingTransfersPositionIntentSpeedAndMuteWithoutParallelPlayback() {
        val media = File.createTempFile("system-player", ".mp4", compose.activity.cacheDir)
        try {
            writeDownloadFixtureMp4(media, videoFrames = 120)
            val episode = Episode("1", 1, "")
            val state = HongguoUiState(
                detail = DramaDetail("test", "系统播放测试", "", "", listOf(episode)),
                playerOpen = true, episodePosition = 0, firstFrameRendered = true,
                video = PreparedVideo(episode.id, media.absolutePath, 1),
                resumePositionMs = 2_000, resumePlayWhenReady = false,
                playbackSpeed = 1.5f, defaultMuted = true, danmaku = DanmakuSettings(enabled = false),
            )
            compose.activityRule.scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
                activity.setContent { HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) } }
            }
            compose.waitUntil(10_000) { compose.runOnIdle { currentPlayer()?.playbackState == Player.STATE_READY } }
            val original = compose.runOnIdle { requireNotNull(currentPlayer()) }
            compose.onNodeWithTag("player_more").performClick()
            compose.onNodeWithTag("player_more_system_player").performScrollTo().performClick()
            val seek = compose.onNodeWithTag("system_player_progress")
            val toggle = compose.onNodeWithTag("system_player_toggle")
            fun loaded() = seek.isDisplayed() && !compose.onNodeWithTag("system_player_loading").isDisplayed()
            fun progress() = seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current
            compose.waitUntil(12_000) { loaded() }
            compose.runOnIdle { assertTrue(original.isReleased) }
            compose.onNodeWithTag("system_player_sound").assertContentDescriptionEquals("开启声音")
            compose.onNodeWithTag("player_speed").assertContentDescriptionEquals("播放速度，当前1.5×")
            toggle.assertContentDescriptionEquals("播放")
            assertTrue("Initial progress = ${progress()}", progress() in 0.07f..0.23f)
            toggle.performClick()
            compose.waitUntil(6_000) { progress() > .25f }
            toggle.performClick()
            seek.performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(.65f)) }
            compose.waitUntil(8_000) { loaded() && progress() in 0.55f..0.75f }
            compose.onNodeWithTag("system_player_back").assertIsDisplayed().performClick()
            compose.waitUntil(10_000) { compose.runOnIdle { currentPlayer()?.playbackState == Player.STATE_READY } }
            compose.runOnIdle {
                val resumed = requireNotNull(currentPlayer())
                assertFalse(resumed.playWhenReady)
                assertTrue("Resumed at ${resumed.currentPosition}", resumed.currentPosition in 6_500..9_000)
                assertEquals(1.5f, resumed.playbackParameters.speed, .001f)
                assertEquals(0f, resumed.volume, .001f)
            }
        } finally {
            media.delete()
        }
    }
}
