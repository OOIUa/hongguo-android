// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.media.AudioTrack
import android.os.SystemClock
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.PlayerMessage
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class EpisodeAudioTransitionTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    // Simulate a platform-only pause. ExoPlayer still has focus and intends to play.
    private fun pauseOutput(player: ExoPlayer, track: AudioTrack) {
        lateinit var interruption: PlayerMessage
        instrumentation.runOnMainSync {
            interruption = player.createMessage { _, _ -> track.pause() }.send()
        }
        assertTrue(interruption.blockUntilDelivered(2_000))
        assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.playState)
    }

    @Test fun stalledOutputResumesAfterGaplessAdvance() = withSecondEpisode { player, track ->
        pauseOutput(player, track)
        val head = track.playbackHeadPosition
        await("AudioTrack stayed paused at the episode boundary") {
            player.isPlaying && track.playState == AudioTrack.PLAYSTATE_PLAYING &&
                track.playbackHeadPosition > head + track.sampleRate / 2
        }
    }

    @Test fun userPauseDuringGaplessAdvanceIsHonored() = withSecondEpisode { player, track ->
        pauseOutput(player, track)
        instrumentation.runOnMainSync { player.pause() }
        SystemClock.sleep(900)
        val head = track.playbackHeadPosition
        instrumentation.runOnMainSync {
            assertFalse(player.playWhenReady)
            assertEquals(AudioTrack.PLAYSTATE_PAUSED, track.playState)
            player.play()
        }
        await("User could not resume playback") {
            player.isPlaying && track.playState == AudioTrack.PLAYSTATE_PLAYING &&
                track.playbackHeadPosition > head + track.sampleRate / 4
        }
    }

    private fun withSecondEpisode(verify: (ExoPlayer, AudioTrack) -> Unit) {
        val clips = listOf(500, 750).map { File.createTempFile("tone-$it-", ".mp4", instrumentation.targetContext.cacheDir) }
        val output = AtomicReference<AudioTrack>()
        val provider = DefaultAudioSink.AudioTrackProvider { config, attributes, sessionId, context ->
            DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, sessionId, context).also(output::set)
        }
        try {
            clips.forEachIndexed { i, clip -> writeDownloadFixtureMp4(clip, videoFrames = 40, toneHz = 500 + 250 * i) }
            ActivityScenario.launch(PlaybackProbeActivity::class.java).use { scenario ->
                lateinit var player: ExoPlayer
                var advanced = false
                scenario.onActivity { activity ->
                    player = createVideoPlayer(activity, DefaultLoadControl.Builder().build(), provider)
                    player.addListener(object : Player.Listener {
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                                advanced = true
                                player.removeMediaItem(0)
                            }
                        }
                    })
                    clips.forEachIndexed { i, clip ->
                        player.addMediaSource(mediaSourceFor(PreparedVideo("$i", clip.path, requestId = i.toLong())))
                    }
                    player.setPlaybackSpeed(1.25f)
                    player.prepare()
                    player.play()
                }
                try {
                    await("First episode did not play") { player.isPlaying && player.currentPosition > 150 }
                    val track = requireNotNull(output.get())
                    await("Automatic advance did not occur") { advanced && player.isPlaying && player.currentPosition > 100 }
                    assertSame("The fixture must reuse the audio output", track, output.get())
                    verify(player, track)
                    instrumentation.runOnMainSync {
                        assertEquals("1", player.currentMediaItem?.mediaId)
                        assertEquals(1.25f, player.playbackParameters.speed, .001f)
                    }
                } finally {
                    instrumentation.runOnMainSync { player.release() }
                }
            }
        } finally {
            clips.forEach { it.delete() }
        }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 7_000
        while (SystemClock.elapsedRealtime() < deadline) {
            var ready = false
            instrumentation.runOnMainSync { ready = condition() }
            if (ready) return
            SystemClock.sleep(25)
        }
        fail(message)
    }
}
