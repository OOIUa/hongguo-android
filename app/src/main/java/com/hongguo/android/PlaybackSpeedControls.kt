// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull

/** Keep the gesture independent of the persisted preference and the player's preview rate. */
internal class SpeedSelection(private val saved: State<Float>, private val select: State<(Float) -> Unit>) {
    var draft by mutableStateOf<Float?>(null)
        private set
    val current get() = draft ?: saved.value
    val label get() = playbackSpeedLabel(current)
    fun preview(value: Float) { draft = normalizedPlaybackSpeed(value) }
    fun cancel() { draft = null }
    fun commit(value: Float) {
        normalizedPlaybackSpeed(value.coerceIn(PlaybackSpeedRange))?.let(select.value)
        cancel()
    }
    fun finish() { draft?.let(::commit) }
}

@Composable
internal fun rememberSpeedSelection(
    speed: Float, onSelect: (Float) -> Unit, onPreview: ((Float?) -> Unit)?,
): SpeedSelection {
    val saved = rememberUpdatedState(speed)
    val select = rememberUpdatedState(onSelect)
    val selection = remember { SpeedSelection(saved, select) }
    val preview by rememberUpdatedState(onPreview)
    if (selection.draft != null && onPreview != null) {
        LaunchedEffect(selection) {
            snapshotFlow { selection.draft }.filterNotNull().collect {
                preview?.invoke(it)
                delay(80)
            }
        }
        // A back press or rotation can remove the slider before a drag finishes.
        DisposableEffect(selection) { onDispose { preview?.invoke(null) } }
    }
    return selection
}

/** Inline controls used in Playback settings and the More panel. */
@Composable
internal fun PlaybackSpeedControls(
    speed: Float,
    tag: String,
    onSelect: (Float) -> Unit,
    modifier: Modifier = Modifier,
    onPreview: ((Float?) -> Unit)? = null,
    inPlayer: Boolean = true,
) {
    val selection = rememberSpeedSelection(speed, onSelect, onPreview)
    val foreground = if (inPlayer) Color.White else Ink
    val accent = if (inPlayer) PlayerOverlayAccent else AccentInk
    val background = if (inPlayer) Color.White.copy(alpha = .10f) else Canvas
    val title = if (inPlayer) "播放倍速" else "默认播放倍速"
    val button = Modifier.widthIn(min = 50.dp).clip(RoundedCornerShape(11.dp)).background(background)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), color = foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text(selection.label, Modifier.testTag("${tag}_value"), color = accent, fontSize = 21.sp, fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SpeedStep(selection, false, button, tag, foreground, showAmount = true)
            Column(Modifier.weight(1f)) {
                SpeedSlider(selection, foreground, accent, tag, title)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(playbackSpeedLabel(PlaybackSpeedRange.start), color = foreground.copy(alpha = .68f), fontSize = 11.sp)
                    Text(playbackSpeedLabel(PlaybackSpeedRange.endInclusive), color = foreground.copy(alpha = .68f), fontSize = 11.sp)
                }
            }
            SpeedStep(selection, true, button, tag, foreground, showAmount = true)
        }
        SpeedPresetRows(selection, tag, foreground, background, accent)
    }
}

@Composable
internal fun SpeedStep(
    selection: SpeedSelection, increase: Boolean, modifier: Modifier = Modifier, tag: String = "player_speed",
    foreground: Color = Color.White, showAmount: Boolean = false,
) {
    val enabled = if (increase) selection.current < PlaybackSpeedRange.endInclusive else selection.current > PlaybackSpeedRange.start
    val step = if (increase) PlaybackSpeedStep else -PlaybackSpeedStep
    val sign = if (increase) "+" else "−"
    Box(
        modifier.heightIn(min = 44.dp)
            .testTag(if (increase) "${tag}_plus" else "${tag}_minus")
            .semantics { contentDescription = if (increase) "提高 0.01 倍" else "降低 0.01 倍" }
            .clickable(enabled, role = Role.Button) { selection.commit(selection.current + step) }
            .padding(horizontal = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (showAmount) "${sign}0.01" else sign, color = foreground.copy(alpha = if (enabled) .95f else .35f),
            fontSize = if (showAmount) 12.sp else 23.sp, fontWeight = FontWeight.Medium, maxLines = 1)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SpeedSlider(
    selection: SpeedSelection, foreground: Color, accent: Color,
    tag: String = "player_speed", title: String = "播放倍速", thumbColor: Color = accent,
) {
    Slider(
        value = selection.current,
        valueRange = PlaybackSpeedRange,
        onValueChange = selection::preview,
        onValueChangeFinished = selection::finish,
        modifier = Modifier.fillMaxWidth().height(44.dp).testTag("${tag}_slider")
            .semantics { contentDescription = title; stateDescription = selection.label },
        thumb = {
            Box(Modifier.size(26.dp).background(thumbColor.copy(alpha = .17f), CircleShape),
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(18.dp).background(thumbColor, CircleShape))
            }
        },
        track = { slider ->
            val fraction = (slider.value - PlaybackSpeedRange.start) /
                (PlaybackSpeedRange.endInclusive - PlaybackSpeedRange.start)
            Box(Modifier.fillMaxWidth().height(5.dp).background(foreground.copy(alpha = .20f), CircleShape)) {
                Box(Modifier.fillMaxWidth(fraction).height(5.dp).background(accent, CircleShape))
            }
        },
    )
}

@Composable
internal fun SpeedPresetRows(
    selection: SpeedSelection, tag: String, foreground: Color, background: Color, accent: Color,
    selectedInk: Color? = null, shape: RoundedCornerShape = RoundedCornerShape(11.dp),
    onDismiss: (() -> Unit)? = null,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val isPopup = onDismiss != null
        val fontSize = if (isPopup) 13.sp else 12.sp
        val minWidth = with(LocalDensity.current) { fontSize.toDp() * 2.8f }.coerceAtLeast(44.dp)
        val capacity = ((maxWidth + 6.dp) / (minWidth + 6.dp)).toInt().coerceIn(1, PlaybackSpeedPresets.size)
        // If all five won't fit, balance them as three and two instead of leaving one orphan.
        val columns = if (capacity == PlaybackSpeedPresets.size - 1) 3 else capacity
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PlaybackSpeedPresets.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { preset ->
                        val selected = selection.current == preset
                        val label = playbackSpeedLabel(preset)
                        val id = if (isPopup) preset.toString() else label
                        val fill = when {
                            !selected -> background
                            isPopup -> accent
                            else -> accent.copy(alpha = .15f)
                        }
                        Box(
                            Modifier.weight(1f).heightIn(min = 44.dp).clip(shape).background(fill)
                                .then(if (selected && !isPopup) Modifier.border(1.dp, accent, shape) else Modifier)
                                .testTag("${tag}_$id")
                                .selectable(selected, role = Role.RadioButton) {
                                    selection.commit(preset)
                                    onDismiss?.invoke()
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(label, color = if (selected) selectedInk ?: accent else foreground,
                                fontSize = fontSize, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}
