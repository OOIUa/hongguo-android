// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb

/** Leave the lower-right corner open so the badge stays legible against the picture. */
@Composable
internal fun DanmakuGlyph(
    enabled: Boolean,
    tint: Color,
    modifier: Modifier = Modifier,
    settings: Boolean = false,
) {
    Canvas(modifier) {
        scale(size.minDimension / 28f, pivot = Offset.Zero) {
            val frame = Path().apply {
                moveTo(14f, 21f)
                lineTo(6f, 21f)
                arcTo(Rect(2f, 13f, 10f, 21f), 90f, 90f, false)
                lineTo(2f, 7f)
                arcTo(Rect(2f, 3f, 10f, 11f), 180f, 90f, false)
                lineTo(18f, 3f)
                arcTo(Rect(14f, 3f, 22f, 11f), 270f, 90f, false)
                lineTo(22f, 13f)
            }
            drawPath(frame, tint, style = Stroke(width = 1.85f, cap = StrokeCap.Round))
            drawIntoCanvas { canvas ->
                val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                    color = tint.toArgb()
                    textSize = 12.4f
                    typeface = android.graphics.Typeface.DEFAULT_BOLD
                    textAlign = android.graphics.Paint.Align.CENTER
                }
                canvas.nativeCanvas.drawText("弹", 12f, 16.35f, paint)
            }
            val badge = Offset(21f, 20f)
            when {
                settings -> {
                    drawCircle(tint, radius = 4.1f, center = badge, style = Stroke(width = 2f))
                    repeat(6) { index ->
                        rotate(60f * index, pivot = badge) {
                            drawLine(tint, Offset(21f, 14f), Offset(21f, 15.5f), 2f, cap = StrokeCap.Round)
                        }
                    }
                    drawCircle(tint, radius = 1.25f, center = badge)
                }
                enabled -> {
                    drawCircle(tint, radius = 5.8f, center = badge)
                    val check = Path().apply {
                        moveTo(18f, 20f)
                        lineTo(20.1f, 22.1f)
                        lineTo(24f, 18f)
                    }
                    drawPath(check, Color(0xFF241913),
                        style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                else -> {
                    drawCircle(tint, radius = 5f, center = badge, style = Stroke(width = 1.8f))
                    drawLine(tint, Offset(17.5f, 23.5f), Offset(24.5f, 16.5f), 1.8f)
                }
            }
        }
    }
}
