// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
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
import java.util.Locale

internal enum class PlayerMoreSubview {
    MAIN,
    TIMER,
    TIMER_CUSTOM,
    DANMAKU,
}

private val MoreSheetAccent = Color(0xFFF08058)
private val MoreSheetAccentDeep = Color(0xFFD4522F)
private val MoreSheetCardBg = Color.White.copy(alpha = 0.055f)
private val MoreSheetBorder = Color.White.copy(alpha = 0.08f)
private val MoreSheetTrackBg = Color.Black.copy(alpha = 0.34f)
internal val MoreQualityOrder = listOf("", "1080p", "720p", "480p")

private fun moreQualityHint(quality: String): String = when (quality.lowercase(Locale.ROOT)) {
    "1080p" -> "超清画质 · 细节更锐利"
    "720p" -> "高清均衡 · 兼顾流量"
    "480p" -> "标清省流 · 弱网更稳"
    else -> "智能匹配当前网络"
}

private fun moreQualityShortLabel(quality: String): String =
    if (quality.isEmpty()) "自动" else quality.uppercase(Locale.ROOT)

@Composable
internal fun PlayerMoreContent(
    state: HongguoUiState,
    onPreviewSpeed: (Float?) -> Unit,
    pipSupported: Boolean,
    portraitImmersive: Boolean = false,
    isPortrait: Boolean = true,
    subview: PlayerMoreSubview,
    onSubviewChange: (PlayerMoreSubview) -> Unit,
    onSelectAspectMode: (mode: PlayerAspectMode, landscape: Boolean) -> Unit,
    onSelectQuality: (String) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleBackgroundPlayback: () -> Unit,
    onToggleAutoPlayNext: () -> Unit,
    onEnterPiP: () -> Unit,
    onCleanScreen: () -> Unit,
    onSleepTimerOff: () -> Unit,
    onSleepTimerEndOfEpisode: () -> Unit,
    onSleepTimerPreset: (Int) -> Unit,
    onSleepTimerCustomDuration: (Int, Int) -> Unit,
    onSleepTimerCustomClock: (Int, Int) -> Unit,
    onSleepTimerFinishEpisodeChange: (Boolean) -> Unit,
    onChangeDanmaku: (com.hongguo.android.danmaku.DanmakuSettings) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    downloadedCount: Int = 0,
    onOpenDownload: (() -> Unit)? = null,
    onCast: (() -> Unit)? = null,
    onOpenSystemPlayer: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .testTag("player_more_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when (subview) {
            PlayerMoreSubview.MAIN -> MoreMainView(
                state = state,
                onPreviewSpeed = onPreviewSpeed,
                pipSupported = pipSupported,
                portraitImmersive = portraitImmersive,
                isPortrait = isPortrait,
                onOpenTimer = { onSubviewChange(PlayerMoreSubview.TIMER) },
                onOpenDanmaku = { onSubviewChange(PlayerMoreSubview.DANMAKU) },
                onSelectAspectMode = onSelectAspectMode,
                onSelectQuality = onSelectQuality,
                onSelectSpeed = onSelectSpeed,
                onToggleBackgroundPlayback = onToggleBackgroundPlayback,
                onToggleAutoPlayNext = onToggleAutoPlayNext,
                onEnterPiP = onEnterPiP,
                onCleanScreen = onCleanScreen,
                downloadedCount = downloadedCount,
                onOpenDownload = onOpenDownload,
                onOpenSystemPlayer = onOpenSystemPlayer,
                onCast = onCast,
                onDismiss = onDismiss,
            )
            PlayerMoreSubview.TIMER -> MoreTimerView(
                sleepTimer = state.sleepTimer,
                onBack = { onSubviewChange(PlayerMoreSubview.MAIN) },
                onOff = onSleepTimerOff,
                onEndOfEpisode = onSleepTimerEndOfEpisode,
                onPreset = onSleepTimerPreset,
                onOpenCustom = { onSubviewChange(PlayerMoreSubview.TIMER_CUSTOM) },
                onFinishEpisodeChange = onSleepTimerFinishEpisodeChange,
            )
            PlayerMoreSubview.TIMER_CUSTOM -> MoreTimerCustomView(
                onBack = { onSubviewChange(PlayerMoreSubview.TIMER) },
                onApplyDuration = { h, m ->
                    onSleepTimerCustomDuration(h, m)
                    onSubviewChange(PlayerMoreSubview.TIMER)
                },
                onApplyClock = { h, m ->
                    onSleepTimerCustomClock(h, m)
                    onSubviewChange(PlayerMoreSubview.TIMER)
                },
            )
            PlayerMoreSubview.DANMAKU -> MoreDanmakuView(
                settings = state.danmaku,
                onBack = { onSubviewChange(PlayerMoreSubview.MAIN) },
                onChange = onChangeDanmaku,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun MoreMainView(
    state: HongguoUiState,
    onPreviewSpeed: (Float?) -> Unit,
    pipSupported: Boolean,
    portraitImmersive: Boolean,
    isPortrait: Boolean,
    onOpenTimer: () -> Unit,
    onOpenDanmaku: () -> Unit,
    onSelectAspectMode: (mode: PlayerAspectMode, landscape: Boolean) -> Unit,
    onSelectQuality: (String) -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleBackgroundPlayback: () -> Unit,
    onToggleAutoPlayNext: () -> Unit,
    onEnterPiP: () -> Unit,
    onCleanScreen: () -> Unit,
    downloadedCount: Int,
    onOpenDownload: (() -> Unit)?,
    onOpenSystemPlayer: (() -> Unit)?,
    onCast: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    val summary = buildString {
        append(if (state.offlinePlayback) "离线播放" else moreQualityShortLabel(state.playbackQuality))
        append(" · ")
        append(playbackSpeedLabel(state.effectivePlaybackSpeed))
        if (state.sleepTimer.isActive) append(" · 定时")
    }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("更多设置", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Box(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = 0.08f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            ) {
                Text(summary, color = Color.White.copy(alpha = 0.68f), fontSize = 11.sp, maxLines = 1)
            }
        }
        Box(
            Modifier
                .size(28.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f))
                .clickable(onClickLabel = "关闭更多设置", onClick = onDismiss),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.Close, contentDescription = "关闭", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.size(16.dp))
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val timer: @Composable RowScope.() -> Unit = {
            MoreActionTile(
                icon = AppIcons.Bedtime,
                label = state.sleepTimer.badgeText ?: "定时关闭",
                active = state.sleepTimer.isActive,
                tag = "player_more_sleep_timer",
                modifier = Modifier.weight(1f),
                onClick = onOpenTimer,
            )
        }
        val playback: @Composable RowScope.() -> Unit = {
            MoreActionTile(
                icon = AppIcons.Headphones,
                label = if (state.backgroundPlayback) "后台已开" else "后台播放",
                active = state.backgroundPlayback,
                tag = "player_more_background_playback",
                modifier = Modifier.weight(1f),
                onClick = onToggleBackgroundPlayback,
            )
            MoreActionTile(
                icon = AppIcons.PictureInPicture,
                label = "小窗播放",
                active = false,
                enabled = pipSupported,
                tag = "player_more_pip",
                modifier = Modifier.weight(1f),
                onClick = { onDismiss(); onEnterPiP() },
            )
        }
        val danmaku: @Composable RowScope.() -> Unit = {
            MoreActionTile(
                icon = AppIcons.Subtitles,
                label = "弹幕设置",
                active = false,
                showDot = state.danmaku.enabled,
                tag = "player_more_danmaku_settings",
                modifier = Modifier.weight(1f),
                onClick = onOpenDanmaku,
            )
        }
        val immersive: @Composable RowScope.() -> Unit = {
            MoreActionTile(
                icon = AppIcons.OpenInFull,
                label = if (isPortrait) (if (portraitImmersive) "退出沉浸" else "竖屏沉浸") else "清屏播放",
                active = isPortrait && portraitImmersive,
                tag = "player_more_clean_screen",
                modifier = Modifier.weight(1f),
                onClick = { onDismiss(); onCleanScreen() },
            )
        }
        val autoNext: @Composable RowScope.() -> Unit = {
            MoreActionTile(
                icon = AppIcons.Repeat,
                label = if (state.autoPlayNext) "自动连播" else "连播已关",
                active = state.autoPlayNext,
                tag = "player_more_auto_next",
                modifier = Modifier.weight(1f),
                onClick = onToggleAutoPlayNext,
            )
        }

        if (isPortrait) {
            // 投屏支持本地剧集。离线时，沉浸入口补上弹幕设置的位置。
            MoreActionRow {
                if (onCast != null) MoreActionTile(
                    icon = CastIcon,
                    iconSize = 14.dp,
                    label = "电视投屏",
                    active = false,
                    tag = "player_cast",
                    modifier = Modifier.weight(1f).semantics { contentDescription = "电视投屏" },
                    onClick = onCast,
                )
                if (state.offlinePlayback) immersive() else danmaku()
                timer()
            }
            if (!state.offlinePlayback) MoreQualityCard(state.playbackQuality, onSelectQuality)
            MoreActionRow {
                playback()
                autoNext()
            }
            if (!state.offlinePlayback) MoreActionRow {
                immersive()
                if (onOpenDownload != null) MoreActionTile(
                    icon = AppIcons.Download,
                    label = if (downloadedCount > 0) "离线缓存剧集 · 已缓存 $downloadedCount 集" else "离线缓存剧集",
                    active = false,
                    tag = "player_more_download",
                    modifier = Modifier.weight(2f),
                    onClick = { onDismiss(); onOpenDownload() },
                )
            }
        } else {
            MoreActionRow {
                timer()
                playback()
            }
            MoreActionRow {
                danmaku()
                immersive()
                autoNext()
            }
        }
        if (!isPortrait && onOpenDownload != null && !state.offlinePlayback) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MoreSheetCardBg)
                    .border(1.dp, MoreSheetBorder, RoundedCornerShape(12.dp))
                    .testTag("player_more_download")
                    .clickable(role = Role.Button) {
                        onDismiss()
                        onOpenDownload()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(AppIcons.Download, contentDescription = null, tint = MoreSheetAccent, modifier = Modifier.size(18.dp))
                    Text("离线缓存剧集", color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (downloadedCount > 0) "已缓存 $downloadedCount 集" else "选择剧集下载",
                        color = if (downloadedCount > 0) MoreSheetAccent else Color.White.copy(alpha = 0.55f),
                        fontSize = 11.sp,
                    )
                    Icon(AppIcons.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(16.dp))
                }
            }
        }
    }

    if (onOpenSystemPlayer != null) {
        Row(
            Modifier.fillMaxWidth().testTag("player_more_system_player")
                .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.08f))
                .clickable(role = Role.Button) { onDismiss(); onOpenSystemPlayer() }
                .padding(horizontal = 12.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(AppIcons.PlayFilled, null, Modifier.size(18.dp), tint = MoreSheetAccent)
            Text("系统播放器", Modifier.weight(1f), color = Color.White, fontSize = 13.sp)
            Text("仅本集 · 切到后台暂停", color = Color.White.copy(alpha = 0.65f), fontSize = 11.sp)
            Icon(AppIcons.ChevronRight, null, Modifier.size(16.dp), tint = Color.White.copy(alpha = 0.55f))
        }
    }

    val aspectMode = state.playerAspectMode(landscape = !isPortrait)
    MoreSegmentCard(if (isPortrait) "竖屏画面比例" else "横屏画面比例", aspectMode.hint) {
        PlayerAspectMode.entries.forEach { mode ->
            MoreSegmentItem(
                text = mode.label,
                selected = aspectMode == mode,
                tag = "player_aspect_${mode.key}",
                modifier = Modifier.weight(1f),
                onClick = { onSelectAspectMode(mode, !isPortrait) },
            )
        }
    }

    if (!isPortrait && !state.offlinePlayback) MoreQualityCard(state.playbackQuality, onSelectQuality)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MoreSheetCardBg)
            .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        PlaybackSpeedControls(
            speed = state.effectivePlaybackSpeed,
            tag = "player_more_speed",
            onSelect = onSelectSpeed,
            onPreview = onPreviewSpeed,
        )
        Text("长按画面临时 ${playbackSpeedLabel(state.holdPlaybackSpeed)}", color = Color.White.copy(alpha = .6f),
            fontSize = 11.sp)
    }
}

@Composable
private fun MoreQualityCard(currentQuality: String, onSelectQuality: (String) -> Unit) {
    MoreSegmentCard("清晰度", moreQualityHint(currentQuality)) {
        MoreQualityOrder.forEach { quality ->
            val selected = currentQuality == quality
            MoreSegmentItem(
                text = moreQualityShortLabel(quality),
                selected = selected,
                tag = "player_more_quality_${quality.ifEmpty { "auto" }}",
                modifier = Modifier.weight(1f),
                onClick = { onSelectQuality(quality) },
            )
        }
    }
}

@Composable
private fun MoreSegmentCard(title: String, hint: String, options: @Composable RowScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MoreSheetCardBg)
            .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Color.White.copy(alpha = 0.92f), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(hint, modifier = Modifier.weight(1f).padding(start = 8.dp), textAlign = TextAlign.End,
                color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        }
        Row(Modifier.fillMaxWidth().moreSegmentTrack(), horizontalArrangement = Arrangement.spacedBy(4.dp), content = options)
    }
}

@Composable
private fun MoreActionRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
private fun MoreActionTile(
    icon: ImageVector,
    label: String,
    active: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    iconSize: Dp = 16.dp,
    enabled: Boolean = true,
    showDot: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = if (active) MoreSheetAccent.copy(alpha = 0.20f) else Color.White.copy(alpha = 0.06f)
    val border = if (active) MoreSheetAccent.copy(alpha = 0.42f) else MoreSheetBorder
    val fg = when {
        !enabled -> Color.White.copy(alpha = 0.35f)
        active -> MoreSheetAccent
        else -> Color.White.copy(alpha = 0.88f)
    }
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(12.dp))
            .testTag(tag)
            .clickable(enabled = enabled, role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(iconSize))
            Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (showDot) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 5.dp, end = 5.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(MoreSheetAccent)
            )
        }
    }
}

private fun Modifier.moreSegmentTrack() = this
    .selectableGroup()
    .clip(RoundedCornerShape(12.dp))
    .background(MoreSheetTrackBg)
    .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
    .padding(4.dp)

@Composable
private fun MoreSegmentItem(
    text: String,
    selected: Boolean,
    tag: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .heightIn(min = 32.dp)
            .clip(shape)
            .then(
                if (selected) Modifier.background(Brush.linearGradient(listOf(MoreSheetAccent, MoreSheetAccentDeep)))
                else Modifier
            )
            .testTag(tag)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.72f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            textAlign = TextAlign.Center,
            maxLines = 2,
        )
    }
}

@Composable
private fun MoreTimerView(
    sleepTimer: SleepTimerUiState,
    onBack: () -> Unit,
    onOff: () -> Unit,
    onEndOfEpisode: () -> Unit,
    onPreset: (Int) -> Unit,
    onOpenCustom: () -> Unit,
    onFinishEpisodeChange: (Boolean) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.ChevronLeft, contentDescription = "返回", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(20.dp))
            Text("返回", color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp)
        }
        Text("定时关闭", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            sleepTimer.detailedStatusText,
            color = if (sleepTimer.isActive) MoreSheetAccent else Color.White.copy(alpha = 0.48f),
            fontSize = 11.sp,
            fontWeight = if (sleepTimer.isActive) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MoreSheetCardBg)
            .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
    ) {
        TimerOptionRow("不开启", "持续播放，不自动暂停", sleepTimer.mode == SleepTimerMode.Off, onOff)
        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
        TimerOptionRow("播完本集关闭", "当前集播放结束后自动暂停", sleepTimer.mode == SleepTimerMode.EndOfEpisode, onEndOfEpisode)
        SleepTimerRules.PRESET_MINUTES.forEach { mins ->
            HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
            val desc = when (mins) {
                15 -> "适合午休或睡前小听一会"
                30 -> "睡前推荐时长"
                else -> "完整连播约 20～30 集"
            }
            TimerOptionRow("$mins 分钟", desc, sleepTimer.activePresetMinutes == mins) { onPreset(mins) }
        }
        HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
        val customActive = sleepTimer.customLabel != null
        Row(
            Modifier
                .fillMaxWidth()
                .testTag("player_sleep_timer_custom")
                .clickable(onClick = onOpenCustom)
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "自定义关闭时间",
                    color = if (customActive) MoreSheetAccent else Color.White.copy(alpha = 0.92f),
                    fontSize = 13.sp,
                    fontWeight = if (customActive) FontWeight.SemiBold else FontWeight.Medium,
                )
                Text(
                    if (customActive) "已设定：${sleepTimer.customLabel}（剩余 ${SleepTimerRules.formatCountdown(sleepTimer.remainingSeconds)}）"
                    else "自由选择倒计时长或指定时刻",
                    color = if (customActive) MoreSheetAccent.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.48f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (customActive) sleepTimer.customLabel.orEmpty() else "去设置",
                    color = if (customActive) MoreSheetAccent else Color.White.copy(alpha = 0.48f),
                    fontSize = 11.sp,
                )
                Icon(
                    AppIcons.ChevronRight,
                    contentDescription = null,
                    tint = if (customActive) MoreSheetAccent else Color.White.copy(alpha = 0.48f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }

    // Finish current episode after countdown switch card
    val isEndOfEp = sleepTimer.mode == SleepTimerMode.EndOfEpisode
    Row(
        Modifier
            .fillMaxWidth()
            .alpha(if (isEndOfEp) 0.45f else 1f)
            .clip(RoundedCornerShape(16.dp))
            .background(MoreSheetCardBg)
            .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("计时结束播完当前集再关闭", color = Color.White.copy(alpha = 0.92f), fontSize = 13.sp, fontWeight = FontWeight.Medium)
            Text(
                when {
                    isEndOfEp -> "当前已选「播完本集关闭」，无需叠加"
                    sleepTimer.finishCurrentEpisodeAfterCountdown -> "倒计时归零后，等该集播完再自动暂停"
                    else -> "倒计时归零后立即暂停播放"
                },
                color = Color.White.copy(alpha = 0.50f),
                fontSize = 11.sp,
            )
        }
        Switch(
            checked = sleepTimer.finishCurrentEpisodeAfterCountdown,
            onCheckedChange = onFinishEpisodeChange,
            modifier = Modifier.scale(0.85f).testTag("player_sleep_timer_finish_episode"),
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MoreSheetAccent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.85f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.20f),
                uncheckedBorderColor = Color.White.copy(alpha = 0.30f),
            ),
        )
    }

    Text(
        "到时或播完本集后自动暂停并保存当前进度；若开启了「后台播放」会同步停止音频。",
        color = Color.White.copy(alpha = 0.45f),
        fontSize = 11.sp,
        lineHeight = 16.sp,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

@Composable
private fun TimerOptionRow(title: String, subtitle: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                title,
                color = if (selected) MoreSheetAccent else Color.White.copy(alpha = 0.92f),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
            Text(subtitle, color = Color.White.copy(alpha = 0.48f), fontSize = 11.sp)
        }
        Box(
            Modifier
                .size(18.dp)
                .clip(CircleShape)
                .background(if (selected) MoreSheetAccent else Color.Transparent)
                .border(1.5.dp, if (selected) MoreSheetAccent else Color.White.copy(alpha = 0.28f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Icon(AppIcons.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(12.dp))
            }
        }
    }
}

@Composable
private fun MoreTimerCustomView(
    onBack: () -> Unit,
    onApplyDuration: (Int, Int) -> Unit,
    onApplyClock: (Int, Int) -> Unit,
) {
    var useClock by remember { mutableStateOf(false) }
    var durHours by remember { mutableIntStateOf(0) }
    var durMinutes by remember { mutableIntStateOf(45) }
    var clockHour by remember { mutableIntStateOf(23) }
    var clockMinute by remember { mutableIntStateOf(30) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.ChevronLeft, contentDescription = "返回", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(20.dp))
            Text("返回", color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp)
        }
        Text("自定义关闭时间", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(44.dp))
    }

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MoreSheetTrackBg)
            .border(1.dp, Color.White.copy(alpha = 0.05f), RoundedCornerShape(12.dp))
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        MoreSegmentItem("按倒计时长", !useClock, "player_custom_timer_duration", Modifier.weight(1f)) { useClock = false }
        MoreSegmentItem("按指定时刻", useClock, "player_custom_timer_clock", Modifier.weight(1f)) { useClock = true }
    }

    val durClamped = SleepTimerRules.clampCustomDuration(durHours, durMinutes)
    val clockPreview = SleepTimerRules.clockDeadline(
        nowWallMs = System.currentTimeMillis(),
        nowElapsedMs = 0L,
        hour = clockHour,
        minute = clockMinute,
    )
    val clockRemMins = (clockPreview.remainingSeconds / 60).coerceAtLeast(1)
    val clockRemStr = if (clockRemMins >= 60) "${clockRemMins / 60} 小时 ${clockRemMins % 60} 分钟" else "$clockRemMins 分钟"

    if (!useClock) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MoreSheetCardBg)
                .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StepperBox(
                    label = "小时",
                    value = "$durHours",
                    onMinus = {
                        durHours = (durHours - 1).coerceAtLeast(0)
                        if (durHours == 0 && durMinutes == 0) durMinutes = 5
                    },
                    onPlus = {
                        durHours = (durHours + 1).coerceAtMost(5)
                        if (durHours == 5) durMinutes = 0
                    },
                    modifier = Modifier.weight(1f),
                )
                StepperBox(
                    label = "分钟",
                    value = String.format(Locale.ROOT, "%02d", durMinutes),
                    onMinus = {
                        val next = SleepTimerRules.clampCustomDuration(durHours, durMinutes - 5)
                        durHours = next.hours; durMinutes = next.minutes
                    },
                    onPlus = {
                        val next = SleepTimerRules.clampCustomDuration(durHours, durMinutes + 5)
                        durHours = next.hours; durMinutes = next.minutes
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Triple(0, 20, "20分"), Triple(0, 45, "45分"), Triple(1, 30, "1.5小时"), Triple(2, 0, "2小时")).forEach { (h, m, label) ->
                    Box(
                        Modifier
                            .weight(1f)
                            .height(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .clickable { durHours = h; durMinutes = m },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MoreSheetCardBg)
                .border(1.dp, MoreSheetBorder, RoundedCornerShape(16.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StepperBox(
                    label = "时",
                    value = String.format(Locale.ROOT, "%02d", clockHour),
                    onMinus = { clockHour = (clockHour + 23) % 24 },
                    onPlus = { clockHour = (clockHour + 1) % 24 },
                    modifier = Modifier.weight(1f),
                )
                Text(":", color = Color.White.copy(alpha = 0.55f), fontSize = 22.sp, fontWeight = FontWeight.Bold)
                StepperBox(
                    label = "分",
                    value = String.format(Locale.ROOT, "%02d", clockMinute),
                    onMinus = {
                        val total = (clockHour * 60 + clockMinute - 5 + 1440) % 1440
                        clockHour = total / 60; clockMinute = total % 60
                    },
                    onPlus = {
                        val total = (clockHour * 60 + clockMinute + 5) % 1440
                        clockHour = total / 60; clockMinute = total % 60
                    },
                    modifier = Modifier.weight(1f),
                )
            }
            Text(
                "将在 ${clockPreview.label} 暂停（约 ${clockRemStr}后）",
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 11.sp,
                textAlign = TextAlign.Center,
            )
        }
    }

    val durText = if (durClamped.hours > 0) {
        "${durClamped.hours} 小时${if (durClamped.minutes > 0) " ${durClamped.minutes} 分钟" else ""}"
    } else {
        "${durClamped.totalMinutes} 分钟"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Brush.linearGradient(listOf(MoreSheetAccent, MoreSheetAccentDeep)))
            .testTag("player_sleep_timer_custom_confirm")
            .clickable {
                if (!useClock) onApplyDuration(durHours, durMinutes)
                else onApplyClock(clockHour, clockMinute)
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (!useClock) "确认开启（${durText}后关闭）" else "确认开启（${clockPreview.label} 关闭）",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun StepperBox(
    label: String,
    value: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.32f))
            .border(1.dp, Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(label, color = Color.White.copy(alpha = 0.50f), fontSize = 11.sp)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onMinus),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Remove, contentDescription = "减少", tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Text(value, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Box(
                Modifier.size(28.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.12f)).clickable(onClick = onPlus),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Add, contentDescription = "增加", tint = Color.White, modifier = Modifier.size(16.dp))
            }
        }
    }
}

@Composable
private fun MoreDanmakuView(
    settings: com.hongguo.android.danmaku.DanmakuSettings,
    onBack: () -> Unit,
    onChange: (com.hongguo.android.danmaku.DanmakuSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onBack)
                .padding(vertical = 4.dp, horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(AppIcons.ChevronLeft, contentDescription = "返回", tint = Color.White.copy(alpha = 0.82f), modifier = Modifier.size(20.dp))
            Text("返回", color = Color.White.copy(alpha = 0.82f), fontSize = 13.sp)
        }
        Text("弹幕设置", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "完成",
            color = Color.White.copy(alpha = 0.78f),
            fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onDismiss).padding(horizontal = 6.dp, vertical = 4.dp),
        )
    }
    DanmakuSettingsPanel(settings, onChange, scrollable = false)
}
