// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
import androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.danmaku.DanmakuSettings
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PlayerAspectModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun moreMenuResizesTheSamePlayerAndKeepsZoomAcrossEpisodes() {
        val preferences = compose.activity.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = "player_aspect_mode"
        val previous = preferences.getString(key, null)
        val file = File.createTempFile("player-aspect", ".mp4", compose.activity.cacheDir)
        try {
            writeDownloadFixtureMp4(file)
            preferences.edit().remove(key).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            val episodes = (1..2).map { Episode("aspect-$it", it, "第 $it 集") }
            val state = mutableStateOf(HongguoUiState(
                detail = DramaDetail("aspect", "画面比例测试", "", "", episodes),
                playerOpen = true, autoPlayNext = false, resumePlayWhenReady = false, episodePosition = 0,
                video = PreparedVideo(episodes.first().id, file.absolutePath, 1),
                firstFrameRendered = true, danmaku = DanmakuSettings(enabled = false),
            ))
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    val mode = model.state.collectAsState().value.playerAspectMode
                    EpisodePlayerScreen(state.value.copy(playerAspectMode = mode), model)
                }
            }

            val player = checkPicture("1", RESIZE_MODE_FIT)
            val more = compose.onNodeWithTag("player_more")
            val fit = compose.onNodeWithTag("player_aspect_fit")
            val zoom = compose.onNodeWithTag("player_aspect_zoom")
            more.assertIsDisplayed().performClick()
            fit.performScrollTo().assertIsDisplayed().assertIsSelected()
            zoom.assertIsDisplayed().performClick().assertIsSelected()
            assertSame(player, checkPicture("1", RESIZE_MODE_ZOOM))
            assertRestored(PlayerAspectMode.ZOOM)
            compose.onNodeWithContentDescription("关闭").performScrollTo().performClick()
            compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()

            compose.runOnIdle {
                state.value = state.value.copy(episodePosition = 1, episodeTransitionToken = 1,
                    video = PreparedVideo(episodes.last().id, file.absolutePath, 2))
            }
            assertSame(player, checkPicture("2", RESIZE_MODE_ZOOM))
            more.assertIsDisplayed().performClick()
            zoom.performScrollTo().assertIsDisplayed().assertIsSelected()
            fit.assertIsDisplayed().performClick().assertIsSelected()
            assertSame(player, checkPicture("2", RESIZE_MODE_FIT))
            assertRestored(PlayerAspectMode.FIT)
        } finally {
            preferences.edit().putString(key, previous).apply()
            file.delete()
        }
    }

    private fun checkPicture(mediaId: String, resizeMode: Int): Player {
        fun playerView() = compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().singleOrNull()
        // The 128 × 96 fixture must keep its 4:3 ratio while the surface fits inside or covers the viewport.
        compose.waitUntil(8_000) {
            compose.runOnIdle {
                val view = playerView() ?: return@runOnIdle false
                val surface = view.videoSurfaceView ?: return@runOnIdle false
                val player = view.player ?: return@runOnIdle false
                val sized = if (resizeMode == RESIZE_MODE_FIT) {
                    surface.width <= view.width && surface.height <= view.height
                } else {
                    surface.width >= view.width && surface.height >= view.height
                }
                player.currentMediaItem?.mediaId == mediaId && player.playbackState == Player.STATE_READY &&
                    sized && (surface.width == view.width || surface.height == view.height) &&
                    abs(surface.width.toFloat() / surface.height - 4f / 3f) < 0.02f
            }
        }
        return compose.runOnIdle {
            val view = requireNotNull(playerView())
            assertEquals(resizeMode, view.resizeMode)
            requireNotNull(view.player)
        }
    }

    private fun assertRestored(expected: PlayerAspectMode) = compose.runOnIdle {
        val store = ViewModelStore()
        try {
            val factory = ViewModelProvider.AndroidViewModelFactory(compose.activity.application)
            val reopened = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
            assertEquals(expected, reopened.state.value.playerAspectMode)
        } finally { store.clear() }
    }
}
