package com.hongguo.android

import android.os.SystemClock
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerAudioSpeedTest {
    @Test fun highResolutionPcmPlaysAtTheSelectedSpeed() {
        ActivityScenario.launch(PlaybackProbeActivity::class.java).use { scenario ->
            lateinit var clip: File
            scenario.onActivity { clip = File.createTempFile("player-speed-", ".wav", it.cacheDir) }
            var activePlayer: ExoPlayer? = null
            try {
                writePcm24Wav(clip)
                scenario.onActivity { activity ->
                    val player = createVideoPlayer(activity, DefaultLoadControl.Builder().build())
                    activePlayer = player
                    player.volume = 0f
                    player.setMediaSource(mediaSourceFor(PreparedVideo("1", clip.absolutePath)))
                    player.prepare()
                    player.play()
                }
                val player = checkNotNull(activePlayer)
                val deadline = SystemClock.elapsedRealtime() + 8_000L
                var playing = false
                while (!playing && SystemClock.elapsedRealtime() < deadline) {
                    scenario.onActivity { playing = player.isPlaying && player.currentPosition > 0 }
                    if (!playing) SystemClock.sleep(30L)
                }
                assertTrue("The PCM track must start playing", playing)

                val normalRate = playbackRate(scenario, player)
                scenario.onActivity { player.setPlaybackSpeed(.87f) }
                SystemClock.sleep(500L)
                val slowRate = playbackRate(scenario, player)
                scenario.onActivity { player.setPlaybackSpeed(2f) }
                SystemClock.sleep(500L)
                val fastRate = playbackRate(scenario, player)

                assertTrue("At 1× the media clock advanced at $normalRate×", normalRate in 0.7..1.3)
                assertTrue("At 0.87× the media clock advanced at $slowRate×", slowRate in 0.76..0.98)
                assertTrue("At 2× the media clock advanced at $fastRate× (1× was $normalRate×)", fastRate in 1.6..2.4)
            } finally {
                scenario.onActivity { activePlayer?.release() }
                clip.delete()
            }
        }
    }

    private fun playbackRate(scenario: ActivityScenario<PlaybackProbeActivity>, player: ExoPlayer): Double {
        var startPosition = 0L
        var startTime = 0L
        scenario.onActivity {
            startPosition = player.currentPosition
            startTime = SystemClock.elapsedRealtime()
        }
        SystemClock.sleep(1_000L)
        var rate = 0.0
        scenario.onActivity {
            rate = (player.currentPosition - startPosition).toDouble() / (SystemClock.elapsedRealtime() - startTime)
        }
        return rate
    }

    private fun writePcm24Wav(file: File) {
        val sampleRate = 44_100
        val channels = 2
        val bytesPerSample = 3
        val frameSize = channels * bytesPerSample
        val durationSeconds = 12
        val dataSize = sampleRate * frameSize * durationSeconds
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII))
            putInt(36 + dataSize)
            put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
            putInt(16)
            putShort(1)
            putShort(channels.toShort())
            putInt(sampleRate)
            putInt(sampleRate * frameSize)
            putShort(frameSize.toShort())
            putShort((bytesPerSample * 8).toShort())
            put("data".toByteArray(Charsets.US_ASCII))
            putInt(dataSize)
        }
        val pcm = ByteArray(sampleRate * frameSize)
        for (frame in 0 until sampleRate) {
            val sample = ((frame % 100) - 50) * 10_000
            val offset = frame * frameSize
            for (channel in 0 until channels) {
                val start = offset + channel * bytesPerSample
                pcm[start] = sample.toByte()
                pcm[start + 1] = (sample shr 8).toByte()
                pcm[start + 2] = (sample shr 16).toByte()
            }
        }
        file.outputStream().use { output ->
            output.write(header.array())
            repeat(durationSeconds) { output.write(pcm) }
        }
    }
}
