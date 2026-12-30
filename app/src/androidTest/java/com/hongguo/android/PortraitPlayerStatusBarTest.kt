package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PortraitPlayerStatusBarTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun narrowPickerAndSpeedKeepFullLabelsVisibleWithLargeText() {
        val detail = DramaDetail("narrow", "连载剧", "", "", listOf(Episode("123", 123, "第 123 集")),
            serializing = true)
        compose.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                HongguoTheme(applyToWindow = false) {
                    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 1.3f)) {
                        Box(Modifier.requiredWidth(320.dp)) {
                            PortraitPlayerBottomBar(
                                detail = detail, offline = false, danmakuEnabled = true,
                                speedLabel = "1.25×", showSpeed = false, onTitle = {}, onEpisodes = {},
                                onToggleDanmaku = {}, onSpeed = {}, seekBar = {},
                            )
                        }
                    }
                }
            }
        }
        val layout = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("更新至123集", substring = true, useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layout) }
        assertTrue("The full update count must fit", !layout.single().isLineEllipsized(0))
        val speed = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText("1.25×", useUnmergedTree = true).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(speed) }
        assertTrue("The full speed label must fit", !speed.single().hasVisualOverflow)
        fun size(tag: String) = compose.onNodeWithTag(tag).assertIsDisplayed().fetchSemanticsNode().size
        assertEquals(size("player_danmaku"), size("player_speed"))
    }

    @Test fun portraitTitleAndTimerLeaveNavigationAndEpisodePickerAvailable() {
        val episodes = (1..77).map { Episode("$it", it, "第 $it 集") }
        val detail = DramaDetail("header", "迟来的月光也皎洁", "", "", episodes)
        var state by mutableStateOf(HongguoUiState(detail = detail, playerOpen = true, episodePosition = 11))
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
            }
        }
        awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
        fun bounds(tag: String) = compose.onNodeWithTag("player_$tag").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val back = bounds("back")
        val more = bounds("more")
        val episode = bounds("episode_label")
        assertTrue(episode.left >= back.right && episode.right < more.left)
        assertEquals(back.center.y, episode.center.y, 1f)
        compose.onNodeWithTag("player_episode_label").assertTextContains("第 12 集")
        val title = bounds("drama_title")
        compose.onNodeWithTag("player_drama_title").assertTextContains(detail.title).assertHasClickAction()
        val seek = bounds("seek")
        val picker = bounds("episode_picker")
        assertEquals(picker.left, title.left, 1f)
        assertTrue(title.bottom <= seek.top && seek.bottom <= picker.top)
        assertTrue(title.right <= bounds("episode_comments").left)
        compose.onNodeWithTag("player_episode_picker").assertHasClickAction()
        compose.onNodeWithContentDescription("选集，共 77 集").assertIsDisplayed()
        assertTrue(picker.right <= bounds("danmaku").left)
        assertTrue(bounds("danmaku").right <= bounds("speed").left)
        compose.onNodeWithTag("player_cast").assertDoesNotExist()
        compose.onNodeWithTag("player_sleep_timer_badge").assertDoesNotExist()

        compose.runOnIdle {
            state = state.copy(backgroundPlayback = true, sleepTimer = SleepTimerUiState(SleepTimerMode.EndOfEpisode))
        }
        assertEquals(back.left, bounds("back").left, 1f)
        assertEquals(more.left, bounds("more").left, 1f)
        val timer = bounds("sleep_timer_badge")
        assertTrue(bounds("episode_label").right <= timer.left && timer.right <= more.left)
        compose.onNodeWithTag("player_background_badge").assertDoesNotExist()
        compose.onNodeWithTag("player_sleep_timer_badge").assertIsDisplayed().performClick()
        compose.onNodeWithTag("player_sleep_timer_custom").performScrollTo().assertIsDisplayed()
    }

    @Test fun hidesOnlyStatusBarOnEntryAndAfterClosingMore() {
        val detail = DramaDetail("status-bar-fixture", "状态栏测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true, portraitHideStatusBar = true)
        var showPlayer by mutableStateOf(false)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) {
                    if (showPlayer) EpisodePlayerScreen(state, model)
                }
            }
        }
        compose.waitUntil(8_000) {
            compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        }
        awaitSystemBars(statusBarVisible = true)

        compose.runOnIdle { showPlayer = true }
        val more = compose.onNodeWithTag("player_more")
        more.assertIsDisplayed()
        awaitSystemBars(statusBarVisible = false)

        more.performClick()
        val sheet = compose.onNodeWithTag("player_more_sheet")
        sheet.assertIsDisplayed()
        compose.onNodeWithContentDescription("关闭").assertIsDisplayed().performClick()
        sheet.assertDoesNotExist()
        awaitSystemBars(statusBarVisible = false)

        compose.runOnIdle { showPlayer = false }
        awaitSystemBars(statusBarVisible = true)
    }

    @Test fun fullScreenRotationHidesBothBarsAndRestoresPortraitImmersive() {
        val detail = DramaDetail("rotation-fixture", "全屏切换测试", "", "", listOf(Episode("1", 1, "第一集")))
        val state = HongguoUiState(detail = detail, playerOpen = true, portraitHideStatusBar = true)
        compose.activityRule.scenario.onActivity { activity ->
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val model = ViewModelProvider(activity)[HongguoViewModel::class.java]
            activity.setContent {
                HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) }
            }
        }
        awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
        awaitSystemBars(statusBarVisible = false)

        compose.activityRule.scenario.onActivity { it.requestPlayerFullScreen(true) }
        awaitOrientation(Configuration.ORIENTATION_LANDSCAPE)
        awaitSystemBars(statusBarVisible = false, navigationBarVisible = false)

        compose.onNodeWithTag("player_exit_full_screen").assertIsDisplayed().performClick()
        awaitOrientation(Configuration.ORIENTATION_PORTRAIT)
        awaitSystemBars(statusBarVisible = false)
    }

    private fun awaitOrientation(orientation: Int) {
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == orientation }
    }

    private fun awaitSystemBars(statusBarVisible: Boolean, navigationBarVisible: Boolean = true) {
        compose.waitUntil(5_000) {
            compose.runOnIdle {
                val insets = ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
                insets != null && insets.isVisible(WindowInsetsCompat.Type.statusBars()) == statusBarVisible &&
                    insets.isVisible(WindowInsetsCompat.Type.navigationBars()) == navigationBarVisible
            }
        }
    }
}
