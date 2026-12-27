// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.*
import org.junit.Test

class FastPlaybackSyncTest {
    private var sync = FastPlaybackSync()

    // 100 ms of wall time normally consumes 4800 PCM frames, or 7200 at 1.5x platform speed.
    private fun tick(index: Int, frames: Long, rate: Float = 1f): Long {
        val now = 1_000_000L + index * 100_000
        val raw = 20_000_000L + index * 150_000
        assertTrue(sync.shouldSample(now, 1.5f))
        sync.sample(raw, now, now, frames, 48_000, rate)
        return sync.position(raw)
    }

    @Test fun normalOutputFixedLatencyAndSingleBadReadingKeepTheOriginalClock() {
        for (i in 0..40) {
            val frames = 8_000L + i * 4_800 - if (i == 10) 2_000L else 0L
            assertEquals(20_000_000L + i * 150_000, tick(i, frames))
        }
        assertFalse(sync.shouldSample(5_025_000, 1.5f))
    }

    @Test fun boundsLeadForBothSpeedEnginesWithoutReversingOrAdvancingTheVideo() {
        for (platform in listOf(false, true)) {
            sync = FastPlaybackSync()
            var previous = 0L
            for (i in 0..50) {
                // A slow output consumes 90 ms of audio per 100 ms of real time.
                val frames = 4_800L + i * if (platform) 6_480 else 4_320
                val corrected = tick(i, frames, if (platform) 1.5f else 1f)
                assertTrue(corrected in previous..(20_000_000L + i * 150_000))
                if (i > 8) assertTrue(corrected - (20_000_000L + i * 135_000) in 0..60_000)
                previous = corrected
            }
        }
    }

    @Test fun staleTimestampSeekAndSpeedChangeDropAnyPriorCorrection() {
        for (i in 0..20) tick(i, 4_800L + i * 4_320)
        assertTrue(sync.position(23_000_000) < 23_000_000)
        sync.sample(23_100_000, 3_100_000, 2_000_000, 100_000, 48_000, 1f)
        assertEquals(23_100_000L, sync.position(23_100_000))
        sync.reset()
        assertEquals(500_000L, sync.position(500_000))
        assertFalse(sync.shouldSample(3_200_000, 1f))
        assertFalse(sync.shouldSample(3_300_000, 2f))
        assertTrue(sync.shouldSample(3_700_000, 2f))
    }
}
