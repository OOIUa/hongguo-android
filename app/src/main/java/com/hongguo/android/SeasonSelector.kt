// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.RelatedWorks
import com.hongguo.account.protocol.SeasonChoice

@Composable
internal fun SeasonSelector(
    detail: DramaDetail,
    state: HongguoUiState,
    accountModel: AccountViewModel,
    dark: Boolean = true,
    onPlay: (RelatedWork) -> Unit,
) {
    if (state.detail?.id != detail.id) return
    SeasonRow(detail.id, rememberSeasonChoices(state), accountModel, dark, onPlay)
}

@Composable
internal fun rememberSeasonChoices(state: HongguoUiState): List<SeasonChoice> {
    val detail = state.detail ?: return emptyList()
    if (state.offlinePlayback || state.related.isEmpty()) return emptyList()
    return remember(detail.id, detail.title, state.related) {
        RelatedWorks.seasonChoices(detail.id, detail.title, state.related)
    }
}

/** Keep the current season visible when a long series opens, including in the narrow TV panel. */
@Composable
internal fun SeasonRow(
    seriesId: String,
    choices: List<SeasonChoice>,
    accountModel: AccountViewModel,
    dark: Boolean = true,
    onPlay: (RelatedWork) -> Unit,
) {
    if (choices.isEmpty()) return
    key(seriesId) {
        val current = choices.indexOfFirst { it.work == null }
        val scroll = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            LazyRow(Modifier.weight(1f).testTag("season_selector"), state = scroll,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(choices, key = { it.number }) { choice ->
                    val work = choice.work
                    if (work != null && work.upcoming) {
                        UpcomingSeason(choice.number, work, accountModel, dark)
                    } else {
                        SeasonButton(choice.number, dark, current = work == null) {
                            if (work != null) onPlay(work)
                        }
                    }
                }
            }
            // Leave the first season aligned with the first episode for D-pad Up navigation.
            Text("已知 ${choices.size} 季", color = if (dark) Color.White.copy(alpha = .75f) else Muted,
                fontSize = 12.sp, maxLines = 1, modifier = Modifier.testTag("season_count"))
        }
    }
}

@Composable
private fun UpcomingSeason(number: Int, work: RelatedWork, accountModel: AccountViewModel, dark: Boolean) {
    val account by accountModel.reservationState.collectAsStateWithLifecycle()
    val local by accountModel.localState.collectAsStateWithLifecycle()
    val id = work.series.id
    val action = account.reservationAction(id, account.reservationCard(id),
        accountModel.sessionKey, accountModel.ownerKey, local.ready)
    var confirming by remember(id, action) { mutableStateOf(false) }
    if (confirming) {
        ReservationConfirmation(action, accountModel, work.series.title, work, "season_reserve_confirm") {
            confirming = false
        }
    }
    SeasonButton(number, dark, action = action, release = work.releaseText.ifBlank { "待上线" }) {
        confirming = true
    }
}

@Composable
private fun SeasonButton(
    number: Int,
    dark: Boolean,
    current: Boolean = false,
    action: ReservationAction? = null,
    release: String = "",
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val background = when {
        current -> Orange
        dark -> Color.White.copy(alpha = .10f)
        else -> CardSurface
    }
    val text = when {
        current -> OnOrange
        dark -> Color.White
        else -> Ink
    }
    val click = if (current) Modifier else Modifier.focusProperties { canFocus = action?.enabled != false }
        .reservationFocus(shape)
        .clickable(enabled = action?.enabled != false, role = Role.Button,
            onClickLabel = action?.label ?: "播放第${number}季", onClick = onClick)
    Row(
        Modifier.testTag("season_$number").clip(shape).background(background)
            .semantics(mergeDescendants = true) { selected = current }
            .then(click).heightIn(min = 46.dp).padding(horizontal = 14.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Text("第${number}季", fontSize = 14.sp, color = text,
            fontWeight = if (current) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
        if (action != null) {
            Column {
                Text(if (action.reserved && !action.busy) "已预约" else action.label,
                    fontWeight = FontWeight.SemiBold, color = if (dark) PlayerOverlayAccent else AccentInk,
                    fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1)
                Text(release, color = if (dark) Color.White.copy(alpha = .72f) else Muted,
                    fontSize = 11.sp, lineHeight = 15.sp, maxLines = 1)
            }
        }
    }
}
