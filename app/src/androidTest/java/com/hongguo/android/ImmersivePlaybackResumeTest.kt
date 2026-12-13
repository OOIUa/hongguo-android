// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ImmersivePlaybackResumeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun samePlayerReturnsToFeedAndReopensOnTheLastWatchedEpisode() {
        val id = System.nanoTime().toULong().toString()
        val first = Episode("${id}1", 1, "第 1 集")
        val second = Episode("${id}2", 2, "第 2 集")
        val card = DramaCard(id, "沉浸暗场续播回归", "", 2, "", firstEpisodeVid = first.id)
        val home = FeedState(items = listOf(card), loaded = true, hasMore = false)
        Safeguards.cacheSet(Safeguards.cacheKey("episodes", id), mapOf(
            "meta" to mapOf("title" to card.title),
            "episodes" to listOf(first, second).map { mapOf("vid" to it.id, "index" to it.index, "title" to it.title) },
        ), 120)
        val streamCache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val preferences = model.state.value
        val quality = preferences.playbackQuality.takeIf { it.isNotEmpty() }?.let { "$it.exact" } ?: "best.resolution"
        val files = listOf(first, second).map { streamCache.resolve("${it.id}_$quality.play.mp4") }
        var stopWatchingSurface = {}

        try {
            writeDownloadFixtureMp4(files[0], videoFrames = 180)
            files[0].copyTo(files[1])
            compose.runOnIdle {
                model.setThemeStyle(AppThemeStyle.IMMERSIVE)
                model.setAutoPlayNext(false)
                model.setPlaybackSpeed(1.25f)
                model.setPlayerAspectMode(PlayerAspectMode.ZOOM)
                model.setPreloadNext(false)
                model.setDanmakuEnabled(false)
                // Simulate losing the original preview source while this recommendation list is still open.
                model.recentFeedPreviews.remember(card, preferences.historyOwnerId, preferences.playbackQuality, null,
                    PreparedVideo(first.id, files[0].absolutePath), 5_200L, null)
                model.recentFeedPreviews.clearMedia()
            }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                BackHandler(state.playerOpen, onBack = model::closePlayer)
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    ImmersiveVideoHost(model.immersivePlayback) {
                        Box(Modifier.fillMaxSize()) {
                            ImmersiveHome(state.copy(home = home), model)
                            if (state.playerOpen) EpisodePlayerScreen(state, model)
                        }
                    }
                }
            }

            val previewSurface = awaitPlayingSurface { !model.state.value.playerOpen }
            val preview = previewSurface.player
            compose.runOnIdle {
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, previewSurface.view.resizeMode)
                assertTrue("A newly prepared source must start at the previous feed checkpoint", preview.currentPosition >= 5_200L)
            }
            var surfaceDestroyed = false
            val surfaceListener = object : SurfaceHolder.Callback {
                override fun surfaceCreated(holder: SurfaceHolder) = Unit
                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit
                override fun surfaceDestroyed(holder: SurfaceHolder) { surfaceDestroyed = true }
            }
            compose.runOnIdle {
                previewSurface.holder.addCallback(surfaceListener)
                stopWatchingSurface = { previewSurface.holder.removeCallback(surfaceListener) }
            }
            val playableAt = seek(preview, 2_400L)
            val bufferedAt = compose.runOnIdle { preview.bufferedPosition }
            val previewMediaId = compose.runOnIdle { preview.currentMediaItem?.mediaId }
            var bufferedAgain = false
            val stateListener = object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (playbackState == Player.STATE_BUFFERING) bufferedAgain = true
                }
            }
            compose.runOnIdle { preview.addListener(stateListener) }
            val play = compose.onNodeWithTag("immersive_play_0")
            play.performClick()
            compose.onNodeWithTag("immersive_poster_0").assertDoesNotExist()
            val fullscreenSurface = awaitPlayingSurface { model.state.value.playerOpen && model.state.value.firstFrameRendered }
            val fullscreen = fullscreenSurface.player
            compose.runOnIdle {
                fullscreen.removeListener(stateListener)
                assertSameSurface(previewSurface, fullscreenSurface)
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, fullscreenSurface.view.resizeMode)
                assertFalse("Opening full screen must not destroy the video surface", surfaceDestroyed)
                assertSame("Opening full screen must reuse the buffered preview player", preview, fullscreen)
                assertEquals("Opening full screen must keep the active media item", previewMediaId, fullscreen.currentMediaItem?.mediaId)
                assertFalse("The ready media must not buffer again during this handoff", bufferedAgain)
                assertTrue("The full player must resume from the preview position", fullscreen.currentPosition >= playableAt - 400L)
                assertTrue("The full player must retain the buffered media", fullscreen.bufferedPosition >= bufferedAt - 400L)
                assertEquals(1.25f, fullscreen.playbackParameters.speed, .001f)
                model.togglePlaybackSpeedLock(requireNotNull(model.state.value.video).requestId)
            }
            compose.waitUntil(5_000) { compose.runOnIdle { fullscreen.playbackParameters.speed == 2f } }
            compose.runOnIdle { model.playEpisode(1) }

            val secondSurface = awaitPlayingSurface {
                model.state.value.video?.episodeId == second.id && model.state.value.firstFrameRendered
            }
            val secondPlayer = secondSurface.player
            compose.runOnIdle {
                assertEquals(2f, model.state.value.effectivePlaybackSpeed, .001f)
                assertEquals(2f, secondPlayer.playbackParameters.speed, .001f)
                assertEquals(1.25f, model.state.value.playbackSpeed, .001f)
            }
            val closingAt = seek(secondPlayer, 6_200L)
            val secondMediaId = compose.runOnIdle { secondPlayer.currentMediaItem?.mediaId }
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            val resumedSurface = awaitPlayingSurface { !model.state.value.playerOpen }
            val resumed = resumedSurface.player
            compose.onNodeWithTag("immersive_poster_0").assertDoesNotExist()
            compose.runOnIdle {
                assertSameSurface(previewSurface, resumedSurface)
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, resumedSurface.view.resizeMode)
                assertNull(model.state.value.sessionPlaybackSpeed)
                assertEquals(1f, resumed.playbackParameters.speed, .001f)
                assertFalse("Returning to the feed must not destroy the video surface", surfaceDestroyed)
                assertSame("Returning to the same feed card must retain the last full-screen player", secondPlayer, resumed)
                assertEquals("The feed must keep the second episode's media item", secondMediaId, resumed.currentMediaItem?.mediaId)
                assertTrue("The feed must keep the second episode's position", resumed.currentPosition >= closingAt - 400L)
            }
            compose.waitUntil(8_000) {
                model.state.value.history.any {
                    it.card.id == card.id && it.episodeId == second.id && it.positionMs >= closingAt - 400L
                }
            }
            compose.onNodeWithText("看至第 2 集").assertIsDisplayed()

            play.performClick()
            val reopenedSurface = awaitPlayingSurface { model.state.value.playerOpen && model.state.value.firstFrameRendered }
            val reopened = reopenedSurface.player
            compose.runOnIdle {
                assertSameSurface(previewSurface, reopenedSurface)
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_ZOOM, reopenedSurface.view.resizeMode)
                assertNull(model.state.value.sessionPlaybackSpeed)
                assertEquals(1.25f, reopened.playbackParameters.speed, .001f)
                assertFalse("Reopening must not destroy the video surface", surfaceDestroyed)
                assertEquals("The play button must reopen the saved episode", second.id, model.state.value.video?.episodeId)
                assertSame("Reopening must still reuse the buffered player", resumed, reopened)
                assertTrue("The second episode must resume past the saved point", reopened.currentPosition >= closingAt - 400L)
            }
        } finally {
            compose.runOnIdle {
                stopWatchingSurface()
                if (model.state.value.playerOpen) model.closePlayer()
                model.selectTab(AppTab.MINE)
                model.removeHistory(card.id)
                model.setThemeStyle(preferences.themeStyle)
                model.setPlaybackSpeed(preferences.playbackSpeed)
                model.setPlayerAspectMode(preferences.playerAspectMode)
                model.setAutoPlayNext(preferences.autoPlayNext)
                model.setPreloadNext(preferences.preloadNext)
                model.setDanmakuEnabled(preferences.danmaku.enabled)
            }
            compose.waitForIdle()
            files.forEach { it.delete() }
        }
    }

    private data class PlayingSurface(val player: Player, val view: PlayerView, val holder: SurfaceHolder, val surface: Surface)

    private fun awaitPlayingSurface(ready: () -> Boolean): PlayingSurface {
        var result: PlayingSurface? = null
        compose.waitUntil(12_000) {
            result = compose.runOnIdle {
                if (!ready()) return@runOnIdle null
                compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>()
                    .filter { it.isAttachedToWindow }
                    .mapNotNull { view ->
                        val player = view.player?.takeIf { it.isPlaying } ?: return@mapNotNull null
                        val holder = (view.videoSurfaceView as? SurfaceView)?.holder ?: return@mapNotNull null
                        val surface = holder.surface.takeIf { it.isValid } ?: return@mapNotNull null
                        PlayingSurface(player, view, holder, surface)
                    }.singleOrNull()
            }
            result != null
        }
        return requireNotNull(result)
    }

    private fun assertSameSurface(original: PlayingSurface, current: PlayingSurface) {
        assertSame("The same attached PlayerView must render both scenes", original.view, current.view)
        assertSame("Playback must retain the same Android Surface", original.surface, current.surface)
        assertTrue("The retained Android Surface must stay valid", current.surface.isValid)
    }

    private fun seek(player: Player, target: Long): Long {
        compose.runOnIdle { player.seekTo(target) }
        compose.waitUntil(8_000) {
            compose.runOnIdle {
                player.isPlaying && player.currentPosition >= target && player.bufferedPosition >= target + 300L
            }
        }
        return compose.runOnIdle { player.currentPosition }
    }
}
