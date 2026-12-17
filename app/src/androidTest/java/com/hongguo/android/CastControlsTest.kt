// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.cast.DlnaDevice
import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** UI-only fixtures. No device discovery, network access or running player required. */
@RunWith(AndroidJUnit4::class)
class CastControlsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun address(last: Byte) = InetAddress.getByAddress(byteArrayOf(10, 0, 0, last)) as Inet4Address
    private val tv = DlnaDevice("tv", "客厅电视", address(1), address(2))
    private val detail = DramaDetail("series", "投屏测试", "", "",
        (1..5).map { Episode("ep$it", it + 10, "第 ${it + 10} 集") })

    @Test fun pickerSupportsScanningRetryErrorsAndDeviceSelection() {
        var showing by mutableStateOf(false)
        var state by mutableStateOf(CastUiState(scanning = true))
        var picked: DlnaDevice? = null
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                CastButton { showing = true }
                if (showing) CastPicker(state, { picked = it }, { state = CastUiState(scanning = true) }, { showing = false })
            }
        }
        compose.onNodeWithTag("player_cast").assertContentDescriptionEquals("电视投屏").performClick()
        compose.onNodeWithText("DLNA", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("cast_scanning").assertIsDisplayed()
        compose.runOnIdle { state = CastUiState() }
        compose.onNodeWithTag("cast_empty").assertIsDisplayed()
        compose.onNodeWithTag("cast_refresh").performClick()
        compose.onNodeWithTag("cast_scanning").assertIsDisplayed()
        compose.runOnIdle { state = CastUiState(message = "未连接到局域网") }
        compose.onNodeWithTag("cast_message").assertTextEquals("未连接到局域网")
        compose.runOnIdle { state = CastUiState(devices = listOf(tv, tv.copy(id = "tv2", address = address(3)))) }
        compose.onNodeWithTag("cast_device_0").assertTextContains("10.0.0.2").performClick()
        compose.runOnIdle { assertEquals(tv, picked) }
        compose.onNodeWithTag("cast_cancel").performClick()
        compose.onNodeWithTag("cast_picker").assertDoesNotExist()
    }

    @Test fun pickerKeepsVisibleTargetsStillAsDevicesArriveAndScanningEnds() {
        var state by mutableStateOf(CastUiState(scanning = true, devices = listOf(tv)))
        var picked: DlnaDevice? = null
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                CastPicker(state, { picked = it }, {}, {})
            }
        }
        fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInWindow
        val dialog = bounds("cast_picker")
        val first = bounds("cast_device_0")
        compose.runOnIdle { state = state.copy(devices = listOf(tv, tv.copy(id = "tv2", address = address(3)))) }
        assertEquals(dialog, bounds("cast_picker"))
        assertEquals(first, bounds("cast_device_0"))
        val second = bounds("cast_device_1")
        compose.runOnIdle { state = state.copy(scanning = false) }
        compose.onNodeWithTag("cast_refresh").assertIsDisplayed()
        assertEquals(dialog, bounds("cast_picker"))
        assertEquals(first, bounds("cast_device_0"))
        assertEquals(second, bounds("cast_device_1"))
        compose.onNodeWithTag("cast_device_0").performClick()
        compose.runOnIdle { assertEquals(tv, picked) }
    }

    @Test fun remoteShowsRealEpisodeNumbersAndCommitsOneSeekInMilliseconds() {
        var state by mutableStateOf(CastUiState(device = tv, playing = true, positionMs = 12_000L, durationMs = 80_000L))
        var toggles = 0
        val seeks = mutableListOf<Long>()
        var episode = -1
        var disconnected = false
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                CastRemote(state, detail, 0, emptySet(), false, { toggles++ }, { seeks += it },
                    { episode = it }, { disconnected = true })
            }
        }
        compose.onNodeWithTag("cast_device_name").assertTextEquals(tv.name)
        compose.onNodeWithTag("cast_status").assertTextContains("第 11 集", substring = true)
        compose.onNodeWithText("00:12").assertExists()
        compose.onNodeWithText("01:20").assertExists()
        compose.onNodeWithTag("cast_previous").assertIsNotEnabled()
        compose.onNodeWithTag("cast_seek").performSemanticsAction(SemanticsActions.SetProgress) { assertTrue(it(.75f)) }
        compose.onNodeWithTag("cast_toggle").assertContentDescriptionEquals("暂停").performClick()
        compose.runOnIdle {
            assertEquals(listOf(60_000L), seeks)
            state = state.copy(playing = false)
        }
        compose.onNodeWithTag("cast_toggle").assertContentDescriptionEquals("播放").performClick()
        compose.runOnIdle { state = state.copy(ended = true) }
        compose.onNodeWithTag("cast_seek").assertIsNotEnabled()
        compose.onNodeWithTag("cast_toggle").assertContentDescriptionEquals("重新播放").performClick()
        compose.onNodeWithTag("cast_next").performClick()
        compose.onNodeWithTag("cast_disconnect").performClick()
        compose.runOnIdle {
            assertEquals(3, toggles)
            assertEquals(1, episode)
            assertTrue(disconnected)
        }
    }

    @Test fun offlineControlsSkipMissingEpisodesAndChooserRejectsUnavailableItems() {
        var selected by mutableIntStateOf(2)
        var disconnected = false
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                CastRemote(CastUiState(device = tv), detail, selected, setOf("ep1", "ep3", "ep5"), true,
                    {}, {}, { selected = it }, { disconnected = true })
            }
        }
        compose.onNodeWithTag("cast_next").performClick()
        compose.runOnIdle { assertEquals(4, selected) }
        compose.onNodeWithTag("cast_next").assertIsNotEnabled()
        compose.onNodeWithTag("cast_previous").performClick()
        compose.runOnIdle { assertEquals(2, selected) }
        compose.onNodeWithTag("cast_episodes").performScrollTo().performClick()
        compose.onNodeWithTag("player_episode_2").assertIsSelected()
        compose.onNodeWithTag("player_episode_1").performClick()
        compose.onNodeWithTag("cast_offline_hint").assertTextContains("第 12 集未下载", substring = true)
        compose.runOnIdle { assertEquals(2, selected) }
        compose.onNodeWithTag("player_episode_0").performClick()
        compose.runOnIdle { assertEquals(0, selected) }
        compose.onNodeWithTag("cast_episodes").performScrollTo().performClick()
        compose.onNodeWithTag("cast_disconnect").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("player_episode_list").assertDoesNotExist()
        compose.runOnIdle { assertTrue(!disconnected) }
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.runOnIdle { assertTrue(disconnected) }
    }

    @Test fun disconnectRemainsAvailableDuringConnectionOnShortScreens() {
        var disconnected = false
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                Box(Modifier.height(240.dp)) {
                    CastRemote(CastUiState(device = tv, connecting = true), detail, 2, emptySet(), false,
                        {}, {}, {}, { disconnected = true })
                }
            }
        }
        compose.onNodeWithTag("cast_seek").assertIsNotEnabled()
        compose.onNodeWithTag("cast_toggle").assertIsNotEnabled()
        compose.onNodeWithTag("cast_next").assertIsNotEnabled()
        compose.onNodeWithTag("cast_disconnect").assertIsDisplayed().performClick()
        compose.runOnIdle { assertTrue(disconnected) }
    }
}
