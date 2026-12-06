// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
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
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@Composable
internal fun NewDramaCalendarEntryButton(model: HongguoViewModel, tag: String) {
    IconButton(onClick = model::openNewDramaCalendar, modifier = Modifier.testTag(tag)) {
        Icon(Icons.Rounded.CalendarMonth, "新剧上新日历", tint = Ink)
    }
}

private enum class CalendarTab(val label: String) {
    TODAY("今日上新"),
    RECENT_14("近 14 天"),
    UPCOMING("即将上线"),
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
    val scope = key(tab, genre) { rememberCoroutineScope() }
    val gridState = key(tab, genre) { rememberLazyGridState() }

    fun loadFeed(append: Boolean) {
        if (tab == CalendarTab.UPCOMING) return
        if (append && (feed.loading || feed.loadingMore || !feed.hasMore)) return
        val offset = if (append) feed.nextOffset else 0
        val seen = if (append) feed.items.map { it.id } else emptyList()
        loadJob?.cancel()
        feed = if (append) feed.copy(loadingMore = true, error = null)
        else FeedState(loading = true)
        val currentTab = tab
        loadJob = scope.launch {
            try {
                val page = when (currentTab) {
                    CalendarTab.TODAY -> model.loadCalendarLatest(genre, offset, seen)
                    CalendarTab.RECENT_14 -> model.loadCalendarRecent14(genre, offset, seen)
                    CalendarTab.UPCOMING -> return@launch
                }
                ensureActive()
                val merged = if (append) (feed.items + page.items).distinctBy { it.id } else page.items.distinctBy { it.id }
                feed = FeedState(
                    items = merged,
                    loading = false,
                    loadingMore = false,
                    hasMore = page.hasMore && (!append || merged.size > feed.items.size),
                    nextOffset = page.nextOffset,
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
        loadFeed(append = false)
    }

    Column(Modifier.fillMaxSize().testTag("new_drama_calendar_screen")) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = model::closeNewDramaCalendar, modifier = Modifier.testTag("calendar_back")) {
                Icon(AppIcons.ArrowBack, "返回", tint = Ink)
            }
            Text(
                text = "新剧上新",
                color = Ink,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
            if (tab != CalendarTab.UPCOMING) {
                IconButton(onClick = { loadFeed(append = false) }, enabled = !feed.loading) {
                    Icon(AppIcons.Refresh, "刷新新剧", tint = Ink)
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CalendarTab.entries.forEach { item ->
                val selected = tab == item
                Surface(
                    shape = CircleShape,
                    color = if (selected) SoftOrange else CardSurface,
                    modifier = Modifier
                        .border(1.dp, if (selected) Orange.copy(alpha = 0.5f) else Line, CircleShape)
                        .clip(CircleShape)
                        .clickable(role = Role.Tab) { tab = item }
                        .testTag("calendar_tab_${item.name.lowercase()}"),
                ) {
                    Text(
                        text = if (item == CalendarTab.TODAY) latestLabel else item.label,
                        color = if (selected) AccentInk else Muted,
                        fontSize = 13.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                    )
                }
            }
        }

        if (tab != CalendarTab.UPCOMING) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .selectableGroup()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧").forEach { (key, label) ->
                    val selected = genre == key
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) SoftOrange else Cream,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .selectable(selected = selected, role = Role.Tab) {
                                if (tab == CalendarTab.TODAY) latestGenre = key else recentGenre = key
                            }
                            .testTag("calendar_genre_$key"),
                    ) {
                        Text(
                            text = label,
                            color = if (selected) AccentInk else Muted,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }

        if (tab == CalendarTab.UPCOMING) {
            UpcomingCalendarContent(
                model = model,
                accountModel = accountModel,
                modifier = Modifier.weight(1f),
            )
        } else {
            val columns = if (isWideLayout()) 5 else 3
            LoadAheadEffect(
                feed = feed,
                lastVisibleIndex = { gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
                totalItems = { gridState.layoutInfo.totalItemsCount },
                enabled = true,
                onLoad = { loadFeed(append = true) },
            )
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                state = gridState,
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("calendar_grid"),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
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
                feed.error?.let { err ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        FailurePanel(err, onRetry = { loadFeed(append = feed.items.isNotEmpty()) })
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
                items(feed.items, key = { it.id }) { card ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { model.openDrama(card) },
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(DramaPosterRatio)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Cream),
                        ) {
                            Cover(card.cover, card.title, Modifier.fillMaxSize())
                        }
                        Text(
                            text = card.title,
                            color = Ink,
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (card.episodeCount > 0) {
                            Text("全 ${card.episodeCount} 集", color = Muted, fontSize = 11.sp)
                        }
                    }
                }
                if (feed.loadingMore) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), Alignment.Center) {
                            CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = Orange)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpcomingScheduleList(
    account: com.hongguo.account.AccountState,
    onOpenDrama: (DramaCard) -> Unit,
    onOpenAccount: () -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (account.sessionStatus != AccountSessionStatus.LOGGED_IN) {
        Column(
            modifier = modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Rounded.CalendarMonth, null, tint = Muted, modifier = Modifier.size(36.dp))
            Text("登录后查看预约上线排期", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(
                "连接红果账号后，将自动同步你在官方和本机预约的待上线新剧及预计上线日期。",
                color = Muted,
                fontSize = 13.sp,
                lineHeight = 20.sp,
            )
            Button(onClick = onOpenAccount, shape = RoundedCornerShape(12.dp)) {
                Text("登录红果账号")
            }
        }
        return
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
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        account.reservationsError?.let { err ->
            item { AccountNotice(err, "重试", onRefresh, !account.busy, "calendar_upcoming_error") }
        }
        if (upcoming.isEmpty() && online.isEmpty() && account.reservationsError == null) {
            item {
                EmptyPrompt(
                    title = if (account.busy) "正在同步预约排期…" else "暂无预约中的新剧",
                    subtitle = "在剧集详情页的相关待上线作品中预约后，这里会按上线时间自动排期展示。",
                )
            }
        }
        grouped.forEach { (heading, entries) ->
            item(key = "heading_$heading") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(Orange))
                    Text(heading, color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("${entries.size} 部", color = Muted, fontSize = 12.sp)
                }
            }
            items(entries.chunked(3).size, key = { idx -> "group_${heading}_$idx" }) { idx ->
                val row = entries.chunked(3)[idx]
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { entry ->
                        val label = releaseLabel(account.reservationReleaseTexts[entry.card.id].orEmpty(), entry.updatedAt)
                            .ifEmpty { "待公布上线时间" }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio)
                                    .clip(RoundedCornerShape(14.dp)).background(Cream),
                            ) {
                                Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
                            }
                            Text(entry.card.title, color = Ink, fontSize = 13.sp, lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Surface(shape = CircleShape, color = SoftOrange) {
                                Text(label, color = AccentInk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        if (online.isNotEmpty()) {
            item(key = "heading_online") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(StatusOk))
                    Text("已上线预约作品", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Text("${online.size} 部", color = Muted, fontSize = 12.sp)
                }
            }
            items(online.chunked(3).size, key = { idx -> "online_row_$idx" }) { idx ->
                val row = online.chunked(3)[idx]
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { entry ->
                        Column(
                            modifier = Modifier.weight(1f).clickable(role = Role.Button) { onOpenDrama(entry.card) },
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Box(
                                Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio)
                                    .clip(RoundedCornerShape(14.dp)).background(Cream),
                            ) {
                                Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
                            }
                            Text(entry.card.title, color = Ink, fontSize = 13.sp, lineHeight = 18.sp,
                                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Surface(shape = CircleShape, color = StatusOkSoft) {
                                Text("已上线 · 点击观看", color = StatusOk, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp))
                            }
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}
