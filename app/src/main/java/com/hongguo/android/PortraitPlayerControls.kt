// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val PlayerTitleStyle = TextStyle(
    color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
    shadow = Shadow(color = Color.Black.copy(alpha = .65f), blurRadius = 8f),
)

@Composable
internal fun PlaybackSoundButton(muted: Boolean, onSoundEnabled: (Boolean) -> Unit, tag: String = "player_sound") {
    IconButton(onClick = { onSoundEnabled(muted) }, modifier = Modifier.testTag(tag)) {
        Icon(if (muted) AppIcons.VolumeOff else AppIcons.VolumeUp,
            if (muted) "开启声音" else "静音", Modifier.size(24.dp), tint = Color.White)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortraitPlayerTopBar(
    episodeIndex: Int?,
    sleepBadge: String?,
    backgroundPlayback: Boolean,
    onBack: () -> Unit,
    onSleepBadge: () -> Unit,
    onMore: () -> Unit,
    soundButton: @Composable () -> Unit = {},
) {
    val safeInsets = WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Row(
        Modifier.fillMaxWidth().testTag("player_top_bar")
            .background(Brush.verticalGradient(
                0f to Color.Black.copy(alpha = .60f), .52f to Color.Black.copy(alpha = .44f), 1f to Color.Transparent,
            ))
            .windowInsetsPadding(safeInsets).padding(start = 6.dp, end = 8.dp, top = 6.dp, bottom = 32.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("player_back")) {
            Icon(AppIcons.ChevronLeft, "返回", Modifier.size(32.dp), tint = Color.White)
        }
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (episodeIndex != null) {
                Text("第 $episodeIndex 集", Modifier.testTag("player_episode_label"), style = PlayerTitleStyle, maxLines = 1)
            }
            if (sleepBadge != null) {
                Row(
                    Modifier.testTag("player_sleep_timer_badge")
                        .clickable(role = Role.Button, onClickLabel = "定时关闭", onClick = onSleepBadge)
                        .padding(vertical = 10.dp).background(Color.Black.copy(alpha = .5f), CircleShape)
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(AppIcons.Bedtime, null, Modifier.size(14.dp), tint = CoralGlow)
                    Text(sleepBadge, color = CoralGlow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        soundButton()
        IconButton(
            onClick = onMore,
            modifier = Modifier.testTag("player_more").semantics {
                if (backgroundPlayback) stateDescription = "后台播放已开启"
            },
        ) {
            Icon(AppIcons.MoreHoriz, "更多设置", Modifier.size(28.dp), tint = Color.White)
        }
    }
}

@Composable
internal fun PortraitPlayerBottomBar(
    detail: DramaDetail,
    offline: Boolean,
    danmakuEnabled: Boolean,
    speedLabel: String,
    showSpeed: Boolean,
    onTitle: () -> Unit,
    onEpisodes: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onSpeed: () -> Unit,
    seekBar: @Composable () -> Unit,
) {
    val safeInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(
                0f to Color.Transparent, .5f to Color.Black.copy(alpha = .68f), 1f to Color.Black.copy(alpha = .94f),
            ))
            .windowInsetsPadding(safeInsets).padding(top = 30.dp),
    ) {
        if (!showSpeed) {
            Row(
                Modifier.padding(start = 16.dp, end = 72.dp).heightIn(min = 40.dp).testTag("player_drama_title")
                    .clickable(role = Role.Button, onClickLabel = "打开短剧详情", onClick = onTitle),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(detail.title, Modifier.weight(1f, fill = false), style = PlayerTitleStyle,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(AppIcons.ChevronRight, null, Modifier.size(20.dp), tint = Color.White.copy(alpha = .85f))
            }
        }
        seekBar()
        Row(
            Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, bottom = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoxWithConstraints(Modifier.weight(1f).testTag("player_chapters")) {
                val available = maxWidth / LocalDensity.current.fontScale
                // Drop decorative icons before truncating a three-digit episode count.
                val compact = available < 208.dp
                val showCount = available >= 130.dp
                val count = detail.episodeCountLabel()
                val label = when {
                    !showCount -> "选集"
                    compact -> "选集 · ${count.replace(" ", "")}"
                    else -> "选集 · $count"
                }
                Row(
                    Modifier.fillMaxWidth().testTag("player_episode_picker")
                        .clickable(role = Role.Button, onClickLabel = "打开选集", onClick = onEpisodes)
                        .semantics { contentDescription = "选集，$count" }
                        .padding(vertical = 4.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = .12f))
                        .heightIn(min = 40.dp).padding(horizontal = if (compact) 8.dp else 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (!compact) Icon(AppIcons.FormatListBulleted, null, Modifier.size(18.dp), tint = CoralGlow)
                    Text(label, Modifier.weight(1f), color = Color.White, fontSize = if (compact) 13.sp else 14.sp,
                        fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!showCount || available >= 156.dp) {
                        Icon(AppIcons.ExpandLess, null, Modifier.size(18.dp), tint = Color.White.copy(alpha = .8f))
                    }
                }
            }
            if (!offline) {
                val label = if (danmakuEnabled) "关闭弹幕" else "开启弹幕"
                Box(
                    Modifier.size(48.dp).testTag("player_danmaku")
                        .clickable(role = Role.Button, onClickLabel = label, onClick = onToggleDanmaku)
                        .semantics { contentDescription = label },
                    contentAlignment = Alignment.Center,
                ) {
                    DanmakuGlyph(danmakuEnabled, if (danmakuEnabled) CoralGlow else Color.White, Modifier.size(24.dp))
                }
            }
            Box(
                Modifier.widthIn(min = 52.dp).heightIn(min = 48.dp).testTag("player_speed")
                    .clickable(role = Role.Button, onClickLabel = "播放速度", onClick = onSpeed)
                    .semantics { contentDescription = "播放速度，当前$speedLabel" }
                    .padding(horizontal = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(speedLabel, color = if (showSpeed) CoralGlow else Color.White,
                    fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}
