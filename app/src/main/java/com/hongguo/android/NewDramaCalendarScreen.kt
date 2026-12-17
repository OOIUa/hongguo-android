// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import java.util.Calendar

@Composable
internal fun NewDramaCalendarEntryButton(model: HongguoViewModel, tag: String) {
    IconButton(onClick = model::openNewDramaCalendar, modifier = Modifier.testTag(tag)) {
        Icon(AppIcons.CalendarMonth, "新剧上新日历", tint = Ink)
    }
}

private enum class CalendarTab(val label: String) {
    TODAY("今日上新"),
    RECENT_14("近 14 天"),
    UPCOMING("即将上线"),
}

internal fun calendarLoadAheadOffset(feed: FeedState, lastVisibleIndex: Int): Int? =
    feed.nextOffset.takeIf { it > 0 && lastVisibleIndex >= 0 && shouldLoadAhead(feed, feed.items.lastIndex - lastVisibleIndex) }

private data class TodayCalendarStamp(val monthLabel: String, val dayLabel: String, val weekdayLabel: String)

private fun currentCalendarStamp(): TodayCalendarStamp {
    val cal = Calendar.getInstance()
    val month = cal.get(Calendar.MONTH) + 1
    val day = cal.get(Calendar.DAY_OF_MONTH)
    val weekday = when (cal.get(Calendar.DAY_OF_WEEK)) {
        Calendar.SUNDAY -> "周日"
        Calendar.MONDAY -> "周一"
        Calendar.TUESDAY -> "周二"
        Calendar.WEDNESDAY -> "周三"
        Calendar.THURSDAY -> "周四"
        Calendar.FRIDAY -> "周五"
        else -> "周六"
    }
    return TodayCalendarStamp("${month}月", day.toString().padStart(2, '0'), weekday)
}

@Composable
internal fun NewDramaCalendarScreen(
    model: HongguoViewModel,
    accountModel: AccountViewModel,
) {
    BackHandler(enabled = LocalPageActive.current, onBack = model::closeNewDramaCalendar)
    var tab by rememberSaveable { mutableStateOf(CalendarTab.TODAY) }
    var latestGenre by rememberSaveable { mutableStateOf("short_play") }
    var recentGenre by rememberSaveable { mutableStateOf("short_play") }
    val genre = if (tab == CalendarTab.RECENT_14) recentGenre else latestGenre
    val latestLabel = if (latestGenre == "short_play") CalendarTab.TODAY.label else "近 7 天上新"
    var feed by remember(tab, genre) { mutableStateOf(FeedState(loading = true)) }
    var loadJob by remember(tab, genre) { mutableStateOf<Job?>(null) }
    var loadGeneration by remember(tab, genre) { mutableIntStateOf(0) }
    val scope = key(tab, genre) { rememberCoroutineScope() }
    val gridState = key(tab, genre) { rememberLazyGridState() }
    val todayStamp = remember { currentCalendarStamp() }
    val tabIndicator = rememberTabIndicator()
    val palette = LocalHongguoPalette.current
    val ink = palette.heroInk

    fun loadFeed(resumeOffset: Int? = null) {
        if (tab == CalendarTab.UPCOMING) return
        if (resumeOffset != null && (feed.loading || feed.loadingMore || resumeOffset != feed.nextOffset)) return
        val previous = if (resumeOffset == null) FeedState() else feed
        val offset = resumeOffset ?: 0
        val recent14 = tab == CalendarTab.RECENT_14
        if (resumeOffset == null) loadGeneration++
        loadJob?.cancel()
        feed = previous.copy(
            loading = previous.items.isEmpty(),
            loadingMore = previous.items.isNotEmpty(),
            error = null,
        )
        loadJob = scope.launch {
            try {
                val page = model.loadCalendarPage(genre, recent14, offset, previous.items.map { it.id })
                ensureActive()
                val merged = (previous.items + page.items).distinctBy { it.id }
                val hasNextPage = page.hasMore && page.nextOffset > offset && merged.size > previous.items.size
                val retry = page.retryNeeded || (page.hasMore && !hasNextPage)
                feed = FeedState(
                    items = merged,
                    hasMore = !retry && hasNextPage,
                    nextOffset = page.nextOffset.coerceAtLeast(offset),
                    error = if (retry) "暂时无法继续加载新剧，请重试" else null,
                    loaded = true,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                ensureActive()
                feed = feed.copy(loading = false, loadingMore = false, error = readableFailure(error, "加载新剧"))
            }
        }
    }

    LaunchedEffect(tab, genre) {
        loadFeed()
    }

    Column(Modifier.fillMaxSize().background(Canvas).testTag("new_drama_calendar_screen")) {
        EditorialHeroHeader(
            onBack = model::closeNewDramaCalendar,
            backTag = "calendar_back",
            centerContent = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Tear-off calendar badge
                    val stampShape = RoundedCornerShape(10.dp)
                    val stampBorder = palette.heroSelectionBorder ?: Color.White.copy(alpha = 0.28f)
                    Column(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(stampShape)
                            .border(1.dp, stampBorder, stampShape)
                            .background(if (palette.isDark) palette.card else Color.White.copy(alpha = 0.14f)),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(if (palette.isDark) palette.accentText.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.24f))
                                .padding(vertical = 1.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(todayStamp.monthLabel, color = if (palette.isDark) palette.accentText else Color.White,
                                fontSize = 8.sp, fontWeight = FontWeight.Bold, lineHeight = 10.sp)
                        }
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(todayStamp.dayLabel, color = ink, fontSize = 13.sp, fontWeight = FontWeight.Black, lineHeight = 14.sp)
                        }
                    }
                    Column {
                        Text("新剧上新日历", color = ink, fontSize = 17.sp, fontWeight = FontWeight.Black)
                        Text("${todayStamp.weekdayLabel}上新 · 热剧排期抢先看", color = ink.copy(alpha = 0.78f), fontSize = 11.sp)
                    }
                }
            },
            trailingAction = if (tab != CalendarTab.UPCOMING) {
                {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(palette.heroControl)
                            .clickable(enabled = !feed.loading, role = Role.Button) { loadFeed() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Refresh, contentDescription = "刷新新剧", tint = ink, modifier = Modifier.size(18.dp))
                    }
                }
            } else {
                null
            },
            bottomContent = {
                val trackBorder = if (palette.isDark) Modifier.border(0.8.dp, Color.White.copy(alpha = 0.14f), CircleShape) else Modifier
                val inactiveInk = ink.copy(alpha = if (palette.isDark) 0.80f else 0.90f)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.22f))
                        .then(trackBorder)
                        .padding(3.dp)
                        .slidingPill(tabIndicator, tab, palette.heroSelection, corner = 18.dp, border = palette.heroSelectionBorder),
                ) {
                    CalendarTab.entries.forEach { item ->
                        val selected = tab == item
                        val textColor by animatedTabColor(selected, palette.heroSelectionInk, inactiveInk)
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .tabAnchor(tabIndicator, item)
                                .clip(CircleShape)
                                .clickable(role = Role.Tab) { tab = item }
                                .semantics { this.selected = selected }
                                .heightIn(min = 34.dp)
                                .testTag("calendar_tab_${item.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = if (item == CalendarTab.TODAY) latestLabel else item.label,
                                color = textColor,
                                fontSize = 13.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                            )
                        }
                    }
                }
            },
        )

        if (tab != CalendarTab.UPCOMING) {
            // Secondary genre strip + count pill
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                DiscoverGenres.forEach { (key, label) ->
                    val selected = genre == key
                    Surface(
                        shape = CircleShape,
                        color = if (selected) SoftOrange else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, AccentBorder) else null,
                        modifier = Modifier
                            .clip(CircleShape)
                            .selectable(selected = selected, role = Role.Tab) {
                                if (tab == CalendarTab.TODAY) latestGenre = key else recentGenre = key
                            }
                            .testTag("calendar_genre_$key"),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) AccentText else Muted,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                if (feed.items.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Cream)
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text("已更新 ${feed.items.size} 部", color = Muted, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            HorizontalDivider(color = Line, thickness = 1.dp)
        }

        if (tab == CalendarTab.UPCOMING) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
                UpcomingCalendarContent(
                    model = model,
                    accountModel = accountModel,
                    modifier = Modifier.fillMaxSize().then(if (isWideLayout()) Modifier.widthIn(max = 780.dp) else Modifier),
                )
            }
        } else {
            val columns = if (isWideLayout()) 5 else 3
            val showLead = tab == CalendarTab.TODAY && feed.items.isNotEmpty()
            val leadCard = if (showLead) feed.items.first() else null
            val gridCards = if (showLead) feed.items.drop(1) else feed.items

            LaunchedEffect(gridState, loadGeneration) {
                snapshotFlow {
                    val lastVisible = gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1
                    calendarLoadAheadOffset(feed, lastVisible)
                }.filterNotNull().distinctUntilChanged().collect { offset -> loadFeed(offset) }
            }
            CoverPreloadEffect(
                items = feed.items,
                lastVisibleIndex = { gridState.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1 },
                totalItems = { gridState.layoutInfo.totalItemsCount },
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("calendar_grid"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (feed.loading && feed.items.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 48.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = Orange)
                        }
                    }
                }
                if (!feed.loading && feed.error == null && feed.items.isEmpty() && feed.loaded) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        EmptyPrompt(
                            title = when {
                                tab == CalendarTab.RECENT_14 -> "近 14 天暂无新剧数据"
                                genre == "short_play" -> "今日暂未发现新上架短剧"
                                else -> "近 7 天暂无上新"
                            },
                            subtitle = "可以切换其他分类，或点击右上角刷新。",
                        )
                    }
                }
                if (leadCard != null) {
                    item(key = "calendar_lead_${leadCard.id}", span = { GridItemSpan(maxLineSpan) }) {
                        CalendarFeaturedLeadCard(
                            card = leadCard,
                            badge = if (genre == "short_play") "今日首推" else "近期首推",
                            onOpen = { model.openDrama(leadCard) },
                            onPlay = { model.playDrama(leadCard) },
                        )
                    }
                    if (gridCards.isNotEmpty()) {
                        item(key = "calendar_more_heading", span = { GridItemSpan(maxLineSpan) }) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                Box(Modifier.width(3.5.dp).height(14.dp).clip(CircleShape).background(Orange))
                                Text(
                                    text = if (genre == "short_play") "更多新上架剧集" else "更多近期新剧",
                                    color = Ink,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.weight(1f),
                                )
                                Text("按上新时间", color = Muted, fontSize = 11.sp)
                            }
                        }
                    }
                } else if (tab == CalendarTab.RECENT_14 && gridCards.isNotEmpty()) {
                    item(key = "calendar_recent_heading", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(SoftOrange)
                                    .padding(horizontal = 8.dp, vertical = 3.dp),
                            ) {
                                Text("近 14 天热新", color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                            HorizontalDivider(Modifier.weight(1f), color = Line)
                        }
                    }
                }
                itemsIndexed(gridCards, key = { _, card -> card.id }) { index, card ->
                    EditorialPosterTile(
                        card = card,
                        tag = "calendar_item_${card.id}",
                        topBadge = if (tab == CalendarTab.TODAY && index < 3) "NEW" else null,
                    ) { model.openDrama(card) }
                }
                if (feed.loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Orange)
                        }
                    }
                }
                feed.error?.let { err ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        FailurePanel(err, onRetry = { loadFeed(feed.nextOffset) }, tag = "calendar_retry")
                    }
                }
                if (feed.loaded && feed.items.isNotEmpty() && !feed.hasMore && !feed.loadingMore && feed.error == null) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Text(
                            "已显示全部新剧",
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag("calendar_end"),
                            color = Muted,
                            fontSize = 12.sp,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarFeaturedLeadCard(
    card: DramaCard,
    badge: String,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
) {
    Surface(
        onClick = onOpen,
        color = CardSurface,
        shape = RoundedCornerShape(18.dp),
        border = BorderStroke(1.dp, Line),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(86.dp)
                    .aspectRatio(DramaPosterRatio)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Cream),
            ) {
                Cover(card.cover, card.title, Modifier.fillMaxSize())
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Orange)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (card.episodeCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SoftOrange)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    ) {
                        Text("全 ${card.episodeCount} 集", color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Text(
                    text = card.title,
                    color = Ink,
                    fontSize = 16.sp,
                    lineHeight = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (card.summary.isNotBlank()) {
                    Text(
                        text = card.summary,
                        color = Muted,
                        fontSize = 12.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    onClick = onPlay,
                    shape = CircleShape,
                    color = Orange,
                    modifier = Modifier.padding(top = 2.dp).heightIn(min = 34.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(AppIcons.PlayFilled, contentDescription = null, tint = OnOrange, modifier = Modifier.size(14.dp))
                        Text("立即看", color = OnOrange, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpcomingScheduleList(
    accountModel: AccountViewModel,
    onOpenDrama: (DramaCard) -> Unit,
    modifier: Modifier = Modifier,
) {
    val account by accountModel.reservationState.collectAsStateWithLifecycle()
    val local by accountModel.localState.collectAsStateWithLifecycle()
    val signedIn = account.sessionStatus == AccountSessionStatus.LOGGED_IN && accountModel.ownerKey != null
    val refreshing = local.refreshing || (signedIn && account.busy)
    LaunchedEffect(accountModel) { accountModel.checkLocalReservations() }
    LaunchedEffect(accountModel, signedIn, account.profile?.id) {
        if (signedIn && !account.busy) accountModel.refresh()
    }
    val upcoming = account.reservations
        .filter { it.card.id !in account.reservationOnlineIds }
        .sortedWith(compareBy<LibraryEntry>({ if (it.updatedAt > 0L) 0 else 1 }, { it.updatedAt }))
    val online = account.reservations.filter { it.card.id in account.reservationOnlineIds }
    val grouped = upcoming.groupBy { entry ->
        releaseDateHeading(account.reservationReleaseTexts[entry.card.id].orEmpty(), entry.updatedAt)
    }

    LazyColumn(
        modifier = modifier.fillMaxWidth().testTag("calendar_upcoming_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item(key = "reservation_settings") {
            Surface(shape = RoundedCornerShape(16.dp), color = CardSurface, border = BorderStroke(1.dp, Line)) {
                Column {
                    Box(Modifier.reservationFocus(RoundedCornerShape(16.dp))) {
                        ReservationReminderControl(accountModel)
                    }
                    HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 16.dp))
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        val count = account.localReservationIds.size
                        Text(
                            if (signedIn) "共 ${account.reservations.size} 部 · 本机 $count 部" else "本机预约 $count 部",
                            color = Muted, fontSize = 13.sp, modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = {
                                accountModel.refreshLocalReservations()
                                if (signedIn && !account.busy) accountModel.refresh()
                            },
                            enabled = !refreshing,
                            modifier = Modifier.testTag("calendar_sync_reservations").reservationFocus(),
                        ) {
                            Text(if (refreshing) "刷新中…" else "刷新排期", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        local.error?.let { err ->
            item(key = "reservation_local_error") {
                AccountNotice(err, "重试", accountModel::refreshLocalReservations, !local.refreshing, "calendar_local_error")
            }
        }
        account.reservationsError?.let { err ->
            item(key = "reservation_cloud_error") {
                AccountNotice(err, "重试", accountModel::refresh, signedIn && !account.busy, "calendar_upcoming_error")
            }
        }
        if (upcoming.isEmpty() && online.isEmpty() && account.reservationsError == null && local.error == null) {
            item {
                EmptyPrompt(
                    title = if (refreshing || !local.ready) "正在读取预约排期…" else "暂无预约中的新剧",
                    subtitle = "在官方预约榜或剧集详情的「相关作品」中预约新剧，就能在这里查看上线时间。",
                )
            }
        }
        if (online.isNotEmpty()) {
            item(key = "heading_online") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(StatusOk))
                    Text("已上线 · 可立即观看", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier.clip(CircleShape).background(StatusOkSoft).padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Text("${online.size} 部", color = StatusOk, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            items(online, key = { "online_${it.card.id}" }) { entry ->
                Surface(
                    onClick = { onOpenDrama(entry.card) },
                    color = CardSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth().testTag("reservation_online_${entry.card.id}")
                        .reservationFocus(RoundedCornerShape(16.dp)),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier.width(56.dp).aspectRatio(DramaPosterRatio).clip(RoundedCornerShape(10.dp)).background(Cream),
                        ) {
                            Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.card.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (entry.card.episodeCount > 0) {
                                Text("全 ${entry.card.episodeCount} 集", color = Muted, fontSize = 11.sp)
                            }
                            Text("已上线 · 点击立即观看", color = StatusOk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            CancelReservationButton(entry.card, account, accountModel, localReady = local.ready)
                        }
                        Surface(shape = CircleShape, color = Orange) {
                            Text(
                                "去观看",
                                color = OnOrange,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        grouped.forEach { (heading, entries) ->
            item(key = "heading_$heading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Orange))
                    Text(heading, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Text("${entries.size} 部", color = Muted, fontSize = 12.sp)
                }
            }
            items(entries, key = { "upcoming_${heading}_${it.card.id}" }) { entry ->
                val label = releaseLabel(account.reservationReleaseTexts[entry.card.id].orEmpty(), entry.updatedAt)
                    .ifEmpty { "待公布上线时间" }
                val (topStamp, bottomStamp) = parseScheduleTearOff(label)
                Surface(
                    color = CardSurface,
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScheduleTearOffBadge(topLabel = topStamp, bottomLabel = bottomStamp, highlighted = bottomStamp == "明日" || bottomStamp == "今日")
                        Box(
                            Modifier.width(52.dp).aspectRatio(DramaPosterRatio).clip(RoundedCornerShape(10.dp)).background(Cream),
                        ) {
                            Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(entry.card.title, color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(label, color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            CancelReservationButton(entry.card, account, accountModel, localReady = local.ready)
                        }
                    }
                }
            }
        }
    }
}
