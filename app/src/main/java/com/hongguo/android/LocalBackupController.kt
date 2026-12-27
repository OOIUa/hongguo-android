// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.ContentResolver
import android.net.Uri
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class BackupPreview(
    val backup: LocalBackup,
    val newFavorites: Int,
    val newHistory: Int,
    val newReservations: Int,
) {
    val hasNewEntries get() = newFavorites + newHistory + newReservations > 0
}

internal data class BackupUiState(
    val busy: Boolean = false,
    val message: String? = null,
    val preview: BackupPreview? = null,
)

/** The chosen file is read once. Confirmation applies exactly the inspected data, even after rotation. */
internal class LocalBackupController(
    private val model: HongguoViewModel,
    private val library: LibraryStore,
) {
    private val application = model.getApplication<HongguoApplication>()
    private val reservations = application.localReservations
    private val mutable = MutableStateFlow(BackupUiState())
    val state = mutable.asStateFlow()

    private fun run(message: String, failure: String, block: suspend () -> BackupUiState) {
        if (mutable.value.busy) return
        mutable.value = BackupUiState(busy = true, message = message)
        model.viewModelScope.launch {
            mutable.value = try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                BackupUiState(message = failure)
            }
        }
    }

    fun export(uri: Uri) = run("正在导出…", "导出失败，请检查本机记录和保存位置后重试。") {
        val settings = BackupSettings(model.state.value)
        withContext(Dispatchers.IO) {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val data = LocalBackup(library.deviceForBackup(), reservations.entriesForBackup(), settings)
            val bytes = data.encode()
            checkNotNull(application.contentResolver.openOutputStream(uri, "wt")).use { it.write(bytes) }
            BackupUiState(message = "已导出预约 ${data.reservations.size} 条、收藏 ${data.library.favorites.size} 条、" +
                "历史 ${data.library.history.size} 条及常用设置。")
        }
    }

    fun inspect(uri: Uri) = run("正在读取…", "读取失败，请选择本应用导出的有效备份（不超过 8 MB）。") {
        withContext(Dispatchers.IO) {
            require(uri.scheme == ContentResolver.SCHEME_CONTENT)
            val data = checkNotNull(application.contentResolver.openInputStream(uri)).use { LocalBackup.read(it) }
            val guest = library.deviceForBackup()
            val device = reservations.entriesForBackup()
            val merged = guest.addMissingFrom(data.library)
            BackupUiState(preview = BackupPreview(data, merged.favorites.size - guest.favorites.size,
                merged.history.size - guest.history.size, device.addMissingFrom(data.reservations).size - device.size))
        }
    }

    fun cancel() {
        if (!mutable.value.busy) mutable.value = BackupUiState()
    }

    fun confirm(restoreSettings: Boolean) {
        val data = mutable.value.preview?.backup ?: return
        run("正在导入…", "导入未完成。已保存的记录会保留，请检查可用空间后重新导入。") {
            val message = withContext(Dispatchers.IO) {
                // Recheck capacity and duplicates inside each store's lock, never replace a stale snapshot.
                val added = reservations.restoreMissing(data.reservations)
                val (favorites, history) = library.restoreMissing(data.library)
                "新增预约 ${added} 条、收藏 ${favorites} 条、历史 ${history} 条。"
            }
            if (restoreSettings) data.settings.applyTo(model)
            BackupUiState(message = message + if (restoreSettings) "已恢复常用设置。" else "")
        }
    }
}
