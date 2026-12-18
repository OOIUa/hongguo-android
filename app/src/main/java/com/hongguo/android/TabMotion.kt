package com.hongguo.android

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sin

/**
 * Tab bounds measured inside one row, so a single indicator can glide from the old tab to the new one instead of
 * switching on and off under each label. Tabs report themselves with [tabAnchor]; the row draws with
 * [slidingIndicator] or [slidingPill]. Positions are read live, so labels that change size while animating are followed.
 */
@Stable
internal class TabIndicatorState {
    internal val bounds = mutableStateMapOf<Any, Pair<Float, Float>>()
}

@Composable
internal fun rememberTabIndicator(): TabIndicatorState = remember { TabIndicatorState() }

/** Marks a direct child of the row as the tab for [key]. */
internal fun Modifier.tabAnchor(state: TabIndicatorState, key: Any): Modifier = onPlaced { coordinates ->
    val left = coordinates.positionInParent().x
    val width = coordinates.size.width.toFloat()
    if (state.bounds[key] != left to width) state.bounds[key] = left to width
}

/** Left and width of the indicator, travelling from where it was towards [selected]'s live bounds. */
@Composable
private fun rememberIndicatorTrack(state: TabIndicatorState, selected: Any): IndicatorTrack {
    val track = remember { IndicatorTrack(state, selected) }
    LaunchedEffect(selected) {
        if (track.target == selected) return@LaunchedEffect
        // Start from wherever the indicator is drawn now, so a quick second tap does not jump.
        track.current()?.let { (left, width) -> track.fromLeft = left; track.fromWidth = width }
        track.target = selected
        track.progress.snapTo(0f)
        track.progress.animateTo(1f, spring(dampingRatio = .78f, stiffness = Spring.StiffnessMediumLow))
    }
    return track
}

@Stable
private class IndicatorTrack(private val state: TabIndicatorState, var target: Any) {
    val progress = Animatable(1f)
    var fromLeft = Float.NaN
    var fromWidth = Float.NaN

    fun current(): Pair<Float, Float>? {
        val (toLeft, toWidth) = state.bounds[target] ?: return null
        val t = progress.value
        if (fromLeft.isNaN() || t >= 1f) return toLeft to toWidth
        return (fromLeft + (toLeft - fromLeft) * t) to (fromWidth + (toWidth - fromWidth) * t)
    }

    /** 0 at rest, up to 1 halfway through a move: lets an underline stretch while it travels. */
    fun stretch(): Float = if (fromLeft.isNaN()) 0f else sin(PI * progress.value.coerceIn(0f, 1f)).toFloat()
}

/**
 * Short underline under the selected tab that slides (and briefly stretches) between tabs.
 * [width] null spans the whole tab; [bottom] lifts it from the row's bottom edge.
 */
@Composable
internal fun Modifier.slidingIndicator(state: TabIndicatorState, selected: Any, color: Color,
                                        width: Dp? = 18.dp, height: Dp = 3.dp, bottom: Dp = 0.dp): Modifier {
    val track = rememberIndicatorTrack(state, selected)
    return drawBehind {
        val (left, tabWidth) = track.current() ?: return@drawBehind
        val base = width?.toPx() ?: tabWidth
        val w = base * (1f + .7f * track.stretch())
        val h = height.toPx()
        drawRoundRect(color, topLeft = Offset(left + (tabWidth - w) / 2f, size.height - h - bottom.toPx()),
            size = Size(w, h), cornerRadius = CornerRadius(h / 2f))
    }
}

/**
 * Short underline that tracks a pager's live fractional position inside [drawBehind],
 * gliding continuously under the finger during swipes and stretching gently mid-transition.
 */
internal fun Modifier.pagerSlidingIndicator(
    state: TabIndicatorState,
    keys: List<Any>,
    position: () -> Float,
    color: Color,
    width: Dp? = 18.dp,
    height: Dp = 3.dp,
    bottom: Dp = 0.dp,
): Modifier = drawBehind {
    if (keys.isEmpty()) return@drawBehind
    val p = position().coerceIn(0f, keys.lastIndex.toFloat())
    val fromIndex = floor(p).toInt().coerceIn(0, keys.lastIndex)
    val toIndex = ceil(p).toInt().coerceIn(0, keys.lastIndex)
    val fromBounds = state.bounds[keys[fromIndex]] ?: return@drawBehind
    val toBounds = state.bounds[keys[toIndex]] ?: fromBounds
    val frac = (p - fromIndex).coerceIn(0f, 1f)
    val left = fromBounds.first + (toBounds.first - fromBounds.first) * frac
    val tabWidth = fromBounds.second + (toBounds.second - fromBounds.second) * frac
    val stretch = sin(PI * frac).toFloat()
    val base = width?.toPx() ?: tabWidth
    val w = base * (1f + .7f * stretch)
    val h = height.toPx()
    drawRoundRect(
        color = color,
        topLeft = Offset(left + (tabWidth - w) / 2f, size.height - h - bottom.toPx()),
        size = Size(w, h),
        cornerRadius = CornerRadius(h / 2f),
    )
}

/** Filled capsule behind the selected segment of a segmented control, sliding between segments. */
@Composable
internal fun Modifier.slidingPill(state: TabIndicatorState, selected: Any, color: Color, corner: Dp,
                                  vertical: Dp = 0.dp, border: Color? = null): Modifier {
    val track = rememberIndicatorTrack(state, selected)
    return drawBehind {
        val (left, w) = track.current() ?: return@drawBehind
        val inset = vertical.toPx()
        val h = size.height - inset * 2
        drawRoundRect(color, topLeft = Offset(left, inset), size = Size(w, h),
            cornerRadius = CornerRadius(corner.toPx()))
        if (border != null) {
            val stroke = 1.dp.toPx()
            val half = stroke / 2
            drawRoundRect(border, topLeft = Offset(left + half, inset + half),
                size = Size(w - stroke, h - stroke), cornerRadius = CornerRadius((corner.toPx() - half).coerceAtLeast(0f)),
                style = Stroke(stroke))
        }
    }
}

/** Label colour easing between idle and selected. */
@Composable
internal fun animatedTabColor(selected: Boolean, on: Color, off: Color): State<Color> =
    animateColorAsState(if (selected) on else off, tween(200), label = "tab_label_color")

/** Label size growing into the selected size, so the row reflows smoothly rather than jumping. */
@Composable
internal fun animatedTabSize(selected: Boolean, on: TextUnit, off: TextUnit): TextUnit {
    val size by animateFloatAsState(if (selected) on.value else off.value,
        spring(dampingRatio = .8f, stiffness = Spring.StiffnessMediumLow), label = "tab_label_size")
    return size.sp
}

/** Measure at full size and scale about the centre so the other home tabs stay in place. */
@Composable
internal fun HomeFeedLabel(
    feed: HomeFeed, selected: Boolean, color: Color, selectedSize: TextUnit, selectedWeight: FontWeight,
    style: TextStyle = LocalTextStyle.current,
) {
    val idleScale = with(LocalDensity.current) { 15.sp.toPx() / selectedSize.toPx() }
    val scale by animateFloatAsState(if (selected) 1f else idleScale,
        spring(dampingRatio = .8f, stiffness = Spring.StiffnessMediumLow), label = "home_tab_scale")
    Text(feed.channelLabel, Modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        color = color, fontSize = selectedSize, fontWeight = if (selected) selectedWeight else FontWeight.Medium,
        style = style, maxLines = 1)
}

/** Left-to-right order shared by the home tabs and horizontal swipes. */
internal val HomeFeedOrder = listOf(HomeFeed.LIVE_ACTION, HomeFeed.COMIC, HomeFeed.GUESS)

@Composable
internal fun Modifier.revealSelectedHomeFeed(selected: Boolean): Modifier {
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(selected) {
        if (selected) requester.bringIntoView()
    }
    return bringIntoViewRequester(requester)
}

/** Returns the adjacent home channel for a horizontal swipe (`deltaX > 0` drags right -> previous tab). */
internal fun adjacentHomeFeed(current: HomeFeed, deltaX: Float): HomeFeed? {
    val index = HomeFeedOrder.indexOf(current)
    if (index < 0 || deltaX == 0f) return null
    val next = if (deltaX > 0f) index - 1 else index + 1
    return HomeFeedOrder.getOrNull(next)
}

internal fun Modifier.homeFeedSwipe(
    current: HomeFeed,
    enabled: Boolean = true,
    onSwitch: (HomeFeed) -> Unit,
): Modifier = channelSwipe(
    enabled = enabled,
    canStart = { adjacentHomeFeed(current, it) != null },
    onSwitch = { adjacentHomeFeed(current, it)?.let(onSwitch) },
)

/**
 * Child scrollers get first refusal on the Main pass. Leave edge gestures, vertical scrolling and
 * multi-touch alone. Report a signed page offset while dragging, and commit at most one channel on up.
 */
internal fun Modifier.channelSwipe(
    enabled: Boolean,
    canStart: (Float) -> Boolean = { true },
    onDrag: ((Float) -> Unit)? = null,
    onSwitch: (Float) -> Unit,
): Modifier = composed {
    val latestCanStart by rememberUpdatedState(canStart)
    val latestEnabled by rememberUpdatedState(enabled)
    val latestDrag by rememberUpdatedState(onDrag)
    val latestSwitch by rememberUpdatedState(onSwitch)
    pointerInput(Unit) {
        val touchSlop = viewConfiguration.touchSlop
        val edgeMarginPx = 20.dp.toPx()
        val distanceThresholdPx = 64.dp.toPx()
        val flingDistancePx = 32.dp.toPx()
        val flingVelocityPx = 650f
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (!latestEnabled) return@awaitEachGesture
            val width = size.width.toFloat()
            if (width > edgeMarginPx * 3f && (down.position.x < edgeMarginPx || down.position.x > width - edgeMarginPx)) {
                return@awaitEachGesture
            }
            val pointerId = down.id
            val velocityTracker = VelocityTracker()
            velocityTracker.addPointerInputChange(down)
            var totalDx = 0f
            var totalDy = 0f
            var lockedHorizontal = false
            try {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Main)
                    val change = event.changes.singleOrNull() ?: return@awaitEachGesture
                    if (change.id != pointerId || !latestEnabled) return@awaitEachGesture
                    velocityTracker.addPointerInputChange(change)
                    if (!change.pressed) break
                    if (change.isConsumed && !lockedHorizontal) return@awaitEachGesture
                    val delta = change.positionChange()
                    totalDx += delta.x
                    totalDy += delta.y
                    if (!lockedHorizontal) {
                        if (abs(totalDy) > touchSlop && abs(totalDy) >= abs(totalDx)) return@awaitEachGesture
                        if (abs(totalDx) <= touchSlop || abs(totalDx) <= abs(totalDy) * 1.5f) continue
                        if (!latestCanStart(totalDx)) return@awaitEachGesture
                        lockedHorizontal = true
                    }
                    change.consume()
                    latestDrag?.invoke((totalDx / (2f * distanceThresholdPx)).coerceIn(-1f, 1f))
                }
                if (!lockedHorizontal) return@awaitEachGesture
                val vx = velocityTracker.calculateVelocity().x
                val committed = abs(totalDx) >= distanceThresholdPx ||
                    (abs(totalDx) >= flingDistancePx && abs(vx) >= flingVelocityPx && (totalDx * vx) > 0f)
                if (committed) latestSwitch(totalDx)
            } finally {
                if (lockedHorizontal) latestDrag?.invoke(0f)
            }
        }
    }
}
