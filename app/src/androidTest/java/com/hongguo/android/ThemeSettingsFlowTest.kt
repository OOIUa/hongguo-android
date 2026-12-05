package com.hongguo.android

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ThemeSettingsFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun settingsIsItsOwnPageAndLeavingItReturnsToMine() {
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.onNodeWithTag("nav_mine").performClick()
        compose.onNodeWithTag("my_settings").performScrollTo().performClick()
        compose.onNodeWithTag("settings_screen").assertExists()
        // 设置 has no bottom bar of its own.
        compose.onNodeWithTag("nav_home").assertDoesNotExist()
        // Leaving 设置 for another tab and coming back to 我的 shows 我的, not 设置 again.
        compose.runOnIdle { model.selectTab(AppTab.HOME) }
        compose.onNodeWithTag("nav_mine").performClick()
        compose.onNodeWithTag("my_screen").assertExists()
        compose.onNodeWithTag("settings_screen").assertDoesNotExist()
    }

    @Test fun appearanceUsesDropdownsAndPreservesTheInstalledLayout() {
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val originalStyle = model.state.value.themeStyle
        val originalMode = model.state.value.themeMode
        try {
            compose.runOnIdle { model.setThemeStyle(AppThemeStyle.WARM) }
            compose.onNodeWithTag("nav_mine").performClick()
            compose.onNodeWithTag("my_settings").performScrollTo().performClick()
            compose.onNodeWithTag("settings_screen").assertExists()
            compose.onNodeWithTag("settings_theme").performScrollTo().performClick()
            compose.onNodeWithTag("theme_screen").assertExists()
            compose.onNodeWithTag("theme_option_warm").assertDoesNotExist()
            compose.onNodeWithTag("theme_option_cards").assertDoesNotExist()
            compose.onNodeWithTag("theme_mode").performScrollTo().performClick()
            compose.onNodeWithText("深色").performClick()
            compose.runOnIdle {
                assertEquals(AppThemeStyle.WARM, model.state.value.themeStyle)
                assertEquals(ThemeMode.DARK, model.state.value.themeMode)
            }

            val app = compose.activity.application
            assertTrue(app.getSharedPreferences("hongguo_local", 0).edit().commit())
            val store = ViewModelStore()
            try {
                compose.runOnIdle {
                    val fresh = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[HongguoViewModel::class.java]
                    assertEquals(AppThemeStyle.WARM, fresh.state.value.themeStyle)
                    assertEquals(ThemeMode.DARK, fresh.state.value.themeMode)
                }
            } finally { compose.runOnIdle { store.clear() } }

            pressBack()
            compose.onNodeWithTag("settings_screen").assertExists()
            pressBack()
            compose.onNodeWithTag("my_screen").assertExists()
        } finally {
            compose.runOnIdle {
                model.setThemeStyle(originalStyle)
                originalMode?.let(model::setThemeMode)
            }
        }
    }
}
