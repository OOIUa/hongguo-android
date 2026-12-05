package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.itemsIndexed as staggeredItemsIndexed
import androidx.compose.foundation.rememberScrollState
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.coui.CouiPageContentScope
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.couiPageScroll
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.ChipTabRow
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/* ---------------------------------------------------------------------------------------------
 * C · 内容卡片: light gray canvas with white cards. Home switches channels and shows a ranking
 * plus a two-column waterfall, 发现 lists results with summaries, 片单 is a progress grid.
 *
 * COUI 视觉（对照示例 App 的 CatalogHomePage / SettingsPage）：
 * - 首页与发现都用 CouiPageScaffold + SettingsHome 大标题（116dp、40sp）+ TopAppBarSearchBar
 *   联动搜索，内容放分组卡片（Card 左右 16dp、下 16dp，圆角与分隔线由 CardListGroup 负责）。
 *   网格里的卡片以网格自身的 16dp 内容边距对齐页面边缘，纵向用 12dp 间距。
 * - 颜色只读 COUITheme.colorScheme，文字只读 COUITheme.textStyles（.copy 只改字重/行高）。
 * - 海报/剧照原图保留；占位底色用 container4 槽位。
 * ------------------------------------------------------------------------------------------- */

/**
 * 内容卡片首页：示例 App CatalogHomePage 的结构——CouiPageScaffold + SettingsHome 大标题，
 * 搜索胶囊长在顶栏里（TopAppBarSearchBar + rememberTopAppBarSearchState），
 * 频道 / 继续看 / 榜单是分组卡片，之后是双列瀑布流。
 * 搜到的本地结果用结果列表；按键盘搜索则带着词去真正的搜索页。
 */
@Composable
internal fun CardsHome(state: HongguoUiState, model: HongguoViewModel) {
    val items = state.home.items
    val ranked = items.take(5)
    val rest = if (items.size > 5) items.drop(5) else emptyList()
    val wide = isWideLayout()
    val colors = COUITheme.colorScheme
    val portraitGrid = rememberLazyStaggeredGridState()
    val landscapeGrid = rememberLazyStaggeredGridState()
    val grid = if (wide) landscapeGrid else portraitGrid
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val searchResults = rememberLazyListState()
    val matches = remember(query, items) {
        if (query.isBlank()) emptyList() else items.filter { it.title.contains(query, ignoreCase = true) }
    }
    CouiPageScaffold(
        title = "首页",
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = wide,
        actions = {
            IconButton(onClick = { model.openPlayHistory() }, modifier = Modifier.testTag("cards_history")) {
                Icon(COUIIcons.Recent, "观看历史", tint = colors.labelPrimary)
            }
        },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> searching = active; if (!active) query = "" },
                cancelText = "取消",
                modifier = Modifier.testTag("cards_search"),
                onSearch = { text -> if (text.isNotBlank()) { model.updateQuery(text); model.search() } },
                label = "搜索剧名或关键词",
                hints = ranked.firstOrNull()?.let { listOf(it.title) } ?: emptyList(),
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                Box(Modifier.fillMaxSize().topAppBarSearchContent(searchState)) {
                    if (wide) {
                        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
                            WarmTwoPane(
                                left = {
                                    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CardsHomeChannels(state, model)
                                        state.history.firstOrNull()?.let { entry -> CardsHomeContinue(entry, model) }
                                        if (ranked.isNotEmpty()) CardsHomeRanking(state, ranked, model)
                                    }
                                },
                                dividerColor = colors.divider,
                                right = {
                                    CardsHomeGrid(state, model, grid, wide, ranked, rest, scope,
                                        PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp).plusNavClearance())
                                },
                            )
                        }
                    } else {
                        CardsHomeGrid(state, model, grid, wide, ranked, rest, scope,
                            scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance())
                    }
                }
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().couiPageScroll().topAppBarSearchResults(searchState),
                    state = searchResults,
                    contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (matches.isEmpty()) {
                        item { EmptyPrompt("没有找到相关剧集", "试试缩短关键词，或换个剧名再搜索。") }
                    } else {
                        itemsIndexed(matches, key = { _, card -> card.id }) { index, card ->
                            DramaResult(card, index, tag = "cards_search_$index") { model.openDrama(card) }
                        }
                    }
                }
            }
        }
    }
}

/** 首页瀑布流：竖屏时顶部是频道、继续看与榜单；横屏时它们在左栏，网格里不再画一遍。 */
@Composable
private fun CardsHomeGrid(state: HongguoUiState, model: HongguoViewModel,
                          grid: androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState,
                          wide: Boolean, ranked: List<DramaCard>, rest: List<DramaCard>,
                          scope: CouiPageContentScope, contentPadding: PaddingValues) {
    val items = state.home.items
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    // Staggered columns lay out independently, so the last visible entry is not always the highest index.
    LoadAheadEffect(state.home, { grid.layoutInfo.visibleItemsInfo.maxOfOrNull { it.index } ?: -1 },
        { grid.layoutInfo.totalItemsCount }, onLoad = model::loadMoreHome)
    LazyVerticalStaggeredGrid(columns = StaggeredGridCells.Fixed(2), state = grid,
        modifier = Modifier.fillMaxSize().couiPageScroll().testTag("cards_home"),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalItemSpacing = 12.dp,
        flingBehavior = rememberCOUIFlingBehavior()) {
        if (!wide) {
            item(span = StaggeredGridItemSpan.FullLine) { CardsHomeChannels(state, model) }
            state.history.firstOrNull()?.let { entry ->
                item(span = StaggeredGridItemSpan.FullLine) { CardsHomeContinue(entry, model) }
            }
            if (ranked.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) { CardsHomeRanking(state, ranked, model) }
        }
        if (state.home.loading && items.isEmpty()) item(span = StaggeredGridItemSpan.FullLine) { CardsLoading("正在读取剧集…") }
        if (state.home.loaded && !state.home.loading && items.isEmpty() && state.home.error == null)
            item(span = StaggeredGridItemSpan.FullLine) { EmptyPrompt("这一页暂时没有剧集", "可以刷新，或切换上方频道。") }
        if (rest.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            Text("猜你想看", color = colors.labelPrimary, style = styles.headlineXS.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        }
        staggeredItemsIndexed(rest, key = { _, card -> card.id }) { index, card ->
            WaterfallCard(card, "cards_result_${index + 5}",
                Modifier.animateItem()) { model.openDrama(card) }
        }
        state.home.error?.let { error -> item(span = StaggeredGridItemSpan.FullLine) {
            FailurePanel(error, if (items.isNotEmpty() && state.home.hasMore) model::loadMoreHome else model::refreshHome, "cards_retry")
        } }
        if (state.home.hasMore && items.isNotEmpty() && state.home.error == null) item(span = StaggeredGridItemSpan.FullLine) {
            LoadAheadFooter("cards_load_more")
        }
        if (!state.home.loading && !state.home.hasMore && items.isNotEmpty()) item(span = StaggeredGridItemSpan.FullLine) {
            Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.labelTertiary, style = styles.bodyXS)
        }
    }
}

@Composable
private fun CardsHomeChannels(state: HongguoUiState, model: HongguoViewModel) {
    // 推荐 is the default and sits last；COUI TabRow 自己处理滚动与下划线。
    val feeds = listOf(HomeFeed.LATEST to "新剧", HomeFeed.COMIC to "漫剧", HomeFeed.GUESS to "推荐")
    TabRow(
        tabs = feeds.map { it.second },
        selectedTabIndex = feeds.indexOfFirst { it.first == state.homeFeed }.coerceAtLeast(0),
        onTabSelected = { index -> model.selectHomeFeed(feeds[index].first) },
        modifier = Modifier.fillMaxWidth().testTag("cards_channels"),
    )
}

@Composable
private fun CardsHomeContinue(entry: LibraryEntry, model: HongguoViewModel) {
    val colors = COUITheme.colorScheme
    Card(modifier = Modifier.fillMaxWidth().testTag("cards_continue")) {
        CardListGroup {
            item {
                ArrowPreference(
                    title = "继续看",
                    summary = "${entry.card.title} · ${entry.completedCaption ?: "第 ${entry.episodeIndex.coerceAtLeast(1)} 集"}",
                    startAction = {
                        Icon(COUIIcons.Play, null, tint = colors.primary, modifier = Modifier.size(20.dp))
                    },
                    onClick = { model.openLibrary(entry) },
                )
            }
        }
    }
}

@Composable
private fun CardsHomeRanking(state: HongguoUiState, ranked: List<DramaCard>, model: HongguoViewModel) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(when (state.homeFeed) { HomeFeed.LATEST -> "新剧榜"; HomeFeed.COMIC -> "漫剧榜"; else -> "为你推荐" },
            color = colors.labelPrimary, style = styles.headlineS.copy(fontWeight = FontWeight.Bold))
        Card(modifier = Modifier.fillMaxWidth().testTag("cards_ranking")) {
            CardListGroup {
                ranked.forEachIndexed { index, card ->
                    item(key = card.id) {
                        BasicComponent(
                            title = card.title,
                            startAction = {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Text("${index + 1}",
                                        color = if (index < 3) colors.primary else colors.labelTertiary,
                                        style = styles.bodyM.copy(fontWeight = FontWeight.Black),
                                        modifier = Modifier.width(20.dp))
                                    Cover(card.cover, card.title, Modifier.width(40.dp).height(52.dp))
                                }
                            },
                            endActions = {
                                if (card.episodeCount > 0) Text("${card.episodeCount} 集",
                                    color = colors.labelSecondary, style = styles.bodyXS)
                            },
                            onClick = { model.openDrama(card) },
                            modifier = Modifier.testTag("cards_rank_$index"),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WaterfallCard(card: DramaCard, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Card(onClick = onClick, modifier = modifier.testTag(tag)) {
        Column {
            PosterImage(card.cover, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio).background(colors.container4))
            Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(card.title, color = colors.labelPrimary, style = styles.bodyM.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (card.episodeCount > 0) Text("全 ${card.episodeCount} 集", color = colors.labelSecondary, style = styles.bodyXS)
            }
        }
    }
}

@Composable
private fun CardsLoading(label: String) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(strokeWidth = 2.dp, size = 20.dp)
        Text(label, Modifier.padding(start = 12.dp), color = colors.labelSecondary, style = styles.bodyM)
    }
}

/**
 * 发现：与剧场同一套 CouiPageScaffold + SettingsHome 大标题 + 顶栏搜索胶囊；
 * 剧种用 COUI ChipTabRow 胶囊 tab，筛选 chip 沿用 DarkChip（COUI Chip），
 * 每条结果是一张独立的分组卡片。
 */
@Composable
internal fun CardsDiscover(state: HongguoUiState, model: HongguoViewModel) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val items = state.category.items
    val wide = isWideLayout()
    val colors = COUITheme.colorScheme
    val portraitList = rememberLazyListState()
    val landscapeList = rememberLazyListState()
    val list = if (wide) landscapeList else portraitList
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val searchResults = rememberLazyListState()
    val matches = remember(query, items) {
        if (query.isBlank()) emptyList() else items.filter { it.title.contains(query, ignoreCase = true) }
    }
    CouiPageScaffold(
        title = "发现",
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = wide,
        actions = { RankEntryButton(model, "cards_discover_rank") },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> searching = active; if (!active) query = "" },
                cancelText = "取消",
                modifier = Modifier.testTag("cards_discover_search"),
                onSearch = { text -> if (text.isNotBlank()) { model.updateQuery(text); model.search() } },
                label = "搜索剧名或关键词",
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                Box(Modifier.fillMaxSize().topAppBarSearchContent(searchState)) {
                    if (wide) {
                        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
                            WarmTwoPane(
                                left = {
                                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                        CardsDiscoverGenres(state, model)
                                        CardsDiscoverFilters(state, model, stacked = true) { showFilters = true }
                                    }
                                },
                                dividerColor = colors.divider,
                                right = {
                                    CardsDiscoverList(state, model, list, wide, scope,
                                        PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp).plusNavClearance()) { showFilters = true }
                                },
                            )
                        }
                    } else {
                        CardsDiscoverList(state, model, list, wide, scope,
                            scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance()) { showFilters = true }
                    }
                }
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().couiPageScroll().topAppBarSearchResults(searchState),
                    state = searchResults,
                    contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (matches.isEmpty()) {
                        item { EmptyPrompt("没有找到相关剧集", "试试缩短关键词，或换个剧名再搜索。") }
                    } else {
                        itemsIndexed(matches, key = { _, card -> card.id }) { index, card ->
                            DramaResult(card, index, tag = "cards_discover_search_$index") { model.openDrama(card) }
                        }
                    }
                }
            }
            // Swiping the sheet away discards unapplied choices, so quick chips and auto-loading keep working on what is shown.
            // COUI 底部弹窗画在根 Scaffold 的弹窗层里（MainActivity 已换成 COUI Scaffold）；
            // 模糊按 CouiBlur.kt 接 panelBlur，没有页面背景层时退回不透明底色。
            val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
            OverlayBottomSheet(
                show = showFilters,
                onDismissRequest = { model.discardBrowseDraft(); showFilters = false },
                backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
                backgroundColor = sheetBlur?.backgroundColor ?: colors.cardBackground,
                materialStroke = sheetBlur != null,
            ) {
                FilterSheetContent(state, model) { showFilters = false }
            }
        }
    }
}

/** 发现结果列表：竖屏时顶部是剧种与筛选；横屏时它们在左栏，列表里不再画一遍。 */
@Composable
private fun CardsDiscoverList(state: HongguoUiState, model: HongguoViewModel, list: LazyListState,
                              wide: Boolean, scope: CouiPageContentScope, contentPadding: PaddingValues,
                              onShowFilters: () -> Unit) {
    val items = state.category.items
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    LoadAheadEffect(state.category, { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, state.browseDraft == state.browseApplied, model::loadMoreBrowse)
    LazyColumn(Modifier.fillMaxSize().couiPageScroll().testTag("cards_discover"), state = list,
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberCOUIFlingBehavior()) {
        if (!wide) {
            item { CardsDiscoverGenres(state, model) }
            item { CardsDiscoverFilters(state, model, stacked = false, onMore = onShowFilters) }
        }
        if (state.category.loading && items.isEmpty()) item { CardsLoading("正在读取剧集…") }
        if (state.category.loaded && !state.category.loading && items.isEmpty() && state.category.error == null)
            item { EmptyPrompt("没有符合条件的剧集", "试试减少筛选条件，或切换类型。") }
        itemsIndexed(items, key = { _, card -> card.id }) { index, card ->
            Card(onClick = { model.openDrama(card) },
                modifier = Modifier.animateItem().testTag("cards_discover_$index")) {
                Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Cover(card.cover, card.title, Modifier.width(78.dp).height(104.dp))
                    Column(Modifier.weight(1f).heightIn(min = 104.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(card.title, color = colors.labelPrimary,
                            style = styles.bodyL.copy(fontWeight = FontWeight.Bold),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (card.summary.isNotBlank()) Text(card.summary, color = colors.labelSecondary, style = styles.bodyS,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else "查看剧集", color = colors.labelSecondary,
                                style = styles.bodyXS, modifier = Modifier.weight(1f))
                            Button(onClick = { model.playDrama(card) }, cornerRadius = 50.dp,
                                colors = ButtonDefaults.buttonColorsPrimary(),
                                modifier = Modifier.heightIn(min = 32.dp).testTag("cards_discover_play_$index")) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(COUIIcons.Play, null, modifier = Modifier.size(16.dp))
                                    Text("播放", style = styles.buttonS)
                                }
                            }
                        }
                    }
                }
            }
        }
        state.category.error?.let { error -> item {
            FailurePanel(error, if (items.isNotEmpty() && state.category.hasMore) model::loadMoreBrowse else model::applyBrowse, "cards_discover_retry")
        } }
        if (state.category.hasMore && items.isNotEmpty() && state.category.error == null) item { LoadAheadFooter("cards_discover_more") }
        if (!state.category.loading && !state.category.hasMore && items.isNotEmpty()) item {
            Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.labelTertiary, style = styles.bodyXS)
        }
    }
}

@Composable
private fun CardsDiscoverGenres(state: HongguoUiState, model: HongguoViewModel) {
    // 原来是手写的分段胶囊 + 滑动 pill；COUI 里胶囊 tab 就是 ChipTabRow。
    val genres = listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧")
    ChipTabRow(
        tabs = genres.map { it.second },
        selectedTabIndex = genres.indexOfFirst { it.first == state.browseDraft.genre }.coerceAtLeast(0),
        onTabSelected = { index -> model.changeGenre(genres[index].first) },
        modifier = Modifier.fillMaxWidth().testTag("cards_genres"),
    )
}

/** The first filter group stays visible as one-tap chips; the rest live in the sheet. */
@Composable
private fun CardsDiscoverFilters(state: HongguoUiState, model: HongguoViewModel, stacked: Boolean, onMore: () -> Unit) {
    val group = state.filterGroups.firstOrNull { it.key == "theme" } ?: state.filterGroups.firstOrNull()
    val count = state.browseApplied.options.values.count { it.isNotBlank() }
    val chips: @Composable () -> Unit = {
        DarkChip(if (count > 0) "筛选 · $count" else "全部筛选", count > 0, "cards_filters", COUIIcons.Tune, onMore)
        group?.options?.filter { it.id.isNotBlank() }?.take(12)?.forEach { option ->
            val selected = state.browseApplied.options[group.key] == option.id
            DarkChip(option.label, selected, "cards_quick_${group.key}_${option.id}") {
                model.selectFilter(group.key, option.id)
                model.applyBrowse()
            }
        }
    }
    if (stacked) {
        // 半宽左栏里横向滚动看不全后面的 chip，改成换行排布。
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            chips()
        }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            chips()
        }
    }
}

@Composable
internal fun CardsLibrary(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "cards_library")
}

@Composable
internal fun CardsDetail(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "cards_detail")
}

/** Ranked list shown in the search page (C) before the user searches. */
@Composable
internal fun TrendingList(cards: List<DramaCard>, onOpen: (DramaCard) -> Unit) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("大家都在看", color = colors.labelPrimary, style = styles.headlineXS.copy(fontWeight = FontWeight.Bold))
        Card(modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp).testTag("search_trending")) {
            CardListGroup {
                cards.forEachIndexed { index, card ->
                    item(key = card.id) {
                        BasicComponent(
                            title = card.title,
                            startAction = {
                                Text("${index + 1}",
                                    color = if (index < 3) colors.primary else colors.labelTertiary,
                                    style = styles.bodyM.copy(fontWeight = FontWeight.Black),
                                    modifier = Modifier.width(20.dp))
                            },
                            endActions = {
                                if (card.episodeCount > 0) Text("${card.episodeCount} 集",
                                    color = colors.labelSecondary, style = styles.bodyXS)
                            },
                            onClick = { onOpen(card) },
                            modifier = Modifier.testTag("search_trending_$index"),
                        )
                    }
                }
            }
        }
    }
}
