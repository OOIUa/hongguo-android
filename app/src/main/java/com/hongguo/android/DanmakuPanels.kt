// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings

/** 弹幕开关与设置的图标入口，尺寸刚好贴在倍速左边，横竖屏一致。 */
@Composable
internal fun DanmakuControl(enabled: Boolean, onToggle: () -> Unit, onSettings: () -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
            .background(if (enabled) Orange.copy(alpha = .22f) else Color.White.copy(alpha = .10f))
            .clickable(onClickLabel = if (enabled) "关闭弹幕" else "开启弹幕", onClick = onToggle)
            .testTag("player_danmaku")
            .semantics { contentDescription = if (enabled) "关闭弹幕" else "开启弹幕" },
            contentAlignment = Alignment.Center) {
            DanmakuGlyph(enabled = enabled, tint = if (enabled) Orange else Color.White.copy(alpha = .6f),
                modifier = Modifier.size(22.dp))
        }
        Box(Modifier.size(34.dp).clip(RoundedCornerShape(9.dp))
            .clickable(onClickLabel = "弹幕设置", onClick = onSettings)
            .testTag("player_danmaku_settings")
            .semantics { contentDescription = "弹幕设置" },
            contentAlignment = Alignment.Center) {
            DanmakuGlyph(enabled = true, tint = Color.White.copy(alpha = .82f), settings = true,
                modifier = Modifier.size(22.dp))
        }
    }
}

/**
 * 弹幕参数和屏蔽词设置。放在已有纵向滚动的容器中时，传入 [scrollable] 为 false。
 */
@Composable
internal fun DanmakuSettingsPanel(
    settings: DanmakuSettings,
    onChange: (DanmakuSettings) -> Unit,
    modifier: Modifier = Modifier,
    scrollable: Boolean = true,
) {
    val scrollModifier = if (scrollable) Modifier.verticalScroll(rememberScrollState()) else Modifier
    Column(
        modifier.fillMaxWidth().then(scrollModifier).testTag("player_danmaku_panel"),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("弹幕", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Switch(checked = settings.enabled, onCheckedChange = { onChange(settings.copy(enabled = it)) },
                modifier = Modifier.scale(.85f),
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Orange,
                    uncheckedThumbColor = Color.White.copy(alpha = .8f),
                    uncheckedTrackColor = Color.White.copy(alpha = .22f),
                    uncheckedBorderColor = Color.White.copy(alpha = .35f)))
        }
        DanmakuChoiceRow("屏幕占比", DanmakuPrefs.COVERAGE_LABELS, settings.coverage, settings.enabled) {
            onChange(settings.copy(coverage = it))
        }
        DanmakuChoiceRow("字体大小", DanmakuPrefs.FONT_LABELS, settings.font, settings.enabled) {
            onChange(settings.copy(font = it))
        }
        // 存的是百分比，按钮按下标排，这里把两者对上，才不会出现「一格都不亮」的情况。
        DanmakuChoiceRow("不透明度", DanmakuPrefs.OPACITY_LABELS, DanmakuPrefs.opacityIndex(settings.opacity),
            settings.enabled) {
            onChange(settings.copy(opacity = DanmakuPrefs.OPACITY_STEPS[it]))
        }
        DanmakuChoiceRow("文字效果", DanmakuPrefs.EFFECT_LABELS, settings.effect, settings.enabled) {
            onChange(settings.copy(effect = it))
        }
        DanmakuChoiceRow("弹幕密度", DanmakuPrefs.DENSITY_LABELS, settings.density, settings.enabled) {
            onChange(settings.copy(density = it))
        }
        DanmakuChoiceRow("移动速度", DanmakuPrefs.SPEED_LABELS, settings.speed, settings.enabled) {
            onChange(settings.copy(speed = it))
        }
        Text("恢复默认设置", color = Color.White.copy(alpha = .7f), fontSize = 12.sp,
            modifier = Modifier.align(Alignment.End).clip(RoundedCornerShape(8.dp))
                .clickable(onClickLabel = "恢复弹幕默认设置") {
                    // 只重置显示参数，开关状态和屏蔽词列表保持用户当前的选择。
                    onChange(DanmakuSettings(enabled = settings.enabled, blockedWords = settings.blockedWords))
                }
                .padding(horizontal = 8.dp, vertical = 5.dp).testTag("player_danmaku_reset"))
        HorizontalDivider(color = Color.White.copy(alpha = .10f))
        DanmakuBlocklistSection(
            words = settings.blockedWords,
            enabled = settings.enabled,
            onChange = { onChange(settings.copy(blockedWords = it)) },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DanmakuBlocklistSection(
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
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("屏蔽词", color = Color.White.copy(alpha = if (enabled) .94f else .48f),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text("${words.size}/${DanmakuPrefs.MAX_BLOCKED_WORDS}",
                    color = Color.White.copy(alpha = .5f), fontSize = 11.sp)
            }
            if (words.isNotEmpty()) {
                Text("清空", color = Color.White.copy(alpha = .68f), fontSize = 12.sp,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp))
                        .clickable(onClickLabel = "清空弹幕屏蔽词") { onChange(emptyList()) }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                        .testTag("player_danmaku_block_clear"))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(Color.White.copy(alpha = .10f))
                    .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(9.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (input.isEmpty()) {
                    Text("输入关键词（逗号分隔可批量添加）", color = Color.White.copy(alpha = .42f),
                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = input,
                    onValueChange = { input = it.take(120) },
                    singleLine = true,
                    textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
                    cursorBrush = SolidColor(Orange),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { addWords() }),
                    modifier = Modifier.fillMaxWidth().testTag("player_danmaku_block_input"),
                )
            }
            val canAdd = input.isNotBlank() && words.size < DanmakuPrefs.MAX_BLOCKED_WORDS
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (canAdd) Orange else Color.White.copy(alpha = .12f))
                    .clickable(enabled = canAdd, onClickLabel = "添加屏蔽词") { addWords() }
                    .padding(horizontal = 14.dp)
                    .testTag("player_danmaku_block_add"),
                contentAlignment = Alignment.Center,
            ) {
                Text("添加", color = if (canAdd) Color.White else Color.White.copy(alpha = .4f),
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        if (words.isEmpty()) {
            Text("包含屏蔽词的弹幕会自动隐藏，不区分大小写，最多支持 ${DanmakuPrefs.MAX_BLOCKED_WORDS} 条。",
                color = Color.White.copy(alpha = .48f), fontSize = 11.sp, lineHeight = 16.sp)
        } else {
            FlowRow(
                modifier = Modifier.fillMaxWidth().testTag("player_danmaku_block_list"),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                words.forEach { word ->
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(Color.White.copy(alpha = .12f))
                            .clickable(onClickLabel = "移除屏蔽词 $word") {
                                onChange(words.filterNot { it == word })
                            }
                            .padding(start = 10.dp, end = 7.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(word, color = Color.White.copy(alpha = .88f), fontSize = 12.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(AppIcons.Close, null, tint = Color.White.copy(alpha = .6f),
                            modifier = Modifier.size(13.dp))
                    }
                }
            }
        }
    }
}

/** 参数名的固定占位，四条候选条左右两端因此完全对齐。 */
private val LabelWidth = 74.dp

/** 名称在左、候选在右的一行；候选挤在同一个圆角矩形里，靠一条细分隔线分开，中间不留空隙。 */
@Composable
private fun DanmakuChoiceRow(label: String, labels: List<String>, selected: Int, enabled: Boolean, onSelect: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        // 名称占固定宽度，四条候选才会左右两端对齐，不会因为「屏幕占比」少一个字就变长。
        Text(label, color = Color.White.copy(alpha = if (enabled) .9f else .45f), fontSize = 13.sp,
            modifier = Modifier.width(LabelWidth), maxLines = 1)
        Row(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
            .background(Color.White.copy(alpha = .12f)).selectableGroup()) {
            labels.forEachIndexed { index, text ->
                if (index > 0) {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(Color.White.copy(alpha = .16f)))
                }
                val active = index == selected
                Box(Modifier.weight(1f).fillMaxHeight().testTag("player_danmaku_choice_${label}_$index")
                    .background(if (active) Orange.copy(alpha = .92f) else Color.Transparent)
                    .selectable(selected = active, enabled = enabled, role = Role.RadioButton) { onSelect(index) },
                    contentAlignment = Alignment.Center) {
                    Text(text, color = when {
                        active -> Color.White
                        enabled -> Color.White.copy(alpha = .72f)
                        else -> Color.White.copy(alpha = .32f)
                    }, fontSize = 12.sp, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1, softWrap = false)
                }
            }
        }
    }
}
