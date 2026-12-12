package com.hongguo.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 由 Application 持有。初始化、播放器增量、清空和写入只在同一个后台协程中按顺序处理。 */
internal class WatchStatsStore internal constructor(
    private val preferences: SharedPreferences,
    scope: CoroutineScope = CoroutineScope(Dispatchers.IO),
    private val today: () -> LocalDate = LocalDate::now,
) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
    )

    private sealed interface Update {
        data class Add(val millis: Long, val day: LocalDate) : Update
        data class Refresh(val day: LocalDate) : Update
        data object Flush : Update
        data object Clear : Update
    }

    private val updates = Channel<Update>(Channel.UNLIMITED)
    private val mutableState = MutableStateFlow(WatchStatsSnapshot())
    val state: StateFlow<WatchStatsSnapshot> = mutableState.asStateFlow()

    private val days = LinkedHashMap<LocalDate, Long>()
    private var windowEnd = today()
    private var pendingSaveMillis = 0L
    private var dirty = false

    init {
        scope.launch {
            val raw = try {
                preferences.getString(SNAPSHOT_KEY, null)
            } catch (_: ClassCastException) {
                null
            }
            days.putAll(WatchStatsCodec.decode(raw))
            prune(windowEnd)
            publish()
            save()

            var delayedFlush: Job? = null
            for (update in updates) {
                when (update) {
                    is Update.Add -> add(update.millis, update.day)
                    is Update.Refresh -> if (update.day != windowEnd) {
                        prune(update.day)
                        publish()
                        save()
                    }
                    Update.Flush -> save()
                    Update.Clear -> {
                        days.clear()
                        dirty = true
                        publish()
                        save()
                    }
                }
                // 短暂播放后即使一直暂停也要落盘。延时任务只发送信号，不持有旧快照。
                if (pendingSaveMillis == 0L) {
                    delayedFlush?.cancel()
                    delayedFlush = null
                } else if (delayedFlush == null) {
                    delayedFlush = launch {
                        delay(SAVE_INTERVAL_MILLIS)
                        flush()
                    }
                }
            }
        }
    }

    fun addMillis(millis: Long, day: LocalDate = today()) {
        if (millis > 0L) updates.trySend(Update.Add(millis, day))
    }

    fun flush() { updates.trySend(Update.Flush) }
    fun clear() { updates.trySend(Update.Clear) }
    fun refresh(day: LocalDate = today()) { updates.trySend(Update.Refresh(day)) }

    private fun add(millis: Long, day: LocalDate) {
        // 跨零点时播放器会先补昨天的尾段，不能因此把窗口退回昨天。
        if (day > windowEnd) prune(day)
        if (day < windowEnd.minusDays(RETENTION_DAYS - 1L)) return
        val previous = days[day] ?: 0L
        val delta = millis.coerceAtMost(WatchStatsCodec.MAX_DAY_MILLIS - previous)
        if (delta <= 0L) return
        days[day] = previous + delta
        pendingSaveMillis += delta
        dirty = true
        publish()
        if (pendingSaveMillis >= SAVE_INTERVAL_MILLIS) save()
    }

    private fun prune(day: LocalDate) {
        windowEnd = day
        val cutoff = day.minusDays(RETENTION_DAYS - 1L)
        if (days.keys.removeAll { it < cutoff || it > day }) dirty = true
    }

    private fun publish() {
        mutableState.value = WatchStatsSnapshot(days.toMap())
    }

    @SuppressLint("UseKtx") // The KTX overload discards commit()'s result, which is needed to retry failed writes.
    private fun save() {
        if (!dirty) return
        pendingSaveMillis = 0L
        val editor = preferences.edit()
        if (days.isEmpty()) editor.remove(SNAPSHOT_KEY)
        else editor.putString(SNAPSHOT_KEY, WatchStatsCodec.encode(days))
        // 后台串行提交，失败时保留脏标记，在下次 flush 时重试。
        dirty = !editor.commit()
    }

    companion object {
        internal const val PREFERENCES = "hongguo_watch_stats"
        internal const val SNAPSHOT_KEY = "days"
        private const val RETENTION_DAYS = 730L
        private const val SAVE_INTERVAL_MILLIS = 5_000L
    }
}
