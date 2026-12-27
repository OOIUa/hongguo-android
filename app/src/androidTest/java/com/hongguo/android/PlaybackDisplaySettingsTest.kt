// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.danmaku.DanmakuSettings
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackDisplaySettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun pinnedLandscapeStatusDefaultsOffAndSurvivesReopening() {
        val app = compose.activity.application
        val preferences = app.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = "landscape_status_always_visible"
        val previous = if (preferences.contains(key)) preferences.getBoolean(key, false) else null
        try {
            preferences.edit().remove(key).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            val toggle = compose.onNodeWithTag("settings_landscape_status_always_visible")
            toggle.performScrollTo().assertIsOff().performClick().assertIsOn()
            compose.runOnIdle {
                val store = ViewModelStore()
                try {
                    val reopened = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[HongguoViewModel::class.java]
                    assertEquals(true, reopened.state.value.landscapeStatusAlwaysVisible)
                } finally { store.clear() }
            }
            toggle.performClick().assertIsOff()
            assertEquals(false, preferences.getBoolean(key, true))
        } finally {
            val edit = preferences.edit()
            if (previous == null) edit.remove(key) else edit.putBoolean(key, previous)
            edit.apply()
        }
    }

    @Test fun framingRadioGroupPersistsEachSelection() {
        val preferences = compose.activity.getSharedPreferences(ThemePreferences.FILE, 0)
        val previous = preferences.getString("feed_framing", null)
        try {
            preferences.edit().remove("feed_framing").apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            compose.onNodeWithTag("settings_feed_framing_auto").performScrollTo().assertIsSelected()
            for (mode in listOf(FeedFraming.FIT, FeedFraming.ZOOM, FeedFraming.AUTO)) {
                compose.onNodeWithTag("settings_feed_framing_${mode.key}").performScrollTo().performClick().assertIsSelected()
                assertEquals(mode.key, preferences.getString("feed_framing", null))
            }
        } finally {
            preferences.edit().putString("feed_framing", previous).apply()
        }
    }

    @Test fun mergingIsIndependentFromVisibilityAndResetsToOn() {
        val settings = mutableStateOf(DanmakuSettings(blockedWords = listOf("剧透")))
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                DanmakuSettingsPanel(settings.value, { settings.value = it }, compact = true)
            }
        }
        val toggle = compose.onNodeWithTag("player_danmaku_merge_duplicates")
        toggle.performScrollTo().assertIsOn().performClick().assertIsOff()
        compose.onNodeWithTag("player_danmaku_switch").performScrollTo().assertIsOn()
        compose.onNodeWithTag("player_danmaku_reset").performScrollTo().performClick()
        toggle.performScrollTo().assertIsOn()
        assertEquals(listOf("剧透"), settings.value.blockedWords)
    }
}
