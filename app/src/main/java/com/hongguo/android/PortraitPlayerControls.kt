// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun Modifier.playerCapsule() = clip(CircleShape)
    .background(Color(0x9925292E))
    .border(1.dp, Color.White.copy(alpha = .19f), CircleShape)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PortraitPlayerTopBar(
    title: String,
    sleepBadge: String?,
    backgroundPlayback: Boolean,
    onBack: () -> Unit,
    onTitle: () -> Unit,
    onSleepBadge: () -> Unit,
    onMore: () -> Unit,
) {
    val safeInsets = WindowInsets.statusBarsIgnoringVisibility.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Row(
        Modifier.fillMaxWidth().testTag("player_top_bar")
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .42f), Color.Transparent)))
            .windowInsetsPadding(safeInsets).padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onBack, modifier = Modifier.testTag("player_back")) {
            Icon(AppIcons.ChevronLeft, "返回", Modifier.size(36.dp).playerCapsule().padding(5.dp), tint = Color.White)
        }
        Row(
            Modifier.weight(1f).heightIn(min = 48.dp).testTag("player_drama_title")
                .clickable(onClickLabel = "打开短剧详情", onClick = onTitle).padding(horizontal = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f, fill = false), color = Color.White, fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Icon(AppIcons.ExpandMore, null, Modifier.padding(start = 4.dp).size(19.dp), tint = Color.White)
        }
        if (sleepBadge != null) {
            Row(
                Modifier.testTag("player_sleep_timer_badge").clickable(onClickLabel = "定时关闭", onClick = onSleepBadge)
                    .padding(vertical = 10.dp).playerCapsule().padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(AppIcons.Bedtime, null, Modifier.size(14.dp), tint = CoralGlow)
                Text(sleepBadge, color = CoralGlow, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        IconButton(
            onClick = onMore,
            modifier = Modifier.testTag("player_more").semantics {
                if (backgroundPlayback) stateDescription = "后台播放已开启"
            },
        ) {
            Icon(AppIcons.MoreHoriz, "更多设置", Modifier.size(36.dp).playerCapsule().padding(6.dp), tint = Color.White)
        }
    }
}

@Composable
internal fun PortraitPlayerBottomBar(
    detail: DramaDetail,
    episodeIndex: Int?,
    offline: Boolean,
    danmakuEnabled: Boolean,
    speedLabel: String,
    showSpeed: Boolean,
    onEpisodes: () -> Unit,
    onToggleDanmaku: () -> Unit,
    onSpeed: () -> Unit,
    onControlsPositioned: (Rect) -> Unit,
    seekBar: @Composable () -> Unit,
) {
    val safeInsets = WindowInsets.navigationBars.union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
    Column(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .46f))))
            .windowInsetsPadding(safeInsets).padding(start = 16.dp, end = 16.dp, top = 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().onGloballyPositioned { onControlsPositioned(it.boundsInRoot()) },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BoxWithConstraints(Modifier.weight(1f).testTag("player_chapters")) {
                val textWidth = maxWidth / LocalDensity.current.fontScale
                val compact = textWidth < 180.dp
                val last = if (detail.serializing == true) detail.episodes.lastOrNull()?.index else null
                val count = last?.takeIf { it > 0 } ?: detail.episodes.size
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp).playerCapsule()
                        .testTag("player_episode_picker")
                        .clickable(onClickLabel = "打开选集", onClick = onEpisodes)
                        .semantics {
                            contentDescription = if (episodeIndex == null) "选集"
                                else "选集，第 $episodeIndex 集，${detail.episodeCountLabel()}"
                        }
                        .padding(horizontal = if (compact) 10.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 8.dp),
                ) {
                    if (!compact) Icon(AppIcons.VideoLibraryFilled, null, Modifier.size(22.dp), tint = CoralGlow)
                    Text("选集", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    if (episodeIndex != null) {
                        val label = if (textWidth < 116.dp) "$episodeIndex" else "$episodeIndex / $count"
                        Text(label, Modifier.weight(1f).testTag("player_episode_label"),
                            color = Color.White.copy(alpha = .85f), fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    } else Spacer(Modifier.weight(1f))
                    if (!compact) Icon(AppIcons.ExpandLess, null, Modifier.size(20.dp), tint = Color.White)
                }
            }
            Row(Modifier.playerCapsule(), verticalAlignment = Alignment.CenterVertically) {
                if (!offline) {
                    val label = if (danmakuEnabled) "关闭弹幕" else "开启弹幕"
                    Box(
                        Modifier.width(60.dp).heightIn(min = 40.dp).testTag("player_danmaku")
                            .clickable(onClickLabel = label, onClick = onToggleDanmaku)
                            .semantics { contentDescription = label },
                        contentAlignment = Alignment.Center,
                    ) {
                        DanmakuGlyph(danmakuEnabled, if (danmakuEnabled) CoralGlow else Color.White, Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(1.dp).height(18.dp).background(Color.White.copy(alpha = .22f)))
                }
                Box(
                    Modifier.widthIn(min = 60.dp).heightIn(min = 40.dp).testTag("player_speed")
                        .clickable(onClickLabel = "播放速度", onClick = onSpeed)
                        .semantics { contentDescription = "播放速度，当前$speedLabel" }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(speedLabel, color = if (showSpeed) CoralGlow else Color.White,
                        fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        seekBar()
    }
}
