// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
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
import androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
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
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun moreMenuResizesTheSamePlayerAndKeepsZoomAcrossEpisodes() =
        exerciseMode(PlayerAspectMode.ZOOM, RESIZE_MODE_ZOOM, landscape = false)

    @Test fun landscapeFillStretchesTheWholeFrameAcrossEpisodes() =
        exerciseMode(PlayerAspectMode.FILL, RESIZE_MODE_FILL, landscape = true)

    @Test fun portraitFillStretchesTheWholeFrameAcrossEpisodes() =
        exerciseMode(PlayerAspectMode.FILL, RESIZE_MODE_FILL, landscape = false)

    @Test fun leavingFullscreenRestoresPortraitWithoutLosingLandscapeZoom() = withPlayer(landscape = false) {
        val player = checkPicture("1", RESIZE_MODE_FIT)
        fun fullScreen(enabled: Boolean, expected: Int) {
            compose.onNodeWithTag(if (enabled) "player_full_screen" else "player_exit_full_screen")
                .assertIsDisplayed().performClick()
            awaitOrientation(enabled)
            assertSame(player, checkPicture("1", expected))
        }
        fun choose(current: String, next: String) {
            compose.onNodeWithTag("player_more").performClick()
            compose.onNodeWithTag("player_aspect_$current").performScrollTo().assertIsSelected()
            compose.onNodeWithTag("player_aspect_$next").performScrollTo().performClick().assertIsSelected()
            closeMore()
        }

        fullScreen(true, RESIZE_MODE_FIT)
        choose("fit", "zoom")
        assertSame(player, checkPicture("1", RESIZE_MODE_ZOOM))
        fullScreen(false, RESIZE_MODE_FIT)
        choose("fit", "fill")
        assertSame(player, checkPicture("1", RESIZE_MODE_FILL))
        fullScreen(true, RESIZE_MODE_ZOOM)
        fullScreen(false, RESIZE_MODE_FILL)
        assertRestored(portrait = PlayerAspectMode.FILL, landscape = PlayerAspectMode.ZOOM)
    }

    private fun exerciseMode(mode: PlayerAspectMode, resizeMode: Int, landscape: Boolean) = withPlayer(landscape) { nextEpisode ->
        val player = checkPicture("1", RESIZE_MODE_FIT)
        val more = compose.onNodeWithTag("player_more")
        val fit = compose.onNodeWithTag("player_aspect_fit")
        val choice = compose.onNodeWithTag("player_aspect_${mode.key}")
        more.assertIsDisplayed().performClick()
        fit.performScrollTo().assertIsDisplayed().assertIsSelected()
        choice.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        assertSame(player, checkPicture("1", resizeMode))
        if (landscape) assertRestored(landscape = mode) else assertRestored(portrait = mode)
        closeMore()

        nextEpisode()
        assertSame(player, checkPicture("2", resizeMode))
        more.assertIsDisplayed().performClick()
        choice.performScrollTo().assertIsDisplayed().assertIsSelected()
        fit.performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
        assertSame(player, checkPicture("2", RESIZE_MODE_FIT))
        assertRestored()
    }

    private fun closeMore() {
        compose.onNodeWithContentDescription("关闭").performScrollTo().performClick()
        compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()
    }

    private fun awaitOrientation(landscape: Boolean) {
        val expected = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }
        compose.waitForIdle()
    }

    private fun withPlayer(landscape: Boolean, block: (nextEpisode: () -> Unit) -> Unit) {
        val originalOrientation = compose.activity.requestedOrientation
        val preferences = compose.activity.getSharedPreferences(ThemePreferences.FILE, 0)
        val previous = listOf("player_aspect_mode", "player_aspect_mode_portrait").associateWith {
            preferences.getString(it, null)
        }
        val file = File.createTempFile("player-aspect", ".mp4", compose.activity.cacheDir)
        try {
            compose.activityRule.scenario.onActivity {
                it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            }
            awaitOrientation(landscape)
            writeDownloadFixtureMp4(file)
            preferences.edit().apply { previous.keys.forEach { remove(it) } }.apply()
            val episodes = (1..2).map { Episode("aspect-$it", it, "第 $it 集") }
            val state = mutableStateOf(HongguoUiState(
                detail = DramaDetail("aspect", "画面比例测试", "", "", episodes),
                playerOpen = true, autoPlayNext = false, resumePlayWhenReady = false, episodePosition = 0,
                video = PreparedVideo(episodes.first().id, file.absolutePath, 1),
                firstFrameRendered = true, danmaku = DanmakuSettings(enabled = false),
            ))
            compose.activityRule.scenario.onActivity { activity ->
                val model = ViewModelProvider(activity)["aspect-test", HongguoViewModel::class.java]
                activity.setContent {
                    HongguoTheme(applyToWindow = false) {
                        val settings = model.state.collectAsState().value
                        EpisodePlayerScreen(state.value.copy(
                            portraitAspectMode = settings.portraitAspectMode,
                            landscapeAspectMode = settings.landscapeAspectMode,
                        ), model)
                    }
                }
            }
            block {
                compose.runOnIdle {
                    state.value = state.value.copy(episodePosition = 1, episodeTransitionToken = 1,
                        video = PreparedVideo(episodes.last().id, file.absolutePath, 2))
                }
            }
        } finally {
            preferences.edit().apply { previous.forEach { (key, value) -> putString(key, value) } }.apply()
            file.delete()
            compose.activityRule.scenario.onActivity { it.requestedOrientation = originalOrientation }
        }
    }

    private fun checkPicture(mediaId: String, resizeMode: Int): Player {
        fun playerView() = compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().singleOrNull()
        // Only FILL may change the 128 × 96 fixture's 4:3 ratio. Both edges must reach the viewport.
        compose.waitUntil(8_000) {
            compose.runOnIdle {
                val view = playerView() ?: return@runOnIdle false
                val surface = view.videoSurfaceView ?: return@runOnIdle false
                val player = view.player ?: return@runOnIdle false
                if (view.width == 0 || view.height == 0 || view.resizeMode != resizeMode ||
                    player.currentMediaItem?.mediaId != mediaId || player.playbackState != Player.STATE_READY
                ) return@runOnIdle false
                if (resizeMode == RESIZE_MODE_FILL) {
                    return@runOnIdle surface.width == view.width && surface.height == view.height
                }
                val sized = if (resizeMode == RESIZE_MODE_FIT) {
                    surface.width <= view.width && surface.height <= view.height
                } else {
                    surface.width >= view.width && surface.height >= view.height
                }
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

    private fun assertRestored(
        portrait: PlayerAspectMode = PlayerAspectMode.FIT,
        landscape: PlayerAspectMode = PlayerAspectMode.FIT,
    ) = compose.runOnIdle {
        val store = ViewModelStore()
        try {
            val factory = ViewModelProvider.AndroidViewModelFactory(compose.activity.application)
            val reopened = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
            assertEquals(portrait, reopened.state.value.portraitAspectMode)
            assertEquals(landscape, reopened.state.value.landscapeAspectMode)
        } finally { store.clear() }
    }
}
