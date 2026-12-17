// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.core.view.allViews
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class PortraitBackdropDeviceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun pausedFrameFillsOnlyTheBands() = verifyBands(null)
    @Test fun sharedFrameFillsOnlyTheBands() = verifyBands(ImmersivePlaybackHandoff())

    private fun verifyBands(handoff: ImmersivePlaybackHandoff?) {
        val file = File.createTempFile("portrait", ".mp4", compose.activity.cacheDir)
        val player = compose.runOnIdle { ExoPlayer.Builder(compose.activity).build() }
        val enabled = mutableStateOf(false)
        try {
            // The fixture is a vertical grayscale ramp. Letterboxes should reflect opposite ends of it.
            writeDownloadFixtureMp4(file, width = 96, height = 144)
            val playback = VideoPlaybackUi(player, videoWidth = 96, videoHeight = 144, matchesRequest = { it == 1L })
            compose.runOnIdle { handoff?.attachSurface(player, "fixture") }
            compose.setContent {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(128.dp, 256.dp).background(androidx.compose.ui.graphics.Color.Black)) {
                        val request = if (enabled.value) 1L else null
                        if (handoff != null) ImmersiveVideoHost(handoff) {
                            EpisodeVideoSurface(playback, PlayerAspectMode.FIT, handoff, "fixture", request)
                        } else EpisodeVideoSurface(playback, PlayerAspectMode.FIT, null, "fixture", request)
                    }
                }
            }
            compose.runOnIdle {
                player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
                player.prepare()
            }
            compose.waitUntil(8_000) { compose.runOnIdle { player.playbackState == Player.STATE_READY } }
            val view = compose.runOnIdle {
                compose.activity.window.decorView.allViews.filterIsInstance<PlayerView>().single()
            }
            compose.waitUntil(5_000) { levels(view)[1] > 50 }
            val before = levels(view)
            assertTrue(before.first() < 5 && before.last() < 5)
            compose.runOnIdle {
                handoff?.surfaceFrameRendered(player)
                enabled.value = true
            }
            compose.waitUntil(5_000) { levels(view).let { it.first() > 5 && it.last() > it.first() + 15 } }
            val after = levels(view)
            // Sample immediately inside both boundaries of the fitted picture, as well as its center.
            for (i in 1..3) assertTrue("Frame changed at $i: $before -> $after", abs(before[i] - after[i]) <= 2)
            compose.runOnIdle { enabled.value = false }
            compose.waitUntil(5_000) { levels(view).let { it.first() < 5 && it.last() < 5 } }
        } finally {
            compose.runOnIdle { handoff?.detachSurface(player); player.release() }
            file.delete()
        }
    }

    private fun levels(view: PlayerView): List<Int> {
        val (x, ys) = compose.runOnIdle {
            val origin = IntArray(2)
            view.getLocationOnScreen(origin)
            val h = view.height
            val edge = h / 8
            (origin[0] + view.width / 2) to listOf(edge / 2, edge + 2, h / 2, h - edge - 3, h - edge / 2)
                .map { origin[1] + it }
        }
        val shot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        val pixels = shot.copy(Bitmap.Config.ARGB_8888, false)
        shot.recycle()
        return try { ys.map { Color.green(pixels.getPixel(x, it)) } } finally { pixels.recycle() }
    }
}
