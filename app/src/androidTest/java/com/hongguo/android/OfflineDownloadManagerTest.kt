package com.hongguo.android

import android.content.ContentResolver
import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadManagerTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val first = Episode("1001", 1, "第一集")
    private val second = Episode("1002", 2, "第二集")
    private val detail = DramaDetail("1000", "下载测试", "", "", listOf(first, second))

    @Test fun cancellationLetsNextEpisodeRunAndSettingsAndCatalogSurviveRestart() = runBlocking {
        val root = newRoot()
        val attempts = AtomicInteger()
        var manager = OfflineDownloadManager(context, root, enableForegroundService = false) { episode, _, _, target, _ ->
            target.writeBytes(byteArrayOf(1, 2, 3, 4))
            if (episode == first && attempts.incrementAndGet() == 1) awaitCancellation()
        }
        try {
            assertEquals(2, manager.enqueue(detail, listOf(first, second), "720p"))
            assertEquals(0, manager.enqueue(detail, listOf(second), "720p"))
            val downloading = await(manager, first, DownloadState.DOWNLOADING)
            manager.cancel(downloading.id)
            await(manager, first, DownloadState.CANCELLED)
            val completedSecond = await(manager, second, DownloadState.COMPLETED)
            assertNotNull(manager.verifiedVideo(completedSecond))

            manager.retry(downloading.id)
            await(manager, first, DownloadState.COMPLETED)
            val third = Episode("1003", 3, "第三集")
            val updated = detail.copy(episodes = detail.episodes + third)
            assertEquals(1, manager.enqueue(updated, listOf(third), ""))
            await(manager, third, DownloadState.COMPLETED)
            manager.setFormat(DownloadFormat.THREE_GP)

            manager.close()
            rewriteAsPrivateIndex(root)
            manager = OfflineDownloadManager(context, root) { _, _, _, target, _ -> target.writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val restored = await(manager, third, DownloadState.COMPLETED)
            assertEquals(updated.episodes, restored.series.episodes)
            assertEquals(DownloadFormat.THREE_GP, manager.settings.value.format)
            assertEquals("应用专用目录", manager.settings.value.directoryName)
            val restoredFirst = await(manager, first, DownloadState.COMPLETED)
            assertFalse("Old saved files must keep their application-specific location", restoredFirst.sharedDownloads)
            assertEquals("720p", restoredFirst.quality)
            assertEquals(updated.episodes, restoredFirst.series.episodes)

            assertTrue(manager.setPlaybackInUse(restoredFirst.id))
            manager.delete(restoredFirst.id)
            withTimeout(8_000) { manager.errorNotice.first { it != null } }
            assertNotNull(manager.verifiedVideo(restoredFirst))
            manager.setPlaybackInUse(null)
            manager.delete(restoredFirst.id)
            withTimeout(8_000) { manager.downloads.first { rows -> rows.none { it.id == restoredFirst.id } } }
            withTimeout(8_000) { manager.errorNotice.first { it == null } }
            assertFalse(File(requireNotNull(restoredFirst.path)).exists())

            File(requireNotNull(restored.path)).writeText("")
            assertNull(manager.verifiedVideo(restored))
            val unreadable = await(manager, third, DownloadState.FAILED)
            manager.retry(unreadable.id)
            val retried = await(manager, third, DownloadState.COMPLETED)
            assertFalse(retried.sharedDownloads)
            assertEquals(restored.path, retried.path)
            assertNotNull(manager.verifiedVideo(retried))
        } finally {
            manager.close()
            root.deleteRecursively()
        }
        Unit
    }

    @Test fun interruptedPrivateTransferCompletesInItsOriginalDirectoryAfterUpgrade() = runBlocking {
        val root = newRoot()
        var manager = OfflineDownloadManager(context, root, enableForegroundService = false) { _, _, _, target, _ ->
            target.writeBytes(byteArrayOf(1, 2, 3))
        }
        try {
            assertEquals(1, manager.enqueue(detail, listOf(first), ""))
            val initial = await(manager, first, DownloadState.COMPLETED)
            manager.close()

            rewriteAsPrivateIndex(root, initial.id)
            val starts = AtomicInteger()
            manager = OfflineDownloadManager(context, root) { _, _, _, target, _ ->
                starts.incrementAndGet()
                delay(25)
                target.writeBytes(byteArrayOf(4, 5, 6, 7))
            }
            val restored = await(manager, first, DownloadState.COMPLETED)
            assertEquals(initial.id, restored.id)
            assertEquals(initial.path, restored.path)
            assertFalse(restored.sharedDownloads)
            assertEquals(1, starts.get())
            assertEquals(listOf<Byte>(4, 5, 6, 7), File(requireNotNull(restored.path)).readBytes().toList())
            assertNotNull(manager.verifiedVideo(restored))
        } finally {
            manager.close()
            root.deleteRecursively()
        }
        Unit
    }

    @Test fun privateDownloadsSurviveRestartAndDoNotClobberAnotherSeriesWithSameTitle() = runBlocking {
        val root = newRoot()
        fun open() = OfflineDownloadManager(
            context, root, enableForegroundService = false, isCellularOnlyNetwork = { false },
        ) { _, _, _, target, _ -> target.writeBytes(byteArrayOf(1, 2, 3)) }
        var manager = open()
        try {
            val sameTitle = detail.copy(title = "pending")
            val other = sameTitle.copy(id = "2000", episodes = listOf(second.copy(index = 1)))
            manager.enqueue(sameTitle, listOf(first))
            manager.enqueue(other, other.episodes)
            val rows = withTimeout(8_000) {
                manager.downloads.first { it.size == 2 && it.all { row -> row.state == DownloadState.COMPLETED } }
            }
            assertEquals(2, rows.map { it.path }.distinct().size)
            manager.close()
            manager = open()
            for (row in rows) {
                assertFalse(row.sharedDownloads)
                assertNull(row.directoryUri)
                assertEquals(root.canonicalFile, File(requireNotNull(row.path)).canonicalFile.parentFile)
                assertNotNull(manager.verifiedVideo(row))
            }
        } finally {
            manager.close()
            root.deleteRecursively()
        }
    }

    @Test fun explicitPublicDownloadAndDeletionRemoveOnlyTheOwnedFile() = runBlocking {
        grantLegacyDownloadStoragePermission(context)
        val root = newRoot()
        val manager = OfflineDownloadManager(context, root) { _, _, _, target, _ -> writeDownloadFixtureMp4(target) }
        try {
            manager.setDirectory(null, sharedDownloads = true)
            assertEquals(1, manager.enqueue(detail, listOf(first), ""))
            val completed = await(manager, first, DownloadState.COMPLETED)
            manager.setDirectory(null)
            assertFalse(manager.settings.value.sharedDownloads)
            assertSharedDownload(context, completed)
            assertNotNull(manager.verifiedVideo(completed))

            manager.delete(completed.id)
            withTimeout(8_000) { manager.downloads.first { it.isEmpty() } }
            val path = requireNotNull(completed.path)
            val uri = Uri.parse(path)
            if (uri.scheme == ContentResolver.SCHEME_CONTENT) {
                val readable = runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } }
                    .getOrNull() == true
                assertFalse("The owned MediaStore asset must be deleted with its record", readable)
            } else {
                assertFalse(File(path).exists())
            }
        } finally {
            try {
                for (record in manager.downloads.value) manager.delete(record.id)
                withTimeout(8_000) { manager.downloads.first { it.isEmpty() } }
            } finally {
                manager.close()
                root.deleteRecursively()
            }
        }
        Unit
    }

    @SdkSuppress(minSdkVersion = Build.VERSION_CODES.Q)
    @Test fun sharedDownloadWithMediaStoreFilesUriSurvivesRestartAndDeletesOnlyItsOwnFile() = runBlocking {
        val root = newRoot()
        fun open() = OfflineDownloadManager(
            context, root, enableForegroundService = false, isCellularOnlyNetwork = { false },
        ) { _, _, _, target, _ -> writeDownloadFixtureMp4(target) }
        var manager = open()
        val resolver = context.contentResolver
        var created: Uri? = null
        fun exists(uri: Uri) = resolver.query(uri, arrayOf("_id"), null, null, null)!!.use { it.moveToFirst() }
        try {
            manager.setDirectory(null, sharedDownloads = true)
            val series = detail.copy(title = "下载测试-" + UUID.randomUUID().toString().take(8))
            assertEquals(1, manager.enqueue(series, listOf(first), ""))
            val completed = await(manager, first, DownloadState.COMPLETED)
            val original = Uri.parse(requireNotNull(completed.path))
            created = original
            manager.close()
            val files = MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val alias = ContentUris.withAppendedId(files, ContentUris.parseId(original))
            assertTrue(exists(alias))
            val storage = SharedDownloadStorage(context)
            fun rejected(record: OfflineDownload, uri: Uri) {
                val failure = runCatching { storage.remove(record, uri.toString()) }.exceptionOrNull()
                assertTrue(failure is DownloadStorageException)
                assertTrue(exists(original))
            }
            rejected(completed.copy(subDirectory = "另一个目录"), alias)
            rejected(completed, alias.buildUpon().appendQueryParameter("x", "1").build())
            rejected(completed, alias.buildUpon().authority("other").build())
            rejected(completed, ContentUris.withAppendedId(MediaStore.Files.getContentUri("external"), ContentUris.parseId(original)))

            // The provider may return this exact Files URI at insert time, e.g. for a hidden folder.
            val index = File(root, "index.json")
            val json = JSONObject(index.readText())
            val entry = json.getJSONArray("downloads").getJSONObject(0).put("path", alias.toString())
            entry.put("fileName", "别的剧集.mp4")
            index.writeText(json.toString())
            manager = open()
            val mismatch = await(manager, first, DownloadState.COMPLETED)
            manager.deleteMany(listOf(mismatch.id))
            val notice = withTimeout(8_000) { manager.errorNotice.first { it != null } }
            assertEquals("下载文件不属于此记录。", notice)
            assertEquals(notice, manager.downloads.value.single().error)
            assertTrue(exists(original))
            manager.close()

            entry.put("fileName", completed.fileName)
            index.writeText(json.toString())
            manager = open()
            val restored = await(manager, first, DownloadState.COMPLETED)
            assertEquals(alias.toString(), restored.path)
            manager.delete(restored.id)
            withTimeout(8_000) { manager.downloads.first { it.isEmpty() } }
            assertFalse(exists(original))
            assertFalse(exists(alias))
        } finally {
            manager.close()
            created?.let { if (exists(it)) resolver.delete(it, null, null) }
            root.deleteRecursively()
        }
        Unit
    }

    @Test fun pauseResumeWifiGateRequeueAndBatchSeriesDeleteWorkCleanly() = runBlocking {
        val root = newRoot()
        var cellularOnly = true
        val third = Episode("1003", 3, "第三集")
        val threeEp = detail.copy(episodes = listOf(first, second, third))
        val activeConcurrency = AtomicInteger()
        val peakConcurrency = AtomicInteger()
        val manager = OfflineDownloadManager(
            context = context,
            storageRoot = root,
            enableForegroundService = false,
            isCellularOnlyNetwork = { cellularOnly },
        ) { _, _, _, target, _ ->
            val current = activeConcurrency.incrementAndGet()
            peakConcurrency.accumulateAndGet(current, ::maxOf)
            try {
                delay(120)
                target.writeBytes(byteArrayOf(1, 2, 3, 4))
            } finally {
                activeConcurrency.decrementAndGet()
            }
        }
        try {
            assertEquals(3, manager.enqueue(threeEp, threeEp.episodes, "1080p"))
            withTimeout(4_000) { manager.summary.first { it.waitingForWifi && it.queuedCount == 3 } }
            assertEquals(0, peakConcurrency.get())

            manager.pauseAll()
            withTimeout(4_000) { manager.downloads.first { rows -> rows.size == 3 && rows.all { it.state == DownloadState.PAUSED } } }

            // Re-enqueuing paused episodes replaces and queues them again cleanly.
            assertEquals(3, manager.enqueue(threeEp, threeEp.episodes, "720p"))
            manager.allowCellularOnce()
            withTimeout(8_000) { manager.downloads.first { rows -> rows.size == 3 && rows.all { it.state == DownloadState.COMPLETED } } }
            assertTrue("Default concurrent limit (2) should download in parallel", peakConcurrency.get() >= 2)
            assertEquals("第01集.mp4", manager.downloads.value.first { it.episode == first }.fileName)

            manager.deleteSeries(threeEp.id)
            withTimeout(8_000) { manager.downloads.first { it.isEmpty() } }
        } finally {
            manager.close()
            root.deleteRecursively()
        }
        Unit
    }

    /** Use the on-disk shape shipped before public downloads were introduced. */
    private fun rewriteAsPrivateIndex(root: File, interruptedId: String? = null) {
        val index = File(root, "index.json")
        val json = JSONObject(index.readText())
        json.put("directoryName", "应用专用目录")
        val rows = json.getJSONArray("downloads")
        for (position in 0 until rows.length()) {
            val row = rows.getJSONObject(position)
            row.remove("sharedDownloads")
            if (row.getString("id") == interruptedId) row.put("state", DownloadState.DOWNLOADING.name)
        }
        index.writeText(json.toString())
    }

    private fun newRoot() = Files.createTempDirectory(context.filesDir.toPath(), "offline-index-test-").toFile()

    private suspend fun await(manager: OfflineDownloadManager, episode: Episode, state: DownloadState): OfflineDownload =
        withTimeout(8_000) {
            manager.downloads.first { rows -> rows.any { it.episode == episode && it.state == state } }
                .single { it.episode == episode }
        }
}
