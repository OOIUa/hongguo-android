package com.hongguo.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PageTransitionTest {
    @get:Rule val compose = createComposeRule()

    @Test fun openingAndReturningFromSettingsKeepBothPagesOpaque() {
        assertMenuTransition(AppTab.SETTINGS)
    }

    @Test fun openingAndReturningFromDownloadsKeepBothPagesOpaque() {
        assertMenuTransition(AppTab.DOWNLOADS)
    }

    private fun assertMenuTransition(destination: AppTab) {
        val mine = "tab_${AppTab.MINE.name}"
        val target = "tab_${destination.name}"
        val page = mutableStateOf(mine)
        compose.setContent {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                AnimatedContent(
                    targetState = page.value,
                    modifier = Modifier.size(240.dp, 120.dp).clipToBounds()
                        .background(Color.White).testTag("transition_viewport"),
                    transitionSpec = { pageTransition(initialState, targetState) },
                ) { current ->
                    Box(Modifier.fillMaxSize().background(if (current == mine) Color.Red else Color.Blue))
                }
            }
        }

        // Wait for the first rendered frame before freezing the clock for the slide assertions.
        compose.waitUntil(timeoutMillis = 3_000) { middleRow().all { it == Color.Red.toArgb() } }
        compose.mainClock.autoAdvance = false
        try {
            compose.runOnIdle { page.value = target }
            compose.mainClock.advanceTimeBy(96)
            assertOpaqueSlide("Opening $destination")
            compose.mainClock.advanceTimeBy(500)
            assertSettledColor(Color.Blue)

            compose.runOnIdle { page.value = mine }
            compose.mainClock.advanceTimeBy(96)
            assertOpaqueSlide("Returning from $destination")
            compose.mainClock.advanceTimeBy(500)
            assertSettledColor(Color.Red)
        } finally {
            compose.mainClock.autoAdvance = true
        }
    }

    private fun assertOpaqueSlide(action: String) {
        val red = Color.Red.toArgb()
        val blue = Color.Blue.toArgb()
        val colors = middleRow()
        assertEquals("$action should show the Mine page on the left", red, colors.first())
        assertEquals("$action should show the destination on the right", blue, colors.last())
        assertTrue("$action should never blend the pages", colors.all { it == red || it == blue })
    }

    private fun assertSettledColor(color: Color) {
        assertTrue("The settled page should fill the viewport", middleRow().all { it == color.toArgb() })
    }

    private fun middleRow(): IntArray {
        val pixels = compose.onNodeWithTag("transition_viewport").captureToImage().toPixelMap()
        return IntArray(pixels.width) { x -> pixels[x, pixels.height / 2].toArgb() }
    }
}
