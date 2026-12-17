// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.Manifest
import android.content.ContentResolver
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import java.io.File
import java.io.IOException
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

private const val DOWNLOAD_SUBDIRECTORY = "Hongguo"
private const val LEGACY_DOWNLOAD_SUBDIRECTORY = "Honguo"
internal const val DEFAULT_DOWNLOAD_FOLDER = "Download/$DOWNLOAD_SUBDIRECTORY"

internal val legacyDownloadStoragePermissions = arrayOf(
    Manifest.permission.READ_EXTERNAL_STORAGE,
    Manifest.permission.WRITE_EXTERNAL_STORAGE,
)

internal fun hasLegacyDownloadStoragePermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q || legacyDownloadStoragePermissions.all { permission ->
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }

internal fun availableDeviceStorageBytes(context: Context): Long? = runCatching {
    val root = context.applicationContext.filesDir
    StatFs(root.absolutePath).availableBytes
}.getOrNull()

internal class DownloadStorageException(message: String, cause: Throwable? = null) : IOException(message, cause)

internal class SharedDownloadStorage(context: Context) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    fun checkAvailable() {
        if (!hasLegacyDownloadStoragePermission(app)) {
            throw DownloadStorageException("请授权存储权限后重试，或选择其他下载目录。")
        }
    }

    suspend fun publish(
        record: OfflineDownload,
        output: File,
        track: (String) -> Unit,
        copyToDocument: suspend (File, Uri) -> Unit,
    ): String {
        checkAvailable()
        val names = namesFor(record) ?: throw DownloadStorageException("下载文件名无效。")
        currentCoroutineContext().ensureActive()
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) publishPending(names, record, output, track, copyToDocument)
            else publishLegacy(names, output, track)
        } catch (error: CancellationException) {
            throw error
        } catch (error: DownloadStorageException) {
            throw error
        } catch (error: SecurityException) {
            throw DownloadStorageException("无法写入 $DEFAULT_DOWNLOAD_FOLDER，请检查存储权限后重试。", error)
        } catch (error: IOException) {
            throw DownloadStorageException("无法保存到 $DEFAULT_DOWNLOAD_FOLDER，请检查可用空间后重试。", error)
        } catch (error: IllegalArgumentException) {
            throw DownloadStorageException("系统无法在 $DEFAULT_DOWNLOAD_FOLDER 创建此文件。", error)
        }
    }

    /** Recovers outputs created just before the queue could persist their paths. */
    fun cleanInterrupted(record: OfflineDownload) {
        if (record.state == DownloadState.COMPLETED) return
        val names = namesFor(record) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = downloads()
            for (relativePath in candidateRelativePaths(names)) {
                val selection = "${MediaStore.MediaColumns.OWNER_PACKAGE_NAME} = ? AND ${MediaStore.MediaColumns.RELATIVE_PATH} = ? AND " +
                    "${MediaStore.MediaColumns.IS_PENDING} = 1"
                val args = arrayOf(app.packageName, relativePath)
                val entries = runCatching {
                    queryIncludingPending(collection, selection, args).use { cursor ->
                        buildList { while (cursor.moveToNext()) if (ownedRow(cursor, names)) add(cursor.getLong(0)) }
                    }
                }.getOrDefault(emptyList())
                entries.forEach { id -> runCatching { deleteMedia(ContentUris.withAppendedId(collection, id)) } }
            }
        } else if (hasLegacyDownloadStoragePermission(app)) {
            for (folder in candidateLegacyFolders(names)) {
                val staged = File(folder, names.staged)
                if (ownsLegacyFile(staged, names)) runCatching { Files.deleteIfExists(staged.toPath()) }
            }
        }
    }

    fun remove(record: OfflineDownload, path: String) {
        val names = namesFor(record) ?: throw DownloadStorageException("下载路径无效。")
        if (path.startsWith("content://")) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) throw DownloadStorageException("下载路径无效。")
            val uri = Uri.parse(path)
            val id = uri.lastPathSegment?.toLongOrNull()?.takeIf { it > 0 }
                ?: throw DownloadStorageException("下载路径无效。")
            // MediaProvider can return a Files URI for downloads in a directory with .nomedia.
            val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            if (uri != ContentUris.withAppendedId(downloads(), id) && uri != ContentUris.withAppendedId(files, id)) {
                throw DownloadStorageException("下载路径无效。")
            }
            val found = queryIncludingPending(uri).use { cursor ->
                if (!cursor.moveToFirst()) false else {
                    if (!ownedRow(cursor, names)) throw DownloadStorageException("下载文件不属于此记录。")
                    true
                }
            }
            if (found) deleteMedia(uri)
        } else {
            val file = File(path)
            if (!ownsLegacyFile(file, names) || (!names.matchesPublished(file.name) && file.name != names.staged)) {
                throw DownloadStorageException("下载路径无效。")
            }
            checkAvailable()
            Files.deleteIfExists(file.toPath())
            // Remove empty series subfolder quietly when last file is deleted.
            if (names.subDirectory.isNotEmpty()) {
                val parent = file.parentFile
                if (parent != null && parent.isDirectory && parent.list()?.isEmpty() == true) {
                    runCatching { parent.delete() }
                }
            }
        }
    }

    fun ownsLegacyFile(file: File, record: OfflineDownload): Boolean {
        val names = namesFor(record) ?: return false
        return ownsLegacyFile(file, names) && names.matchesPublished(file.name)
    }

    private fun ownsLegacyFile(file: File, names: DownloadNames): Boolean = runCatching {
        if (!file.isAbsolute || file.canonicalFile != file || Files.isSymbolicLink(file.toPath())) return false
        if (file.exists() && !file.isFile) return false
        val parent = file.parentFile ?: return false
        candidateLegacyFolders(names).any { it == parent }
    }.getOrDefault(false)

    @RequiresApi(29)
    private suspend fun publishPending(
        names: DownloadNames,
        record: OfflineDownload,
        output: File,
        track: (String) -> Unit,
        copyToDocument: suspend (File, Uri) -> Unit,
    ): String {
        val relativePath = primaryRelativePath(names)
        val uri = resolver.insert(downloads(), ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, names.file)
            put(MediaStore.MediaColumns.MIME_TYPE, record.format.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }) ?: throw DownloadStorageException("无法在 $DEFAULT_DOWNLOAD_FOLDER 创建文件。")
        var published = false
        try {
            track(uri.toString())
            currentCoroutineContext().ensureActive()
            copyToDocument(output, uri)
            currentCoroutineContext().ensureActive()
            val values = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            val updated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                resolver.update(uri, values, includePending())
            } else {
                resolver.update(MediaStore.setIncludePending(uri), values, null, null)
            }
            if (updated != 1) throw DownloadStorageException("无法完成 $DEFAULT_DOWNLOAD_FOLDER 中的文件保存。")
            currentCoroutineContext().ensureActive()
            published = true
            return uri.toString()
        } finally {
            if (!published) runCatching { deleteMedia(uri) }
        }
    }

    private suspend fun publishLegacy(names: DownloadNames, output: File, track: (String) -> Unit): String {
        val folder = legacyFolder(DOWNLOAD_SUBDIRECTORY, names.subDirectory)
            ?: throw DownloadStorageException("下载目录不可用。")
        if (!folder.mkdirs() && !folder.isDirectory) throw DownloadStorageException("无法创建 $DEFAULT_DOWNLOAD_FOLDER。")
        val staged = File(folder, names.staged)
        if (!ownsLegacyFile(staged, names)) throw DownloadStorageException("下载路径无效。")
        if (!staged.createNewFile()) throw DownloadStorageException("下载目录中有同名临时文件，请重试。")
        var destination: File? = null
        var reserved = false
        var published = false
        try {
            track(staged.absolutePath)
            val job = currentCoroutineContext()
            runInterruptible(Dispatchers.IO) {
                FileChannel.open(staged.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
                    val sink = Channels.newOutputStream(channel)
                    output.inputStream().use { source ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            job.ensureActive()
                            val count = source.read(buffer)
                            if (count < 0) break
                            sink.write(buffer, 0, count)
                        }
                    }
                    channel.force(true)
                }
            }
            if (staged.length() != output.length()) throw DownloadStorageException("保存的文件不完整，请重试。")
            job.ensureActive()
            val chosen = reserveUniqueLegacyDestination(folder, names)
                ?: throw DownloadStorageException("下载目录中已有过多同名文件。")
            destination = chosen
            reserved = true
            track(chosen.absolutePath)
            Files.move(
                staged.toPath(), chosen.toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING,
            )
            job.ensureActive()
            published = true
            return chosen.absolutePath
        } finally {
            runCatching { Files.deleteIfExists(staged.toPath()) }
            if (reserved && !published) destination?.let { runCatching { Files.deleteIfExists(it.toPath()) } }
        }
    }

    private fun reserveUniqueLegacyDestination(folder: File, names: DownloadNames): File? {
        val stem = names.file.removeSuffix(names.extension)
        for (attempt in 0..99) {
            val candidateName = if (attempt == 0) names.file else "$stem ($attempt)${names.extension}"
            val candidate = File(folder, candidateName)
            if (!ownsLegacyFile(candidate, names)) continue
            if (candidate.createNewFile()) return candidate
        }
        return null
    }

    @RequiresApi(29)
    private fun downloads(): Uri = MediaStore.Downloads.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)

    @RequiresApi(30)
    private fun includePending() = Bundle().apply {
        putInt(MediaStore.QUERY_ARG_MATCH_PENDING, MediaStore.MATCH_INCLUDE)
    }

    @RequiresApi(29)
    private fun queryIncludingPending(uri: Uri, selection: String? = null, args: Array<String>? = null): Cursor {
        val cursor = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            resolver.query(uri, COLUMNS, includePending().apply {
                if (selection != null) putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
                if (args != null) putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, args)
            }, null)
        } else {
            resolver.query(MediaStore.setIncludePending(uri), COLUMNS, selection, args, null)
        }
        return cursor ?: throw DownloadStorageException("无法读取 $DEFAULT_DOWNLOAD_FOLDER 中的文件。")
    }

    @RequiresApi(29)
    private fun deleteMedia(uri: Uri) {
        val removed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) resolver.delete(uri, includePending())
        else resolver.delete(MediaStore.setIncludePending(uri), null, null)
        if (removed == 0 && queryIncludingPending(uri).use { it.moveToFirst() }) {
            throw DownloadStorageException("无法删除已保存的下载文件。")
        }
    }

    private fun ownedRow(cursor: Cursor, names: DownloadNames): Boolean {
        val owner = cursor.getString(1)
        val relative = cursor.getString(2)?.trimEnd('/')?.plus('/') ?: return false
        val display = cursor.getString(3)
        return owner == app.packageName && relative in candidateRelativePaths(names) && names.matchesPublished(display)
    }

    private fun primaryRelativePath(names: DownloadNames): String =
        if (names.subDirectory.isEmpty()) "$DEFAULT_DOWNLOAD_FOLDER/"
        else "$DEFAULT_DOWNLOAD_FOLDER/${names.subDirectory}/"

    private fun candidateRelativePaths(names: DownloadNames): List<String> = buildList {
        add(primaryRelativePath(names))
        if (names.subDirectory.isEmpty()) {
            add("${Environment.DIRECTORY_DOWNLOADS}/$LEGACY_DOWNLOAD_SUBDIRECTORY/")
        }
    }

    private fun candidateLegacyFolders(names: DownloadNames): List<File> = buildList {
        legacyFolder(DOWNLOAD_SUBDIRECTORY, names.subDirectory)?.let(::add)
        if (names.subDirectory.isEmpty()) {
            legacyFolder(LEGACY_DOWNLOAD_SUBDIRECTORY, "")?.let(::add)
        }
    }

    @Suppress("DEPRECATION")
    private fun legacyFolder(rootName: String, subDirectory: String): File? {
        val parent = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).canonicalFile
        val base = File(parent, rootName)
        if (base.canonicalFile != base || Files.isSymbolicLink(base.toPath()) || (base.exists() && !base.isDirectory)) return null
        if (subDirectory.isEmpty()) return base
        val child = File(base, subDirectory)
        return child.takeIf {
            it.parentFile == base && it.canonicalFile == it &&
                !Files.isSymbolicLink(it.toPath()) && (!it.exists() || it.isDirectory)
        }
    }

    private data class DownloadNames(
        val file: String,
        val staged: String,
        val extension: String,
        val subDirectory: String,
    ) {
        fun matchesPublished(displayName: String?): Boolean {
            if (displayName == file) return true
            if (displayName == null || !displayName.endsWith(extension)) return false
            val stem = file.removeSuffix(extension)
            val actual = displayName.removeSuffix(extension)
            // MediaStore or legacy reservation may append a numeric suffix to resolve an existing file name.
            return actual.startsWith("$stem (") && actual.endsWith(')') &&
                actual.substring(stem.length + 2, actual.lastIndex).toIntOrNull()?.let { it > 0 } == true
        }
    }

    private fun namesFor(record: OfflineDownload): DownloadNames? {
        if (runCatching { UUID.fromString(record.id).toString() }.getOrNull() != record.id) return null
        val extension = ".${record.format.extension}"
        if (!record.fileName.endsWith(extension) || record.fileName.length <= extension.length ||
            record.fileName.any { it == '/' || it == '\\' || it.isISOControl() }) return null
        val sub = record.subDirectory.trim()
        if (sub.isNotEmpty() && (sub == "." || sub == ".." || sub.any { it == '/' || it == '\\' || it.isISOControl() })) return null
        return DownloadNames(record.fileName, ".hongguo-${record.id}$extension.part", extension, sub)
    }

    private companion object {
        val COLUMNS = arrayOf("_id", "owner_package_name", "relative_path", "_display_name")
    }
}
