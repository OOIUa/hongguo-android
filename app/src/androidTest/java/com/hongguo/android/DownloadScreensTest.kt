package com.hongguo.android

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadScreensTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun downloadEntryMatchesOtherMyMenuRows() {
        compose.onNodeWithTag("nav_mine").performClick()

        fun rowHeight(tag: String) = compose.onNodeWithTag(tag)
            .performScrollTo().assertIsDisplayed().fetchSemanticsNode().size.height
        fun titleLeft(title: String) = compose.onNodeWithText(title, useUnmergedTree = true)
            .fetchSemanticsNode().positionInRoot.x

        val height = rowHeight("my_downloads")
        val left = titleLeft("下载管理")
        assertEquals(height, rowHeight("my_settings"))
        assertEquals(left, titleLeft("软件设置"), 0.5f)
        assertEquals(height, rowHeight("my_about"))
        assertEquals(left, titleLeft("关于软件"), 0.5f)
    }

    @Test fun downloadManagerAndFormatSettingsOpenFromMyPage() {
        val manager = OfflineDownloadManager.get(compose.activity)
        val originalFormat = manager.settings.value.format
        val newFormat = if (originalFormat == DownloadFormat.MP4) DownloadFormat.THREE_GP else DownloadFormat.MP4

        try {
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("my_downloads").performScrollTo().performClick()
            compose.onNodeWithTag("downloads_screen").assertIsDisplayed()
            compose.onNodeWithTag("downloads_back").performClick()

            compose.onNodeWithTag("my_settings").performScrollTo().performClick()
            compose.onNodeWithTag("settings_downloads").performScrollTo().performClick()
            compose.onNodeWithTag("download_settings_screen").assertIsDisplayed()
            compose.onNodeWithTag("download_wifi_only").assertIsDisplayed()
            compose.onNodeWithTag("download_concurrent_2").assertIsDisplayed()
            compose.onNodeWithTag("download_quality_1080p").assertIsDisplayed()
            compose.onNodeWithTag("download_change_directory").assertIsDisplayed()
            compose.onNodeWithTag("download_choose_format").performScrollTo().performClick()
            compose.onNodeWithTag("download_format_${newFormat.name}").performClick()
            compose.waitUntil(5_000) { manager.settings.value.format == newFormat }
            compose.waitForIdle()
            compose.onNodeWithTag("download_choose_format").performScrollTo().assertTextContains(newFormat.label)
            assertEquals(newFormat, manager.settings.value.format)
        } finally {
            runBlocking { manager.setFormat(originalFormat) }
        }
    }
}

@RunWith(AndroidJUnit4::class)
class GroupedDownloadScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun longEpisodePickerKeepsItsActionsVisibleWhenScrolled() {
        val root = Files.createTempDirectory(compose.activity.cacheDir.toPath(), "picker-").toFile()
        val manager = OfflineDownloadManager(compose.activity, root, enableForegroundService = false)
        try {
            val episodes = (1..121).map { Episode("ep$it", it, "第 $it 集") }
            val detail = DramaDetail("fixture", "横屏缓存选集", "", "", episodes)
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    DownloadEpisodePicker(detail, "", manager, onOpenManager = {}, onDismiss = {})
                }
            }
            compose.onNodeWithTag("download_enqueue").assertIsDisplayed()
            compose.onNodeWithTag("download_picker_grid").performScrollToIndex(30)
            compose.onNodeWithTag("download_select_episode_30").assertIsDisplayed().performClick()
            compose.onNodeWithTag("download_enqueue").assertIsDisplayed().assertIsEnabled()
            compose.onNodeWithTag("download_picker_open_manager").assertIsDisplayed()
        } finally {
            runBlocking { manager.close() }
            root.deleteRecursively()
        }
    }

    @Test fun groupsDownloadsUnderTheirDramaPostersAndReturnsFromTheEpisodeList() {
        val root = Files.createTempDirectory(compose.activity.cacheDir.toPath(), "grouped-downloads-").toFile()
        val manager = OfflineDownloadManager(compose.activity, root, useSharedDownloadDirectory = false) { _, _, _, target, _ ->
            target.writeBytes(byteArrayOf(1, 2, 3, 4))
        }
        try {
            val first = DramaDetail(
                "1200", "下载短剧一", poster(root.resolve("first.png"), android.graphics.Color.GREEN), "",
                listOf(Episode("1201", 1, "第一集"), Episode("1202", 2, "第二集"), Episode("1203", 3, "第三集")),
            )
            val second = DramaDetail(
                "1300", "下载短剧二", poster(root.resolve("second.png"), android.graphics.Color.BLUE), "",
                listOf(Episode("1301", 1, "第一集")),
            )
            val downloads = runBlocking {
                assertEquals(2, manager.enqueue(first, first.episodes.take(2), "720p"))
                assertEquals(1, manager.enqueue(second, second.episodes, "720p"))
                withTimeout(8_000) {
                    manager.downloads.first { list -> list.size == 3 && list.all { it.state == DownloadState.COMPLETED } }
                }
            }
            assertEquals("第01集.mp4", downloads.first { it.episode.id == "1201" }.fileName)
            assertEquals("下载短剧一", downloads.first { it.episode.id == "1201" }.subDirectory)
            val firstTasks = downloads.filter { it.series.id == first.id }
            val secondTask = downloads.single { it.series.id == second.id }
            var screenBackCalls = 0
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    DownloadManagerScreen(manager, activeDownloadId = null, onPlay = {}, onBack = { screenBackCalls++ })
                }
            }

            compose.onNodeWithTag("downloads_screen").assertIsDisplayed()
            compose.onAllNodesWithTag("download_series_${first.id}").assertCountEquals(1)
            compose.onAllNodesWithTag("download_series_${second.id}").assertCountEquals(1)
            compose.onNodeWithTag("download_series_${first.id}").assertTextContains("已下载 2/3 集", substring = true)
            downloads.forEach { compose.onNodeWithTag("download_task_${it.id}").assertDoesNotExist() }
            compose.waitUntil(5_000) {
                val firstImage = compose.onNodeWithTag("download_cover_${first.id}", useUnmergedTree = true).captureToImage().toPixelMap()
                val secondImage = compose.onNodeWithTag("download_cover_${second.id}", useUnmergedTree = true).captureToImage().toPixelMap()
                firstImage[firstImage.width / 2, firstImage.height / 2] == Color.Green &&
                    secondImage[secondImage.width / 2, secondImage.height / 2] == Color.Blue
            }

            compose.onNodeWithTag("download_series_${first.id}").performClick()
            compose.onNodeWithTag("download_episode_list").assertIsDisplayed()
            firstTasks.forEach { compose.onNodeWithTag("download_task_${it.id}").assertIsDisplayed() }
            compose.onNodeWithTag("download_task_${secondTask.id}").assertDoesNotExist()
            pressBack()

            compose.onNodeWithTag("download_episode_list").assertDoesNotExist()
            compose.onNodeWithTag("download_series_${second.id}").performClick()
            compose.onNodeWithTag("download_task_${secondTask.id}").assertIsDisplayed()
            firstTasks.forEach { compose.onNodeWithTag("download_task_${it.id}").assertDoesNotExist() }
            compose.onNodeWithTag("download_series_back").performClick()
            compose.onNodeWithTag("download_series_${first.id}").assertIsDisplayed()
            compose.runOnIdle { assertEquals(0, screenBackCalls) }
        } finally {
            runBlocking { manager.close() }
            root.deleteRecursively()
        }
    }

    private fun poster(file: File, color: Int): String {
        val bitmap = Bitmap.createBitmap(70, 100, Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(color)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            return Uri.fromFile(file).toString()
        } finally {
            bitmap.recycle()
        }
    }
}
