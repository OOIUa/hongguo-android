package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.time.LocalDate

/** 从 store 取实时统计；跨零点时自动把“今天”推到新日期。 */
@Composable
internal fun WatchHeatmapCard(store: WatchStatsStore, modifier: Modifier = Modifier) {
    val stats by store.state.collectAsStateWithLifecycle()
    var today by remember { mutableStateOf(LocalDate.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            val current = LocalDate.now()
            if (current != today) today = current
        }
    }
    WatchHeatmapCard(stats = stats, today = today, modifier = modifier)
}

/**
 * 观看热力图：16 周 × 7 天，周一在每列第一行。点一格在图下方显示那天的时长，
 * 默认显示今天；今天之后的格子不可点。
 */
@Composable
internal fun WatchHeatmapCard(
    stats: WatchStatsSnapshot,
    today: LocalDate,
    modifier: Modifier = Modifier,
) {
    val dates = remember(today) { watchHeatmapDates(today) }
    var pickedEpochDay by rememberSaveable { mutableStateOf<Long?>(null) }
    val picked = pickedEpochDay?.let(LocalDate::ofEpochDay)
        ?.takeIf { it >= dates.first() && it <= today }
    LaunchedEffect(today) { pickedEpochDay = null }
    val shown = picked ?: today
    val todayMillis = stats.millisOn(today)
    val totalMillis = stats.totalMillis
    val summary = if (totalMillis <= 0) {
        "看剧时长会自动记录在这里"
    } else buildString {
        append("本周 ").append(formatWatchDuration(stats.weekMillis(today)))
        append(" · 累计 ").append(formatWatchDuration(totalMillis))
        val streak = stats.streakDays(today)
        if (streak > 0) append(" · 连续 ").append(streak).append(" 天")
    }

    val shape = RoundedCornerShape(22.dp)
    Surface(
        shape = shape,
        color = CardSurface,
        modifier = modifier
            .fillMaxWidth()
            .border(1.dp, Line, shape)
            .testTag("my_watch_heatmap"),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "观看热力图",
                    color = Ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                Surface(shape = CircleShape, color = SoftOrange) {
                    Text(
                        text = if (todayMillis > 0) "今日 ${formatWatchDuration(todayMillis)}" else "今日 未观看",
                        color = AccentInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = summary,
                color = Muted,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(14.dp))
            HeatmapGrid(
                dates = dates,
                today = today,
                shown = shown,
                stats = stats,
                onPick = { date ->
                    pickedEpochDay = if (date == today) null else date.toEpochDay()
                },
            )
            Spacer(Modifier.height(10.dp))
            DayInspector(
                shown = shown,
                today = today,
                millis = stats.millisOn(shown),
                canPrevious = shown > dates.first(),
                canNext = shown < today,
                onPrevious = { pickedEpochDay = shown.minusDays(1).toEpochDay() },
                onNext = {
                    val next = shown.plusDays(1)
                    pickedEpochDay = if (next == today) null else next.toEpochDay()
                },
                onToday = { pickedEpochDay = null },
            )
        }
    }
}

@Composable
private fun HeatmapGrid(
    dates: List<LocalDate>,
    today: LocalDate,
    shown: LocalDate,
    stats: WatchStatsSnapshot,
    onPick: (LocalDate) -> Unit,
) {
    val weekdays = listOf("周一", "", "周三", "", "周五", "", "")
    val gap = 3.dp
    val labelWidth = 24.dp
    val labelGap = 6.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val cell = minOf(16.dp, (maxWidth - labelWidth - labelGap - gap * 15f) / 16f)
            .coerceAtLeast(7.dp)
        val gridWidth = cell * 16f + gap * 15f
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.width(labelWidth + labelGap + gridWidth)) {
                Spacer(Modifier.width(labelWidth + labelGap))
                Row(Modifier.width(gridWidth)) {
                    for (date in listOf(dates.first(), dates[56], dates.last())) {
                        Text(
                            text = "${date.monthValue}月",
                            color = Muted,
                            fontSize = 11.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row {
                Column(
                    modifier = Modifier.width(labelWidth),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (label in weekdays) {
                        Box(Modifier.height(cell), contentAlignment = Alignment.CenterStart) {
                            Text(label, color = Muted, fontSize = 10.sp, maxLines = 1)
                        }
                    }
                }
                Spacer(Modifier.width(labelGap))
                Column(
                    modifier = Modifier.width(gridWidth),
                    verticalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (row in 0..6) {
                        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                            for (col in 0..15) {
                                val index = col * 7 + row
                                val date = dates[index]
                                HeatmapCell(
                                    date = date,
                                    today = today,
                                    shown = shown,
                                    millis = stats.millisOn(date),
                                    cell = cell,
                                    index = index,
                                    onPick = onPick,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeatmapCell(
    date: LocalDate,
    today: LocalDate,
    shown: LocalDate,
    millis: Long,
    cell: Dp,
    index: Int,
    onPick: (LocalDate) -> Unit,
) {
    val future = date > today
    val level = if (future) 0 else watchHeatLevel(millis)
    val color = when (level) {
        1 -> Orange.copy(alpha = 0.20f)
        2 -> Orange.copy(alpha = 0.42f)
        3 -> Orange.copy(alpha = 0.66f)
        4 -> Orange
        else -> if (future) Line.copy(alpha = 0.45f) else Line
    }
    val selected = date == shown
    val shape = RoundedCornerShape(3.dp)
    val outline = when {
        selected -> Ink to 1.2.dp
        date == today -> Ink.copy(alpha = 0.7f) to 1.dp
        else -> null
    }
    val description = if (future) {
        "${date.monthValue}月${date.dayOfMonth}日，未到"
    } else {
        val duration = if (millis > 0) "观看${formatWatchDuration(millis)}" else "未观看"
        "${date.monthValue}月${date.dayOfMonth}日，$duration"
    }
    Box(
        modifier = Modifier
            .size(cell)
            .clip(shape)
            .background(color)
            .then(if (outline != null) Modifier.border(outline.second, outline.first, shape) else Modifier)
            .then(if (!future) Modifier.clickable(role = Role.Button) { onPick(date) } else Modifier)
            .testTag("my_watch_heatmap_cell_$index")
            .semantics { contentDescription = description },
    )
}

@Composable
private fun DayInspector(
    shown: LocalDate,
    today: LocalDate,
    millis: Long,
    canPrevious: Boolean,
    canNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToday: () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = "${shown.year}年${shown.monthValue}月${shown.dayOfMonth}日" +
                if (shown == today) " · 今天" else "",
            color = Ink,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth(),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(
                onClick = onPrevious,
                enabled = canPrevious,
                modifier = Modifier.testTag("my_watch_heatmap_previous"),
            ) {
                Icon(
                    AppIcons.ChevronLeft,
                    "前一天",
                    Modifier.size(18.dp),
                    tint = if (canPrevious) Muted else Muted.copy(alpha = 0.35f),
                )
            }
            Text(
                text = "${dayLabel(shown, today)} · ${if (millis > 0) formatWatchDuration(millis) else "未观看"}",
                color = Muted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.weight(1f).testTag("my_watch_heatmap_day"),
            )
            IconButton(
                onClick = onNext,
                enabled = canNext,
                modifier = Modifier.testTag("my_watch_heatmap_next"),
            ) {
                Icon(
                    AppIcons.ChevronRight,
                    "后一天",
                    Modifier.size(18.dp),
                    tint = if (canNext) Muted else Muted.copy(alpha = 0.35f),
                )
            }
        }
        if (shown != today) {
            Text(
                text = "回到今天",
                color = AccentInk,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.End)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClick = onToday)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
                    .testTag("my_watch_heatmap_today"),
            )
        }
    }
}

private fun dayLabel(day: LocalDate, today: LocalDate): String = when {
    day == today -> "今天"
    day == today.minusDays(1) -> "昨天"
    else -> "${day.monthValue}月${day.dayOfMonth}日"
}
