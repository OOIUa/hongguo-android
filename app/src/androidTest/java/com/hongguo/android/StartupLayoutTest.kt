package com.hongguo.android

import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private const val LegacyNavBarStyle = "nav_bar_style"

@RunWith(AndroidJUnit4::class)
class StartupLayoutTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun freshLaunchShowsCardsAndCanOpenAndCloseSearch() = withLayout(null, null) { scenario ->
        scenario.onActivity {
            val state = ViewModelProvider(it)[HongguoViewModel::class.java].state.value
            assertEquals(AppThemeStyle.CARDS, state.themeStyle)

        }
        compose.onNodeWithTag("cards_home").assertExists()
        compose.onNodeWithTag("theme_onboarding").assertDoesNotExist()
        compose.onNodeWithTag("cards_search").performTouchInput { click() }
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithTag("cards_home").assertExists()
    }

    @Test fun legacyGlassPreferenceStillUsesTheCouiBar() = withLayout("warm", "glass") { scenario ->
        scenario.onActivity {
            val state = ViewModelProvider(it)[HongguoViewModel::class.java].state.value
            assertEquals(AppThemeStyle.WARM, state.themeStyle)
        }
        compose.onNodeWithTag("home_screen").assertExists()
        compose.onNodeWithText("漫剧榜单").performTouchInput { click() }
        scenario.onActivity {
            assertEquals(HomeFeed.COMIC, ViewModelProvider(it)[HongguoViewModel::class.java].state.value.homeFeed)
        }
        compose.onNodeWithTag("home_screen").performTouchInput { swipeUp() }
        compose.onNodeWithTag("nav_mine").performClick()
        compose.onNodeWithTag("my_screen").assertExists()
        compose.onNodeWithTag("nav_home").performClick()
        compose.onNodeWithTag("home_screen").assertExists()
    }

    private fun withLayout(savedStyle: String?, savedNav: String?, block: (ActivityScenario<MainActivity>) -> Unit) {
        val preferences = InstrumentationRegistry.getInstrumentation().targetContext
            .getSharedPreferences(ThemePreferences.FILE, 0)
        val previousStyle = preferences.getString(ThemePreferences.STYLE, null)
        val previousNav = preferences.getString(LegacyNavBarStyle, null)
        fun write(style: String?, nav: String?) = preferences.edit()
            .putString(ThemePreferences.STYLE, style)
            .putString(LegacyNavBarStyle, nav)
            .commit()
        try {
            check(write(savedStyle, savedNav))
            ActivityScenario.launch(MainActivity::class.java).use(block)
        } finally {
            check(write(previousStyle, previousNav))
        }
    }
}
