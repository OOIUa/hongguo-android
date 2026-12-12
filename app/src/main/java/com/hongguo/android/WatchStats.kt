package com.hongguo.android

import com.hongguo.api.util.Json
import java.time.LocalDate

/** 本机按天累计的观看时长；只用于“我的”页统计，不参与账号同步。 */
internal data class WatchStatsSnapshot(
    val dayMillis: Map<LocalDate, Long> = emptyMap(),
) {
    fun millisOn(day: LocalDate): Long = dayMillis[day] ?: 0L

    val totalMillis: Long get() = dayMillis.values.sum()

    /** 本周从周一到今天。 */
    fun weekMillis(today: LocalDate): Long {
        val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
        var sum = 0L
        for (offset in 0 until today.dayOfWeek.value) {
            sum += millisOn(monday.plusDays(offset.toLong()))
        }
        return sum
    }

    /** 连续观看天数；今天还没看时从昨天开始算，避免刚过零点就归零。 */
    fun streakDays(today: LocalDate): Int {
        var day = today
        if (millisOn(day) <= 0) day = day.minusDays(1)
        var streak = 0
        while (millisOn(day) > 0) {
            streak++
            day = day.minusDays(1)
        }
        return streak
    }
}

/** 热力图固定展示最近 16 个自然周，周一为每列第一行。 */
internal fun watchHeatmapDates(today: LocalDate): List<LocalDate> {
    val monday = today.minusDays((today.dayOfWeek.value - 1).toLong())
    val start = monday.minusWeeks(15)
    return List(112) { start.plusDays(it.toLong()) }
}

/** 0 = 没看，1–4 = 由浅到深。 */
internal fun watchHeatLevel(millis: Long): Int {
    if (millis <= 0) return 0
    val minutes = millis / 60_000.0
    return when {
        minutes < 10 -> 1
        minutes < 30 -> 2
        minutes < 60 -> 3
        else -> 4
    }
}

internal fun formatWatchDuration(millis: Long): String {
    if (millis <= 0) return "0分钟"
    val totalMinutes = millis / 60_000L
    if (totalMinutes <= 0) return "不足1分钟"
    val days = totalMinutes / (24 * 60)
    val hours = (totalMinutes % (24 * 60)) / 60
    val minutes = totalMinutes % 60
    return buildString {
        if (days > 0) append(days).append("天")
        if (hours > 0) append(hours).append("小时")
        if (minutes > 0) append(minutes).append("分钟")
    }
}

/** 存储边界单独放，便于对损坏数据做回退测试。 */
internal object WatchStatsCodec {
    private const val VERSION = 1L
    private const val MAX_JSON_CHARS = 64 * 1024
    const val MAX_DAY_MILLIS = 24L * 60 * 60 * 1000

    fun decode(raw: String?): Map<LocalDate, Long> {
        // 存储格式只有根对象和 days 两层，限制受损数据进入递归解析器的深度。
        if (raw.isNullOrEmpty() || raw.length > MAX_JSON_CHARS || raw.count { it == '{' || it == '[' } > 16) {
            return emptyMap()
        }
        return try {
            val root = Json.optObj(Json.parse(raw)) ?: return emptyMap()
            if (root["version"] != VERSION) return emptyMap()
            val days = Json.optObj(root["days"]) ?: return emptyMap()
            val parsed = LinkedHashMap<LocalDate, Long>()
            for ((key, value) in days) {
                val epochDay = key.toLongOrNull() ?: continue
                if (epochDay !in 0L..100_000L) continue
                val millis = value as? Long ?: continue
                if (millis <= 0) continue
                parsed[LocalDate.ofEpochDay(epochDay)] = millis.coerceAtMost(MAX_DAY_MILLIS)
            }
            parsed
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun encode(days: Map<LocalDate, Long>): String {
        val sorted = days.entries.sortedBy { it.key }
        return Json.stringify(linkedMapOf<String, Any>(
            "version" to VERSION,
            "days" to sorted.associate { it.key.toEpochDay().toString() to it.value },
        ))
    }
}
