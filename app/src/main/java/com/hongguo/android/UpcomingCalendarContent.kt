package com.hongguo.android

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.UpcomingRankEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private data class UpcomingBoardState(
    val entries: List<UpcomingRankEntry> = emptyList(),
    val page: Int = 0,
    val totalPages: Int = 0,
    val loading: Boolean = false,
    val error: String? = null,
    val failedPage: Int = 1,
) {
    val hasMore: Boolean get() = page > 0 && page < totalPages
}

@Composable
internal fun UpcomingCalendarContent(
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    modifier: Modifier = Modifier,
) {
    var showMine by rememberSaveable { mutableStateOf(false) }
    var board by remember { mutableStateOf(UpcomingBoardState()) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val account by accountModel.state.collectAsStateWithLifecycle()
    val signedIn = account.sessionStatus == AccountSessionStatus.LOGGED_IN

    fun load(page: Int) {
        if (board.loading) return
        val previous = board
        board = previous.copy(loading = true, error = null)
        scope.launch {
            try {
                val result = model.loadCalendarUpcoming(page)
                val entries = if (page == 1) result.entries else previous.entries + result.entries
                board = UpcomingBoardState(entries.distinctBy { it.series.id }, result.page, result.totalPages)
                if (page == 1) listState.scrollToItem(0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                board = previous.copy(loading = false, error = readableFailure(error, "加载预约榜"), failedPage = page)
            }
        }
    }

    LaunchedEffect(showMine) {
        if (!showMine && board.page == 0 && board.error == null) load(1)
    }
    LaunchedEffect(showMine, signedIn) {
        if (showMine && signedIn && !account.busy) accountModel.refresh()
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UpcomingBoardTab("官方预约榜", selected = !showMine, tag = "calendar_official_upcoming") { showMine = false }
            UpcomingBoardTab("我的预约", selected = showMine, tag = "calendar_my_upcoming") { showMine = true }
            Spacer(Modifier.weight(1f))
            if (!showMine) {
                IconButton(onClick = { load(1) }, enabled = !board.loading, modifier = Modifier.testTag("calendar_refresh_official_upcoming")) {
                    Icon(AppIcons.Refresh, "刷新官方预约榜", tint = Ink)
                }
            } else if (signedIn) {
                TextButton(onClick = accountModel::refresh, enabled = !account.busy, modifier = Modifier.testTag("calendar_sync_reservations")) {
                    Text(if (account.busy) "同步中…" else "同步预约", color = AccentInk, fontSize = 13.sp)
                }
            }
        }

        if (showMine) {
            UpcomingScheduleList(
                account = account,
                onOpenDrama = model::openDrama,
                onOpenAccount = { model.selectTab(AppTab.ACCOUNT) },
                onRefresh = accountModel::refresh,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("calendar_official_upcoming_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(board.entries, key = { it.series.id }) { OfficialUpcomingRow(it) }
                when {
                    board.loading -> item { LoadAheadFooter("calendar_official_upcoming_loading") }
                    board.error != null -> item(key = "retry") {
                        board.error?.let { FailurePanel(it, onRetry = { load(board.failedPage) }) }
                    }
                    board.hasMore -> item(key = "next_page") {
                        LaunchedEffect(board.page) { load(board.page + 1) }
                        LoadAheadFooter("calendar_official_upcoming_loading_more")
                    }
                    board.page > 0 && board.entries.isEmpty() -> item {
                        EmptyPrompt("暂无待上线作品", "可以刷新榜单或稍后查看。")
                    }
                }
            }
        }
    }
}

@Composable
private fun UpcomingBoardTab(label: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    Surface(
        color = if (selected) SoftOrange else CardSurface,
        shape = CircleShape,
        modifier = Modifier.border(1.dp, if (selected) Orange.copy(alpha = 0.5f) else Line, CircleShape)
            .clip(CircleShape).selectable(selected = selected, role = Role.Tab, onClick = onSelect).testTag(tag),
    ) {
        Text(label, color = if (selected) AccentInk else Ink, fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp))
    }
}

@Composable
private fun OfficialUpcomingRow(entry: UpcomingRankEntry) {
    val series = entry.series
    Surface(shape = RoundedCornerShape(14.dp), color = CardSurface, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Cover(series.cover, series.title, Modifier.width(64.dp).aspectRatio(DramaPosterRatio))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(series.title, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                val details = listOfNotNull(
                    entry.subscribeText.takeIf { it.isNotBlank() },
                    series.tags.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                if (details.isNotEmpty()) {
                    Text(details, color = Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text(entry.expectedPublishText.ifBlank { "待公布上线时间" }, color = AccentInk, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (entry.rank > 0) Text(entry.rank.toString(), color = Muted, fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold)
        }
    }
}
