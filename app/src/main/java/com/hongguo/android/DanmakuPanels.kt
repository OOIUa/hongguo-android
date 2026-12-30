// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings
import kotlin.math.roundToInt

private enum class DanmakuPanelTab { STYLE, BLOCKLIST }

@Composable
private fun shortPlayerWindow() = with(LocalDensity.current) {
    LocalWindowInfo.current.containerSize.height.toDp() < 420.dp
}

@Composable
private fun danmakuSectionGap(compact: Boolean) = when {
    !compact -> 12.dp
    shortPlayerWindow() -> 2.dp
    else -> 5.dp
}

@Composable
internal fun DanmakuControl(
    enabled: Boolean,
    onToggle: () -> Unit,
    portraitWidth: Dp? = null,
    settingsOpen: Boolean = false,
    onSettings: (() -> Unit)? = null,
) {
    val toggleLabel = if (enabled) "关闭弹幕" else "开启弹幕"
    Box(Modifier.width(portraitWidth ?: 48.dp)
        .testTag("player_danmaku")
        .clickable(role = Role.Button, onClickLabel = toggleLabel, onClick = onToggle)
        .semantics { contentDescription = toggleLabel }
        .then(if (portraitWidth == null) Modifier.height(48.dp) else Modifier.portraitActionSurface()),
        contentAlignment = Alignment.Center) {
        DanmakuGlyph(enabled, if (enabled) CoralGlow else Color.White, Modifier.size(24.dp))
    }
    if (onSettings != null) Box(Modifier.size(48.dp)
        .testTag("player_danmaku_settings")
        .clickable(role = Role.Button, onClickLabel = "弹幕设置", onClick = onSettings)
        .semantics { contentDescription = "弹幕设置" },
        contentAlignment = Alignment.Center) {
        DanmakuGlyph(true, if (settingsOpen) CoralGlow else Color.White, Modifier.size(24.dp), settings = true)
    }
}

/**
 * 弹幕参数和屏蔽词设置（双 Tab 紧凑布局 + 可视化屏占比 + 滑块精细调节）。
 * 放在已有纵向滚动的容器中时，传入 [scrollable] 为 false。
 */
@Composable
internal fun DanmakuSettingsPanel(
    settings: DanmakuSettings,
    onChange: (DanmakuSettings) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
    compact: Boolean = false,
) {
    var activeTab by remember { mutableStateOf(DanmakuPanelTab.STYLE) }
    val scrollModifier = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
    val tabIndicator = rememberTabIndicator()

    Column(
        modifier.fillMaxWidth().then(scrollModifier).testTag("player_danmaku_panel"),
        verticalArrangement = Arrangement.spacedBy(danmakuSectionGap(compact)),
    ) {
        // 顶栏：左侧双 Tab 胶囊，右侧重置图标 + 开关
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = .08f))
                    .border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(10.dp))
                    .padding(3.dp)
                    .slidingPill(tabIndicator, activeTab, Color.White.copy(alpha = .16f), 8.dp)
                    .selectableGroup(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                DanmakuHeaderTab(
                    text = "显示样式",
                    selected = activeTab == DanmakuPanelTab.STYLE,
                    modifier = Modifier
                        .tabAnchor(tabIndicator, DanmakuPanelTab.STYLE)
                        .testTag("player_danmaku_tab_style"),
                    onClick = { activeTab = DanmakuPanelTab.STYLE },
                )
                val blockLabel = if (settings.blockedWords.isEmpty()) "屏蔽词" else "屏蔽词 ${settings.blockedWords.size}"
                DanmakuHeaderTab(
                    text = blockLabel,
                    selected = activeTab == DanmakuPanelTab.BLOCKLIST,
                    modifier = Modifier
                        .tabAnchor(tabIndicator, DanmakuPanelTab.BLOCKLIST)
                        .testTag("player_danmaku_tab_block"),
                    onClick = { activeTab = DanmakuPanelTab.BLOCKLIST },
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(9.dp))
                        .background(Color.White.copy(alpha = .08f))
                        .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(9.dp))
                        .clickable(onClickLabel = "恢复弹幕默认设置") {
                            // 只重置显示参数，开关状态和屏蔽词列表保持用户当前的选择。
                            onChange(DanmakuSettings(enabled = settings.enabled, blockedWords = settings.blockedWords))
                        }
                        .testTag("player_danmaku_reset")
                        .semantics { contentDescription = "恢复弹幕默认设置" },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        AppIcons.Refresh,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = .78f),
                        modifier = Modifier.size(15.dp),
                    )
                }
                Switch(
                    checked = settings.enabled,
                    onCheckedChange = { onChange(settings.copy(enabled = it)) },
                    modifier = Modifier.height(if (compact && shortPlayerWindow()) 36.dp else 48.dp)
                        .scale(.80f).testTag("player_danmaku_switch")
                        .semantics { contentDescription = "显示弹幕" },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = PlayerOverlayAccent,
                        uncheckedThumbColor = Color.White,
                        uncheckedTrackColor = Color.White.copy(alpha = .20f),
                        uncheckedBorderColor = Color.White.copy(alpha = .28f),
                    ),
                )
            }
        }

        AnimatedContent(
            targetState = activeTab,
            transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(120)) },
            label = "danmaku_panel_tab",
        ) { tab ->
            when (tab) {
                DanmakuPanelTab.STYLE -> DanmakuStyleTab(settings, onChange, compact)
                DanmakuPanelTab.BLOCKLIST -> DanmakuBlocklistTab(
                    words = settings.blockedWords,
                    enabled = settings.enabled,
                    onChange = { onChange(settings.copy(blockedWords = it)) },
                )
            }
        }
    }
}

@Composable
private fun DanmakuHeaderTab(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val color by animatedTabColor(selected, Color.White, Color.White.copy(alpha = .58f))
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 12.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
private fun DanmakuStyleTab(
    settings: DanmakuSettings,
    onChange: (DanmakuSettings) -> Unit,
    compact: Boolean,
) {
    val enabled = settings.enabled
    Column(
        Modifier.fillMaxWidth().alpha(if (enabled) 1f else .52f),
        verticalArrangement = Arrangement.spacedBy(danmakuSectionGap(compact)),
    ) {
        val setCoverage = { index: Int -> onChange(settings.copy(coverage = index)) }
        if (compact) {
            DanmakuInlineSegment(
                label = "屏幕占比", labels = DanmakuPrefs.COVERAGE_LABELS, selected = settings.coverage,
                enabled = enabled, previewEffect = false, compact = true, onSelect = setCoverage,
            )
        } else {
            DanmakuCoveragePicker(settings.coverage, enabled, setCoverage)
        }

        Column(
            modifier = if (compact) Modifier.fillMaxWidth() else Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color.White.copy(alpha = .055f))
                .border(1.dp, Color.White.copy(alpha = .08f), RoundedCornerShape(14.dp))
                .padding(horizontal = 13.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 0.dp else 6.dp),
        ) {
            DanmakuSliderRow(
                label = "字体大小",
                labels = DanmakuPrefs.FONT_LABELS,
                selected = settings.font,
                enabled = enabled, compact = compact,
                onSelect = { onChange(settings.copy(font = it)) },
            )
            if (!compact) HorizontalDivider(color = Color.White.copy(alpha = .06f))
            DanmakuSliderRow(
                label = "不透明度",
                labels = DanmakuPrefs.OPACITY_LABELS,
                selected = DanmakuPrefs.opacityIndex(settings.opacity),
                enabled = enabled, compact = compact,
                onSelect = { onChange(settings.copy(opacity = DanmakuPrefs.OPACITY_STEPS[it])) },
            )
            if (!compact) HorizontalDivider(color = Color.White.copy(alpha = .06f))
            DanmakuSliderRow(
                label = "移动速度",
                labels = DanmakuPrefs.SPEED_LABELS,
                selected = settings.speed,
                enabled = enabled, compact = compact,
                onSelect = { onChange(settings.copy(speed = it)) },
            )
        }

        // 3. 文字效果 + 弹幕密度（方案 2：底部行内分段胶囊，窄面板自动换行）
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            if (maxWidth >= 306.dp || (compact && maxWidth >= 252.dp && LocalDensity.current.fontScale <= 1.2f)) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DanmakuInlineSegment(
                        label = "文字效果",
                        labels = DanmakuPrefs.EFFECT_LABELS,
                        selected = settings.effect,
                        enabled = enabled,
                        previewEffect = true,
                        modifier = Modifier.weight(1.45f),
                        onSelect = { onChange(settings.copy(effect = it)) },
                    )
                    DanmakuInlineSegment(
                        label = "弹幕密度",
                        labels = DanmakuPrefs.DENSITY_LABELS,
                        selected = settings.density,
                        enabled = enabled,
                        previewEffect = false,
                        modifier = Modifier.weight(1f),
                        onSelect = { onChange(settings.copy(density = it)) },
                    )
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DanmakuInlineSegment(
                        label = "文字效果",
                        labels = DanmakuPrefs.EFFECT_LABELS,
                        selected = settings.effect,
                        enabled = enabled,
                        previewEffect = true,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = { onChange(settings.copy(effect = it)) },
                    )
                    DanmakuInlineSegment(
                        label = "弹幕密度",
                        labels = DanmakuPrefs.DENSITY_LABELS,
                        selected = settings.density,
                        enabled = enabled,
                        previewEffect = false,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = { onChange(settings.copy(density = it)) },
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().testTag("player_danmaku_merge_duplicates")
                .toggleable(settings.mergeDuplicates, enabled = enabled, role = Role.Switch) {
                    onChange(settings.copy(mergeDuplicates = it))
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("合并重复弹幕", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                Text("3 秒内相同的弹幕只显示一次，并标注次数", color = Color.White.copy(alpha = .65f), fontSize = 11.sp)
            }
            Switch(
                checked = settings.mergeDuplicates, onCheckedChange = null, enabled = enabled,
                modifier = Modifier.height(if (compact) 36.dp else 48.dp).scale(.80f),
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White, checkedTrackColor = PlayerOverlayAccent,
                    uncheckedThumbColor = Color.White, uncheckedTrackColor = Color.White.copy(alpha = .20f),
                    uncheckedBorderColor = Color.White.copy(alpha = .28f),
                ),
            )
        }
    }
}

private val CoverageVisualFractions = floatArrayOf(0.22f, 0.34f, 0.46f, 0.60f, 1.0f)
private val DanmakuAccentGlow = Color(0xFFFF8659)

@Composable
private fun DanmakuCoveragePicker(
    selected: Int,
    enabled: Boolean,
    onSelect: (Int) -> Unit,
) {
    val labels = DanmakuPrefs.COVERAGE_LABELS
    val safeSelected = selected.coerceIn(0, labels.lastIndex)
    val valueText = if (labels[safeSelected] == "全屏") "全屏" else "${labels[safeSelected]} 屏"
    val accent = PlayerOverlayAccent

    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "屏幕占比",
                color = Color.White.copy(alpha = .78f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = valueText,
                color = if (enabled) PlayerOverlayAccent else Color.White.copy(alpha = .45f),
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
        ) {
            labels.forEachIndexed { index, text ->
                val active = index == safeSelected
                val fillFraction = CoverageVisualFractions.getOrElse(index) { 0.34f }
                val cardBg = if (active) accent.copy(alpha = .16f) else Color.White.copy(alpha = .06f)
                val cardBorder = if (active) accent.copy(alpha = .85f) else Color.White.copy(alpha = .09f)
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(cardBg)
                        .border(if (active) 1.2.dp else 1.dp, cardBorder, RoundedCornerShape(10.dp))
                        .selectable(selected = active, enabled = enabled, role = Role.RadioButton) { onSelect(index) }
                        .testTag("player_danmaku_choice_屏幕占比_$index")
                        .padding(vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    // 16:9 迷你屏幕示意图
                    Canvas(modifier = Modifier.size(width = 28.dp, height = 17.dp)) {
                        val r = CornerRadius(3.dp.toPx(), 3.dp.toPx())
                        drawRoundRect(
                            color = Color.White.copy(alpha = if (active) .10f else .06f),
                            cornerRadius = r,
                        )
                        val bandHeight = (size.height * fillFraction).coerceAtLeast(3.5.dp.toPx())
                        drawRoundRect(
                            brush = if (active) {
                                Brush.horizontalGradient(listOf(accent, DanmakuAccentGlow))
                            } else {
                                SolidColor(Color.White.copy(alpha = .28f))
                            },
                            size = Size(size.width, bandHeight),
                            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
                        )
                        // 迷你弹幕线条点缀
                        val lineColor = Color.White.copy(alpha = if (active) .85f else .42f)
                        val stroke = 1.2.dp.toPx()
                        val y1 = (bandHeight * 0.45f).coerceAtLeast(2.dp.toPx())
                        drawLine(lineColor, Offset(3.dp.toPx(), y1), Offset(size.width * .56f, y1), stroke)
                        if (fillFraction >= 0.42f) {
                            val y2 = bandHeight * 0.78f
                            drawLine(lineColor, Offset(size.width * .32f, y2), Offset(size.width - 3.dp.toPx(), y2), stroke)
                        }
                        drawRoundRect(
                            color = if (active) accent.copy(alpha = .65f) else Color.White.copy(alpha = .22f),
                            cornerRadius = r,
                            style = androidx.compose.ui.graphics.drawscope.Stroke(width = 0.8.dp.toPx()),
                        )
                    }
                    Text(
                        text = text,
                        color = if (active) Color.White else Color.White.copy(alpha = .68f),
                        fontSize = 10.5.sp,
                        fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

/** The floating controls keep each slider beside its label. The full settings page has room for separate rows. */
@Composable
private fun DanmakuOptionRow(
    label: String, compact: Boolean, modifier: Modifier = Modifier, value: String? = null,
    content: @Composable () -> Unit,
) {
    if (compact) {
        Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.width(56.dp), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Box(Modifier.weight(1f)) { content() }
            if (value != null) Text(value, modifier = Modifier.width(42.dp), textAlign = TextAlign.End,
                color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
        }
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(if (value == null) 5.dp else 2.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = Color.White.copy(alpha = if (value == null) .72f else .86f),
                    fontSize = if (value == null) 11.5.sp else 12.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                if (value != null) Text(value, color = PlayerOverlayAccent, fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            content()
        }
    }
}

/** 方案 1 风格的紧凑步进滑块：支持手指平滑拖动、点按直达档位，并保留每个档位的测试标签。 */
@Composable
private fun DanmakuSliderRow(
    label: String,
    labels: List<String>,
    selected: Int,
    enabled: Boolean,
    compact: Boolean,
    onSelect: (Int) -> Unit,
) {
    val count = labels.size.coerceAtLeast(2)
    val safeSelected = selected.coerceIn(0, count - 1)
    val lastIndex = count - 1
    var dragging by remember(label) { mutableStateOf(false) }
    var dragFraction by remember(label) { mutableFloatStateOf(safeSelected.toFloat() / lastIndex) }
    var lastEmitted by remember(label) { mutableIntStateOf(safeSelected) }
    val latestOnSelect by rememberUpdatedState(onSelect)
    val accent = PlayerOverlayAccent

    val targetFraction = if (dragging) dragFraction else safeSelected.toFloat() / lastIndex
    val animatedFraction by animateFloatAsState(
        targetValue = targetFraction,
        animationSpec = if (dragging) tween(0) else spring(dampingRatio = .82f, stiffness = Spring.StiffnessMediumLow),
        label = "danmaku_slider_$label",
    )

    DanmakuOptionRow(label, compact, value = labels[safeSelected]) {
        val sliderHeight = when {
            !compact -> 26.dp
            shortPlayerWindow() -> 30.dp
            else -> 40.dp
        }
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth().height(sliderHeight),
            contentAlignment = Alignment.Center,
        ) {
            val density = LocalDensity.current
            val thumbInsetPx = with(density) { 8.dp.toPx() }
            val totalWidthPx = with(density) { maxWidth.toPx() }
            val trackWidthPx = (totalWidthPx - thumbInsetPx * 2f).coerceAtLeast(1f)

            val dragModifier = if (enabled) {
                Modifier.pointerInput(count, trackWidthPx) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            val f = ((offset.x - thumbInsetPx) / trackWidthPx).coerceIn(0f, 1f)
                            dragFraction = f
                            val idx = (f * lastIndex).roundToInt().coerceIn(0, lastIndex)
                            lastEmitted = idx
                            latestOnSelect(idx)
                        },
                        onDragEnd = { dragging = false },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val f = ((change.position.x - thumbInsetPx) / trackWidthPx).coerceIn(0f, 1f)
                            dragFraction = f
                            val idx = (f * lastIndex).roundToInt().coerceIn(0, lastIndex)
                            if (idx != lastEmitted) {
                                lastEmitted = idx
                                latestOnSelect(idx)
                            }
                        },
                    )
                }
            } else {
                Modifier
            }

            Box(Modifier.fillMaxSize().then(dragModifier), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize()) {
                    val cy = size.height / 2f
                    val startX = thumbInsetPx
                    val endX = (size.width - thumbInsetPx).coerceAtLeast(startX + 1f)
                    val span = endX - startX
                    val trackH = 4.dp.toPx()
                    val trackRadius = CornerRadius(trackH / 2f, trackH / 2f)

                    // 背景槽
                    drawRoundRect(
                        color = Color.White.copy(alpha = .14f),
                        topLeft = Offset(startX, cy - trackH / 2f),
                        size = Size(span, trackH),
                        cornerRadius = trackRadius,
                    )

                    // 橙色高亮进度条
                    val activeX = startX + span * animatedFraction.coerceIn(0f, 1f)
                    val activeW = (activeX - startX).coerceAtLeast(0f)
                    if (activeW > 0.5f) {
                        drawRoundRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(accent, DanmakuAccentGlow),
                                startX = startX,
                                endX = endX,
                            ),
                            topLeft = Offset(startX, cy - trackH / 2f),
                            size = Size(activeW, trackH),
                            cornerRadius = trackRadius,
                        )
                    }

                    // 离散档位刻度点
                    val tickRadius = 1.6.dp.toPx()
                    for (i in 0 until count) {
                        val tx = startX + span * (i.toFloat() / lastIndex)
                        val passed = tx <= activeX + 0.5f
                        drawCircle(
                            color = if (passed) Color.White.copy(alpha = .55f) else Color.White.copy(alpha = .24f),
                            radius = tickRadius,
                            center = Offset(tx, cy),
                        )
                    }

                    // 柔和光晕 + 白色圆润拇指
                    drawCircle(
                        color = accent.copy(alpha = if (dragging) .34f else .22f),
                        radius = (if (dragging) 12.5.dp else 11.dp).toPx(),
                        center = Offset(activeX, cy),
                    )
                    drawCircle(
                        color = Color.White,
                        radius = (if (dragging) 7.5.dp else 6.8.dp).toPx(),
                        center = Offset(activeX, cy),
                    )
                    drawCircle(
                        color = accent.copy(alpha = .92f),
                        radius = 2.2.dp.toPx(),
                        center = Offset(activeX, cy),
                    )
                }

                // 等宽档位点按区（保证单点直达与自动化测试标签兼容）
                Row(Modifier.fillMaxSize().selectableGroup()) {
                    labels.forEachIndexed { index, optionText ->
                        val isSelected = index == safeSelected
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .testTag("player_danmaku_choice_${label}_$index")
                                .selectable(
                                    selected = isSelected,
                                    enabled = enabled,
                                    role = Role.RadioButton,
                                ) {
                                    lastEmitted = index
                                    onSelect(index)
                                }
                                .semantics { contentDescription = "$label $optionText" },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DanmakuInlineSegment(
    label: String,
    labels: List<String>,
    selected: Int,
    enabled: Boolean,
    previewEffect: Boolean,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    onSelect: (Int) -> Unit,
) {
    val safeSelected = selected.coerceIn(0, labels.lastIndex)
    val indicator = rememberTabIndicator()

    DanmakuOptionRow(label, compact, modifier) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.White.copy(alpha = .065f))
                .border(1.dp, Color.White.copy(alpha = .09f), RoundedCornerShape(10.dp))
                .padding(3.dp)
                .slidingPill(indicator, safeSelected, PlayerOverlayAccent, 7.dp)
                .selectableGroup(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            labels.forEachIndexed { index, text ->
                val active = index == safeSelected
                val textColor by animatedTabColor(
                    selected = active,
                    on = Color(0xFF241913),
                    off = Color.White.copy(alpha = .70f),
                )
                val effectShadow = when {
                    !previewEffect -> null
                    index == DanmakuPrefs.EFFECT_STROKE -> Shadow(
                        color = Color.Black.copy(alpha = if (active) .4f else .95f),
                        offset = Offset(0f, 0f),
                        blurRadius = 3f,
                    )
                    index == DanmakuPrefs.EFFECT_SHADOW -> Shadow(
                        color = Color.Black.copy(alpha = if (active) .35f else .85f),
                        offset = Offset(1.5f, 2f),
                        blurRadius = 5f,
                    )
                    else -> null
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .tabAnchor(indicator, index)
                        .clip(RoundedCornerShape(7.dp))
                        .testTag("player_danmaku_choice_${label}_$index")
                        .selectable(selected = active, enabled = enabled, role = Role.RadioButton) { onSelect(index) },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = text,
                        style = TextStyle(
                            color = textColor,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                            shadow = effectShadow,
                        ),
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DanmakuBlocklistTab(
    words: List<String>,
    enabled: Boolean,
    onChange: (List<String>) -> Unit,
) {
    var input by remember { mutableStateOf("") }
    val addWords = {
        val parsed = DanmakuPrefs.parseBlockedInput(input)
        if (parsed.isNotEmpty()) {
            onChange(DanmakuPrefs.normalizeBlockedWords(words + parsed))
            input = ""
        }
    }
    val canAdd = input.isNotBlank() && words.size < DanmakuPrefs.MAX_BLOCKED_WORDS

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // 统一胶囊输入框 + 嵌入式橙色添加按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 40.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White.copy(alpha = .075f))
                .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(12.dp))
                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (input.isEmpty()) {
                    Text(
                        "输入关键词（逗号分隔可批量添加）",
                        color = Color.White.copy(alpha = .40f),
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = input,
                    onValueChange = { input = it.take(120) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(PlayerOverlayAccent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addWords() }),
                    modifier = Modifier.fillMaxWidth().testTag("player_danmaku_block_input"),
                )
            }
            Box(
                modifier = Modifier
                    .height(32.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (canAdd) PlayerOverlayAccent else Color.White.copy(alpha = .10f))
                    .clickable(enabled = canAdd, onClickLabel = "添加屏蔽词") { addWords() }
                    .padding(horizontal = 13.dp)
                    .testTag("player_danmaku_block_add"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "添加",
                    color = if (canAdd) Color(0xFF241913) else Color.White.copy(alpha = .38f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已添加屏蔽词",
                    color = Color.White.copy(alpha = if (enabled) .76f else .46f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Box(
                    Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(Color.White.copy(alpha = .09f))
                        .padding(horizontal = 7.dp, vertical = 1.dp),
                ) {
                    Text(
                        "${words.size}/${DanmakuPrefs.MAX_BLOCKED_WORDS}",
                        color = Color.White.copy(alpha = .62f),
                        fontSize = 10.5.sp,
                    )
                }
            }
            if (words.isNotEmpty()) {
                Text(
                    "清空",
                    color = DanmakuAccentGlow.copy(alpha = .90f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(onClickLabel = "清空弹幕屏蔽词") { onChange(emptyList()) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("player_danmaku_block_clear"),
                )
            }
        }

        if (words.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = .045f))
                    .border(1.dp, Color.White.copy(alpha = .07f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 14.dp, vertical = 18.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "包含屏蔽词的弹幕会自动隐藏，不区分大小写，最多支持 ${DanmakuPrefs.MAX_BLOCKED_WORDS} 条。",
                    color = Color.White.copy(alpha = .48f),
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                )
            }
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("player_danmaku_block_list"),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                words.forEach { word ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = .10f))
                            .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(999.dp))
                            .clickable(onClickLabel = "移除屏蔽词 $word") {
                                onChange(words.filterNot { it == word })
                            }
                            .padding(start = 11.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Text(
                            word,
                            color = Color.White.copy(alpha = .90f),
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Icon(
                            AppIcons.Close,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = .56f),
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(2.dp))
    }
}
