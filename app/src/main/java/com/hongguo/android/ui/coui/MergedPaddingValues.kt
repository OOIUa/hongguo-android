package com.hongguo.android.ui.coui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

/**
 * 还原自 phase9 反编译：docs/decompiled-phase9/com/hongguo/android/ui/coui/MergedPaddingValues.java
 * （原编译自 CouiScreenHost.kt）。
 *
 * 把两组 PaddingValues 四个方向分别相加。供 CouiScreenHost 的
 * `mergedWith`（PaddingValues 合并）使用。
 */
internal class MergedPaddingValues(
    private val first: PaddingValues,
    private val second: PaddingValues,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection) =
        first.calculateLeftPadding(layoutDirection) + second.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding() =
        first.calculateTopPadding() + second.calculateTopPadding()

    override fun calculateRightPadding(layoutDirection: LayoutDirection) =
        first.calculateRightPadding(layoutDirection) + second.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding() =
        first.calculateBottomPadding() + second.calculateBottomPadding()
}

/** 把两组 PaddingValues 合并为 [MergedPaddingValues]。 */
internal fun PaddingValues.mergedWith(other: PaddingValues): PaddingValues =
    MergedPaddingValues(this, other)
