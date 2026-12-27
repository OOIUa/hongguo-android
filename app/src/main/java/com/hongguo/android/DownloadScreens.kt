// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.util.Locale
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val DownloadQualityOptions = listOf("", "1080p", "720p", "480p")

private fun downloadQualityLabel(quality: String): String = when (quality.trim().lowercase(Locale.ROOT)) {
    "1080p" -> "1080P"
    "720p" -> "720P"
    "480p" -> "480P"
    else -> "自动"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DownloadEpisodePicker(
    detail: DramaDetail,
    quality: String,
    manager: OfflineDownloadManager,
    currentEpisodeIndex: Int = 0,
    onOpenManager: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by manager.settings.collectAsStateWithLifecycle()
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val summary by manager.summary.collectAsStateWithLifecycle()
    val availableBytes = remember { availableDeviceStorageBytes(context) }

    val existingByEpisode = remember(detail.id, downloads, settings.format) {
        downloads.filter { it.series.id == detail.id && it.format == settings.format }
            .associateBy { it.episode.id }
    }
    val lockedStates = remember { setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.COMPLETED) }
    val selectableEpisodes = remember(detail.episodes, existingByEpisode) {
        detail.episodes.filter { existingByEpisode[it.id]?.state !in lockedStates }
    }

    var chosenQuality by rememberSaveable(detail.id) {
        mutableStateOf(settings.defaultQuality.ifBlank { quality }.trim().lowercase(Locale.ROOT))
    }
    var selectedIds by rememberSaveable(detail.id) { mutableStateOf<List<String>>(emptyList()) }
    var activeRange by rememberSaveable(detail.id) { mutableIntStateOf(0) }
    var submitting by remember { mutableStateOf(false) }
    var awaitingPermission by rememberSaveable(detail.id) { mutableStateOf(false) }
    var error by rememberSaveable(detail.id) { mutableStateOf<String?>(null) }

    val selection = selectableEpisodes.filter { it.id in selectedIds }
    val busy = submitting || awaitingPermission
    val ranges = remember(detail.episodes) { detail.episodes.chunked(30) }
    val safeRange = activeRange.coerceIn(0, (ranges.size - 1).coerceAtLeast(0))
    val displayedEpisodes = ranges.getOrElse(safeRange) { detail.episodes }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    fun enqueueSelection() {
        submitting = true
        error = null
        scope.launch {
            try {
                val count = manager.enqueue(detail, selection, chosenQuality)
                val message = if (count > 0) "已将 $count 集加入离线缓存" else "所选剧集已在缓存队列或已完成"
                Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                onDismiss()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (storage: DownloadStorageException) {
                error = storage.localizedMessage ?: "无法访问下载目录，请检查权限或选择其他文件夹。"
            } catch (_: Exception) {
                error = "无法保存下载任务，请检查设备存储空间后重试。"
            } finally {
                submitting = false
            }
        }
    }

    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (!awaitingPermission) return@rememberLauncherForActivityResult
        awaitingPermission = false
        if (grants.isNotEmpty() && hasLegacyDownloadStoragePermission(context)) {
            enqueueSelection()
        } else {
            error = "请在系统应用权限中允许存储访问，或前往「下载设置」选择其他文件夹。"
        }
    }

    @Composable
    fun PickerOptions() {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Header
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("离线缓存", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    val freeLabel = availableBytes?.let { " · 可用 ${CacheStorage.formatBytes(it)}" }.orEmpty()
                    Text(
                        "${settings.format.label} · ${settings.directoryName}$freeLabel",
                        color = Muted,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                IconButton(enabled = !busy, onClick = onDismiss, modifier = Modifier.size(32.dp)) {
                    Icon(AppIcons.Close, contentDescription = "关闭", tint = Muted, modifier = Modifier.size(18.dp))
                }
            }

            // Quality segmented selector
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Cream)
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("画质", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(horizontal = 8.dp))
                DownloadQualityOptions.forEach { option ->
                    val active = chosenQuality == option
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (active) CardSurface else Color.Transparent)
                            .border(
                                width = if (active) 1.dp else 0.dp,
                                color = if (active) Line else Color.Transparent,
                                shape = RoundedCornerShape(9.dp),
                            )
                            .clickable(enabled = !busy) { chosenQuality = option }
                            .padding(vertical = 6.dp)
                            .testTag("download_picker_quality_${option.ifEmpty { "auto" }}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            downloadQualityLabel(option),
                            color = if (active) AccentInk else Muted,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }

            error?.let { Text(it, color = StatusWarn, fontSize = 12.sp) }

            // Range tabs + quick selection helpers
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier
                        .weight(1f)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (ranges.size > 1) {
                        ranges.forEachIndexed { idx, chunk ->
                            val selected = idx == safeRange
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) SoftOrange else Cream)
                                    .clickable { activeRange = idx }
                                    .padding(horizontal = 10.dp, vertical = 5.dp),
                            ) {
                                Text(
                                    "${chunk.first().index}-${chunk.last().index}",
                                    color = if (selected) AccentInk else Muted,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                            }
                        }
                    } else {
                        Text("共 ${detail.episodes.size} 集", color = Muted, fontSize = 12.sp)
                    }
                }
                if (selectableEpisodes.isNotEmpty()) {
                    val nextBatch = remember(detail.episodes, currentEpisodeIndex, existingByEpisode) {
                        val start = currentEpisodeIndex.coerceIn(0, (detail.episodes.size - 1).coerceAtLeast(0))
                        detail.episodes.drop(start)
                            .filter { existingByEpisode[it.id]?.state !in lockedStates }
                            .take(10)
                    }
                    if (nextBatch.isNotEmpty() && selectableEpisodes.size > 10) {
                        TextButton(
                            enabled = !busy,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            modifier = Modifier.height(32.dp).testTag("download_select_next10"),
                            onClick = { selectedIds = (selectedIds + nextBatch.map(Episode::id)).distinct() },
                        ) { Text("后10集", color = AccentInk, fontSize = 12.sp) }
                    }
                    val allSelected = selection.size == selectableEpisodes.size
                    TextButton(
                        enabled = !busy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        modifier = Modifier.height(32.dp).testTag("download_select_all"),
                        onClick = { selectedIds = if (allSelected) emptyList() else selectableEpisodes.map(Episode::id) },
                    ) { Text(if (allSelected) "清空" else "全选", color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
                }
            }

            if (selectableEpisodes.isEmpty()) {
                Text("本剧所有剧集均已缓存或在下载队列中。", color = Muted, fontSize = 13.sp)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!busy) onDismiss() },
        sheetState = sheetState,
        containerColor = CardSurface,
        contentColor = Ink,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 14.dp)
                .testTag("download_picker_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Reserve the footer first. On short landscape windows the options and episodes
            // scroll together, including when a warning or a second line of text is displayed.
            LazyVerticalGrid(
                columns = GridCells.Fixed(5),
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false).testTag("download_picker_grid"),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PickerOptions()
                }
                gridItems(displayedEpisodes, key = Episode::id) { episode ->
                    val task = existingByEpisode[episode.id]
                    val locked = task != null && task.state in lockedStates
                    val selected = !locked && episode.id in selectedIds
                    val shape = RoundedCornerShape(10.dp)
                    val bg = when {
                        selected -> Orange
                        task?.state == DownloadState.COMPLETED -> StatusOk.copy(alpha = 0.12f)
                        locked -> SoftOrange
                        else -> Cream
                    }
                    val borderColor = when {
                        selected -> Orange
                        task?.state == DownloadState.FAILED -> StatusWarn.copy(alpha = 0.55f)
                        else -> Color.Transparent
                    }
                    Surface(
                        shape = shape,
                        color = bg,
                        modifier = Modifier.border(if (borderColor != Color.Transparent) 1.dp else 0.dp, borderColor, shape),
                    ) {
                        Box(
                            modifier = Modifier
                                .testTag("download_select_episode_${episode.index}")
                                .clip(shape)
                                .toggleable(
                                    value = selected,
                                    enabled = !locked && !busy,
                                    role = Role.Checkbox,
                                    onValueChange = { checked ->
                                        selectedIds = if (checked) (selectedIds + episode.id).distinct() else selectedIds - episode.id
                                    },
                                )
                                .semantics { contentDescription = "第 ${episode.index} 集" }
                                .heightIn(min = 48.dp)
                                .padding(vertical = 6.dp, horizontal = 2.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    episode.index.toString(),
                                    color = when {
                                        selected -> OnOrange
                                        task?.state == DownloadState.COMPLETED -> StatusOk
                                        locked -> AccentInk
                                        else -> Ink
                                    },
                                    fontSize = 15.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                )
                                when (task?.state) {
                                    DownloadState.COMPLETED -> Icon(AppIcons.DownloadDone, null, Modifier.size(11.dp), tint = StatusOk)
                                    DownloadState.DOWNLOADING -> Text("下载中", color = AccentInk, fontSize = 9.sp, maxLines = 1)
                                    DownloadState.QUEUED -> Text("排队中", color = AccentInk, fontSize = 9.sp, maxLines = 1)
                                    DownloadState.PAUSED -> Text("已暂停", color = if (selected) OnOrange else Muted, fontSize = 9.sp, maxLines = 1)
                                    DownloadState.FAILED -> Text("重下", color = if (selected) OnOrange else StatusWarn, fontSize = 9.sp, maxLines = 1)
                                    else -> {}
                                }
                            }
                        }
                    }
                }
            }

            // Bottom action bar
            HorizontalDivider(color = Line.copy(alpha = 0.6f))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (onOpenManager != null) {
                    val badge = summary.inProgressCount + summary.completedCount
                    TextButton(
                        enabled = !busy,
                        onClick = onOpenManager,
                        modifier = Modifier.testTag("download_picker_open_manager"),
                    ) {
                        Icon(AppIcons.Download, null, Modifier.size(16.dp), tint = Ink)
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (badge > 0) "查看缓存($badge)" else "缓存管理",
                            color = Ink,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Button(
                    enabled = selection.isNotEmpty() && !busy,
                    modifier = Modifier.height(42.dp).testTag("download_enqueue"),
                    shape = RoundedCornerShape(12.dp),
                    onClick = {
                        if (settings.sharedDownloads && !hasLegacyDownloadStoragePermission(context)) {
                            error = null
                            awaitingPermission = true
                            permissionRequest.launch(legacyDownloadStoragePermissions)
                        } else {
                            enqueueSelection()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = OnOrange),
                ) {
                    Text(
                        if (selection.isEmpty()) "请选择剧集" else "开始缓存 (${selection.size} 集)",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }
    }
}

@Composable
internal fun DownloadManagerScreen(
    manager: OfflineDownloadManager,
    activeDownloadId: String?,
    onPlay: (OfflineDownload) -> Unit,
    onBack: () -> Unit,
    onOpenSettings: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val settings by manager.settings.collectAsStateWithLifecycle()
    val summary by manager.summary.collectAsStateWithLifecycle()
    val errorNotice by manager.errorNotice.collectAsStateWithLifecycle()
    val navClearance = LocalNavClearance.current
    val availableBytes = remember(downloads.size, summary.totalCompletedBytes) { availableDeviceStorageBytes(context) }

    val dramas = remember(downloads) {
        downloads.groupBy { it.series.id }
            .map { (id, tasks) -> DramaDownloads(id, tasks) }
            .sortedWith(
                compareByDescending<DramaDownloads> { it.activeCount > 0 || it.queuedCount > 0 }
                    .thenByDescending { it.latestCreatedAt }
            )
    }

    val dramaListState = rememberLazyListState()
    var selectedDramaId by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedDrama = dramas.firstOrNull { it.id == selectedDramaId }

    var editing by rememberSaveable(selectedDramaId) { mutableStateOf(false) }
    var gridView by rememberSaveable(selectedDramaId) { mutableStateOf(false) }
    var selectedSeriesIds by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var selectedTaskIds by rememberSaveable(selectedDramaId) { mutableStateOf<List<String>>(emptyList()) }

    var deleteTaskId by rememberSaveable { mutableStateOf<String?>(null) }
    var deleteSeriesConfirmId by rememberSaveable { mutableStateOf<String?>(null) }
    var batchDeleteConfirm by rememberSaveable { mutableStateOf(false) }
    var morePickerOpen by rememberSaveable(selectedDramaId) { mutableStateOf(false) }
    var pendingRetryId by rememberSaveable { mutableStateOf<String?>(null) }
    var permissionError by rememberSaveable { mutableStateOf<String?>(null) }

    BackHandler(enabled = (editing || selectedDrama != null) && LocalPageActive.current) {
        if (editing) {
            editing = false
            selectedSeriesIds = emptyList()
            selectedTaskIds = emptyList()
        } else {
            selectedDramaId = null
        }
    }

    val permissionRequest = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val id = pendingRetryId ?: return@rememberLauncherForActivityResult
        pendingRetryId = null
        if (grants.isNotEmpty() && hasLegacyDownloadStoragePermission(context)) {
            manager.retry(id)
        } else {
            permissionError = "请在系统的应用权限中允许存储访问，再重试这个下载。更改下载目录只会影响新任务。"
        }
    }

    Column(Modifier.fillMaxSize().testTag("downloads_screen").padding(horizontal = 16.dp)) {
        // Header bar with quick Edit / Settings actions
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (selectedDrama == null) {
                    PageHeader("下载管理", "返回我的", "downloads_back") {
                        selectedDramaId = null
                        onBack()
                    }
                } else {
                    PageHeader("缓存详情", "返回下载管理", "download_series_back") {
                        editing = false
                        selectedTaskIds = emptyList()
                        selectedDramaId = null
                    }
                }
            }
            if (dramas.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (editing) Orange else SoftOrange)
                        .clickable {
                            editing = !editing
                            if (!editing) {
                                selectedSeriesIds = emptyList()
                                selectedTaskIds = emptyList()
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .testTag("downloads_edit_toggle"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        if (editing) "完成" else "管理",
                        color = if (editing) OnOrange else AccentInk,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (selectedDrama == null && onOpenSettings != null && !editing) {
                Spacer(Modifier.width(6.dp))
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(Cream)
                        .clickable(onClick = onOpenSettings)
                        .testTag("downloads_open_settings"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Settings, contentDescription = "下载设置", tint = Ink, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Error banner
        (permissionError ?: errorNotice)?.let { message ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(StatusWarn.copy(alpha = 0.10f))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(message, modifier = Modifier.weight(1f).testTag("download_manager_error"), color = StatusWarn, fontSize = 12.sp)
                TextButton(onClick = {
                    if (permissionError != null) permissionError = null else manager.clearErrorNotice()
                }) { Text("关闭", fontSize = 12.sp) }
            }
        }

        // Wi-Fi gating banner
        if (summary.waitingForWifi) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(SoftOrange)
                    .border(1.dp, Orange.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(AppIcons.Wifi, null, Modifier.size(18.dp), tint = AccentInk)
                Text("当前为移动网络，已按设置暂停下载", color = Ink, fontSize = 12.sp, modifier = Modifier.weight(1f))
                TextButton(
                    onClick = manager::allowCellularOnce,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    modifier = Modifier.height(30.dp).testTag("downloads_allow_cellular"),
                ) { Text("流量继续", color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
        }

        if (dramas.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(
                        Modifier.size(64.dp).clip(CircleShape).background(Cream),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Download, null, Modifier.size(30.dp), tint = Muted)
                    }
                    Text("暂无离线缓存", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("在剧集详情页或播放器的「更多设置」中即可离线缓存", color = Muted, fontSize = 13.sp)
                }
            }
        } else if (selectedDrama == null) {
            // Level 1: Global transfer control bar
            if (summary.inProgressCount > 0 || summary.pausedCount > 0 || summary.failedCount > 0) {
                GlobalTransferBar(
                    summary = summary,
                    onPauseAll = manager::pauseAll,
                    onResumeAll = manager::resumeAll,
                    onRetryFailed = { manager.retryAllFailed() },
                )
            }

            LazyColumn(
                state = dramaListState,
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            ) {
                items(dramas, key = DramaDownloads::id) { drama ->
                    val checked = drama.id in selectedSeriesIds
                    DownloadDramaCard(
                        drama = drama,
                        editing = editing,
                        checked = checked,
                        modifier = Modifier.testTag("download_series_${drama.id}"),
                        onOpen = {
                            if (editing) {
                                selectedSeriesIds = if (checked) selectedSeriesIds - drama.id else selectedSeriesIds + drama.id
                            } else {
                                selectedDramaId = drama.id
                            }
                        },
                    )
                }
            }

            if (editing) {
                BatchEditFooter(
                    selectedCount = selectedSeriesIds.size,
                    allSelected = selectedSeriesIds.size == dramas.size,
                    unitLabel = "部剧",
                    bottomClearance = navClearance,
                    onToggleAll = {
                        selectedSeriesIds = if (selectedSeriesIds.size == dramas.size) emptyList() else dramas.map(DramaDownloads::id)
                    },
                    onDelete = { if (selectedSeriesIds.isNotEmpty()) batchDeleteConfirm = true },
                )
            } else {
                StorageSummaryFooter(summary.totalCompletedBytes, availableBytes, navClearance)
            }
        } else {
            // Level 2: Single drama episode list (Hero summary card + Active tasks + Grouped/Grid completed episodes)
            val inProgressTasks = remember(selectedDrama.tasks) {
                selectedDrama.tasks.filter { it.state != DownloadState.COMPLETED }
            }
            val completedTasks = remember(selectedDrama.tasks) {
                selectedDrama.tasks.filter { it.state == DownloadState.COMPLETED }
            }
            val firstPlayable = completedTasks.firstOrNull { it.id == activeDownloadId } ?: completedTasks.firstOrNull()

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth().testTag("download_episode_list"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp + if (editing) 0.dp else navClearance),
            ) {
                item(key = "series_header") {
                    SeriesDetailHeroCard(
                        drama = selectedDrama,
                        firstPlayable = firstPlayable,
                        onPlayFirst = { firstPlayable?.let(onPlay) },
                        onDownloadMore = { morePickerOpen = true },
                        onPauseSeries = { manager.pauseSeries(selectedDrama.id) },
                        onResumeSeries = { manager.resumeSeries(selectedDrama.id) },
                        onRetryFailed = { manager.retryAllFailed(selectedDrama.id) },
                        onDeleteSeries = { deleteSeriesConfirmId = selectedDrama.id },
                    )
                }

                if (inProgressTasks.isNotEmpty()) {
                    item(key = "section_active") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp, start = 2.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "缓存任务 (${inProgressTasks.size})",
                                color = Ink,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                            )
                            val activeSpeed = formatDownloadSpeed(selectedDrama.totalSpeedBytesPerSec)
                            if (activeSpeed.isNotEmpty()) {
                                Text(activeSpeed, color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    items(inProgressTasks, key = OfflineDownload::id) { item ->
                        val checked = item.id in selectedTaskIds
                        ActiveDownloadTaskRow(
                            item = item,
                            editing = editing,
                            checked = checked,
                            onToggleSelect = {
                                selectedTaskIds = if (checked) selectedTaskIds - item.id else selectedTaskIds + item.id
                            },
                            onPause = { manager.pause(item.id) },
                            onResume = { manager.resume(item.id) },
                            onRetry = {
                                if (pendingRetryId == null) {
                                    permissionError = null
                                    if (item.sharedDownloads && !hasLegacyDownloadStoragePermission(context)) {
                                        pendingRetryId = item.id
                                        permissionRequest.launch(legacyDownloadStoragePermissions)
                                    } else {
                                        manager.retry(item.id)
                                    }
                                }
                            },
                            onCancel = { manager.cancel(item.id) },
                            onDelete = { deleteTaskId = item.id },
                        )
                    }
                }

                if (completedTasks.isNotEmpty()) {
                    item(key = "section_completed") {
                        Row(
                            Modifier.fillMaxWidth().padding(top = 2.dp, start = 2.dp, end = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("已缓存剧集", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "${completedTasks.size} 集 · ${CacheStorage.formatBytes(selectedDrama.completedBytes)}",
                                    color = Muted,
                                    fontSize = 12.sp,
                                )
                            }
                            // List / Grid view switcher
                            Row(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(Cream)
                                    .padding(2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                ViewModePill(
                                    icon = AppIcons.FormatListBulleted,
                                    selected = !gridView,
                                    contentDescription = "列表视图",
                                    tag = "download_view_list",
                                    onClick = { gridView = false },
                                )
                                ViewModePill(
                                    icon = AppIcons.Grid,
                                    selected = gridView,
                                    contentDescription = "网格视图",
                                    tag = "download_view_grid",
                                    onClick = { gridView = true },
                                )
                            }
                        }
                    }

                    if (gridView) {
                        val rows = completedTasks.chunked(4)
                        items(rows, key = { "grid_${it.first().id}" }) { rowItems ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                rowItems.forEach { item ->
                                    val checked = item.id in selectedTaskIds
                                    CompletedEpisodeGridTile(
                                        item = item,
                                        isPlaying = item.id == activeDownloadId,
                                        editing = editing,
                                        checked = checked,
                                        modifier = Modifier.weight(1f),
                                        onClick = {
                                            if (editing) {
                                                selectedTaskIds = if (checked) selectedTaskIds - item.id else selectedTaskIds + item.id
                                            } else if (item.id != activeDownloadId) {
                                                onPlay(item)
                                            }
                                        },
                                    )
                                }
                                repeat(4 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    } else {
                        item(key = "completed_grouped_card") {
                            val shape = RoundedCornerShape(18.dp)
                            Surface(
                                shape = shape,
                                color = CardSurface,
                                modifier = Modifier.fillMaxWidth().border(1.dp, Line, shape),
                            ) {
                                Column(Modifier.fillMaxWidth()) {
                                    completedTasks.forEachIndexed { idx, item ->
                                        val checked = item.id in selectedTaskIds
                                        CompletedEpisodeRow(
                                            item = item,
                                            isPlaying = item.id == activeDownloadId,
                                            editing = editing,
                                            checked = checked,
                                            onToggleSelect = {
                                                selectedTaskIds = if (checked) selectedTaskIds - item.id else selectedTaskIds + item.id
                                            },
                                            onPlay = { onPlay(item) },
                                            onDelete = { deleteTaskId = item.id },
                                        )
                                        if (idx < completedTasks.lastIndex) {
                                            HorizontalDivider(
                                                color = Line.copy(alpha = 0.55f),
                                                modifier = Modifier.padding(start = 64.dp, end = 14.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (editing) {
                val allIds = selectedDrama.tasks.map(OfflineDownload::id)
                BatchEditFooter(
                    selectedCount = selectedTaskIds.size,
                    allSelected = selectedTaskIds.size == allIds.size && allIds.isNotEmpty(),
                    unitLabel = "集",
                    bottomClearance = navClearance,
                    onToggleAll = {
                        selectedTaskIds = if (selectedTaskIds.size == allIds.size) emptyList() else allIds
                    },
                    onDelete = { if (selectedTaskIds.isNotEmpty()) batchDeleteConfirm = true },
                )
            }
        }
    }

    // Download more episodes directly from series detail
    if (morePickerOpen && selectedDrama != null) {
        DownloadEpisodePicker(
            detail = selectedDrama.latestDetail,
            quality = settings.defaultQuality,
            manager = manager,
            onDismiss = { morePickerOpen = false },
        )
    }

    // Single episode delete confirmation
    val pendingDelete = downloads.firstOrNull { it.id == deleteTaskId && it.id != activeDownloadId }
    if (pendingDelete != null) {
        val completed = pendingDelete.state == DownloadState.COMPLETED
        AlertDialog(
            onDismissRequest = { deleteTaskId = null },
            title = { Text(if (completed) "删除缓存视频？" else "移除下载记录？") },
            text = { Text("《${pendingDelete.series.title}》第 ${pendingDelete.episode.index} 集") },
            confirmButton = {
                TextButton(onClick = {
                    manager.delete(pendingDelete.id)
                    deleteTaskId = null
                }) { Text("删除", color = StatusWarn) }
            },
            dismissButton = { TextButton(onClick = { deleteTaskId = null }) { Text("取消") } },
        )
    }

    // Whole series delete confirmation
    val pendingSeries = dramas.firstOrNull { it.id == deleteSeriesConfirmId }
    if (pendingSeries != null) {
        AlertDialog(
            onDismissRequest = { deleteSeriesConfirmId = null },
            title = { Text("删除整部剧缓存？") },
            text = { Text("将删除《${pendingSeries.title}》全部 ${pendingSeries.tasks.size} 条记录与已缓存视频，不可恢复。") },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("confirm_delete_series"),
                    onClick = {
                        manager.deleteSeries(pendingSeries.id)
                        deleteSeriesConfirmId = null
                        selectedDramaId = null
                    },
                ) { Text("全部删除", color = StatusWarn) }
            },
            dismissButton = { TextButton(onClick = { deleteSeriesConfirmId = null }) { Text("取消") } },
        )
    }

    // Batch delete confirmation (Level 1 series batch or Level 2 episode batch)
    if (batchDeleteConfirm) {
        val isSeriesLevel = selectedDrama == null
        val count = if (isSeriesLevel) selectedSeriesIds.size else selectedTaskIds.size
        AlertDialog(
            onDismissRequest = { batchDeleteConfirm = false },
            title = { Text(if (isSeriesLevel) "批量删除缓存剧集？" else "批量删除所选剧集？") },
            text = { Text(if (isSeriesLevel) "将删除所选 $count 部剧的全部缓存视频与下载记录。" else "将删除所选 $count 集缓存视频与下载记录。") },
            confirmButton = {
                TextButton(
                    modifier = Modifier.testTag("confirm_batch_delete"),
                    onClick = {
                        if (isSeriesLevel) {
                            val ids = downloads.filter { it.series.id in selectedSeriesIds }.map { it.id }
                            manager.deleteMany(ids)
                            selectedSeriesIds = emptyList()
                        } else {
                            manager.deleteMany(selectedTaskIds)
                            selectedTaskIds = emptyList()
                        }
                        editing = false
                        batchDeleteConfirm = false
                    },
                ) { Text("确认删除", color = StatusWarn) }
            },
            dismissButton = { TextButton(onClick = { batchDeleteConfirm = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun GlobalTransferBar(
    summary: DownloadSummary,
    onPauseAll: () -> Unit,
    onResumeAll: () -> Unit,
    onRetryFailed: () -> Unit,
) {
    val speedLabel = formatDownloadSpeed(summary.totalSpeedBytesPerSec)
    val headline = when {
        summary.activeCount > 0 -> buildString {
            append("正在下载 ${summary.activeCount} 集")
            if (speedLabel.isNotEmpty()) append(" · $speedLabel")
            if (summary.queuedCount > 0) append(" · 排队 ${summary.queuedCount}")
        }
        summary.queuedCount > 0 -> "排队等待 ${summary.queuedCount} 集"
        summary.pausedCount > 0 -> "已暂停 ${summary.pausedCount} 集"
        else -> "有 ${summary.failedCount} 集下载失败"
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurface)
            .border(1.dp, Line, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(AppIcons.Download, null, Modifier.size(16.dp), tint = AccentInk)
        Text(headline, color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (summary.inProgressCount > 0) {
            TextButton(
                onClick = onPauseAll,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp).testTag("downloads_pause_all"),
            ) { Text("全部暂停", color = AccentInk, fontSize = 12.sp) }
        } else if (summary.pausedCount > 0) {
            TextButton(
                onClick = onResumeAll,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp).testTag("downloads_resume_all"),
            ) { Text("全部继续", color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (summary.failedCount > 0) {
            TextButton(
                onClick = onRetryFailed,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                modifier = Modifier.height(30.dp).testTag("downloads_retry_all"),
            ) { Text("重试失败", color = StatusWarn, fontSize = 12.sp) }
        }
    }
}

@Composable
private fun SeriesDetailHeroCard(
    drama: DramaDownloads,
    firstPlayable: OfflineDownload?,
    onPlayFirst: () -> Unit,
    onDownloadMore: () -> Unit,
    onPauseSeries: () -> Unit,
    onResumeSeries: () -> Unit,
    onRetryFailed: () -> Unit,
    onDeleteSeries: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val completionRatio = if (drama.episodeCount > 0) {
        (drama.completedCount.toFloat() / drama.episodeCount.toFloat()).coerceIn(0f, 1f)
    } else 0f
    Surface(
        shape = shape,
        color = CardSurface,
        modifier = Modifier
            .fillMaxWidth()
            .border(1.dp, Line, shape),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(
                        colors = listOf(SoftOrange.copy(alpha = 0.55f), CardSurface, CardSurface),
                    )
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Cover(
                    drama.cover,
                    drama.title,
                    Modifier
                        .width(72.dp)
                        .aspectRatio(DramaPosterRatio)
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                        .testTag("download_cover_${drama.id}"),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        drama.title,
                        color = Ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "已缓存 ${drama.completedCount}/${drama.episodeCount} 集",
                            color = Ink.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                        if (drama.completedBytes > 0L) {
                            Text("·", color = Muted, fontSize = 12.sp)
                            Text(
                                CacheStorage.formatBytes(drama.completedBytes),
                                color = Muted,
                                fontSize = 12.sp,
                            )
                        }
                    }
                    LinearProgressIndicator(
                        progress = { drama.aggregateProgress ?: completionRatio },
                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
                        color = if (drama.activeCount > 0) Orange else StatusOk,
                        trackColor = Line.copy(alpha = 0.7f),
                        gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                    if (drama.status.isNotEmpty()) {
                        Text(
                            drama.status,
                            color = when {
                                drama.hasFailures -> StatusWarn
                                drama.activeCount > 0 -> AccentInk
                                else -> Muted
                            },
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Primary action bar inside hero card
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (firstPlayable != null) {
                    Button(
                        onClick = onPlayFirst,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = OnOrange),
                        modifier = Modifier.weight(1.15f).height(40.dp).testTag("download_series_play_first"),
                    ) {
                        Icon(AppIcons.PlayFilled, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("播放第 ${firstPlayable.episode.index} 集", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(SoftOrange)
                        .clickable(role = Role.Button, onClick = onDownloadMore)
                        .testTag("download_series_more"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(AppIcons.Add, null, Modifier.size(16.dp), tint = AccentInk)
                    Spacer(Modifier.width(4.dp))
                    Text("缓存更多", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Cream)
                        .clickable(role = Role.Button, onClickLabel = "删除整剧", onClick = onDeleteSeries)
                        .testTag("download_series_delete"),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Delete, contentDescription = "删除整剧", tint = StatusWarn, modifier = Modifier.size(18.dp))
                }
            }

            // Secondary queue controls shown only when this series has active / paused / failed tasks
            if (drama.activeCount > 0 || drama.queuedCount > 0 || drama.pausedCount > 0 || drama.failedCount > 0) {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (drama.activeCount > 0 || drama.queuedCount > 0) {
                        QuickActionChip("暂停本剧", AppIcons.Pause, Ink, "download_series_pause", onPauseSeries)
                    } else if (drama.pausedCount > 0) {
                        QuickActionChip("继续本剧", AppIcons.Play, AccentInk, "download_series_resume", onResumeSeries)
                    }
                    if (drama.failedCount > 0) {
                        QuickActionChip("重试失败(${drama.failedCount})", AppIcons.Refresh, StatusWarn, "download_series_retry", onRetryFailed)
                    }
                }
            }
        }
    }
}

@Composable
private fun ViewModePill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    contentDescription: String,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(if (selected) CardSurface else Color.Transparent)
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = if (selected) AccentInk else Muted, modifier = Modifier.size(15.dp))
    }
}

@Composable
private fun QuickActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(CardSurface)
            .border(1.dp, Line, CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(icon, null, Modifier.size(13.dp), tint = tint)
        Text(label, color = tint, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@Composable
private fun StorageSummaryFooter(
    cachedBytes: Long,
    availableBytes: Long?,
    bottomClearance: androidx.compose.ui.unit.Dp,
) {
    val ratio = if (availableBytes != null && availableBytes + cachedBytes > 0L) {
        (cachedBytes.toDouble() / (availableBytes + cachedBytes).toDouble()).toFloat().coerceIn(0.015f, 1f)
    } else null
    val label = buildString {
        append("已缓存 ${CacheStorage.formatBytes(cachedBytes)}")
        if (availableBytes != null) append("  ·  手机可用 ${CacheStorage.formatBytes(availableBytes)}")
    }
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 10.dp + bottomClearance)
            .clip(RoundedCornerShape(14.dp))
            .background(CardSurface)
            .border(1.dp, Line.copy(alpha = 0.7f), RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(AppIcons.Storage, null, Modifier.size(14.dp), tint = Muted)
                Text(label, color = Muted, fontSize = 11.sp)
            }
        }
        if (ratio != null && cachedBytes > 0L) {
            LinearProgressIndicator(
                progress = { ratio },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = Orange,
                trackColor = Cream,
                gapSize = 0.dp,
                drawStopIndicator = {},
            )
        }
    }
}

@Composable
private fun BatchEditFooter(
    selectedCount: Int,
    allSelected: Boolean,
    unitLabel: String,
    bottomClearance: androidx.compose.ui.unit.Dp,
    onToggleAll: () -> Unit,
    onDelete: () -> Unit,
) {
    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 12.dp + bottomClearance)
            .border(1.dp, Line, RoundedCornerShape(16.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            TextButton(onClick = onToggleAll, modifier = Modifier.testTag("downloads_batch_select_all")) {
                Text(if (allSelected) "取消全选" else "全选", color = Ink, fontSize = 13.sp)
            }
            Button(
                enabled = selectedCount > 0,
                onClick = onDelete,
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = StatusWarn, contentColor = Color.White),
                modifier = Modifier.testTag("downloads_batch_delete"),
            ) {
                Text("删除所选 ($selectedCount $unitLabel)", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

private class DramaDownloads(val id: String, tasks: List<OfflineDownload>) {
    val latestDetail: DramaDetail = tasks.last().series
    val title = latestDetail.title
    val cover = tasks.lastOrNull { it.series.cover.isNotBlank() }?.series?.cover.orEmpty()
    val tasks = tasks.sortedBy { it.episode.index }
    val episodeCount = (latestDetail.episodes + tasks.map(OfflineDownload::episode)).distinctBy(Episode::id).size
    val completedCount = tasks.filter { it.state == DownloadState.COMPLETED }.distinctBy { it.episode.id }.size
    val completedBytes = tasks.filter { it.state == DownloadState.COMPLETED }.sumOf { it.bytes }
    val activeCount = tasks.count { it.state == DownloadState.DOWNLOADING }
    val queuedCount = tasks.count { it.state == DownloadState.QUEUED }
    val pausedCount = tasks.count { it.state == DownloadState.PAUSED }
    val failedCount = tasks.count { it.state == DownloadState.FAILED }
    val totalSpeedBytesPerSec = tasks.filter { it.state == DownloadState.DOWNLOADING }.sumOf { it.speedBytesPerSec }
    val latestCreatedAt = tasks.maxOfOrNull { it.createdAt } ?: 0L
    val aggregateProgress: Float? = if (activeCount == 0 && queuedCount == 0) null else {
        val total = tasks.size.coerceAtLeast(1)
        val doneWeight = tasks.sumOf {
            when (it.state) {
                DownloadState.COMPLETED -> 1.0
                DownloadState.DOWNLOADING -> (it.progress ?: 0f).toDouble().coerceIn(0.0, 1.0)
                else -> 0.0
            }
        }
        (doneWeight / total).toFloat().coerceIn(0f, 1f)
    }

    private val stateCounts = tasks.groupingBy(OfflineDownload::state).eachCount()
    val hasFailures = failedCount > 0
    val status = buildString {
        val parts = listOf(
            DownloadState.DOWNLOADING,
            DownloadState.QUEUED,
            DownloadState.PAUSED,
            DownloadState.FAILED,
            DownloadState.CANCELLED,
        ).mapNotNull { state -> stateCounts[state]?.let { "${state.title()} $it" } }
        append(parts.joinToString(" · "))
        val speed = formatDownloadSpeed(totalSpeedBytesPerSec)
        if (speed.isNotEmpty()) {
            if (isNotEmpty()) append(" · ")
            append(speed)
        }
    }
}

@Composable
private fun DownloadDramaCard(
    drama: DramaDownloads,
    editing: Boolean,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onOpen: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(18.dp)
    val action = if (onOpen == null) Modifier else Modifier.clickable(role = Role.Button, onClick = onOpen)
    Surface(
        modifier
            .fillMaxWidth()
            .clip(shape)
            .then(action)
            .border(1.dp, if (editing && checked) Orange else Line, shape),
        shape = shape,
        color = CardSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (editing) {
                SelectionCircle(checked)
            }
            Cover(
                drama.cover,
                drama.title,
                Modifier
                    .width(64.dp)
                    .aspectRatio(DramaPosterRatio)
                    .clip(RoundedCornerShape(11.dp))
                    .testTag("download_cover_${drama.id}"),
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    drama.title,
                    color = Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeLabel = if (drama.completedBytes > 0L) " · ${CacheStorage.formatBytes(drama.completedBytes)}" else ""
                Text("已下载 ${drama.completedCount}/${drama.episodeCount} 集$sizeLabel", color = Muted, fontSize = 12.sp)
                val ratio = drama.aggregateProgress ?: if (drama.episodeCount > 0) {
                    (drama.completedCount.toFloat() / drama.episodeCount.toFloat()).coerceIn(0f, 1f)
                } else 0f
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = if (drama.activeCount > 0) Orange else StatusOk.copy(alpha = 0.85f),
                    trackColor = Cream,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                )
                if (drama.status.isNotEmpty()) {
                    Text(
                        drama.status,
                        color = when {
                            drama.hasFailures -> StatusWarn
                            drama.activeCount > 0 -> AccentInk
                            else -> Muted
                        },
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (onOpen != null && !editing) {
                Icon(AppIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(20.dp))
            }
        }
    }
}

@Composable
private fun SelectionCircle(checked: Boolean) {
    Box(
        Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (checked) Orange else Color.Transparent)
            .border(1.5.dp, if (checked) Orange else Muted.copy(alpha = 0.5f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Icon(AppIcons.Check, contentDescription = null, tint = OnOrange, modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun CompletedEpisodeRow(
    item: OfflineDownload,
    isPlaying: Boolean,
    editing: Boolean,
    checked: Boolean,
    onToggleSelect: () -> Unit,
    onPlay: () -> Unit,
    onDelete: () -> Unit,
) {
    val rowClick = when {
        editing -> Modifier.clickable(onClick = onToggleSelect)
        !isPlaying -> Modifier.clickable(role = Role.Button, onClick = onPlay)
        else -> Modifier
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_task_${item.id}")
            .then(rowClick)
            .background(if (isPlaying) SoftOrange.copy(alpha = 0.45f) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (editing) {
            SelectionCircle(checked)
        } else {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(if (isPlaying) Orange else Cream),
                contentAlignment = Alignment.Center,
            ) {
                if (isPlaying) {
                    Icon(AppIcons.PlayFilled, contentDescription = "正在播放", tint = OnOrange, modifier = Modifier.size(18.dp))
                } else {
                    Text(
                        item.episode.index.toString().padStart(2, '0'),
                        color = Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "第 ${item.episode.index} 集",
                    color = if (isPlaying) AccentInk else Ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (isPlaying) {
                    Box(
                        Modifier
                            .clip(CircleShape)
                            .background(Orange.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("播放中", color = AccentInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (item.quality.isNotBlank()) {
                    MetaTagChip(downloadQualityLabel(item.quality))
                }
                MetaTagChip(item.format.label)
                if (item.bytes > 0L) {
                    Text(CacheStorage.formatBytes(item.bytes), color = Muted, fontSize = 12.sp)
                }
            }
        }

        if (!editing) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (!isPlaying) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Cream)
                            .clickable(role = Role.Button, onClickLabel = "删除第 ${item.episode.index} 集", onClick = onDelete),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Delete, contentDescription = "删除", tint = Muted, modifier = Modifier.size(15.dp))
                    }
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(SoftOrange)
                            .clickable(role = Role.Button, onClickLabel = "播放第 ${item.episode.index} 集", onClick = onPlay),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.PlayFilled, contentDescription = "播放", tint = AccentInk, modifier = Modifier.size(15.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun MetaTagChip(text: String) {
    Box(
        Modifier
            .clip(RoundedCornerShape(5.dp))
            .background(Cream)
            .padding(horizontal = 5.dp, vertical = 1.dp),
    ) {
        Text(text, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun CompletedEpisodeGridTile(
    item: OfflineDownload,
    isPlaying: Boolean,
    editing: Boolean,
    checked: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val highlighted = isPlaying || (editing && checked)
    Surface(
        shape = shape,
        color = if (highlighted) SoftOrange else CardSurface,
        modifier = modifier
            .testTag("download_task_${item.id}")
            .clip(shape)
            .clickable(role = Role.Button, onClick = onClick)
            .border(1.dp, if (highlighted) Orange else Line, shape),
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp, horizontal = 6.dp), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "第 ${item.episode.index} 集",
                    color = if (highlighted) AccentInk else Ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
                Text(
                    if (isPlaying) "播放中" else if (item.bytes > 0L) CacheStorage.formatBytes(item.bytes) else item.format.label,
                    color = if (isPlaying) AccentInk else Muted,
                    fontSize = 10.sp,
                    maxLines = 1,
                )
            }
            if (editing) {
                Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
                    SelectionCircle(checked)
                }
            }
        }
    }
}

@Composable
private fun ActiveDownloadTaskRow(
    item: OfflineDownload,
    editing: Boolean,
    checked: Boolean,
    onToggleSelect: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = item.state == DownloadState.DOWNLOADING
    val progress = item.progress?.takeIf(Float::isFinite)?.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(16.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_task_${item.id}")
            .clip(shape)
            .then(if (editing) Modifier.clickable(onClick = onToggleSelect) else Modifier)
            .border(1.dp, if (editing && checked) Orange else Line, shape),
        shape = shape,
        color = CardSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (editing) {
                SelectionCircle(checked)
            } else {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(if (item.state == DownloadState.FAILED) StatusWarn.copy(alpha = 0.12f) else SoftOrange),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        item.episode.index.toString().padStart(2, '0'),
                        color = if (item.state == DownloadState.FAILED) StatusWarn else AccentInk,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("第 ${item.episode.index} 集", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    val statusLabel = when {
                        active && progress != null -> "${item.stage.ifEmpty { "下载中" }} ${(progress * 100).roundToInt()}%"
                        active -> item.stage.ifEmpty { "准备中" }
                        else -> item.state.title()
                    }
                    Text(
                        statusLabel,
                        color = when (item.state) {
                            DownloadState.FAILED -> StatusWarn
                            DownloadState.PAUSED, DownloadState.CANCELLED -> Muted
                            else -> AccentInk
                        },
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                }

                if (active) {
                    if (progress == null) {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            color = Orange,
                            trackColor = Cream,
                            gapSize = 0.dp,
                        )
                    } else {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            color = Orange,
                            trackColor = Cream,
                            gapSize = 0.dp,
                            drawStopIndicator = {},
                        )
                    }
                }

                val metaParts = buildList {
                    if (item.quality.isNotBlank()) add(downloadQualityLabel(item.quality))
                    add(item.format.label)
                    if (active && item.totalBytes > 0L) {
                        add("${CacheStorage.formatBytes(item.downloadedBytes)} / ${CacheStorage.formatBytes(item.totalBytes)}")
                    }
                    if (active && item.speedBytesPerSec > 0L) add(formatDownloadSpeed(item.speedBytesPerSec))
                }
                Text(metaParts.joinToString(" · "), color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

                val feedback = item.error ?: if (item.state == DownloadState.FAILED) "下载失败，请重试。" else null
                feedback?.let { Text(it, color = StatusWarn, fontSize = 11.sp) }
            }

            if (!editing) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    when (item.state) {
                        DownloadState.QUEUED, DownloadState.DOWNLOADING -> {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(SoftOrange)
                                    .clickable(role = Role.Button, onClickLabel = "暂停", onClick = onPause),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Pause, contentDescription = "暂停", tint = AccentInk, modifier = Modifier.size(16.dp)) }
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Cream)
                                    .clickable(role = Role.Button, onClickLabel = "取消", onClick = onCancel),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Close, contentDescription = "取消", tint = Muted, modifier = Modifier.size(15.dp)) }
                        }
                        DownloadState.PAUSED -> {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(SoftOrange)
                                    .clickable(role = Role.Button, onClickLabel = "继续", onClick = onResume),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.PlayFilled, contentDescription = "继续", tint = AccentInk, modifier = Modifier.size(15.dp)) }
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Cream)
                                    .clickable(role = Role.Button, onClickLabel = "移除", onClick = onDelete),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Delete, contentDescription = "移除", tint = Muted, modifier = Modifier.size(15.dp)) }
                        }
                        DownloadState.FAILED, DownloadState.CANCELLED -> {
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(SoftOrange)
                                    .clickable(role = Role.Button, onClickLabel = "重试", onClick = onRetry),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Refresh, contentDescription = "重试", tint = AccentInk, modifier = Modifier.size(16.dp)) }
                            Box(
                                Modifier.size(32.dp).clip(CircleShape).background(Cream)
                                    .clickable(role = Role.Button, onClickLabel = "移除", onClick = onDelete),
                                contentAlignment = Alignment.Center,
                            ) { Icon(AppIcons.Delete, contentDescription = "移除", tint = Muted, modifier = Modifier.size(15.dp)) }
                        }
                        DownloadState.COMPLETED -> {}
                    }
                }
            }
        }
    }
}

@Composable
internal fun DownloadSettingsScreen(manager: OfflineDownloadManager, onBack: () -> Unit) {
    val context = LocalContext.current
    val settings by manager.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val navClearance = LocalNavClearance.current
    val availableBytes = remember { availableDeviceStorageBytes(context) }

    var formatOpen by rememberSaveable { mutableStateOf(false) }
    var formatPending by remember { mutableStateOf(false) }
    var formatError by rememberSaveable { mutableStateOf<String?>(null) }
    var directoryPending by remember { mutableStateOf(false) }
    var directoryError by rememberSaveable { mutableStateOf<String?>(null) }

    fun changeDirectory(uri: Uri?, sharedDownloads: Boolean = false) {
        directoryPending = true
        directoryError = null
        scope.launch {
            try {
                manager.setDirectory(uri, sharedDownloads)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                directoryError = error.localizedMessage ?: "无法写入此目录，请选择其他文件夹。"
            } finally {
                directoryPending = false
            }
        }
    }
    val directoryPicker = rememberLauncherForActivityResult(OpenLocalDownloadDirectory) { uri ->
        if (uri != null) changeDirectory(uri)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .testTag("download_settings_screen")
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp + navClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PageHeader("下载设置", "返回软件设置", "download_settings_back", onBack)

        // Network & Concurrency
        DownloadCard {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(AppIcons.Wifi, null, Modifier.size(20.dp), tint = AccentInk)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("仅 Wi-Fi 下载", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("使用移动网络时自动暂停任务，避免消耗流量", color = Muted, fontSize = 12.sp)
                }
                Switch(
                    checked = settings.wifiOnly,
                    onCheckedChange = { checked -> scope.launch { runCatching { manager.setWifiOnly(checked) } } },
                    modifier = Modifier.testTag("download_wifi_only"),
                    colors = SwitchDefaults.colors(checkedThumbColor = OnOrange, checkedTrackColor = Orange),
                )
            }
            HorizontalDivider(color = Line.copy(alpha = 0.6f), modifier = Modifier.padding(vertical = 4.dp))
            Text("同时下载任务数", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Cream)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                listOf(1 to "1 集", 2 to "2 集（推荐）", 3 to "3 集").forEach { (count, label) ->
                    val selected = settings.maxConcurrent == count
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) CardSurface else Color.Transparent)
                            .clickable { scope.launch { runCatching { manager.setMaxConcurrent(count) } } }
                            .padding(vertical = 8.dp)
                            .testTag("download_concurrent_$count"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(label, color = if (selected) AccentInk else Muted, fontSize = 12.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
        }

        // Default Download Quality
        DownloadCard {
            Text("默认下载画质", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("选集缓存时默认选用该画质，也可在选集面板临时调整", color = Muted, fontSize = 12.sp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Cream)
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                DownloadQualityOptions.forEach { option ->
                    val selected = settings.defaultQuality == option
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .background(if (selected) CardSurface else Color.Transparent)
                            .clickable { scope.launch { runCatching { manager.setDefaultQuality(option) } } }
                            .padding(vertical = 8.dp)
                            .testTag("download_quality_${option.ifEmpty { "auto" }}"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            downloadQualityLabel(option),
                            color = if (selected) AccentInk else Muted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        )
                    }
                }
            }
        }

        // Directory Card
        DownloadCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(AppIcons.Folder, null, Modifier.size(18.dp), tint = AccentInk)
                Text("保存目录", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            Text(settings.directoryName, color = Ink, fontSize = 13.sp, modifier = Modifier.testTag("download_directory_name"))
            val privateStorage = settings.directoryUri == null && !settings.sharedDownloads
            val notice = if (privateStorage) "新缓存不显示在相册中，卸载应用时会一并删除。原有文件保留在原目录。"
                else "按剧名新建子文件夹，视频可能出现在相册中。"
            Text(notice, color = Muted, fontSize = 12.sp)
            availableBytes?.let { Text("手机剩余可用 ${CacheStorage.formatBytes(it)}", color = Muted, fontSize = 12.sp) }
            directoryError?.let { Text(it, color = StatusWarn, fontSize = 12.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(
                    enabled = !directoryPending,
                    modifier = Modifier.testTag("download_change_directory"),
                    onClick = {
                        directoryError = null
                        try {
                            directoryPicker.launch(settings.directoryUri?.let(Uri::parse))
                        } catch (_: ActivityNotFoundException) {
                            directoryError = "当前设备没有可用的文件夹选择器。"
                        }
                    },
                ) { Text(if (directoryPending) "正在校验目录…" else "选择文件夹", color = AccentInk) }
                if (!settings.sharedDownloads) {
                    TextButton(
                        enabled = !directoryPending,
                        modifier = Modifier.testTag("download_use_shared"),
                        onClick = { changeDirectory(null, sharedDownloads = true) },
                    ) { Text("公共下载目录", color = AccentInk) }
                }
                if (!privateStorage) {
                    TextButton(
                        enabled = !directoryPending,
                        modifier = Modifier.testTag("download_use_private"),
                        onClick = { changeDirectory(null) },
                    ) { Text("恢复私有", color = Muted) }
                }
            }
        }

        // Format Card
        DownloadCard {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("封装格式", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text("推荐使用 MP4，兼容全部画质与设备播放器", color = Muted, fontSize = 12.sp)
                }
                TextButton(onClick = { formatError = null; formatOpen = true }, modifier = Modifier.testTag("download_choose_format")) {
                    Text(settings.format.label, color = AccentInk, fontWeight = FontWeight.SemiBold)
                    Icon(AppIcons.ExpandMore, null, modifier = Modifier.padding(start = 2.dp).size(18.dp), tint = AccentInk)
                }
            }
        }

        Text("修改目录、画质或格式后，新加入的下载任务会使用新的设置。", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
    }

    if (formatOpen) {
        AlertDialog(
            onDismissRequest = { if (!formatPending) formatOpen = false },
            title = { Text("选择封装格式") },
            text = {
                Column(Modifier.selectableGroup()) {
                    formatError?.let { Text(it, color = StatusWarn, fontSize = 13.sp) }
                    DownloadFormat.entries.filter { it == DownloadFormat.MP4 || android.os.Build.VERSION.SDK_INT >= 26 }.forEach { format ->
                        val selected = settings.format == format
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("download_format_${format.name}")
                                .selectable(selected = selected, enabled = !formatPending, role = Role.RadioButton, onClick = {
                                    formatPending = true
                                    formatError = null
                                    scope.launch {
                                        try {
                                            manager.setFormat(format)
                                            formatOpen = false
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            formatError = "无法保存文件格式，请重试。"
                                        } finally {
                                            formatPending = false
                                        }
                                    }
                                })
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = !formatPending)
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(format.label, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    if (format == DownloadFormat.MP4) "推荐 · 原画直出，支持 H.264 与 H.265"
                                    else "兼容旧设备 · 仅支持 H.264 片源",
                                    color = Muted,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(enabled = !formatPending, onClick = { formatOpen = false }) { Text("取消") } },
        )
    }
}

private object OpenLocalDownloadDirectory : ActivityResultContracts.OpenDocumentTree() {
    override fun createIntent(context: Context, input: Uri?): Intent =
        super.createIntent(context, input).putExtra(Intent.EXTRA_LOCAL_ONLY, true)
}

@Composable
private fun DownloadCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    Surface(modifier.fillMaxWidth().border(1.dp, Line, shape), shape = shape, color = CardSurface) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

private fun DownloadState.title(): String = when (this) {
    DownloadState.QUEUED -> "排队中"
    DownloadState.DOWNLOADING -> "下载中"
    DownloadState.PAUSED -> "已暂停"
    DownloadState.COMPLETED -> "已完成"
    DownloadState.FAILED -> "下载失败"
    DownloadState.CANCELLED -> "已取消"
}
