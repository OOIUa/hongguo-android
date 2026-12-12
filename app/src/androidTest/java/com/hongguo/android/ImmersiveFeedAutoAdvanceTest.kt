// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ImmersiveFeedAutoAdvanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun finishedPreviewOpensNextEpisodeAndStopsOnTheLastEpisode() {
        withFeed(autoPlayNext = true) { model, episodes ->
            for (next in episodes.drop(1)) {
                finishPreview(model)
                compose.waitUntil(12_000) {
                    compose.runOnIdle {
                        val state = model.state.value
                        state.playerOpen && state.firstFrameRendered && model.immersivePlayback.surfacePlayer?.isPlaying == true
                    }
                }
                compose.runOnIdle {
                    assertEquals(next.id, model.state.value.video?.episodeId)
                    assertFalse(model.state.value.playerReturnsToDetail)
                    model.closePlayer()
                }
            }
            finishPreview(model)
            assertEndedOnFeed(model, episodes.last())
        }
    }

    @Test fun disabledAutoPlayKeepsFinishedPreviewOnFeed() {
        withFeed(autoPlayNext = false) { model, episodes ->
            finishPreview(model)
            assertEndedOnFeed(model, episodes.first())
        }
    }

    private fun finishPreview(model: HongguoViewModel) {
        compose.waitUntil(12_000) {
            compose.runOnIdle {
                val surface = model.immersivePlayback
                !model.state.value.playerOpen && surface.surfaceHasFrame && surface.surfacePlayer?.isPlaying == true
            }
        }
        compose.runOnIdle {
            val player = requireNotNull(model.immersivePlayback.surfacePlayer)
            // Leave the final frames to play naturally so Media3 emits the real end event.
            player.seekTo(player.duration - 800L)
        }
    }

    private fun assertEndedOnFeed(model: HongguoViewModel, episode: Episode) {
        compose.waitUntil(8_000) {
            compose.runOnIdle {
                model.state.value.playerOpen || model.immersivePlayback.surfacePlayer?.playbackState == Player.STATE_ENDED
            }
        }
        compose.onNodeWithText("第 ${episode.index} 集已看完").assertIsDisplayed()
        assertFalse(model.state.value.playerOpen)
        assertNull(model.state.value.selectedCard)
    }

    private fun withFeed(autoPlayNext: Boolean, verify: (HongguoViewModel, List<Episode>) -> Unit) {
        val id = System.nanoTime().toULong().toString()
        val episodes = (1..3).map { Episode("$id$it", it, "第 $it 集") }
        val card = DramaCard(id, "首页连播回归", "", episodes.size, "", firstEpisodeVid = episodes.first().id)
        val home = FeedState(items = listOf(card), loaded = true, hasMore = false)
        Safeguards.cacheSet(Safeguards.cacheKey("episodes", id), mapOf(
            "meta" to mapOf("title" to card.title),
            "episodes" to episodes.map { mapOf("vid" to it.id, "index" to it.index, "title" to it.title) },
        ), 120)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previous = model.state.value
        val quality = previous.playbackQuality.ifEmpty { "best" }.let { if (it == "best") "best.resolution" else "$it.exact" }
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val files = episodes.map { cache.resolve("${it.id}_$quality.play.mp4") }
        try {
            writeDownloadFixtureMp4(files.first(), videoFrames = 100)
            files.drop(1).forEach { files.first().copyTo(it) }
            compose.runOnIdle {
                model.setThemeStyle(AppThemeStyle.IMMERSIVE)
                model.setAutoPlayNext(autoPlayNext)
                model.setPreloadNext(false)
                model.setDanmakuEnabled(false)
            }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    ImmersiveVideoHost(model.immersivePlayback) {
                        Box(Modifier.fillMaxSize()) {
                            ImmersiveHome(state.copy(home = home), model)
                            if (state.playerOpen) EpisodePlayerScreen(state, model)
                        }
                    }
                }
            }
            verify(model, episodes)
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.selectTab(AppTab.MINE)
                model.removeHistory(card.id)
                model.setThemeStyle(previous.themeStyle)
                model.setAutoPlayNext(previous.autoPlayNext)
                model.setPreloadNext(previous.preloadNext)
                model.setDanmakuEnabled(previous.danmaku.enabled)
            }
            compose.waitForIdle()
            files.forEach { it.delete() }
        }
    }
}
