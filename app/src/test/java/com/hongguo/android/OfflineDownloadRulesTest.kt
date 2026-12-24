// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineDownloadRulesTest {
    @Test fun previousDefaultBecomesPrivateButExistingSharedTaskAndUserFolderRemainIntact() {
        val ep = Episode("e1", 1, "1")
        val detail = DramaDetail("1", "短剧测试", "", "", listOf(ep))
        val row = OfflineDownload(
            "task", detail, ep, DownloadState.COMPLETED, path = "content://media/123",
            fileName = "第01集.mp4", format = DownloadFormat.MP4, sharedDownloads = true,
        )
        val legacy = DownloadIndex.encode(listOf(row), DownloadSettings(sharedDownloads = true))
        legacy.remove("sharedDownloads")
        assertFalse(DownloadIndex.settings(legacy).sharedDownloads)
        assertEquals("应用专用目录", DownloadIndex.settings(legacy).directoryName)
        val existing = DownloadIndex.downloads(legacy).single()
        assertTrue(existing.sharedDownloads)
        assertEquals(row.path, existing.path)
        val custom = JSONObject().put("directoryUri", "content://tree/123").put("directoryName", "我的视频")
        assertEquals("content://tree/123", DownloadIndex.settings(custom).directoryUri)
        assertEquals("我的视频", DownloadIndex.settings(custom).directoryName)
        val explicit = DownloadSettings(sharedDownloads = true)
        assertEquals(explicit, DownloadIndex.settings(DownloadIndex.encode(emptyList(), explicit)))
    }

    @Test fun episodeFileNamePadsDigitsAndAvoidsUuidNoise() {
        assertEquals("第01集.mp4", OfflineDownloadManager.episodeFileName(1, 60, DownloadFormat.MP4))
        assertEquals("第60集.mp4", OfflineDownloadManager.episodeFileName(60, 60, DownloadFormat.MP4))
        assertEquals("第001集.mp4", OfflineDownloadManager.episodeFileName(1, 120, DownloadFormat.MP4))
        assertEquals("第099集.3gp", OfflineDownloadManager.episodeFileName(99, 100, DownloadFormat.THREE_GP))
    }

    @Test fun seriesSubDirectorySanitizesUnsafeCharactersAndFallbacks() {
        assertEquals("霸道总裁_爱上我", OfflineDownloadManager.seriesSubDirectory("霸道总裁/爱上我"))
        assertEquals("短剧", OfflineDownloadManager.seriesSubDirectory("   ...   "))
        assertEquals(40, OfflineDownloadManager.seriesSubDirectory("剧".repeat(60)).length)
    }

    @Test fun downloadSpeedFormattingHandlesUnitsCleanly() {
        assertEquals("", formatDownloadSpeed(0L))
        assertEquals("1 KB/s", formatDownloadSpeed(512L))
        assertEquals("512 KB/s", formatDownloadSpeed(512L * 1024L))
        assertEquals("2.5 MB/s", formatDownloadSpeed((2.5 * 1024 * 1024).toLong()))
    }

    @Test fun notificationStateSummarizesSingleAndMultiDownloads() {
        val detail = DramaDetail("1", "短剧测试", "", "", listOf(Episode("e1", 1, "1"), Episode("e2", 2, "2")))
        val single = OfflineDownload(
            id = "id-1",
            series = detail,
            episode = detail.episodes[0],
            state = DownloadState.DOWNLOADING,
            progress = 0.5f,
            fileName = "第01集.mp4",
            format = DownloadFormat.MP4,
            downloadedBytes = 5L * 1024 * 1024,
            totalBytes = 10L * 1024 * 1024,
            speedBytesPerSec = 2L * 1024 * 1024,
        )
        val singleState = OfflineDownloadService.buildState(listOf(single), queuedCount = 3, totalSpeed = 2L * 1024 * 1024)
        assertTrue(singleState.title.contains("短剧测试"))
        assertTrue(singleState.title.contains("第 1 集"))
        assertEquals(50, singleState.progressPercent)
        assertTrue(singleState.subtitle.contains("2.0 MB/s"))
        assertTrue(singleState.subtitle.contains("待下 3 集"))

        val second = single.copy(id = "id-2", episode = detail.episodes[1], progress = 0.7f)
        val multiState = OfflineDownloadService.buildState(listOf(single, second), queuedCount = 0, totalSpeed = 3L * 1024 * 1024)
        assertEquals("正在同时下载 2 集", multiState.title)
        assertEquals(60, multiState.progressPercent)
        assertFalse(multiState.subtitle.contains("待下"))
    }
}
