// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt

private val firstTick = (PlaybackSpeedRange.start / PlaybackSpeedStep).roundToInt()
private val lastTick = (PlaybackSpeedRange.endInclusive / PlaybackSpeedStep).roundToInt()
private val rulerLabels = (firstTick..lastTick step 25).associateWith { playbackSpeedLabel(it * PlaybackSpeedStep) }
private val tickSpacing = 2.6.dp

/** A tap selects the mark under the finger. A drag moves the scale past a stationary needle. */
@Composable
internal fun PlaybackSpeedRuler(
    speed: Float,
    onPreview: (Float) -> Unit,
    onCommit: (Float) -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val current by rememberUpdatedState(speed)
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
    val cancelPreview by rememberUpdatedState(onCancel)
    val labelSize = with(LocalDensity.current) { 11.sp.toDp() }
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = Paint.Align.CENTER
        }
    }
    Canvas(
        modifier.fillMaxWidth().height(54.dp + labelSize).clipToBounds()
            .testTag("player_speed_slider")
            .semantics {
                contentDescription = "播放倍速"
                stateDescription = playbackSpeedLabel(speed)
                progressBarRangeInfo = ProgressBarRangeInfo(speed, PlaybackSpeedRange, lastTick - firstTick - 1)
                setProgress { target ->
                    val value = normalizedPlaybackSpeed(target.coerceIn(PlaybackSpeedRange))
                    if (value == null || value == current) return@setProgress false
                    commit(value)
                    true
                }
            }
            .pointerInput(Unit) {
                val pixelsPerStep = tickSpacing.toPx()
                val slop = viewConfiguration.touchSlop
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val initial = current
                    var dragging = false
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.singleOrNull() ?: break
                            if (change.id != down.id || change.isConsumed) break
                            val delta = change.position - down.position
                            if (!dragging) {
                                if (abs(delta.y) > slop && abs(delta.y) >= abs(delta.x)) break
                                dragging = abs(delta.x) > slop
                            }
                            if (!dragging && change.pressed) continue
                            change.consume()
                            val distance = if (dragging) -delta.x else change.position.x - size.width / 2f
                            val next = initial + distance / pixelsPerStep * PlaybackSpeedStep
                            val value = normalizedPlaybackSpeed(next.coerceIn(PlaybackSpeedRange)) ?: break
                            if (!change.pressed) {
                                dragging = false
                                commit(value)
                                break
                            }
                            preview(value)
                        }
                    } finally {
                        if (dragging) cancelPreview()
                    }
                }
            },
    ) {
        if (size.isEmpty()) return@Canvas
        val baseline = 34.dp.toPx()
        val spacing = tickSpacing.toPx()
        val selected = speed / PlaybackSpeedStep
        val fadeWidth = size.width * .10f
        paint.textSize = labelSize.toPx()
        drawIntoCanvas { canvas ->
            for (tick in firstTick..lastTick step 5) {
                val x = center.x + (tick - selected) * spacing
                if (x !in 0f..size.width) continue
                val fade = (minOf(x, size.width - x) / fadeWidth).coerceIn(0f, 1f)
                val label = rulerLabels[tick]
                val height = when {
                    label != null -> 29.dp
                    tick % 10 == 0 -> 18.dp
                    else -> 11.dp
                }
                val opacity = if (label != null) .75f else if (tick % 10 == 0) .52f else .38f
                drawLine(Color.White, Offset(x, baseline - height.toPx()), Offset(x, baseline),
                    strokeWidth = if (label != null) 2.dp.toPx() else 1.5.dp.toPx(),
                    cap = StrokeCap.Round, alpha = fade * opacity)
                if (label != null) {
                    paint.alpha = (255 * fade * opacity).roundToInt()
                    canvas.nativeCanvas.drawText(label, x, size.height - 9.dp.toPx() - paint.descent(), paint)
                }
            }
        }
        val top = 2.dp.toPx()
        drawLine(PlayerOverlayAccent, Offset(center.x, top), Offset(center.x, baseline + 3.dp.toPx()),
            strokeWidth = 3.dp.toPx(), cap = StrokeCap.Round)
        drawPath(Path().apply {
            moveTo(center.x - 6.dp.toPx(), top)
            lineTo(center.x + 6.dp.toPx(), top)
            lineTo(center.x, top + 8.dp.toPx())
            close()
        }, PlayerOverlayAccent)
    }
}
