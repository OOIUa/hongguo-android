// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortraitBackdropSettingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun missingPreferenceDefaultsOffAndBothChoicesSurviveReopening() {
        val app = compose.activity.application
        val preferences = app.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = "portrait_video_backdrop"
        val previous = if (preferences.contains(key)) preferences.getBoolean(key, false) else null
        fun assertRestored(expected: Boolean) = compose.runOnIdle {
            val store = ViewModelStore()
            try {
                val factory = ViewModelProvider.AndroidViewModelFactory(app)
                val restored = ViewModelProvider(store, factory)[HongguoViewModel::class.java]
                assertEquals(expected, restored.state.value.portraitVideoBackdrop)
            } finally { store.clear() }
        }

        try {
            preferences.edit().remove(key).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            assertFalse(model.state.value.portraitVideoBackdrop)
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            compose.onNodeWithText("竖屏视频模糊背景").performScrollTo().assertIsDisplayed()
            val toggle = compose.onNodeWithTag("settings_portrait_video_backdrop")
            toggle.performScrollTo().assertIsOff().performClick().assertIsOn()
            assertRestored(true)
            toggle.performClick().assertIsOff()
            assertRestored(false)
        } finally {
            val edit = preferences.edit()
            if (previous == null) edit.remove(key) else edit.putBoolean(key, previous)
            edit.apply()
        }
    }
}
