// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollToKey
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SearchSuggestionScrollTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var searchVisible by mutableStateOf(true)
    private var suggestions by mutableStateOf(emptyList<String>())

    @Test fun portraitScrollsToNewSuggestions() {
        showSearch(Configuration.ORIENTATION_PORTRAIT)
        scrollToResult()
        compose.runOnIdle { suggestions = listOf("新词") }
        compose.onNodeWithTag("search_suggestions").assertIsDisplayed()
    }

    @Test fun landscapeKeepsRightResultsWhenLeftSuggestionsAppear() {
        showSearch(Configuration.ORIENTATION_LANDSCAPE)
        scrollToResult()
        compose.runOnIdle { suggestions = listOf("新词") }
        compose.onNodeWithTag("search_suggestions").assertIsDisplayed()
        compose.onNodeWithTag("result_19").assertIsDisplayed()
    }

    @Test fun portraitRestoresResultsWhenReturningFromDetailWithSuggestions() {
        suggestions = listOf("新词")
        showSearch(Configuration.ORIENTATION_PORTRAIT)
        scrollToResult()
        compose.runOnIdle { searchVisible = false }
        compose.onNodeWithTag("search_results").assertDoesNotExist()
        compose.runOnIdle { searchVisible = true }
        compose.onNodeWithTag("result_19").assertIsDisplayed()
    }

    private fun scrollToResult() {
        compose.onNodeWithTag("search_results").performScrollToKey("20")
        compose.onNodeWithTag("result_19").assertIsDisplayed()
    }

    private fun showSearch(targetOrientation: Int) {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val rows = (1..50).map { DramaCard(it.toString(), "测试剧集$it", "", 3, "") }
        val state = HongguoUiState(tab = AppTab.SEARCH, searchedQuery = "测试", query = "新", results = rows, hasMore = false)
        compose.setContent {
            val config = Configuration(LocalConfiguration.current).apply { orientation = targetOrientation }
            CompositionLocalProvider(LocalConfiguration provides config) {
                HongguoTheme(applyToWindow = false) {
                    val holder = rememberSaveableStateHolder()
                    if (searchVisible) holder.SaveableStateProvider("search") {
                        SearchScreen(state.copy(suggestions = suggestions), model)
                    }
                }
            }
        }
    }
}
