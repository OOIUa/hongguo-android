// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.hongguo.android.cast.DlnaDevice
import kotlin.math.roundToLong

internal val CastIcon by lazy {
    ImageVector.Builder("Cast", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round) {
            moveTo(2f, 7f)
            lineTo(2f, 6f)
            arcTo(2f, 2f, 0f, false, true, 4f, 4f)
            lineTo(20f, 4f)
            arcTo(2f, 2f, 0f, false, true, 22f, 6f)
            lineTo(22f, 18f)
            arcTo(2f, 2f, 0f, false, true, 20f, 20f)
            lineTo(15f, 20f)
            for (r in listOf(6f, 9.5f)) {
                moveTo(2f, 20f - r)
                arcTo(r, r, 0f, false, true, 2f + r, 20f)
            }
        }
        path(fill = SolidColor(Color.White)) {
            moveTo(1.4f, 17f)
            arcTo(3.6f, 3.6f, 0f, false, true, 5f, 20.6f)
            lineTo(1.4f, 20.6f)
            close()
        }
    }.build()
}

@Composable
internal fun CastButton(onClick: () -> Unit) {
    IconButton(onClick, Modifier.testTag("player_cast").semantics { contentDescription = "电视投屏" }) {
        // Cast has less inset than PictureInPicture. Both should draw a 20 × 16 dp screen.
        Icon(CastIcon, null, Modifier.size(22.dp), tint = Color.White)
    }
}

@Composable
internal fun CastPicker(
    state: CastUiState,
    onSelect: (DlnaDevice) -> Unit,
    onRefresh: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(Modifier.fillMaxWidth().testTag("cast_picker"), shape = RoundedCornerShape(PlayerOverlayRadius),
            color = PlayerPanelColor, contentColor = Color.White) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(CastIcon, null, tint = PlayerOverlayAccent)
                    Text("选择投屏设备", fontSize = 19.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1f).padding(start = 10.dp).semantics { heading() })
                    IconButton(onDismiss, Modifier.testTag("cast_cancel")) {
                        Icon(AppIcons.Close, "关闭设备列表", Modifier.size(22.dp))
                    }
                }
                // Keep results still in the centered dialog while devices arrive and scanning ends.
                val listHeight = if (state.devices.isEmpty()) Modifier.heightIn(max = 272.dp) else Modifier.height(272.dp)
                LazyColumn(Modifier.weight(1f, fill = false).then(listHeight).testTag("cast_devices"),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Text("请将手机和电视连接到同一局域网，并在电视上开启 DLNA 投屏。",
                            color = Color.White.copy(alpha = .7f), fontSize = 14.sp, lineHeight = 21.sp,
                            modifier = Modifier.padding(bottom = 6.dp))
                    }
                    itemsIndexed(state.devices, key = { _, device -> device.id }) { index, device ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = .07f))
                            .testTag("cast_device_$index").clickable(role = Role.Button) { onSelect(device) }
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.LiveTv, null, tint = PlayerOverlayAccent)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(device.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(device.address.hostAddress.orEmpty(), color = Color.White.copy(alpha = .65f), fontSize = 12.sp)
                            }
                            Icon(AppIcons.ChevronRight, null, Modifier.size(20.dp))
                        }
                    }
                    if (!state.message.isNullOrBlank()) item {
                        Text(state.message, Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("cast_message"),
                            color = PlayerOverlayAccent, fontSize = 14.sp, textAlign = TextAlign.Center)
                    } else if (!state.scanning && state.devices.isEmpty()) item {
                        Text("未找到可投屏的设备", Modifier.fillMaxWidth().padding(vertical = 16.dp).testTag("cast_empty"),
                            fontSize = 15.sp, textAlign = TextAlign.Center)
                    }
                }
                val footer = Modifier.fillMaxWidth().padding(top = 6.dp).height(48.dp)
                if (state.scanning) {
                    Row(footer.testTag("cast_scanning"), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center) {
                        CircularProgressIndicator(Modifier.size(18.dp), color = PlayerOverlayAccent, strokeWidth = 2.dp)
                        Text("正在搜索设备…", Modifier.padding(start = 10.dp), fontSize = 14.sp)
                    }
                } else {
                    TextButton(onRefresh, footer.testTag("cast_refresh")) {
                        Icon(AppIcons.Refresh, null, Modifier.size(18.dp), tint = PlayerOverlayAccent)
                        Text("重新搜索", Modifier.padding(start = 6.dp), color = PlayerOverlayAccent)
                    }
                }
            }
        }
    }
}

@Composable
internal fun CastRemote(
    state: CastUiState,
    detail: DramaDetail,
    selected: Int,
    downloadedIds: Set<String>,
    offline: Boolean,
    onToggle: () -> Unit,
    onSeek: (Long) -> Unit,
    onEpisode: (Int) -> Unit,
    onDisconnect: () -> Unit,
    history: LibraryEntry? = null,
) {
    val episode = detail.episodes.getOrNull(selected)
    var choosing by rememberSaveable(detail.id, state.device?.id) { mutableStateOf(false) }
    BackHandler { if (choosing) choosing = false else onDisconnect() }
    Surface(Modifier.fillMaxSize().testTag("cast_remote"), color = Color(0xFF121011), contentColor = Color.White) {
        Column(Modifier.background(Brush.verticalGradient(listOf(Color(0xFF37251F), Color.Transparent)))
            .windowInsetsPadding(WindowInsets.safeDrawing).padding(horizontal = 18.dp)) {
            // Keep the exit action outside the scroll area, even on short screens and during connection.
            Row(Modifier.fillMaxWidth().heightIn(min = 62.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(CastIcon, null, Modifier.size(26.dp), tint = PlayerOverlayAccent)
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(if (state.connecting) "正在连接…" else "电视投屏", fontSize = 12.sp, color = PlayerOverlayAccent)
                    Text(state.device?.name.orEmpty(), fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("cast_device_name"))
                }
                TextButton(onDisconnect, Modifier.testTag("cast_disconnect")
                    .semantics { contentDescription = "结束投屏，返回手机" }) {
                    Icon(AppIcons.PhoneAndroid, null, Modifier.size(18.dp), tint = Color.White)
                    Text("结束投屏", Modifier.padding(start = 5.dp), color = Color.White)
                }
            }
            if (choosing && episode != null) {
                var warning by remember(selected) { mutableStateOf<String?>(null) }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton({ choosing = false }, Modifier.testTag("cast_remote_back")) {
                        Icon(AppIcons.ChevronLeft, null, tint = PlayerOverlayAccent)
                        Text("遥控器", color = PlayerOverlayAccent)
                    }
                    if (offline) Text(warning ?: "离线时仅可投屏已下载的集数", fontSize = 13.sp,
                        color = if (warning == null) Color.White.copy(alpha = .7f) else PlayerOverlayAccent,
                        modifier = Modifier.testTag("cast_offline_hint"))
                }
                EpisodeChooser(detail, selected, Modifier.widthIn(max = 540.dp).align(Alignment.CenterHorizontally)
                    .weight(1f).padding(bottom = 12.dp), downloadedEpisodeIds = downloadedIds, history = history) { index ->
                    val target = detail.episodes[index]
                    if (offline && target.id !in downloadedIds) {
                        warning = "第 ${target.index} 集未下载，请选择已下载的集数"
                    } else {
                        choosing = false
                        if (selected != index && !state.connecting) onEpisode(index)
                    }
                }
            } else BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val wide = maxWidth >= 520.dp && maxWidth > maxHeight
                val coverHeight = (maxHeight * if (wide) .52f else .34f).coerceIn(80.dp, 260.dp)
                val body = Modifier.widthIn(max = if (wide) 960.dp else 480.dp).fillMaxWidth()
                    .verticalScroll(rememberScrollState()).heightIn(min = maxHeight).padding(vertical = 8.dp)
                val controls: @Composable () -> Unit = {
                    fun available(index: Int) = !offline || detail.episodes[index].id in downloadedIds
                    val previous = if (episode == null) null else (selected - 1 downTo 0).firstOrNull(::available)
                    val next = if (episode == null) null else (selected + 1..detail.episodes.lastIndex).firstOrNull(::available)
                    CastPlayback(state, episode, previous, next, onToggle, onSeek, onEpisode) { choosing = true }
                }
                if (wide) {
                    Row(body, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                        CastTitle(state, detail, episode, coverHeight, Modifier.weight(.9f))
                        Column(Modifier.weight(1.1f)) { controls() }
                    }
                } else {
                    Column(body, verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                        CastTitle(state, detail, episode, coverHeight, Modifier.fillMaxWidth())
                        Spacer(Modifier.height(20.dp))
                        controls()
                    }
                }
            }
        }
    }
}

@Composable
private fun CastTitle(state: CastUiState, detail: DramaDetail, episode: Episode?, height: Dp, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        val shape = RoundedCornerShape(14.dp)
        Box(Modifier.size(height * DramaPosterRatio, height).shadow(14.dp, shape).clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF89452F), Color(0xFF44251F), Color(0xFF281E20)))),
            contentAlignment = Alignment.Center) {
            // Offline playback can have no cached artwork. Keep the same dark surface during image loading.
            Box(Modifier.size(height * .42f).background(Color.White.copy(alpha = .06f), CircleShape),
                contentAlignment = Alignment.Center) {
                Icon(CastIcon, null, Modifier.size(height * .23f), tint = PlayerOverlayAccent)
            }
            PosterImage(detail.cover, Modifier.fillMaxSize(), ContentScale.Crop)
        }
        Text(detail.title, Modifier.padding(top = 16.dp), fontWeight = FontWeight.Bold, fontSize = 21.sp,
            lineHeight = 27.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        val status = when {
            state.connecting -> "正在准备投屏"
            state.ended -> "本集已播完"
            state.playing -> "正在播放"
            else -> "已暂停"
        }
        Text(if (episode == null) status else "第 ${episode.index} 集 · $status",
            Modifier.padding(top = 5.dp).testTag("cast_status"), color = Color.White.copy(alpha = .74f), fontSize = 14.sp)
        if (!state.message.isNullOrBlank()) Text(state.message, Modifier.padding(top = 8.dp).testTag("cast_message"),
            color = PlayerOverlayAccent, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun CastPlayback(
    state: CastUiState, episode: Episode?, previous: Int?, next: Int?,
    onToggle: () -> Unit, onSeek: (Long) -> Unit, onEpisode: (Int) -> Unit, onChoose: () -> Unit,
) {
    val enabled = !state.connecting && episode != null
    val duration = state.durationMs.coerceAtLeast(0L)
    val seekable = enabled && !state.ended && duration > 0L
    // TV position updates must not move the thumb during a drag, or cause multiple seek requests.
    var drag by remember(episode?.id, state.device?.id, seekable) { mutableStateOf<Float?>(null) }
    val position = drag?.let { (it.toDouble() * duration).roundToLong() }
        ?: state.positionMs.coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        PlayerSeekBar(
            value = drag ?: if (duration > 0L) position.toFloat() / duration else 0f,
            bufferedFraction = 0f,
            onValueChange = { drag = it },
            onValueChangeFinished = {
                drag?.let { if (seekable) onSeek((it.toDouble() * duration).roundToLong().coerceIn(0L, duration)) }
                drag = null
            },
            enabled = seekable,
            modifier = Modifier.testTag("cast_seek").semantics { contentDescription = "电视播放进度" },
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(libraryPositionLabel(position), fontSize = 13.sp)
            Text(if (duration > 0) libraryPositionLabel(duration) else "--:--",
                color = Color.White.copy(alpha = .65f), fontSize = 13.sp)
        }
        Row(Modifier.widthIn(max = 320.dp).fillMaxWidth().padding(vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            IconButton({ previous?.let(onEpisode) }, Modifier.testTag("cast_previous"), enabled && previous != null) {
                Icon(AppIcons.SkipNext, "上一集", Modifier.size(34.dp).scale(-1f, 1f))
            }
            val toggle = when {
                state.ended -> "重新播放"
                state.playing -> "暂停"
                else -> "播放"
            }
            IconButton(onToggle, Modifier.size(64.dp).clip(CircleShape)
                .background(if (enabled) PlayerOverlayAccent else Color.White.copy(alpha = .1f))
                .testTag("cast_toggle").semantics { contentDescription = if (state.connecting) "正在连接" else toggle },
                enabled = enabled) {
                if (state.connecting) CircularProgressIndicator(Modifier.size(28.dp), color = PlayerOverlayAccent, strokeWidth = 2.dp)
                else Icon(when {
                    state.ended -> AppIcons.Refresh
                    state.playing -> AppIcons.Pause
                    else -> AppIcons.PlayFilled
                }, null, Modifier.size(38.dp), tint = PlayerPanelColor)
            }
            IconButton({ next?.let(onEpisode) }, Modifier.testTag("cast_next"), enabled && next != null) {
                Icon(AppIcons.SkipNext, "下一集", Modifier.size(34.dp))
            }
        }
        TextButton(onChoose, Modifier.widthIn(min = 132.dp).clip(CircleShape)
            .background(Color.White.copy(alpha = .09f)).testTag("cast_episodes"), enabled = enabled) {
            Icon(AppIcons.Grid, null, Modifier.size(18.dp), tint = Color.White)
            Spacer(Modifier.width(8.dp))
            Text("选集", color = Color.White, fontSize = 15.sp)
        }
    }
}
