package com.hongguo.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadScreensTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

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
            compose.onNodeWithTag("download_change_directory").assertIsDisplayed()
            compose.onNodeWithTag("download_choose_format").performClick()
            compose.onNodeWithTag("download_format_${newFormat.name}").performClick()
            compose.waitUntil(5_000) { manager.settings.value.format == newFormat }
            compose.onNodeWithTag("download_choose_format").assertTextContains(newFormat.label)
            assertEquals(newFormat, manager.settings.value.format)
        } finally {
            runBlocking { manager.setFormat(originalFormat) }
        }
    }
}
