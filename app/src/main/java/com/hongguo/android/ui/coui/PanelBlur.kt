package com.hongguo.android.ui.coui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color

/**
 * 还原自 phase9 反编译：docs/decompiled-phase9/com/hongguo/android/ui/coui/PanelBlur.java
 * （原编译自 CouiBlur.kt）。
 *
 * 播放器侧边面板 / 弹窗的模糊背景：一组 Modifier + 底色，由
 * `CouiBlurKt.panelBlur` 返回。与
 * `.claude/skills/coui-app/references/scaffold.md` 的模板一致，无默认值。
 */
@Immutable
class PanelBlur(
    val backgroundModifier: Modifier,
    val backgroundColor: Color,
)
