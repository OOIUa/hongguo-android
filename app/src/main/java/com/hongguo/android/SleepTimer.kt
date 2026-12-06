// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import kotlin.math.ceil

sealed interface SleepTimerMode {
    data object Off : SleepTimerMode
    data object EndOfEpisode : SleepTimerMode
    data class Countdown(
        val deadlineElapsedMs: Long,
        val label: String,
        val presetMinutes: Int? = null,
    ) : SleepTimerMode
}

internal enum class SleepTimerExpiryAction {
    PAUSE_IMMEDIATELY,
    WAIT_FOR_EPISODE_END,
}

data class SleepTimerUiState(
    val mode: SleepTimerMode = SleepTimerMode.Off,
    val waitingForEpisodeEnd: Boolean = false,
    val remainingSeconds: Int = 0,
    val finishCurrentEpisodeAfterCountdown: Boolean = true,
) {
    val isActive: Boolean get() = mode != SleepTimerMode.Off
    val isTimedCountdown: Boolean get() = mode is SleepTimerMode.Countdown
    val blocksAutoAdvance: Boolean get() = mode == SleepTimerMode.EndOfEpisode || waitingForEpisodeEnd
    val activePresetMinutes: Int? get() = (mode as? SleepTimerMode.Countdown)?.presetMinutes
    val customLabel: String? get() = (mode as? SleepTimerMode.Countdown)?.takeIf { it.presetMinutes == null }?.label

    val badgeText: String?
        get() = when (mode) {
            SleepTimerMode.Off -> null
            SleepTimerMode.EndOfEpisode -> "播完本集"
            is SleepTimerMode.Countdown -> if (waitingForEpisodeEnd) "等本集播完" else SleepTimerRules.formatCountdown(remainingSeconds)
        }

    val detailedStatusText: String
        get() {
            val badge = badgeText ?: return "未开启"
            return if (isTimedCountdown && finishCurrentEpisodeAfterCountdown && !waitingForEpisodeEnd) {
                "$badge + 播完本集"
            } else {
                badge
            }
        }
}

internal data class CustomDurationResult(val hours: Int, val minutes: Int, val totalMinutes: Int)

internal data class DurationDeadlineResult(
    val deadlineElapsedMs: Long,
    val label: String,
    val totalMinutes: Int,
)

internal data class ClockDeadlineResult(
    val deadlineElapsedMs: Long,
    val label: String,
    val isTomorrow: Boolean,
    val remainingSeconds: Int,
)

internal object SleepTimerRules {
    val PRESET_MINUTES = listOf(15, 30, 60)
    const val MIN_CUSTOM_MINUTES = 1
    const val MAX_CUSTOM_MINUTES = 300

    fun clampCustomDuration(hours: Int, minutes: Int): CustomDurationResult {
        val raw = (hours * 60 + minutes).coerceIn(MIN_CUSTOM_MINUTES, MAX_CUSTOM_MINUTES)
        return CustomDurationResult(raw / 60, raw % 60, raw)
    }

    fun durationDeadline(nowElapsedMs: Long, hours: Int, minutes: Int): DurationDeadlineResult {
        val clamped = clampCustomDuration(hours, minutes)
        val deadline = nowElapsedMs + clamped.totalMinutes * 60_000L
        val label = when {
            clamped.hours > 0 && clamped.minutes > 0 -> "${clamped.hours}小时${clamped.minutes}分"
            clamped.hours > 0 -> "${clamped.hours}小时"
            else -> "${clamped.totalMinutes}分钟"
        }
        return DurationDeadlineResult(deadline, label, clamped.totalMinutes)
    }

    fun clockDeadline(
        nowWallMs: Long,
        nowElapsedMs: Long,
        hour: Int,
        minute: Int,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): ClockDeadlineResult {
        val h = ((hour % 24) + 24) % 24
        val m = ((minute % 60) + 60) % 60
        val cal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowWallMs
            set(Calendar.HOUR_OF_DAY, h)
            set(Calendar.MINUTE, m)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }
        var isTomorrow = false
        if (cal.timeInMillis <= nowWallMs) {
            cal.add(Calendar.DAY_OF_YEAR, 1)
            isTomorrow = true
        }
        val deltaMs = (cal.timeInMillis - nowWallMs).coerceAtLeast(60_000L)
        val remSec = remainingSeconds(nowElapsedMs + deltaMs, nowElapsedMs)
        val clock = String.format(Locale.ROOT, "%02d:%02d", h, m)
        val label = if (isTomorrow) "次日 $clock" else clock
        return ClockDeadlineResult(nowElapsedMs + deltaMs, label, isTomorrow, remSec)
    }

    fun remainingSeconds(deadlineElapsedMs: Long, nowElapsedMs: Long): Int {
        val diffMs = deadlineElapsedMs - nowElapsedMs
        if (diffMs <= 0L) return 0
        return ceil(diffMs / 1000.0).toInt().coerceAtLeast(0)
    }

    fun formatCountdown(seconds: Int): String {
        val clamped = seconds.coerceAtLeast(0)
        val h = clamped / 3600
        val m = (clamped % 3600) / 60
        val s = clamped % 60
        return if (h > 0) {
            String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.ROOT, "%02d:%02d", m, s)
        }
    }

    fun expiryAction(finishCurrentEpisode: Boolean, isActivelyPlaying: Boolean): SleepTimerExpiryAction =
        if (finishCurrentEpisode && isActivelyPlaying) SleepTimerExpiryAction.WAIT_FOR_EPISODE_END
        else SleepTimerExpiryAction.PAUSE_IMMEDIATELY
}
