// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.view.Surface
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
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
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountViewModel
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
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

    @Test fun leavingHomeAcrossTabsRestoresThePreviewWithoutWritingHistory() {
        val id = System.nanoTime().toULong().toString()
        val card = DramaCard(id, "切页续播", "", 1, "", firstEpisodeVid = "${id}1")
        val target = compose.activity.applicationContext
        val files = Files.createTempDirectory(target.cacheDir.toPath(), "tab-resume").toFile()
        val prefs = "tab-resume-$id"
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
            override fun getNoBackupFilesDir(): File = files
            override fun getSharedPreferences(name: String, mode: Int) = target.getSharedPreferences(prefs, mode)
        }
        val app = Instrumentation.newApplication(HongguoApplication::class.java, context) as HongguoApplication
        // Seed the real feed so the ViewModel can check its owner and list before disposing the preview.
        RecommendationHistory(files.resolve("recommendations")).rememberHomeCards("anonymous", listOf(card))
        Safeguards.cacheSet(Safeguards.cacheKey("episodes", id), mapOf(
            "meta" to mapOf("title" to card.title),
            "episodes" to listOf(mapOf("vid" to card.firstEpisodeVid, "index" to 1, "title" to "第 1 集")),
        ), 120)
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val video = cache.resolve("${card.firstEpisodeVid}_best.resolution.play.mp4")
        // Keep the process-wide download manager on the normal application directory.
        OfflineDownloadManager.get(target)
        // Keep both pages pending so only the cached recommendation can play.
        val model = compose.runOnIdle { HongguoViewModel(app, null) { _, _ -> awaitCancellation() } }
        val account = AccountViewModel(app)
        try {
            writeDownloadFixtureMp4(video, videoFrames = 180)
            compose.waitUntil(10_000) { model.state.value.home.items.firstOrNull()?.id == id }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    ImmersiveVideoHost(model.immersivePlayback) {
                        AnimatedContent(state.tab, label = "test_tab") { tab ->
                            if (tab == AppTab.HOME) {
                                val home = FeedState(items = state.home.items.take(1), loaded = true, hasMore = false)
                                ImmersiveHome(state.copy(home = home), model, account)
                            }
                        }
                    }
                }
            }
            val preview = awaitPlayingSurface { model.immersivePlayback.hasSurfaceFor(id) }.player
            val before = seek(preview, 10_000L)
            compose.runOnIdle { model.selectHomeFeed(HomeFeed.COMIC) }
            compose.onNodeWithTag("immersive_feed").assertDoesNotExist()
            compose.runOnIdle {
                assertTrue(model.recentFeedPreviews.contains(card, null, "", null))
                model.selectHomeFeed(HomeFeed.GUESS)
            }
            val restored = awaitPlayingSurface { model.immersivePlayback.hasSurfaceFor(id) }.player
            compose.runOnIdle {
                assertTrue("Preview restarted after switching channels", restored.currentPosition >= before - 400L)
            }
            compose.runOnIdle { model.selectTab(AppTab.MINE) }
            compose.onNodeWithTag("immersive_home").assertDoesNotExist()
            compose.runOnIdle {
                assertNull(model.immersivePlayback.surfacePlayer)
                assertFalse(model.recentFeedPreviews.contains(card, null, "", null))
                model.selectTab(AppTab.SETTINGS)
            }
            compose.runOnIdle { model.selectTab(AppTab.HOME) }
            val resumed = awaitPlayingSurface { model.immersivePlayback.hasSurfaceFor(id) }.player
            compose.runOnIdle {
                assertTrue("Preview restarted after switching tabs", resumed.currentPosition >= before - 400L)
                assertNull(model.immersiveHistoryFor(id))
                assertTrue(model.state.value.history.isEmpty())
                model.selectTab(AppTab.MINE)
            }
            compose.onNodeWithTag("immersive_home").assertDoesNotExist()
            compose.runOnIdle {
                model.clearHistory()
                assertNull(model.recentFeedPreviews.checkpointPosition(id, null, card.firstEpisodeVid, null))
            }
        } finally {
            compose.runOnIdle { model.selectTab(AppTab.MINE) }
            compose.waitForIdle()
            model.viewModelScope.cancel()
            video.delete()
            target.deleteSharedPreferences(prefs)
            files.deleteRecursively()
        }
    }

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
        val landscape = compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val quality = preferences.playbackQuality.takeIf { it.isNotEmpty() }?.let { "$it.exact" } ?: "best.resolution"
        val files = listOf(first, second).map { streamCache.resolve("${it.id}_$quality.play.mp4") }
        var stopWatchingSurface = {}

        try {
            writeDownloadFixtureMp4(files[0], videoFrames = 180)
            files[0].copyTo(files[1])
            compose.runOnIdle {
                model.setThemeStyle(AppThemeStyle.IMMERSIVE)
                model.setAutoPlayNext(false)
                model.setDefaultMuted(true)
                model.setPlaybackSpeed(1.25f)
                model.setPlayerAspectMode(PlayerAspectMode.ZOOM, landscape)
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
                assertEquals(0f, preview.volume, 0f)
                assertEquals(AspectRatioFrameLayout.RESIZE_MODE_FIT, previewSurface.view.resizeMode)
                assertTrue("A newly prepared source must start at the previous feed checkpoint", preview.currentPosition >= 5_200L)
            }
            compose.onNodeWithTag("immersive_sound").performClick()
            compose.runOnIdle {
                assertEquals(1f, preview.volume, 0f)
                assertTrue(model.state.value.defaultMuted)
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
                assertEquals(1f, fullscreen.volume, 0f)
                assertEquals("Opening full screen must keep the active media item", previewMediaId, fullscreen.currentMediaItem?.mediaId)
                assertFalse("The ready media must not buffer again during this handoff", bufferedAgain)
                assertTrue("The full player must resume from the preview position", fullscreen.currentPosition >= playableAt - 400L)
                assertTrue("The full player must retain the buffered media", fullscreen.bufferedPosition >= bufferedAt - 400L)
                assertEquals(1.25f, fullscreen.playbackParameters.speed, .001f)
                model.togglePlaybackSpeedLock(requireNotNull(model.state.value.video).requestId)
            }
            compose.waitUntil(5_000) { compose.runOnIdle { fullscreen.playbackParameters.speed == 2f } }
            compose.onNodeWithTag("player_sound").performClick()
            compose.runOnIdle { assertEquals(0f, fullscreen.volume, 0f) }
            compose.runOnIdle { model.playEpisode(1) }

            val secondSurface = awaitPlayingSurface {
                model.state.value.video?.episodeId == second.id && model.state.value.firstFrameRendered
            }
            val secondPlayer = secondSurface.player
            compose.runOnIdle {
                assertEquals(0f, secondPlayer.volume, 0f)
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
                assertEquals(0f, resumed.volume, 0f)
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
                model.setPlayerAspectMode(preferences.playerAspectMode(landscape), landscape)
                model.setAutoPlayNext(preferences.autoPlayNext)
                model.setDefaultMuted(preferences.defaultMuted)
                model.setSessionSoundEnabled(preferences.sessionSoundEnabled)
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
