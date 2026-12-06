// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

class SleepTimerRulesTest {
    @Test fun durationClampsAndFormatsLabels() {
        val zero = SleepTimerRules.clampCustomDuration(0, 0)
        assertEquals(1, zero.totalMinutes)
        assertEquals(0, zero.hours)
        assertEquals(1, zero.minutes)

        val capped = SleepTimerRules.clampCustomDuration(8, 30)
        assertEquals(300, capped.totalMinutes)
        assertEquals(5, capped.hours)
        assertEquals(0, capped.minutes)

        val mixed = SleepTimerRules.durationDeadline(nowElapsedMs = 1_000L, hours = 1, minutes = 20)
        assertEquals(1_000L + 80 * 60_000L, mixed.deadlineElapsedMs)
        assertEquals("1小时20分", mixed.label)

        val exactHour = SleepTimerRules.durationDeadline(nowElapsedMs = 0L, hours = 2, minutes = 0)
        assertEquals("2小时", exactHour.label)
    }

    @Test fun clockDeadlineHandlesSameDayAndTomorrowRollover() {
        val utc = TimeZone.getTimeZone("UTC")
        // 09:05:00 UTC
        val nowWall = (9L * 3600L + 5L * 60L) * 1_000L
        val sameDay = SleepTimerRules.clockDeadline(nowWall, nowElapsedMs = 5_000L, hour = 10, minute = 0, timeZone = utc)
        assertFalse(sameDay.isTomorrow)
        assertEquals("10:00", sameDay.label)
        assertEquals(55 * 60, sameDay.remainingSeconds)

        val nextDay = SleepTimerRules.clockDeadline(nowWall, nowElapsedMs = 5_000L, hour = 9, minute = 0, timeZone = utc)
        assertTrue(nextDay.isTomorrow)
        assertEquals("次日 09:00", nextDay.label)
        assertEquals((23 * 60 + 55) * 60, nextDay.remainingSeconds)
    }

    @Test fun countdownFormattingAndExpiryPolicy() {
        assertEquals("00:00", SleepTimerRules.formatCountdown(-5))
        assertEquals("01:15", SleepTimerRules.formatCountdown(75))
        assertEquals("1:01:05", SleepTimerRules.formatCountdown(3665))

        assertEquals(
            SleepTimerExpiryAction.WAIT_FOR_EPISODE_END,
            SleepTimerRules.expiryAction(finishCurrentEpisode = true, isActivelyPlaying = true),
        )
        assertEquals(
            SleepTimerExpiryAction.PAUSE_IMMEDIATELY,
            SleepTimerRules.expiryAction(finishCurrentEpisode = true, isActivelyPlaying = false),
        )
        assertEquals(
            SleepTimerExpiryAction.PAUSE_IMMEDIATELY,
            SleepTimerRules.expiryAction(finishCurrentEpisode = false, isActivelyPlaying = true),
        )
    }

    @Test fun uiStateBlocksAutoAdvanceWhenExpected() {
        val off = SleepTimerUiState()
        assertFalse(off.isActive)
        assertFalse(off.blocksAutoAdvance)
        assertNull(off.badgeText)
        assertEquals("未开启", off.detailedStatusText)

        val endEp = SleepTimerUiState(mode = SleepTimerMode.EndOfEpisode)
        assertTrue(endEp.isActive)
        assertTrue(endEp.blocksAutoAdvance)
        assertEquals("播完本集", endEp.badgeText)

        val counting = SleepTimerUiState(
            mode = SleepTimerMode.Countdown(deadlineElapsedMs = 900_000L, label = "15分钟", presetMinutes = 15),
            remainingSeconds = 899,
            finishCurrentEpisodeAfterCountdown = true,
        )
        assertFalse(counting.blocksAutoAdvance)
        assertEquals("14:59", counting.badgeText)
        assertEquals("14:59 + 播完本集", counting.detailedStatusText)

        val waiting = counting.copy(waitingForEpisodeEnd = true, remainingSeconds = 0)
        assertTrue(waiting.blocksAutoAdvance)
        assertEquals("等本集播完", waiting.badgeText)
        assertEquals("等本集播完", waiting.detailedStatusText)
    }
}
