// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.ComponentActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.text.TextRange
import androidx.test.espresso.Espresso.pressBack
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.HongguoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvSearchInputTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private var query by mutableStateOf("")
    private val submissions = mutableListOf<String>()
    private val keyboard = object : SoftwareKeyboardController {
        var shows = 0
        var hides = 0
        override fun show() { shows++ }
        override fun hide() { hides++ }
    }
    private val field get() = compose.onNodeWithTag("tv_search_query")
    private val fallback get() = compose.onNodeWithTag("tv_search_keyboard")
    private fun key(name: String) = compose.onNodeWithTag("tv_key_$name")

    private fun open(initial: String = "", ime: SoftwareKeyboardController? = keyboard) {
        query = initial
        compose.setContent {
            val entry = remember { FocusRequester() }
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                TvSearchInput(query, { query = it }, { submissions.add(query) }, entry, keyboard = ime)
            }
            LaunchedEffect(Unit) { entry.requestFocus() }
        }
        field.assertIsFocused()
    }

    @Test fun blankQueryConfirmationKeysReopenKeyboardWithoutSubmitting() {
        open("  ")
        compose.runOnIdle { assertTrue(keyboard.shows > 0) }
        field.performImeAction()
        compose.runOnIdle { assertTrue(submissions.isEmpty()) }
        for (button in listOf(Key.Enter, Key.NumPadEnter, Key.DirectionCenter)) {
            val (shows, hides) = compose.runOnIdle { keyboard.shows to keyboard.hides }
            field.performKeyInput { pressKey(button) }
            compose.runOnIdle {
                assertTrue("Missing keyboard request for $button", keyboard.shows > shows)
                assertEquals(hides, keyboard.hides)
                assertTrue(submissions.isEmpty())
            }
        }
    }

    @Test fun rightMovesThroughTheTextBeforeLeavingTheField() {
        open("山海")
        field.performTextInputSelection(TextRange(1))
        field.performKeyInput { pressKey(Key.DirectionRight) }
        field.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
        fallback.assertIsFocused()
    }

    @Test fun remoteKeyboardConvertsOneSyllableAtATimeAndKeepsThePrefix() {
        open(ime = null)
        field.performKeyInput { pressKey(Key.DirectionRight) }
        fallback.performKeyInput { pressKey(Key.DirectionCenter) }
        for ((syllable, word) in listOf("HONG" to "红", "GUO" to "果")) {
            syllable.forEach { key(it.toString()).performClick() }
            compose.onNodeWithTag("tv_char_$word").performClick()
            key("A").assertIsFocused()
        }
        key("search").performClick()
        compose.runOnIdle { assertEquals(listOf("红果"), submissions) }
    }

    @Test fun remoteCanSelectChineseWithoutAnImeOrTouch() {
        open(ime = null)
        field.performKeyInput { pressKey(Key.DirectionCenter) }
        // A -> B -> A, then move over the remaining five columns to the candidate grid.
        key("A").performKeyInput {
            pressKey(Key.DirectionRight)
            pressKey(Key.DirectionCenter)
            pressKey(Key.DirectionLeft)
            pressKey(Key.DirectionCenter)
        }
        compose.runOnIdle { assertEquals("BA", query) }
        key("A").performKeyInput { repeat(6) { pressKey(Key.DirectionRight) } }
        compose.onNodeWithTag("tv_char_霸").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        key("A").assertIsFocused()
        compose.runOnIdle { assertEquals("霸", query) }
    }

    @Test fun imeSearchSubmitsOnce() {
        open("山海")
        field.performImeAction()
        compose.runOnIdle { assertEquals(listOf("山海"), submissions) }
    }

    @Test fun holdingPhysicalEnterSubmitsOnlyOnce() {
        open("山海")
        field.performKeyInput {
            keyDown(Key.Enter)
            advanceEventTime(800)
            keyUp(Key.Enter)
        }
        compose.runOnIdle { assertEquals(listOf("山海"), submissions) }
    }

    @Test fun remoteKeyboardEditsImmediatelyRetainsTextOnBackAndSubmits() {
        open()
        field.performKeyInput { pressKey(Key.DirectionRight) }
        fallback.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        key("A").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        key("A").performKeyInput { pressKey(Key.DirectionRight) }
        key("B").assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertEquals("AB", query) }
        key("delete").performClick()
        compose.runOnIdle { assertEquals("A", query) }
        key("clear").performClick()
        compose.runOnIdle { assertEquals("", query) }
        key("1").performClick()
        pressBack()
        key("A").assertDoesNotExist()
        field.assertTextContains("1")
        compose.runOnIdle { assertTrue(submissions.isEmpty()) }
        fallback.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        key("search").performClick()
        key("A").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf("1"), submissions) }
    }
}
