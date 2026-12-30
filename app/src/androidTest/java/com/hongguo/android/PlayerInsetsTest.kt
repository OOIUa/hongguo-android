package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real window insets and local chrome only: no metadata, media, account or network request. */
@RunWith(AndroidJUnit4::class)
class PlayerInsetsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @SdkSuppress(minSdkVersion = 26)
    @Test fun portraitAndLandscapePlayedTracksMatchAtRestAndWhileDragging() {
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                    Column {
                        ThinPortraitSeekBar(
                            value = .5f, bufferedFraction = .8f, onValueChange = {}, onValueChangeFinished = {},
                            enabled = true, modifier = Modifier.testTag("portrait_progress"),
                        )
                        PlayerSeekBar(
                            value = .5f, bufferedFraction = .8f, onValueChange = {}, onValueChangeFinished = {},
                            enabled = true, modifier = Modifier.testTag("landscape_progress"),
                        )
                    }
                }
            }
        }
        for (tag in listOf("portrait_progress", "landscape_progress")) {
            val seek = compose.onNodeWithTag(tag)
            fun checkTrack() {
                val image = seek.captureToImage().toPixelMap()
                val played = image[image.width / 4, image.height / 2]
                val buffered = image[image.width * 2 / 3, image.height / 2]
                assertEquals(CoralGlow.red, played.red, .02f)
                assertEquals(CoralGlow.green, played.green, .02f)
                assertEquals(CoralGlow.blue, played.blue, .02f)
                assertEquals(buffered.red, buffered.green, .02f)
            }
            checkTrack()
            seek.performTouchInput { down(center); moveTo(centerRight) }
            try { checkTrack() } finally { seek.performTouchInput { up() } }
        }
    }

    @SdkSuppress(minSdkVersion = 26)
    @Test fun tabletPortraitActionsHaveMatchingSurfacesEvenGapsAndSeparateTargets() {
        val actions = mutableListOf<String>()
        val detail = DramaDetail("bar", "平板播放", "", "", listOf(Episode("1", 1, "第 1 集")))
        compose.setContent {
            MaterialTheme {
                CompositionLocalProvider(LocalDensity provides Density(1f)) {
                    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
                        Box(Modifier.requiredWidth(760.dp).testTag("tablet")) {
                            PortraitPlayerBottomBar(
                                detail = detail, offline = false, danmakuEnabled = true,
                                speedLabel = "1.25×", showSpeed = false, onTitle = {},
                                onEpisodes = { actions += "episodes" }, onToggleDanmaku = { actions += "danmaku" },
                                onSpeed = { actions += "speed" }, seekBar = {},
                            )
                        }
                    }
                }
            }
        }
        val tags = listOf("player_episode_picker", "player_danmaku", "player_speed")
        val (episodes, danmaku, speed) = tags.map(::bounds)
        assertEquals(64f, speed.width, 1f)
        assertEquals(48f, speed.height, 1f)
        assertEquals(speed.size, danmaku.size)
        assertEquals(episodes.height, speed.height, 1f)
        assertEquals(8f, danmaku.left - episodes.right, 1f)
        assertEquals(8f, speed.left - danmaku.right, 1f)
        assertEquals(bounds("tablet").center.x, (episodes.left + speed.right) / 2, 1f)
        assertEquals(528f, speed.right - episodes.left, 1f)
        for (tag in tags) {
            val button = compose.onNodeWithTag(tag)
            val image = button.captureToImage().toPixelMap()
            // The 40 dp surface is inset vertically, with rounded corners on both sides.
            assertEquals(.12f, image[2, 24].red, .02f)
            assertEquals(.12f, image[image.width / 2, 5].red, .02f)
            assertEquals(0f, image[1, 5].red, .02f)
            assertEquals(0f, image[image.width / 2, 1].red, .02f)
        }
        tags.forEach { compose.onNodeWithTag(it).performTouchInput { click() } }
        compose.runOnIdle { assertEquals(listOf("episodes", "danmaku", "speed"), actions) }
    }

    @Test fun portraitTopControlsStaySafeWhenStatusBarsHideAndReappear() = assertStableSystemInsets(
        ActivityInfo.SCREEN_ORIENTATION_PORTRAIT, Configuration.ORIENTATION_PORTRAIT,
    )

    @Test fun landscapeTopControlsStaySafeWhenStatusBarsHideAndReappear() = assertStableSystemInsets(
        ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE, Configuration.ORIENTATION_LANDSCAPE,
    )

    @Test fun landscapeCastAndPipMatchVisuallyAndHandleSeparateTaps() {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
        compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        val actions = mutableListOf<String>()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    PlayerTopBar(3, 86, {}, {}, title = "横屏播放", onCast = { actions.add("cast") },
                        onPictureInPicture = { actions.add("pip") }, onMore = {})
                }
            }
        }
        val cast = bounds("player_cast")
        val pip = bounds("player_pip")
        assertEquals(cast.size, pip.size)
        assertEquals(cast.center.y, pip.center.y, 1f)
        assertTrue(cast.right <= pip.left && pip.right <= bounds("player_episode_picker").left)

        // Compare the painted pixels, since equal button sizes can still hide different icon insets.
        fun iconBounds(tag: String): Rect {
            val pixels = compose.onNodeWithTag(tag).captureToImage().toPixelMap()
            var left = pixels.width
            var top = pixels.height
            var right = 0
            var bottom = 0
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                if (pixels[x, y].green <= .5f) continue
                left = minOf(left, x)
                top = minOf(top, y)
                right = maxOf(right, x + 1)
                bottom = maxOf(bottom, y + 1)
            }
            assertTrue("$tag must draw an icon", left < right && top < bottom)
            return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
        }
        val castIcon = iconBounds("player_cast")
        val pipIcon = iconBounds("player_pip")
        val tolerance = with(compose.density) { 1.dp.toPx() }
        assertEquals(castIcon.width, pipIcon.width, tolerance)
        assertEquals(castIcon.height, pipIcon.height, tolerance)
        assertEquals(castIcon.center.y, pipIcon.center.y, tolerance)
        compose.onNodeWithTag("player_cast").performTouchInput { click() }
        compose.onNodeWithTag("player_pip").performTouchInput { click() }
        compose.runOnIdle { assertEquals(listOf("cast", "pip"), actions) }
    }

    @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
    private fun assertStableSystemInsets(requestedOrientation: Int, expectedOrientation: Int) {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = requestedOrientation }
        compose.waitUntil(10_000) {
            compose.activity.resources.configuration.orientation == expectedOrientation
        }
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        // Full screen keeps no room for the hidden status bar (it pushed the title down); a bar swiped in draws over it.
        val fullScreen = expectedOrientation == Configuration.ORIENTATION_LANDSCAPE
        var backClicks = 0
        var episodeClicks = 0
        var favoriteClicks = 0
        var titleClicks = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("player_insets_fixture")) {
                    PlayerTopBar(3, 86, { backClicks++ }, { episodeClicks++ }, title = "伪人降临！我是全场唯一预言家第五季",
                        statusBarInsets = if (fullScreen) WindowInsets(0, 0, 0, 0) else WindowInsets.statusBarsIgnoringVisibility,
                        onFavorites = { favoriteClicks++ }, onTitle = { titleClicks++ })
                }
            }
        }
        val statusBars = WindowInsetsCompat.Type.statusBars()
        val controller = WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView)
        try {
            compose.runOnIdle {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.show(statusBars)
            }
            awaitStatusBars(visible = true)
            val shown = controlBounds()
            assertWithinPlatformSafeArea(includeStatusBar = !fullScreen)

            compose.runOnIdle { controller.hide(statusBars) }
            awaitStatusBars(visible = false)
            assertWithinPlatformSafeArea(includeStatusBar = !fullScreen)
            assertSameBounds(shown, controlBounds(), "Hiding status bars")

            compose.runOnIdle { controller.show(statusBars) }
            awaitStatusBars(visible = true)
            assertWithinPlatformSafeArea(includeStatusBar = !fullScreen)
            assertSameBounds(shown, controlBounds(), "Showing status bars again")
            compose.onNodeWithTag("player_back").performClick()
            compose.onNodeWithTag("player_episode_picker").performClick()
            compose.onNodeWithTag("player_favorite_options").performClick()
            compose.onNodeWithTag("player_top_title").performClick()
            compose.runOnIdle {
                assertEquals("The safe-area back action must remain usable", 1, backClicks)
                assertEquals("The only episode picker must remain usable", 1, episodeClicks)
                assertEquals("Full-screen 收藏 in the top bar must remain usable", 1, favoriteClicks)
                assertEquals("The full-screen title must lead to the drama's details", 1, titleClicks)
            }
        } finally {
            compose.runOnIdle { controller.show(WindowInsetsCompat.Type.systemBars()) }
        }
    }

    @Test fun cutoutProtectsTopAndBothSidesWithoutAddingBottomInsetToTheHeader() {
        compose.activityRule.scenario.onActivity { it.enableEdgeToEdge() }
        // Deliberately asymmetric pixel fixtures catch left/right and max-versus-add mistakes.
        // Their dimensions are independent of the device's real status-bar height.
        var cutout by mutableStateOf(WindowInsets(63, 89, 27, 0))
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().background(Color.Black).testTag("player_insets_fixture")) {
                    PlayerTopBar(3, 86, {}, {}, statusBarInsets = WindowInsets(17, 41, 9, 0), cutoutInsets = cutout,
                        onFavorites = {})
                }
            }
        }
        val root = bounds("player_insets_fixture")
        val initial = controlBounds()
        initial.forEach { (tag, rect) ->
            assertTrue("$tag must clear the top cutout", rect.top >= root.top + 89)
            assertTrue("$tag must clear the left cutout", rect.left >= root.left + 63)
            assertTrue("$tag must clear the right cutout", rect.right <= root.right - 27)
        }
        val initialHeader = bounds("player_top_bar")
        compose.runOnIdle { cutout = WindowInsets(63, 89, 27, 301) }
        compose.waitForIdle()
        assertSameBounds(initial, controlBounds(), "A bottom cutout")
        assertEquals("A bottom inset must not enlarge this top-only header", initialHeader.height,
            bounds("player_top_bar").height, 1f)

        // Removing the notch must move controls by the excess cutout only, not add both insets.
        compose.runOnIdle { cutout = WindowInsets(0, 0, 0, 0) }
        compose.waitForIdle()
        val withoutCutout = controlBounds()
        initial.keys.forEach { tag ->
            assertEquals("$tag must use the larger top safe area, without double padding", 48f,
                initial.getValue(tag).top - withoutCutout.getValue(tag).top, 1f)
        }
        assertEquals("The back action must clear the larger left safe area", 46f,
            initial.getValue("player_back").left - withoutCutout.getValue("player_back").left, 1f)
        assertEquals("The episode action must clear the larger right safe area", 18f,
            withoutCutout.getValue("player_episode_picker").right - initial.getValue("player_episode_picker").right, 1f)
    }

    private fun awaitStatusBars(visible: Boolean) {
        compose.waitUntil(5_000) {
            var matched = false
            compose.runOnIdle {
                matched = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                    ?.isVisible(WindowInsetsCompat.Type.statusBars()) == visible
            }
            matched
        }
        compose.waitForIdle()
    }

    private fun assertWithinPlatformSafeArea(includeStatusBar: Boolean) {
        val safe = compose.runOnIdle {
            requireNotNull(ViewCompat.getRootWindowInsets(compose.activity.window.decorView)).getInsetsIgnoringVisibility(
                if (includeStatusBar) WindowInsetsCompat.Type.statusBars() or WindowInsetsCompat.Type.displayCutout()
                else WindowInsetsCompat.Type.displayCutout())
        }
        val root = bounds("player_insets_fixture")
        controlBounds().forEach { (tag, rect) ->
            assertTrue("$tag must remain below the platform's safe top edge", rect.top >= root.top + safe.top)
            assertTrue("$tag must clear the platform's safe left edge", rect.left >= root.left + safe.left)
            assertTrue("$tag must clear the platform's safe right edge", rect.right <= root.right - safe.right)
        }
    }

    private fun bounds(tag: String): Rect = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun controlBounds(): Map<String, Rect> = listOf("player_back", "player_episode_label", "player_favorite_options", "player_episode_picker")
        .associateWith(::bounds)

    private fun assertSameBounds(expected: Map<String, Rect>, actual: Map<String, Rect>, operation: String) {
        expected.forEach { (tag, before) ->
            val after = actual.getValue(tag)
            assertEquals("$operation must not move $tag horizontally", before.left, after.left, 1f)
            assertEquals("$operation must not move $tag vertically", before.top, after.top, 1f)
            assertEquals("$operation must not resize $tag", before.width, after.width, 1f)
        }
    }
}
