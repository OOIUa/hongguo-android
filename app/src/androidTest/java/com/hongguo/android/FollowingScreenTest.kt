package com.hongguo.android

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FollowingScreenTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val first = FollowingEntry(
        DramaCard("001", "山野春潮", "", 70, "连载", "009", 65),
        baseline = 66, updatedAt = 125, serializing = true, updateFrequency = "每日更新 1 集",
    )
    private val second = FollowingEntry(DramaCard("002", "第二部", "", 78, ""), baseline = 78, updatedAt = 101)

    @Test fun storeKeepsGuestAndEachAccountSeparateAfterReopening() {
        val context = compose.activity.applicationContext
        val name = "following_test_${System.nanoTime()}"
        try {
            val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
            val store = FollowingStore(preferences)
            assertTrue(store.save(null, listOf(first, second, first)))
            assertTrue(store.save("guest", listOf(second)))
            assertTrue(store.save("xyz", listOf(first.copy(serializing = false))))
            val reopened = FollowingStore(preferences)
            assertEquals(listOf(first, second), reopened.load(null))
            assertEquals(listOf(second), reopened.load("guest"))
            assertEquals(listOf(first.copy(serializing = false)), reopened.load("xyz"))
            assertTrue(reopened.save("guest", emptyList()))
            assertTrue(reopened.load("guest").isEmpty())
            assertEquals(listOf(first, second), reopened.load(null))
        } finally {
            context.deleteSharedPreferences(name)
        }
    }

    @Test fun listActionsRefreshOpenPickAndRemoveOnlyAfterConfirmation() {
        var entries by mutableStateOf(listOf(first, second))
        var editing by mutableStateOf(false)
        val history = listOf(
            LibraryEntry(first.card, episodeIndex = 66, completed = true),
            LibraryEntry(second.card, episodeIndex = 78, completed = true),
        )
        var opened: String? = null
        var picking: String? = null
        var refreshed = false
        compose.setContent {
            HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) {
                FollowingScreen(
                    entries, history, editing, onEditingChange = { editing = it },
                    onOpen = { opened = it.id }, onEpisodes = { picking = it.id },
                    onRemove = { ids -> entries = entries.filterNot { it.card.id in ids } },
                    refreshing = false, onRefresh = { refreshed = true },
                )
            }
        }
        compose.onNodeWithTag("following_refresh").performClick()
        compose.onNodeWithText("有更新").assertIsDisplayed()
        compose.onNodeWithText("看第 67 集", useUnmergedTree = true).assertIsDisplayed()
        compose.onNodeWithTag("following_item_001").performClick()
        compose.onNodeWithTag("following_episodes_001").performClick()
        compose.runOnIdle {
            assertTrue(refreshed)
            assertEquals("001", opened)
            assertEquals("001", picking)
            editing = true
        }
        compose.onNodeWithTag("following_remove").assertIsNotEnabled()
        compose.onNodeWithTag("following_select_all").performClick()
        compose.onNodeWithTag("following_remove").performClick()
        compose.onNodeWithText("保留追更").performClick()
        compose.runOnIdle { assertEquals(2, entries.size) }
        compose.onNodeWithTag("following_item_001").performClick()
        compose.onNodeWithTag("following_remove").performClick()
        compose.onNodeWithTag("following_confirm_remove").performClick()
        compose.runOnIdle { assertEquals(listOf(first), entries) }
    }
}
