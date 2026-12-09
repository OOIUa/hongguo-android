package com.hongguo.android

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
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
        var manager = OfflineDownloadManager(context, root) { episode, _, _, target, _ ->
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
            manager = OfflineDownloadManager(context, root) { _, _, _, target, _ -> target.writeBytes(byteArrayOf(1, 2, 3, 4)) }
            val restored = await(manager, third, DownloadState.COMPLETED)
            assertEquals(updated.episodes, restored.series.episodes)
            assertEquals(DownloadFormat.THREE_GP, manager.settings.value.format)
            val restoredFirst = await(manager, first, DownloadState.COMPLETED)
            assertEquals("720p", restoredFirst.quality)
            assertEquals(detail.episodes, restoredFirst.series.episodes)

            assertTrue(manager.setPlaybackInUse(restoredFirst.id))
            manager.delete(restoredFirst.id)
            assertNotNull(manager.verifiedVideo(restoredFirst))
            manager.setPlaybackInUse(null)
            manager.delete(restoredFirst.id)
            withTimeout(8_000) { manager.downloads.first { rows -> rows.none { it.id == restoredFirst.id } } }
            assertFalse(File(requireNotNull(restoredFirst.path)).exists())

            File(requireNotNull(restored.path)).writeText("")
            assertNull(manager.verifiedVideo(restored))
            val unreadable = await(manager, third, DownloadState.FAILED)
            manager.retry(unreadable.id)
            assertNotNull(manager.verifiedVideo(await(manager, third, DownloadState.COMPLETED)))
        } finally {
            manager.close()
            root.deleteRecursively()
        }
        Unit
    }

    @Test fun interruptedTransferRestartsAndReplacesUncommittedFile() = runBlocking {
        val root = newRoot()
        var manager = OfflineDownloadManager(context, root) { _, _, _, target, _ -> target.writeBytes(byteArrayOf(1, 2, 3)) }
        try {
            assertEquals(1, manager.enqueue(detail, listOf(first), ""))
            val initial = await(manager, first, DownloadState.COMPLETED)
            manager.close()

            val index = File(root, "index.json")
            val interrupted = JSONObject(index.readText())
            interrupted.getJSONArray("downloads").getJSONObject(0).put("state", DownloadState.DOWNLOADING.name)
            index.writeText(interrupted.toString())
            val starts = AtomicInteger()
            manager = OfflineDownloadManager(context, root) { _, _, _, target, _ ->
                starts.incrementAndGet()
                delay(25)
                target.writeBytes(byteArrayOf(4, 5, 6, 7))
            }
            val restored = await(manager, first, DownloadState.COMPLETED)
            assertEquals(initial.id, restored.id)
            assertEquals(initial.path, restored.path)
            assertEquals(1, starts.get())
            assertEquals(listOf<Byte>(4, 5, 6, 7), File(requireNotNull(restored.path)).readBytes().toList())
            assertNotNull(manager.verifiedVideo(restored))
        } finally {
            manager.close()
            root.deleteRecursively()
        }
        Unit
    }

    private fun newRoot() = Files.createTempDirectory(context.filesDir.toPath(), "offline-index-test-").toFile()

    private suspend fun await(manager: OfflineDownloadManager, episode: Episode, state: DownloadState): OfflineDownload =
        withTimeout(8_000) {
            manager.downloads.first { rows -> rows.any { it.episode == episode && it.state == state } }
                .single { it.episode == episode }
        }
}
