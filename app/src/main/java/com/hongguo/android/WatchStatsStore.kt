package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.LocalDate

/**
 * 本机观看统计。按天累计毫秒，约保留两年；写入做节流，播放循环约每 250–350ms 调用一次
 * 也不会频繁落盘。与账号无关，退出登录不会清掉。
 */
internal class WatchStatsStore internal constructor(
    private val preferences: SharedPreferences,
    private val snapshotKey: String = SNAPSHOT_KEY,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
    )

    private val days = LinkedHashMap<LocalDate, Long>()
    private val mutableState: MutableStateFlow<WatchStatsSnapshot>
    val state: StateFlow<WatchStatsSnapshot>

    private var pendingEmitMillis = 0L
    private var pendingSaveMillis = 0L

    init {
        days.putAll(WatchStatsCodec.decode(preferences.getString(snapshotKey, null)))
        mutableState = MutableStateFlow(WatchStatsSnapshot(days.toMap()))
        state = mutableState.asStateFlow()
    }

    @Synchronized
    fun addMillis(millis: Long, day: LocalDate = LocalDate.now()) {
        if (millis <= 0) return
        val previous = days[day] ?: 0L
        val next = (previous + millis).coerceAtMost(WatchStatsCodec.MAX_DAY_MILLIS)
        if (next == previous) return
        days[day] = next
        val cutoff = day.minusDays(RETENTION_DAYS - 1L)
        days.keys.removeAll { it < cutoff }
        pendingEmitMillis += next - previous
        pendingSaveMillis += next - previous
        if (pendingEmitMillis >= EMIT_INTERVAL_MILLIS || previous == 0L) {
            pendingEmitMillis = 0L
            mutableState.value = WatchStatsSnapshot(days.toMap())
        }
        if (pendingSaveMillis >= SAVE_INTERVAL_MILLIS) flushLocked()
    }

    /** 播放暂停、页面关闭或进程退出前调用，保证最后几秒也落盘并刷新界面。 */
    @Synchronized
    fun flush() {
        pendingEmitMillis = 0L
        mutableState.value = WatchStatsSnapshot(days.toMap())
        flushLocked()
    }

    private fun flushLocked() {
        pendingSaveMillis = 0L
        preferences.edit { putString(snapshotKey, WatchStatsCodec.encode(days)) }
    }

    companion object {
        internal const val PREFERENCES = "hongguo_watch_stats"
        internal const val SNAPSHOT_KEY = "days"
        private const val RETENTION_DAYS = 730L
        private const val EMIT_INTERVAL_MILLIS = 1_000L
        private const val SAVE_INTERVAL_MILLIS = 5_000L
    }
}
