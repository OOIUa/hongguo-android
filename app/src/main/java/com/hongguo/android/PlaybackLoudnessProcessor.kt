// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Bring up quieter dialogue without changing the device's media volume. Measure unmodified PCM
 * over time, independently of decoder buffer boundaries. Use the same gain on both channels so
 * a transient on one side cannot move the stereo image. No extra buffering or clock adjustment.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackLoudnessProcessor : BaseAudioProcessor() {
    private var blockSize = 0
    private var frames = 0
    private var energy = 0.0
    private var meanSquare = 0.0
    private var target = 1.0
    private var gain = 1.0
    private var peakGain = 1.0
    private var smoothing = 0.0
    private var recovery = 0.0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.channelCount in 1..2 && inputAudioFormat.sampleRate > 0
        ) inputAudioFormat else AudioFormat.NOT_SET

    override fun onFlush() {
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(1)
        blockSize = (rate / 100).coerceAtLeast(1)
        smoothing = 1.0 - exp(-1.0 / (rate * 0.080))
        recovery = 1.0 - exp(-1.0 / (rate * 0.005))
        frames = 0
        energy = 0.0
        meanSquare = 0.0
        target = 1.0
        gain = 1.0
        peakGain = 1.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val stereo = inputAudioFormat.channelCount == 2
        val output = replaceOutputBuffer(inputBuffer.remaining())
        while (inputBuffer.hasRemaining()) {
            val left = inputBuffer.short.toDouble()
            val right = if (stereo) inputBuffer.short.toDouble() else left
            energy += (left * left + right * right) * 0.5
            if (++frames == blockSize) updateTarget()
            gain += (target - gain) * smoothing

            // Immediate attack and a short release limit peaks before conversion back to PCM16.
            peakGain += (gain - peakGain) * recovery
            val peak = maxOf(abs(left), abs(right))
            if (peak * peakGain > CEILING) peakGain = CEILING / peak
            output.putShort((left * peakGain).roundToInt().toShort())
            if (stereo) output.putShort((right * peakGain).roundToInt().toShort())
        }
        output.flip()
    }

    private fun updateTarget() {
        // 10 ms blocks, approximately 250 ms of level history. Fade the lift out in background
        // noise and on already dense soundtracks, rather than chasing each syllable or pause.
        meanSquare += (energy / blockSize - meanSquare) * 0.04
        val rms = sqrt(meanSquare) / 32768.0
        val active = ((rms - 0.002) / 0.008).coerceIn(0.0, 1.0)
        val headroom = ((0.36 - rms) / 0.14).coerceIn(0.0, 1.0)
        target = 1.0 + (MAX_GAIN - 1.0) * active * headroom
        frames = 0
        energy = 0.0
    }

    private companion object {
        const val MAX_GAIN = 1.65 // +4.35 dB before peak limiting
        const val CEILING = 31_650.0 // -0.3 dBFS
    }
}
