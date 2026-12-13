package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DiscoverChannelsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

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
            val (style, prefix, search) = current.value
            // changeGenre publishes this synchronously. No catalogue or filter response is needed.
            val selection = model.state.collectAsState().value.browseDraft
            PortraitChannelTestContent(style) {
                Box(Modifier.padding(horizontal = 16.dp)) {
                    DiscoverSharedHeader(
                        state = sample.copy(browseDraft = selection, browseApplied = selection), model = model,
                        searchTag = search, calendarTag = "calendar", rankTag = "rank",
                        genreTagPrefix = prefix, filterTag = "filters", onOpenFilters = {},
                    )
                }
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
}
