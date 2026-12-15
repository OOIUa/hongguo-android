// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackSpeedSettingsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun appearanceRemembersOnlyTheSelectedPopupStyle() {
        val app = compose.activity.application
        val preferences = app.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = ThemePreferences.PLAYBACK_SPEED_STYLE
        val previous = preferences.getString(key, null)
        try {
            preferences.edit().remove(key).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            val original = model.state.value
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    ThemeStyleScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            compose.onNodeWithTag("settings_speed_style_glass").performScrollTo().assertIsSelected()
            for (style in PlaybackSpeedStyle.entries) {
                compose.onNodeWithTag("settings_speed_style_${style.key}").performScrollTo()
                    .assertIsDisplayed().performClick().assertIsSelected()
                assertEquals(style.key, preferences.getString(key, null))
                assertEquals(original.playbackSpeed, model.state.value.playbackSpeed, 0f)
                assertEquals(original.themeStyle, model.state.value.themeStyle)
                assertEquals(original.navBarStyle, model.state.value.navBarStyle)
            }
            compose.runOnIdle {
                val store = ViewModelStore()
                try {
                    val factory = ViewModelProvider.AndroidViewModelFactory(app)
                    val fresh = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
                    assertEquals(PlaybackSpeedStyle.SIDE, fresh.state.value.playbackSpeedStyle)
                    assertEquals(original.playbackSpeed, fresh.state.value.playbackSpeed, 0f)
                } finally { store.clear() }
            }
        } finally {
            preferences.edit().putString(key, previous).apply()
        }
    }

    @Test fun preciseSpeedSurvivesReopeningAndPresetsMoveTheSlider() {
        val app = compose.activity.application
        val preferences = app.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = "playback_speed"
        val previous = if (preferences.contains(key)) preferences.getFloat(key, 1f) else null
        try {
            preferences.edit().putFloat(key, 1.25f).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            val slider = compose.onNodeWithTag("settings_speed_slider")
            fun checkSpeed(speed: Float) {
                val progress = slider.fetchSemanticsNode().config[SemanticsProperties.ProgressBarRangeInfo]
                assertEquals(speed, progress.current, .001f)
                assertEquals(speed, model.state.value.playbackSpeed, .001f)
                assertEquals(speed, preferences.getFloat(key, 0f), .001f)
            }
            slider.performScrollTo().assertIsDisplayed()
            checkSpeed(1.25f)
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.92f) }
            compose.onNodeWithTag("settings_speed_plus").performScrollTo().performClick()
            checkSpeed(.93f)
            compose.onNodeWithTag("settings_speed_value").assertTextEquals("0.93×")
            compose.runOnIdle {
                val store = ViewModelStore()
                try {
                    val factory = ViewModelProvider.AndroidViewModelFactory(app)
                    val restored = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
                    assertEquals(.93f, restored.state.value.playbackSpeed, .001f)
                } finally { store.clear() }
            }
            compose.onNodeWithTag("settings_speed_minus").performClick()
            checkSpeed(.92f)
            compose.onNodeWithTag("settings_speed_1.5×").performScrollTo().assertIsDisplayed().performClick().assertIsSelected()
            checkSpeed(1.5f)
            for ((edge, button) in listOf(.5f to "minus", 3f to "plus")) {
                slider.performScrollTo().performSemanticsAction(SemanticsActions.SetProgress) { it(edge) }
                checkSpeed(edge)
                compose.onNodeWithTag("settings_speed_$button").assertIsNotEnabled()
            }
        } finally {
            val edit = preferences.edit()
            if (previous == null) edit.remove(key) else edit.putFloat(key, previous)
            edit.apply()
        }
    }
}
