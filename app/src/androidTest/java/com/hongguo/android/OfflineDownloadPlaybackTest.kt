package com.hongguo.android

import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.api.util.Config
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineDownloadPlaybackTest {
    @Test fun completedEpisodeRendersAfterItsPlaybackCacheIsCleared() {
        val fixtureId = System.nanoTime().toULong().toString()
        val first = Episode("${fixtureId}1", 1, "第 1 集")
        val second = Episode("${fixtureId}2", 2, "第 2 集")
        val detail = DramaDetail(fixtureId, "下载播放回归", "", "", listOf(first, second))
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache").apply { mkdirs() }
        val cached = File(cache, "${first.id}_best.resolution.play.mp4")
        writeDownloadFixtureMp4(cached)

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var model: HongguoViewModel
            lateinit var activity: MainActivity
            scenario.onActivity {
                activity = it
                model = ViewModelProvider(it)[HongguoViewModel::class.java]
            }
            val manager = model.downloadManager
            val settings = manager.settings.value
            try {
                runBlocking {
                    manager.setFormat(DownloadFormat.MP4)
                    assertEquals(1, manager.enqueue(detail, listOf(first), ""))
                }
                await("Download from validated playback cache") {
                    manager.downloads.value.any { it.series.id == fixtureId && it.state in setOf(DownloadState.COMPLETED, DownloadState.FAILED) }
                }
                val record = manager.downloads.value.single { it.series.id == fixtureId }
                assertEquals(record.error, DownloadState.COMPLETED, record.state)
                runBlocking { CacheStorage.clear(activity, CacheCategory.MEDIA) }
                assertFalse(cached.exists())
                val path = requireNotNull(record.path)
                if (record.directoryUri == null) {
                    assertTrue(File(path).isFile)
                } else {
                    assertEquals("content", Uri.parse(path).scheme)
                    activity.contentResolver.openInputStream(Uri.parse(path)).use { input ->
                        assertTrue(requireNotNull(input).read() >= 0)
                    }
                }

                scenario.onActivity {
                    model.openDownloadManager()
                    model.playDownload(record)
                }
                await("Render a frame from the completed download") {
                    model.state.value.firstFrameRendered || model.state.value.playbackError != null
                }
                assertNull(model.state.value.playbackError)
                assertEquals(record.path, model.state.value.video?.path)
                scenario.onActivity { model.nextEpisode() }
                await("Report that the next episode has no offline file") { model.state.value.playbackError != null }
                assertEquals("本集未下载。", model.state.value.playbackError)
                scenario.onActivity { model.closePlayer() }
                assertEquals(AppTab.DOWNLOADS, model.state.value.tab)
            } finally {
                scenario.onActivity { if (model.state.value.playerOpen) model.closePlayer() }
                manager.downloads.value.filter { it.series.id == fixtureId }.forEach { manager.delete(it.id) }
                await("Remove downloaded test file") { manager.downloads.value.none { it.series.id == fixtureId } }
                runBlocking { manager.setFormat(settings.format) }
                cached.delete()
            }
        }
    }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 12_000L
        while (!condition() && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(40L)
        assertTrue(message, condition())
    }
}
