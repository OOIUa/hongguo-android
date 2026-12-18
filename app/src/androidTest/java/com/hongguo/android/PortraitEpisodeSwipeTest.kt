// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewConfiguration
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.util.Config
import java.io.File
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
class PortraitEpisodeSwipeTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val surface get() = compose.onNodeWithTag("player_toggle")
    private val fullScreen get() = compose.onNodeWithTag("player_full_screen")

    @Test fun portraitTitleOpensDetailsAndBackReturnsToTheSameEpisode() = withPlayer { model, _ ->
        val video = requireNotNull(model.state.value.video)
        compose.onNodeWithTag("player_drama_title").performTouchInput { click() }
        compose.waitUntil(8_000) { !model.state.value.playerOpen && compose.onNodeWithTag("detail_back").isDisplayed() }
        assertTrue(model.state.value.detailReturnsToPlayer)
        compose.onNodeWithTag("detail_back").performClick()
        compose.waitUntil(8_000) { model.state.value.playerOpen && surface.isDisplayed() }
        assertEquals(video.requestId, model.state.value.video?.requestId)
        compose.onNodeWithTag("player_episode_label").assertTextEquals("第 1 集")
        compose.onNodeWithTag("player_episode_picker").performTouchInput { click() }
        compose.onNodeWithTag("player_episode_list").assertIsDisplayed()
    }

    @Test fun landscapeInfoOpensFullDetailsAndBackResumesTheSameEpisode() = withPlayer { model, player ->
        val video = requireNotNull(model.state.value.video)
        fullScreen.performTouchInput { click(center) }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        compose.onNodeWithTag("player_episode_picker").assertIsDisplayed()
        compose.onNodeWithTag("player_top_title").performClick()
        compose.onNodeWithTag("player_info_panel").assertIsDisplayed()
        compose.runOnIdle { player.seekTo(5_000) }
        compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying && player.currentPosition >= 5_000 } }
        compose.onNodeWithTag("player_info_detail").assertTextEquals("查看详情").performClick()

        compose.waitUntil(8_000) { !model.state.value.playerOpen && compose.onNodeWithTag("detail_back").isDisplayed() }
        assertTrue(model.state.value.detailReturnsToPlayer)
        val savedPosition = model.state.value.resumePositionMs
        assertTrue("Opening details must save the current position", savedPosition >= 5_000)
        compose.onNodeWithTag("player_episode_panel").assertDoesNotExist()
        compose.onNodeWithTag("detail_back").performClick()
        compose.waitUntil(8_000) { model.state.value.playerOpen && surface.isDisplayed() }
        compose.onNodeWithTag("player_info_panel").assertDoesNotExist()
        assertEquals(video.requestId, model.state.value.video?.requestId)
        compose.waitUntil(5_000) { compose.runOnIdle { currentPlayer()?.isPlaying == true } }
        compose.runOnIdle { assertTrue(requireNotNull(currentPlayer()).currentPosition >= savedPosition - 500) }
    }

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

    @Test fun holdDownLocksOnceAndRepeatingUnlocksEvenAfterPause() = withPlayer { model, player ->
        val preference = model.state.value.playbackSpeed
        val expectedSpeed = maxOf(2f, preference)
        hold()
        dragDown()
        assertEquals(expectedSpeed, model.state.value.sessionPlaybackSpeed)
        assertEquals(preference, model.state.value.playbackSpeed)
        compose.runOnIdle {
            assertEquals(expectedSpeed, player.playbackParameters.speed, .001f)
            player.pause()
        }
        compose.waitForIdle()
        assertEquals(expectedSpeed, model.state.value.sessionPlaybackSpeed)
        compose.runOnIdle { player.play() }
        compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
        hold()
        dragDown()
        assertNull(model.state.value.sessionPlaybackSpeed)
        compose.runOnIdle { assertEquals(preference, player.playbackParameters.speed, .001f) }
    }

    @Test fun speedDragPreviewsUntilReleaseAndQuickSelectionClosesThePopup() = withPlayer { model, player ->
        val prefs = compose.activity.getSharedPreferences(ThemePreferences.FILE, 0)
        compose.runOnIdle {
            model.setPlaybackSpeedStyle(PlaybackSpeedStyle.GLASS)
            model.setPlaybackSpeed(1f)
        }
        compose.onNodeWithTag("player_speed").performClick()
        val slider = compose.onNodeWithTag("player_speed_slider").assertIsDisplayed()
        slider.performTouchInput {
            down(center)
            moveTo(Offset(width * .70f, center.y))
            moveTo(Offset(width * .84f, center.y))
        }
        try {
            compose.waitUntil(5_000) { compose.runOnIdle { player.playbackParameters.speed > 1f } }
            compose.runOnIdle {
                assertSame(player, currentPlayer())
                assertTrue(player.playWhenReady)
                assertEquals(1f, player.playbackParameters.pitch, .001f)
                assertEquals(1f, prefs.getFloat("playback_speed", 1f), .001f)
            }
        } finally {
            slider.performTouchInput { up() }
        }
        compose.waitForIdle()
        val saved = prefs.getFloat("playback_speed", 1f)
        assertTrue(saved > 1f)
        compose.runOnIdle { assertEquals(saved, player.playbackParameters.speed, .001f) }
        compose.onNodeWithTag("player_speed_1.5").assertIsDisplayed().performClick()
        compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
        compose.runOnIdle { assertEquals(1.5f, player.playbackParameters.speed, .001f) }
    }

    @Test fun switchingSpeedStylesPreservesPlaybackAndEachDragUsesItsOwnDirection() = withPlayer { model, player ->
        val request = requireNotNull(model.state.value.video).requestId
        fun checkPlayback(expected: Float) = compose.runOnIdle {
            assertSame(player, currentPlayer())
            assertEquals(request, model.state.value.video?.requestId)
            assertTrue(player.isPlaying)
            assertEquals(expected, model.state.value.playbackSpeed, .001f)
            assertEquals(expected, player.playbackParameters.speed, .001f)
        }
        fun open(style: PlaybackSpeedStyle, expected: Float) {
            compose.runOnIdle { model.setPlaybackSpeedStyle(style) }
            compose.onNodeWithTag("player_speed").performClick()
            compose.onNodeWithTag("player_speed_${style.key}").assertIsDisplayed()
            compose.onNodeWithTag("player_speed_value").assertTextEquals(playbackSpeedLabel(expected))
            checkPlayback(expected)
        }

        compose.runOnIdle { model.setPlaybackSpeed(.93f) }
        open(PlaybackSpeedStyle.GLASS, .93f)
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("player_speed_list").assertDoesNotExist()

        open(PlaybackSpeedStyle.RULER, .93f)
        speedControl("slider").performTouchInput {
            swipe(center, Offset(width * .32f, center.y), 240)
        }
        val rulerSpeed = compose.runOnIdle { model.state.value.playbackSpeed }
        assertTrue(rulerSpeed > .93f && rulerSpeed < 3f)
        speedControl("done").performClick()
        compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
        checkPlayback(rulerSpeed)

        open(PlaybackSpeedStyle.SIDE, rulerSpeed)
        speedControl("slider").performTouchInput {
            swipe(Offset(center.x, height * .8f), Offset(center.x, height * .24f), 240)
        }
        val sideSpeed = compose.runOnIdle { model.state.value.playbackSpeed }
        assertTrue(sideSpeed > rulerSpeed)
        checkPlayback(sideSpeed)
        speedControl("1.5").performClick()
        compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
        checkPlayback(1.5f)
    }

    @Test fun landscapeSpeedStylesKeepFineTuningAndPresetsReachableWhilePaused() = withPlayer { model, player ->
        compose.runOnIdle {
            player.pause()
            model.setPlaybackSpeed(.93f)
        }
        fullScreen.performTouchInput { click(center) }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        for (style in PlaybackSpeedStyle.entries) {
            val speed = model.state.value.playbackSpeed
            compose.runOnIdle { model.setPlaybackSpeedStyle(style) }
            compose.onNodeWithTag("player_speed").performClick()
            compose.onNodeWithTag("player_speed_${style.key}").assertIsDisplayed()
            speedControl("slider")
            speedControl("plus").performClick()
            compose.runOnIdle { assertEquals(speed + .01f, player.playbackParameters.speed, .001f) }
            speedControl("minus").performClick()
            compose.runOnIdle { assertEquals(speed, player.playbackParameters.speed, .001f) }
            speedControl("1.5").performClick()
            compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
            compose.runOnIdle {
                assertSame(player, currentPlayer())
                assertFalse(player.playWhenReady)
                assertEquals(1.5f, player.playbackParameters.speed, .001f)
            }
        }
    }

    private fun speedControl(name: String) = compose.onNodeWithTag("player_speed_$name")
        .apply { if (!isDisplayed()) performScrollTo() }.assertIsDisplayed()

    @Test fun speedPopupReopensDuringDismissalAndOutsideTapsKeepPlaybackUnchanged() = withPlayer { model, player ->
        compose.runOnIdle { model.setPlaybackSpeed(.93f) }
        val button = compose.onNodeWithTag("player_speed")
        val popup = compose.onNodeWithTag("player_speed_list")
        val scrim = compose.onNodeWithTag("player_speed_scrim")
        fun tapOutside() = scrim.performTouchInput { click(Offset(width * .2f, height * .3f)) }

        button.performClick()
        popup.assertIsDisplayed()
        compose.mainClock.autoAdvance = false
        try {
            tapOutside()
            compose.mainClock.advanceTimeBy(48)
            // Reverse the exit even if the fading scrim still shields the player from touch.
            button.performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        } finally {
            compose.mainClock.autoAdvance = true
        }
        popup.assertIsDisplayed()
        compose.onNodeWithTag("player_speed_value").assertTextEquals("0.93×")
        tapOutside()
        popup.assertDoesNotExist()
        scrim.assertDoesNotExist()
        button.assertIsDisplayed()
        compose.runOnIdle {
            assertSame(player, currentPlayer())
            assertTrue(player.isPlaying)
            assertEquals(.93f, player.playbackParameters.speed, .001f)
            assertEquals(.93f, model.state.value.playbackSpeed, .001f)
        }
    }

    @Test fun customSpeedPreservesPauseAndPitchThenSurvivesHoldAndEpisodeChange() =
        withPlayer(expectedPosition = 1) { model, player ->
            compose.runOnIdle {
                player.pause()
                player.seekTo(4_000)
            }
            compose.waitUntil(5_000) { compose.runOnIdle { player.playbackState == Player.STATE_READY } }
            val position = compose.runOnIdle { player.currentPosition }
            compose.onNodeWithTag("player_speed").performClick()
            compose.onNodeWithTag("player_speed_slider").performSemanticsAction(SemanticsActions.SetProgress) { it(.93f) }
            compose.onNodeWithTag("player_speed_plus").performClick()
            compose.runOnIdle { assertEquals(.94f, player.playbackParameters.speed, .001f) }
            compose.onNodeWithTag("player_speed_minus").performClick()
            compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
            compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
            compose.runOnIdle {
                assertSame(player, currentPlayer())
                assertFalse(player.playWhenReady)
                assertTrue(kotlin.math.abs(position - player.currentPosition) < 250)
                assertEquals(1f, player.playbackParameters.pitch, .001f)
                assertEquals(.93f, player.playbackParameters.speed, .001f)
                player.play()
            }
            compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
            hold()
            try {
                compose.runOnIdle {
                    assertEquals(2f, player.playbackParameters.speed, .001f)
                    assertEquals(.93f, model.state.value.playbackSpeed, .001f)
                }
            } finally {
                surface.performTouchInput { up() }
            }
            compose.waitUntil(5_000) { compose.runOnIdle { player.playbackParameters.speed == .93f } }
            compose.runOnIdle { model.playEpisode(1) }
            compose.waitUntil(8_000) {
                val state = model.state.value
                state.episodePosition == 1 && state.firstFrameRendered && compose.runOnIdle { player.isPlaying }
            }
            compose.runOnIdle {
                assertSame(player, currentPlayer())
                assertEquals(.93f, player.playbackParameters.speed, .001f)
            }
        }

    @Test fun landscapeSpeedSliderClearsTheLockAndMoreMenuSharesItsValue() = withPlayer { model, player ->
        fullScreen.performTouchInput { click(center) }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
        compose.runOnIdle {
            player.pause()
            model.togglePlaybackSpeedLock(requireNotNull(model.state.value.video).requestId)
        }
        assertTrue(model.state.value.sessionPlaybackSpeed != null)
        compose.onNodeWithTag("player_speed").performClick()
        compose.onNodeWithTag("player_speed_slider").assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(.87f) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
        assertNull(model.state.value.sessionPlaybackSpeed)
        compose.onNodeWithTag("player_more").performClick()
        compose.onNodeWithTag("player_more_speed_plus").performScrollTo().assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(.88f, player.playbackParameters.speed, .001f) }
        compose.onNodeWithTag("player_more_speed_slider").performScrollTo()
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.13f) }
        compose.runOnIdle { assertEquals(1.13f, player.playbackParameters.speed, .001f) }
        compose.onNodeWithTag("player_more_speed_1.5×").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1.5f, player.playbackParameters.speed, .001f) }
    }

    @Test fun landscapeHoldDownLocksAndManualSelectionClearsTheLock() = withPlayer { model, player ->
        val preference = model.state.value.playbackSpeed
        val expectedSpeed = maxOf(2f, preference)
        try {
            fullScreen.performTouchInput { click(center) }
            compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE }
            compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
            hold()
            dragDown()
            assertEquals(expectedSpeed, model.state.value.sessionPlaybackSpeed)
            compose.runOnIdle { model.setPlaybackSpeed(1.5f) }
            compose.waitUntil(5_000) { compose.runOnIdle { player.playbackParameters.speed == 1.5f } }
            assertNull(model.state.value.sessionPlaybackSpeed)
        } finally {
            compose.runOnIdle { model.setPlaybackSpeed(preference) }
        }
    }

    @Test fun horizontalScrubCannotAlsoLockSpeed() = withPlayer { model, player ->
        hold()
        surface.performTouchInput {
            moveTo(center + Offset(width * .25f, 0f))
            moveTo(center + Offset(width * .25f, 100.dp.toPx()))
            up()
        }
        compose.waitForIdle()
        assertNull(model.state.value.sessionPlaybackSpeed)
        compose.runOnIdle { assertTrue(player.currentPosition > 2_000) }
    }

    @Test fun pinchDuringHoldNeverLocksSpeed() = withPlayer { model, _ ->
        hold()
        surface.performTouchInput {
            down(1, center - Offset(0f, 60.dp.toPx()))
            moveTo(1, center - Offset(0f, 120.dp.toPx()))
            moveTo(0, center + Offset(0f, 100.dp.toPx()))
            up(0)
            up(1)
        }
        compose.waitForIdle()
        assertTrue(model.state.value.playerNotice?.contains("已进入竖屏沉浸") == true)
        assertNull(model.state.value.sessionPlaybackSpeed)
    }

    @Test fun pausingDuringHoldCancelsTemporarySpeed() = withPlayer { model, player ->
        hold()
        compose.runOnIdle { player.pause() }
        compose.mainClock.advanceTimeBy(650)
        dragDown()
        assertNull(model.state.value.sessionPlaybackSpeed)
    }

    @Test fun endingDuringHoldCancelsTemporarySpeed() = withPlayer { model, player ->
        hold()
        compose.runOnIdle { player.seekTo(player.duration) }
        compose.waitUntil(5_000) { compose.runOnIdle { player.playbackState == Player.STATE_ENDED } }
        dragDown()
        assertNull(model.state.value.sessionPlaybackSpeed)
    }

    private fun hold() {
        compose.mainClock.autoAdvance = false
        try {
            surface.performTouchInput { down(center) }
            compose.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout() + 150L)
            compose.mainClock.advanceTimeByFrame()
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun dragDown() {
        surface.performTouchInput {
            moveTo(center + Offset(0f, 75.dp.toPx()))
            moveTo(center + Offset(0f, 105.dp.toPx()))
            up()
        }
        compose.waitForIdle()
    }

    private fun currentPlayer() = compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>()
        .mapNotNull { it.player }.singleOrNull()

    private fun withPlayer(expectedPosition: Int = 0, check: (HongguoViewModel, Player) -> Unit) =
        withWideVideo(expectedPosition, videoFrames = 180) { model ->
            val player = compose.runOnIdle { requireNotNull(currentPlayer()) }
            compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
            check(model, player)
        }

    private fun rotateToPortrait() {
        compose.runOnIdle {
            compose.activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        compose.waitForIdle()
    }

    private fun withWideVideo(
        expectedPosition: Int = 1,
        videoFrames: Int = 12,
        action: (HongguoViewModel) -> Unit,
    ) {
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
            writeDownloadFixtureMp4(sources.first(), videoFrames = videoFrames)
            sources.first().copyTo(sources.last())
            compose.runOnIdle {
                model.setAutoPlayNext(false)
                model.playFromPreview(card, episodes.first(), 0, preloadedDetail = detail)
            }
            rotateToPortrait()
            compose.waitUntil(12_000) { fullScreen.isDisplayed() }
            assertNull(model.state.value.playbackError)
            assertEquals(0, model.state.value.episodePosition)
            action(model)
            compose.waitUntil(12_000) {
                val state = model.state.value
                state.episodePosition == expectedPosition && (state.firstFrameRendered || state.playbackError != null)
            }
            assertNull(model.state.value.playbackError)
            assertEquals(episodes[expectedPosition].id, model.state.value.video?.episodeId)
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.removeHistory(card.id)
                model.setAutoPlayNext(previous.autoPlayNext)
                if (model.state.value.playbackSpeed != previous.playbackSpeed) model.setPlaybackSpeed(previous.playbackSpeed)
                if (model.state.value.playbackSpeedStyle != previous.playbackSpeedStyle) {
                    model.setPlaybackSpeedStyle(previous.playbackSpeedStyle)
                }
                compose.activity.requestedOrientation = originalOrientation
            }
            sources.forEach(File::delete)
        }
    }
}
