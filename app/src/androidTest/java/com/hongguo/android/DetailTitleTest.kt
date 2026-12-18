package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DetailTitleTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun layout(title: String, width: Dp = 228.dp): TextLayoutResult {
        compose.setContent {
            PortraitChannelTestContent(AppThemeStyle.CARDS) {
                Box(Modifier.width(width)) { DetailTitle(title) }
            }
        }
        val results = mutableListOf<TextLayoutResult>()
        compose.onNodeWithText(title).assertIsDisplayed()
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
        return results.single().also {
            assertEquals(Color.White, it.layoutInput.style.color)
            assertEquals(title, it.layoutInput.text.text)
            assertFalse(it.hasVisualOverflow)
            assertFalse(it.isLineEllipsized(it.lineCount - 1))
        }
    }

    @Test fun shortTitleStaysOnOneLine() {
        assertEquals(1, layout("春：雪兔问春山").lineCount)
    }

    @Test fun longTitleKeepsTheWholeSubtitleTogether() {
        val result = layout("无限监管者：规则回廊第四季")
        assertEquals(2, result.lineCount)
        assertEquals("规则回廊第四季", result.layoutInput.text.text.substring(result.getLineStart(1)))
    }

    @Test fun narrowColumnUsesTheFirstLineWhenTheSubtitleCannotFitOnItsOwn() {
        val result = layout("春：雪兔问春山", 88.dp)
        assertEquals(2, result.lineCount)
        assertTrue(result.getLineStart(1) > "春：".length)
    }
}
