// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.media.AudioTrack
import android.media.AudioTimestamp
import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink

/**
 * Gapless playback changes the output stream without starting the renderer again. If the
 * platform paused the reused AudioTrack independently, the renderer can still report playing.
 * Keep all checks on Media3's playback thread. No delayed work survives a seek or a release.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun episodeAudioSink(
    builder: DefaultAudioSink.Builder,
    provider: DefaultAudioSink.AudioTrackProvider,
): AudioSink {
    var output: AudioTrack? = null
    val sync = FastPlaybackSync()
    val sink = builder.setAudioTrackProvider { config, attributes, session, context ->
        provider.getAudioTrack(config, attributes, session, context).also {
            output = it
            sync.reset()
        }
    }.build()
    return object : ForwardingAudioSink(sink) {
        private var started = false
        private var reused: AudioTrack? = null
        private var checkUntilMs = 0L
        private var pausedSinceMs = 0L
        private val timestamp = AudioTimestamp()

        override fun setOutputStreamOffsetUs(outputStreamOffsetUs: Long) {
            super.setOutputStreamOffsetUs(outputStreamOffsetUs)
            sync.reset()
            reused = if (started) output else null
            // The renderer may already be writing the next item while the previous one drains.
            checkUntilMs = SystemClock.elapsedRealtime() + 3_000
            pausedSinceMs = 0L
        }

        override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
            val track = reused
            if (track != null) {
                val now = SystemClock.elapsedRealtime()
                when {
                    sourceEnded || track !== output || now > checkUntilMs -> reused = null
                    // A stopped track can still be draining normally during a format change.
                    track.playState != AudioTrack.PLAYSTATE_PAUSED -> pausedSinceMs = 0L
                    pausedSinceMs == 0L -> pausedSinceMs = now
                    now - pausedSinceMs >= 200 -> {
                        reused = null
                        super.play()
                    }
                }
            }
            val positionUs = super.getCurrentPositionUs(sourceEnded)
            val audio = output ?: return positionUs
            if (!started || sourceEnded || positionUs == AudioSink.CURRENT_POSITION_NOT_SET) return positionUs
            val speed = playbackParameters.speed
            val nowUs = System.nanoTime() / 1000
            val sample = sync.shouldSample(nowUs, speed)
            if (speed <= 1f) return positionUs
            if (sample) {
                // Hardware timestamps are optional. A bad device clock must never stop playback.
                try {
                    if (audio.playState == AudioTrack.PLAYSTATE_PLAYING && audio.getTimestamp(timestamp)) {
                        sync.sample(positionUs, nowUs, timestamp.nanoTime / 1000, timestamp.framePosition,
                            audio.sampleRate, audio.playbackParams.speed)
                    } else sync.reset()
                } catch (_: RuntimeException) {
                    sync.reset()
                }
            }
            return sync.position(positionUs)
        }

        override fun handleDiscontinuity() {
            sync.reset()
            super.handleDiscontinuity()
        }

        override fun play() {
            super.play()
            started = true
        }

        override fun pause() {
            // Includes user pause, focus loss, buffering and gesture holds.
            started = false
            reused = null
            sync.reset()
            super.pause()
        }

        override fun flush() {
            reused = null
            output = null
            sync.reset()
            super.flush()
        }

        override fun reset() {
            started = false
            reused = null
            output = null
            sync.reset()
            super.reset()
        }
    }
}
