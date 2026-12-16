// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.testTag

@Composable
internal fun PlaybackSpeedPopup(
    visible: Boolean, anchor: Rect, origin: Offset, landscape: Boolean,
    style: PlaybackSpeedStyle, speed: Float,
    onSelect: (Float) -> Unit, onPreview: (Float?) -> Unit, onDismiss: () -> Unit,
) {
    PlayerControlPopup(
        visible, anchor, origin, landscape, "player_speed", onDismiss,
        side = style == PlaybackSpeedStyle.SIDE,
        pivotX = if (style == PlaybackSpeedStyle.RULER) .5f else .88f,
    ) {
        key(style) {
            val selection = rememberSpeedSelection(speed, onSelect, onPreview)
            val content = Modifier.testTag("player_speed_${style.key}")
            when (style) {
                PlaybackSpeedStyle.GLASS -> GlassSpeedCard(selection, onDismiss, content.verticalScroll(rememberScrollState()))
                PlaybackSpeedStyle.RULER -> RulerSpeedCard(selection, onDismiss, content.verticalScroll(rememberScrollState()))
                PlaybackSpeedStyle.SIDE -> SideSpeedCard(selection, onDismiss, content)
            }
        }
    }
}
