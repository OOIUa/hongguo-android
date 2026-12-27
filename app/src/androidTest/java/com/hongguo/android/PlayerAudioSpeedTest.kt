package com.hongguo.android

import android.media.AudioTrack
import android.os.SystemClock
import android.view.SurfaceView
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class PlayerAudioSpeedTest {
    @Test fun highResolutionPcmPlaysAtTheSelectedSpeed() = checkSpeed(PlaybackOptions())

    @Test fun systemClockSupportsSpeedChangesWithSharedAudio() =
        checkSpeed(PlaybackOptions(alongsideApps = true, speedEngine = SpeedEngine.SYSTEM))

    @Test fun videoFollowsAudioAtOneAndAHalfSpeed() {
        ActivityScenario.launch(PlaybackProbeActivity::class.java).use { scenario ->
            lateinit var clip: File
            scenario.onActivity { clip = File.createTempFile("sync-", ".mp4", it.cacheDir) }
            try {
                writeDownloadFixtureMp4(clip, videoFrames = 90, toneHz = 500)
                for (engine in SpeedEngine.entries) checkSync(scenario, clip, engine)
            } finally {
                clip.delete()
            }
        }
    }

    private fun checkSync(scenario: ActivityScenario<PlaybackProbeActivity>, clip: File, engine: SpeedEngine) {
        val track = AtomicReference<AudioTrack>()
        val provider = DefaultAudioSink.AudioTrackProvider { config, attributes, id, context ->
            DefaultAudioSink.AudioTrackProvider.DEFAULT.getAudioTrack(config, attributes, id, context).also(track::set)
        }
        val offsets = CopyOnWriteArrayList<Pair<Long, Double>>()
        val speed = 1.5f
        lateinit var player: ExoPlayer
        scenario.onActivity { activity ->
            val view = SurfaceView(activity)
            activity.setContentView(view)
            player = createVideoPlayer(activity, DefaultLoadControl.Builder().build(), provider,
                PlaybackOptions(speedEngine = engine))
            player.volume = 0f
            player.setVideoSurfaceView(view)
            player.setVideoFrameMetadataListener { ptsUs, releaseNs, _, _ ->
                // Sonic shortens the PCM stream before AudioTrack, platform speed changes its consumption rate.
                val audio = track.get() ?: return@setVideoFrameMetadataListener
                if (ptsUs !in 1_000_000..7_500_000 || audio.playState != AudioTrack.PLAYSTATE_PLAYING)
                    return@setVideoFrameMetadataListener
                val stamp = android.media.AudioTimestamp()
                val hasStamp = audio.getTimestamp(stamp)
                val head = audio.playbackHeadPosition
                val now = System.nanoTime()
                val headMs = (if (hasStamp) stamp.framePosition else head.toLong()) * 1000.0 / audio.sampleRate
                val untilFrameMs = (releaseNs - (if (hasStamp) stamp.nanoTime else now)) / 1_000_000.0
                val audioMs = headMs * (speed / audio.playbackParams.speed) + untilFrameMs * speed
                offsets.add(ptsUs to (ptsUs / 1000.0 - audioMs))
            }
            player.setPlaybackSpeed(speed)
            player.setMediaSource(mediaSourceFor(PreparedVideo("1", clip.path)))
            player.prepare()
            player.play()
        }
        try {
            val deadline = SystemClock.elapsedRealtime() + 12_000
            while ((offsets.lastOrNull()?.first ?: 0) < 7_000_000 && SystemClock.elapsedRealtime() < deadline)
                SystemClock.sleep(50)
        } finally {
            scenario.onActivity { player.release() }
        }
        // Compare the start and end separately so steady drift cannot hide behind a good average.
        for (range in listOf(1_000_000L..3_500_000L, 4_500_000L..7_500_000L)) {
            val samples = offsets.filter { it.first in range }.map { abs(it.second) }.sorted()
            assertTrue("$engine: only ${samples.size} video frames in $range", samples.size >= 10)
            val median = samples[samples.size / 2]
            val result = "$engine: median frame/audio offset ${median}ms in $range"
            android.util.Log.i("PlaybackProbe", result)
            assertTrue(result, median < 150)
        }
    }

    private fun checkSpeed(options: PlaybackOptions) {
        ActivityScenario.launch(PlaybackProbeActivity::class.java).use { scenario ->
            lateinit var clip: File
            scenario.onActivity { clip = File.createTempFile("player-speed-", ".wav", it.cacheDir) }
            var activePlayer: ExoPlayer? = null
            try {
                writePcm24Wav(clip)
                scenario.onActivity { activity ->
                    val player = createVideoPlayer(activity, DefaultLoadControl.Builder().build(), options = options)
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
                scenario.onActivity { player.setPlaybackSpeed(1.5f) }
                SystemClock.sleep(500L)
                val oneAndHalfRate = playbackRate(scenario, player)
                scenario.onActivity { player.setPlaybackSpeed(2f) }
                SystemClock.sleep(500L)
                val fastRate = playbackRate(scenario, player)

                assertTrue("At 1× the media clock advanced at $normalRate×", normalRate in 0.7..1.3)
                assertTrue("At 0.87× the media clock advanced at $slowRate×", slowRate in 0.76..0.98)
                assertTrue("At 1.5× the media clock advanced at $oneAndHalfRate×", oneAndHalfRate in 1.3..1.7)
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
