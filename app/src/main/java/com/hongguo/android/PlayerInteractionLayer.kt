package com.hongguo.android

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.ui.input.pointer.positionChangeIgnoreConsumed
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

/** Fingers moving apart turn the clean screen on, together off; null until the pinch is clear. */
internal fun pinchCleanScreen(scale: Float): Boolean? = when {
    scale >= 1.18f -> true
    scale <= .85f -> false
    else -> null
}

/** The phases of a sideways drag across the picture. */
internal enum class SeekDragPhase { START, MOVE, END, CANCEL }

internal sealed interface LandscapeEpisodeDrag {
    data class Start(val translation: Float) : LandscapeEpisodeDrag
    data class Move(val translation: Float) : LandscapeEpisodeDrag
    data class Release(val translation: Float, val direction: Int) : LandscapeEpisodeDrag
    data object Cancel : LandscapeEpisodeDrag
}

/** A drag across the full width moves through the whole episode, or through this much of a longer one. */
internal const val DragSeekSpanMillis = 180_000L

/**
 * Where a sideways drag of [fraction] of the width (negative to the left) lands, from where the drag began; held a
 * second short of the end. Null without a known duration.
 */
internal fun dragSeekTarget(startMs: Long, durationMs: Long, fraction: Float): Long? {
    if (durationMs <= 0) return null
    val span = durationMs.coerceAtMost(DragSeekSpanMillis)
    return (startMs + (span * fraction.toDouble()).toLong()).coerceIn(0, (durationMs - 1_000).coerceAtLeast(0))
}

/**
 * A seek drag may begin only away from the top and bottom edges: a finger landing there is usually pulling the
 * notification shade or making the system home/back gesture (issue #3: pulling the shade moved the progress).
 */
internal fun seekDragMayStart(downY: Float, height: Float, topEdge: Float, bottomEdge: Float): Boolean =
    height > 0f && downY >= topEdge && downY <= height - bottomEdge

/** A clearly sideways movement (not a diagonal page swipe). */
internal fun isSidewaysDrag(dx: Float, dy: Float): Boolean = kotlin.math.abs(dx) >= 2f * kotlin.math.abs(dy)

/**
 * Sits above the pager and sees every pointer first: once a second finger lands, the gesture belongs to the pinch, so
 * neither the page swipe nor the tap and hold below react, including to the finger left down after the other lifts.
 */
internal fun Modifier.playerPinch(enabled: Boolean, onDecided: (Boolean) -> Unit): Modifier = pointerInput(enabled) {
    if (!enabled) return@pointerInput
    awaitEachGesture {
        var startSpan = 0f
        var decided = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            val pressed = event.changes.filter { it.pressed }
            if (pressed.size >= 2) {
                val span = (pressed[0].position - pressed[1].position).getDistance()
                if (startSpan == 0f) startSpan = span
                else if (!decided && startSpan > 0f) pinchCleanScreen(span / startSpan)?.let {
                    decided = true
                    onDecided(it)
                }
            }
            if (startSpan != 0f) event.changes.forEach { it.consume() }
        } while (event.changes.any { it.pressed })
    }
}

/**
 * Put below the player's buttons/seek bar. The seek/sideways handler comes before the tap detector in the modifier
 * chain, so its Final-pass consumption reaches the tap detector but not the pager above. A vertical drag cancels the tap detector before its
 * long-press timeout, so the surrounding VerticalPager still owns normal episode swipes.
 * enabled controls both touch and accessibility clicks; a paused player can keep this layer
 * enabled and decide whether to accept a hold in its callback without losing tap-to-resume.
 * Taps report where they landed as a fraction of the width. With [onDoubleTap] set, a single tap waits out the
 * double-tap timeout before it fires.
 * A deliberate sideways swipe seeks without first holding. Once a long press starts 2×, movement belongs to
 * that hold until release and cannot become a seek or a landscape adjustment. Vertical portrait swipes still
 * belong to the episode pager. A drag that starts sideways but turns into a clear portrait episode swipe
 * cancels the seek preview and switches on release. Landscape swipes follow the user's gesture settings.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerInteractionLayer(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onTap: (Float) -> Unit,
    onHoldSpeedChange: (Boolean) -> Unit,
    /** 长按后继续下滑时回调，用于锁定或解除加速。 */
    onHoldSwipeDown: (() -> Unit)? = null,
    tapLabel: String = "播放或暂停",
    onDoubleTap: ((Float) -> Unit)? = null,
    /** The screen-reader click; a tap in the middle by default. */
    onAccessibilityClick: (() -> Unit)? = null,
    /** Named screen-reader actions for what only gestures do, such as skipping or the clean screen. */
    accessibilityActions: List<Pair<String, () -> Unit>> = emptyList(),
    onSeekDrag: ((SeekDragPhase, Float) -> Boolean)? = null,
    /** Non-null in landscape full screen: enables configurable vertical zones and direct horizontal gestures. */
    landscapeGestures: PlayerGestureSettings? = null,
    onLandscapeVerticalDrag: ((LandscapeGestureKind, LandscapeDragPhase, Float) -> Boolean)? = null,
    onEpisodeChange: ((Int) -> Unit)? = null,
    onLandscapeEpisodeDrag: ((LandscapeEpisodeDrag) -> Boolean)? = null,
    available: Boolean = true,
    content: @Composable () -> Unit = {},
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val haptics = LocalHapticFeedback.current
    val currentTap by rememberUpdatedState(onTap)
    val currentDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentAccessibilityClick by rememberUpdatedState(onAccessibilityClick)
    val currentHoldChange by rememberUpdatedState(onHoldSpeedChange)
    val currentHoldSwipeDown by rememberUpdatedState(onHoldSwipeDown)
    val currentEnabled by rememberUpdatedState(enabled)
    val currentSeekDrag by rememberUpdatedState(onSeekDrag)
    val currentLandscapeGestures by rememberUpdatedState(landscapeGestures)
    val currentLandscapeVerticalDrag by rememberUpdatedState(onLandscapeVerticalDrag)
    val currentEpisodeChange by rememberUpdatedState(onEpisodeChange)
    val currentLandscapeEpisodeDrag by rememberUpdatedState(onLandscapeEpisodeDrag)
    val hasLandscapeGestures = landscapeGestures != null
    // Status bar / gesture areas, measured even while the bars are hidden in full screen.
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    val topInset = maxOf(WindowInsets.statusBarsIgnoringVisibility.getTop(density), WindowInsets.systemGestures.getTop(density))
    val bottomInset = maxOf(WindowInsets.navigationBarsIgnoringVisibility.getBottom(density),
        WindowInsets.systemGestures.getBottom(density))
    val leftInset = WindowInsets.systemGestures.getLeft(density, layoutDirection)
    val rightInset = WindowInsets.systemGestures.getRight(density, layoutDirection)
    val currentEdges by rememberUpdatedState(with(density) {
        SeekEdges(
            top = maxOf(topInset + 16.dp.toPx(), 48.dp.toPx()),
            bottom = maxOf(bottomInset + 8.dp.toPx(), 32.dp.toPx()),
            left = maxOf(leftInset.toFloat(), 20.dp.toPx()),
            right = maxOf(rightInset.toFloat(), 20.dp.toPx()),
        )
    })
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val currentWindowFocused by rememberUpdatedState(windowFocused)
    var foreground by remember(lifecycle) { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var holding by remember { mutableStateOf(false) }

    fun releaseHold() {
        if (holding) {
            holding = false
            currentHoldChange(false)
        }
    }

    DisposableEffect(lifecycle, enabled, available) {
        if (!available) return@DisposableEffect onDispose { }
        if (!enabled || !lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) releaseHold()
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> foreground = true
                Lifecycle.Event.ON_PAUSE, Lifecycle.Event.ON_STOP, Lifecycle.Event.ON_DESTROY -> {
                    foreground = false
                    releaseHold()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            releaseHold()
        }
    }

    val interaction = if (available) Modifier
        .semantics {
            role = Role.Button
            if (!enabled || !foreground) disabled()
            if (accessibilityActions.isNotEmpty())
                customActions = accessibilityActions.map { (label, action) -> CustomAccessibilityAction(label) { action(); true } }
            onClick(label = tapLabel) {
                if (currentEnabled && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    currentAccessibilityClick?.invoke() ?: currentTap(.5f)
                    true
                } else false
            }
        }
        .pointerInput(enabled, foreground, lifecycle, onSeekDrag != null, hasLandscapeGestures, !hasLandscapeGestures || windowFocused) {
            if (!enabled || !foreground || (onSeekDrag == null && !hasLandscapeGestures)) return@pointerInput
            var taken = false
            var dragged = 0f
            var activeLandscapeMode: LandscapeGestureKind? = null
            var landscapeDx = 0f
            var landscapeDy = 0f
            // A fast swipe may go straight from its first move to release. Preview the distance
            // beyond the threshold immediately, using the same offset for subsequent moves.
            fun initialSeekDistance(dx: Float, slop: Float): Float {
                val distance = dx - dx.coerceIn(-slop, slop)
                currentSeekDrag?.invoke(SeekDragPhase.MOVE, distance / size.width.coerceAtLeast(1))
                return distance
            }
            fun finish(phase: SeekDragPhase) {
                if (taken) currentSeekDrag?.invoke(phase, dragged / size.width.coerceAtLeast(1))
                taken = false
                dragged = 0f
            }
            fun finishLandscape(commit: Boolean, episodeRelease: LandscapeEpisodeDrag.Release? = null) {
                val mode = activeLandscapeMode ?: return
                activeLandscapeMode = null
                when (mode) {
                    LandscapeGestureKind.SWITCH_EPISODE -> {
                        currentLandscapeEpisodeDrag?.invoke(episodeRelease ?: LandscapeEpisodeDrag.Cancel)
                    }
                    LandscapeGestureKind.HORIZONTAL_SEEK -> {
                        val phase = if (commit) SeekDragPhase.END else SeekDragPhase.CANCEL
                        currentSeekDrag?.invoke(phase, landscapeDx / size.width.coerceAtLeast(1))
                    }
                    LandscapeGestureKind.BRIGHTNESS, LandscapeGestureKind.VOLUME -> {
                        val phase = if (commit) LandscapeDragPhase.END else LandscapeDragPhase.CANCEL
                        currentLandscapeVerticalDrag?.invoke(mode, phase, landscapeDy)
                    }
                }
                landscapeDx = 0f
                landscapeDy = 0f
            }
            try {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val allowedToStart = if (hasLandscapeGestures) {
                        landscapeGestureMayStart(
                            down.position.x, down.position.y,
                            size.width.toFloat(), size.height.toFloat(),
                            currentEdges.left, currentEdges.right, currentEdges.top, currentEdges.bottom,
                        )
                    } else {
                        seekDragMayStart(down.position.y, size.height.toFloat(), currentEdges.top, currentEdges.bottom)
                    }
                    if (!allowedToStart) return@awaitEachGesture
                    val episodeVelocity = currentLandscapeGestures?.takeIf {
                        it.leftVertical == LandscapeVerticalGesture.SWITCH_EPISODE ||
                            it.middleVertical == LandscapeVerticalGesture.SWITCH_EPISODE ||
                            it.rightVertical == LandscapeVerticalGesture.SWITCH_EPISODE
                    }?.let { VelocityTracker().apply { addPointerInputChange(down) } }
                    // Leave room for a short sideways arc before a portrait episode swipe.
                    val seekSlop = maxOf(32.dp.toPx(), viewConfiguration.touchSlop * 4f)
                    var swipedSideways = false
                    var landscapeDismissed = false
                    while (true) {
                        val event = awaitPointerEvent()
                        if (hasLandscapeGestures && event.changes.count { it.pressed } > 1) {
                            finishLandscape(commit = false)
                            finish(SeekDragPhase.CANCEL)
                            break
                        }
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        episodeVelocity?.addPointerInputChange(change)
                        if (!change.pressed) {
                            // Android can deliver cancellation as a consumed up event.
                            val canCommit = currentWindowFocused &&
                                !change.isConsumed && currentEnabled && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                            if (hasLandscapeGestures) {
                                val release = if (activeLandscapeMode == LandscapeGestureKind.SWITCH_EPISODE && canCommit) {
                                    val translation = change.position.y - down.position.y
                                    LandscapeEpisodeDrag.Release(translation, landscapeEpisodeDirection(
                                        translation, episodeVelocity?.calculateVelocity()?.y ?: 0f, size.height.toFloat(),
                                    ))
                                } else null
                                finishLandscape(commit = canCommit, episodeRelease = release)
                            } else if (taken) {
                                val moved = change.position - down.position
                                val verticalTravel = kotlin.math.abs(moved.y)
                                // The preview has already claimed the drag, so the pager cannot take over mid-gesture.
                                // Require a clear, substantial vertical turn before requesting one episode change.
                                val episodeSwipe = verticalTravel >= maxOf(seekSlop, size.height / 8f) &&
                                    verticalTravel >= kotlin.math.abs(moved.x) * 1.5f
                                val seekConfirmed = canCommit && isSidewaysDrag(moved.x, moved.y)
                                finish(if (seekConfirmed) SeekDragPhase.END else SeekDragPhase.CANCEL)
                                if (canCommit && episodeSwipe) currentEpisodeChange?.invoke(if (moved.y < 0f) 1 else -1)
                            }
                            break
                        }
                        // Long press owns the rest of this gesture, including sideways/vertical drift.
                        if (holding) continue
                        if (change.isConsumed) {
                            finishLandscape(commit = false)
                            finish(SeekDragPhase.CANCEL)
                            break
                        }
                        val currentMode = activeLandscapeMode
                        if (currentMode != null) {
                            val delta = change.positionChangeIgnoreConsumed()
                            change.consume()
                            when (currentMode) {
                                LandscapeGestureKind.SWITCH_EPISODE -> currentLandscapeEpisodeDrag?.invoke(
                                    LandscapeEpisodeDrag.Move(change.position.y - down.position.y),
                                )
                                LandscapeGestureKind.HORIZONTAL_SEEK -> {
                                    landscapeDx += delta.x
                                    currentSeekDrag?.invoke(SeekDragPhase.MOVE, landscapeDx / size.width.coerceAtLeast(1))
                                }
                                LandscapeGestureKind.BRIGHTNESS, LandscapeGestureKind.VOLUME -> {
                                    landscapeDy += delta.y
                                    currentLandscapeVerticalDrag?.invoke(currentMode, LandscapeDragPhase.MOVE, landscapeDy)
                                }
                            }
                            continue
                        }
                        if (taken) {
                            dragged += change.positionChangeIgnoreConsumed().x
                            change.consume()
                            currentSeekDrag?.invoke(SeekDragPhase.MOVE, dragged / size.width.coerceAtLeast(1))
                            continue
                        }
                        if (hasLandscapeGestures) {
                            if (landscapeDismissed) {
                                change.consume()
                                continue
                            }
                            val moved = change.position - down.position
                            val slop = viewConfiguration.touchSlop
                            if (kotlin.math.abs(moved.x) > slop || kotlin.math.abs(moved.y) > slop) {
                                val settings = currentLandscapeGestures
                                val kind = if (settings != null) {
                                    resolveLandscapeGestureKind(down.position.x, size.width.toFloat(), moved.x, moved.y, settings)
                                } else null
                                val canStart = currentWindowFocused && currentEnabled &&
                                    lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                when (kind) {
                                    LandscapeGestureKind.SWITCH_EPISODE -> {
                                        if (canStart && currentLandscapeEpisodeDrag?.invoke(LandscapeEpisodeDrag.Start(moved.y)) == true)
                                            activeLandscapeMode = kind
                                        else landscapeDismissed = true
                                        change.consume()
                                    }
                                    LandscapeGestureKind.HORIZONTAL_SEEK -> {
                                        if (canStart && currentSeekDrag?.invoke(SeekDragPhase.START, 0f) == true) {
                                            activeLandscapeMode = LandscapeGestureKind.HORIZONTAL_SEEK
                                            landscapeDx = initialSeekDistance(moved.x, slop)
                                            change.consume()
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        } else {
                                            landscapeDismissed = true
                                            change.consume()
                                        }
                                    }
                                    LandscapeGestureKind.BRIGHTNESS, LandscapeGestureKind.VOLUME -> {
                                        if (canStart && currentLandscapeVerticalDrag?.invoke(kind, LandscapeDragPhase.START, 0f) == true) {
                                            activeLandscapeMode = kind
                                            landscapeDy = 0f
                                            change.consume()
                                        } else {
                                            landscapeDismissed = true
                                            change.consume()
                                        }
                                    }
                                    null -> {
                                        landscapeDismissed = true
                                        change.consume()
                                    }
                                }
                            }
                            continue
                        }
                        if (onSeekDrag == null) continue
                        val moved = change.position - down.position
                        val sideways = isSidewaysDrag(moved.x, moved.y)
                        if (kotlin.math.abs(moved.x) <= seekSlop || !sideways) {
                            // Cancel taps/holds, but let the pager see the movement before the Final pass.
                            if (!swipedSideways && kotlin.math.abs(moved.x) > viewConfiguration.touchSlop && sideways)
                                swipedSideways = true
                            if (swipedSideways) {
                                awaitPointerEvent(PointerEventPass.Final).changes
                                    .firstOrNull { it.id == down.id }?.consume()
                            }
                            continue
                        }
                        taken = currentWindowFocused && currentEnabled &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                            currentSeekDrag?.invoke(SeekDragPhase.START, 0f) == true
                        // Even a rejected swipe must cancel the tap detector.
                        change.consume()
                        if (!taken) break
                        dragged = initialSeekDistance(moved.x, seekSlop)
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                }
            } finally {
                finishLandscape(commit = false)
                finish(SeekDragPhase.CANCEL)
            }
        }
        .pointerInput(enabled, foreground, lifecycle, onHoldSwipeDown != null) {
            // 独立监听，任意位置长按都有效；Initial 阶段抢在 tap 检测前读取位移。
            if (!enabled || !foreground || onHoldSwipeDown == null) return@pointerInput
            val holdSwipeDistance = 56.dp.toPx()
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                var fired = false
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) break
                    // 仅在长按已建立后生效。
                    if (!holding) continue
                    // 消费事件，避免被 pager 当成翻页。
                    change.consume()
                    if (!fired && change.position.y - down.position.y > holdSwipeDistance) {
                        fired = true
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        currentHoldSwipeDown?.invoke()
                    }
                }
            }
        }
        .pointerInput(enabled, foreground, lifecycle, onDoubleTap != null) {
            if (!enabled || !foreground) return@pointerInput
            try {
                detectTapGestures(
                    onPress = {
                        try { tryAwaitRelease() }
                        finally { releaseHold() }
                    },
                    onDoubleTap = if (onDoubleTap == null) null else { position ->
                        if (currentEnabled && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            currentDoubleTap?.invoke(position.x / size.width.coerceAtLeast(1))
                    },
                    onTap = { position ->
                        if (currentEnabled && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED))
                            currentTap(position.x / size.width.coerceAtLeast(1))
                    },
                    onLongPress = { position ->
                        if (currentEnabled &&
                            lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !holding) {
                            holding = true
                            // A short buzz confirms that holding switched to 2×.
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            currentHoldChange(true)
                        }
                    },
                )
            } finally {
                releaseHold()
            }
        } else Modifier
    Box(modifier.fillMaxSize().then(interaction)) { content() }
}

/** The edge bands, in pixels, where the system's own edge gestures start. */
private data class SeekEdges(val top: Float, val bottom: Float, val left: Float, val right: Float)
