// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun LocalBackupPanel(controller: LocalBackupController) {
    val state by controller.state.collectAsStateWithLifecycle()
    val create = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) {
        if (it != null) controller.export(it)
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) controller.inspect(it)
    }
    var pickerError by rememberSaveable { mutableStateOf(false) }
    fun choose(launch: () -> Unit) {
        pickerError = false
        try { launch() } catch (_: Exception) { pickerError = true }
    }

    val shape = RoundedCornerShape(18.dp)
    Surface(shape = shape, color = CardSurface, modifier = Modifier.fillMaxWidth().border(1.dp, Line, shape)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("本机备份与恢复", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("备份本机预约、收藏、游客观看历史与续播进度，以及常用设置。不含账号、云端记录或下载视频。" +
                "文件为明文，请妥善保管。", color = Muted, fontSize = 12.sp, lineHeight = 19.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { choose { open.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) } },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f).testTag("storage_backup_import"),
                ) { Text("导入备份") }
                Button(
                    onClick = {
                        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(Date())
                        choose { create.launch("hongguo-${stamp}.json") }
                    },
                    enabled = !state.busy,
                    modifier = Modifier.weight(1f).testTag("storage_backup_export"),
                ) { Text("导出备份") }
            }
            val feedback = if (pickerError) "无法打开系统文件选择器，请检查文件管理器是否可用。" else state.message
            if (feedback != null) Text(feedback, color = Ink, fontSize = 13.sp, lineHeight = 19.sp,
                modifier = Modifier.testTag("storage_backup_status"))
        }
    }
    state.preview?.let { BackupConfirmation(it, controller::cancel, controller::confirm) }
}

@Composable
internal fun BackupConfirmation(preview: BackupPreview, onDismiss: () -> Unit, onConfirm: (Boolean) -> Unit) {
    val backup = preview.backup
    var settings by rememberSaveable(backup.createdAt) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("合并本机记录？") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val date = SimpleDateFormat("yyyy 年 M 月 d 日 HH:mm", Locale.getDefault()).format(Date(backup.createdAt))
                Text("备份时间　$date")
                Text("本机预约 ${backup.reservations.size} 条，新增 ${preview.newReservations} 条\n" +
                    "本机收藏 ${backup.library.favorites.size} 条，新增 ${preview.newFavorites} 条\n" +
                    "游客历史 ${backup.library.history.size} 条，新增 ${preview.newHistory} 条")
                Text("保留已有记录，不上传到账号。收藏和历史各限 ${LibraryCodec.MAX_ENTRIES} 条，空间不足时优先导入最近记录。")
                Row(
                    Modifier.fillMaxWidth().testTag("backup_restore_settings")
                        .toggleable(settings, role = Role.Checkbox) { settings = it }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Checkbox(checked = settings, onCheckedChange = null)
                    Text("同时替换主题、倍速、画质、画幅、连播、默认静音、横屏状态常显和弹幕开关")
                }
                if (!preview.hasNewEntries && !settings) Text("没有可新增的本机记录。")
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(settings) }, enabled = preview.hasNewEntries || settings,
                modifier = Modifier.testTag("confirm_backup_import")) { Text("确认导入") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
