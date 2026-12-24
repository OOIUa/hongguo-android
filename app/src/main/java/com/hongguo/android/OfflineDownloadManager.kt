// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.util.AtomicFile
import androidx.core.net.toUri
import com.hongguo.api.service.AppSource
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal enum class DownloadState { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED, CANCELLED }

internal data class DownloadSettings(
    val directoryUri: String? = null,
    val customDirectoryName: String? = null,
    val sharedDownloads: Boolean = false,
    val format: DownloadFormat = DownloadFormat.MP4,
    val wifiOnly: Boolean = true,
    val maxConcurrent: Int = DEFAULT_MAX_CONCURRENT,
    val defaultQuality: String = "",
) {
    val directoryName: String get() = when {
        directoryUri != null -> customDirectoryName ?: "已选目录"
        sharedDownloads -> SHARED_DOWNLOAD_FOLDER
        else -> "应用专用目录"
    }
}

internal data class DownloadSummary(
    val activeCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val failedCount: Int = 0,
    val completedCount: Int = 0,
    val totalSpeedBytesPerSec: Long = 0,
    val totalCompletedBytes: Long = 0,
    val waitingForWifi: Boolean = false,
) {
    val inProgressCount: Int get() = activeCount + queuedCount
}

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
    val sharedDownloads: Boolean = false,
    val subDirectory: String = "",
    val createdAt: Long = 0,
    val downloadedBytes: Long = 0,
    val totalBytes: Long = 0,
    val speedBytesPerSec: Long = 0,
    val stage: String = "",
)

internal const val MIN_CONCURRENT_DOWNLOADS = 1
internal const val DEFAULT_MAX_CONCURRENT = 2
internal const val MAX_CONCURRENT_DOWNLOADS = 3

/**
 * Application-scoped concurrent offline download manager.
 *
 * State mutations run on a serialized state dispatcher to guarantee atomic persistence and zero races,
 * while media transfers execute concurrently (1..3 workers) on [Dispatchers.IO] with throttled speed/progress
 * updates, foreground service notification sync, Wi-Fi gating, and batch management.
 */
internal class OfflineDownloadManager internal constructor(
    context: Context,
    private val storageRoot: File = context.applicationContext.filesDir.resolve("downloads"),
    private val enableForegroundService: Boolean = true,
    private val isCellularOnlyNetwork: () -> Boolean = { isDeviceOnCellularOnly(context.applicationContext) },
    private val prepareSource: suspend (Episode, String, String, File, (String, Long, Long) -> Unit) -> Unit =
        DramaRepository()::prepareOfflineSource,
) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver
    private val sharedStorage = SharedDownloadStorage(appContext)
    private val stateDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val transferDispatcher = Dispatchers.IO
    private val scope = CoroutineScope(SupervisorJob() + stateDispatcher)
    private val index = AtomicFile(File(storageRoot, "index.json"))
    private val staging = File(storageRoot, "pending")

    private val mutableSettings = MutableStateFlow(DownloadSettings())
    val settings = mutableSettings.asStateFlow()
    private val mutableDownloads = MutableStateFlow<List<OfflineDownload>>(emptyList())
    val downloads = mutableDownloads.asStateFlow()
    private val mutableSummary = MutableStateFlow(DownloadSummary())
    val summary = mutableSummary.asStateFlow()
    private val mutableErrorNotice = MutableStateFlow<String?>(null)
    val errorNotice = mutableErrorNotice.asStateFlow()

    private val accessLock = Any()
    private var playbackId: String? = null
    private val deleting = mutableSetOf<String>()

    private val activeJobs = linkedMapOf<String, Job>()
    private val transferMetrics = ConcurrentHashMap<String, TransferMetric>()
    private var cellularAllowedOnce = false
    private var indexError: String? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private val serviceController = object : DownloadServiceController {
        override fun onPauseAllFromNotification() { pauseAll() }
        override fun onCancelAllFromNotification() { cancelAll() }
    }

    private val ready = scope.launch {
        if (enableForegroundService) {
            OfflineDownloadService.attachController(serviceController)
            registerNetworkCallback()
        }
        restore()
        startAvailable()
        refreshSummaryAndService()
    }

    suspend fun enqueue(detail: DramaDetail, episodes: List<Episode>, quality: String = settings.value.defaultQuality): Int =
        withContext(stateDispatcher) {
            ready.join()
            checkWritableIndex()
            val target = settings.value
            val normalizedQuality = quality.trim().lowercase(Locale.ROOT)
            val chosenIds = episodes.mapTo(HashSet()) { it.id }
            val currentRows = downloads.value.toMutableList()

            // Active or already completed records for the same episode & format are skipped;
            // failed, cancelled, or paused records for the same episode & format are replaced cleanly.
            val busyIds = currentRows.filter {
                it.series.id == detail.id && it.format == target.format &&
                    it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.COMPLETED)
            }.mapTo(HashSet()) { it.episode.id }

            val now = System.currentTimeMillis()
            val totalEpisodes = detail.episodes.size
            val subDir = seriesSubDirectory(detail.title)
            val shared = target.directoryUri == null && target.sharedDownloads
            val fresh = mutableListOf<OfflineDownload>()
            val replacedIds = mutableSetOf<String>()

            for (episode in detail.episodes) {
                if (episode.id !in chosenIds || !busyIds.add(episode.id)) continue
                val reusable = currentRows.firstOrNull {
                    it.series.id == detail.id && it.episode.id == episode.id && it.format == target.format &&
                        it.state in setOf(DownloadState.FAILED, DownloadState.CANCELLED, DownloadState.PAUSED)
                }
                if (reusable != null) replacedIds.add(reusable.id)
                val id = UUID.randomUUID().toString()
                val fileName = episodeFileName(episode.index, totalEpisodes, target.format)
                fresh.add(
                    OfflineDownload(
                        id = id,
                        series = detail,
                        episode = episode,
                        state = DownloadState.QUEUED,
                        fileName = fileName,
                        format = target.format,
                        quality = normalizedQuality,
                        directoryUri = target.directoryUri,
                        sharedDownloads = shared,
                        subDirectory = subDir,
                        createdAt = now,
                    )
                )
            }
            if (fresh.isNotEmpty()) {
                if (shared) sharedStorage.checkAvailable()
                val nextRows = currentRows.filterNot { it.id in replacedIds } + fresh
                persist(nextRows)
                startAvailable()
                refreshSummaryAndService()
            }
            fresh.size
        }

    fun pause(id: String) = command {
        pauseSingle(id)
        startAvailable()
        refreshSummaryAndService()
    }

    fun pauseAll() = command {
        pauseMatching { true }
        refreshSummaryAndService()
    }

    fun pauseSeries(seriesId: String) = command {
        pauseMatching { it.series.id == seriesId }
        startAvailable()
        refreshSummaryAndService()
    }

    fun resume(id: String) = command {
        val record = find(id) ?: return@command
        if (record.state !in setOf(DownloadState.PAUSED, DownloadState.FAILED, DownloadState.CANCELLED)) return@command
        if (activeJobs.containsKey(id)) activeJobs[id]?.join()
        val latest = find(id) ?: return@command
        if (latest.state !in setOf(DownloadState.PAUSED, DownloadState.FAILED, DownloadState.CANCELLED)) return@command
        replace(latest.copy(state = DownloadState.QUEUED, progress = null, error = null, speedBytesPerSec = 0, stage = ""))
        startAvailable()
        refreshSummaryAndService()
    }

    fun resumeAll() = command {
        val targets = downloads.value.filter { it.state == DownloadState.PAUSED }
        if (targets.isEmpty()) return@command
        val targetIds = targets.mapTo(HashSet()) { it.id }
        persist(downloads.value.map {
            if (it.id in targetIds) it.copy(state = DownloadState.QUEUED, progress = null, error = null, speedBytesPerSec = 0, stage = "")
            else it
        })
        startAvailable()
        refreshSummaryAndService()
    }

    fun resumeSeries(seriesId: String) = command {
        val targetIds = downloads.value.filter { it.series.id == seriesId && it.state == DownloadState.PAUSED }
            .mapTo(HashSet()) { it.id }
        if (targetIds.isEmpty()) return@command
        persist(downloads.value.map {
            if (it.id in targetIds) it.copy(state = DownloadState.QUEUED, progress = null, error = null, speedBytesPerSec = 0, stage = "")
            else it
        })
        startAvailable()
        refreshSummaryAndService()
    }

    fun retry(id: String) = command {
        val existingJob = activeJobs[id]
        if (existingJob != null && find(id)?.state == DownloadState.CANCELLED) existingJob.join()
        val record = find(id) ?: return@command
        if (record.state !in setOf(DownloadState.FAILED, DownloadState.CANCELLED, DownloadState.PAUSED)) return@command
        replace(record.copy(state = DownloadState.QUEUED, progress = null, error = null, speedBytesPerSec = 0, stage = ""))
        startAvailable()
        refreshSummaryAndService()
    }

    fun retryAllFailed(seriesId: String? = null) = command {
        val targetIds = downloads.value.filter {
            (seriesId == null || it.series.id == seriesId) &&
                it.state in setOf(DownloadState.FAILED, DownloadState.CANCELLED)
        }.mapTo(HashSet()) { it.id }
        if (targetIds.isEmpty()) return@command
        persist(downloads.value.map {
            if (it.id in targetIds) it.copy(state = DownloadState.QUEUED, progress = null, error = null, speedBytesPerSec = 0, stage = "")
            else it
        })
        startAvailable()
        refreshSummaryAndService()
    }

    fun cancel(id: String) = command {
        cancelTransfer(id)
        startAvailable()
        refreshSummaryAndService()
    }

    fun cancelAll(seriesId: String? = null) = command {
        val targets = downloads.value.filter {
            (seriesId == null || it.series.id == seriesId) &&
                it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.PAUSED)
        }
        if (targets.isEmpty()) return@command
        val targetIds = targets.mapTo(HashSet()) { it.id }
        persist(downloads.value.map {
            if (it.id in targetIds) it.copy(state = DownloadState.CANCELLED, progress = null, speedBytesPerSec = 0, stage = "")
            else it
        })
        targetIds.forEach { id -> activeJobs[id]?.cancel() }
        startAvailable()
        refreshSummaryAndService()
    }

    fun allowCellularOnce() = command {
        cellularAllowedOnce = true
        startAvailable()
        refreshSummaryAndService()
    }

    /** Protects the currently selected offline file before handing its URI to the player. */
    fun setPlaybackInUse(id: String?): Boolean = synchronized(accessLock) {
        if (id != null && id in deleting) return@synchronized false
        playbackId = id
        true
    }

    fun delete(id: String) = deleteMany(listOf(id))

    fun deleteSeries(seriesId: String) = command {
        val ids = downloads.value.filter { it.series.id == seriesId }.map { it.id }
        if (ids.isNotEmpty()) deleteIdsInternal(ids)
    }

    fun deleteMany(ids: Collection<String>) {
        val unique = ids.distinct()
        if (unique.isEmpty()) return
        command { deleteIdsInternal(unique) }
    }

    private suspend fun deleteIdsInternal(ids: List<String>) {
        val allowed = mutableListOf<String>()
        var skippedPlaying = false
        synchronized(accessLock) {
            for (id in ids) {
                if (playbackId == id) {
                    skippedPlaying = true
                } else if (deleting.add(id)) {
                    allowed.add(id)
                }
            }
        }
        if (allowed.isEmpty()) {
            if (skippedPlaying) mutableErrorNotice.value = "正在播放的剧集无法删除，请先退出播放。"
            return
        }
        try {
            // Cancel any active transfers first.
            val allowedSet = allowed.toHashSet()
            val toCancel = downloads.value.filter {
                it.id in allowedSet && it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING)
            }.mapTo(HashSet()) { it.id }
            if (toCancel.isNotEmpty()) {
                persist(downloads.value.map {
                    if (it.id in toCancel) it.copy(state = DownloadState.CANCELLED, progress = null, speedBytesPerSec = 0, stage = "")
                    else it
                })
                toCancel.forEach { activeJobs[it]?.cancel() }
            }
            for (id in allowed) activeJobs[id]?.join()

            val removedIds = mutableSetOf<String>()
            val releasedFolders = mutableSetOf<String>()
            var deleteError: String? = null
            val failedMessages = mutableMapOf<String, String>()

            for (id in allowed) {
                val record = find(id) ?: continue
                try {
                    record.path?.let { removeFile(record, it) }
                    removePending(record)
                    removedIds.add(id)
                    record.directoryUri?.let(releasedFolders::add)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    val message = when (error) {
                        is DownloadStorageException -> error.message ?: "无法删除已保存的下载文件。"
                        is SecurityException -> "删除失败，请检查目录权限后重试。"
                        else -> "无法删除下载文件，请稍后重试。"
                    }
                    deleteError = message
                    failedMessages[id] = message
                }
            }

            if (removedIds.isNotEmpty() || failedMessages.isNotEmpty()) {
                val updated = downloads.value.mapNotNull { row ->
                    when {
                        row.id in removedIds -> null
                        row.id in failedMessages -> row.copy(error = failedMessages[row.id])
                        else -> row
                    }
                }
                persist(updated)
                releasedFolders.forEach(::releaseUnusedFolder)
            }
            if (deleteError != null) {
                mutableErrorNotice.value = deleteError
            } else if (skippedPlaying) {
                mutableErrorNotice.value = "已删除其余所选剧集，正在播放的剧集已跳过。"
            } else if (removedIds.isNotEmpty()) {
                clearErrorNotice()
            }
            startAvailable()
            refreshSummaryAndService()
        } finally {
            synchronized(accessLock) { deleting.removeAll(allowed.toSet()) }
        }
    }

    suspend fun setFormat(format: DownloadFormat) = withContext(stateDispatcher) {
        ready.join()
        persist(downloads.value, settings.value.copy(format = format))
    }

    suspend fun setWifiOnly(wifiOnly: Boolean) = withContext(stateDispatcher) {
        ready.join()
        if (!wifiOnly) cellularAllowedOnce = false
        persist(downloads.value, settings.value.copy(wifiOnly = wifiOnly))
        if (!wifiOnly) startAvailable()
        refreshSummaryAndService()
    }

    suspend fun setMaxConcurrent(count: Int) = withContext(stateDispatcher) {
        ready.join()
        val clamped = count.coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)
        persist(downloads.value, settings.value.copy(maxConcurrent = clamped))
        startAvailable()
        refreshSummaryAndService()
    }

    suspend fun setDefaultQuality(quality: String) = withContext(stateDispatcher) {
        ready.join()
        val normalized = quality.trim().lowercase(Locale.ROOT)
        persist(downloads.value, settings.value.copy(defaultQuality = normalized))
    }

    fun clearErrorNotice() { mutableErrorNotice.value = null }

    suspend fun setDirectory(uri: Uri?, sharedDownloads: Boolean = false) = withContext(stateDispatcher) {
        ready.join()
        checkWritableIndex()
        val previous = settings.value
        if (uri == null) {
            persist(downloads.value, previous.copy(directoryUri = null, customDirectoryName = null, sharedDownloads = sharedDownloads))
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
            persist(downloads.value, previous.copy(directoryUri = uri.toString(), customDirectoryName = name, sharedDownloads = false))
        } catch (error: Exception) {
            val newAccess = grantedTreeAccess(uri) and priorAccess.inv()
            if (newAccess != 0) runCatching { resolver.releasePersistableUriPermission(uri, newAccess) }
            throw IOException("无法写入此目录，请选择可读写的本机文件夹。", error)
        }
        releaseUnusedFolder(previous.directoryUri)
    }

    suspend fun verifiedVideo(record: OfflineDownload): PreparedVideo? = withContext(stateDispatcher) {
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
                val owned = if (current.sharedDownloads) sharedStorage.ownsLegacyFile(file, current)
                else isOwnedPrivateFile(file)
                owned && file.isFile && file.length() == current.bytes && current.bytes > 0
            }
        }.getOrDefault(false)
        if (usable) return@withContext PreparedVideo(current.episode.id, path)
        showError(current.copy(state = DownloadState.FAILED, progress = null), "下载文件已移动、损坏或无法读取，可重试下载。")
        refreshSummaryAndService()
        null
    }

    private fun isOwnedPrivateFile(file: File): Boolean {
        val root = storageRoot.canonicalFile
        val parent = file.parentFile ?: return false
        return parent == root || parent.parentFile == root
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

    private fun pauseSingle(id: String) {
        val record = find(id)?.takeIf { it.state == DownloadState.QUEUED || it.state == DownloadState.DOWNLOADING } ?: return
        replace(record.copy(state = DownloadState.PAUSED, progress = null, speedBytesPerSec = 0, stage = ""))
        activeJobs[id]?.cancel()
    }

    private fun pauseMatching(predicate: (OfflineDownload) -> Boolean) {
        val targetIds = downloads.value.filter {
            predicate(it) && it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING)
        }.mapTo(HashSet()) { it.id }
        if (targetIds.isEmpty()) return
        persist(downloads.value.map {
            if (it.id in targetIds) it.copy(state = DownloadState.PAUSED, progress = null, speedBytesPerSec = 0, stage = "")
            else it
        })
        targetIds.forEach { activeJobs[it]?.cancel() }
    }

    private fun cancelTransfer(id: String) {
        val record = find(id)?.takeIf {
            it.state in setOf(DownloadState.QUEUED, DownloadState.DOWNLOADING, DownloadState.PAUSED)
        } ?: return
        replace(record.copy(state = DownloadState.CANCELLED, progress = null, speedBytesPerSec = 0, stage = ""))
        activeJobs[id]?.cancel()
    }

    private fun isBlockedByWifiGate(): Boolean {
        if (!settings.value.wifiOnly || cellularAllowedOnce) return false
        return runCatching { isCellularOnlyNetwork() }.getOrDefault(false)
    }

    private fun startAvailable() {
        if (indexError != null) return
        if (isBlockedByWifiGate()) return
        val limit = settings.value.maxConcurrent.coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)
        while (activeJobs.size < limit) {
            val next = downloads.value.firstOrNull { it.state == DownloadState.QUEUED && !activeJobs.containsKey(it.id) } ?: break
            val id = next.id
            val job = scope.launch(transferDispatcher, start = CoroutineStart.LAZY) { transfer(id) }
            activeJobs[id] = job
            job.invokeOnCompletion {
                scope.launch {
                    if (activeJobs[id] === job) {
                        activeJobs.remove(id)
                        transferMetrics.remove(id)
                        if (activeJobs.isEmpty() && downloads.value.none { it.state == DownloadState.QUEUED }) {
                            cellularAllowedOnce = false
                        }
                        startAvailable()
                        refreshSummaryAndService()
                    }
                }
            }
            job.start()
        }
    }

    private suspend fun transfer(id: String) {
        val initial = withContext(stateDispatcher) {
            val row = find(id)?.takeIf { it.state == DownloadState.QUEUED } ?: return@withContext null
            if (row.sharedDownloads) sharedStorage.checkAvailable()
            cleanInterrupted(row)
            replace(row.copy(
                state = DownloadState.DOWNLOADING,
                path = null,
                pendingPaths = emptyList(),
                progress = null,
                downloadedBytes = 0,
                totalBytes = 0,
                speedBytesPerSec = 0,
                stage = "准备中",
            ))
            refreshSummaryAndService()
            row
        } ?: return

        val directory = File(staging, id)
        var failure: String? = null
        try {
            if (!directory.mkdirs() && !directory.isDirectory) throw IOException("无法创建下载目录。")
            val source = File(directory, "source.mp4")
            prepareSourceWithRetry(id, initial, source)

            val output = if (initial.format == DownloadFormat.MP4) source else {
                reportStageProgress(id, "正在转换格式", 0.94f)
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
            reportStageProgress(id, "正在保存", 0.96f, bytes, bytes)
            val path = publish(initial, output) { copied, total ->
                val frac = if (total > 0) (copied.toDouble() / total).coerceIn(0.0, 1.0).toFloat() else 0.5f
                reportStageProgress(id, "正在保存", 0.96f + frac * 0.03f, bytes, bytes)
            }
            withContext(stateDispatcher) {
                val record = find(id) ?: throw IOException("下载记录已被移除。")
                replace(record.copy(
                    state = DownloadState.COMPLETED,
                    progress = 1f,
                    bytes = bytes,
                    path = path,
                    pendingPaths = emptyList(),
                    error = null,
                    downloadedBytes = bytes,
                    totalBytes = bytes,
                    speedBytesPerSec = 0,
                    stage = "",
                ))
                refreshSummaryAndService()
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            failure = when (error) {
                is DownloadStorageException -> error.message
                is DownloadFailure -> error.message
                is SecurityException -> "下载目录权限已失效，请重新授权后重试。"
                else -> readableFailure(error, "下载")
            }
        } finally {
            withContext(NonCancellable + stateDispatcher) {
                transferMetrics.remove(id)
                val record = find(id)
                if (record != null && record.state != DownloadState.COMPLETED) {
                    val cleaned = runCatching { cleanInterrupted(record) }.isSuccess
                    val nextState = when (record.state) {
                        DownloadState.CANCELLED -> DownloadState.CANCELLED
                        DownloadState.PAUSED -> DownloadState.PAUSED
                        else -> DownloadState.FAILED
                    }
                    val nextError = when (nextState) {
                        DownloadState.PAUSED, DownloadState.CANCELLED ->
                            if (cleaned) null else "未能清理临时文件，请检查目录权限。"
                        else -> failure ?: if (cleaned) null else "未能清理临时文件，请检查目录权限。"
                    }
                    val updated = record.copy(
                        state = nextState,
                        progress = null,
                        pendingPaths = if (cleaned) emptyList() else record.pendingPaths,
                        error = nextError,
                        downloadedBytes = 0,
                        totalBytes = 0,
                        speedBytesPerSec = 0,
                        stage = "",
                    )
                    runCatching { replace(updated) }.onFailure { showError(updated, "未能保存下载状态，请检查可用存储空间。") }
                    refreshSummaryAndService()
                }
                directory.deleteRecursively()
            }
        }
    }

    private suspend fun prepareSourceWithRetry(id: String, record: OfflineDownload, source: File) {
        var attempt = 0
        while (true) {
            try {
                if (source.exists()) source.delete()
                prepareSource(record.episode, record.series.id, record.quality, source) { stage, done, total ->
                    updateProgress(id, stage, done, total)
                }
                return
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                val transient = error !is DownloadStorageException && error !is DownloadFailure &&
                    error !is SecurityException && error !is AppSource.PlaybackRejectedException
                if (!transient || attempt >= TRANSIENT_RETRY_LIMIT || isBlockedByWifiGate()) throw error
                attempt++
                reportStageProgress(id, "网络波动，正在重试…", null)
                delay(TRANSIENT_RETRY_DELAY_MS)
            }
        }
    }

    private fun updateProgress(id: String, stage: String, done: Long, total: Long) {
        val now = SystemClock.elapsedRealtime()
        val metric = transferMetrics.computeIfAbsent(id) { TransferMetric(lastSampleMs = now) }
        val progress = when {
            stage == "processing" || stage == "ready" || stage == "cached" -> 0.94f
            total > 0 -> (done.toDouble() / total).coerceIn(0.0, 1.0).toFloat() * 0.92f
            else -> null
        }
        val stageText = when (stage) {
            "resolving", "waiting" -> "解析片源"
            "processing" -> "正在解密处理"
            "cached" -> "读取本地缓存"
            "ready" -> "准备保存"
            else -> "下载中"
        }

        val isByteTransfer = stage !in setOf("processing", "resolving", "waiting")
        val nextDownloaded = if (isByteTransfer && done > 0L) done else null
        val nextTotal = if (isByteTransfer && total > 0L) total else null

        val shouldEmit: Boolean
        val speed: Long
        synchronized(metric) {
            if (isByteTransfer && done > 0L) {
                val dt = now - metric.lastSampleMs
                if (dt >= SPEED_WINDOW_MS) {
                    val deltaBytes = (done - metric.lastSampleBytes).coerceAtLeast(0L)
                    val instant = (deltaBytes * 1000L) / dt.coerceAtLeast(1L)
                    metric.speedBytesPerSec = if (metric.speedBytesPerSec == 0L) instant
                    else ((metric.speedBytesPerSec * 3L + instant * 2L) / 5L)
                    metric.lastSampleMs = now
                    metric.lastSampleBytes = done
                }
            }
            speed = if (!isByteTransfer || stage == "ready") 0L else metric.speedBytesPerSec
            val stageChanged = metric.lastStage != stageText
            val elapsed = now - metric.lastEmitMs
            shouldEmit = stageChanged || elapsed >= PROGRESS_THROTTLE_MS || (progress != null && progress >= 0.94f)
            if (shouldEmit) {
                metric.lastEmitMs = now
                metric.lastStage = stageText
            }
        }
        if (!shouldEmit) return

        scope.launch {
            val record = find(id)?.takeIf { it.state == DownloadState.DOWNLOADING && activeJobs.containsKey(id) } ?: return@launch
            val finalDownloaded = nextDownloaded ?: record.downloadedBytes
            val finalTotal = nextTotal ?: record.totalBytes
            val changed = record.progress != progress || record.downloadedBytes != finalDownloaded ||
                record.totalBytes != finalTotal || record.speedBytesPerSec != speed || record.stage != stageText
            if (changed) {
                mutableDownloads.value = downloads.value.map {
                    if (it.id == id) it.copy(
                        progress = progress,
                        downloadedBytes = finalDownloaded,
                        totalBytes = finalTotal,
                        speedBytesPerSec = speed,
                        stage = stageText,
                    ) else it
                }
                refreshSummaryAndService()
            }
        }
    }

    private fun reportStageProgress(id: String, stageText: String, progress: Float?, done: Long = 0L, total: Long = 0L) {
        scope.launch {
            val record = find(id)?.takeIf { it.state == DownloadState.DOWNLOADING && activeJobs.containsKey(id) } ?: return@launch
            mutableDownloads.value = downloads.value.map {
                if (it.id == id) it.copy(
                    progress = progress,
                    downloadedBytes = if (done > 0L) done else it.downloadedBytes,
                    totalBytes = if (total > 0L) total else it.totalBytes,
                    speedBytesPerSec = 0L,
                    stage = stageText,
                ) else it
            }
            refreshSummaryAndService()
        }
    }

    private fun refreshSummaryAndService() {
        val rows = downloads.value
        val active = rows.filter { it.state == DownloadState.DOWNLOADING }
        val queued = rows.count { it.state == DownloadState.QUEUED }
        val paused = rows.count { it.state == DownloadState.PAUSED }
        val failed = rows.count { it.state == DownloadState.FAILED }
        val completed = rows.filter { it.state == DownloadState.COMPLETED }
        val speed = active.sumOf { it.speedBytesPerSec }
        val totalCompletedBytes = completed.sumOf { it.bytes }
        val waitingWifi = queued > 0 && active.isEmpty() && isBlockedByWifiGate()

        val nextSummary = DownloadSummary(
            activeCount = active.size,
            queuedCount = queued,
            pausedCount = paused,
            failedCount = failed,
            completedCount = completed.size,
            totalSpeedBytesPerSec = speed,
            totalCompletedBytes = totalCompletedBytes,
            waitingForWifi = waitingWifi,
        )
        mutableSummary.value = nextSummary

        if (!enableForegroundService) return
        if (active.isNotEmpty()) {
            OfflineDownloadService.sync(appContext, OfflineDownloadService.buildState(active, queued, speed))
        } else {
            OfflineDownloadService.stop()
        }
    }

    private fun registerNetworkCallback() {
        val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                scope.launch {
                    ready.join()
                    if (!isBlockedByWifiGate()) startAvailable()
                    refreshSummaryAndService()
                }
            }

            override fun onAvailable(network: Network) {
                scope.launch {
                    ready.join()
                    if (!isBlockedByWifiGate()) startAvailable()
                    refreshSummaryAndService()
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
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

    private suspend fun publish(
        record: OfflineDownload,
        output: File,
        onCopyProgress: (Long, Long) -> Unit,
    ): String {
        if (record.sharedDownloads) {
            return sharedStorage.publish(
                record,
                output,
                { path -> runBlockingOnState { trackFile(record, path) } },
                { file, uri -> copyToDocument(file, uri, onCopyProgress) },
            )
        }
        val tree = record.directoryUri?.let(Uri::parse)
        if (tree == null) {
            val destination = privateDestination(record)
            Files.move(output.toPath(), destination.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return destination.absolutePath
        }
        val rootFolder = treeDocument(tree)
        val folder = if (record.subDirectory.isNotEmpty()) {
            findOrCreateSafSubdirectory(tree, rootFolder, record.subDirectory) ?: rootFolder
        } else rootFolder
        val targetName = if (folder == rootFolder && record.subDirectory.isNotEmpty()) {
            "${record.subDirectory}-${record.fileName}"
        } else record.fileName

        val temporary = createDocument(record, folder, "._${record.id}.${record.format.extension}")
        copyToDocument(output, temporary, onCopyProgress)
        val final = runCatching { DocumentsContract.renameDocument(resolver, temporary, targetName) }.getOrNull()
        if (final != null) {
            withContext(stateDispatcher) { trackFile(record, final.toString()) }
            return final.toString()
        }
        withContext(stateDispatcher) { removeFile(record, temporary.toString()) }
        val direct = createDocument(record, folder, targetName)
        copyToDocument(output, direct, onCopyProgress)
        return direct.toString()
    }

    // A title can be duplicated or even equal "pending", the directory cleaned on startup.
    // Use a per-task destination so an interrupted transfer can never remove another series.
    private fun privateDestination(record: OfflineDownload) =
        File(storageRoot, "${UUID.fromString(record.id)}.${record.format.extension}")

    private fun findOrCreateSafSubdirectory(tree: Uri, rootFolder: Uri, subName: String): Uri? = runCatching {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        val cols = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        resolver.query(children, cols, null, null, null)?.use { cursor ->
            while (cursor.moveToNext()) {
                if (cursor.getString(1) == subName && cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                    return@runCatching DocumentsContract.buildDocumentUriUsingTree(tree, cursor.getString(0))
                }
            }
        }
        DocumentsContract.createDocument(resolver, rootFolder, DocumentsContract.Document.MIME_TYPE_DIR, subName)
    }.getOrNull()

    private suspend fun createDocument(record: OfflineDownload, folder: Uri, name: String): Uri {
        val result = DocumentsContract.createDocument(resolver, folder, record.format.mimeType, name)
            ?: throw DownloadFailure("无法在所选目录创建文件。")
        withContext(stateDispatcher) { trackFile(record, result.toString()) }
        return result
    }

    private fun runBlockingOnState(block: () -> Unit) {
        kotlinx.coroutines.runBlocking(stateDispatcher) { block() }
    }

    private fun trackFile(record: OfflineDownload, path: String) {
        try {
            val row = find(record.id) ?: throw IOException("下载记录已被移除。")
            replace(row.copy(pendingPaths = (row.pendingPaths + path).distinct()))
        } catch (error: Exception) {
            runCatching { removeFile(record, path) }
            throw error
        }
    }

    private suspend fun copyToDocument(output: File, uri: Uri, onProgress: (Long, Long) -> Unit = { _, _ -> }) {
        val context = currentCoroutineContext()
        val total = output.length().coerceAtLeast(1L)
        runInterruptible(Dispatchers.IO) {
            var copied = 0L
            var lastEmit = 0L
            (resolver.openOutputStream(uri, "wt") ?: throw DownloadFailure("无法写入所选下载目录。"))
                .use { destination ->
                    output.inputStream().use { source ->
                        val bytes = ByteArray(64 * 1024)
                        while (true) {
                            context.ensureActive()
                            val read = source.read(bytes)
                            if (read < 0) break
                            destination.write(bytes, 0, read)
                            copied += read
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastEmit >= PROGRESS_THROTTLE_MS) {
                                lastEmit = now
                                onProgress(copied, total)
                            }
                        }
                    }
                }
            onProgress(total, total)
            resolver.openAssetFileDescriptor(uri, "r")?.use { file ->
                if (file.length >= 0 && file.length != output.length()) throw DownloadFailure("保存的文件不完整，请重试。")
            } ?: throw DownloadFailure("无法读取保存的文件。")
        }
    }

    private fun cleanInterrupted(record: OfflineDownload) {
        record.path?.let { removeFile(record, it) }
        if (record.sharedDownloads) {
            sharedStorage.cleanInterrupted(record)
        } else if (record.directoryUri == null) {
            val target = privateDestination(record)
            if (target.exists()) removeFile(record, target.absolutePath)
        }
        removePending(record)
    }

    private fun removePending(record: OfflineDownload) = record.pendingPaths.forEach { removeFile(record, it) }

    private fun removeFile(record: OfflineDownload, path: String) {
        if (record.sharedDownloads) {
            sharedStorage.remove(record, path)
        } else if (isContentPath(path)) {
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
            if (!isOwnedPrivateFile(file)) throw IOException("下载路径无效。")
            Files.deleteIfExists(file.toPath())
            val parent = file.parentFile
            if (parent != null && parent != storageRoot.canonicalFile && parent.list()?.isEmpty() == true) {
                runCatching { parent.delete() }
            }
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
                    row.copy(
                        state = DownloadState.QUEUED,
                        progress = null,
                        pendingPaths = if (cleaned) emptyList() else row.pendingPaths,
                    )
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
        interrupted.forEach { removeFile(row, it) }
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

    internal suspend fun close() {
        networkCallback?.let { cb ->
            runCatching { appContext.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
            networkCallback = null
        }
        if (enableForegroundService) OfflineDownloadService.stop()
        scope.coroutineContext[Job]?.cancelAndJoin()
    }

    private class TransferMetric(
        var lastSampleMs: Long = 0L,
        var lastSampleBytes: Long = 0L,
        var speedBytesPerSec: Long = 0L,
        var lastEmitMs: Long = 0L,
        var lastStage: String = "",
    )

    private class DownloadFailure(message: String, cause: Throwable? = null) : IOException(message, cause)

    companion object {
        private const val TAG = "OfflineDownloads"
        private const val TREE_ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        private const val PROGRESS_THROTTLE_MS = 250L
        private const val SPEED_WINDOW_MS = 450L
        private const val TRANSIENT_RETRY_LIMIT = 1
        private const val TRANSIENT_RETRY_DELAY_MS = 1_500L
        private val UNSAFE_NAME = Regex("[\\p{Cc}/\\\\:*?\"<>|]")
        @Volatile private var instance: OfflineDownloadManager? = null

        fun get(context: Context): OfflineDownloadManager = instance ?: synchronized(this) {
            instance ?: OfflineDownloadManager(context.applicationContext).also { instance = it }
        }

        internal fun seriesSubDirectory(title: String): String =
            title.replace(UNSAFE_NAME, "_").trim(' ', '.').take(40).ifBlank { "短剧" }

        internal fun episodeFileName(episodeIndex: Int, totalEpisodes: Int, format: DownloadFormat): String {
            val width = if (totalEpisodes >= 100) 3 else 2
            val padded = episodeIndex.toString().padStart(width, '0')
            return "第${padded}集.${format.extension}"
        }

        internal fun isDeviceOnCellularOnly(context: Context): Boolean {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
            val active = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(active) ?: return false
            val hasCellular = caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
            val hasUnmeteredTransport = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ||
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            return hasCellular && !hasUnmeteredTransport
        }

        private fun isContentPath(path: String) = path.startsWith("content://")
        private fun treeDocument(tree: Uri): Uri = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
    }
}

/**
 * Deduplicates series metadata by series ID so index.json stays compact even when dozens of episodes
 * are added over time with slightly changing comment counts or newly released episodes.
 */
internal object DownloadIndex {
    fun encode(rows: List<OfflineDownload>, settings: DownloadSettings): JSONObject {
        val mergedBySeriesId = linkedMapOf<String, DramaDetail>()
        for (row in rows) {
            val existing = mergedBySeriesId[row.series.id]
            if (existing == null) {
                mergedBySeriesId[row.series.id] = row.series
            } else {
                val mergedEpisodes = LinkedHashMap<String, Episode>()
                existing.episodes.forEach { mergedEpisodes[it.id] = it }
                row.series.episodes.forEach { mergedEpisodes[it.id] = it }
                mergedEpisodes.putIfAbsent(row.episode.id, row.episode)
                mergedBySeriesId[row.series.id] = row.series.copy(
                    cover = row.series.cover.ifBlank { existing.cover },
                    summary = row.series.summary.ifBlank { existing.summary },
                    episodes = mergedEpisodes.values.sortedBy { it.index },
                )
            }
        }
        val snapshots = mergedBySeriesId.values.toList()
        val keys = snapshots.withIndex().associate { it.value.id to it.index }
        return JSONObject().apply {
            put("directoryUri", settings.directoryUri)
            put("directoryName", settings.directoryName)
            put("sharedDownloads", settings.sharedDownloads)
            put("format", settings.format.name)
            put("wifiOnly", settings.wifiOnly)
            put("maxConcurrent", settings.maxConcurrent)
            put("defaultQuality", settings.defaultQuality)
            put("series", JSONArray(snapshots.map { it.encode() }))
            put("downloads", JSONArray().apply {
                rows.forEach { row -> put(JSONObject().apply {
                    put("id", row.id)
                    put("series", keys.getValue(row.series.id))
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
                    put("sharedDownloads", row.sharedDownloads)
                    put("subDirectory", row.subDirectory)
                    put("createdAt", row.createdAt)
                }) }
            })
        }
    }

    fun settings(index: JSONObject): DownloadSettings {
        val folder = index.optional("directoryUri")
        val rawConcurrent = index.optInt("maxConcurrent", DEFAULT_MAX_CONCURRENT)
            .coerceIn(MIN_CONCURRENT_DOWNLOADS, MAX_CONCURRENT_DOWNLOADS)
        return DownloadSettings(
            directoryUri = folder,
            customDirectoryName = if (folder == null) null else index.optString("directoryName", "已选目录"),
            // Pre-upgrade queues keep their individual destination. Only new tasks default to private storage.
            sharedDownloads = folder == null && index.optBoolean("sharedDownloads", false),
            format = index.optional("format")?.let { runCatching { DownloadFormat.valueOf(it) }.getOrNull() } ?: DownloadFormat.MP4,
            wifiOnly = index.optBoolean("wifiOnly", true),
            maxConcurrent = rawConcurrent,
            defaultQuality = index.optString("defaultQuality", ""),
        )
    }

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
            OfflineDownload(
                id = row.getString("id"),
                series = detail,
                episode = episode,
                state = state,
                progress = if (state == DownloadState.COMPLETED) 1f else null,
                path = row.optional("path"),
                fileName = row.getString("fileName"),
                bytes = row.optLong("bytes"),
                error = row.optional("error"),
                format = DownloadFormat.valueOf(row.getString("format")),
                quality = row.optString("quality"),
                directoryUri = row.optional("directoryUri"),
                pendingPaths = if (pending == null) emptyList() else List(pending.length(), pending::getString),
                sharedDownloads = row.optBoolean("sharedDownloads"),
                subDirectory = row.optString("subDirectory", ""),
                createdAt = row.optLong("createdAt", 0L),
            )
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
                if (episode.albumId.isNotEmpty()) put("albumId", episode.albumId)
            }) }
        })
    }

    private fun JSONObject.detail(): DramaDetail {
        val seriesId = getString("id")
        val rows = getJSONArray("episodes")
        val episodes = List(rows.length()) { i ->
            val row = rows.getJSONObject(i)
            Episode(row.getString("id"), row.getInt("index"), row.getString("title"), row.optLong("comments"),
                albumId = row.optString("albumId")).also { it.checkSeries(seriesId) }
        }
        return DramaDetail(seriesId, getString("title"), getString("cover"), getString("summary"), episodes)
    }

    private fun JSONObject.optional(key: String) = if (isNull(key)) null else getString(key)
}
