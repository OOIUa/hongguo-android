// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
class ImmersiveFeedAutoAdvanceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun finishedPreviewOpensSecondEpisode() {
        withFeed(autoPlayNext = true, episodeCount = 2) { model, episodes ->
            compose.waitUntil(12_000) {
                val state = model.state.value
                state.playerOpen && state.firstFrameRendered
            }
            assertEquals(episodes[1].id, model.state.value.video?.episodeId)
            assertFalse(model.state.value.playerReturnsToDetail)
        }
    }

    @Test fun disabledAutoPlayKeepsFinishedPreviewOnFeed() {
        withFeed(autoPlayNext = false, episodeCount = 2) { model, _ -> assertEndedOnFeed(model) }
    }

    @Test fun lastEpisodeKeepsFinishedPreviewOnFeed() {
        withFeed(autoPlayNext = true, episodeCount = 1) { model, _ -> assertEndedOnFeed(model) }
    }

    private fun assertEndedOnFeed(model: HongguoViewModel) {
        compose.waitUntil(12_000) {
            model.state.value.playerOpen ||
                compose.onAllNodesWithText("已看完", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("已看完", substring = true).assertIsDisplayed()
        assertFalse(model.state.value.playerOpen)
        assertNull(model.state.value.selectedCard)
    }

    private fun withFeed(autoPlayNext: Boolean, episodeCount: Int, verify: (HongguoViewModel, List<Episode>) -> Unit) {
        val id = System.nanoTime().toULong().toString()
        val episodes = (1..episodeCount).map { Episode("$id$it", it, "第 $it 集") }
        val card = DramaCard(id, "首页连播回归", "", episodes.size, "", firstEpisodeVid = episodes.first().id)
        val home = FeedState(items = listOf(card), loaded = true, hasMore = false)
        Safeguards.cacheSet(Safeguards.cacheKey("episodes", id), mapOf(
            "meta" to mapOf("title" to card.title),
            "episodes" to episodes.map { mapOf("vid" to it.id, "index" to it.index, "title" to it.title) },
        ), 120)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previous = model.state.value
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val files = episodes.map { cache.resolve("${it.id}_best.resolution.play.mp4") }
        try {
            writeDownloadFixtureMp4(files.first())
            files.drop(1).forEach { files.first().copyTo(it) }
            compose.runOnIdle {
                model.setThemeStyle(AppThemeStyle.IMMERSIVE)
                model.setAutoPlayNext(autoPlayNext)
                model.setDefaultPlaybackQuality("")
                model.setPreloadNext(false)
                model.setDanmakuEnabled(false)
            }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    Box(Modifier.fillMaxSize()) {
                        ImmersiveHome(state.copy(home = home), model)
                        if (state.playerOpen) EpisodePlayerScreen(state, model)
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
                model.setDefaultPlaybackQuality(previous.playbackQuality)
                model.setPreloadNext(previous.preloadNext)
                model.setDanmakuEnabled(previous.danmaku.enabled)
            }
            compose.waitForIdle()
            files.forEach { it.delete() }
        }
    }
}
