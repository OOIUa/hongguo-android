package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.PaddingValues
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.blur.LayerBackdrop

/**
 * 还原自 phase9 反编译：docs/decompiled-phase9/com/hongguo/android/ui/coui/CouiPageContentScope.java
 * （原编译自 CouiPage.kt）。
 *
 * CouiPage 内容 lambda 的接收者：交给页面内容用的内边距、滚动行为和背景层。
 */
class CouiPageContentScope(
    val contentPadding: PaddingValues,
    val scrollBehavior: ScrollBehavior,
    val backdrop: LayerBackdrop?,
)
