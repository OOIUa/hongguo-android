package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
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
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecommendPreloadSettingTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun recommendationPreloadDefaultsOnAndBothChoicesSurviveReopening() {
        val app = compose.activity.application
        val preferences = app.getSharedPreferences(ThemePreferences.FILE, 0)
        val key = "preload_recommend"
        val previous = if (preferences.contains(key)) preferences.getBoolean(key, false) else null
        fun assertRestored(expected: Boolean) = compose.runOnIdle {
            val store = ViewModelStore()
            try {
                val model = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[HongguoViewModel::class.java]
                assertEquals(expected, model.state.value.preloadRecommend)
            } finally { store.clear() }
        }

        try {
            // 缺省没有这条偏好时按「开」处理：推荐预加载默认开启。
            preferences.edit().remove(key).apply()
            val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
            assertEquals(true, model.state.value.preloadRecommend)
            compose.setContent {
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
                }
            }
            compose.onNodeWithText("推荐预加载").performScrollTo().assertExists()
            val toggle = compose.onNodeWithTag("settings_preload_recommend")
            toggle.performScrollTo().assertIsOn().performClick().assertIsOff()
            assertRestored(false)
            toggle.performClick().assertIsOn()
            assertRestored(true)
        } finally {
            val edit = preferences.edit()
            if (previous == null) edit.remove(key) else edit.putBoolean(key, previous)
            edit.apply()
        }
    }

    @Test fun itSitsNextToTheNextEpisodePreloadSwitch() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                PlaybackSettingsScreen(model.state.collectAsState().value, model, onBack = {})
            }
        }
        // 两个开关是各自独立的：推荐预加载在下一集预加载之后单独一行。
        compose.onNodeWithTag("settings_preload").performScrollTo().assertExists()
        compose.onNodeWithTag("settings_preload_recommend").performScrollTo().assertExists()
        val next = compose.onNodeWithTag("settings_preload").fetchSemanticsNode().boundsInRoot
        val recommend = compose.onNodeWithTag("settings_preload_recommend").fetchSemanticsNode().boundsInRoot
        assert(recommend.top >= next.bottom) { "推荐预加载要排在下一集预加载下面" }
    }
}
