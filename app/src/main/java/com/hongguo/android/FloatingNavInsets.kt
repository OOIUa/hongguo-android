package com.hongguo.android

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Height of the floating overlay including the system navigation inset, only on main tabs. */
internal val LocalNavClearance = compositionLocalOf { 0.dp }

/** [PaddingValues] with [LocalNavClearance] added to the bottom. */
@Composable
internal fun PaddingValues.plusNavClearance(): PaddingValues {
    val clearance = LocalNavClearance.current
    if (clearance == 0.dp) return this
    val contentPadding = this
    return remember(contentPadding, clearance) {
        NavClearancePadding(contentPadding, clearance)
    }
}

private data class NavClearancePadding(val contentPadding: PaddingValues, val clearance: Dp) : PaddingValues by contentPadding {
    override fun calculateBottomPadding(): Dp = contentPadding.calculateBottomPadding() + clearance
}
