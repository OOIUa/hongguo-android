package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.util.Config
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortraitEpisodeSwipeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val surface get() = compose.onNodeWithTag("player_toggle")
    private val fullScreen get() = compose.onNodeWithTag("player_full_screen")

    @Test fun rotationWithInfoOpenRestoresPaging() = withWideVideo {
        fullScreen.performTouchInput { click(center) }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        compose.waitForIdle()
        compose.onNodeWithTag("player_top_title").performClick()
        compose.onNodeWithTag("player_info_panel").assertIsDisplayed()
        rotateToPortrait()
        compose.onNodeWithTag("player_info_panel").assertDoesNotExist()
        surface.assertIsEnabled()
        surface.performTouchInput {
            swipe(Offset(center.x, height * .62f), Offset(center.x, height * .16f), 220)
        }
    }

    @Test fun verticalSwipeStartingOnFullScreenButtonPages() = withWideVideo {
        val start = fullScreen.fetchSemanticsNode().boundsInRoot.center - surface.fetchSemanticsNode().boundsInRoot.topLeft
        surface.performTouchInput { swipe(start, start - Offset(0f, height * .56f), 250) }
        assertEquals(Configuration.ORIENTATION_PORTRAIT, compose.activity.resources.configuration.orientation)
    }

    @Test fun shortVerticalFlickAfterSidewaysStartPages() = withWideVideo {
        surface.performTouchInput {
            val start = center
            down(start)
            val x = 44.dp.toPx()
            moveTo(start + Offset(x, 0f))
            for (step in 1..4) moveTo(start + Offset(x, -20.dp.toPx() * step), delayMillis = 12)
            up()
        }
    }

    @Test fun verticalTurnWithSomeHorizontalDriftPages() = withWideVideo {
        surface.performTouchInput {
            down(center)
            val x = height * .11f
            moveTo(center + Offset(x, 0f))
            for (step in 1..5) moveTo(center + Offset(x, -height * .03f * step))
            up()
        }
    }

    private fun rotateToPortrait() {
        compose.runOnIdle {
            compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        compose.waitForIdle()
    }

    private fun withWideVideo(swipeToNext: () -> Unit) {
        val id = System.nanoTime().toULong().toString()
        val episodes = (1..2).map { Episode("$id$it", it, "第 $it 集") }
        val card = DramaCard(id, "竖屏切集测试", "", episodes.size, "")
        val detail = DramaDetail(id, card.title, "", "", episodes)
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previous = model.state.value
        val originalOrientation = compose.activity.requestedOrientation
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val quality = previous.playbackQuality.ifEmpty { "best" }
        val key = if (quality == "best") "best.resolution" else "$quality.exact"
        val sources = episodes.map { File(cache, "${it.id}_$key.play.mp4") }
        try {
            writeDownloadFixtureMp4(sources.first())
            sources.first().copyTo(sources.last())
            compose.runOnIdle {
                model.setAutoPlayNext(false)
                model.playFromPreview(card, episodes.first(), 0, preloadedDetail = detail)
            }
            rotateToPortrait()
            compose.waitUntil(12_000) { fullScreen.isDisplayed() }
            assertNull(model.state.value.playbackError)
            assertEquals(0, model.state.value.episodePosition)
            swipeToNext()
            compose.waitUntil(12_000) {
                val state = model.state.value
                state.episodePosition == 1 && (state.firstFrameRendered || state.playbackError != null)
            }
            assertNull(model.state.value.playbackError)
            assertEquals(episodes.last().id, model.state.value.video?.episodeId)
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.removeHistory(card.id)
                model.setAutoPlayNext(previous.autoPlayNext)
                compose.activity.requestedOrientation = originalOrientation
            }
            sources.forEach(File::delete)
        }
    }
}
