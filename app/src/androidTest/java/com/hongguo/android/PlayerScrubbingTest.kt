// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.util.Config
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerScrubbingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val seek get() = compose.onNodeWithTag("player_seek")

    @Test fun portraitBarRendersWhileDraggingAndPreservesPlayback() = exerciseBar(landscape = false)

    @Test fun landscapeBarRendersWhileDraggingAndPreservesPlayback() = exerciseBar(landscape = true)

    private fun exerciseBar(landscape: Boolean) {
        val id = System.nanoTime().toULong().toString()
        val episodes = (1..2).map { Episode("$id$it", it, "第 $it 集") }
        val card = DramaCard(id, "进度条拖动测试", "", episodes.size, "")
        val detail = DramaDetail(id, card.title, "", "", episodes)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previous = model.state.value
        val originalOrientation = compose.activity.requestedOrientation
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val quality = previous.playbackQuality.ifEmpty { "best" }
        val key = if (quality == "best") "best.resolution" else "$quality.exact"
        val sources = episodes.map { File(cache, "${it.id}_$key.play.mp4") }
        try {
            writeDownloadFixtureMp4(sources.first(), videoFrames = 180)
            sources.first().copyTo(sources.last())
            compose.runOnIdle {
                model.setAutoPlayNext(false)
                model.playFromPreview(card, episodes.first(), 0, preloadedDetail = detail)
            }
            compose.waitUntil(12_000) { model.state.value.firstFrameRendered || model.state.value.playbackError != null }
            assertNull(model.state.value.playbackError)
            compose.runOnIdle {
                compose.activity.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            val orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
            compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == orientation && seek.isDisplayed() }
            val player = compose.runOnIdle {
                compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().mapNotNull { it.player }.single() as ExoPlayer
            }
            val request = requireNotNull(model.state.value.video).requestId
            for (playing in listOf(false, true)) {
                compose.runOnIdle { player.playWhenReady = playing }
                compose.waitUntil(5_000) {
                    compose.runOnIdle {
                        player.isPlaying == playing && player.playbackState == Player.STATE_READY && player.isCurrentMediaItemSeekable
                    }
                }
                dragAndCheckFrames(player, playing)
                val state = model.state.value
                assertNull(state.playbackError)
                assertEquals(0, state.episodePosition)
                assertEquals(episodes.first().id, state.video?.episodeId)
                assertEquals(request, state.video?.requestId)
            }
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.removeHistory(card.id)
                model.setAutoPlayNext(previous.autoPlayNext)
                compose.activity.requestedOrientation = originalOrientation
            }
            sources.forEach(File::delete)
        }
    }

    private fun dragAndCheckFrames(player: ExoPlayer, playing: Boolean) {
        val duration = compose.runOnIdle { player.duration }
        var lastSeekMs = -1L
        val listener = object : Player.Listener {
            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) lastSeekMs = newPosition.positionMs
            }
        }
        // Material expands the slider's touch bounds beyond the track. Use the actual thumb value for the exact target.
        fun thumbPositionMs() = (seek.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo].current * duration).toLong()
        fun renderedFrames() = requireNotNull(player.videoDecoderCounters).renderedOutputBufferCount
        compose.runOnIdle { player.addListener(listener) }
        try {
            seek.assertIsEnabled().performTouchInput {
                down(Offset(width * .15f, center.y))
                moveTo(Offset(width * .25f, center.y))
            }
            val releaseTarget = try {
                // Wait for a real frame in each direction with the pointer still down. The paused pass cannot
                // advance the decoder by normal playback, and the app keeps its own frame metadata listener.
                for (fraction in listOf(.7f, .3f)) {
                    val before = compose.runOnIdle { renderedFrames() }
                    seek.performTouchInput { moveTo(Offset(width * fraction, center.y), delayMillis = 120) }
                    val target = thumbPositionMs()
                    assertEquals(fraction, target.toFloat() / duration, .09f)
                    compose.waitUntil(5_000) {
                        compose.runOnIdle {
                            abs(lastSeekMs - target) < 1_000 && abs(player.currentPosition - target) < 1_000 &&
                                renderedFrames() > before
                        }
                    }
                }
                seek.performTouchInput { moveTo(center) }
                thumbPositionMs()
            } finally {
                seek.performTouchInput { up() }
            }
            compose.waitUntil(5_000) {
                compose.runOnIdle { player.playbackState == Player.STATE_READY && player.isPlaying == playing }
            }
            compose.runOnIdle {
                assertEquals(playing, player.playWhenReady)
                assertEquals(.5f, releaseTarget.toFloat() / duration, .09f)
                assertEquals("Release must commit the final thumb position", releaseTarget.toDouble(), lastSeekMs.toDouble(), 100.0)
                if (!playing) assertEquals(lastSeekMs.toDouble(), player.currentPosition.toDouble(), 100.0)
            }
        } finally {
            compose.runOnIdle { player.removeListener(listener) }
        }
    }
}
