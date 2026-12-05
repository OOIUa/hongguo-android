package com.hongguo.android

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.Slider
import io.github.suqi8.coui.kmp.basic.SliderDefaults
import io.github.suqi8.coui.kmp.theme.COUITheme

internal val PlaybackSpeeds = listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f)

internal fun playbackSpeedLabel(speed: Float): String = "${speed.toString().removeSuffix(".0")}×"

internal val PlaybackQualities = listOf("", "480p", "720p", "1080p")

internal fun playbackQualityLabel(quality: String): String = quality.ifEmpty { "自动" }

/** Notice when a manually chosen quality had to fall back to a nearby available track. */
internal fun qualityFallbackNotice(requested: String, actualDefinition: String): String? {
    if (requested.isEmpty() || actualDefinition.isBlank()) return null
    val wantedPx = com.hongguo.api.service.AppSource.pixelsOf(requested)
    val actualPx = com.hongguo.api.service.AppSource.pixelsOf(actualDefinition)
    if (wantedPx <= 0 || actualPx <= 0 || kotlin.math.abs(actualPx - wantedPx) <= 48) return null
    val display = if (actualDefinition.matches(Regex("\\d+"))) "${actualDefinition}p" else actualDefinition
    return "本集无 $requested，已自动切换为 $display"
}

/**
 * 播放进度条（COUI Slider）。
 *
 * COUI Slider 没有自定义 thumb / track 的槽位，也没有缓冲层：进度用主题 primary，轨道与拇指用
 * labelOnColor（半透明）——进度条画在黑色视频面上，labelOnColor 在深浅主题下都是白色，所以
 * 不用 sliderBackground（浅色主题下它是深色，落在黑面上看不见）；拖动时轨道与拇指由 COUI 自己
 * 放大，带触觉反馈。缓冲进度因此不再画出来，拖动 / 松手 seek 的逻辑不变。
 */
@Composable
internal fun PlayerSeekBar(
    value: Float,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier,
) {
    Slider(
        value = value.coerceIn(0f, 1f),
        onValueChange = onValueChange,
        onValueChangeFinished = onValueChangeFinished,
        enabled = enabled,
        modifier = modifier.fillMaxWidth().heightIn(min = 48.dp).semantics {
            if (!enabled) disabled()
            // The COUI accessibility action only changes the value. A player seek must commit too.
            setProgress { target ->
                if (!enabled) false
                else {
                    onValueChange(target.coerceIn(0f, 1f))
                    onValueChangeFinished()
                    true
                }
            }
        },
        colors = SliderDefaults.sliderColors(
            foregroundColor = COUITheme.colorScheme.primary,
            disabledForegroundColor = COUITheme.colorScheme.labelOnColor.copy(alpha = .3f),
            backgroundColor = COUITheme.colorScheme.labelOnColor.copy(alpha = .22f),
            disabledBackgroundColor = COUITheme.colorScheme.labelOnColor.copy(alpha = .22f),
            thumbColor = COUITheme.colorScheme.labelOnColor,
            disabledThumbColor = COUITheme.colorScheme.labelOnColor.copy(alpha = .35f),
        ),
    )
}
