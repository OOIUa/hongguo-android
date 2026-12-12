// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.view.KeyEvent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime

/** Recheck on resume, at local midnight, and after clock or zone changes while the page stays open. */
@Composable
internal fun rememberWatchToday(store: WatchStatsStore): LocalDate {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val today by produceState(LocalDate.now(), lifecycle, store) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            var lastDay: LocalDate? = null
            while (isActive) {
                val now = ZonedDateTime.now()
                val day = now.toLocalDate()
                if (lastDay != day) {
                    store.refresh(day)
                    value = day
                    lastDay = day
                }
                val midnight = day.plusDays(1).atStartOfDay(now.zone)
                delay(Duration.between(now, midnight).toMillis().coerceIn(1L, 60_000L))
            }
        }
    }
    return today
}

@Composable
internal fun WatchStatsScreen(store: WatchStatsStore, onBack: () -> Unit, television: Boolean = false) {
    val stats by store.state.collectAsStateWithLifecycle()
    WatchStatsContent(stats, rememberWatchToday(store), onBack, television)
}

@Composable
internal fun WatchStatsContent(
    stats: WatchStatsSnapshot,
    today: LocalDate,
    onBack: () -> Unit,
    television: Boolean = false,
) {
    val dates = remember(today) { watchHeatmapDates(today) }
    var picked by rememberSaveable(today) { mutableStateOf<Long?>(null) }
    val shown = picked?.let(LocalDate::ofEpochDay)?.takeIf { it in dates.first()..today } ?: today
    val onPick: (LocalDate) -> Unit = { picked = if (it == today) null else it.toEpochDay() }
    Column(Modifier.fillMaxSize().background(Canvas).testTag("watch_stats_screen")) {
        if (television) {
            Text("观看统计", color = Ink, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 12.dp))
        } else {
            PageHeader("观看统计", "返回我的", "watch_stats_back", onBack)
        }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val split = (television || isWideLayout()) && maxWidth >= 580.dp
            val padding = if (television) 22.dp else 16.dp
            // Reserve space for the header, legend and date controls above and below the seven rows.
            val gridWidth = if (split) {
                val cell = ((maxHeight - 188.dp) / 7f).coerceIn(14.dp, 28.dp)
                21.dp + cell * 16f
            } else 469.dp
            val heatmap: @Composable () -> Unit = {
                WatchHeatmap(stats, dates, today, shown, onPick, television, gridWidth)
            }
            if (split) {
                WarmTwoPane(
                    left = {
                        Box(Modifier.padding(horizontal = padding, vertical = 8.dp)) {
                            WatchSummary(stats, today)
                        }
                    },
                    rightScroll = true,
                    right = {
                        Box(Modifier.padding(start = padding, end = padding, top = 8.dp, bottom = 20.dp)) {
                            heatmap()
                        }
                    },
                )
            } else {
                Column(
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                        .padding(start = padding, end = padding, top = 8.dp, bottom = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    WatchSummary(stats, today)
                    heatmap()
                }
            }
        }
    }
}

private fun LocalDate.monthDay() = "${monthValue}月${dayOfMonth}日"
private fun LocalDate.weekday() = "周${"一二三四五六日"[dayOfWeek.value - 1]}"

@Composable
private fun WatchSummary(stats: WatchStatsSnapshot, today: LocalDate) {
    val todayMillis = stats.millisOn(today)
    val duration = if (todayMillis in 1_000L until 60_000L) "${todayMillis / 1_000}秒" else formatWatchDuration(todayMillis)
    val metrics = listOf(
        "本周" to formatWatchDuration(stats.weekMillis(today)),
        "连续观看" to "${stats.streakDays(today)} 天",
        "近 730 天" to formatWatchDuration(stats.totalMillis),
    )
    Surface(shape = RoundedCornerShape(22.dp), color = CardSurface, border = BorderStroke(1.dp, Line)) {
        Column(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(CardSurface, SoftOrange.copy(alpha = .55f))))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("今日观看", Modifier.weight(1f), color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text("${today.monthDay()} · ${today.weekday()}", color = Muted, fontSize = 12.sp)
            }
            Text(
                buildAnnotatedString {
                    append(duration)
                    for (match in Regex("[0-9]+").findAll(duration)) {
                        addStyle(SpanStyle(fontSize = 38.sp, fontWeight = FontWeight.Bold),
                            match.range.first, match.range.last + 1)
                    }
                },
                modifier = Modifier.padding(top = 5.dp, bottom = 14.dp).testTag("watch_stats_today"),
                color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 44.sp,
            )
            HorizontalDivider(color = Line)
            BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                if (maxWidth < 244.dp * LocalDensity.current.fontScale) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        metrics.forEach { (label, value) ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(label, Modifier.weight(1f), color = Muted, fontSize = 12.sp)
                                Text(value, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        metrics.forEachIndexed { index, (label, value) ->
                            Column(Modifier.weight(if (index == 2) 1.35f else 1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(label, color = Muted, fontSize = 12.sp)
                                Text(value, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchHeatmap(
    stats: WatchStatsSnapshot,
    dates: List<LocalDate>,
    today: LocalDate,
    shown: LocalDate,
    onPick: (LocalDate) -> Unit,
    television: Boolean,
    gridWidth: Dp,
) {
    val accent = AccentInk
    val colors = listOf(Line.copy(alpha = .65f), accent.copy(alpha = .24f),
        accent.copy(alpha = .46f), accent.copy(alpha = .72f), accent)
    // On TV the calendar is one focus target. The cursor moves by week horizontally and by day vertically.
    val focus = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    val remote = if (!television) Modifier else Modifier.focusRequester(focus)
        .onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent {
            val event = it.nativeKeyEvent
            val target = when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> shown.minusWeeks(1)
                KeyEvent.KEYCODE_DPAD_RIGHT -> shown.plusWeeks(1)
                KeyEvent.KEYCODE_DPAD_UP -> shown.minusDays(1)
                KeyEvent.KEYCODE_DPAD_DOWN -> shown.plusDays(1)
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> today
                else -> return@onPreviewKeyEvent false
            }
            if (target < dates.first() && event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) return@onPreviewKeyEvent false
            if (event.action == KeyEvent.ACTION_DOWN && target in dates.first()..today) onPick(target)
            true
        }.focusable()
    val controls = if (television) Modifier.focusProperties { canFocus = false } else Modifier
    Surface(
        modifier = Modifier.fillMaxWidth().testTag("my_watch_heatmap").then(remote),
        color = CardSurface, shape = RoundedCornerShape(22.dp),
        border = if (focused) BorderStroke(2.dp, AccentInk) else BorderStroke(1.dp, Line),
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp)) {
            Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("观看热力图", Modifier.weight(1f), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                if (shown == today) {
                    Text("近 16 周", color = Muted, fontSize = 12.sp)
                } else {
                    Text("回到今天", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = controls.testTag("my_watch_heatmap_today")
                            .clickable(role = Role.Button) { onPick(today) }.padding(vertical = 10.dp))
                }
            }
            Column(Modifier.align(Alignment.CenterHorizontally).widthIn(max = gridWidth)) {
                HeatmapGrid(stats, dates, today, shown, colors, onPick, controls)
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("${dates.first().monthDay()} – ${today.monthDay()}", Modifier.weight(1f), color = Muted, fontSize = 11.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("少", color = Muted, fontSize = 11.sp)
                    colors.forEach { Box(Modifier.size(10.dp).background(it, RoundedCornerShape(2.dp))) }
                    Text("多", color = Muted, fontSize = 11.sp)
                }
            }
            HorizontalDivider(color = Line)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                val previous = shown > dates.first()
                val next = shown < today
                IconButton(
                    onClick = { onPick(shown.minusDays(1)) }, enabled = previous,
                    modifier = controls.testTag("my_watch_heatmap_previous"),
                ) {
                    Icon(AppIcons.ChevronLeft, "前一天", tint = if (previous) Muted else Muted.copy(alpha = .3f))
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    val label = when (shown) {
                        today -> "今天"
                        today.minusDays(1) -> "昨天"
                        else -> shown.weekday()
                    }
                    Text("$label · ${shown.monthDay()}", color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
                    val millis = stats.millisOn(shown)
                    Text(if (millis > 0L) formatWatchDuration(millis) else "未观看",
                        Modifier.testTag("my_watch_heatmap_day"), color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                }
                IconButton(
                    onClick = { onPick(shown.plusDays(1)) }, enabled = next,
                    modifier = controls.testTag("my_watch_heatmap_next"),
                ) {
                    Icon(AppIcons.ChevronRight, "后一天", tint = if (next) Muted else Muted.copy(alpha = .3f))
                }
            }
        }
    }
    LaunchedEffect(television) { if (television) focus.requestFocus() }
}

@Composable
private fun HeatmapGrid(
    stats: WatchStatsSnapshot,
    dates: List<LocalDate>,
    today: LocalDate,
    shown: LocalDate,
    colors: List<Color>,
    onPick: (LocalDate) -> Unit,
    modifier: Modifier,
) {
    val weeks = dates.size / 7
    val labelWidth = 21.dp * LocalDensity.current.fontScale
    val months = remember(dates, today) { dates.withIndex().filter { it.value.dayOfMonth == 1 && it.value <= today } }
    // Anchor every label to the same column as the 1st. Clamp the last one to the right edge.
    Layout(
        modifier = Modifier.fillMaxWidth().padding(start = labelWidth, bottom = 5.dp),
        content = { months.forEach { Text("${it.value.monthValue}月", color = Muted, fontSize = 11.sp) } },
    ) { measurables, constraints ->
        val labels = measurables.map { it.measure(constraints.copy(minWidth = 0)) }
        val width = constraints.maxWidth
        layout(width, labels.maxOfOrNull { it.height } ?: 0) {
            var edge = 0
            labels.forEachIndexed { index, label ->
                val x = (months[index].index / 7 * width / weeks).coerceAtMost(width - label.width)
                if (x >= edge) {
                    label.placeRelative(x, 0)
                    edge = x + label.width
                }
            }
        }
    }
    for (row in 0..6) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(labelWidth)) {
                if (row % 2 == 0) Text("一二三四五六日"[row].toString(), color = Muted, fontSize = 11.sp, lineHeight = 12.sp)
            }
            for (column in 0 until weeks) {
                val index = column * 7 + row
                val date = dates[index]
                val cell = Modifier.weight(1f).aspectRatio(1f).testTag("my_watch_heatmap_cell_$index")
                if (date > today) {
                    Spacer(cell)
                } else {
                    val millis = stats.millisOn(date)
                    val mark = if (date == shown) Modifier.border(1.3.dp, Ink, RoundedCornerShape(5.dp)) else Modifier
                    Box(cell.then(modifier).clickable(role = Role.Button) { onPick(date) }
                        .semantics {
                            selected = date == shown
                            contentDescription = date.monthDay() + "，" +
                                if (millis > 0L) "观看${formatWatchDuration(millis)}" else "未观看"
                        }
                        .then(mark).padding(if (date == shown) 2.5.dp else 1.5.dp)
                        .background(colors[watchHeatLevel(millis)], RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}
