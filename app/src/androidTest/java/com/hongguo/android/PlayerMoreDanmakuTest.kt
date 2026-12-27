package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlayerMoreDanmakuTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun quickSettingsStayAlignedAndShareTheDanmakuSwitch() {
        val detail = DramaDetail("danmaku-controls", "弹幕开关", "", "", listOf(Episode("1", 1, "第一集")))
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val original = model.state.value.danmaku
        try {
            compose.activityRule.scenario.onActivity { activity ->
                model.setDanmakuEnabled(false)
                activity.setContent {
                    val settings = model.state.collectAsState().value.danmaku
                    val state = HongguoUiState(detail = detail, playerOpen = true, danmaku = settings)
                    HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
                }
            }
            for ((requested, expected) in listOf(
                ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
                ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
            )) {
                compose.activityRule.scenario.onActivity { it.requestedOrientation = requested }
                compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }
                compose.waitForIdle()
                val portrait = expected == Configuration.ORIENTATION_PORTRAIT
                val tags = if (portrait) listOf("episode_picker", "danmaku", "speed")
                    else listOf("danmaku", "danmaku_settings", "quality", "speed")
                val controls = tags.map {
                    compose.onNodeWithTag("player_$it").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                }
                for (button in controls.drop(1)) assertEquals(controls.first().center.y, button.center.y, 1f)
                compose.onNodeWithTag("player_speed").assertTextEquals("1×")

                compose.onNodeWithContentDescription("开启弹幕").performTouchInput { click() }
                compose.onNodeWithContentDescription("关闭弹幕").assertIsDisplayed()
                compose.onNodeWithTag("player_speed").performTouchInput { click() }
                val speedList = compose.onNodeWithTag("player_speed_list").assertIsDisplayed()
                if (portrait) {
                    val seek = compose.onNodeWithTag("player_seek").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                    assertTrue("Speed popup must leave the seek bar and bottom actions available",
                        speedList.fetchSemanticsNode().boundsInRoot.bottom <= seek.top && seek.bottom <= controls.last().top)
                    compose.onNodeWithTag("player_drama_title").assertDoesNotExist()
                    compose.onNodeWithTag("player_speed").performTouchInput { click() }
                    speedList.assertDoesNotExist()
                    compose.onNodeWithTag("player_drama_title").assertIsDisplayed()
                    compose.onNodeWithTag("player_danmaku_settings").assertDoesNotExist()
                    compose.onNodeWithTag("player_more").performTouchInput { click() }
                    compose.onNodeWithTag("player_more_danmaku_settings").assertIsDisplayed().performTouchInput { click() }
                } else {
                    compose.onNodeWithTag("player_quality").performTouchInput { click() }
                    speedList.assertDoesNotExist()
                    compose.onNodeWithTag("player_quality_list").assertIsDisplayed()
                    compose.onNodeWithTag("player_danmaku_settings").performTouchInput { click() }
                    compose.onNodeWithTag("player_quality_list").assertDoesNotExist()
                    compose.onNodeWithTag("player_favorite_options").assertDoesNotExist()
                    compose.onNodeWithTag("player_drama_title").assertDoesNotExist()
                }
                for (choice in listOf("屏幕占比_4", "字体大小_3", "不透明度_2", "移动速度_1", "文字效果_2", "弹幕密度_0")) {
                    compose.onNodeWithTag("player_danmaku_choice_$choice").performScrollTo()
                        .assertIsDisplayed().performTouchInput { click() }.assertIsSelected()
                }
                compose.onNodeWithTag("player_danmaku_switch").performScrollTo().assertIsOn().performTouchInput { click() }
                compose.onNodeWithTag("player_danmaku_switch").assertIsOff()
                compose.onNodeWithTag("player_danmaku_tab_block").performScrollTo().performTouchInput { click() }
                compose.onNodeWithTag("player_danmaku_block_input").performScrollTo().assertIsDisplayed()
                if (portrait) {
                    compose.onNodeWithText("完成").performScrollTo().performTouchInput { click() }
                } else {
                    compose.onNodeWithTag("player_danmaku_side_scrim").performTouchInput { click(Offset(width * .05f, height * .05f)) }
                }
                compose.onNodeWithTag("player_danmaku_panel").assertDoesNotExist()
                compose.onNodeWithContentDescription("开启弹幕").assertIsDisplayed()
            }
        } finally {
            compose.runOnIdle { model.setDanmaku(original) }
        }
    }

    @Test fun settingsOpenAndScrollFromMoreInPortraitAndLandscape() {
        val detail = DramaDetail("danmaku-fixture", "弹幕设置测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true)
        compose.activityRule.scenario.onActivity { activity ->
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
            }
        }

        for ((requested, expected) in listOf(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT to Configuration.ORIENTATION_PORTRAIT,
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE to Configuration.ORIENTATION_LANDSCAPE,
        )) {
            compose.activityRule.scenario.onActivity { it.requestedOrientation = requested }
            compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == expected }

            compose.onNodeWithTag("player_more").assertIsDisplayed().performTouchInput { click() }
            val settings = compose.onNodeWithTag("player_more_danmaku_settings")
            settings.performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_danmaku_panel").assertIsDisplayed()
            compose.onNodeWithTag("player_danmaku_tab_block").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_danmaku_block_input").performScrollTo().assertIsDisplayed()

            compose.onNodeWithText("返回").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            settings.performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithText("完成").performScrollTo().assertIsDisplayed().performTouchInput { click() }
            compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()
        }
    }
}
