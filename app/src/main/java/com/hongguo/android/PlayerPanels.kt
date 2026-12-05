package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlin.math.roundToInt

/**
 * 播放器侧边面板 / 底部弹窗的底色：视频面上常暗的暖黑。COUI 没有“在深浅主题下都保持深色”的
 * surface 槽位（cardBackground / surface 在浅色主题下是白色，盖在黑色视频面上会闪白），所以
 * 这个值保留写死色；panelBlur 能拿到页面 backdrop 时面板走模糊 + 透明底色，这里只是回落底色。
 */
internal val PlayerControlShape = RoundedCornerShape(12.dp)
internal val PlayerPanelRadius = 24.dp

internal val PlayerPanelColor: Color
    @Composable get() = COUITheme.colorScheme.cardBackground

/**
 * Full screen: 选集 and 收藏 slide in from the right edge over half the picture, and the drama's details from the
 * left ([fromStart]), next to the title that opens them. A bottom sheet there only had half the screen's height to
 * show. The rest of the picture dims; a tap on it or back closes the panel.
 * Drawn inside the player, not in its own window, so the hidden system bars stay hidden.
 * [contentColor] defaults to white: the panels sit over the black video in both themes, so
 * their default text/icons are labelOnColor-white, not the theme's labelPrimary.
 */
@Composable
internal fun PlayerSidePanel(visible: Boolean, onDismiss: () -> Unit, tag: String, fromStart: Boolean = false,
                             dim: Boolean = true, containerColor: Color = PlayerPanelColor.copy(alpha = .97f),
                             contentColor: Color = Color.White, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(enabled = visible, onBack = onDismiss)
    // phase9 同款：面板用 COUI 17 底部弹窗材质模糊（CouiBlur.kt 接线）；播放器没有录进背景层的
    // 祖先时 panelBlur 返回 null，退回不透明底色，外观与原来一致。
    val blur = panelBlur(MaterialBlurDefaults::bottomSheet)
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val panelWidth = maxOf(maxWidth * .5f, 340.dp).coerceAtMost(maxWidth)
        // dim = false keeps the picture at full brightness; the transparent layer still closes on a tap.
        // The dim itself is black over the video (a video scrim, not UI chrome), so it stays black
        // in both themes; only the panel behind it follows the theme / blur.
        AnimatedVisibility(visible, enter = fadeIn(tween(200)), exit = fadeOut(tween(180))) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (dim) .38f else 0f))
                .testTag("${tag}_scrim")
                .pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
        }
        val offscreen: (Int) -> Int = if (fromStart) { width -> -width } else { width -> width }
        AnimatedVisibility(visible, Modifier.align(if (fromStart) Alignment.CenterStart else Alignment.CenterEnd),
            enter = slideInHorizontally(tween(240), offscreen), exit = slideOutHorizontally(tween(200), offscreen)) {
            Column(Modifier.width(panelWidth).fillMaxHeight().testTag(tag)
                .clip(if (fromStart) RoundedCornerShape(topEnd = PlayerPanelRadius, bottomEnd = PlayerPanelRadius)
                    else RoundedCornerShape(topStart = PlayerPanelRadius, bottomStart = PlayerPanelRadius))
                .then(blur?.backgroundModifier ?: Modifier)
                .background(blur?.backgroundColor ?: containerColor)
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

/**
 * Playback options open in a short vertical list beside their anchor.
 * [anchor] is the button's bounds and [origin] the player's top-left, both in root coordinates.
 */
@Composable
internal fun <T : Any> PlaybackOptionPicker(
    current: T, options: List<T>, anchor: Rect, origin: Offset, tag: String, optionName: String,
    label: (T) -> String, onSelect: (T) -> Unit, onDismiss: () -> Unit, itemMinHeight: Dp = 44.dp,
) {
    BackHandler(onBack = onDismiss)
    Box(Modifier.fillMaxSize().testTag("${tag}_scrim").pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
    Column(Modifier
        .layout { measurable, constraints ->
            val gap = 6.dp.roundToPx()
            val edge = 12.dp.roundToPx()
            val above = ((anchor.top - origin.y).roundToInt() - gap - edge).coerceAtLeast(0)
            val below = (constraints.maxHeight - (anchor.bottom - origin.y).roundToInt() - gap - edge).coerceAtLeast(0)
            val maxHeight = maxOf(above, below).coerceIn(0, (constraints.maxHeight - edge * 2).coerceAtLeast(0))
            val list = measurable.measure(constraints.copy(minWidth = 0, minHeight = 0, maxHeight = maxHeight))
            layout(constraints.maxWidth, constraints.maxHeight) {
                val x = (anchor.center.x - origin.x - list.width / 2f).roundToInt()
                    .coerceIn(0, (constraints.maxWidth - list.width).coerceAtLeast(0))
                val y = if (above >= list.height) ((anchor.top - origin.y).roundToInt() - gap - list.height).coerceAtLeast(edge)
                    else ((anchor.bottom - origin.y).roundToInt() + gap).coerceAtMost((constraints.maxHeight - list.height - edge).coerceAtLeast(0))
                list.place(x, y)
            }
        }
        .width(IntrinsicSize.Max)
        .clip(PlayerControlShape)
        .background(PlayerPanelColor.copy(alpha = .94f))
        .verticalScroll(rememberScrollState())
        .padding(vertical = 6.dp)
        .testTag("${tag}_list")) {
        options.forEach { option ->
            val isSelected = current == option
            val optionLabel = label(option)
            val optionId = option.toString().ifEmpty { "auto" }
            Box(Modifier.fillMaxWidth().heightIn(min = itemMinHeight).testTag("${tag}_$optionId")
                .semantics { selected = isSelected; contentDescription = "$optionLabel$optionName" }
                .clickable { onSelect(option) }.padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center) {
                // Base style is the COUI token; the selected-state weight stays an explicit
                // param (COUI Text lets explicit params override the style), so the size/weight
                // still follow the selection exactly as before.
                Text(optionLabel, style = COUITheme.textStyles.bodyM,
                    color = if (isSelected) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelOnColor, fontSize = 14.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}
