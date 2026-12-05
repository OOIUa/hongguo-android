package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 还原自 phase9 反编译：docs/decompiled-phase9/com/hongguo/android/ui/coui/PageContentPadding.java
 * （原编译自 CouiPage.kt）。
 *
 * 在 innerPadding 基础上：顶部再加 12.dp，底部取 innerPadding 与 navBottom
 * 的较大值，左右不变。
 *
 * 与 `.claude/skills/coui-app/references/scaffold.md` 的模板一致：无默认值，
 * 调用处（CouiPageScaffold）总是显式传入 navBottom。注意 phase9 反编译的
 * 构造函数带 DefaultConstructorMarker（见 docs/decompiled-phase9），说明
 * phase9 的版本可能有默认值，但模板里没有，且无默认值不影响任何调用处。
 */
internal class PageContentPadding(
    private val innerPadding: PaddingValues,
    private val navBottom: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) =
        innerPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding() =
        innerPadding.calculateTopPadding() + 12.dp

    override fun calculateRightPadding(layoutDirection: LayoutDirection) =
        innerPadding.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding() =
        maxOf(innerPadding.calculateBottomPadding(), navBottom)
}
