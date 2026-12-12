package com.hongguo.android

import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class WatchTimeTrackerTest {
    private class Fixture(scope: TestScope, start: String = "2026-12-10T10:00:00+08:00") {
        var localStart: ZonedDateTime = ZonedDateTime.parse(start)
        val days = mutableMapOf<LocalDate, Long>()
        val total: Long get() = days.values.sum()
        var flushes = 0
        val tracker = WatchTimeTracker(
            addMillis = { millis, day -> days[day] = days.getOrDefault(day, 0L) + millis },
            flush = { flushes++ },
            clearStats = { days.clear() },
            elapsedMillis = { scope.testScheduler.currentTime },
            localNow = { localStart.plusNanos(scope.testScheduler.currentTime * 1_000_000L) },
            scope = scope.backgroundScope,
        )
    }

    private fun WatchTimeTracker.Session.play() =
        update(playing = true, hasMedia = true, visible = true, seeking = false)

    @Test fun previewToFullscreenAndBackCountsOnceDespiteLateCallbacks() = runTest {
        val f = Fixture(this)
        val preview = f.tracker.openSession()
        preview.play()
        advanceTimeBy(10_000)
        val full = f.tracker.openSession()
        full.play()
        advanceTimeBy(1_000)
        preview.close()
        preview.play()
        advanceTimeBy(9_000)
        val returned = f.tracker.openSession()
        returned.play()
        full.close()
        advanceTimeBy(10_000)
        returned.close()
        assertEquals(30_000L, f.total)
    }

    @Test fun pausedBufferingSeekingAndMissingMediaCannotBridgeGaps() = runTest {
        val f = Fixture(this)
        val session = f.tracker.openSession()
        session.play()
        advanceTimeBy(130)
        session.update(playing = false, hasMedia = true, visible = true, seeking = false)
        advanceTimeBy(90)
        session.play()
        advanceTimeBy(50)
        session.update(playing = true, hasMedia = true, visible = true, seeking = true)
        advanceTimeBy(7_000)
        session.play()
        advanceTimeBy(220)
        session.update(playing = true, hasMedia = false, visible = true, seeking = false)
        advanceTimeBy(12_000)
        session.play()
        advanceTimeBy(600)
        assertEquals(0, f.flushes)
        session.close()
        assertEquals(1_000L, f.total)
        assertEquals(1, f.flushes)
    }

    @Test fun backgroundAudioDoesNotCountUntilVisibleAgain() = runTest {
        val f = Fixture(this)
        val session = f.tracker.openSession()
        session.play()
        advanceTimeBy(2_000)
        session.update(playing = true, hasMedia = true, visible = false, seeking = false)
        advanceTimeBy(30_000)
        session.update(playing = true, hasMedia = true, visible = false, seeking = false)
        assertEquals(2_000L, f.total)
        assertEquals(1, f.flushes)
        session.play()
        advanceTimeBy(1_000)
        session.close()
        assertEquals(3_000L, f.total)
    }

    @Test fun repeatedPlaybackEventsKeepCheckpointsAndClosingSavesTailOnce() = runTest {
        val f = Fixture(this)
        val session = f.tracker.openSession()
        session.play()
        repeat(5) {
            advanceTimeBy(1_000)
            session.play()
        }
        runCurrent()
        assertEquals(5_000L, f.total)
        advanceTimeBy(5_250)
        assertEquals(10_000L, f.total)
        session.close()
        session.close()
        advanceTimeBy(30_000)
        assertEquals(10_250L, f.total)
        assertEquals(1, f.flushes)
    }

    @Test fun clearingDuringPlaybackDiscardsBothPersistedAndPendingTime() = runTest {
        val f = Fixture(this)
        val session = f.tracker.openSession()
        session.play()
        advanceTimeBy(7_000)
        f.tracker.clear()
        assertTrue(f.days.isEmpty())
        advanceTimeBy(3_100)
        session.close()
        assertEquals(3_100L, f.total)
        f.tracker.clear()
        advanceTimeBy(10_000)
        assertTrue(f.days.isEmpty())
    }

    @Test fun midnightSplitsOneIntervalIntoTwoCalendarDaysInOrder() = runTest {
        val f = Fixture(this, "2026-12-31T23:59:58+08:00")
        val session = f.tracker.openSession()
        session.play()
        advanceTimeBy(5_000)
        session.close()
        assertEquals(listOf(
            LocalDate.of(2026, 12, 31) to 2_000L,
            LocalDate.of(2027, 1, 1) to 3_000L,
        ), f.days.toList())
    }

    @Test fun changingWallClockCannotCreateOrRemovePlaybackTime() = runTest {
        val f = Fixture(this)
        val session = f.tracker.openSession()
        session.play()
        advanceTimeBy(4_000)
        f.localStart = f.localStart.minusHours(2)
        advanceTimeBy(2_000)
        f.localStart = f.localStart.plusDays(1)
        session.close()
        assertEquals(6_000L, f.total)
    }
}
