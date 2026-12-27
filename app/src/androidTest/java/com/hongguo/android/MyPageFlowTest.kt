package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSection
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MyPageFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun myReservationsOpensAnIndependentListAndBackReturnsToMine() {
        compose.onNodeWithTag("nav_mine").performClick()
        compose.onNodeWithTag("my_reservations").performScrollTo().performClick()
        compose.onNodeWithTag("my_reservations_screen").assertExists()
        compose.onNodeWithTag("calendar_upcoming_list").assertExists()
        compose.onNodeWithTag("reservation_reminders").performScrollTo().assertExists()
        compose.onNodeWithTag("nav_mine").assertDoesNotExist()
        compose.onNodeWithTag("my_reservations_back").performClick()
        compose.onNodeWithTag("my_screen").assertExists()
    }

    @Test fun watchStatsOpensFromMyMenuAndReturnsWithoutChangingHistory() {
        compose.onNodeWithTag("nav_mine").performClick()
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val history = model.state.value.history
        val entry = compose.onNodeWithTag("my_watch_stats")
        entry.performScrollTo().assertTextContains("观看统计").performClick()
        compose.onNodeWithTag("watch_stats_screen").assertExists()
        compose.onNodeWithTag("nav_mine").assertDoesNotExist()
        compose.onNodeWithTag("watch_stats_back").performClick()
        compose.onNodeWithTag("my_screen").assertExists()
        entry.performScrollTo().performClick()
        compose.onNodeWithTag("my_watch_heatmap").assertExists()
        pressBack()
        compose.waitUntil(5_000) { model.state.value.tab == AppTab.MINE }
        assertEquals(history, model.state.value.history)
        compose.onNodeWithTag("my_settings").performScrollTo().performClick()
        compose.onNodeWithTag("settings_storage").performScrollTo().performClick()
        compose.onNodeWithTag("storage_backup_export").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("storage_backup_import").performScrollTo().assertIsEnabled()
        compose.onNodeWithTag("storage_clear_watch_stats").performScrollTo().assertExists()
    }

    @Test fun myPageOwnsHistoryUpdatesAndPersistentSettings() {
        lateinit var model: HongguoViewModel
        lateinit var updater: UpdateViewModel
        compose.runOnIdle {
            model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java]
            updater = ViewModelProvider(compose.activity)[UpdateViewModel::class.java]
        }
        val originalAutoplay = model.state.value.autoPlayNext
        val originalPreload = model.state.value.preloadNext
        val originalRecommend = model.state.value.preloadRecommend
        val originalAutomatic = updater.state.value.automaticChecksEnabled
        val app = compose.activity.application
        val updatePreferences = app.getSharedPreferences("app_updates", 0)
        val originalBeta = updatePreferences.all["beta_updates"] as? Boolean
        try {
            compose.onNodeWithTag("update_check").assertDoesNotExist()
            compose.onNodeWithTag("nav_history").assertDoesNotExist()
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("my_screen").assertExists()
            compose.onNodeWithText("看过").assertDoesNotExist()
            compose.onNodeWithTag("my_favorites").assertTextContains("我的收藏")
                .assertTextContains("${model.state.value.chaseFavorites.size} 部").performScrollTo().performClick()
            assertEquals(AppTab.LOCAL_FAVORITES, model.state.value.tab)
            pressBack()
            compose.waitUntil(5_000) { model.state.value.tab == AppTab.MINE }
            compose.onNodeWithTag("my_history").assertTextContains("观看历史")
                .assertTextContains("${model.state.value.history.size} 部").performScrollTo().performClick()
            assertEquals(AppTab.PLAY_HISTORY, model.state.value.tab)
            compose.onNodeWithTag("play_history_screen").assertExists()
            compose.onNodeWithTag("play_history_local").assertDoesNotExist()
            compose.onNodeWithTag("play_history_account_tab").assertDoesNotExist()
            pressBack()
            compose.waitUntil(5_000) { model.state.value.tab == AppTab.MINE }
            compose.onNodeWithTag("my_settings").performScrollTo().performClick()
            compose.onNodeWithTag("settings_account").performScrollTo().performClick()
            compose.onNodeWithTag("account_settings_screen").assertExists()
            compose.onNodeWithTag("account_sync_switch").assertExists()
            compose.onNodeWithTag("account_settings_open_account").performScrollTo().performClick()
            compose.onNodeWithTag("account_screen").assertExists()
            compose.onNodeWithTag("account_back").performClick()
            compose.onNodeWithTag("account_settings_screen").assertExists()
            compose.onNodeWithTag("account_settings_back").performClick()
            compose.onNodeWithTag("settings_playback").performScrollTo().performClick()
            compose.onNodeWithTag("settings_autoplay").performScrollTo().performClick()
            compose.onNodeWithTag("settings_preload").performScrollTo().performClick()
            assertEquals(originalRecommend, model.state.value.preloadRecommend)
            compose.onNodeWithTag("settings_preload_recommend").performScrollTo().performClick()
            compose.onNodeWithTag("playback_back").performScrollTo().performClick()
            compose.onNodeWithTag("settings_back").performScrollTo().performClick()
            compose.onNodeWithTag("my_about").performScrollTo().performClick()
            compose.onNodeWithTag("settings_auto_update").performScrollTo().performClick()
            val betaSwitch = compose.onNodeWithTag("settings_beta_updates").performScrollTo()
            if (originalBeta == true) betaSwitch.assertIsOn().performClick()
            betaSwitch.assertIsOff().performClick().assertIsOn()
            assertEquals(!originalAutoplay, model.state.value.autoPlayNext)
            assertEquals(!originalPreload, model.state.value.preloadNext)
            assertEquals(!originalAutomatic, updater.state.value.automaticChecksEnabled)
            assertTrue(app.getSharedPreferences("hongguo_local", 0).edit().commit())
            assertTrue(updatePreferences.edit().commit())
            val store = ViewModelStore()
            try {
                compose.runOnIdle {
                    val factory = ViewModelProvider.AndroidViewModelFactory(app)
                    val fresh = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
                    val freshUpdater = ViewModelProvider(store, factory)[UpdateViewModel::class.java]
                    assertEquals(!originalAutoplay, fresh.state.value.autoPlayNext)
                    assertEquals(!originalPreload, fresh.state.value.preloadNext)
                    assertEquals(!originalRecommend, fresh.state.value.preloadRecommend)
                    assertEquals(!originalAutomatic, freshUpdater.state.value.automaticChecksEnabled)
                    assertTrue(freshUpdater.state.value.betaUpdatesEnabled)
                }
            } finally { compose.runOnIdle { store.clear() } }
            compose.onNodeWithTag("update_check").performScrollTo().performClick()
            compose.onNodeWithTag("update_dialog").assertExists()
            compose.runOnIdle { updater.dismiss() }
        } finally {
            compose.runOnIdle {
                updater.dismiss()
                updater.setAutomaticChecksEnabled(originalAutomatic)
                updater.setBetaUpdatesEnabled(originalBeta == true)
                if (originalBeta == null) updatePreferences.edit().remove("beta_updates").apply()
                model.setAutoPlayNext(originalAutoplay)
                model.setPreloadNext(originalPreload)
                model.setPreloadRecommend(originalRecommend)
            }
        }
    }
}

@RunWith(AndroidJUnit4::class)
class MyPageShortcutsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun backupRequiresConfirmationAndOnlyReplacesSettingsByExplicitChoice() {
        val backup = LocalBackup(LibrarySnapshot(), emptyList(), BackupSettings(HongguoUiState()))
        val preview = mutableStateOf<BackupPreview?>(BackupPreview(backup, 0, 0, 0))
        val applied = mutableListOf<Boolean>()
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                preview.value?.let { BackupConfirmation(it, { preview.value = null }) { replace -> applied.add(replace) } }
            }
        }
        compose.onNodeWithTag("confirm_backup_import").assertIsNotEnabled()
        compose.onNodeWithTag("backup_restore_settings").performScrollTo().assertIsOff().performClick().assertIsOn()
        compose.onNodeWithTag("confirm_backup_import").assertIsEnabled()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle {
            assertTrue(applied.isEmpty())
            val record = LocalReservation("1", DramaCard("1", "预约", "", 0, ""))
            preview.value = BackupPreview(backup.copy(reservations = listOf(record)), 0, 0, 1)
        }
        compose.onNodeWithTag("backup_restore_settings").performScrollTo().assertIsOff()
        compose.onNodeWithTag("confirm_backup_import").performClick()
        assertEquals(listOf(false), applied)
        compose.onNodeWithTag("backup_restore_settings").performScrollTo().performClick()
        compose.onNodeWithTag("confirm_backup_import").performClick()
        assertEquals(listOf(false, true), applied)
    }

    @Test fun clearWatchStatsRequiresConfirmationAndCanBeCancelled() {
        var clears = 0
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                ClearWatchStatsRow(enabled = true) { clears++ }
            }
        }
        val clear = compose.onNodeWithTag("storage_clear_watch_stats")
        clear.performClick()
        compose.onNodeWithText("取消").performClick()
        assertEquals(0, clears)
        clear.performClick()
        compose.onNodeWithTag("confirm_clear_watch_stats").performClick()
        assertEquals(1, clears)
    }

    @Test fun unifiedHistoryShowsCompletedEpisodesAndDismissesClearWhenOwnerChanges() {
        val card = DramaCard("800", "重逢", "", 6, "")
        val entry = LibraryEntry(card, episodeId = "83", episodeIndex = 3, completed = true)
        val history = mutableStateOf(HongguoUiState(tab = AppTab.PLAY_HISTORY, historyOwnerId = "100",
            history = listOf(entry, entry.copy(card = card.copy(id = "900", title = "归途"), episodeIndex = 6))))
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent { HongguoTheme(applyToWindow = false) { PlayHistoryScreen(history.value, model) } }

        compose.onNodeWithTag("history_item_0").assertTextContains("接着看第 4 集")
        compose.onNodeWithTag("history_item_1").assertTextContains("已看完")
        compose.onNodeWithTag("library_manage").performClick()
        compose.onNodeWithText("从本设备移除").assertExists()
        compose.onNodeWithTag("clear_history").performClick()
        compose.onNodeWithTag("confirm_clear_history").assertExists()
        compose.runOnIdle { history.value = history.value.copy(historyOwnerId = "200", history = emptyList()) }
        compose.onNodeWithTag("confirm_clear_history").assertDoesNotExist()
        compose.onNodeWithText("还没有观看记录").assertExists()
    }

    @Test fun reservationShortcutWorksWithAndWithoutAnAccount() {
        val signedIn = mutableStateOf(false)
        val opened = mutableListOf<AccountSection>()
        lateinit var model: HongguoViewModel
        lateinit var updater: UpdateViewModel
        compose.runOnIdle {
            val provider = ViewModelProvider(compose.activity)
            model = provider[HongguoViewModel::class.java]
            updater = provider[UpdateViewModel::class.java]
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                MyScreen(HongguoUiState(tab = AppTab.MINE), model, UpdateUiState(), updater,
                    accountSignedIn = signedIn.value, onOpenAccountSection = { opened.add(it) })
            }
        }
        compose.onNodeWithTag("my_account_card").assertExists()
        compose.onNodeWithText("云片单").assertDoesNotExist()
        compose.onNodeWithTag("my_reservations").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(AccountSection.RESERVATIONS), opened); opened.clear() }

        compose.runOnIdle { signedIn.value = true }
        compose.onNodeWithTag("my_reservations").assertTextContains("我的预约").performScrollTo().performClick()
        compose.onNodeWithTag("my_cloud_library").assertDoesNotExist()
        compose.onNodeWithTag("my_account_card").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf(AccountSection.RESERVATIONS, AccountSection.FAVORITES), opened) }
    }
}
