// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackSpeedOverlayTest {
    @get:Rule val compose = createComposeRule()
    private val visible = mutableStateOf(false)
    private val style = mutableStateOf(PlaybackSpeedStyle.GLASS)
    private val speed = mutableStateOf(1.25f)

    private fun showPlayer() = compose.setContent {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            BoxWithConstraints(Modifier.size(320.dp, 480.dp).testTag("speed_viewport")) {
                // High-contrast edges make both blur and a uniform dark scrim observable.
                Canvas(Modifier.matchParentSize()) {
                    drawRect(Color.White)
                    for (x in 0 until size.width.toInt() step 16) {
                        drawRect(Color.Blue, Offset(x.toFloat(), 0f), Size(8f, size.height))
                    }
                }
                val bottom = constraints.maxHeight.toFloat()
                PlaybackSpeedPopup(
                    visible = visible.value,
                    anchor = Rect(0f, bottom * .85f, constraints.maxWidth.toFloat(), bottom),
                    origin = Offset.Zero, landscape = false, style = style.value, speed = speed.value,
                    onSelect = { speed.value = it }, onPreview = {}, onDismiss = { visible.value = false },
                )
            }
        }
    }

    private fun open(variant: PlaybackSpeedStyle) {
        compose.runOnIdle {
            style.value = variant
            visible.value = true
        }
        compose.onNodeWithTag("player_speed_${variant.key}").assertIsDisplayed()
    }

    @Test fun allStylesPreservePictureOutsideTheCard() {
        showPlayer()
        val viewport = compose.onNodeWithTag("speed_viewport")
        val before = viewport.captureToImage().toPixelMap()
        assertTrue("Striped background must be visible", before[2, 2] != before[10, 2])
        for (variant in PlaybackSpeedStyle.entries) {
            open(variant)
            val origin = viewport.fetchSemanticsNode().boundsInRoot.topLeft
            val card = compose.onNodeWithTag("player_speed_list").fetchSemanticsNode().boundsInRoot
                .translate(-origin).inflate(2f)
            val after = viewport.captureToImage().toPixelMap()
            var outside = 0
            var cardChanged = false
            for (y in 2 until before.height step 5) for (x in 2 until before.width step 5) {
                val original = before[x, y]
                val actual = after[x, y]
                // After rotation, API 34 can round a blue/white stripe edge by one 8-bit level.
                // Require an exact match across the interior of each stripe.
                val tolerance = if (x % 8 == 0 || x % 8 == 7) 1.001f / 255f else 0f
                val changed = original.alpha != actual.alpha || abs(original.red - actual.red) > tolerance ||
                    abs(original.green - actual.green) > tolerance || abs(original.blue - actual.blue) > tolerance
                if (card.contains(Offset(x.toFloat(), y.toFloat()))) {
                    if (changed) cardChanged = true
                } else {
                    outside++
                    if (changed) fail("$variant changed the picture outside the card at ($x, $y)")
                }
            }
            assertTrue("$variant must leave part of the picture visible", outside > 100)
            assertTrue("$variant card was not drawn", cardChanged)
            compose.runOnIdle { visible.value = false }
            compose.onNodeWithTag("player_speed_list").assertDoesNotExist()
        }
    }

    @Test fun allStylesRespectSpeedLimitsAndStepBackByOneHundredth() {
        showPlayer()
        for (variant in PlaybackSpeedStyle.entries) {
            open(variant)
            val slider = compose.onNodeWithTag("player_speed_slider")
            val minus = compose.onNodeWithTag("player_speed_minus")
            val plus = compose.onNodeWithTag("player_speed_plus")
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(.5f) }
            minus.assertIsNotEnabled()
            if (!plus.isDisplayed()) plus.performScrollTo()
            plus.performClick()
            compose.onNodeWithTag("player_speed_value").assertTextEquals("0.51×")
            assertEquals(.51f, speed.value, .001f)
            slider.performSemanticsAction(SemanticsActions.SetProgress) { it(3f) }
            plus.assertIsNotEnabled()
            if (!minus.isDisplayed()) minus.performScrollTo()
            minus.performClick()
            compose.onNodeWithTag("player_speed_value").assertTextEquals("2.99×")
            assertEquals(2.99f, speed.value, .001f)
        }
    }
}
