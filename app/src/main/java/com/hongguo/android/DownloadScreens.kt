package com.hongguo.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
internal fun DownloadEpisodePicker(
    detail: DramaDetail,
    quality: String,
    manager: OfflineDownloadManager,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by manager.settings.collectAsStateWithLifecycle()
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val existing = remember(detail.id, downloads, settings.format) {
        downloads.filter { it.series.id == detail.id && it.format == settings.format }.associateBy { it.episode.id }
    }
    val available = detail.episodes.filter { it.id !in existing }
    var selectedIds by rememberSaveable(detail.id) { mutableStateOf<List<String>>(emptyList()) }
    var submitting by remember { mutableStateOf(false) }
    var error by rememberSaveable(detail.id) { mutableStateOf<String?>(null) }
    val selection = available.filter { it.id in selectedIds }

    AlertDialog(
        onDismissRequest = { if (!submitting) onDismiss() },
        title = { Text("选择要下载的剧集") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${settings.format.label} · ${settings.directoryName}", color = Muted, fontSize = 13.sp)
                error?.let { Text(it, color = StatusWarn, fontSize = 13.sp) }
                if (available.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("已选 ${selection.size} 集", modifier = Modifier.weight(1f), color = Ink, fontSize = 13.sp)
                        val allSelected = selection.size == available.size
                        TextButton(
                            enabled = !submitting,
                            onClick = { selectedIds = if (allSelected) emptyList() else available.map(Episode::id) },
                            modifier = Modifier.testTag("download_select_all"),
                        ) { Text(if (allSelected) "清空选择" else "全选") }
                    }
                } else {
                    Text("这些剧集已有下载记录，可在下载管理中查看。", color = Muted, fontSize = 13.sp)
                }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(60.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    gridItems(detail.episodes, key = Episode::id) { episode ->
                        val task = existing[episode.id]
                        val selected = task == null && episode.id in selectedIds
                        val shape = RoundedCornerShape(8.dp)
                        Surface(shape = shape, color = if (selected) SoftOrange else Cream) {
                            Column(
                                modifier = Modifier.testTag("download_select_episode_${episode.index}").clip(shape)
                                    .toggleable(
                                        value = selected, enabled = task == null && !submitting, role = Role.Checkbox,
                                        onValueChange = { checked ->
                                            selectedIds = if (checked) selectedIds + episode.id else selectedIds - episode.id
                                        },
                                    )
                                    .semantics { contentDescription = "第 ${episode.index} 集" }
                                    .heightIn(min = 44.dp).padding(vertical = 5.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Text(episode.index.toString(), color = if (selected) AccentInk else Ink, fontSize = 15.sp)
                                if (task != null) Text(task.state.title(), color = Muted, fontSize = 10.sp, maxLines = 1)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = selection.isNotEmpty() && !submitting,
                modifier = Modifier.testTag("download_enqueue"),
                onClick = {
                    submitting = true
                    error = null
                    scope.launch {
                        try {
                            val count = manager.enqueue(detail, selection, quality)
                            val message = if (count > 0) "已将 $count 集加入下载队列" else "所选剧集已有下载记录"
                            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            error = "无法保存下载任务，请检查设备存储空间后重试。"
                        } finally {
                            submitting = false
                        }
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = OnOrange),
            ) { Text("开始下载") }
        },
        dismissButton = { TextButton(enabled = !submitting, onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
internal fun DownloadManagerScreen(
    manager: OfflineDownloadManager,
    activeDownloadId: String?,
    onPlay: (OfflineDownload) -> Unit,
    onBack: () -> Unit,
) {
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val errorNotice by manager.errorNotice.collectAsStateWithLifecycle()
    val navClearance = LocalNavClearance.current
    var deleteId by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.fillMaxSize().testTag("downloads_screen").padding(horizontal = 16.dp)) {
        PageHeader("下载管理", "返回我的", "downloads_back", onBack)
        errorNotice?.let { message ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(message, modifier = Modifier.weight(1f).testTag("download_manager_error"), color = StatusWarn, fontSize = 13.sp)
                TextButton(onClick = manager::clearErrorNotice) { Text("关闭") }
            }
        }
        if (downloads.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(AppIcons.VideoLibrary, null, Modifier.size(40.dp), tint = Muted)
                    Text("暂无下载", color = Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("可在剧集详情的选集区域下载视频", color = Muted, fontSize = 13.sp)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp + navClearance),
            ) {
                items(downloads, key = OfflineDownload::id) { item ->
                    DownloadTaskRow(
                        item = item,
                        isPlaying = item.id == activeDownloadId,
                        onPlay = { onPlay(item) },
                        onRetry = { manager.retry(item.id) },
                        onCancel = { manager.cancel(item.id) },
                        onDelete = { deleteId = item.id },
                    )
                }
            }
        }
    }
    val pendingDelete = downloads.firstOrNull { it.id == deleteId && it.id != activeDownloadId }
    if (pendingDelete != null) {
        val completed = pendingDelete.state == DownloadState.COMPLETED
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text(if (completed) "删除下载的视频？" else "移除下载记录？") },
            text = { Text("《${pendingDelete.series.title}》第 ${pendingDelete.episode.index} 集") },
            confirmButton = {
                TextButton(onClick = {
                    manager.delete(pendingDelete.id)
                    deleteId = null
                }) { Text("删除", color = StatusWarn) }
            },
            dismissButton = { TextButton(onClick = { deleteId = null }) { Text("取消") } },
        )
    }
}

@Composable
private fun DownloadTaskRow(
    item: OfflineDownload,
    isPlaying: Boolean,
    onPlay: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
) {
    val active = item.state == DownloadState.DOWNLOADING
    val progress = item.progress?.takeIf(Float::isFinite)?.coerceIn(0f, 1f)
    DownloadCard(Modifier.testTag("download_task_${item.id}")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(item.series.title, Modifier.weight(1f), color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                if (active && progress != null) "下载中 ${(progress * 100).roundToInt()}%" else item.state.title(),
                color = when (item.state) {
                    DownloadState.COMPLETED -> StatusOk
                    DownloadState.FAILED -> StatusWarn
                    DownloadState.CANCELLED -> Muted
                    else -> AccentInk
                },
                fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
        val size = if (item.bytes > 0L) " · ${CacheStorage.formatBytes(item.bytes)}" else ""
        Text("第 ${item.episode.index} 集 · ${item.format.label}$size", color = Muted, fontSize = 13.sp)
        if (item.state == DownloadState.COMPLETED && item.fileName.isNotBlank()) {
            Text(item.fileName, color = Muted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (active) {
            if (progress == null) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Orange, trackColor = Line)
            else LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Orange, trackColor = Line)
        }
        val feedback = item.error ?: if (item.state == DownloadState.FAILED) "下载失败，请重试。" else null
        feedback?.let { Text(it, color = StatusWarn, fontSize = 13.sp) }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            when (item.state) {
                DownloadState.QUEUED, DownloadState.DOWNLOADING -> TextButton(onClick = onCancel) { Text("取消下载") }
                DownloadState.COMPLETED -> {
                    TextButton(enabled = !isPlaying, onClick = onDelete) { Text("删除") }
                    TextButton(enabled = !isPlaying, onClick = onPlay) { Text(if (isPlaying) "正在播放" else "播放") }
                }
                DownloadState.FAILED, DownloadState.CANCELLED -> {
                    TextButton(onClick = onDelete) { Text("移除") }
                    TextButton(onClick = onRetry) { Text("重试") }
                }
            }
        }
    }
}

@Composable
internal fun DownloadSettingsScreen(manager: OfflineDownloadManager, onBack: () -> Unit) {
    val settings by manager.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val navClearance = LocalNavClearance.current
    var formatOpen by rememberSaveable { mutableStateOf(false) }
    var formatPending by remember { mutableStateOf(false) }
    var formatError by rememberSaveable { mutableStateOf<String?>(null) }
    var directoryPending by remember { mutableStateOf(false) }
    var directoryError by rememberSaveable { mutableStateOf<String?>(null) }

    fun changeDirectory(uri: Uri?) {
        directoryPending = true
        directoryError = null
        scope.launch {
            try {
                manager.setDirectory(uri)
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
        modifier = Modifier.fillMaxSize().testTag("download_settings_screen").verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, bottom = 24.dp + navClearance),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        PageHeader("下载设置", "返回软件设置", "download_settings_back", onBack)
        DownloadCard {
            Text("保存目录", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(settings.directoryName, color = Muted, fontSize = 14.sp, modifier = Modifier.testTag("download_directory_name"))
            directoryError?.let { Text(it, color = StatusWarn, fontSize = 13.sp) }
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
                ) { Text(if (directoryPending) "正在校验目录…" else "选择文件夹") }
                if (settings.directoryUri != null) {
                    TextButton(enabled = !directoryPending, onClick = { changeDirectory(null) }) { Text("恢复默认") }
                }
            }
        }
        DownloadCard {
            Text("文件格式", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { formatError = null; formatOpen = true }, modifier = Modifier.testTag("download_choose_format")) {
                Text(settings.format.label, color = AccentInk)
                Icon(AppIcons.ExpandMore, null, modifier = Modifier.padding(start = 4.dp).size(18.dp), tint = AccentInk)
            }
        }
        Text("修改目录或格式后，新加入的下载会使用新的设置。", color = Muted, fontSize = 13.sp)
    }
    if (formatOpen) {
        AlertDialog(
            onDismissRequest = { if (!formatPending) formatOpen = false },
            title = { Text("选择文件格式") },
            text = {
                Column(Modifier.selectableGroup()) {
                    formatError?.let { Text(it, color = StatusWarn, fontSize = 13.sp) }
                    DownloadFormat.entries.forEach { format ->
                        val selected = settings.format == format
                        Row(
                            modifier = Modifier.fillMaxWidth().testTag("download_format_${format.name}")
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
                                .heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            RadioButton(selected = selected, onClick = null, enabled = !formatPending)
                            Text(format.label)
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
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp), content = content)
    }
}

private fun DownloadState.title(): String = when (this) {
    DownloadState.QUEUED -> "排队中"
    DownloadState.DOWNLOADING -> "下载中"
    DownloadState.COMPLETED -> "已完成"
    DownloadState.FAILED -> "下载失败"
    DownloadState.CANCELLED -> "已取消"
}
