package com.hongguo.android

import android.content.Context
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.FavoriteFolder
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun localListsPersistAndClearIndependentlyThroughUi() {
        val context = compose.activity.applicationContext
        val preferences = context.getSharedPreferences("hongguo_library", Context.MODE_PRIVATE)
        val original = preferences.getString("snapshot", null)
        val store = LibraryStore(context)
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val card = DramaCard("18446744073709551615", "本地数据验证", "", 10, "")
        val second = DramaCard("18446744073709551614", "收藏删除验证", "", 8, "")
        try {
            store.clearFavorites(); store.clearHistory()
            store.recordPlayback(card, "18446744073709551613", 3, 12_345)
            store.toggleFavorite(card); store.toggleFavorite(second)
            // Force pending preference changes to disk before constructing another store.
            assertTrue(preferences.edit().commit())
            val reloaded = LibraryStore(context).state.value
            assertEquals(2, reloaded.favorites.size)
            assertEquals(card.id, reloaded.history.single().card.id)
            assertEquals(12_345L, reloaded.history.single().positionMs)
            compose.onNodeWithTag("nav_favorites").performClick()
            compose.onNodeWithTag("library_favorites").performClick()
            compose.waitUntil(5_000) { model.state.value.favorites.size == 2 }
            compose.onNodeWithTag("favorite_item_0").assertExists()
            compose.onNodeWithTag("library_manage").performClick()
            compose.onNodeWithTag("favorite_remove_0").performClick()
            compose.waitUntil(5_000) { model.state.value.favorites.size == 1 }
            assertEquals(1, model.state.value.history.size)
            compose.onNodeWithTag("clear_favorites").performClick()
            compose.onNodeWithText("取消").performClick()
            assertEquals(1, model.state.value.favorites.size)
            compose.onNodeWithTag("clear_favorites").performClick()
            compose.onNodeWithTag("confirm_clear_favorites").performClick()
            compose.waitUntil(5_000) { model.state.value.favorites.isEmpty() }
            assertEquals(1, model.state.value.history.size)
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("my_history").performScrollTo().performClick()
            compose.onNodeWithTag("history_item_0").assertExists()
            compose.onNodeWithTag("library_manage").performClick()
            compose.onNodeWithTag("history_remove_0").performClick()
            compose.waitUntil(5_000) { model.state.value.history.isEmpty() }
            store.recordPlayback(card, "18446744073709551613", 3, 12_345)
            store.toggleFavorite(card)
            compose.waitUntil(5_000) { model.state.value.history.size == 1 }
            compose.onNodeWithTag("clear_history").performClick()
            compose.onNodeWithTag("confirm_clear_history").performClick()
            compose.waitUntil(5_000) { model.state.value.history.isEmpty() }
            assertEquals(1, model.state.value.favorites.size)
            store.updatePosition(card, "18446744073709551613", 3, 14_000)
            assertTrue(store.state.value.history.isEmpty())
            assertEquals(14_000L, store.state.value.favorites.single().positionMs)
        } finally {
            val editor = preferences.edit()
            if (original == null) editor.remove("snapshot") else editor.putString("snapshot", original)
            assertTrue(editor.commit())
            LibraryStore(context) // Synchronize shared observable state with the restored disk snapshot.
        }
    }
}

@RunWith(AndroidJUnit4::class)
class ChaseFavoritesUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun syncedFolderFiltersOnlyTheActiveAccountsShelfAndResetsOnAccountChange() {
        val provider = ViewModelProvider(compose.activity)
        val model = compose.runOnIdle { provider[HongguoViewModel::class.java] }
        val account = compose.runOnIdle { provider[AccountViewModel::class.java] }
        val local = LibraryEntry(DramaCard("301", "本机收藏", "", 10, ""), updatedAt = 3)
        val cloud = LibraryEntry(DramaCard("302", "分组内作品", "", 20, ""), updatedAt = 2)
        val folder = FavoriteFolder("12", "周末", setOf("301", "302"))
        val active = mutableStateOf("101")
        val history = mutableStateOf(false)
        compose.setContent {
            val state = HongguoUiState(historyOwnerId = active.value, chaseFavorites = LibraryCodec.mergedFavorites(
                listOf(local), if (active.value == "101") listOf(cloud) else emptyList()))
            val synced = AccountState(profile = CloudProfile("101", "测试"), sessionStatus = AccountSessionStatus.LOGGED_IN,
                favorites = listOf(cloud), favoriteFolders = listOf(folder))
            HongguoTheme(applyToWindow = false) {
                val filter = rememberFavoriteFolderFilter(active.value, synced, state.historyOwnerId)
                CinemaChasePage(state, model, synced, account, owner = active.value, folderFilter = filter,
                    history = history.value, managing = true,
                    columns = 3, historyById = emptyMap(), listState = rememberLazyListState(), accountAction = null,
                    onAccountAction = {}, onConfirmClearFavorites = {})
            }
        }
        compose.onNodeWithTag("favorite_folder_all").assertTextContains("全部收藏 2")
        compose.onNodeWithTag("favorite_folder_12").assertTextContains("1").performClick()
        compose.onNodeWithText("周末（1）").assertExists()
        compose.onNodeWithText("本机收藏").assertDoesNotExist()
        compose.onNodeWithTag("favorite_item_0").assertTextContains("分组内作品")
        compose.onNodeWithTag("favorite_remove_0").assertDoesNotExist()
        compose.onNodeWithText("请在「全部收藏」中管理收藏").assertExists()
        compose.onNodeWithTag("favorite_folder_all").performClick()
        compose.onNodeWithText("全部收藏（2）").assertExists()
        compose.onNodeWithTag("favorite_remove_0").assertExists()
        compose.onNodeWithTag("favorite_folder_12").performClick()
        compose.runOnIdle { history.value = true }
        compose.onNodeWithTag("favorite_folders").assertDoesNotExist()
        compose.runOnIdle { history.value = false; active.value = "102" }
        compose.onNodeWithTag("favorite_folders").assertDoesNotExist()
        compose.onNodeWithText("全部收藏（1）").assertExists()
        compose.onNodeWithText("本机收藏").assertExists()
    }

    @Test fun cloudShelfFiltersBySessionAndDistinguishesEmptyAndPartialFolders() {
        val account = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        val first = LibraryEntry(DramaCard("301", "全部可见", "", 10, ""))
        val second = LibraryEntry(DramaCard("302", "周末可见", "", 20, ""))
        val folder = FavoriteFolder("12", "周末", setOf("302", "999"))
        val state = mutableStateOf(AccountState(profile = CloudProfile("101", "测试"),
            sessionStatus = AccountSessionStatus.LOGGED_IN, favorites = listOf(first, second),
            favoriteFolders = listOf(folder)))
        compose.setContent {
            val current = state.value
            val filter = rememberFavoriteFolderFilter(current.profile?.id, current)
            HongguoTheme(applyToWindow = false) {
                LazyColumn {
                    cloudLibraryItems(current, account, {}, { fail("Read-only folder") }, filter)
                }
            }
        }
        compose.onNodeWithTag("favorite_folder_all").assertIsSelected()
        compose.onNodeWithTag("account_favorite_remove_302").assertExists()
        compose.onNodeWithTag("favorite_folder_12").assertTextContains("1").performClick()
        compose.onNodeWithTag("account_entry_301").assertDoesNotExist()
        compose.onNodeWithTag("account_entry_302").assertExists()
        compose.onNodeWithTag("account_favorite_remove_302").assertDoesNotExist()
        val empty = folder.copy(seriesIds = emptySet())
        compose.runOnIdle { state.value = state.value.copy(favoriteFolders = listOf(empty)) }
        compose.onNodeWithTag("favorite_folder_12").assertTextContains("0")
        compose.onNodeWithText("这个收藏夹是空的").assertExists()
        compose.runOnIdle { state.value = state.value.copy(favoriteFolders = listOf(empty.copy(partial = true))) }
        compose.onNodeWithTag("favorite_folder_12").assertTextContains("可见 0")
        compose.onNodeWithText("这个收藏夹的作品尚未同步完整").assertExists()
        compose.onNodeWithText("这个收藏夹是空的").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(profile = CloudProfile("102", "其他账号")) }
        compose.onNodeWithTag("favorite_folder_all").assertIsSelected()
        compose.onNodeWithTag("account_entry_301").assertExists()
        compose.runOnIdle { state.value = state.value.copy(selectedSection = AccountSection.LIKES) }
        compose.onNodeWithTag("favorite_folders").assertDoesNotExist()
        compose.runOnIdle { state.value = state.value.copy(selectedSection = AccountSection.RESERVATIONS) }
        compose.onNodeWithTag("favorite_folders").assertDoesNotExist()
    }

    @Test fun portraitHistoryPlacesThreePostersPerRowAndKeepsProgressAndRemoval() {
        val provider = ViewModelProvider(compose.activity)
        val model = compose.runOnIdle { provider[HongguoViewModel::class.java] }
        val account = compose.runOnIdle { provider[AccountViewModel::class.java] }
        val now = System.currentTimeMillis()
        val history = listOf(3, 6, 2, 1).mapIndexed { index, episode ->
            LibraryEntry(
                card = DramaCard("80$index", "剧集$index", "", 6, ""),
                episodeId = "80$index$episode", episodeIndex = episode, completed = index < 3,
                updatedAt = now - index * 86_400_000L,
            )
        }
        val serial = FollowingEntry(history[2].card.copy(episodeCount = 2), baseline = 2, updatedAt = now, serializing = true)
        val state = HongguoUiState(tab = AppTab.HISTORY, history = history, following = listOf(serial))
        compose.setContent {
            val portrait = Configuration(LocalConfiguration.current).apply { orientation = Configuration.ORIENTATION_PORTRAIT }
            CompositionLocalProvider(LocalConfiguration provides portrait) {
                HongguoTheme(applyToWindow = false) {
                    Box(Modifier.width(360.dp)) { CinemaChaseScreen(state, model, account) }
                }
            }
        }

        val posters = history.indices.map { index ->
            compose.onNodeWithTag("history_item_$index").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        }
        val (first, second, third, fourth) = posters
        assertEquals(first.top, second.top, 1f)
        assertEquals(first.top, third.top, 1f)
        assertTrue(first.right <= second.left && second.right <= third.left)
        assertTrue(fourth.top >= maxOf(first.bottom, second.bottom, third.bottom))
        assertEquals(first.left, fourth.left, 1f)
        compose.onNodeWithTag("history_item_0").assertTextContains("接着看第 4 集")
        compose.onNodeWithTag("history_item_1").assertTextContains("已看完")
        compose.onNodeWithTag("history_item_2").assertTextContains("已追平")
        compose.onNodeWithTag("history_remove_0").assertDoesNotExist()
        compose.onNodeWithTag("library_manage").performClick()
        compose.onNodeWithTag("history_remove_0").assertIsDisplayed()
    }

    @Test fun overviewLinksAndBottomAlignedChannelsFollowSelectionWithoutOverlappingActions() {
        val provider = ViewModelProvider(compose.activity)
        val model = compose.runOnIdle { provider[HongguoViewModel::class.java] }
        val account = compose.runOnIdle { provider[AccountViewModel::class.java] }
        val history = LibraryEntry(DramaCard("111", "继续看的剧", "", 8, ""), episodeIndex = 3)
        val update = FollowingEntry(DramaCard("222", "连载剧", "", 9, ""), baseline = 7, updatedAt = 10, serializing = true)
        val saved = LibraryEntry(DramaCard("333", "新收藏", "", 6, ""))
        val favorites = listOf(history, LibraryEntry(update.card), saved)
        val sample = HongguoUiState(
            history = listOf(history), following = listOf(update), favorites = favorites,
            chaseFavorites = LibraryCodec.mergedFavorites(favorites, emptyList()),
        )
        compose.runOnIdle { model.selectTab(AppTab.OVERVIEW) }
        compose.setContent {
            val tab = model.state.collectAsState().value.tab
            PortraitChannelTestContent { CinemaChaseScreen(sample.copy(tab = tab), model, account) }
        }
        val channels = LibraryTabOrder.DEFAULT.tabs.map { "library_${it.name.lowercase()}" to it.channelLabel }
        fun assertChannels(active: AppTab, vararg actions: String) {
            compose.assertChannelHeader(channels, "library_${active.name.lowercase()}", *actions)
        }
        assertChannels(AppTab.OVERVIEW, "library_tab_order")
        compose.onNodeWithTag("chase_resume_111").assertIsDisplayed()
        compose.onNodeWithTag("overview_update_222").assertIsDisplayed()
        compose.onNodeWithTag("overview_favorite_333").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("overview_favorite_111").assertDoesNotExist()
        compose.onNodeWithTag("overview_favorite_222").assertDoesNotExist()
        compose.onNodeWithTag("overview_all_following").performScrollTo().performClick()
        assertChannels(AppTab.FOLLOWING, "library_manage")
        compose.onNodeWithTag("library_pager").performTouchInput { swipeLeft() }
        assertChannels(AppTab.FAVORITES, "library_tab_order", "library_manage")
        compose.onNodeWithTag("library_history").performClick()
        assertChannels(AppTab.HISTORY, "library_tab_order", "library_manage")
        compose.onNodeWithTag("library_overview").performClick()
        assertChannels(AppTab.OVERVIEW, "library_tab_order")
    }

    @Test fun chaseWallDeduplicatesAcrossSourcesAndShowsOnlyTheCurrentAccountsFavorites() {
        val shared = LibraryEntry(DramaCard("601", "两边收藏", "", 8, ""), updatedAt = 10)
        val deviceOnly = LibraryEntry(DramaCard("602", "本机独有", "", 12, ""), updatedAt = 20)
        val accountOnly = LibraryEntry(DramaCard("603", "账号独有", "", 6, ""), updatedAt = 40)
        val secondOnly = LibraryEntry(DramaCard("604", "第二个账号的收藏", "", 4, ""), updatedAt = 50)
        val local = listOf(deviceOnly, shared)
        val accounts = mapOf("101" to listOf(accountOnly, shared.copy(updatedAt = 30)), "102" to listOf(secondOnly))
        val owner = mutableStateOf<String?>("101")
        lateinit var model: HongguoViewModel
        lateinit var account: AccountViewModel
        compose.runOnIdle {
            val provider = ViewModelProvider(compose.activity)
            model = provider[HongguoViewModel::class.java]
            account = provider[AccountViewModel::class.java]
        }
        compose.setContent {
            val activeOwner = owner.value
            val cloud = activeOwner?.let { accounts.getValue(it) }.orEmpty()
            val state = HongguoUiState(tab = AppTab.FAVORITES, favorites = local, historyOwnerId = activeOwner,
                chaseFavorites = LibraryCodec.mergedFavorites(local, cloud))
            HongguoTheme(applyToWindow = false) { CinemaChaseScreen(state, model, account) }
        }
        compose.onNodeWithText("全部收藏（3）").assertExists()
        compose.onAllNodesWithText("两边收藏").assertCountEquals(1)
        compose.onNodeWithText("本机独有").assertExists()
        compose.onNodeWithText("账号独有").assertExists()
        compose.onNodeWithText("第二个账号的收藏").assertDoesNotExist()

        compose.onNodeWithTag("favorite_item_1").assertTextContains("两边收藏")
        compose.onNodeWithTag("library_manage").performClick()
        // Signed-in unified view hides source split labels and bulk clear, allowing direct single-tap removal.
        compose.onNodeWithText("本机和账号收藏").assertDoesNotExist()
        compose.onNodeWithTag("clear_favorites").assertDoesNotExist()
        compose.onNodeWithTag("favorite_remove_1").assertExists()

        compose.runOnIdle { owner.value = "102" }
        compose.onNodeWithText("全部收藏（3）").assertExists()
        compose.onNodeWithText("第二个账号的收藏").assertExists()
        compose.onNodeWithText("账号独有").assertDoesNotExist()

        compose.runOnIdle { owner.value = null }
        compose.onNodeWithText("全部收藏（2）").assertExists()
        compose.onNodeWithTag("library_manage").performClick()
        compose.onNodeWithTag("clear_favorites").performClick()
        compose.onNodeWithText("清空全部收藏？").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("本机独有").assertExists()
        compose.onNodeWithText("两边收藏").assertExists()
        compose.onNodeWithText("第二个账号的收藏").assertDoesNotExist()
        compose.onNodeWithText("账号独有").assertDoesNotExist()
    }
}
