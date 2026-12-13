// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackLoudnessProcessorTest {
    private fun processor(rate: Int = 48_000, channels: Int = 1) = PlaybackLoudnessProcessor().apply {
        val format = AudioFormat(rate, channels, C.ENCODING_PCM_16BIT)
        assertEquals(format, configure(format))
        flush()
        assertTrue(isActive)
    }

    private fun PlaybackLoudnessProcessor.process(samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        input.asShortBuffer().put(samples)
        queueInput(input)
        assertFalse(input.hasRemaining())
        val result = output.asShortBuffer()
        assertEquals(samples.size, result.remaining())
        return ShortArray(samples.size).also { result.get(it) }
    }

    private fun tone(amplitude: Int, rate: Int = 48_000) = ShortArray(rate * 2) {
        (amplitude * sin(2 * PI * 440 * it / rate)).roundToInt().toShort()
    }

    private fun level(samples: ShortArray): Double {
        val section = samples.size / 2
        return sqrt((section until samples.size).sumOf { samples[it].toDouble() * samples[it] } / section)
    }

    @Test fun liftsQuietAudioWhileLeavingSilenceNoiseAndDenseAudioAlone() {
        for (rate in listOf(16_000, 44_100, 48_000)) {
            val quiet = tone(3_000, rate)
            val loud = tone(26_000, rate)
            val noise = tone(35, rate)
            assertArrayEquals(noise, processor(rate).process(noise))
            val p = processor(rate)
            assertTrue(level(p.process(quiet)) / level(quiet) in 1.30..2.0)
            assertArrayEquals(ShortArray(4096), p.process(ShortArray(4096)))
            assertTrue(level(p.process(loud)) / level(loud) in 0.99..1.01)
        }
    }

    @Test fun loudTransientLimitsBothChannelsTogetherAndRecovers() {
        val p = processor(channels = 2)
        val normal = ShortArray(96_000) { if (it % 2 == 0) 4_000 else -2_000 }
        val before = p.process(normal)
        assertTrue(before.last() < -2_500)
        val bursts = p.process(shortArrayOf(Short.MIN_VALUE, 16_384, 16_383, Short.MAX_VALUE))
        assertTrue(bursts[0].toInt() in -32_767..-30_000)
        assertTrue(bursts[3].toInt() in 30_000..32_766)
        assertTrue(abs(bursts[0] + 2 * bursts[1]) <= 1)
        assertTrue(abs(bursts[3] - 2 * bursts[2]) <= 2)
        assertEquals(before.last().toInt(), p.process(normal).last().toInt())
    }

    @Test fun splittingBuffersDoesNotChangeSamplesOrPlaybackDuration() {
        val input = tone(13_000, 44_100)
        val expected = processor(44_100, 2).process(input)
        val p = processor(44_100, 2)
        val result = ShortArray(input.size)
        var start = 0
        while (start < input.size) {
            val end = minOf(input.size, start + 758)
            p.process(input.copyOfRange(start, end)).copyInto(result, start)
            start = end
        }
        assertArrayEquals(expected, result)
        p.queueEndOfStream()
        assertTrue(p.isEnded)
    }

    @Test fun seekAndReconfigurationDoNotCarryOverGainOrLimiterState() {
        val p = processor()
        p.process(tone(2_000))
        p.process(shortArrayOf(Short.MIN_VALUE))
        p.flush()
        val next = tone(5_000)
        assertArrayEquals(processor().process(next), p.process(next))
        p.reset()
        p.configure(AudioFormat(44_100, 2, C.ENCODING_PCM_16BIT))
        p.flush()
        assertArrayEquals(processor(44_100, 2).process(next), p.process(next))
    }

    @Test fun otherFormatsAreBypassed() {
        val p = processor()
        for (format in listOf(
            AudioFormat(48_000, 6, C.ENCODING_PCM_16BIT),
            AudioFormat(48_000, 2, C.ENCODING_PCM_FLOAT),
            AudioFormat(48_000, 2, C.ENCODING_AC3),
        )) {
            assertEquals(AudioFormat.NOT_SET, p.configure(format))
            p.flush()
            assertFalse(p.isActive)
        }
    }
}
