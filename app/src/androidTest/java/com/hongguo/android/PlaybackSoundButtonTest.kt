// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test

class PlaybackSoundButtonTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun previewAndBothPlayerBarsToggleTheSameTemporarySoundChoice() {
        var position by mutableStateOf(0)
        var enabled by mutableStateOf(false)
        compose.setContent {
            val sound: @Composable () -> Unit = { PlaybackSoundButton(!enabled, { enabled = it }) }
            when (position) {
                0 -> PlaybackSoundButton(!enabled, { enabled = it }, "immersive_sound")
                1 -> PortraitPlayerTopBar(1, null, false, {}, {}, {}, sound)
                else -> PlayerTopBar(1, 2, {}, {}, title = "测试", soundButton = sound)
            }
        }
        compose.onNodeWithTag("immersive_sound").assertContentDescriptionEquals("开启声音").performClick()
        compose.runOnIdle { position = 1 }
        compose.onNodeWithTag("player_sound").assertContentDescriptionEquals("静音").performClick()
        compose.runOnIdle { position = 2 }
        compose.onNodeWithTag("player_sound").assertContentDescriptionEquals("开启声音").performClick()
        compose.onNodeWithTag("player_sound").assertContentDescriptionEquals("静音").performClick()
        compose.runOnIdle { assertFalse(enabled) }
    }
}
