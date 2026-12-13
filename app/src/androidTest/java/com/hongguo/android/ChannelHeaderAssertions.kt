package com.hongguo.android

import android.content.res.Configuration
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

@Composable
internal fun PortraitChannelTestContent(style: AppThemeStyle = AppThemeStyle.WARM, content: @Composable () -> Unit) {
    val portrait = Configuration(LocalConfiguration.current).apply {
        orientation = Configuration.ORIENTATION_PORTRAIT
        screenWidthDp = 360
        fontScale = 1f
    }
    val density = Density(LocalDensity.current.density, fontScale = 1f)
    CompositionLocalProvider(LocalConfiguration provides portrait, LocalDensity provides density) {
        HongguoTheme(style = style, applyToWindow = false) { Box(Modifier.width(360.dp)) { content() } }
    }
}

/** Check the measured text rather than the potentially larger touch target or a scaled drawing. */
internal fun ComposeTestRule.assertChannelHeader(
    channels: List<Pair<String, String>>, activeTag: String, vararg actionTags: String,
) {
    waitForIdle()
    val labels = channels.map { (tag, label) ->
        val selected = tag == activeTag
        val tab = onNodeWithTag(tag).assertIsDisplayed()
        if (selected) tab.assertIsSelected() else tab.assertIsNotSelected()
        val channel = hasTestTag(tag)
        val text = onNode(hasText(label) and (channel or hasAnyAncestor(channel)), useUnmergedTree = true)
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val style = layouts.single().layoutInput.style
        assertEquals(tag, if (selected) 24.sp else 16.sp, style.fontSize)
        assertEquals(tag, if (selected) FontWeight.Black else FontWeight.Medium, style.fontWeight)
        text.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
    }
    labels.forEach { assertEquals(labels.first().bottom, it.bottom, 1f) }
    val buttons = actionTags.map { onNodeWithTag(it).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
    (labels + buttons).zipWithNext { left, right -> assertTrue("$left overlaps $right", left.right <= right.left) }
}
