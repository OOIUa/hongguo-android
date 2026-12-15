// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Rect
import android.view.SurfaceView
import android.view.View
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
import androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ImmersiveFeedSwipeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun playingPictureTracksThePageInBothDirectionsAndReturnsAfterShortDrags() {
        verifySwipe(landscape = false)
    }

    @Test fun landscapePictureStaysCenteredBesideTheRailWhileSwipingInBothDirections() {
        verifySwipe(landscape = true)
    }

    @Test fun portraitVideoFillsTheTallPageWithEvenSideCroppingAcrossSwipes() {
        verifySwipe(landscape = false, portraitVideo = true)
    }

    private fun verifySwipe(landscape: Boolean, portraitVideo: Boolean = false) {
        val floatingBar = !landscape && !portraitVideo
        val originalOrientation = compose.activity.requestedOrientation
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val orientation = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == orientation }
        val id = System.nanoTime().toULong().toString()
        val cards = (1..2).map { DramaCard("$id$it", "滑动测试 $it", "", 1, "", firstEpisodeVid = "$id${it}1") }
        val home = FeedState(items = cards, loaded = true, hasMore = false)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val quality = model.state.value.playbackQuality.takeIf { it.isNotEmpty() }?.let { "$it.exact" } ?: "best.resolution"
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val files = cards.map { cache.resolve("${it.firstEpisodeVid}_$quality.play.mp4") }
        try {
            if (portraitVideo) writeDownloadFixtureMp4(files.first(), videoFrames = 180, width = 144, height = 256)
            else writeDownloadFixtureMp4(files.first(), videoFrames = 180)
            files.first().copyTo(files.last())
            cards.forEach { card ->
                Safeguards.cacheSet(Safeguards.cacheKey("episodes", card.id), mapOf(
                    "meta" to mapOf("title" to card.title),
                    "episodes" to listOf(mapOf("vid" to card.firstEpisodeVid, "index" to 1, "title" to "第 1 集")),
                ), 120)
            }
            compose.setContent {
                val state by model.state.collectAsStateWithLifecycle()
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                    ImmersiveVideoHost(model.immersivePlayback) {
                        // A floating bar reserves space inside the feed. The classic bar sits outside it.
                        val rail = if (landscape) 72.dp else 0.dp
                        val inset = if (floatingBar) 0.dp else 56.dp
                        Box(Modifier.fillMaxSize().padding(start = rail, bottom = inset), contentAlignment = Alignment.Center) {
                            // The 9:16 fixture loses about 11.6% of its width in this viewport, regardless of device size.
                            val page = if (portraitVideo) Modifier.aspectRatio(1080f / 2172f) else Modifier.fillMaxSize()
                            CompositionLocalProvider(LocalNavClearance provides (if (floatingBar) 56.dp else 0.dp)) {
                                Box(page) { ImmersiveHome(state.copy(home = home, preloadRecommend = false), model) }
                            }
                        }
                    }
                }
            }

            val feed = compose.onNodeWithTag("immersive_feed")
            // In a short landscape window the downward swipe can start over the centered channel tabs.
            val swipeX = if (landscape) .2f else .5f
            val resizeMode = if (portraitVideo) RESIZE_MODE_ZOOM else RESIZE_MODE_FIT
            var view = awaitPlayingView(model, cards.first(), resizeMode)
            for (page in cards.indices) {
                val direction = if (page == 0) -1 else 1
                val before = frame(page, view)
                val pageHeight = feed.fetchSemanticsNode().size.height
                assertEquals(pageHeight, before.player.height())
                if (floatingBar) {
                    val hostHeight = compose.runOnIdle { model.immersivePlayback.hostBoundsInRoot.height.toInt() }
                    assertEquals(hostHeight - with(compose.density) { 56.dp.roundToPx() }, pageHeight)
                }
                if (portraitVideo) {
                    val left = before.player.left - before.surface.left
                    val right = before.surface.right - before.player.right
                    assertTrue("Both sides of the picture must extend past the page", left > 0 && right > 0)
                    assertEquals(left.toFloat(), right.toFloat(), 1f)
                    assertTrue(left + right <= before.surface.width() * .12f + 1f)
                    assertEquals(pageHeight, before.surface.height())
                    assertEquals(pageHeight * 9f / 16f, before.surface.width().toFloat(), 1f)
                } else {
                    assertTrue(before.player.contains(before.surface))
                }
                feed.performTouchInput {
                    down(Offset(width * swipeX, center.y - height * direction * .3f))
                    repeat(5) { moveBy(Offset(0f, height * direction * .04f), delayMillis = 24) }
                }
                try {
                    assertFollowsPage(before, frame(page, view), direction)
                    // The pager changes its nearest page at halfway. The playing card must keep moving.
                    feed.performTouchInput { moveBy(Offset(0f, height * direction * .4f), delayMillis = 120) }
                    val pastHalf = frame(page, view)
                    assertTrue((pastHalf.pageY - before.pageY) * direction > pageHeight / 2f)
                    assertFollowsPage(before, pastHalf, direction)
                    feed.performTouchInput { moveBy(Offset(0f, -height * direction * .4f), delayMillis = 120) }
                } finally {
                    feed.performTouchInput {
                        moveBy(Offset.Zero, delayMillis = 180) // Let go without flinging.
                        up()
                    }
                }
                assertEquals(before, frame(page, view))

                feed.performTouchInput {
                    val anchor = Offset(width * swipeX, center.y)
                    val offset = Offset(0f, height * direction * .32f)
                    swipe(anchor - offset, anchor + offset, 240)
                }
                val target = 1 - page
                view = awaitPlayingView(model, cards[target], resizeMode)
                assertEquals(before, frame(target, view))
            }
        } finally {
            compose.runOnIdle { model.selectTab(AppTab.MINE) }
            compose.waitForIdle()
            files.forEach { it.delete() }
            compose.activityRule.scenario.onActivity { it.requestedOrientation = originalOrientation }
        }
    }

    private fun awaitPlayingView(model: HongguoViewModel, card: DramaCard, resizeMode: Int): PlayerView {
        var view: PlayerView? = null
        compose.waitUntil(12_000) {
            view = compose.runOnIdle {
                val host = model.immersivePlayback
                host.surfacePlayer?.takeIf { it.isPlaying }?.let { host.renderedView(card.id, it) }
                    ?.takeIf { it.resizeMode == resizeMode && !it.isLayoutRequested }
            }
            view != null
        }
        return requireNotNull(view)
    }

    private data class Frame(val pageY: Float, val player: Rect, val surface: Rect)

    private fun frame(page: Int, view: PlayerView): Frame {
        compose.waitForIdle()
        val node = compose.onNodeWithTag("immersive_page_$page").fetchSemanticsNode()
        // boundsInWindow clips a partly scrolled page. Keep its full size throughout the drag.
        val origin = node.positionInWindow
        val size = node.size
        return compose.runOnIdle {
            assertSame(view, compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().single())
            val surface = view.videoSurfaceView as SurfaceView
            assertTrue(view.isAttachedToWindow && surface.holder.surface.isValid)
            val player = view.windowBounds()
            val picture = surface.windowBounds()
            assertEquals(size.width, player.width())
            assertEquals(size.height, player.height())
            for (bounds in listOf(player, picture)) {
                assertEquals(origin.x + size.width / 2f, bounds.exactCenterX(), 1f)
                assertEquals(origin.y + size.height / 2f, bounds.exactCenterY(), 1f)
            }
            Frame(origin.y, player, picture)
        }
    }

    private fun View.windowBounds(): Rect {
        val (x, y) = IntArray(2).also { getLocationInWindow(it) }
        return Rect(x, y, x + width, y + height)
    }

    private fun assertFollowsPage(before: Frame, during: Frame, direction: Int) {
        val dy = during.pageY - before.pageY
        assertTrue("Expected a partial page drag, got $dy px", dy * direction > 32f)
        assertTranslation(before.player, during.player, dy)
        assertTranslation(before.surface, during.surface, dy)
    }

    private fun assertTranslation(before: Rect, during: Rect, dy: Float) {
        assertEquals(before.width(), during.width())
        assertEquals(before.height(), during.height())
        assertEquals(dy, (during.top - before.top).toFloat(), 1f)
    }
}
