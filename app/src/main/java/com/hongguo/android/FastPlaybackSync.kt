// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

/**
 * Media3 can extrapolate several seconds from one AudioTrack timestamp. Some devices
 * consume PCM more slowly than that estimate. Only limit a sustained video lead, using
 * relative progress so a seek, fixed output latency or non-zero stream offset is not drift.
 * All times are in microseconds. Called only on the player's playback thread.
 */
internal class FastPlaybackSync {
    private var speed = 0f
    private var nextSample = 0L
    private var anchor: Long? = null
    private var lastHead = 0L
    private var lastTime = 0L
    private var previousLead = 0L
    private var correction = 0L
    private var lastPosition = Long.MIN_VALUE

    fun reset() {
        anchor = null
        previousLead = 0L
        correction = 0L
        lastPosition = Long.MIN_VALUE
    }

    fun shouldSample(now: Long, mediaSpeed: Float): Boolean {
        if (mediaSpeed != speed) {
            reset()
            // After a live speed change the queue can still contain PCM at the previous rate.
            nextSample = if (speed != 0f) now + 350_000 else 0L
            speed = mediaSpeed
        }
        if (mediaSpeed <= 1f || now < nextSample) return false
        nextSample = now + 80_000
        return true
    }

    fun sample(reported: Long, now: Long, timestamp: Long, frames: Long, rate: Int, trackSpeed: Float) {
        if (rate <= 0 || frames <= 0 || trackSpeed !in 0.1f..8f || now - timestamp !in -100_000L..150_000L) {
            reset()
            return
        }
        // Sonic changes the number of frames sent to AudioTrack. Platform speed instead
        // changes the rate at which those frames are consumed.
        val head = ((frames * 1_000_000.0 / rate / trackSpeed + (now - timestamp)) * speed).toLong()
        val elapsed = now - lastTime
        val expected = (elapsed * speed).toLong()
        if (anchor == null || elapsed !in 1..500_000 || head <= lastHead ||
            kotlin.math.abs(head - lastHead - expected) > 100_000) {
            reset()
            anchor = reported - head
            lastHead = head
            lastTime = now
            return
        }
        lastHead = head
        lastTime = now
        val lead = reported - head - checkNotNull(anchor)
        val sustained = minOf(previousLead, lead)
        previousLead = lead
        val target = if (sustained > 50_000) (sustained - 20_000).coerceAtMost(1_500_000) else 0
        // Ease the correction in and out, without ever scheduling video ahead of Media3.
        val step = expected / 4
        correction += (target - correction).coerceIn(-step, step)
    }

    fun position(reported: Long): Long {
        lastPosition = (reported - correction).coerceAtLeast(lastPosition).coerceAtMost(reported)
        return lastPosition
    }
}
