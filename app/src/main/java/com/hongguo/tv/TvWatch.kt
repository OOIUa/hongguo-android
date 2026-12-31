// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import coil.compose.AsyncImage
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.android.*
import com.hongguo.android.danmaku.DanmakuOverlay
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal val tvSpeeds = PlaybackSpeeds
internal fun speedLabel(value: Float) = playbackSpeedLabel(value)
internal val tvQualities = PlaybackQualities
internal fun qualityLabel(value: String) = playbackQualityLabel(value)

/** Position of the previous episode, or null when the current episode is the first one (or out of range). */
internal fun tvPreviousEpisodePosition(position: Int, episodeCount: Int): Int? =
    (position - 1).takeIf { it in 0 until episodeCount }

/** Position of the next episode, or null when the current episode is the last one (or out of range). */
internal fun tvNextEpisodePosition(position: Int, episodeCount: Int): Int? =
    (position + 1).takeIf { it in 0 until episodeCount }

@Composable
internal fun TvWatch(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val card = state.selectedCard ?: return
    key(card.id) {
        if (state.playerOpen) WatchPlayer(state, model, account) else WatchDetail(state, model, account)
    }
}

/* ==================== Immersive Cinema Drama Detail ==================== */

@Composable
private fun WatchDetail(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val card = state.selectedCard ?: return
    val detail = state.detail
    val episodes = detail?.episodes.orEmpty()
    val current = episodes.getOrNull(state.episodePosition)
    val history = state.history.firstOrNull { it.card.id == card.id }
    var chooser by rememberSaveable { mutableStateOf(false) }
    var inlineGroup by rememberSaveable(card.id) { mutableIntStateOf(0) }
    LaunchedEffect(state.episodePosition, episodes.size) {
        if (episodes.isNotEmpty() && state.episodePosition in episodes.indices) {
            inlineGroup = state.episodePosition / 20
        }
    }
    val primary = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    LaunchedEffect(detail != null, state.detailError) {
        withFrameNanos { }
        when {
            current != null -> runCatching { primary.requestFocus() }
            state.detailError != null -> runCatching { retryFocus.requestFocus() }
        }
    }

    Box(Modifier.fillMaxSize().background(TvPalette.Canvas)) {
        TvAmbientBackdrop(detail?.cover ?: card.cover, alpha = 0.45f)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 38.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            // Hero row: 3:4 poster + rich metadata & primary actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(28.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier
                        .width(172.dp)
                        .aspectRatio(0.72f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(TvPalette.SurfaceElevated)
                        .border(1.dp, TvPalette.Line, RoundedCornerShape(14.dp)),
                ) {
                    AsyncImage(
                        model = detail?.cover ?: card.cover,
                        contentDescription = card.title,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop,
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    // Metadata pills (heat, total episodes, status, favorites)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        val heat = detail?.heatText?.takeIf { it.isNotBlank() }
                            ?: detail?.hotScore?.takeIf { it > 0 }?.let { "热度 ${formatRailCount(it, "")}" }
                        if (!heat.isNullOrBlank()) {
                            DetailMetaTag(heat, highlight = true)
                        }
                        val count = episodes.size.takeIf { it > 0 } ?: card.episodeCount
                        (detail?.score ?: card.score)?.let { score ->
                            DetailMetaTag("${com.hongguo.android.comments.SeriesReviewFormat.score(score)} 分", highlight = true)
                        }
                        if (count > 0) DetailMetaTag("全 $count 集")
                        detail?.serializing?.let { running ->
                            DetailMetaTag(if (running) "连载中" else "已完结")
                        }
                        detail?.favorites?.takeIf { it > 0 }?.let { favs ->
                            DetailMetaTag("${formatRailCount(favs, "")} 收藏")
                        }
                    }

                    Text(
                        text = detail?.title ?: card.title,
                        color = Color.White,
                        fontSize = 30.sp,
                        lineHeight = 36.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )

                    (detail?.summary ?: card.summary).takeIf { it.isNotBlank() }?.let { summary ->
                        Text(
                            text = summary,
                            color = Color(0xFFD7CFD2),
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }

                    if (state.loadingDetail) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = TvPalette.Peach)
                            Text("正在获取剧集信息…", color = TvPalette.Muted, fontSize = 14.sp)
                        }
                    }

                    state.detailError?.let { err ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            Text(err, color = TvPalette.DangerInk, fontSize = 14.sp, modifier = Modifier.weight(1f, fill = false))
                            TvButton("重试", model::retryDetails, Modifier.focusRequester(retryFocus), primary = true)
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (current != null) {
                            val resumeHint = if (state.resumePositionMs > 5_000L) "继续播放 第 ${current.index} 集" else "播放第 ${current.index} 集"
                            TvButton(
                                label = resumeHint,
                                onClick = { model.playEpisode(state.episodePosition) },
                                modifier = Modifier.focusRequester(primary).testTag("tv_detail_play"),
                                primary = true,
                                icon = AppIcons.PlayFilled,
                            )
                            TvButton(
                                label = "全部选集",
                                onClick = { chooser = true },
                                modifier = Modifier.testTag("tv_detail_episodes"),
                                icon = AppIcons.FormatListBulleted,
                            )
                        } else if (!state.loadingDetail && state.detailError == null) {
                            Text("暂时没有可播放的集数", color = TvPalette.Muted, fontSize = 14.sp)
                        }
                        val favorited = state.chaseFavorites.any { it.entry.card.id == card.id }
                        TvButton(
                            label = if (favorited) "已收藏" else "收藏",
                            onClick = { model.toggleFavorite(card) },
                            selected = favorited,
                            icon = if (favorited) AppIcons.StarFilled else AppIcons.Star,
                        )
                    }

                    val metadata = listOfNotNull(
                        detail?.studio?.ifBlank { card.studio }?.takeIf { it.isNotBlank() }?.let { "制作方 · $it" },
                        detail?.tags?.takeIf { it.isNotEmpty() }?.take(5)?.joinToString("  ·  "),
                    )
                    if (metadata.isNotEmpty()) {
                        Text(metadata.joinToString("    "), color = TvPalette.Muted, fontSize = 14.sp,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }

                    detail?.cast?.takeIf { it.isNotEmpty() }?.let { cast ->
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            cast.take(8).forEach { member ->
                                val label = if (member.role.isBlank()) member.name else "${member.name} 饰 ${member.role}"
                                Box(
                                    Modifier
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(Color(0x18FFFFFF))
                                        .border(1.dp, TvPalette.Line, RoundedCornerShape(999.dp))
                                        .padding(horizontal = 12.dp, vertical = 5.dp),
                                ) {
                                    Text(label, color = Color(0xFFE1D9DC), fontSize = 13.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                }
            }

            // Inline quick episodes & seasons so users can jump straight to any episode without a modal
            if (detail != null && episodes.isNotEmpty()) {
                val totalGroups = (episodes.size + 19) / 20
                val safeGroup = inlineGroup.coerceIn(0, (totalGroups - 1).coerceAtLeast(0))
                val start = safeGroup * 20
                val end = minOf(start + 20, episodes.size)

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text("快捷选集", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            for (g in 0 until totalGroups) {
                                val a = g * 20 + 1
                                val b = minOf(a + 19, episodes.size)
                                TvChip(
                                    label = "$a–$b",
                                    selected = g == safeGroup,
                                    onClick = { inlineGroup = g },
                                )
                            }
                        }
                    }
                    SeasonSelector(detail, state, account) { work ->
                        model.playSeason(detail.id, work)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(2.dp)) {
                        for (row in (start until end).chunked(10)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                row.forEach { idx ->
                                    TvButton(
                                        label = "${episodes[idx].index}",
                                        onClick = { model.playEpisode(idx) },
                                        modifier = Modifier.weight(1f),
                                        selected = idx == state.episodePosition,
                                        played = history?.hasPlayed(episodes[idx]) == true,
                                        compact = true,
                                    )
                                }
                                repeat(10 - row.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                }
            }

            RelatedWorksSection(state, model, account)
            Spacer(Modifier.height(20.dp))
        }

        TvKeyHintsBar("方向键 浏览/选集 · OK 播放 · 返回 上一页", Modifier.align(Alignment.BottomEnd))
    }

    if (chooser) TvEpisodeChooser(state, account, { chooser = false }, model::playEpisode, model::playSeason)
}

@Composable
private fun DetailMetaTag(text: String, highlight: Boolean = false) {
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (highlight) TvPalette.AccentSoft else Color(0x1AFFFFFF))
            .border(1.dp, if (highlight) TvPalette.Peach.copy(alpha = 0.35f) else TvPalette.Line, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(
            text = text,
            color = if (highlight) TvPalette.Peach else Color(0xFFECE6E8),
            fontSize = 12.5.sp,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
    }
}

/* ==================== Speed & Episode Side Sheets ==================== */

@Composable
internal fun TvSpeedDialog(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val slider = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var value by remember(speed) { mutableFloatStateOf(speed) }
    TvSideSheet("播放倍速", onDismiss, subtitle = "左右键 0.01× 精细微调，或下方一键选预设") {
        val focus = LocalFocusManager.current
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("${speedLabel(value)}　左右键微调 0.01×", color = TvPalette.Peach, fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold)
            Slider(
                value = value,
                valueRange = PlaybackSpeedRange,
                onValueChange = { next -> value = normalizedPlaybackSpeed(next) ?: value },
                onValueChangeFinished = { onSpeed(value) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tv_speed_slider")
                    .semantics { contentDescription = "播放倍速"; stateDescription = speedLabel(value) }
                    .focusRequester(slider)
                    .onFocusChanged { focused = it.isFocused }
                    .border(2.5.dp, if (focused) TvPalette.FocusRing else TvPalette.Line, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp)
                    .onPreviewKeyEvent { key ->
                        val event = key.nativeKeyEvent
                        // Slider consumes vertical keys too. Keep them available for the preset rows.
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> if (event.action == KeyEvent.ACTION_DOWN) focus.moveFocus(FocusDirection.Up)
                            KeyEvent.KEYCODE_DPAD_DOWN -> if (event.action == KeyEvent.ACTION_DOWN) focus.moveFocus(FocusDirection.Down)
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.action == KeyEvent.ACTION_UP) onDismiss()
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (event.action == KeyEvent.ACTION_DOWN) {
                                val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -PlaybackSpeedStep else PlaybackSpeedStep
                                normalizedPlaybackSpeed(value + delta)?.let { next -> value = next; onSpeed(next) }
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
            )
            for (row in tvSpeeds.chunked(2)) {
                Row(Modifier.fillMaxWidth().padding(2.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { preset ->
                        TvButton(
                            label = speedLabel(preset),
                            onClick = { onSpeed(preset); onDismiss() },
                            modifier = Modifier.weight(1f),
                            selected = value == preset,
                        )
                    }
                }
            }
        }
        // A speed saved on mobile need not correspond to any preset.
        LaunchedEffect(Unit) { slider.requestFocus() }
    }
}

@Composable
internal fun TvEpisodeChooser(
    state: HongguoUiState,
    account: AccountViewModel,
    dismiss: () -> Unit,
    select: (Int) -> Unit,
    playSeason: (String, RelatedWork) -> Unit,
) {
    val detail = state.detail ?: return
    if (detail.episodes.isEmpty()) return
    val selected = state.episodePosition
    val history = state.history.firstOrNull { it.card.id == detail.id }
    var page by rememberSaveable(detail.id) { mutableIntStateOf(selected.coerceIn(detail.episodes.indices) / 20) }
    val start = page * 20
    val end = minOf(start + 20, detail.episodes.size)
    val focus = remember { FocusRequester() }
    TvSideSheet("选集", dismiss, subtitle = "全 ${detail.episodes.size} 集 · 当前第 ${selected + 1} 集") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TvButton("上一组", { page-- }, enabled = page > 0, compact = true)
            Text(
                "${start + 1}–$end / ${detail.episodes.size}",
                Modifier.weight(1f),
                color = TvPalette.Muted,
                fontSize = 13.5.sp,
            )
            TvButton("下一组", { page++ }, enabled = end < detail.episodes.size, compact = true)
        }
        val focusIndex = if (selected in start until end) selected else start
        // Keep Up inside the episodes and seasons before moving to the page controls.
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .focusGroup()
                .padding(2.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SeasonSelector(detail, state, account) { work ->
                dismiss()
                playSeason(detail.id, work)
            }
            for (row in (start until end).chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { index ->
                        val target = if (index == focusIndex) Modifier.focusRequester(focus) else Modifier
                        TvButton(
                            label = "${detail.episodes[index].index}",
                            onClick = { dismiss(); select(index) },
                            modifier = Modifier.weight(1f).then(target).testTag("tv_episode_${index + 1}"),
                            selected = index == selected,
                            played = history?.hasPlayed(detail.episodes[index]) == true,
                            compact = true,
                        )
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        LaunchedEffect(detail.id, page) { focus.requestFocus() }
    }
}

/* ==================== TV-Native Danmaku Settings Panel ==================== */

@Composable
private fun TvDanmakuSettingsPanel(
    settings: DanmakuSettings,
    onChange: (DanmakuSettings) -> Unit,
) {
    val firstFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        withFrameNanos { }
        runCatching { firstFocus.requestFocus() }
    }

    fun stepModifier(onPrev: () -> Unit, onNext: () -> Unit): Modifier = Modifier.onPreviewKeyEvent { ev ->
        val native = ev.nativeKeyEvent
        if (native.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
        when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_LEFT -> { onPrev(); true }
            KeyEvent.KEYCODE_DPAD_RIGHT -> { onNext(); true }
            else -> false
        }
    }

    Column(
        Modifier
            .verticalScroll(rememberScrollState())
            .padding(2.dp)
            .testTag("tv_danmaku_panel"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TvSettingRow(
            title = "显示弹幕",
            subtitle = "按确认键立即开启或关闭画面弹幕",
            value = if (settings.enabled) "已开启" else "已关闭",
            activeValue = settings.enabled,
            onClick = { onChange(settings.copy(enabled = !settings.enabled)) },
            modifier = Modifier.focusRequester(firstFocus),
        )
        val opacityIndex = DanmakuPrefs.opacityIndex(settings.opacity)
        TvSettingRow(
            title = "透明度",
            subtitle = "左右键或确认键切换档位",
            value = DanmakuPrefs.opacityLabel(settings.opacity),
            onClick = {
                val next = DanmakuPrefs.OPACITY_STEPS[(opacityIndex + 1) % DanmakuPrefs.OPACITY_STEPS.size]
                onChange(settings.copy(opacity = next))
            },
            modifier = stepModifier(
                onPrev = {
                    val prev = DanmakuPrefs.OPACITY_STEPS[(opacityIndex - 1).coerceAtLeast(0)]
                    onChange(settings.copy(opacity = prev))
                },
                onNext = {
                    val next = DanmakuPrefs.OPACITY_STEPS[(opacityIndex + 1).coerceAtMost(DanmakuPrefs.OPACITY_STEPS.lastIndex)]
                    onChange(settings.copy(opacity = next))
                },
            ),
        )
        TvSettingRow(
            title = "显示区域",
            subtitle = "控制弹幕占屏幕顶部高度",
            value = DanmakuPrefs.coverageLabel(settings.coverage),
            onClick = {
                val next = (settings.coverage + 1) % DanmakuPrefs.COVERAGE_LABELS.size
                onChange(settings.copy(coverage = next))
            },
            modifier = stepModifier(
                onPrev = { onChange(settings.copy(coverage = (settings.coverage - 1).coerceAtLeast(0))) },
                onNext = { onChange(settings.copy(coverage = (settings.coverage + 1).coerceAtMost(DanmakuPrefs.COVERAGE_LABELS.lastIndex))) },
            ),
        )
        TvSettingRow(
            title = "弹幕字号",
            subtitle = "适配客厅观看距离",
            value = DanmakuPrefs.fontLabel(settings.font),
            onClick = {
                val next = (settings.font + 1) % DanmakuPrefs.FONT_LABELS.size
                onChange(settings.copy(font = next))
            },
            modifier = stepModifier(
                onPrev = { onChange(settings.copy(font = (settings.font - 1).coerceAtLeast(0))) },
                onNext = { onChange(settings.copy(font = (settings.font + 1).coerceAtMost(DanmakuPrefs.FONT_LABELS.lastIndex))) },
            ),
        )
        TvSettingRow(
            title = "滚动速度",
            subtitle = "调节弹幕横向飘屏速度",
            value = DanmakuPrefs.speedLabel(settings.speed),
            onClick = {
                val next = (settings.speed + 1) % DanmakuPrefs.SPEED_LABELS.size
                onChange(settings.copy(speed = next))
            },
            modifier = stepModifier(
                onPrev = { onChange(settings.copy(speed = (settings.speed - 1).coerceAtLeast(0))) },
                onNext = { onChange(settings.copy(speed = (settings.speed + 1).coerceAtMost(DanmakuPrefs.SPEED_LABELS.lastIndex))) },
            ),
        )
        TvSettingRow(
            title = "弹幕密度",
            subtitle = "稀疏模式扩大行距与前后间距",
            value = DanmakuPrefs.densityLabel(settings.density),
            onClick = {
                val next = (settings.density + 1) % DanmakuPrefs.DENSITY_LABELS.size
                onChange(settings.copy(density = next))
            },
            modifier = stepModifier(
                onPrev = { onChange(settings.copy(density = (settings.density - 1).coerceAtLeast(0))) },
                onNext = { onChange(settings.copy(density = (settings.density + 1).coerceAtMost(DanmakuPrefs.DENSITY_LABELS.lastIndex))) },
            ),
        )
        TvSettingRow(
            title = "文字效果",
            subtitle = "切换描边或阴影提升清晰度",
            value = DanmakuPrefs.effectLabel(settings.effect),
            onClick = {
                val next = (settings.effect + 1) % DanmakuPrefs.EFFECT_LABELS.size
                onChange(settings.copy(effect = next))
            },
            modifier = stepModifier(
                onPrev = { onChange(settings.copy(effect = (settings.effect - 1).coerceAtLeast(0))) },
                onNext = { onChange(settings.copy(effect = (settings.effect + 1).coerceAtMost(DanmakuPrefs.EFFECT_LABELS.lastIndex))) },
            ),
        )
        Spacer(Modifier.height(4.dp))
        TvButton(
            label = "恢复默认弹幕样式",
            onClick = { onChange(DanmakuSettings(enabled = settings.enabled, blockedWords = settings.blockedWords)) },
            modifier = Modifier.fillMaxWidth(),
            icon = AppIcons.Refresh,
            compact = true,
        )
    }
}

/* ==================== Full-Screen TV Player with Live HUD & Focusable SeekBar ==================== */

@Composable
private fun WatchPlayer(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val detail = state.detail ?: return
    val episode = detail.episodes.getOrNull(state.episodePosition) ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) model.onPlayerForeground(true)
            if (event == Lifecycle.Event.ON_STOP) model.onPlayerForeground(false)
        }
        lifecycle.addObserver(listener)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.onPlayerForeground(true)
        onDispose { lifecycle.removeObserver(listener); model.onPlayerForeground(false) }
    }
    val playback = rememberVideoPlayback(
        video = state.video,
        initialPositionMs = state.resumePositionMs,
        initialPlayWhenReady = state.resumePlayWhenReady,
        model = model,
        playbackSpeed = state.playbackSpeed,
        queuedNextVideo = state.queuedNextVideo,
        autoPlayNext = state.autoPlayNext,
    )
    val loadingAllowed = rememberEpisodeLoadingAllowed(
        episodeId = episode.id,
        firstFrameRendered = state.firstFrameRendered && state.video?.episodeId == episode.id,
        playbackFailed = state.playbackError != null,
        pageSettled = true,
    )

    var chrome by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf("") }
    var activity by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    var centerHud by remember { mutableStateOf<String?>(null) }
    var centerHudToken by remember { mutableIntStateOf(0) }
    var seekHudLabel by remember { mutableStateOf<String?>(null) }
    var seekHudToken by remember { mutableIntStateOf(0) }
    var clockText by remember { mutableStateOf("") }

    val picture = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    var lastAction by remember { mutableStateOf("play") }

    fun focusedAction(name: String) = if (lastAction == name) Modifier.focusRequester(actionFocus) else Modifier
    fun openPanel(name: String) { lastAction = name; panel = name }

    fun flashCenterHud(label: String) {
        centerHud = label
        centerHudToken++
    }

    fun flashSeekHud(label: String) {
        seekHudLabel = label
        seekHudToken++
    }

    fun toggle() {
        val player = playback.player ?: return
        if (playback.ended) {
            player.seekTo(0)
            player.play()
            flashCenterHud("▶ 重新播放")
        } else if (player.playWhenReady) {
            player.pause()
            chrome = true
            lastAction = "play"
            flashCenterHud("⏸ 已暂停")
        } else {
            player.play()
            flashCenterHud("▶ 继续播放")
        }
    }

    fun seek(deltaMs: Long, showHud: Boolean = true) {
        val player = playback.player ?: return
        val upper = playback.durationMs.takeIf { it > 0 } ?: return
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, upper))
        if (showHud) {
            val sec = deltaMs / 1000L
            flashSeekHud(if (sec > 0) "快进 +$sec 秒" else "快退 $sec 秒")
        }
    }

    // Shared by the on-screen 上一集/下一集 buttons and every remote key that switches episodes.
    fun switchEpisode(forward: Boolean) {
        if (forward) model.nextEpisode() else model.previousEpisode()
        val target = detail.episodes.getOrNull(
            if (forward) state.episodePosition + 1 else state.episodePosition - 1,
        )
        val number = target?.index ?: (episode.index + if (forward) 1 else -1)
        flashCenterHud(if (forward) "⏭ 切换第 $number 集" else "⏮ 切换第 $number 集")
    }

    fun playNextEpisode() {
        if (tvNextEpisodePosition(state.episodePosition, detail.episodes.size) != null) {
            switchEpisode(forward = true)
        } else {
            flashCenterHud("已是最后一集")
        }
    }

    fun playPreviousEpisode() {
        if (tvPreviousEpisodePosition(state.episodePosition, detail.episodes.size) != null) {
            switchEpisode(forward = false)
        } else {
            flashCenterHud("已是第 1 集")
        }
    }

    // Menu key toggles immersive full-screen playback (chrome hidden) both ways.
    fun toggleFullscreen() {
        if (chrome) {
            chrome = false
        } else {
            lastAction = "play"
            chrome = true
        }
    }

    // Wall-clock display in top-right when player chrome is visible
    LaunchedEffect(chrome) {
        if (!chrome) return@LaunchedEffect
        val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        while (true) {
            clockText = fmt.format(Date())
            delay(15_000L)
        }
    }
    LaunchedEffect(centerHudToken) {
        if (centerHud != null) {
            delay(1_150L)
            centerHud = null
        }
    }
    LaunchedEffect(seekHudToken) {
        if (seekHudLabel != null) {
            delay(2_200L)
            seekHudLabel = null
        }
    }
    LaunchedEffect(chrome, panel, state.playbackError) {
        if (panel.isEmpty()) {
            withFrameNanos { }
            runCatching { (if (chrome) actionFocus else picture).requestFocus() }
        }
    }
    LaunchedEffect(chrome, panel, activity, playback.isPlaying, touching) {
        if (chrome && panel.isEmpty() && playback.isPlaying && !touching) {
            delay(5_500L)
            chrome = false
        }
    }
    LaunchedEffect(state.playbackError, playback.ended) {
        if (state.playbackError != null || playback.ended) {
            lastAction = "play"
            chrome = true
        }
    }

    BackHandler {
        when {
            panel.isNotEmpty() -> panel = ""
            chrome && state.playbackError == null -> chrome = false
            else -> model.closePlayer()
        }
    }

    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            // Observe without consuming. A long press or slider drag keeps the controls
            // visible, and even a tap completed within one frame restarts the timer.
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touching = true
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                        } while (event.changes.any { it.pressed })
                    } finally {
                        touching = false
                        activity++
                    }
                }
            }
            .onPreviewKeyEvent { key ->
                val event = key.nativeKeyEvent
                if (panel.isNotEmpty()) return@onPreviewKeyEvent false
                val command = event.keyCode
                val transport = command in listOf(
                    KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY,
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                    KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_CHANNEL_DOWN,
                )
                // The menu key toggles full screen <-> controls in both states.
                val menuKey = command == KeyEvent.KEYCODE_MENU
                // Immersive (full-screen) playback only: directional pad drives seeking and episode switching.
                // With chrome visible (non-full-screen) DPAD keys fall through to focus navigation.
                val pictureKeys = !chrome && command in listOf(
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
                    KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
                )
                if (event.action == KeyEvent.ACTION_DOWN) activity++
                if (!transport && !menuKey && !pictureKeys) return@onPreviewKeyEvent false
                if (event.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent true
                when (command) {
                    KeyEvent.KEYCODE_MENU -> if (event.repeatCount == 0) toggleFullscreen()
                    KeyEvent.KEYCODE_DPAD_LEFT -> seek(if (event.repeatCount >= 4) -20_000L else -10_000L)
                    KeyEvent.KEYCODE_DPAD_RIGHT -> seek(if (event.repeatCount >= 4) 20_000L else 10_000L)
                    KeyEvent.KEYCODE_DPAD_UP -> if (event.repeatCount == 0) playPreviousEpisode()
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (event.repeatCount == 0) playNextEpisode()
                    KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_CHANNEL_UP -> if (event.repeatCount == 0) playNextEpisode()
                    KeyEvent.KEYCODE_MEDIA_PREVIOUS, KeyEvent.KEYCODE_CHANNEL_DOWN -> if (event.repeatCount == 0) playPreviousEpisode()
                    KeyEvent.KEYCODE_MEDIA_PAUSE -> {
                        playback.player?.pause()
                        chrome = true
                        flashCenterHud("⏸ 已暂停")
                    }
                    KeyEvent.KEYCODE_MEDIA_PLAY -> {
                        playback.player?.play()
                        flashCenterHud("▶ 继续播放")
                    }
                    else -> if (event.repeatCount == 0) toggle()
                }
                true
            }
            .testTag("tv_player"),
    ) {
        // Optional subtle ambient cover glow for 9:16 portrait dramas on 16:9 TVs
        if (state.portraitVideoBackdrop) {
            TvAmbientBackdrop(detail.cover, alpha = 0.34f)
        }

        VideoSurface(playback, Modifier.fillMaxSize(), keepContentOnReset = true)

        if (state.danmaku.enabled && state.firstFrameRendered && playback.durationMs > 0 && playback.player != null) {
            val band = maxHeight * DanmakuPrefs.coverageFraction(state.danmaku.coverage)
            DanmakuOverlay(
                detail.id, episode.id, playback.durationMs, playback.player, state.danmaku,
                bandHeightPx = with(LocalDensity.current) { band.toPx() },
                modifier = Modifier.fillMaxWidth().height(band),
            )
        }

        // Above PlayerView (whose native controller is disabled), below every control.
        // A picture tap only shows/hides controls, never activates the button underneath.
        Box(
            Modifier.fillMaxSize()
                .then(if (!chrome) Modifier.focusRequester(picture).focusable() else Modifier)
                .pointerInput(state.playbackError) {
                    detectTapGestures {
                        if (!chrome) lastAction = "play"
                        chrome = !chrome || state.playbackError != null
                    }
                }
                .testTag("tv_player_picture"),
        )

        if (loadingAllowed && (state.preparing || (playback.isBuffering && playback.playWhenReady))) {
            CircularProgressIndicator(Modifier.align(Alignment.Center), color = TvPalette.Peach)
        }

        state.playerNotice?.let { notice ->
            Text(
                notice,
                Modifier
                    .align(Alignment.Center)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xE01B1820))
                    .border(1.dp, TvPalette.Line, RoundedCornerShape(14.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                color = Color.White,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        // Center transient Play/Pause/Episode HUD
        AnimatedVisibility(
            visible = centerHud != null,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.Center),
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xD8151319))
                    .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Text(centerHud.orEmpty(), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }

        // Floating Quick-Seek HUD when chrome is hidden and user presses Left/Right
        AnimatedVisibility(
            visible = !chrome && seekHudLabel != null && playback.durationMs > 0,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = 48.dp, vertical = 30.dp),
        ) {
            val ratio = (playback.positionMs / playback.durationMs.toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(0xDC141218))
                    .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(14.dp))
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(seekHudLabel.orEmpty(), color = TvPalette.Peach, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "${libraryPositionLabel(playback.positionMs)} / ${libraryPositionLabel(playback.durationMs)}",
                        color = Color.White,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(ratio)
                            .clip(CircleShape)
                            .background(TvPalette.Accent),
                    )
                }
            }
        }

        // Top & Bottom Control Chrome
        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.86f), Color.Black.copy(alpha = 0.35f), Color.Transparent)),
                    )
                    .padding(horizontal = 36.dp, vertical = 20.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (LocalInputModeManager.current.inputMode == InputMode.Touch) {
                    Icon(
                        AppIcons.ArrowBack,
                        contentDescription = "返回详情",
                        tint = Color.White,
                        modifier = Modifier.size(48.dp).clip(CircleShape)
                            .clickable(role = Role.Button, onClick = model::closePlayer)
                            .padding(12.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        detail.title,
                        color = Color.White,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        "第 ${episode.index} 集 / 全 ${detail.episodes.size} 集 · ${qualityLabel(state.playbackQuality)} · ${speedLabel(state.playbackSpeed)}",
                        color = TvPalette.Muted,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (clockText.isNotBlank()) {
                    Text(
                        clockText,
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = chrome,
            enter = fadeIn() + slideInVertically { it / 3 },
            exit = fadeOut() + slideOutVertically { it / 3 },
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f), Color.Black.copy(alpha = 0.94f))),
                    )
                    .padding(start = 36.dp, end = 36.dp, top = 26.dp, bottom = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val statusText = state.playbackError
                    ?: if (state.preparing) state.preparationStage else null
                if (!statusText.isNullOrBlank()) {
                    Text(
                        statusText,
                        color = if (state.playbackError != null) TvPalette.DangerInk else TvPalette.Peach,
                        fontSize = 13.5.sp,
                        maxLines = 2,
                    )
                }

                // A seek gesture belongs to one request, even if auto-next fires mid-drag.
                val video = state.video?.takeIf { it.episodeId == episode.id }
                key(video?.requestId) {
                    TvPlayerSeekBar(
                        positionMs = playback.positionMs,
                        durationMs = playback.durationMs,
                        bufferedMs = playback.bufferedPositionMs,
                        enabled = video != null && playback.player != null && state.playbackError == null,
                        onSeekTo = { target ->
                            if (video != null && playback.matchesRequest(video.requestId)) {
                                playback.player?.seekTo(target)
                                model.savePosition(video.episodeId, target, video.requestId, playback.durationMs)
                            }
                        },
                        onSeekDelta = { delta -> seek(delta, showHud = false) },
                        onToggle = ::toggle,
                    )
                }

                // Layer 2: Balanced 8-button icon control bar (overflow-safe)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(vertical = 3.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        val playLabel = when {
                            state.preparing -> "取消加载"
                            state.playbackError != null -> "重试"
                            playback.ended -> "重播"
                            playback.player != null && playback.playWhenReady -> "暂停"
                            else -> "播放"
                        }
                        val playIcon = when {
                            state.preparing -> AppIcons.Close
                            playback.player != null && playback.playWhenReady && !playback.ended -> AppIcons.Pause
                            else -> AppIcons.PlayFilled
                        }
                        TvButton(
                            label = playLabel,
                            onClick = {
                                when {
                                    state.preparing -> model.cancelPreparation()
                                    state.playbackError != null || playback.player == null -> model.retryPlayback()
                                    else -> toggle()
                                }
                            },
                            modifier = focusedAction("play").testTag("tv_player_play"),
                            primary = true,
                            icon = playIcon,
                            compact = true,
                        )
                        TvButton(
                            label = "上一集",
                            onClick = { playPreviousEpisode() },
                            enabled = state.episodePosition > 0,
                            icon = AppIcons.ChevronLeft,
                            compact = true,
                        )
                        TvButton(
                            label = "下一集",
                            onClick = { playNextEpisode() },
                            enabled = state.episodePosition < detail.episodes.lastIndex,
                            icon = AppIcons.SkipNext,
                            compact = true,
                        )
                        TvButton(
                            label = "选集",
                            onClick = { openPanel("选集") },
                            modifier = focusedAction("选集").testTag("tv_player_episodes"),
                            icon = AppIcons.FormatListBulleted,
                            compact = true,
                        )
                    }

                    Spacer(Modifier.width(18.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TvButton(
                            label = speedLabel(state.playbackSpeed),
                            onClick = { openPanel("倍速") },
                            modifier = focusedAction("倍速"),
                            compact = true,
                        )
                        TvButton(
                            label = qualityLabel(state.playbackQuality),
                            onClick = { openPanel("画质") },
                            modifier = focusedAction("画质"),
                            compact = true,
                        )
                        TvButton(
                            label = "弹幕",
                            onClick = { openPanel("弹幕") },
                            modifier = focusedAction("弹幕"),
                            selected = state.danmaku.enabled,
                            icon = AppIcons.Subtitles,
                            compact = true,
                        )
                        val favorited = state.selectedCard?.let { card ->
                            state.chaseFavorites.any { it.entry.card.id == card.id }
                        } == true
                        TvButton(
                            label = if (favorited) "已收藏" else "收藏",
                            onClick = { state.selectedCard?.let(model::toggleFavorite) },
                            modifier = focusedAction("收藏"),
                            selected = favorited,
                            icon = if (favorited) AppIcons.StarFilled else AppIcons.Star,
                            compact = true,
                        )
                    }
                }
            }
        }
    }

    when (panel) {
        "选集" -> TvEpisodeChooser(state, account, { panel = "" }, model::playEpisode, model::playSeason)
        "画质" -> TvSideSheet("画质选择", { panel = "" }, subtitle = "切换后保持当前播放进度") {
            Column(
                Modifier.verticalScroll(rememberScrollState()).padding(2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tvQualities.forEach { quality ->
                    val current = state.playbackQuality == quality
                    TvSettingRow(
                        title = qualityLabel(quality),
                        value = if (current) "当前" else "切换",
                        activeValue = current,
                        onClick = {
                            val player = playback.player.takeIf { state.video != null }
                            val ended = player?.playbackState == Player.STATE_ENDED
                            val positionMs = when {
                                player == null -> -1L
                                ended -> 0L
                                else -> player.currentPosition
                            }
                            val playWhenReady = when {
                                player == null -> state.resumePlayWhenReady
                                ended -> true
                                else -> player.playWhenReady
                            }
                            model.setPlaybackQuality(quality, positionMs, playWhenReady)
                            panel = ""
                        },
                        modifier = if (current) Modifier.focusRequester(panelFocus) else Modifier,
                    )
                }
            }
            LaunchedEffect(Unit) { runCatching { panelFocus.requestFocus() } }
        }
        "倍速" -> TvSpeedDialog(state.playbackSpeed, model::setPlaybackSpeed) { panel = "" }
        "弹幕" -> TvSideSheet("弹幕设置", { panel = "" }, subtitle = "方向键即时调整，无需退出播放") {
            TvDanmakuSettingsPanel(state.danmaku, model::setDanmaku)
        }
    }
}

@Composable
private fun TvPlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    enabled: Boolean,
    onSeekTo: (Long) -> Unit,
    onSeekDelta: (Long) -> Unit,
    onToggle: () -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val canSeek = enabled && durationMs > 0
    var preview by remember(canSeek) { mutableStateOf<Float?>(null) }
    val shownMs = preview?.let { (durationMs * it).toLong() } ?: positionMs
    val shape = RoundedCornerShape(999.dp)

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            libraryPositionLabel(shownMs),
            color = if (focused) TvPalette.Peach else Color.White,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
        )
        PlayerSeekBar(
            value = preview ?: if (canSeek) positionMs / durationMs.toFloat() else 0f,
            bufferedFraction = if (canSeek) bufferedMs / durationMs.toFloat() else 0f,
            enabled = canSeek,
            onValueChange = { preview = it },
            onValueChangeFinished = {
                preview?.let { onSeekTo((durationMs * it).toLong().coerceIn(0, durationMs)) }
                preview = null
            },
            modifier = Modifier
                .weight(1f)
                .height(44.dp)
                .clip(shape)
                .background(if (focused) Color(0x28FFFFFF) else Color.Transparent)
                .border(if (focused) 2.dp else 0.dp, if (focused) TvPalette.FocusRing else Color.Transparent, shape)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { key ->
                    val ev = key.nativeKeyEvent
                    // Intercept both halves of the key press before the slider's key handler.
                    val down = ev.action == KeyEvent.ACTION_DOWN
                    when (ev.keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> if (down) onSeekDelta(if (ev.repeatCount >= 4) -20_000L else -10_000L)
                        KeyEvent.KEYCODE_DPAD_RIGHT -> if (down) onSeekDelta(if (ev.repeatCount >= 4) 20_000L else 10_000L)
                        KeyEvent.KEYCODE_DPAD_UP -> if (down) focusManager.moveFocus(FocusDirection.Up)
                        KeyEvent.KEYCODE_DPAD_DOWN -> if (down) focusManager.moveFocus(FocusDirection.Down)
                        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (down && ev.repeatCount == 0) onToggle()
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                .semantics { contentDescription = "播放进度" }
                .testTag("tv_player_seekbar"),
        )
        Text(
            libraryPositionLabel(durationMs),
            color = TvPalette.Muted,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Medium,
        )
        if (focused) {
            Text("←/→ 拖动", color = TvPalette.Peach, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
    }
}
