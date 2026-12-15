package com.hongguo.android

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

internal val PlaybackSpeedRange = .5f..3f
private const val PlaybackSpeedScale = 100f
internal const val PlaybackSpeedStep = 1f / PlaybackSpeedScale
internal val PlaybackSpeedPresets = listOf(.75f, 1f, 1.25f, 1.5f, 2f)
// Keep the eight original shortcuts available to TV remotes.
internal val PlaybackSpeeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

/** Use the same hundredth for the player, the preference and the displayed value. */
internal fun normalizedPlaybackSpeed(speed: Float): Float? {
    if (speed !in PlaybackSpeedRange) return null
    return (speed / PlaybackSpeedStep).roundToInt() / PlaybackSpeedScale
}

internal fun playbackSpeedLabel(speed: Float): String =
    (normalizedPlaybackSpeed(speed) ?: 1f).toString().removeSuffix(".0") + "×"

internal val PlaybackQualities = listOf("", "480p", "720p", "1080p")

internal fun playbackQualityLabel(quality: String): String = quality.ifEmpty { "自动" }

enum class PlayerAspectMode(val key: String, val label: String) {
    FIT("fit", "原始比例"),
    ZOOM("zoom", "等比铺满");

    companion object {
        fun fromKey(key: String?): PlayerAspectMode = entries.firstOrNull { it.key == key } ?: FIT
    }
}

/** Notice when a manually chosen quality had to fall back to a nearby available track. */
internal fun qualityFallbackNotice(requested: String, actualDefinition: String): String? {
    if (requested.isEmpty() || actualDefinition.isBlank()) return null
    val wantedPx = com.hongguo.api.service.AppSource.pixelsOf(requested)
    val actualPx = com.hongguo.api.service.AppSource.pixelsOf(actualDefinition)
    if (wantedPx <= 0 || actualPx <= 0 || kotlin.math.abs(actualPx - wantedPx) <= 48) return null
    val display = if (actualDefinition.matches(Regex("\\d+"))) "${actualDefinition}p" else actualDefinition
    return "本集无 $requested，已自动切换为 $display"
}

/** One track owns all three progress layers, aligned to the slider's circular thumb. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlayerSeekBar(
    value: Float,
    bufferedFraction: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        interactionSource = interactions,
        modifier = modifier.fillMaxWidth().height(48.dp),
        thumb = {
            Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(if (dragging) 16.dp else 12.dp)
                    .shadow(if (enabled) 2.dp else 0.dp, CircleShape)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = if (enabled) 1f else .35f)))
            }
        },
        track = { slider ->
            val accent = Orange
            Canvas(Modifier.fillMaxWidth().height(if (dragging) 5.dp else 3.dp)) {
                val corners = CornerRadius(size.height / 2)
                drawRoundRect(Color.White.copy(alpha = .22f), cornerRadius = corners)
                drawRoundRect(Color.White.copy(alpha = if (enabled) .42f else .18f),
                    size = Size(size.width * bufferedFraction.coerceIn(0f, 1f), size.height), cornerRadius = corners)
                drawRoundRect(if (enabled) accent else Color.White.copy(alpha = .3f),
                    size = Size(size.width * slider.value.coerceIn(0f, 1f), size.height), cornerRadius = corners)
            }
        },
    )
}

/** Softly rounded, background-free play triangle matching the official short-drama paused style. */
@Composable
internal fun RoundedPlayIcon(
    size: Dp = 64.dp,
    alpha: Float = 0.80f,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier.size(size)) {
        val sx = this.size.width / 64f
        val sy = this.size.height / 64f
        fun buildPath(): Path = Path().apply {
            moveTo(25.79f * sx, 14.51f * sy)
            lineTo(48.21f * sx, 27.49f * sy)
            quadraticTo(56f * sx, 32f * sy, 48.21f * sx, 36.51f * sy)
            lineTo(25.79f * sx, 49.49f * sy)
            quadraticTo(18f * sx, 54f * sy, 18f * sx, 45f * sy)
            lineTo(18f * sx, 19f * sy)
            quadraticTo(18f * sx, 10f * sy, 25.79f * sx, 14.51f * sy)
            close()
        }
        val path = buildPath()
        translate(left = 0f, top = 2.5.dp.toPx()) {
            drawPath(path, Color.Black.copy(alpha = 0.28f))
        }
        drawPath(path, Color.White.copy(alpha = alpha))
    }
}

/** Ultra-thin 2dp portrait progress bar that thickens to 4dp with a circular thumb while dragging. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThinPortraitSeekBar(
    value: Float,
    bufferedFraction: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    val interactions = remember { MutableInteractionSource() }
    val dragging by interactions.collectIsDraggedAsState()
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        interactionSource = interactions,
        modifier = modifier.fillMaxWidth().height(26.dp),
        thumb = {
            Box(Modifier.size(12.dp), contentAlignment = Alignment.Center) {
                if (dragging) {
                    Box(
                        Modifier.size(12.dp)
                            .shadow(3.dp, CircleShape)
                            .clip(CircleShape)
                            .background(Color.White)
                    )
                }
            }
        },
        track = { slider ->
            val accent = Orange
            val trackHeight = if (dragging) 4.dp else 2.dp
            Canvas(Modifier.fillMaxWidth().height(trackHeight)) {
                val corners = CornerRadius(size.height / 2f)
                drawRoundRect(Color.White.copy(alpha = .24f), cornerRadius = corners)
                drawRoundRect(
                    Color.White.copy(alpha = if (enabled) .38f else .16f),
                    size = Size(size.width * bufferedFraction.coerceIn(0f, 1f), size.height),
                    cornerRadius = corners,
                )
                drawRoundRect(
                    if (dragging) accent else Color.White.copy(alpha = if (enabled) .92f else .35f),
                    size = Size(size.width * slider.value.coerceIn(0f, 1f), size.height),
                    cornerRadius = corners,
                )
            }
        },
    )
}
