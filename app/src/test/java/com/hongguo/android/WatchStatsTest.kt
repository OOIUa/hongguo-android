package com.hongguo.android

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class WatchStatsTest {
    private val today = LocalDate.of(2026, 12, 9)

    private fun minutes(value: Long) = value * 60_000L

    @Test fun heatmapWindowIsSixteenMondaysThroughSundayAndContainsToday() {
        val dates = watchHeatmapDates(today)
        assertEquals(112, dates.size)
        assertEquals(DayOfWeek.MONDAY, dates.first().dayOfWeek)
        assertEquals(DayOfWeek.SUNDAY, dates.last().dayOfWeek)
        assertEquals(15 * 7 + 2, dates.indexOf(today))
        assertEquals(today.minusDays(107), dates.first())
    }

    @Test fun weekAndStreakUseMondayThroughToday() {
        val monday = LocalDate.of(2026, 12, 7)
        val stats = WatchStatsSnapshot(mapOf(
            monday to minutes(10),
            monday.plusDays(1) to minutes(20),
            monday.plusDays(2) to minutes(5),
            monday.minusDays(1) to minutes(100),
        ))
        assertEquals(minutes(35), stats.weekMillis(today))
        // 周日也在连续记录里，只是不计入本周。
        assertEquals(4, stats.streakDays(today))

        val emptyToday = WatchStatsSnapshot(mapOf(
            today.minusDays(1) to minutes(20),
            today.minusDays(2) to minutes(10),
        ))
        assertEquals(2, emptyToday.streakDays(today))
        assertEquals(minutes(30), emptyToday.weekMillis(today))
    }

    @Test fun heatLevelsFollowTheFixedMinuteThresholds() {
        assertEquals(0, watchHeatLevel(0))
        assertEquals(1, watchHeatLevel(minutes(1)))
        assertEquals(1, watchHeatLevel(minutes(9)))
        assertEquals(2, watchHeatLevel(minutes(10)))
        assertEquals(2, watchHeatLevel(minutes(29)))
        assertEquals(3, watchHeatLevel(minutes(30)))
        assertEquals(3, watchHeatLevel(minutes(59)))
        assertEquals(4, watchHeatLevel(minutes(60)))
    }

    @Test fun durationsUseChineseUnitsAndKeepSubMinuteVisible() {
        assertEquals("0分钟", formatWatchDuration(0))
        assertEquals("不足1分钟", formatWatchDuration(10_000))
        assertEquals("不足1分钟", formatWatchDuration(59_999))
        assertEquals("1分钟", formatWatchDuration(60_000))
        assertEquals("9分钟", formatWatchDuration(599_999))
        assertEquals("5分钟", formatWatchDuration(minutes(5)))
        assertEquals("1小时5分钟", formatWatchDuration(minutes(65)))
        assertEquals("1天", formatWatchDuration(minutes(24 * 60)))
        assertEquals("1天1小时", formatWatchDuration(minutes(25 * 60)))
        assertEquals("21小时52分钟", formatWatchDuration(minutes(21 * 60 + 52)))
    }

    @Test fun codecRoundTripsAndRejectsCorruptOrUnknownData() {
        val days = mapOf(today to 65_000L, today.minusDays(1) to 3_600_000L)
        assertEquals(days, WatchStatsCodec.decode(WatchStatsCodec.encode(days)))
        assertEquals(emptyMap<LocalDate, Long>(), WatchStatsCodec.decode("{damaged"))
        assertEquals(emptyMap<LocalDate, Long>(), WatchStatsCodec.decode("""{"version":2,"days":{}}"""))
        assertEquals(emptyMap<LocalDate, Long>(), WatchStatsCodec.decode("null"))
        assertEquals(emptyMap<LocalDate, Long>(), WatchStatsCodec.decode("[".repeat(10_000)))
    }

    @Test fun codecSkipsBadRowsAndBoundsDailyTotals() {
        val day = today.toEpochDay()
        val raw = """{"version":1,"days":{
            "$day":123,"bad":456,"${day-1}":-1,"${day-2}":0,"${day-3}":true,
            "${day-4}":1.5,"${day-5}":9223372036854775807,"9223372036854775807":5
        }}"""
        assertEquals(
            mapOf(today to 123L, today.minusDays(5) to WatchStatsCodec.MAX_DAY_MILLIS),
            WatchStatsCodec.decode(raw),
        )
    }

    @Test fun queuedPlaybackBeforeLoadIsMergedAndReloaded() = runTest {
        val preferences = FakePreferences(WatchStatsCodec.encode(mapOf(today to 1_000L)))
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        store.addMillis(65_000)
        store.flush()
        runCurrent()
        assertEquals(1, preferences.writes)

        val reopened = WatchStatsStore(preferences, backgroundScope) { today }
        runCurrent()
        assertEquals(66_000L, reopened.state.value.millisOn(today))
    }

    @Test fun corruptSnapshotFallsBackToEmptyAndRecoversOnNextWrite() = runTest {
        val preferences = FakePreferences("{damaged")
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        store.flush()
        runCurrent()
        assertEquals(0L, store.state.value.totalMillis)
        assertEquals(0, preferences.writes)

        store.addMillis(1_000)
        store.flush()
        runCurrent()
        assertNotEquals("{damaged", preferences.raw)
        assertEquals(1_000L, preferencesSnapshot(preferences).millisOn(today))
    }

    @Test fun storeKeepsOnlyTheLatestTwoYears() = runTest {
        val first = today.minusDays(799)
        val preferences = FakePreferences()
        val store = WatchStatsStore(preferences, backgroundScope) { first }
        for (offset in 0..799) store.addMillis(1_000, first.plusDays(offset.toLong()))
        runCurrent()

        assertEquals(730, store.state.value.dayMillis.size)
        assertEquals(0L, store.state.value.millisOn(first))
        assertEquals(1_000L, store.state.value.millisOn(today))
        assertEquals(730, store.state.value.streakDays(today))
    }

    @Test fun startupAndMidnightDropExpiredDatesWithoutPlayback() = runTest {
        val preferences = FakePreferences(WatchStatsCodec.encode(mapOf(
            today.minusDays(730) to 1_000L,
            today.minusDays(729) to 2_000L,
            today to 3_000L,
            today.plusDays(1) to 4_000L,
        )))
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        runCurrent()
        assertEquals(5_000L, store.state.value.totalMillis)
        assertEquals(store.state.value, preferencesSnapshot(preferences))

        store.refresh(today.plusDays(1))
        store.addMillis(50_000, today.minusDays(729))
        runCurrent()
        assertEquals(mapOf(today to 3_000L), store.state.value.dayMillis)
        assertEquals(store.state.value, preferencesSnapshot(preferences))
    }

    @Test fun midnightTailAndNewDayAreKeptSeparateAfterRefresh() = runTest {
        val preferences = FakePreferences()
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        val tomorrow = today.plusDays(1)
        store.refresh(tomorrow)
        store.addMillis(750, today)
        store.addMillis(2_250, tomorrow)
        store.flush()
        runCurrent()
        assertEquals(mapOf(today to 750L, tomorrow to 2_250L), store.state.value.dayMillis)
        assertEquals(store.state.value, preferencesSnapshot(preferences))
    }

    @Test fun dailyLimitDoesNotOverflowOrRewriteUnchangedValues() = runTest {
        val preferences = FakePreferences()
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        store.addMillis(123L)
        store.addMillis(Long.MAX_VALUE)
        store.addMillis(1_000)
        store.addMillis(-1)
        store.flush()
        runCurrent()
        assertEquals(WatchStatsCodec.MAX_DAY_MILLIS, store.state.value.totalMillis)
        assertEquals(1, preferences.writes)
    }

    @Test fun shortPlaybackSavesAfterDelayAndEmptyFlushesAreFree() = runTest {
        val preferences = FakePreferences()
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        repeat(10) { store.addMillis(100L) }
        runCurrent()
        assertEquals(1_000L, store.state.value.totalMillis)
        advanceTimeBy(4_999L)
        assertEquals(0, preferences.writes)
        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1_000L, preferencesSnapshot(preferences).totalMillis)
        repeat(10) { store.flush() }
        runCurrent()
        assertEquals(1, preferences.writes)
    }

    @Test fun clearIsOrderedWithPendingWritesAndDoesNotTouchOtherPreferences() = runTest {
        val preferences = FakePreferences()
        preferences.edit().putString("other", "untouched").apply()
        val store = WatchStatsStore(preferences, backgroundScope) { today }
        store.addMillis(6_000L)
        store.addMillis(200L)
        store.flush()
        store.addMillis(500L)
        store.clear()
        runCurrent()
        assertTrue(store.state.value.dayMillis.isEmpty())
        assertNull(preferences.raw)
        assertEquals("untouched", preferences.getString("other", null))

        store.addMillis(300L)
        advanceTimeBy(6_000L)
        runCurrent()
        assertEquals(300L, preferencesSnapshot(preferences).totalMillis)
        assertEquals(store.state.value, preferencesSnapshot(preferences))
    }

    private fun preferencesSnapshot(preferences: FakePreferences) =
        WatchStatsSnapshot(WatchStatsCodec.decode(preferences.raw))

    private class FakePreferences(initial: String? = null) : SharedPreferences {
        private val values = mutableMapOf<String, String?>()
        var writes = 0
        var raw: String?
            get() = values[WatchStatsStore.SNAPSHOT_KEY]
            set(value) { values[WatchStatsStore.SNAPSHOT_KEY] = value }

        init {
            if (initial != null) raw = initial
        }

        override fun getString(key: String?, defValue: String?) = values[key] ?: defValue
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun contains(key: String?) = values[key] != null
        override fun getStringSet(key: String?, defValues: MutableSet<String>?) = defValues
        override fun getInt(key: String?, defValue: Int) = defValue
        override fun getLong(key: String?, defValue: Long) = defValue
        override fun getFloat(key: String?, defValue: Float) = defValue
        override fun getBoolean(key: String?, defValue: Boolean) = defValue
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) { }
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) { }
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = mutableMapOf<String, String?>()
            private var clear = false
            override fun putString(key: String?, value: String?) = apply { pending[requireNotNull(key)] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = this
            override fun putLong(key: String?, value: Long) = this
            override fun putFloat(key: String?, value: Float) = this
            override fun putBoolean(key: String?, value: Boolean) = this
            override fun remove(key: String?) = putString(key, null)
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                writes++
                if (clear) values.clear()
                values.putAll(pending)
                return true
            }
            override fun apply() { commit() }
        }
    }
}
