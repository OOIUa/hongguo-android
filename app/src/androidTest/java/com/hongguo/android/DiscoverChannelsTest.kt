package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscoverChannelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun aiGenreGrowsInPlaceAndDirectTapsSkipTheMiddleLabel() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        compose.setContent {
            val selection = model.state.collectAsState().value.browseDraft
            PortraitChannelTestContent {
                DiscoverScreen(HongguoUiState(tab = AppTab.CATEGORY, browseDraft = selection, browseApplied = selection),
                    model, AppThemeStyle.WARM)
            }
        }
        fun textBounds(genre: String, label: String) = compose.onNode(
            hasText(label) and hasAnyAncestor(hasTestTag("genre_$genre")), useUnmergedTree = true,
        ).fetchSemanticsNode().boundsInRoot
        val ai = textBounds("ai_series", "AI 剧")
        val comic = textBounds("comic_series", "漫剧")
        compose.mainClock.autoAdvance = false
        try {
            for ((step, target) in listOf("ai_series", "comic_series", "ai_series").withIndex()) {
                compose.onNodeWithTag("genre_$target").performClick()
                val widths = mutableListOf<Float>()
                repeat(16) {
                    compose.mainClock.advanceTimeBy(16)
                    val current = textBounds("ai_series", "AI 剧")
                    widths.add(current.width)
                    assertEquals(ai.center.x, current.center.x, 1f)
                    assertEquals(ai.bottom, current.bottom, 1f)
                    if (step == 0) assertEquals(comic.width, textBounds("comic_series", "漫剧").width, 1f)
                }
                assertTrue("The title should scale through intermediate sizes", widths.distinct().size > 3)
                val growing = target == "ai_series"
                assertTrue("The title should not bounce back", widths.zipWithNext().all { (a, b) ->
                    if (growing) b >= a - 1f else b <= a + 1f
                })
                compose.onNodeWithTag("genre_$target").assertIsSelected()
            }
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    @Test fun eachThemeEmphasizesTheSelectedGenreAndLeavesRoomForSearch() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val variants = listOf(
            Triple(AppThemeStyle.WARM, "genre_", "category_search"),
            Triple(AppThemeStyle.IMMERSIVE, "theater_genre_", "theater_search"),
            Triple(AppThemeStyle.CARDS, "cards_genre_", "cards_discover_search"),
        )
        val current = mutableStateOf(variants.first())
        val sample = HongguoUiState(tab = AppTab.CATEGORY)
        compose.setContent {
            val style = current.value.first
            // changeGenre publishes this synchronously. No catalogue or filter response is needed.
            val selection = model.state.collectAsState().value.browseDraft
            PortraitChannelTestContent(style) {
                DiscoverScreen(sample.copy(browseDraft = selection, browseApplied = selection), model, style)
            }
        }
        for (variant in variants) {
            compose.runOnIdle { current.value = variant }
            val (_, prefix, search) = variant
            val channels = listOf(
                "${prefix}short_play" to "短剧",
                "${prefix}comic_series" to "漫剧",
                "${prefix}ai_series" to "AI 剧",
            )
            compose.assertChannelHeader(channels, channels.first().first, search)
            for ((tag, _) in channels.drop(1) + channels.first()) {
                compose.onNodeWithTag(tag).performClick()
                compose.assertChannelHeader(channels, tag, search)
            }
        }
    }

    @Test fun swipesChangeOneGenreAndLeaveNestedRowsAndShortDragsAlone() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val variants = listOf(
            Triple(AppThemeStyle.WARM, "genre_", "category_results"),
            Triple(AppThemeStyle.IMMERSIVE, "theater_genre_", "theater_results"),
            Triple(AppThemeStyle.CARDS, "cards_genre_", "cards_discover"),
        )
        val current = mutableStateOf(variants.first())
        val sample = HongguoUiState(
            tab = AppTab.CATEGORY,
            category = FeedState(items = List(30) { DramaCard("d$it", "测试剧 $it", "", 20, "") }, loaded = true),
            filterGroups = listOf(FilterGroup("theme", "题材", List(12) { FilterOption("$it", "题材 $it") })),
        )
        compose.setContent {
            val style = current.value.first
            val selection = model.state.collectAsState().value.browseDraft
            PortraitChannelTestContent(style) {
                DiscoverScreen(sample.copy(browseDraft = selection, browseApplied = selection), model, style)
            }
        }
        for (variant in variants) {
            compose.runOnIdle { current.value = variant }
            val (style, prefix, resultsTag) = variant
            val list = compose.onNodeWithTag(resultsTag)
            fun drag(from: Float, to: Float) = list.performTouchInput {
                swipe(Offset(width * from, height * .80f), Offset(width * to, height * .80f), 350)
            }
            fun selected(genre: String) {
                compose.onNodeWithTag(prefix + genre).assertIsDisplayed().assertIsSelected()
                assertEquals(BrowseSelection(genre), model.state.value.browseApplied)
                assertNull(model.state.value.selectedCard)
            }
            compose.onNodeWithTag("discover_quick_theme_1").performTouchInput {
                swipe(center, center - Offset(96.dp.toPx(), 0f), 300)
            }
            if (style == AppThemeStyle.IMMERSIVE) {
                compose.onNodeWithTag("theater_rank_0").performTouchInput { swipeLeft() }
            }
            selected("short_play")
            drag(.2f, .8f)
            drag(.55f, .48f)
            selected("short_play")
            compose.runOnIdle { model.selectFilter("theme", "2"); model.applyBrowse() }
            drag(.8f, .2f)
            selected("comic_series")
            // A horizontal row at the start of its range still owns an outward drag.
            compose.onNodeWithTag("discover_quick_theme_1").performTouchInput {
                swipe(center, center + Offset(96.dp.toPx(), 0f), 300)
            }
            if (style == AppThemeStyle.IMMERSIVE) {
                compose.onNodeWithTag("theater_rank_0").performTouchInput { swipeRight() }
            }
            selected("comic_series")
            drag(.8f, .2f)
            selected("ai_series")
            drag(.8f, .2f)
            selected("ai_series")
            list.performScrollToIndex(14)
            drag(.2f, .8f)
            selected("comic_series")
            drag(.2f, .8f)
            selected("short_play")
        }
    }
}
