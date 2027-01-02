// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.Series
import java.io.File
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeChannelPositionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test fun warmGridRestoresEachChannel() = verify(AppThemeStyle.WARM, "home", "home_results")
    @Test fun waterfallRestoresEachChannel() = verify(AppThemeStyle.CARDS, "cards", "cards_home")
    @Test fun immersivePagerRestoresEachChannel() = verify(AppThemeStyle.IMMERSIVE, "immersive", "immersive_feed")

    private fun verify(style: AppThemeStyle, prefix: String, viewport: String) {
        val files = temp.newFolder()
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
            override fun getNoBackupFilesDir(): File = files
        }
        // Blank covers make the offline waterfall very short. Keep both positions far from load-ahead.
        val pageSize = 128
        var calls = 0
        val model = compose.runOnIdle {
            val app = Instrumentation.newApplication(HongguoApplication::class.java, context)
            HongguoViewModel(app, null) { _, cursor ->
                val base = ++calls * 1000
                val cards = (0 until pageSize).map { GuessCard(Series((base + it).toString(), "剧集${base + it}"), 10) }
                cursor.session = "session-$base"
                cursor.offset += cards.size
                GuessBatch(cards, cursor.session, served = cards.size)
            }
        }
        val owner = mutableStateOf<String?>(null)
        fun ready(feed: HomeFeed) {
            compose.waitUntil(10_000) {
                val state = model.state.value
                state.homeFeed == feed && state.home.loaded && !state.home.loading && !state.home.loadingMore
            }
            compose.waitForIdle()
            assertEquals("Unexpected page request in $style/$feed", pageSize, model.state.value.home.items.size)
        }
        fun row(index: Int) = compose.onNodeWithTag(when (style) {
            AppThemeStyle.WARM -> "home_result_${index - 1}"
            AppThemeStyle.CARDS -> "cards_result_$index"
            AppThemeStyle.IMMERSIVE -> "immersive_page_$index"
        })
        fun scroll(index: Int) {
            val list = compose.onNodeWithTag(viewport)
            if (style == AppThemeStyle.IMMERSIVE) list.performScrollToIndex(index)
            else list.performScrollToKey(model.state.value.home.items[index].id)
            row(index).assertIsDisplayed()
        }
        fun swipeTo(feed: HomeFeed) {
            compose.onNodeWithTag(viewport).performTouchInput {
                val dx = width * if (feed == HomeFeed.COMIC) .28f else -.28f
                swipe(center - Offset(dx, 0f), center + Offset(dx, 0f), 250)
            }
            assertEquals("Swipe did not reach $feed in $style", feed, model.state.value.homeFeed)
            ready(feed)
        }
        fun assertTop() = compose.onNodeWithTag(when (style) {
            AppThemeStyle.WARM -> "home_search"
            AppThemeStyle.CARDS -> "cards_search"
            AppThemeStyle.IMMERSIVE -> "immersive_page_0"
        }).assertIsDisplayed()

        try {
            compose.setContent {
                val active by model.state.collectAsState()
                val state = HongguoUiState(homeFeed = active.homeFeed, home = active.home, historyOwnerId = owner.value)
                // Exercise the real tabs, swipe recognizer and lists without fetching ratings or video.
                CompositionLocalProvider(LocalPageActive provides false) {
                    PortraitChannelTestContent(style) {
                        when (style) {
                            AppThemeStyle.WARM -> HomeScreen(state, model)
                            AppThemeStyle.CARDS -> CardsHome(state, model)
                            AppThemeStyle.IMMERSIVE -> ImmersiveHome(state, model)
                        }
                    }
                }
            }
            ready(HomeFeed.GUESS)
            compose.onNodeWithTag("${prefix}_feed_comic").performClick()
            ready(HomeFeed.COMIC)
            scroll(18)
            swipeTo(HomeFeed.GUESS)
            assertTop()
            scroll(54)
            swipeTo(HomeFeed.COMIC)
            row(18).assertIsDisplayed()
            swipeTo(HomeFeed.GUESS)
            row(54).assertIsDisplayed()
            assertEquals(2, calls)
            compose.runOnIdle { model.refreshHome() }
            ready(HomeFeed.GUESS)
            assertTop()
            swipeTo(HomeFeed.COMIC)
            row(18).assertIsDisplayed()
            compose.runOnIdle { owner.value = "other" }
            assertTop()
        } finally {
            compose.runOnIdle { model.viewModelScope.cancel() }
        }
    }
}
