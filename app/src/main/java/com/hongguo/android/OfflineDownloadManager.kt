// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.core.net.toUri
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class DownloadState { QUEUED, DOWNLOADING, COMPLETED, FAILED, CANCELLED }

internal data class DownloadSettings(
    val directoryUri: String? = null,
    val directoryName: String = "应用专用目录",
    val format: DownloadFormat = DownloadFormat.MP4,
)

internal data class OfflineDownload(
    val id: String,
    val series: DramaDetail,
    val episode: Episode,
    val state: DownloadState,
    val progress: Float? = null,
    val path: String? = null,
    val fileName: String,
    val bytes: Long = 0,
    val error: String? = null,
    val format: DownloadFormat,
    val quality: String = "",
    val directoryUri: String? = null,
    val pendingPaths: List<String> = emptyList(),
)

/** Application-scoped serial download queue. Incomplete transfers restart when the process next opens. */
internal class OfflineDownloadManager internal constructor(
    context: Context,
    private val storageRoot: File = context.applicationContext.filesDir.resolve("downloads"),
    private val prepareSource: suspend (Episode, String, String, File, (String, Long, Long) -> Unit) -> Unit =
        DramaRepository()::prepareOfflineSource,
) {
    private val resolver = context.applicationContext.contentResolver
    private val dispatcher = Dispatchers.IO.limitedParallelism(1)
    private val scope = CoroutineScope(SupervisorJob() + dispatcher)
    private val index = AtomicFile(File(storageRoot, "index.json"))
    private val staging = File(storageRoot, "pending")
    private val mutableSettings = MutableStateFlow(DownloadSettings())
    val settings = mutableSettings.asStateFlow()
    private val mutableDownloads = MutableStateFlow<List<OfflineDownload>>(emptyList())
    val downloads = mutableDownloads.asStateFlow()
    private val mutableErrorNotice = MutableStateFlow<String?>(null)
    val errorNotice = mutableErrorNotice.asStateFlow()
    private val accessLock = Any()
    private var playbackId: String? = null
    private val deleting = mutableSetOf<String>()
    private var activeId: String? = null
    private var activeJob: Job? = null
    private var indexError: String? = null
    private val ready = scope.launch {
        restore()
        startNext()
    }

    suspend fun enqueue(detail: DramaDetail, episodes: List<Episode>, quality: String): Int = withContext(dispatcher) {
        ready.join()
        checkWritableIndex()
        val target = settings.value
        val chosenIds = episodes.mapTo(HashSet()) { it.id }
        val existingIds = downloads.value.filter { it.series.id == detail.id && it.format == target.format }
            .mapTo(HashSet()) { it.episode.id }
        val fresh = detail.episodes.filter { it.id in chosenIds && existingIds.add(it.id) }.map { episode ->
            val id = UUID.randomUUID().toString()
            val title = detail.title.replace(UNSAFE_NAME, "_").trim(' ', '.').take(48).ifBlank { "短剧" }
            OfflineDownload(id, detail, episode, DownloadState.QUEUED,
                fileName = "$title-第${episode.index}集-$id.${target.format.extension}",
                format = target.format, quality = quality, directoryUri = target.directoryUri)
        }
        if (fresh.isNotEmpty()) {
            persist(downloads.value + fresh)
            startNext()
        }
        fresh.size
    }

    fun retry(id: String) = command {
        if (activeId == id && find(id)?.state == DownloadState.CANCELLED) activeJob?.join()
        val record = find(id) ?: return@command
        if (record.state !in listOf(DownloadState.FAILED, DownloadState.CANCELLED)) return@command
        persist(downloads.value.map { if (it.id == id) it.copy(state = DownloadState.QUEUED, progress = null, error = null) else it })
        startNext()
    }

    fun cancel(id: String) = command { cancelTransfer(id) }

    /** Protects the currently selected offline file before handing its URI to the player. */
    fun setPlaybackInUse(id: String?): Boolean = synchronized(accessLock) {
        if (id != null && id in deleting) return@synchronized false
        playbackId = id
        true
    }

    fun delete(id: String) {
        if (!synchronized(accessLock) { playbackId != id && deleting.add(id) }) return
        command {
            try {
                cancelTransfer(id)
                if (activeId == id) activeJob?.join()
                val record = find(id) ?: return@command
                try {
                    record.path?.let(::removeFile)
                    removePending(record)
                    persist(downloads.value.filterNot { it.id == id })
                    releaseUnusedFolder(record.directoryUri)
                } catch (error: Exception) {
                    val message = "删除失败，请检查目录权限后重试。"
                    showError(record, message)
                    mutableErrorNotice.value = message
                }
            } finally {
                synchronized(accessLock) { deleting.remove(id) }
            }
        }
    }

    suspend fun setFormat(format: DownloadFormat) = withContext(dispatcher) {
        ready.join()
        persist(downloads.value, settings.value.copy(format = format))
    }

    fun clearErrorNotice() { mutableErrorNotice.value = null }

    suspend fun setDirectory(uri: Uri?) = withContext(dispatcher) {
        ready.join()
        checkWritableIndex()
        val previous = settings.value
        if (uri == null) {
            persist(downloads.value, DownloadSettings(format = previous.format))
            releaseUnusedFolder(previous.directoryUri)
            return@withContext
        }
        if (uri.scheme != ContentResolver.SCHEME_CONTENT || !DocumentsContract.isTreeUri(uri)) {
            throw IOException("请选择有效的下载目录。")
        }
        val priorAccess = grantedTreeAccess(uri)
        try {
            resolver.takePersistableUriPermission(uri, TREE_ACCESS)
            val name = folderName(uri)
            persist(downloads.value, previous.copy(directoryUri = uri.toString(), directoryName = name))
        } catch (error: Exception) {
            val newAccess = grantedTreeAccess(uri) and priorAccess.inv()
            if (newAccess != 0) runCatching { resolver.releasePersistableUriPermission(uri, newAccess) }
            throw IOException("无法写入此目录，请选择可读写的本机文件夹。", error)
        }
        releaseUnusedFolder(previous.directoryUri)
    }

    suspend fun verifiedVideo(record: OfflineDownload): PreparedVideo? = withContext(dispatcher) {
        ready.join()
        val current = find(record.id)?.takeIf { it.state == DownloadState.COMPLETED } ?: return@withContext null
        val path = current.path ?: return@withContext null
        val usable = runCatching {
            if (isContentPath(path)) {
                resolver.openAssetFileDescriptor(path.toUri(), "r")?.use { asset ->
                    val length = asset.length
                    if (length >= 0) length == current.bytes && length > 0
                    else asset.createInputStream().use { it.read() != -1 }
                } == true
            } else {
                val file = File(path).canonicalFile
                file.parentFile == storageRoot.canonicalFile && file.isFile && file.length() == current.bytes && current.bytes > 0
            }
        }.getOrDefault(false)
        if (usable) return@withContext PreparedVideo(current.episode.id, path)
        showError(current.copy(state = DownloadState.FAILED, progress = null), "下载文件已移动、损坏或无法读取，可重试下载。")
        null
    }

    private fun command(action: suspend () -> Unit) {
        scope.launch {
            ready.join()
            try { action() }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                mutableErrorNotice.value = indexError ?: "无法保存下载状态，请检查可用存储空间后重试。"
                android.util.Log.w(TAG, "Offline download state could not be updated", error)
            }
        }
    }

    private fun find(id: String) = downloads.value.firstOrNull { it.id == id }

    private fun cancelTransfer(id: String) {
        val record = find(id)?.takeIf { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING } ?: return
        replace(record.copy(state = DownloadState.CANCELLED, progress = null))
        if (activeId == id) activeJob?.cancel()
    }

    private fun startNext() {
        if (activeId != null || indexError != null) return
        val record = downloads.value.firstOrNull { it.state == DownloadState.QUEUED } ?: return
        activeId = record.id
        val job = scope.launch(start = CoroutineStart.LAZY) { transfer(record.id) }
        activeJob = job
        job.invokeOnCompletion {
            scope.launch {
                if (activeJob === job) {
                    activeId = null
                    activeJob = null
                    startNext()
                }
            }
        }
        job.start()
    }

    private suspend fun transfer(id: String) {
        val initial = find(id)?.takeIf { it.state == DownloadState.QUEUED } ?: return
        val directory = File(staging, id)
        var failure: String? = null
        try {
            cleanInterrupted(initial)
            replace(initial.copy(state = DownloadState.DOWNLOADING, path = null, pendingPaths = emptyList(), progress = null))
            if (!directory.mkdirs() && !directory.isDirectory) throw IOException("无法创建下载目录。")
            val source = File(directory, "source.mp4")
            prepareSource(initial.episode, initial.series.id, initial.quality, source) { stage, done, total -> updateProgress(id, stage, done, total) }
            val output = if (initial.format == DownloadFormat.MP4) source else {
                val converted = File(directory, "output.${initial.format.extension}")
                val taskContext = currentCoroutineContext()
                try {
                    runInterruptible(Dispatchers.IO) {
                        remuxForDownload(source, converted, initial.format) { taskContext.ensureActive() }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: IOException) { throw DownloadFailure(error.message ?: "无法生成所选格式。", error) }
                converted
            }
            val bytes = output.length()
            if (!output.isFile || bytes <= 0) throw DownloadFailure("下载文件不完整，请重试。")
            currentCoroutineContext().ensureActive()
            val path = publish(initial, output)
            val record = find(id) ?: throw IOException("下载记录已被移除。")
            replace(record.copy(state = DownloadState.COMPLETED, progress = 1f, bytes = bytes, path = path, pendingPaths = emptyList(), error = null))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = when (error) {
                is DownloadFailure -> error.message
                is SecurityException -> "下载目录权限已失效，请重新授权后重试。"
                else -> readableFailure(error, "下载")
            }
        } finally {
            withContext(NonCancellable) {
                val record = find(id)
                if (record != null && record.state != DownloadState.COMPLETED) {
                    val cleaned = runCatching { cleanInterrupted(record) }.isSuccess
                    val state = if (record.state == DownloadState.CANCELLED) DownloadState.CANCELLED else DownloadState.FAILED
                    val failed = record.copy(state = state, progress = null,
                        pendingPaths = if (cleaned) emptyList() else record.pendingPaths,
                        error = failure ?: if (cleaned) null else "未能清理临时文件，请检查目录权限。")
                    runCatching { replace(failed) }.onFailure { showError(failed, "未能保存下载状态，请检查可用存储空间。") }
                }
                directory.deleteRecursively()
            }
        }
    }

    private fun updateProgress(id: String, stage: String, done: Long, total: Long) {
        val progress = when {
            stage == "processing" || stage == "ready" || stage == "cached" -> .98f
            total > 0 -> (done.toDouble() / total).coerceIn(0.0, 1.0).toFloat() * .95f
            else -> null
        }
        scope.launch {
            val record = find(id)?.takeIf { it.state == DownloadState.DOWNLOADING && activeId == id } ?: return@launch
            if (record.progress != progress) mutableDownloads.value = downloads.value.map { if (it.id == id) it.copy(progress = progress) else it }
        }
    }

    private fun folderName(tree: Uri): String {
        val document = treeDocument(tree)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_FLAGS)
        return resolver.query(document, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst() || (cursor.getInt(1) and DocumentsContract.Document.FLAG_DIR_SUPPORTS_CREATE) == 0) {
                throw IOException("目录不支持创建文件。")
            }
            cursor.getString(0)?.takeIf(String::isNotBlank) ?: "已选目录"
        } ?: throw IOException("无法读取下载目录。")
    }

    private fun grantedTreeAccess(uri: Uri): Int {
        val grant = resolver.persistedUriPermissions.firstOrNull { it.uri == uri } ?: return 0
        val read = if (grant.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0
        val write = if (grant.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0
        return read or write
    }

    private suspend fun publish(record: OfflineDownload, output: File): String {
        val tree = record.directoryUri?.let(Uri::parse)
        if (tree == null) {
            val destination = File(storageRoot, record.fileName)
            Files.move(output.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return destination.absolutePath
        }
        val folder = treeDocument(tree)
        val temporary = createDocument(record, folder, "._${record.id}.${record.format.extension}")
        copyToDocument(output, temporary)
        val final = runCatching { DocumentsContract.renameDocument(resolver, temporary, record.fileName) }.getOrNull()
        if (final != null) {
            trackDocument(record.id, final)
            return final.toString()
        }
        removeFile(temporary.toString())
        val direct = createDocument(record, folder, record.fileName)
        copyToDocument(output, direct)
        return direct.toString()
    }

    private fun createDocument(record: OfflineDownload, folder: Uri, name: String): Uri {
        val result = DocumentsContract.createDocument(resolver, folder, record.format.mimeType, name)
            ?: throw DownloadFailure("无法在所选目录创建文件。")
        trackDocument(record.id, result)
        return result
    }

    private fun trackDocument(id: String, uri: Uri) {
        try {
            val row = find(id) ?: throw IOException("下载记录已被移除。")
            replace(row.copy(pendingPaths = (row.pendingPaths + uri.toString()).distinct()))
        } catch (error: Exception) {
            runCatching { removeFile(uri.toString()) }
            throw error
        }
    }

    private suspend fun copyToDocument(output: File, uri: Uri) {
        val context = currentCoroutineContext()
        runInterruptible(Dispatchers.IO) {
            (resolver.openOutputStream(uri, "wt") ?: throw DownloadFailure("无法写入所选下载目录。"))
                .use { destination ->
                    output.inputStream().use { source ->
                        val bytes = ByteArray(64 * 1024)
                        while (true) {
                            context.ensureActive()
                            val read = source.read(bytes)
                            if (read < 0) break
                            destination.write(bytes, 0, read)
                        }
                    }
                }
            resolver.openAssetFileDescriptor(uri, "r")?.use { file ->
                if (file.length >= 0 && file.length != output.length()) throw DownloadFailure("保存的文件不完整，请重试。")
            } ?: throw DownloadFailure("无法读取保存的文件。")
        }
    }

    private fun cleanInterrupted(record: OfflineDownload) {
        record.path?.let(::removeFile)
        if (record.directoryUri == null) {
            removeFile(File(storageRoot, record.fileName).absolutePath)
        }
        removePending(record)
    }

    private fun removePending(record: OfflineDownload) = record.pendingPaths.forEach(::removeFile)

    private fun removeFile(path: String) {
        if (isContentPath(path)) {
            val uri = path.toUri()
            try {
                if (!DocumentsContract.deleteDocument(resolver, uri)) {
                    val exists = resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID), null, null, null)
                        ?.use { it.moveToFirst() } ?: false
                    if (exists) throw IOException("无法删除文件。")
                }
            } catch (_: FileNotFoundException) { }
        } else {
            val file = File(path).canonicalFile
            if (file.parentFile != storageRoot.canonicalFile) throw IOException("下载路径无效。")
            Files.deleteIfExists(file.toPath())
        }
    }

    private fun releaseUnusedFolder(old: String?) {
        if (old == null || settings.value.directoryUri == old || downloads.value.any { it.directoryUri == old }) return
        runCatching { resolver.releasePersistableUriPermission(old.toUri(), TREE_ACCESS) }
    }

    private fun restore() {
        try {
            val decoded = try { JSONObject(index.openRead().bufferedReader().use { it.readText() }) }
                catch (_: FileNotFoundException) { JSONObject() }
            val restoredSettings = DownloadIndex.settings(decoded)
            val rows = DownloadIndex.downloads(decoded)
            mutableSettings.value = restoredSettings
            mutableDownloads.value = rows
            staging.deleteRecursively()
            val resumed = rows.map { row ->
                if (row.state != DownloadState.DOWNLOADING) row else {
                    val cleaned = runCatching {
                        cleanInterrupted(row)
                        row.directoryUri?.let { removeInterruptedDocuments(it.toUri(), row) }
                    }.isSuccess
                    row.copy(state = DownloadState.QUEUED, progress = null,
                        pendingPaths = if (cleaned) emptyList() else row.pendingPaths)
                }
            }
            if (rows != resumed) persist(resumed)
        } catch (error: Exception) {
            indexError = "无法读取已保存的下载记录。"
            mutableErrorNotice.value = indexError
            android.util.Log.w(TAG, "Offline download index could not be loaded", error)
        }
    }

    /** A provider may change the document URI on rename just before an interrupted index write. */
    private fun removeInterruptedDocuments(tree: Uri, row: OfflineDownload) {
        val documentId = DocumentsContract.getTreeDocumentId(tree)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, documentId)
        val columns = arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID, DocumentsContract.Document.COLUMN_DISPLAY_NAME)
        val tempName = "._${row.id}.${row.format.extension}"
        val interrupted = resolver.query(children, columns, null, null, null)?.use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val name = cursor.getString(1)
                    if (name == row.fileName || name == tempName) {
                        add(DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0)).toString())
                    }
                }
            }
        }.orEmpty()
        interrupted.forEach(::removeFile)
    }

    private fun replace(record: OfflineDownload) = persist(downloads.value.map { if (it.id == record.id) record else it })

    private fun showError(record: OfflineDownload, message: String) {
        val changed = record.copy(error = message)
        runCatching { replace(changed) }.onFailure {
            mutableDownloads.value = downloads.value.map { if (it.id == record.id) changed else it }
        }
    }

    private fun persist(rows: List<OfflineDownload>, options: DownloadSettings = settings.value) {
        checkWritableIndex()
        val bytes = DownloadIndex.encode(rows, options).toString().toByteArray(Charsets.UTF_8)
        val stream = try { index.startWrite() }
            catch (error: IOException) { throw IOException("无法保存下载状态，请检查可用存储空间。", error) }
        try {
            stream.write(bytes)
            index.finishWrite(stream)
        } catch (error: Exception) {
            index.failWrite(stream)
            throw IOException("无法保存下载状态，请检查可用存储空间。", error)
        }
        mutableSettings.value = options
        mutableDownloads.value = rows
    }

    private fun checkWritableIndex() { indexError?.let { throw IOException(it) } }

    internal suspend fun close() { scope.coroutineContext[Job]?.cancelAndJoin() }

    private class DownloadFailure(message: String, cause: Throwable? = null) : IOException(message, cause)

    companion object {
        private const val TAG = "OfflineDownloads"
        private const val TREE_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private val UNSAFE_NAME = Regex("[\\p{Cc}/\\\\:*?\"<>|]")
        @Volatile private var instance: OfflineDownloadManager? = null

        fun get(context: Context): OfflineDownloadManager = instance ?: synchronized(this) {
            instance ?: OfflineDownloadManager(context.applicationContext).also { instance = it }
        }

        private fun isContentPath(path: String) = path.startsWith("content://")
        private fun treeDocument(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    }
}

/** Keep each episode order once, even if a drama is updated between downloads. */
private object DownloadIndex {
    fun encode(rows: List<OfflineDownload>, settings: DownloadSettings): JSONObject {
        val snapshots = rows.map { it.series }.distinct()
        val keys = snapshots.withIndex().associate { it.value to it.index }
        return JSONObject().apply {
            put("directoryUri", settings.directoryUri)
            put("directoryName", settings.directoryName)
            put("format", settings.format.name)
            put("series", JSONArray(snapshots.map { it.encode() }))
            put("downloads", JSONArray().apply {
                rows.forEach { row -> put(JSONObject().apply {
                    put("id", row.id)
                    put("series", keys.getValue(row.series))
                    put("episode", row.episode.id)
                    put("state", row.state.name)
                    put("fileName", row.fileName)
                    put("format", row.format.name)
                    put("path", row.path)
                    put("bytes", row.bytes)
                    put("error", row.error)
                    put("quality", row.quality)
                    put("directoryUri", row.directoryUri)
                    put("pendingPaths", JSONArray(row.pendingPaths))
                }) }
            })
        }
    }

    fun settings(index: JSONObject) = DownloadSettings(
        directoryUri = index.optional("directoryUri"),
        directoryName = index.optString("directoryName", "应用专用目录"),
        format = index.optional("format")?.let(DownloadFormat::valueOf) ?: DownloadFormat.MP4,
    )

    fun downloads(index: JSONObject): List<OfflineDownload> {
        val rows = index.optJSONArray("downloads") ?: return emptyList()
        if (rows.length() == 0) return emptyList()
        val series = index.getJSONArray("series")
        val details = List(series.length()) { series.getJSONObject(it).detail() }
        return List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            val detail = details[row.getInt("series")]
            val episode = detail.episodes.first { it.id == row.getString("episode") }
            val state = DownloadState.valueOf(row.getString("state"))
            val pending = row.optJSONArray("pendingPaths")
            OfflineDownload(row.getString("id"), detail, episode, state,
                progress = if (state == DownloadState.COMPLETED) 1f else null,
                path = row.optional("path"), fileName = row.getString("fileName"), bytes = row.optLong("bytes"),
                error = row.optional("error"), format = DownloadFormat.valueOf(row.getString("format")),
                quality = row.optString("quality"), directoryUri = row.optional("directoryUri"),
                pendingPaths = if (pending == null) emptyList() else List(pending.length(), pending::getString))
        }
    }

    private fun DramaDetail.encode() = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("cover", cover)
        put("summary", summary)
        put("episodes", JSONArray().apply {
            episodes.forEach { episode -> put(JSONObject().apply {
                put("id", episode.id)
                put("index", episode.index)
                put("title", episode.title)
                put("comments", episode.commentCount)
            }) }
        })
    }

    private fun JSONObject.detail(): DramaDetail {
        val rows = getJSONArray("episodes")
        val episodes = List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Episode(row.getString("id"), row.getInt("index"), row.getString("title"), row.optLong("comments"))
        }
        return DramaDetail(getString("id"), getString("title"), getString("cover"), getString("summary"), episodes)
    }

    private fun JSONObject.optional(key: String) = if (isNull(key)) null else getString(key)
}
