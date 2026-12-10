package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale

@Composable
internal fun HomeScreen(state: HongguoUiState, model: HongguoViewModel) {
    Box(
        Modifier.fillMaxSize().homeFeedSwipe(
            current = state.homeFeed,
            onSwitch = model::selectHomeFeed,
        ),
    ) {
        CatalogGrid(
            feed = state.home, tagPrefix = "home", emptyTitle = "这一页暂时没有剧集", columns = warmColumns(),
            emptyHint = "可以刷新，或切换上方内容类型。", onOpen = model::openDrama,
            onRetry = model::retryHome, onMore = model::loadMoreHome, skipLeading = 1,
            feedTabs = { HomeFeedTabs(state, model) },
            recommendPreloadEnabled = state.homeFeed == HomeFeed.GUESS && state.preloadRecommend,
            onPreloadRecommend = { card -> model.preloadRecommendedFirstEpisode(card, state.preloadRecommend) },
            header = {
                item(key = "home_search", span = { GridItemSpan(maxLineSpan) }) {
                    CatalogSearchEntry("搜索剧名，发现好故事", "home_search") { model.selectTab(AppTab.SEARCH) }
                }
                state.home.items.firstOrNull()?.let { featured ->
                    item(key = "home_featured", span = { GridItemSpan(maxLineSpan) }) {
                        WarmFeaturedBanner(featured, onOpen = { model.openDrama(featured) }, onPlay = { model.playDrama(featured) })
                    }
                }
                if (state.history.isNotEmpty()) {
                    item(key = "home_continue", span = { GridItemSpan(maxLineSpan) }) {
                        WarmContinueRail(state.history, onOpen = model::openLibrary,
                            onHistory = model::openPlayHistory)
                    }
                }
            },
        )
    }
}

@Composable
private fun HomeFeedTabs(state: HongguoUiState, model: HongguoViewModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val tabs = rememberTabIndicator()
        // 推荐 is the default and sits last, so the row opens scrolled to its end.
        Row(Modifier.weight(1f).horizontalScroll(rememberScrollState(Int.MAX_VALUE))
            .slidingIndicator(tabs, state.homeFeed, Orange, width = 32.dp, height = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            HomeFeedOrder.forEach { feed ->
                val label = when (feed) {
                    HomeFeed.LATEST -> "最新短剧"
                    HomeFeed.LIVE_ACTION -> "真人剧"
                    HomeFeed.COMIC -> "漫剧榜单"
                    else -> "推荐"
                }
                val selected = state.homeFeed == feed
                CatalogTextTab(label, selected, "home_feed_${feed.name.lowercase(Locale.ROOT)}",
                    Modifier.tabAnchor(tabs, feed).revealSelectedHomeFeed(selected)) { model.selectHomeFeed(feed) }
            }
        }
        IconButton(onClick = model::refreshHome, enabled = !state.home.loading,
            modifier = Modifier.size(36.dp).testTag("home_refresh")) {
            Icon(AppIcons.Refresh, "刷新首页", tint = Muted)
        }
    }
}

/** 3 columns like the A design; falls back to 2 on narrow screens or large text so titles stay readable. */
@Composable
private fun warmColumns(): Int {
    val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp().value.toInt() }
    val narrow = LocalDensity.current.fontScale >= 1.3f || width < 360
    // In portrait, wider tablets can fit more columns while keeping posters near phone size.
    return if (narrow) (width / 170).coerceIn(2, 6) else (width / 120).coerceIn(3, 8)
}

@Composable
private fun WarmFeaturedBanner(card: DramaCard, onOpen: () -> Unit, onPlay: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(CardSurface)
        .clickable(role = Role.Button, onClick = onOpen).testTag("home_featured")) {
        val posterWidth = (maxWidth * .36f).coerceAtMost(120.dp)
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(card.cover, card.title, Modifier.width(posterWidth).aspectRatio(DramaPosterRatio))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("今日推荐", color = AccentInk, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Text(card.title, color = Ink, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (card.episodeCount > 0) Text("全 ${card.episodeCount} 集", color = Muted, fontSize = 12.sp)
                Button(onClick = onPlay, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                    modifier = Modifier.heightIn(min = 44.dp).testTag("home_featured_play")) {
                    Icon(AppIcons.Play, null, Modifier.size(18.dp))
                    Text("播放", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun WarmContinueRail(entries: List<LibraryEntry>, onOpen: (LibraryEntry) -> Unit, onHistory: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("home_continue"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("继续观看", fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, color = Ink, modifier = Modifier.weight(1f))
            TextButton(onClick = onHistory, modifier = Modifier.testTag("home_continue_history")) {
                Text("全部", color = Muted, fontSize = 13.sp)
                Icon(AppIcons.ChevronRight, "查看观看历史", tint = Muted, modifier = Modifier.size(18.dp))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(entries.take(8), key = { it.card.id }) { entry ->
                Surface(onClick = { onOpen(entry) }, color = CardSurface, shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.width(250.dp).testTag(if (entry == entries.first()) "home_continue_play" else "home_continue_${entry.card.id}")) {
                    Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Cover(entry.card.cover, entry.card.title, Modifier.width(54.dp).aspectRatio(DramaPosterRatio))
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(entry.card.title, color = Ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.completedCaption ?: "看到第 ${entry.episodeIndex.coerceAtLeast(1)} 集 · ${catalogPosition(entry.positionMs)}",
                                color = Muted, fontSize = 12.sp, maxLines = 1)
                            WatchProgress(entry)
                        }
                    }
                }
            }
        }
    }
}

/** Thin progress bar: how far into the series the saved episode is. */
@Composable
internal fun WatchProgress(entry: LibraryEntry, modifier: Modifier = Modifier, track: Color = Line, fill: Color = Orange) {
    val total = entry.card.episodeCount
    val fraction = if (total > 0) (entry.episodeIndex.coerceAtLeast(1).toFloat() / total).coerceIn(.03f, 1f) else .05f
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
        Box(Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(2.dp)).background(fill))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CategoryScreen(state: HongguoUiState, model: HongguoViewModel) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val items = state.category.items
    val columns = warmColumns()
    val wide = isWideLayout()
    val portraitGrid = rememberLazyGridState()
    val landscapeGrid = rememberLazyGridState()
    val grid = if (wide) landscapeGrid else portraitGrid
    val canLoadMore = state.browseDraft == state.browseApplied

    @Composable
    fun Results(headerInLeft: Boolean) {
        LoadAheadEffect(
            state.category,
            { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
            { grid.layoutInfo.totalItemsCount },
            canLoadMore,
            model::loadMoreBrowse,
        )
        LazyVerticalGrid(
            columns = GridCells.Fixed(if (wide) (columns - 1).coerceIn(2, 5) else columns),
            state = grid,
            modifier = Modifier.fillMaxSize().testTag("category_results"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp).plusNavClearance(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!headerInLeft) {
                item(key = "category_header", span = { GridItemSpan(maxLineSpan) }) {
                    DiscoverSharedHeader(
                        state = state,
                        model = model,
                        searchTag = "category_search",
                        calendarTag = "category_calendar",
                        rankTag = "category_rank",
                        genreTagPrefix = "genre_",
                        filterTag = "toggle_filters",
                        stacked = false,
                        onOpenFilters = { showFilters = true },
                    )
                }
            }
            if (state.category.loading && items.isEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { CatalogLoading("正在读取剧集…") }
            }
            if (state.category.loaded && !state.category.loading && items.isEmpty() && state.category.error == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    EmptyPrompt("没有符合条件的剧集", "试试减少筛选条件，或切换内容类型。")
                }
            }
            itemsIndexed(items, key = { _, card -> card.id }) { index, card ->
                EditorialPosterTile(
                    card = card,
                    tag = "category_result_$index",
                    modifier = Modifier.animateItem(),
                ) { model.openDrama(card) }
            }
            state.category.error?.let { error ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FailurePanel(
                        error,
                        if (canLoadMore && items.isNotEmpty() && state.category.hasMore) model::loadMoreBrowse else model::applyBrowse,
                        "category_retry",
                    )
                }
            }
            if (state.category.hasMore && items.isNotEmpty() && state.category.error == null) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    if (canLoadMore) LoadAheadFooter("category_load_more")
                    else Text("请先应用新的筛选条件", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Muted, fontSize = 12.sp)
                }
            }
            if (!state.category.loading && !state.category.hasMore && items.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Muted, fontSize = 12.sp)
                }
            }
        }
    }

    if (wide) {
        WarmTwoPane(
            left = {
                Column(
                    Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    DiscoverSharedHeader(
                        state = state,
                        model = model,
                        searchTag = "category_search",
                        calendarTag = "category_calendar",
                        rankTag = "category_rank",
                        genreTagPrefix = "genre_",
                        filterTag = "toggle_filters",
                        stacked = true,
                        onOpenFilters = { showFilters = true },
                    )
                }
            },
            right = { Results(headerInLeft = true) },
        )
    } else {
        Results(headerInLeft = false)
    }

    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { model.discardBrowseDraft(); showFilters = false },
            containerColor = CardSurface,
        ) {
            FilterSheetContent(state, model) { showFilters = false }
        }
    }
}

@Composable
internal fun CatalogSearchEntry(placeholder: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(Cream)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 38.dp)
        .testTag(tag).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(AppIcons.Search, null, tint = Muted, modifier = Modifier.size(24.dp))
        Text(placeholder, color = Muted, fontSize = 15.sp, lineHeight = 22.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
/** Text tab whose underline is drawn by the row ([slidingIndicator]) so it can glide between tabs. */
internal fun CatalogTextTab(label: String, isSelected: Boolean, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.heightIn(min = 36.dp).quietSelectable(isSelected, onClick = onClick).testTag(tag).padding(top = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        val color by animateColorAsState(if (isSelected) AccentInk else Muted, tween(180), label = "catalog_tab_color")
        Text(label, color = color, fontSize = 16.sp, lineHeight = 24.sp,
            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium)
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun CatalogGrid(
    feed: FeedState, tagPrefix: String, emptyTitle: String, emptyHint: String,
    onOpen: (DramaCard) -> Unit, onRetry: () -> Unit, onMore: () -> Unit,
    canLoadMore: Boolean = true, columns: Int = 0, skipLeading: Int = 0,
    feedTabs: (@Composable () -> Unit)? = null, header: LazyGridScope.() -> Unit,
    recommendPreloadEnabled: Boolean = false, onPreloadRecommend: ((DramaCard?) -> Unit)? = null,
) {
    val minimumCardWidth = if (LocalDensity.current.fontScale >= 1.5f) 184.dp else 148.dp
    val wide = isWideLayout()
    val portraitGrid = rememberLazyGridState()
    val landscapeGrid = rememberLazyGridState()
    val controlsGrid = rememberLazyGridState()
    val grid = if (wide) landscapeGrid else portraitGrid
    val resultColumns = if (wide) 2 else columns
    val results: @Composable () -> Unit = {
        LoadAheadEffect(feed, { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
            { grid.layoutInfo.totalItemsCount }, canLoadMore, onMore)
        // 网格滚动不进快照，先派生一个可观察的下标，effect 才收得到滚动通知。
        // 触发器用最后可见下标：预热目标取决于最后可见的 key，向下滚动新卡片入屏时立即跟进。
        val firstVisible = remember(grid) {
            derivedStateOf { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
        }
        // 按可见项的 key 反查「下一部」，不用数前面的 header 有几个。
        RecommendPreloadEffect(
            enabled = recommendPreloadEnabled && feed.items.isNotEmpty(),
            previewingId = null,
            visibleIndex = firstVisible,
            nextCardAt = { _ -> nextRecommendedAfterVisibleKeys(feed.items, grid.layoutInfo.visibleItemsInfo.map { it.key }) },
            onPreload = { card -> onPreloadRecommend?.invoke(card) })
        LazyVerticalGrid(columns = if (resultColumns > 0) GridCells.Fixed(resultColumns) else GridCells.Adaptive(minimumCardWidth), state = grid,
            modifier = Modifier.fillMaxSize().testTag("${tagPrefix}_results"),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp).plusNavClearance(),
            horizontalArrangement = Arrangement.spacedBy(if (resultColumns >= 3) 10.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!wide) {
                header()
                if (feedTabs != null) item(key = "home_feeds", span = { GridItemSpan(maxLineSpan) }) { feedTabs() }
            }
            if (feed.loading && feed.items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { CatalogLoading("正在读取剧集…") }
            if (feed.loaded && !feed.loading && feed.items.isEmpty() && feed.error == null) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyPrompt(emptyTitle, emptyHint) }
            }
            itemsIndexed(feed.items.drop(skipLeading), key = { _, card -> card.id }) { index, card ->
                CatalogPoster(card, "${tagPrefix}_result_$index", tall = resultColumns >= 3, Modifier.animateItem()) { onOpen(card) }
            }
            feed.error?.let { error ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FailurePanel(error, if (canLoadMore && feed.items.isNotEmpty() && feed.hasMore) onMore else onRetry, "${tagPrefix}_retry")
                }
            }
            if (feed.hasMore && feed.items.isNotEmpty() && feed.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
                if (canLoadMore) LoadAheadFooter("${tagPrefix}_load_more")
                else Text("请先应用新的筛选条件", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Muted, fontSize = 12.sp)
            }
            if (!feed.loading && !feed.hasMore && feed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Muted, fontSize = 12.sp)
            }
        }
    }
    if (wide) {
        // Each pane owns its lazy grid. Keep the home feed controls above the posters while they scroll.
        Row(Modifier.fillMaxSize()) {
            LazyVerticalGrid(columns = GridCells.Fixed(1), state = controlsGrid,
                modifier = Modifier.weight(1f).fillMaxHeight(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = header)
            Box(Modifier.width(1.dp).fillMaxHeight().background(Muted.copy(alpha = .16f)))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (feedTabs != null) Box(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 4.dp)) { feedTabs() }
                Box(Modifier.weight(1f)) { results() }
            }
        }
    } else {
        results()
    }
}

@Composable
private fun CatalogPoster(card: DramaCard, tag: String, tall: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).testTag(tag),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Cover(card.cover, card.title, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio)
            .clip(RoundedCornerShape(if (tall) 12.dp else 16.dp)))
        Text(card.title, color = Ink, fontSize = if (tall) 13.sp else 14.sp, lineHeight = if (tall) 18.sp else 20.sp,
            fontWeight = FontWeight.Medium, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
        Text(if (card.episodeCount > 0) "${card.episodeCount} 集" else "查看剧集", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun CatalogLoading(label: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(label, Modifier.padding(start = 12.dp), color = Muted, fontSize = 14.sp, lineHeight = 22.sp)
    }
}

private fun catalogPosition(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
