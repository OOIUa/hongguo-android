package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val PlayerPanelColor = Color(0xFF211E1B)
internal val PlayerOverlayColor = Color(0xDB131317)
internal val PlayerOverlayAccent = Color(0xFFFF976B)
internal val PlayerOverlayRadius = 21.dp
private val PlayerOverlayShape = RoundedCornerShape(PlayerOverlayRadius)

internal fun Modifier.playerControlBackground(active: Boolean): Modifier =
    clip(RoundedCornerShape(12.dp)).background(if (active) PlayerOverlayAccent.copy(alpha = .14f) else Color.Transparent)

/**
 * Full screen: 选集 and 收藏 slide in from the right edge over half the picture, and the drama's details from the
 * left ([fromStart]), next to the title that opens them. A bottom sheet there only had half the screen's height to
 * show. The rest of the picture dims; a tap on it or back closes the panel.
 * Drawn inside the player, not in its own window, so the hidden system bars stay hidden.
 */
@Composable
internal fun PlayerSidePanel(visible: Boolean, onDismiss: () -> Unit, tag: String, fromStart: Boolean = false,
                             dim: Boolean = true, containerColor: Color = PlayerPanelColor.copy(alpha = .97f),
                             contentColor: Color = Color.White, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(enabled = visible, onBack = onDismiss)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = maxOf(maxWidth * .5f, 340.dp).coerceAtMost(maxWidth)
        // dim = false keeps the picture at full brightness; the transparent layer still closes on a tap.
        AnimatedVisibility(visible, enter = fadeIn(tween(200)), exit = fadeOut(tween(180))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dim) .38f else 0f))
                .testTag("${tag}_scrim")
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
        }
        val offscreen: (Int) -> Int = if (fromStart) { width -> -width } else { width -> width }
        AnimatedVisibility(visible, Modifier.align(if (fromStart) Alignment.CenterStart else Alignment.CenterEnd),
            enter = slideInHorizontally(tween(240), offscreen), exit = slideOutHorizontally(tween(200), offscreen)) {
            Column(Modifier.width(panelWidth).fillMaxHeight().testTag(tag)
                .clip(if (fromStart) RoundedCornerShape(topEnd = 18.dp, bottomEnd = 18.dp)
                    else RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
                .background(containerColor)
                // Taps on the panel's own blank space must not reach the dimmed picture behind it.
                .pointerInput(Unit) { detectTapGestures { } }
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                    .only((if (fromStart) WindowInsetsSides.Start else WindowInsetsSides.End) + WindowInsetsSides.Vertical))
                .padding(start = if (fromStart) 20.dp else 22.dp, end = if (fromStart) 22.dp else 20.dp, top = 22.dp, bottom = 16.dp)) {
                CompositionLocalProvider(LocalContentColor provides contentColor) { content() }
            }
        }
    }
}

/** Keep the picture visible and intercept outside taps without putting a second window over the player. */
@Composable
internal fun PlayerControlPopup(
    visible: Boolean, anchor: Rect, origin: Offset, landscape: Boolean, tag: String, onDismiss: () -> Unit,
    side: Boolean = false, centerOnAnchor: Boolean = false, pivotX: Float = .88f, content: @Composable () -> Unit,
) {
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
        val reveal = transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) tween(210, easing = LinearOutSlowInEasing)
                else tween(155, easing = FastOutLinearInEasing)
            },
            label = "${tag}_popup",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        BackHandler(enabled = visible, onBack = onDismiss)
        BoxWithConstraints(Modifier.fillMaxSize().imePadding()) {
            val safe = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
            val density = LocalDensity.current
            // Outside taps dismiss the card. Keep the bottom controls available for direct switches.
            val controlsHeight = maxHeight - with(density) { (anchor.bottom - origin.y).toDp() }
            Box(Modifier.fillMaxSize().padding(bottom = controlsHeight.coerceIn(0.dp, maxHeight))
                .testTag("${tag}_scrim").pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
            val aboveControls = maxHeight - with(density) { (anchor.top - origin.y).toDp() } + 6.dp
            val width = when {
                side || centerOnAnchor -> 152.dp
                landscape -> 282.dp
                else -> 328.dp
            }
            val position = if (side && (landscape || maxHeight - aboveControls < 320.dp)) {
                Modifier.align(Alignment.CenterEnd).windowInsetsPadding(safe)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            } else {
                val end = if (centerOnAnchor) {
                    val direction = LocalLayoutDirection.current
                    val centerX = with(density) { (anchor.center.x - origin.x).toDp() }
                    val distance = if (direction == LayoutDirection.Ltr) maxWidth - centerX else centerX
                    (distance - safe.asPaddingValues().calculateEndPadding(direction) - width / 2).coerceAtLeast(12.dp)
                } else 12.dp
                Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(start = 12.dp, end = end, top = 8.dp,
                        bottom = aboveControls.coerceIn(8.dp, maxOf(8.dp, maxHeight - 222.dp)))
            }
            Box(position.width(width).graphicsLayer {
                val progress = reveal.value
                transformOrigin = TransformOrigin(pivotX, 1f)
                scaleX = .94f + .06f * progress
                scaleY = scaleX
                translationY = 9.dp.toPx() * (1f - progress)
                alpha = progress
            }.clip(PlayerOverlayShape).background(PlayerOverlayColor)
                .border(1.dp, Color.White.copy(alpha = .13f), PlayerOverlayShape)
                .pointerInput(Unit) { detectTapGestures { } }
                .testTag("${tag}_list")) {
                content()
            }
        }
    }
}

@Composable
internal fun PlaybackQualityOptions(current: String, onSelect: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(10.dp)) {
        Text("清晰度", color = Color.White.copy(alpha = .75f), fontWeight = FontWeight.Medium, fontSize = 13.sp,
            modifier = Modifier.padding(start = 11.dp, top = 4.dp, bottom = 8.dp))
        MoreQualityOrder.forEach { quality ->
            val isSelected = current == quality
            val label = playbackQualityLabel(quality)
            Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(if (isSelected) PlayerOverlayAccent.copy(alpha = .12f) else Color.Transparent)
                .testTag("player_quality_${quality.ifEmpty { "auto" }}")
                .semantics { selected = isSelected; contentDescription = "${label}清晰度" }
                .clickable { onSelect(quality) }.padding(horizontal = 11.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(label.uppercase(), modifier = Modifier.weight(1f),
                    color = if (isSelected) PlayerOverlayAccent else Color.White, fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                if (isSelected) Icon(AppIcons.Check, null, tint = PlayerOverlayAccent, modifier = Modifier.size(17.dp))
            }
        }
    }
}
