package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.util.Config
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LandscapeEpisodePagerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun centerSwipeMovesTheCurrentVideoBeforeReleaseAndCancelReturnsToIt() {
        val fixtureId = System.nanoTime().toULong().toString()
        val episodes = (1..2).map { Episode("$fixtureId$it", it, "第 $it 集") }
        // A non-numeric series ID keeps the comments request local.
        val card = DramaCard("landscape-$fixtureId", "横屏跟手测试", "", episodes.size, "")
        val detail = DramaDetail(card.id, card.title, "", "", episodes)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previous = model.state.value
        val originalOrientation = compose.activity.requestedOrientation
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val quality = previous.playbackQuality.ifEmpty { "best" }
        val cacheKey = if (quality == "best") "best.resolution" else "$quality.exact"
        val sources = episodes.map { File(cache, "${it.id}_$cacheKey.play.mp4") }

        try {
            writeDownloadFixtureMp4(sources.first())
            sources.first().copyTo(sources.last())
            compose.runOnIdle { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
            compose.runOnIdle {
                model.setAutoPlayNext(false)
                model.setLandscapeMiddleGesture(LandscapeVerticalGesture.SWITCH_EPISODE)
                model.playFromPreview(card, episodes.first(), 0, preloadedDetail = detail)
            }
            awaitFrame(model, 0)
            val portraitView = compose.runOnIdle { playerViews(compose.activity.window.decorView).single() }
            compose.onNodeWithTag("player_episode_comments").performClick()
            val drawer = compose.onNodeWithTag("episodeComments.drawer")
            val stage = compose.onNodeWithTag("player_video_stage")
            drawer.assertIsDisplayed()
            assertEquals(stage.fetchSemanticsNode().boundsInRoot.bottom, drawer.fetchSemanticsNode().boundsInRoot.top, 2f)
            compose.runOnIdle { compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
            compose.waitUntil(10_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            compose.waitForIdle()
            compose.runOnIdle {
                assertSame("Rotation must keep the player view",
                    portraitView, playerViews(compose.activity.window.decorView).single())
            }
            drawer.assertIsDisplayed()
            assertTrue(drawer.fetchSemanticsNode().boundsInRoot.left >= stage.fetchSemanticsNode().boundsInRoot.right - 2f)
            compose.onNodeWithTag("episodeComments.done").performClick()
            drawer.assertDoesNotExist()

            val initialRequest = model.state.value.video?.requestId
            val originY = compose.runOnIdle {
                val current = playerViews(compose.activity.window.decorView).single()
                current.player?.pause()
                screenY(current)
            }
            val surface = compose.onNodeWithTag("player_toggle")
            surface.performTouchInput {
                down(Offset(width * .5f, height * .68f))
                moveTo(Offset(width * .5f, height * .54f))
                moveTo(Offset(width * .5f, height * .43f))
            }
            compose.waitUntil(5_000) {
                compose.runOnIdle {
                    playerViews(compose.activity.window.decorView).singleOrNull()?.let { screenY(it) < originY - 16 } == true
                }
            }
            assertEquals("A drag must not select a different episode before release", 0, model.state.value.episodePosition)
            assertEquals(initialRequest, model.state.value.video?.requestId)

            surface.performTouchInput { cancel() }
            compose.waitUntil(5_000) {
                compose.runOnIdle {
                    playerViews(compose.activity.window.decorView).singleOrNull()?.let { abs(screenY(it) - originY) <= 2 } == true
                }
            }
            assertEquals(initialRequest, model.state.value.video?.requestId)
            compose.runOnIdle {
                assertTrue("The current episode must remain paused after a canceled swipe",
                    playerViews(compose.activity.window.decorView).single().player?.playWhenReady == false)
            }

            surface.performTouchInput {
                swipe(Offset(width * .5f, height * .75f), Offset(width * .5f, height * .24f), durationMillis = 420)
            }
            awaitFrame(model, 1)
            compose.runOnIdle { assertEquals(1, playerViews(compose.activity.window.decorView).size) }
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.setAutoPlayNext(previous.autoPlayNext)
                model.setLandscapeMiddleGesture(previous.playerGestures.middleVertical)
                compose.activity.requestedOrientation = originalOrientation
            }
            sources.forEach(File::delete)
        }
    }

    private fun awaitFrame(model: HongguoViewModel, position: Int) {
        compose.waitUntil(15_000) {
            model.state.value.let { it.episodePosition == position && (it.firstFrameRendered || it.playbackError != null) }
        }
        assertNull(model.state.value.playbackError)
        assertTrue(model.state.value.firstFrameRendered)
    }

    private fun screenY(view: View): Int = IntArray(2).let { coordinates ->
        view.getLocationOnScreen(coordinates)
        coordinates[1]
    }

    private fun playerViews(view: View): List<PlayerView> = when (view) {
        is PlayerView -> listOf(view).filter { it.player != null }
        is ViewGroup -> (0 until view.childCount).flatMap { playerViews(view.getChildAt(it)) }
        else -> emptyList()
    }
}
