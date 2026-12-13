// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EditorialDarkModeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun searchFieldFollowsAppearance() {
        checkHeader("search_field") { SearchScreen(HongguoUiState(tab = AppTab.SEARCH), it) }
    }

    @Test fun calendarSelectionFollowsAppearance() {
        val account = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        checkHeader("calendar_tab_today", "今日上新") { NewDramaCalendarScreen(it, account) }
    }

    @Test fun rankingSelectionFollowsAppearance() {
        val state = HongguoUiState(tab = AppTab.RANK)
        checkHeader("rank_board_${state.rankBoard.route}", state.rankBoard.label) { RankScreen(state, it) }
    }

    private fun checkHeader(tag: String, selectedLabel: String? = null, content: @Composable (HongguoViewModel) -> Unit) {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        var style by mutableStateOf(AppThemeStyle.WARM)
        var dark by mutableStateOf(false)
        compose.setContent {
            HongguoTheme(style = style, dark = dark, applyToWindow = false) { content(model) }
        }
        for (theme in AppThemeStyle.entries) {
            for (night in listOf(false, true)) {
                compose.runOnIdle { style = theme; dark = night }
                val palette = theme.palette(night)
                val description = "$tag $theme dark=$night"
                val node = compose.onNodeWithTag(tag).assertIsDisplayed()
                if (selectedLabel != null) node.assertIsSelected()
                // Sample the top padding, clear of the label and the rounded ends.
                val pixels = node.captureToImage().toPixelMap()
                val fill = pixels[pixels.width / 2, pixels.height / 10]
                if (!night || selectedLabel == null) {
                    val expected = if (night) palette.card else Color.White
                    assertEquals(description, expected.toArgb(), fill.toArgb())
                } else {
                    // A translucent selected pill varies with its position over the gradient.
                    assertTrue("$description background $fill", fill.luminance() < 0.18f)
                    val layouts = mutableListOf<TextLayoutResult>()
                    compose.onNode(hasText(selectedLabel) and hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
                        .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
                    assertEquals(description, palette.accentText.toArgb(), layouts.single().layoutInput.style.color.toArgb())
                }
            }
        }
    }
}
