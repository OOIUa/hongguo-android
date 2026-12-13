package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.ReservationOrigin
import com.hongguo.account.protocol.UpcomingRankEntry
import com.hongguo.account.protocol.dramaCalendarId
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

private val MonthDayCnRegex = Regex("(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*[日号]?")
private val MonthDaySepRegex = Regex("(?:\\d{4}[-/.])?(\\d{1,2})[-/.](\\d{1,2})")
private val MonthOnlyRegex = Regex("(\\d{1,2})\\s*月")

/** Extracts a compact two-line tear-off calendar stamp from a schedule string. */
internal fun parseScheduleTearOff(text: String): Pair<String, String> {
    val trimmed = text.trim()
    if (trimmed.contains("明天") || trimmed.contains("明日")) return "即将" to "明日"
    if (trimmed.contains("今天") || trimmed.contains("今日")) return "即将" to "今日"
    if (trimmed.contains("后天")) return "即将" to "后天"
    MonthDayCnRegex.find(trimmed)?.let { m ->
        return "${m.groupValues[1].toIntOrNull() ?: m.groupValues[1]}月" to m.groupValues[2].padStart(2, '0')
    }
    MonthDaySepRegex.find(trimmed)?.let { m ->
        val month = m.groupValues[1].toIntOrNull()
        val day = m.groupValues[2].toIntOrNull()
        if (month != null && month in 1..12 && day != null && day in 1..31) {
            return "${month}月" to day.toString().padStart(2, '0')
        }
    }
    MonthOnlyRegex.find(trimmed)?.let { m ->
        return "${m.groupValues[1].toIntOrNull() ?: m.groupValues[1]}月" to "待定"
    }
    return "排期" to "待定"
}

@Composable
internal fun ScheduleTearOffBadge(
    topLabel: String,
    bottomLabel: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, if (highlighted) AccentBorder else Line, RoundedCornerShape(12.dp))
            .background(CardSurface),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(if (highlighted) Orange else Cream)
                .padding(vertical = 2.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = topLabel,
                color = if (highlighted) OnOrange else Muted,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = bottomLabel,
                color = if (highlighted) AccentText else Ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
            )
        }
    }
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
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UpcomingBoardTab("官方预约榜", selected = !showMine, tag = "calendar_official_upcoming") { showMine = false }
            val myCount = account.reservations.size
            UpcomingBoardTab(
                label = if (signedIn && myCount > 0) "我的预约 ($myCount)" else "我的预约",
                selected = showMine,
                tag = "calendar_my_upcoming",
            ) { showMine = true }
            Spacer(Modifier.weight(1f))
            if (!showMine) {
                IconButton(
                    onClick = { load(1) },
                    enabled = !board.loading,
                    modifier = Modifier.size(36.dp).testTag("calendar_refresh_official_upcoming"),
                ) {
                    Icon(AppIcons.Refresh, "刷新官方预约榜", tint = Muted, modifier = Modifier.size(18.dp))
                }
            } else if (signedIn) {
                TextButton(
                    onClick = accountModel::refresh,
                    enabled = !account.busy,
                    modifier = Modifier.testTag("calendar_sync_reservations"),
                ) {
                    Text(if (account.busy) "同步中…" else "同步预约", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        HorizontalDivider(color = Line, thickness = 1.dp)

        if (showMine) {
            UpcomingScheduleList(
                account = account,
                accountModel = accountModel,
                onOpenDrama = model::openDrama,
                onOpenAccount = { model.selectTab(AppTab.ACCOUNT) },
                onRefresh = accountModel::refresh,
                modifier = Modifier.weight(1f),
            )
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("calendar_official_upcoming_list"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                itemsIndexed(board.entries, key = { _, entry -> entry.series.id }) { index, entry ->
                    OfficialUpcomingRow(
                        entry = entry,
                        showConnector = index < board.entries.lastIndex,
                        reservationAction = {
                            if (signedIn) CalendarReservationAction(entry, account, accountModel)
                        },
                    )
                }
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

private val NonLiveActionTag = Regex("动漫|动画|漫画|漫剧|AI|合集", RegexOption.IGNORE_CASE)

/** The first tag on the mixed ranking is the format. Genre tags alone cannot identify a live-action drama. */
internal fun UpcomingRankEntry.isLiveActionReservation(): Boolean =
    series.tags.substringBefore('·').trim() == "真人剧" && !NonLiveActionTag.containsMatchIn(series.tags) &&
        dramaCalendarId(series.id) != null

@Composable
private fun CalendarReservationAction(entry: UpcomingRankEntry, account: AccountState, accountModel: AccountViewModel) {
    val series = entry.series
    val liveAction = entry.isLiveActionReservation()
    val card = account.reservationCard(series.id)
    if (card != null) {
        val itemId = account.reservationItemIds[card.id] ?: card.id.removePrefix("reservation:")
        val origin = if (liveAction && itemId == series.id && card.id !in account.reservationOnlineIds) {
            ReservationOrigin.DRAMA_CALENDAR
        } else ReservationOrigin.DEFAULT
        CancelReservationButton(card, account, accountModel, origin)
        return
    }
    if (!liveAction) return

    val owner = accountModel.ownerKey
    val busy = series.id in account.reservationBusyIds
    val enabled = owner != null && !account.busy && !busy
    var confirming by remember(series.id, owner, enabled) { mutableStateOf(false) }
    TextButton(
        onClick = { confirming = true },
        enabled = enabled,
        modifier = Modifier.testTag("calendar_reserve_${series.id}"),
    ) { Text(if (busy) "处理中…" else "预约", fontSize = 12.sp) }

    if (confirming) {
        val work = RelatedWork(
            series = series,
            season = "",
            upcoming = true,
            releaseText = entry.expectedPublishText,
            reservationOrigin = ReservationOrigin.DRAMA_CALENDAR,
        )
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("预约这部作品？") },
            text = {
                val release = work.releaseText.takeIf { it.isNotBlank() }?.let { "（$it）" }.orEmpty()
                Text("将在红果账号中预约《${series.title}》$release，上线后可在账号的预约列表查看。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirming = false
                        accountModel.reserve(work, expectedOwner = owner)
                    },
                    modifier = Modifier.testTag("calendar_reserve_confirm"),
                ) { Text("预约") }
            },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun UpcomingBoardTab(label: String, selected: Boolean, tag: String, onSelect: () -> Unit) {
    Surface(
        color = if (selected) SoftOrange else CardSurface,
        shape = CircleShape,
        border = BorderStroke(1.dp, if (selected) AccentBorder else Line),
        modifier = Modifier
            .clip(CircleShape)
            .selectable(selected = selected, role = Role.Tab, onClick = onSelect)
            .testTag(tag),
    ) {
        Text(
            text = label,
            color = if (selected) AccentText else Muted,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun OfficialUpcomingRow(
    entry: UpcomingRankEntry,
    showConnector: Boolean,
    reservationAction: @Composable () -> Unit,
) {
    val series = entry.series
    val publishText = entry.expectedPublishText.ifBlank { "待公布上线时间" }
    val (topStamp, bottomStamp) = parseScheduleTearOff(publishText)
    val highlighted = bottomStamp == "明日" || bottomStamp == "今日"
    val tagTokens = series.tags
        .split("·", "/", "、", ",", "，", " ")
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .take(2)

    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Left tear-off calendar node + subtle timeline connector
        Column(
            modifier = Modifier.fillMaxHeight(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            ScheduleTearOffBadge(topLabel = topStamp, bottomLabel = bottomStamp, highlighted = highlighted)
            if (showConnector) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .padding(top = 6.dp)
                        .clip(CircleShape)
                        .background(Line),
                )
            }
        }

        // Right polished schedule card
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = CardSurface,
            border = BorderStroke(1.dp, Line),
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .width(62.dp)
                        .aspectRatio(DramaPosterRatio)
                        .clip(RoundedCornerShape(11.dp))
                        .background(Cream),
                ) {
                    Cover(series.cover, series.title, Modifier.fillMaxSize())
                    if (entry.rank in 1..3) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(4.dp)
                                .clip(RoundedCornerShape(5.dp))
                                .background(editorialRankMedalColor(entry.rank))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                        ) {
                            Text("TOP${entry.rank}", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black)
                        }
                    }
                }
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = series.title,
                        color = Ink,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (tagTokens.isNotEmpty()) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            tagTokens.forEach { token ->
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(Cream)
                                        .padding(horizontal = 6.dp, vertical = 2.dp),
                                ) {
                                    Text(token, color = Muted, fontSize = 10.sp, maxLines = 1)
                                }
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = publishText,
                            color = AccentInk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (entry.subscribeText.isNotBlank()) {
                            Spacer(Modifier.width(6.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(AppIcons.Bookmark, contentDescription = null, tint = Muted, modifier = Modifier.size(12.dp))
                                Text(entry.subscribeText, color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                            }
                        }
                    }
                    reservationAction()
                }
            }
        }
    }
}
