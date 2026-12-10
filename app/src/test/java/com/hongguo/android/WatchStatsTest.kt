package com.hongguo.android

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class WatchStatsTest {
    private val today = LocalDate.of(2026, 12, 9)

    private fun minutes(value: Long) = value * 60_000L

    @Test fun watchTickerCountsPlayingWallClockAndResetsOnPause() {
        val ticker = WatchTimeTicker()
        assertEquals(0L, ticker.advance(1_000L))
        assertEquals(350L, ticker.advance(1_350L))
        assertTrue(ticker.active)
        ticker.reset()
        assertEquals(false, ticker.active)
        assertEquals(0L, ticker.advance(5_000L))
        assertEquals(2_000L, ticker.advance(9_000L))
        assertEquals(0L, ticker.advance(8_000L))
    }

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
    }

    @Test fun storePersistsAndReloadsDays() {
        val preferences = FakePreferences()
        val date = LocalDate.of(2026, 1, 2)
        val store = WatchStatsStore(preferences)
        store.addMillis(65_000, date)
        store.flush()

        val reopened = WatchStatsStore(preferences)
        assertEquals(65_000L, reopened.state.value.millisOn(date))
    }

    @Test fun corruptSnapshotFallsBackToEmptyAndRecoversOnNextWrite() {
        val preferences = FakePreferences("{damaged")
        val store = WatchStatsStore(preferences)
        assertEquals(0L, store.state.value.totalMillis)

        store.addMillis(1_000, today)
        store.flush()
        assertNotEquals("{damaged", preferences.raw)
        assertEquals(1_000L, preferencesSnapshot(preferences).millisOn(today))
    }

    @Test fun storeKeepsOnlyTheLatestTwoYears() {
        val preferences = FakePreferences()
        val store = WatchStatsStore(preferences)
        val first = LocalDate.of(2020, 1, 1)
        for (offset in 0..799) store.addMillis(1_000, first.plusDays(offset.toLong()))

        assertEquals(730, store.state.value.dayMillis.size)
        assertEquals(0L, store.state.value.millisOn(first))
        assertEquals(1_000L, store.state.value.millisOn(first.plusDays(799)))
    }

    private fun preferencesSnapshot(preferences: FakePreferences) =
        WatchStatsSnapshot(WatchStatsCodec.decode(preferences.raw))

    private class FakePreferences(initial: String? = null) : SharedPreferences {
        private val values = mutableMapOf<String, String?>()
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
                if (clear) values.clear()
                values.putAll(pending)
                return true
            }
            override fun apply() { commit() }
        }
    }
}
