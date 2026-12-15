// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

private val speedCoral = Color(0xFFFF966D)
private val speedTint = Color.White.copy(alpha = .08f)
private val speedInk = Color(0xFF271F1D)
private val rulerAccent = Color(0xFFCD4027)

@Composable
private fun SpeedReadout(selection: SpeedSelection, size: Int, color: Color) {
    val label = buildAnnotatedString {
        append(selection.label.removeSuffix("×"))
        withStyle(SpanStyle(fontSize = .68.em, fontWeight = FontWeight.Medium)) { append("×") }
    }
    Text(label, Modifier.testTag("player_speed_value"), color = color, fontWeight = FontWeight.Bold,
        fontSize = size.sp, letterSpacing = (-.03).em, maxLines = 1)
}

@Composable
internal fun GlassSpeedCard(selection: SpeedSelection, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 15.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Canvas(Modifier.size(16.dp)) {
                        val pen = 1.5.dp.toPx()
                        drawArc(speedCoral, 145f, 250f, false, Offset(pen, pen),
                            Size(size.width - 2 * pen, size.height - 2 * pen), style = Stroke(pen, cap = StrokeCap.Round))
                        drawLine(speedCoral, center, Offset(size.width * .69f, size.height * .33f), pen, StrokeCap.Round)
                    }
                    Text("播放倍速", fontSize = 13.sp, color = Color(0xDBFFFCEB), fontWeight = FontWeight.Medium)
                }
                SpeedReadout(selection, 36, Color.White)
            }
            Row(Modifier.clip(CircleShape).background(speedTint), verticalAlignment = Alignment.CenterVertically) {
                SpeedStep(selection, false, Modifier.width(50.dp))
                Spacer(Modifier.size(1.dp, 18.dp).background(Color.White.copy(alpha = .17f)))
                SpeedStep(selection, true, Modifier.width(50.dp))
            }
        }
        SpeedSlider(selection, Color.White, speedCoral, thumbColor = Color.White)
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (half in 1..6) {
                Text(playbackSpeedLabel(half / 2f), Modifier.widthIn(min = 26.dp), color = Color.White.copy(alpha = .72f),
                    textAlign = TextAlign.Center, fontSize = 11.sp, maxLines = 1)
            }
        }
        SpeedPresetRows(selection, "player_speed", Color.White, speedTint, speedCoral,
            selectedInk = speedInk, shape = RoundedCornerShape(13.dp), onDismiss = onDismiss)
    }
}

@Composable
internal fun RulerSpeedSheet(selection: SpeedSelection, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    val button = Modifier.width(64.dp).clip(CircleShape).background(Color(0x0D352019))
    Column(modifier.fillMaxWidth().padding(top = 6.dp, bottom = 18.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("播放倍速", Modifier.weight(1f), color = speedInk, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Box(Modifier.size(44.dp).clip(CircleShape).testTag("player_speed_done")
                .clickable(role = Role.Button, onClick = onDismiss), contentAlignment = Alignment.Center) {
                Text("完成", color = rulerAccent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            SpeedStep(selection, false, button, foreground = speedInk, showAmount = true)
            SpeedReadout(selection, if (LocalDensity.current.fontScale > 1.16f) 32 else 40, speedInk)
            SpeedStep(selection, true, button, foreground = speedInk, showAmount = true)
        }
        PlaybackSpeedRuler(selection.current, selection::preview, selection::commit, selection::cancel)
        Box(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp)) {
            SpeedPresetRows(selection, "player_speed", speedInk, Color(0x0D352019), rulerAccent,
                selectedInk = Color.White, shape = CircleShape, onDismiss = onDismiss)
        }
    }
}

@Composable
internal fun SideSpeedCard(selection: SpeedSelection, onDismiss: () -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val controlsHeight = (maxHeight - 66.dp).coerceIn(204.dp, 264.dp)
        Column(Modifier.verticalScroll(rememberScrollState()).padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("播放倍速", Modifier.weight(1f), fontSize = 12.sp, color = Color.White)
                SpeedReadout(selection, 21, speedCoral)
            }
            Row(Modifier.height(controlsHeight), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f).selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (preset in PlaybackSpeedPresets.asReversed()) {
                        val selected = selection.current == preset
                        Box(Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(15.dp))
                            .background(if (selected) speedCoral else speedTint)
                            .testTag("player_speed_$preset")
                            .selectable(selected, role = Role.RadioButton) {
                                selection.commit(preset)
                                onDismiss()
                            }, contentAlignment = Alignment.Center) {
                            Text(playbackSpeedLabel(preset), fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                color = if (selected) speedInk else Color.White, maxLines = 1)
                        }
                    }
                }
                Column(Modifier.width(46.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    val button = Modifier.size(44.dp).clip(CircleShape).background(speedTint)
                    SpeedStep(selection, true, button)
                    SideSpeedTrack(selection, Modifier.weight(1f).width(44.dp))
                    SpeedStep(selection, false, button)
                }
            }
        }
    }
}

internal fun speedAtVerticalPosition(y: Float, height: Float): Float {
    val fraction = (y / height.coerceAtLeast(1f)).coerceIn(0f, 1f)
    val speed = PlaybackSpeedRange.endInclusive - fraction * (PlaybackSpeedRange.endInclusive - PlaybackSpeedRange.start)
    return normalizedPlaybackSpeed(speed) ?: 1f
}

@Composable
private fun SideSpeedTrack(selection: SpeedSelection, modifier: Modifier) {
    val fraction = (selection.current - PlaybackSpeedRange.start) /
        (PlaybackSpeedRange.endInclusive - PlaybackSpeedRange.start)
    Box(modifier.clip(RoundedCornerShape(19.dp)).background(speedTint).testTag("player_speed_slider")
        .semantics(mergeDescendants = true) {
            contentDescription = "播放倍速"
            stateDescription = selection.label
            progressBarRangeInfo = ProgressBarRangeInfo(selection.current, PlaybackSpeedRange, 249)
            setProgress { value ->
                val speed = normalizedPlaybackSpeed(value.coerceIn(PlaybackSpeedRange))
                if (speed == null || speed == selection.current) return@setProgress false
                selection.commit(speed)
                true
            }
        }
        .pointerInput(selection) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                val height = size.height.toFloat()
                selection.preview(speedAtVerticalPosition(down.position.y, height))
                try {
                    while (true) {
                        val change = awaitPointerEvent().changes.singleOrNull() ?: break
                        if (change.id != down.id || change.isConsumed) break
                        change.consume()
                        val value = speedAtVerticalPosition(change.position.y, height)
                        if (!change.pressed) {
                            selection.commit(value)
                            break
                        }
                        selection.preview(value)
                    }
                } finally {
                    selection.cancel()
                }
            }
        }) {
        Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(fraction).background(speedCoral))
        Canvas(Modifier.matchParentSize()) {
            val margin = minOf(6.dp.toPx(), size.height / 2)
            val y = (size.height * (1f - fraction)).coerceIn(margin, size.height - margin)
            drawLine(Color.White, Offset(size.width * .24f, y), Offset(size.width * .76f, y),
                strokeWidth = 4.dp.toPx(), cap = StrokeCap.Round)
        }
        if (fraction < .80f) Text("3×", Modifier.align(Alignment.TopCenter).padding(top = 11.dp),
            fontSize = 11.sp, color = Color.White)
        if (fraction > .20f) Text("0.5×", Modifier.align(Alignment.BottomCenter).padding(bottom = 11.dp),
            fontSize = 11.sp, color = speedInk)
    }
}
