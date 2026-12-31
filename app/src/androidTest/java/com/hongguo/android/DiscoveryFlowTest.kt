package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Live list sources and draft/applied filtering must agree with displayed content. */
@RunWith(AndroidJUnit4::class)
class DiscoveryFlowTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun recommendationsAndCategoryFiltersUseLiveData() {
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.onNodeWithTag("nav_home").performClick()
        compose.waitUntil(120_000) { model.state.value.home.loaded && !model.state.value.home.loading }
        assertNull(model.state.value.home.error)
        assertTrue("Home recommendations must contain live short dramas", model.state.value.home.items.isNotEmpty())
        compose.onNodeWithTag("home_result_0").assertExists()
        if (model.state.value.home.hasMore) {
            val previous = model.state.value.home
            compose.runOnIdle { model.loadMoreHome() }
            compose.waitUntil(120_000) { !model.state.value.home.loadingMore }
            assertNull(model.state.value.home.error)
            assertTrue(model.state.value.home.nextOffset > previous.nextOffset || !model.state.value.home.hasMore)
            assertEquals(model.state.value.home.items.size, model.state.value.home.items.distinctBy { it.id }.size)
        }
        compose.onNodeWithTag("home_feed_live_action").performClick()
        compose.waitUntil(120_000) { model.state.value.home.loaded && !model.state.value.home.loading }
        assertNull(model.state.value.home.error)
        assertTrue("Live action dramas must be real data", model.state.value.home.items.isNotEmpty())
        compose.onNodeWithTag("home_feed_comic").performClick()
        compose.waitUntil(120_000) { model.state.value.home.loaded && !model.state.value.home.loading }
        assertNull(model.state.value.home.error)
        assertTrue("Comic ranking must be real data", model.state.value.home.items.isNotEmpty())
        compose.onNodeWithTag("nav_category").performClick()
        compose.waitUntil(120_000) { model.state.value.category.loaded && !model.state.value.category.loading && !model.state.value.filtersLoading }
        assertNull(model.state.value.category.error)
        assertNull(model.state.value.filtersError)
        assertTrue("Live category filters must have a sort dimension", model.state.value.filterGroups.any { it.key == "sort" })
        assertTrue("Short dramas must expose real theme choices", model.state.value.filterGroups.any { it.key == "theme" && it.options.size > 1 })
        assertTrue(model.state.value.category.items.isNotEmpty())
        compose.onNodeWithTag("toggle_filters").performClick()
        // A draft edit must not silently relabel already displayed results.
        compose.runOnIdle { model.selectFilter("sort", "hot_score") }
        assertNotEquals(model.state.value.browseDraft, model.state.value.browseApplied)
        compose.onNodeWithTag("apply_filters").performClick()
        compose.waitUntil(120_000) { !model.state.value.category.loading }
        assertEquals(model.state.value.browseDraft, model.state.value.browseApplied)
        assertEquals("hot_score", model.state.value.browseApplied.options["sort"])
        assertNull(model.state.value.category.error)
        assertTrue(model.state.value.category.items.isNotEmpty())
        // Switching genre resets stale conditions and applies the matching filter schema.
        compose.onNodeWithTag("genre_comic_series").performClick()
        compose.waitUntil(120_000) { !model.state.value.category.loading && !model.state.value.filtersLoading }
        assertEquals("comic_series", model.state.value.browseApplied.genre)
        assertTrue(model.state.value.browseApplied.options.isEmpty())
        assertNull(model.state.value.category.error)
        assertTrue("Comic genre must be real data too", model.state.value.category.items.isNotEmpty())
        compose.onNodeWithTag("genre_short_play").performClick()
        compose.waitUntil(120_000) { !model.state.value.category.loading && !model.state.value.filtersLoading }
        assertEquals("short_play", model.state.value.browseApplied.genre)
        assertNull(model.state.value.category.error)
    }

    @Test fun liveActionHomeChannelLoadsAndPaginatesFromTheTopBar() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val previousTheme = model.state.value.themeStyle
        try {
            compose.runOnIdle { model.setThemeStyle(AppThemeStyle.WARM) }
            compose.onNodeWithTag("home_feed_live_action").performClick().assertIsSelected()
            compose.waitUntil(45_000) { model.state.value.home.loaded && !model.state.value.home.loading }
            val first = model.state.value.home
            assertEquals(HomeFeed.LIVE_ACTION, model.state.value.homeFeed)
            assertNull(first.error)
            assertTrue("Live action catalog must load titles and offer another page", first.items.isNotEmpty() && first.hasMore)
            compose.runOnIdle { model.loadMoreHome() }
            compose.waitUntil(45_000) { !model.state.value.home.loadingMore }
            val extended = model.state.value.home
            assertNull(extended.error)
            assertTrue(extended.nextOffset > first.nextOffset)
            assertTrue(extended.items.size > first.items.size)
            assertEquals(extended.items.map { it.id }.distinct().size, extended.items.size)
        } finally {
            compose.runOnIdle { model.setThemeStyle(previousTheme) }
        }
    }
}

@RunWith(AndroidJUnit4::class)
class HomeChannelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun immersiveStartupHidesHistoryWhileLoadingAndOffersRetryOnError() {
        val entry = LibraryEntry(DramaCard("1", "历史剧集", "", 2, ""), "11", 1, positionMs = 5_000)
        val state = HongguoUiState(history = listOf(entry))
        val home = mutableStateOf(FeedState())
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent {
            PortraitChannelTestContent(AppThemeStyle.IMMERSIVE) { ImmersiveHome(state.copy(home = home.value), model) }
        }
        fun assertLoading() {
            compose.onNodeWithText(state.homeFeed.loadingLabel).assertIsDisplayed()
            compose.onNodeWithText("继续观看", substring = true).assertDoesNotExist()
            compose.onNodeWithTag("immersive_retry").assertDoesNotExist()
        }
        assertLoading()
        compose.runOnIdle { home.value = FeedState(loaded = true, loading = true) }
        assertLoading()
        compose.runOnIdle { home.value = FeedState(loaded = true, error = "加载失败") }
        compose.onNodeWithText(state.homeFeed.loadingLabel).assertDoesNotExist()
        compose.onNodeWithText("加载失败").assertIsDisplayed()
        compose.onNodeWithTag("immersive_retry").assertIsDisplayed().assertHasClickAction()
    }

    @Test fun everyPhoneThemeShowsTheLiveActionChannelAndItsSelectedState() {
        val theme = mutableStateOf(AppThemeStyle.WARM)
        val state = mutableStateOf(HongguoUiState(home = FeedState(loaded = true)))
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent {
            PortraitChannelTestContent(theme.value) {
                when (theme.value) {
                    AppThemeStyle.WARM -> HomeScreen(state.value, model)
                    AppThemeStyle.IMMERSIVE -> ImmersiveHome(state.value, model)
                    AppThemeStyle.CARDS -> CardsHome(state.value, model)
                }
            }
        }
        for ((style, prefix) in listOf(AppThemeStyle.WARM to "home", AppThemeStyle.IMMERSIVE to "immersive", AppThemeStyle.CARDS to "cards")) {
            compose.runOnIdle {
                theme.value = style
                state.value = state.value.copy(homeFeed = HomeFeed.GUESS)
            }
            compose.onNodeWithTag("${prefix}_feed_latest").assertDoesNotExist()
            compose.onNodeWithTag("${prefix}_feed_recommend").assertDoesNotExist()
            fun tab(feed: HomeFeed) = compose.onNodeWithTag("${prefix}_feed_${feed.name.lowercase()}")
            tab(HomeFeed.GUESS).assertIsSelected().assertTextEquals("推荐")
            tab(HomeFeed.COMIC).assertTextEquals("漫剧")
            tab(HomeFeed.LIVE_ACTION).assertTextEquals("真人剧")
            val centres = HomeFeedOrder.associateWith { tab(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot.center.x }
            for (feed in HomeFeedOrder) {
                compose.runOnIdle { state.value = state.value.copy(homeFeed = feed) }
                tab(feed).assertIsSelected()
                centres.forEach { (channel, x) ->
                    assertEquals("$style $channel moved on selecting $feed", x, tab(channel).fetchSemanticsNode().boundsInRoot.center.x, 1f)
                }
            }
        }
    }
}
