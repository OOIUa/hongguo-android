// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.HongguoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvSpeedDialogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun customSpeedCanBeFineTunedAndPresetsRemainReachableWithTheRemote() {
        var speed by mutableFloatStateOf(.93f)
        var open by mutableStateOf(true)
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                if (open) TvSpeedDialog(speed, { speed = it }) { open = false }
            }
        }

        val slider = compose.onNodeWithTag("tv_speed_slider")
        compose.onNodeWithText("0.93×", substring = true).assertExists()
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        compose.runOnIdle { assertEquals(.94f, speed, 0f) }
        slider.assertIsFocused().performKeyInput { pressKey(Key.DirectionLeft) }
        compose.runOnIdle { assertEquals(.93f, speed, 0f) }

        slider.performKeyInput { pressKey(Key.DirectionDown) }
        slider.assertIsNotFocused()
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        slider.assertDoesNotExist()
        compose.runOnIdle { assertTrue(speed in tvSpeeds) }
    }
}
