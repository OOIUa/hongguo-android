// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.swipe
import androidx.core.view.allViews
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountViewModel
import com.hongguo.android.DramaCard
import com.hongguo.android.DramaDetail
import com.hongguo.android.Episode
import com.hongguo.android.HongguoTheme
import com.hongguo.android.HongguoUiState
import com.hongguo.android.HongguoViewModel
import com.hongguo.android.PreparedVideo
import com.hongguo.android.danmaku.DanmakuSettings
import com.hongguo.android.writeDownloadFixtureMp4
import java.io.File
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercise the actual TV control overlay and PlayerView using a local, seekable video. */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TvPlayerTouchTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private lateinit var clip: File
    private lateinit var player: Player
    private val play get() = compose.onNodeWithTag("tv_player_play")
    private val picture get() = compose.onNodeWithTag("tv_player_picture")
    private val seek get() = compose.onNodeWithTag("tv_player_seekbar")

    @Before fun openPlayer() {
        clip = File.createTempFile("tv-touch-", ".mp4", compose.activity.cacheDir)
        writeDownloadFixtureMp4(clip, videoFrames = 220)
        val card = DramaCard("tv-touch", "触屏回归", "", 1, "")
        val episode = Episode("tv-touch-1", 1, "第1集")
        val state = HongguoUiState(
            selectedCard = card,
            detail = DramaDetail(card.id, card.title, "", "", listOf(episode)),
            episodePosition = 0,
            video = PreparedVideo(episode.id, clip.absolutePath, 1),
            playerOpen = true, firstFrameRendered = true, resumePlayWhenReady = false,
            danmaku = DanmakuSettings(enabled = false),
        )
        val models = compose.runOnIdle { ViewModelProvider(compose.activity) }
        val model = compose.runOnIdle { models[HongguoViewModel::class.java] }
        val account = compose.runOnIdle { models[AccountViewModel::class.java] }
        compose.setContent { HongguoTheme(applyToWindow = false) { TvWatch(state, model, account) } }
        compose.waitUntil(10_000) {
            compose.runOnIdle {
                val view = compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().firstOrNull()
                val active = view?.player ?: return@runOnIdle false
                player = active
                active.isCurrentMediaItemSeekable && active.playbackState == Player.STATE_READY
            }
        }
    }

    @After fun removeClip() { if (::clip.isInitialized) clip.delete() }

    @Test fun pictureWakesControlsAndSheetCanCloseWithoutRemote() {
        picture.performTouchInput { click() }
        play.assertDoesNotExist()
        picture.performTouchInput { click() }
        play.assertIsDisplayed()
        compose.runOnIdle { assertFalse(player.playWhenReady) }
        compose.onNodeWithTag("tv_player_episodes").performScrollTo().performTouchInput { click() }
        compose.onNodeWithTag("tv_episode_1").assertIsDisplayed()
        compose.onNodeWithTag("tv_sheet_scrim").performTouchInput { click() }
        compose.onNodeWithTag("tv_episode_1").assertDoesNotExist()
        play.performScrollTo().performTouchInput { click() }
        compose.waitUntil(5_000) { compose.runOnIdle { player.isPlaying } }
        seek.performTouchInput { down(center) }
        compose.mainClock.advanceTimeBy(6_100)
        seek.assertIsDisplayed().performTouchInput { up() }
        // The player briefly buffers after the seek. Its clock runs independently of
        // Compose, and the hide timeout only starts when playback has resumed.
        compose.waitUntil(5_000) {
            compose.runOnIdle { player.isPlaying && player.currentPosition >= player.duration * .4 }
        }
        compose.mainClock.advanceTimeBy(6_100)
        play.assertDoesNotExist()
        picture.performTouchInput { click() }
        play.performTouchInput { click() }
        compose.runOnIdle { assertFalse(player.playWhenReady) }
    }

    @Test fun remoteStepsStillWorkAndTouchCanSeekBackWhilePaused() {
        play.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        seek.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.runOnIdle { assertEquals(10_000L, player.currentPosition) }
        seek.performTouchInput { click(Offset(width * .75f, center.y)) }
        compose.runOnIdle { assertTrue(player.currentPosition > player.duration * .65) }
        seek.performTouchInput {
            swipe(Offset(width * .75f, center.y), Offset(width * .25f, center.y), durationMillis = 300)
        }
        compose.runOnIdle {
            assertTrue(player.currentPosition < player.duration * .35)
            assertFalse(player.playWhenReady)
        }
        play.assertIsDisplayed()
    }
}
