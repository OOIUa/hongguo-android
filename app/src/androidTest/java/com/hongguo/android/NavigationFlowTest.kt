package com.hongguo.android

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.lifecycle.ViewModelProvider
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountViewModel
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NavigationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private val preferences get() = compose.activity.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)

    private fun withDefaultOrder(model: HongguoViewModel, test: () -> Unit) {
        val original = preferences.getString(ThemePreferences.LIBRARY_TAB_ORDER, null)
        try {
            compose.runOnIdle { model.setLibraryTabOrder(LibraryTabOrder.DEFAULT) }
            test()
        } finally {
            compose.runOnIdle { model.setLibraryTabOrder(LibraryTabOrder.fromKey(original)) }
            // Restore an absent key or a legacy preference verbatim.
            assertTrue(preferences.edit().putString(ThemePreferences.LIBRARY_TAB_ORDER, original).commit())
        }
    }

    @Test fun fullScreenSearchAndAccountReturnToTheirOriginalTabs() {
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val isImmersive = model.state.value.themeStyle == AppThemeStyle.IMMERSIVE
        val categorySearch = if (isImmersive) "theater_search" else "category_search"
        val homeSearch = if (isImmersive) "immersive_search" else "home_search"
        compose.onNodeWithTag("nav_search").assertDoesNotExist()
        compose.onNodeWithTag("nav_category").performClick()
        compose.onNodeWithTag(categorySearch).performClick()
        compose.onNodeWithTag("search_input").assertExists()
        compose.onNodeWithTag("nav_home").assertDoesNotExist()
        compose.runOnIdle { model.selectTab(AppTab.ACCOUNT) }
        compose.onNodeWithTag("account_back").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(AppTab.SEARCH, model.state.value.tab) }
        pressBack()
        compose.runOnIdle { assertEquals(AppTab.CATEGORY, model.state.value.tab) }
        compose.onNodeWithTag("nav_favorites").performClick()
        compose.onNodeWithTag("library_favorites").performClick()
        compose.onNodeWithTag("favorites_list").assertIsDisplayed()
        compose.runOnIdle { model.selectTab(AppTab.ACCOUNT) }
        compose.onNodeWithTag("account_back").performScrollTo().performClick()
        compose.onNodeWithTag("favorites_list").assertIsDisplayed()
        compose.runOnIdle { assertEquals(AppTab.FAVORITES, model.state.value.tab) }
        compose.onNodeWithText("云片单").assertDoesNotExist()
        compose.onNodeWithTag("library_history").performClick()
        compose.onNodeWithTag("history_list").assertExists()
        compose.onNodeWithTag("cloud_library").assertDoesNotExist()
        pressBack()
        compose.runOnIdle { assertEquals(AppTab.CATEGORY, model.state.value.tab) }
        compose.onNodeWithTag("nav_home").performClick()
        compose.onNodeWithTag(homeSearch).performClick()
        pressBack()
        compose.runOnIdle { assertEquals(AppTab.HOME, model.state.value.tab) }
    }

    @Test fun bottomChaseOpensOverviewOnReselectAndOnReturnForBothNavStyles() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val original = model.state.value.navBarStyle
        try {
            withDefaultOrder(model) {
                for (style in listOf(NavBarStyle.CLASSIC, NavBarStyle.GLASS)) {
                    compose.runOnIdle { model.setNavBarStyle(style) }
                    compose.onNodeWithTag("nav_mine").performClick()
                    compose.onNodeWithTag("nav_favorites").performClick()
                    compose.onNodeWithTag("overview_list").assertIsDisplayed()
                    compose.onNodeWithTag("library_following").performClick()
                    compose.onNodeWithTag("following_screen").assertIsDisplayed()
                    compose.onNodeWithTag("nav_favorites").performClick()
                    compose.onNodeWithTag("overview_list").assertIsDisplayed()
                    compose.onNodeWithTag("library_history").performClick()
                    compose.onNodeWithTag("history_list").assertIsDisplayed()
                    compose.onNodeWithTag("nav_mine").performClick()
                    compose.onNodeWithTag("nav_favorites").performClick()
                    compose.onNodeWithTag("overview_list").assertIsDisplayed()
                }
            }
        } finally {
            compose.runOnIdle { model.setNavBarStyle(original) }
        }
    }

    @Test fun accountSectionsUseOnePageAndReturnToMine() {
        lateinit var model: HongguoViewModel
        lateinit var account: AccountViewModel
        compose.runOnIdle {
            val provider = ViewModelProvider(compose.activity)
            model = provider[HongguoViewModel::class.java]
            account = provider[AccountViewModel::class.java]
        }
        compose.onNodeWithTag("nav_mine").performClick()
        compose.runOnIdle { model.openAccountSection(AccountSection.RESERVATIONS) }
        compose.onNodeWithTag("account_screen").assertExists()
        compose.onNodeWithTag("cloud_library").assertDoesNotExist()
        compose.onNodeWithTag("nav_favorites").assertDoesNotExist()
        compose.runOnIdle {
            assertEquals(AppTab.ACCOUNT, model.state.value.tab)
            assertEquals(AccountSection.RESERVATIONS, account.state.value.selectedSection)
        }
        pressBack()
        compose.onNodeWithTag("my_screen").assertExists()
        compose.onNodeWithTag("my_account_card").performScrollTo().performClick()
        compose.onNodeWithTag("account_screen").assertExists()
        compose.runOnIdle { assertEquals(AccountSection.FAVORITES, account.state.value.selectedSection) }
        compose.onNodeWithTag("account_back").performScrollTo().performClick()
        compose.onNodeWithTag("my_screen").assertExists()
    }

    @Test fun librarySupportsHorizontalSwipeAndCustomTabOrder() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        fun assertPage(tab: AppTab, tag: String) {
            compose.onNodeWithTag(tag).assertIsDisplayed()
            compose.runOnIdle { assertEquals(tab, model.state.value.tab) }
        }
        withDefaultOrder(model) {
            compose.onNodeWithTag("nav_favorites").performClick()
            val pager = compose.onNodeWithTag("library_pager")
            assertPage(AppTab.OVERVIEW, "overview_list")
            pager.performTouchInput { swipeLeft() }
            assertPage(AppTab.FOLLOWING, "following_screen")
            pager.performTouchInput { swipeLeft() }
            assertPage(AppTab.FAVORITES, "favorites_list")
            pager.performTouchInput { swipeLeft() }
            assertPage(AppTab.HISTORY, "history_list")
            pager.performTouchInput { swipeRight() }
            assertPage(AppTab.FAVORITES, "favorites_list")
            compose.onNodeWithTag("library_overview").performClick()
            assertPage(AppTab.OVERVIEW, "overview_list")

            // Move 历史 up one place using 收藏's down button, then move it to the front.
            compose.onNodeWithTag("library_tab_order").performClick()
            compose.onNodeWithTag("library_move_down_favorites").performScrollTo().performClick()
            repeat(2) {
                compose.onNodeWithTag("library_move_up_history").performScrollTo().performClick()
            }
            compose.runOnIdle { assertEquals(LibraryTabOrder.DEFAULT, model.state.value.libraryTabOrder) }
            compose.onNodeWithTag("library_order_save").performScrollTo().performClick()
            assertPage(AppTab.HISTORY, "history_list")
            val reordered = LibraryTabOrder.DEFAULT.moved(3, 0)
            assertEquals(reordered, model.state.value.libraryTabOrder)
            assertTrue(preferences.edit().commit())
            val stored = preferences.getString(ThemePreferences.LIBRARY_TAB_ORDER, null)
            assertEquals(reordered, LibraryTabOrder.fromKey(stored))

            compose.onNodeWithTag("library_favorites").performClick()
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("nav_favorites").performClick()
            assertPage(AppTab.HISTORY, "history_list")
            pager.performTouchInput { swipeLeft() }
            assertPage(AppTab.OVERVIEW, "overview_list")
            pager.performTouchInput { swipeRight() }
            assertPage(AppTab.HISTORY, "history_list")
        }
    }
}
