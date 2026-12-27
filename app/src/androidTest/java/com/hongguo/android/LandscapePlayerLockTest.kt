package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.view.ViewConfiguration
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.AccessibilityManager
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.danmaku.DanmakuSettings
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LandscapePlayerLockTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private lateinit var media: File
    private lateinit var player: Player
    private val pinStatus = mutableStateOf(false)
    private val accessibility = object : AccessibilityManager {
        override fun calculateRecommendedTimeoutMillis(originalTimeoutMillis: Long, containsIcons: Boolean,
                containsText: Boolean, containsControls: Boolean): Long =
            if (containsControls) 6_000L else originalTimeoutMillis
    }
    private val surface get() = compose.onNodeWithTag("player_locked_surface")
    private val unlock get() = compose.onNodeWithTag("player_touch_unlock")

    @Before fun openLocalPlayer() {
        media = File.createTempFile("touch-lock-", ".wav", compose.activity.cacheDir)
        writeSilentWave(media)
        val episodes = (1..2).map { Episode(it.toString(), it, "第 $it 集") }
        val detail = DramaDetail("lock-fixture", "触控锁回归", "", "", episodes)
        val state = HongguoUiState(detail = detail, playerOpen = true, firstFrameRendered = true,
            video = PreparedVideo(episodes.first().id, media.absolutePath, 1), danmaku = DanmakuSettings(enabled = false))
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                CompositionLocalProvider(LocalAccessibilityManager provides accessibility) {
                    HongguoTheme(applyToWindow = false) {
                        EpisodePlayerScreen(state.copy(landscapeStatusAlwaysVisible = pinStatus.value), model)
                    }
                }
            }
        }
        compose.waitUntil(8_000) { compose.onNodeWithTag("player_view").isDisplayed() }
        onView(isAssignableFrom(PlayerView::class.java)).check { view, error ->
            if (error != null) throw error
            player = requireNotNull((view as PlayerView).player)
        }
        compose.waitUntil(8_000) { compose.runOnIdle { player.isPlaying && player.isCurrentMediaItemSeekable } }
    }

    @After fun removeLocalMedia() { if (::media.isInitialized) media.delete() }

    @Test fun directHorizontalSwipesSeekOnlyInLandscapeAndPreservePause() {
        val seeks = mutableListOf<Long>()
        compose.runOnIdle { player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks += new.positionMs
            }
        }) }
        for (landscape in listOf(false, true)) {
            rotate(landscape)
            compose.runOnIdle {
                player.pause()
                player.seekTo(40_000)
            }
            compose.waitUntil(5_000) { compose.runOnIdle { player.currentPosition in 39_000..41_000 } }
            compose.runOnIdle { seeks.clear() }
            val toggle = compose.onNodeWithTag("player_toggle")
            toggle.performTouchInput {
                swipe(Offset(width * .2f, center.y), Offset(width * .8f, center.y), 300)
            }
            if (!landscape) {
                toggle.performTouchInput {
                    swipe(Offset(width * .8f, center.y), Offset(width * .2f, center.y), 300)
                }
                compose.runOnIdle {
                    assertTrue("Ordinary portrait swipes must not seek: $seeks", seeks.isEmpty())
                    assertTrue(player.currentPosition in 39_000..41_000)
                    assertFalse(player.playWhenReady)
                }
                continue
            }
            compose.waitUntil(5_000) { compose.runOnIdle { seeks.isNotEmpty() } }
            var forwardPosition = 0L
            compose.runOnIdle {
                forwardPosition = seeks.last()
                assertTrue("Right swipe must fast-forward: $seeks", forwardPosition > 45_000)
                assertTrue("Seeking must preserve pause", !player.playWhenReady)
                seeks.clear()
            }
            toggle.performTouchInput {
                swipe(Offset(width * .8f, center.y), Offset(width * .2f, center.y), 300)
            }
            compose.waitUntil(5_000) { compose.runOnIdle { seeks.isNotEmpty() } }
            compose.runOnIdle {
                assertTrue("Left swipe must rewind: $seeks", seeks.last() < forwardPosition - 5_000)
                assertTrue("Seeking must preserve pause", !player.playWhenReady)
                assertEquals(1f, player.playbackParameters.speed, .001f)
            }
        }
    }

    @Test fun heldHorizontalDragSwitchesFromSpeedToSeekOnlyInPortrait() {
        val seeks = mutableListOf<Long>()
        compose.runOnIdle { player.addListener(object : Player.Listener {
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) seeks += new.positionMs
            }
        }) }
        for (landscape in listOf(false, true)) {
            rotate(landscape)
            compose.runOnIdle { seeks.clear() }
            val toggle = compose.onNodeWithTag("player_toggle")
            compose.mainClock.autoAdvance = false
            try {
                toggle.performTouchInput { down(Offset(width * .3f, center.y)) }
                compose.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout() + 150L)
                compose.mainClock.advanceTimeByFrame()
                compose.runOnIdle { assertEquals(2f, player.playbackParameters.speed, .001f) }
                toggle.performTouchInput {
                    val start = Offset(width * .3f, center.y)
                    moveTo(start + Offset(1f, 0f))
                    moveTo(start + Offset(viewConfiguration.touchSlop * .75f, 0f))
                    moveTo(start - Offset(viewConfiguration.touchSlop * .75f, 0f))
                }
                compose.mainClock.advanceTimeByFrame()
                compose.runOnIdle {
                    assertEquals("Small drift must keep 2×", 2f, player.playbackParameters.speed, .001f)
                    assertTrue("Small drift must not seek: $seeks", seeks.isEmpty())
                }
                toggle.performTouchInput {
                    for (step in 1..6) moveTo(Offset(width * (.3f + step * .07f), center.y))
                }
                compose.mainClock.advanceTimeBy(100)
                compose.runOnIdle {
                    assertEquals(if (landscape) 2f else 1f, player.playbackParameters.speed, .001f)
                    assertTrue("A preview must not seek before release: $seeks", seeks.isEmpty())
                }
                if (landscape) compose.onNodeWithTag("player_drag_seek").assertDoesNotExist()
                else compose.onNodeWithTag("player_drag_seek").assertIsDisplayed()
            } finally {
                toggle.performTouchInput { up() }
                compose.mainClock.autoAdvance = true
            }
            compose.waitUntil(5_000) {
                compose.runOnIdle { player.playbackParameters.speed == 1f && (landscape || seeks.isNotEmpty()) }
            }
            compose.runOnIdle {
                if (landscape) assertTrue("Landscape hold must not seek: $seeks", seeks.isEmpty())
                else assertTrue("Portrait drag must fast-forward on release: $seeks", seeks.single() > 5_000L)
                assertTrue(player.playWhenReady)
            }
        }
    }

    @Test fun pinnedStatusStaysInTheSameCornerWhenControlsHideOrLock() {
        rotate(landscape = true)
        compose.runOnIdle { pinStatus.value = true }
        val status = compose.onNodeWithTag("player_system_status")
        val bounds = status.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val more = compose.onNodeWithTag("player_more").fetchSemanticsNode().boundsInRoot
        assertTrue("Status must not cover the more button", bounds.left >= more.right)
        fun assertPinned() {
            val current = status.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            assertEquals(bounds.right, current.right, 1f)
            assertEquals(bounds.center.y, current.center.y, 1f)
            compose.onNodeWithTag("player_clock", useUnmergedTree = true).assertIsDisplayed()
        }
        compose.mainClock.advanceTimeBy(6_500)
        compose.onNodeWithTag("player_top_bar").assertDoesNotExist()
        assertPinned()
        compose.onNodeWithTag("player_toggle").performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(ViewConfiguration.getDoubleTapTimeout() + 250L)
        compose.onNodeWithTag("player_touch_lock").performTouchInput { click() }
        assertOnlyUnlockIsOffered()
        assertPinned()
        awaitHiddenUnlock()
        assertPinned()
        rotate(landscape = false)
        status.assertDoesNotExist()
    }

    @Test fun landscapeDoubleTapTogglesPlaybackWithoutRevealingHiddenControls() {
        rotate(landscape = true)
        val toggle = compose.onNodeWithTag("player_toggle")
        val topBar = compose.onNodeWithTag("player_top_bar")
        val seek = compose.onNodeWithTag("player_seek")
        val resume = compose.onNodeWithTag("player_resume")
        fun assertControlsHidden() {
            topBar.assertDoesNotExist()
            compose.onNodeWithTag("player_system_status").assertDoesNotExist()
            seek.assertDoesNotExist()
            resume.assertDoesNotExist()
        }

        topBar.assertIsDisplayed()
        compose.mainClock.advanceTimeBy(6_500L)
        assertControlsHidden()

        toggle.performTouchInput { doubleClick(center) }
        compose.waitUntil(5_000) { compose.runOnIdle { !player.playWhenReady } }
        assertControlsHidden()

        toggle.performTouchInput { doubleClick(center) }
        compose.waitUntil(5_000) { compose.runOnIdle { player.playWhenReady } }
        assertControlsHidden()

        toggle.performTouchInput { doubleClick(center) }
        compose.waitUntil(5_000) { compose.runOnIdle { !player.playWhenReady } }
        assertControlsHidden()
        toggle.performTouchInput { click(center) }
        compose.mainClock.advanceTimeBy(ViewConfiguration.getDoubleTapTimeout() + 250L)
        topBar.assertIsDisplayed()
        seek.assertIsDisplayed()
        compose.runOnIdle { assertFalse(player.playWhenReady) }

        compose.runOnIdle { player.play() }
        compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
        compose.mainClock.advanceTimeBy(6_500L)
        assertControlsHidden()
        compose.runOnIdle { player.pause() }
        topBar.assertIsDisplayed()
        resume.assertIsDisplayed()
    }

    @Test fun lockedGesturesLeaveTransportAloneAndOnlyRevealUnlock() {
        rotate(landscape = true)
        val commands = mutableListOf<String>()
        compose.runOnIdle { player.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { commands += "play=$playWhenReady" }
            override fun onPlaybackParametersChanged(parameters: PlaybackParameters) { commands += "speed=${parameters.speed}" }
            override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
                if (reason == Player.DISCONTINUITY_REASON_SEEK) commands += "seek=${new.positionMs}"
            }
        }) }
        val lock = compose.onNodeWithTag("player_touch_lock").assertIsDisplayed().assertContentDescriptionEquals("锁屏")
        val lockBounds = lock.fetchSemanticsNode().boundsInRoot
        val brightness = compose.onNodeWithTag("player_brightness").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("Lock must clear brightness", brightness.bottom <= lockBounds.top)
        lock.performTouchInput { click() }
        assertOnlyUnlockIsOffered()
        assertEquals(lockBounds, unlock.fetchSemanticsNode().boundsInRoot)
        compose.mainClock.advanceTimeBy(4_500)
        unlock.assertIsDisplayed()
        surface.performTouchInput {
            doubleClick(center)
            swipeUp()
        }
        surface.performTouchInput { down(Offset(width * .25f, center.y)) }
        compose.mainClock.advanceTimeBy(ViewConfiguration.getLongPressTimeout() + 150L)
        surface.performTouchInput {
            moveTo(Offset(width * .75f, center.y), delayMillis = 100)
            up()
        }
        compose.onNodeWithTag("episode_page_0").assertIsDisplayed()
        compose.runOnIdle { assertTrue("Unexpected transport changes: $commands", commands.isEmpty()) }

        awaitHiddenUnlock()
        surface.performTouchInput { click(center) }
        assertOnlyUnlockIsOffered()
        awaitHiddenUnlock()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        assertOnlyUnlockIsOffered()
        assertEquals(Configuration.ORIENTATION_LANDSCAPE, compose.activity.resources.configuration.orientation)
        unlock.performTouchInput { click() }
        surface.assertDoesNotExist()
        compose.onNodeWithTag("player_top_bar").assertIsDisplayed()
        compose.onNodeWithTag("player_toggle").performTouchInput { doubleClick(center) }
        compose.waitUntil(5_000) { compose.runOnIdle { !player.playWhenReady } }
    }

    @Test fun rotatingToPortraitClearsLockAndKeepsPortraitGestures() {
        rotate(landscape = true)
        compose.onNodeWithTag("player_touch_lock").performTouchInput { click() }
        unlock.assertIsDisplayed()
        rotate(landscape = false)
        surface.assertDoesNotExist()
        unlock.assertDoesNotExist()
        compose.onNodeWithTag("player_touch_lock").assertDoesNotExist()
        compose.onNodeWithTag("player_top_bar").assertIsDisplayed()
        compose.onNodeWithTag("player_toggle").performTouchInput { doubleClick(center) }
        compose.waitUntil(5_000) { compose.runOnIdle { !player.playWhenReady } }
        rotate(landscape = true)
        compose.onNodeWithTag("player_touch_lock").assertIsDisplayed()
    }

    private fun rotate(landscape: Boolean) {
        compose.activityRule.scenario.onActivity {
            it.requestedOrientation = if (landscape) ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        val expected = if (landscape) Configuration.ORIENTATION_LANDSCAPE else Configuration.ORIENTATION_PORTRAIT
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }
        compose.waitForIdle()
    }

    private fun assertOnlyUnlockIsOffered() {
        unlock.assertIsDisplayed().assertContentDescriptionEquals("解锁")
        for (tag in listOf("player_top_bar", "player_seek", "player_speed", "player_next", "player_touch_lock",
            "player_brightness", "player_volume", "player_favorite_options", "player_episode_comments")) {
            compose.onNodeWithTag(tag).assertDoesNotExist()
        }
    }

    private fun awaitHiddenUnlock() {
        compose.mainClock.advanceTimeBy(6_100)
        compose.waitUntil(8_000) { !unlock.isDisplayed() }
        surface.assertIsDisplayed()
    }

    // Seekable mono 8 kHz PCM lets the test observe real player commands without a server or video decoder.
    private fun writeSilentWave(file: File) {
        val dataSize = 8_000 * 2 * 90
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataSize); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8_000); putInt(16_000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataSize)
        }
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataSize)
        }
    }
}
