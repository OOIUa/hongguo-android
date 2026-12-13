// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.getValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The shared preview surface must follow the feed page while the finger drags it, not stay centred. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class FeedPreviewSwipeFollowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun previewPictureFollowsPageDragAndCancelsBack() {
        // Episode ids must be digits only: Stream cache paths reject anything else.
        val prefix = System.nanoTime().toULong().toString()
        val episodes = listOf(
            Episode("${prefix}11", 1, "第 1 集"),
            Episode("${prefix}12", 1, "第 1 集"),
        )
        val cards = episodes.mapIndexed { index, episode ->
            val card = DramaCard("${prefix}0${index + 1}", "试看跟随回归 $index", "", 1, "", firstEpisodeVid = episode.id)
            Safeguards.cacheSet(Safeguards.cacheKey("episodes", card.id), mapOf(
                "meta" to mapOf("title" to card.title),
                "episodes" to listOf(mapOf("vid" to episode.id, "index" to episode.index, "title" to episode.title)),
            ), 120)
            card
        }
        val home = FeedState(items = cards, loaded = true, hasMore = false)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        // Swipe distances below are portrait geometry; a device left in landscape would shorten the page.
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        val previous = model.state.value
        val quality = previous.playbackQuality.ifEmpty { "best" }.let { if (it == "best") "best.resolution" else "$it.exact" }
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val files = episodes.map { cache.resolve("${it.id}_$quality.play.mp4") }
        try {
            writeDownloadFixtureMp4(files.first(), videoFrames = 180)
            files.first().copyTo(files.last())
            compose.runOnIdle {
                model.setThemeStyle(AppThemeStyle.IMMERSIVE)
                model.setAutoPlayNext(false)
                model.setPreloadNext(false)
                model.setDanmakuEnabled(false)
            }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    ImmersiveVideoHost(model.immersivePlayback) {
                        Box(Modifier.fillMaxSize()) {
                            // The real home sits above the bottom nav bar, so its pages are shorter than
                            // the full-screen surface: settling must not resize the surface back up.
                            Box(Modifier.fillMaxSize().padding(bottom = 80.dp)) {
                                ImmersiveHome(state.copy(home = home), model)
                            }
                            if (state.playerOpen) EpisodePlayerScreen(state, model)
                        }
                    }
                }
            }
            var diag = "not polled"
            try {
                compose.waitUntil(15_000) {
                    compose.runOnIdle {
                        val surface = model.immersivePlayback
                        val state = model.state.value
                        val player = surface.surfacePlayer
                        diag = "tab=${state.tab} theme=${state.themeStyle} quality=${state.playbackQuality} " +
                            "playerOpen=${state.playerOpen} hasPlayer=${player != null} playing=${player?.isPlaying} " +
                            "playbackState=${player?.playbackState} playerError=${player?.playerError?.errorCode} " +
                            "hasFrame=${surface.surfaceHasFrame} forFirst=${surface.hasSurfaceFor(cards.first().id)} " +
                            "forLast=${surface.hasSurfaceFor(cards.last().id)} mediaId=${player?.currentMediaItem?.mediaId} " +
                            "file0=${files.first().exists()}/${files.first().length()} file1=${files.last().exists()}/${files.last().length()}"
                        !state.playerOpen && surface.surfaceHasFrame && player?.isPlaying == true &&
                            surface.hasSurfaceFor(cards.first().id)
                    }
                }
            } catch (timeout: androidx.compose.ui.test.ComposeTimeoutException) {
                fail("preview not playing: $diag")
            }
            val originY = compose.runOnIdle { screenY(singlePlayerView()) }
            val settledHeight = compose.runOnIdle { singlePlayerView().height }
            // The surface rect is the page rect (this harness pads the page above a bottom bar),
            // so its centre must match the page centre, not the full-window centre.
            val settledSurface = bounds("player_view")
            val settledPage = bounds("immersive_page_0")
            assertEquals(settledPage.center.x, settledSurface.center.x, 2f)
            assertEquals(settledPage.center.y, settledSurface.center.y, 2f)

            // Finger down and dragged up a quarter page, not yet released.
            compose.onNodeWithTag("immersive_feed").performTouchInput {
                down(Offset(width * .3f, height * .45f))
                moveTo(Offset(width * .3f, height * .32f))
                moveTo(Offset(width * .3f, height * .20f))
            }
            // The surface tracks the page rect at a constant size while dragging; resizing it on
            // settle would make the centred picture jump.
            compose.runOnIdle {
                assertEquals("surface must keep its settled height while dragging", settledHeight, singlePlayerView().height)
            }
            compose.waitUntil(5_000) {
                compose.runOnIdle { playerViews().singleOrNull()?.let { screenY(it) < originY - 16 } == true }
            }
            compose.runOnIdle {
                assertFalse("A drag must not open the player before release", model.state.value.playerOpen)
                assertTrue(model.immersivePlayback.hasSurfaceFor(cards.first().id))
            }

            compose.onNodeWithTag("immersive_feed").performTouchInput { cancel() }
            compose.waitUntil(5_000) {
                compose.runOnIdle {
                    playerViews().singleOrNull()?.let { abs(screenY(it) - originY) <= 2 } == true
                }
            }

            // A full swipe still lands on the next card with its preview playing.
            compose.onNodeWithTag("immersive_feed").performTouchInput {
                swipe(Offset(width * .3f, height * .7f), Offset(width * .3f, height * .25f), durationMillis = 500)
            }
            compose.waitUntil(15_000) {
                compose.runOnIdle {
                    val surface = model.immersivePlayback
                    !model.state.value.playerOpen && surface.surfaceHasFrame && surface.surfacePlayer?.isPlaying == true &&
                        surface.hasSurfaceFor(cards.last().id)
                }
            }
            compose.runOnIdle {
                assertEquals(1, playerViews().size)
                assertTrue(playerViews().single().player === model.immersivePlayback.surfacePlayer)
            }
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.selectTab(AppTab.MINE)
                cards.forEach { model.removeHistory(it.id) }
                model.setThemeStyle(previous.themeStyle)
                model.setAutoPlayNext(previous.autoPlayNext)
                model.setPreloadNext(previous.preloadNext)
                model.setDanmakuEnabled(previous.danmaku.enabled)
            }
            compose.waitForIdle()
            files.forEach { it.delete() }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun playerViews(): List<PlayerView> =
        compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().filter { it.player != null }.toList()

    private fun singlePlayerView(): PlayerView = playerViews().single()

    private fun screenY(view: View): Int = IntArray(2).let { coordinates ->
        view.getLocationOnScreen(coordinates)
        coordinates[1]
    }
}
