package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import com.hongguo.android.ui.coui.CouiPageContentScope
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.ui.coui.rememberPageBackdrop
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.ExpandLess
import io.github.suqi8.coui.kmp.icon.extended.ExpandMore
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale

/**
 * 首页（COUI 示例样式，参照 CatalogHomePage）：[CouiPageScaffold] +
 * SettingsHome 可折叠大标题，搜索胶囊挂在顶栏下方（点开进搜索页），
 * 今日推荐与继续观看是分组卡片，内容源 Tab 是 COUI [TabRow]。
 */
@Composable
internal fun HomeScreen(state: HongguoUiState, model: HongguoViewModel, glassBackdrop: GlassBackdrop? = null) {
    CouiPageScaffold(
        title = "首页",
        modifier = Modifier.fillMaxSize().testTag("home_screen"),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        backdrop = rememberPageBackdrop(glassBackdrop?.layer, glassBackdrop?.let { it::markRecorded }),
        backdropModifier = if (glassBackdrop != null) Modifier.trackGlassBackdropPosition(glassBackdrop) else Modifier,
        topBarBottomContent = {
            Box(Modifier.padding(horizontal = 16.dp)) {
                CatalogSearchEntry("搜索剧名，发现好故事", "home_search") { model.selectTab(AppTab.SEARCH) }
            }
        },
    ) { scope ->
        CatalogGrid(
            feed = state.home, tagPrefix = "home", emptyTitle = "这一页暂时没有剧集", columns = warmColumns(),
            emptyHint = "可以刷新，或切换上方内容类型。", onOpen = model::openDrama,
            onRefresh = model::refreshHome, onMore = model::loadMoreHome, skipLeading = 1,
            scope = scope,
            feedTabs = { HomeFeedTabs(state, model) },
            header = {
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

/** 首页内容源 Tab：COUI TabRow（最新短剧 / 漫剧榜单 / 推荐）+ 刷新按钮。 */
@Composable
private fun HomeFeedTabs(state: HongguoUiState, model: HongguoViewModel) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val feeds = listOf(HomeFeed.LATEST to "最新短剧", HomeFeed.COMIC to "漫剧榜单", HomeFeed.GUESS to "推荐")
        TabRow(
            tabs = feeds.map { it.second },
            selectedTabIndex = feeds.indexOfFirst { it.first == state.homeFeed }.coerceAtLeast(0),
            onTabSelected = { index -> feeds.getOrNull(index)?.let { model.selectHomeFeed(it.first) } },
            modifier = Modifier.weight(1f).testTag("home_feed_tabs"),
        )
        IconButton(onClick = model::refreshHome, enabled = !state.home.loading,
            modifier = Modifier.size(36.dp).testTag("home_refresh")) {
            Icon(COUIIcons.Refresh, "刷新首页", tint = COUITheme.colorScheme.labelSecondary)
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

/** 今日推荐：分组卡片（Card，默认 cardBackground），海报 + 标题 + 播放按钮。 */
@Composable
private fun WarmFeaturedBanner(card: DramaCard, onOpen: () -> Unit, onPlay: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).testTag("home_featured"),
        cornerRadius = 20.dp,
        onClick = onOpen,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val posterWidth = (maxWidth * .36f).coerceAtMost(120.dp)
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Cover(card.cover, card.title, Modifier.width(posterWidth).aspectRatio(DramaPosterRatio))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("今日推荐", color = COUITheme.colorScheme.primaryText,
                        style = COUITheme.textStyles.bodyXS, fontWeight = FontWeight.SemiBold)
                    Text(card.title, color = COUITheme.colorScheme.labelPrimary,
                        style = COUITheme.textStyles.headlineM, fontWeight = FontWeight.Bold,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (card.episodeCount > 0) Text("全 ${card.episodeCount} 集",
                        color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                    Button(onClick = onPlay, modifier = Modifier.heightIn(min = 44.dp).testTag("home_featured_play"),
                        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                        colors = ButtonDefaults.buttonColorsPrimary()) {
                        Icon(COUIIcons.Play, null, Modifier.size(18.dp))
                        Text("播放", style = COUITheme.textStyles.buttonM, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** 继续观看：分组标题 + 分组卡片，卡片里是横向滚动的在看条目。 */
@Composable
private fun WarmContinueRail(entries: List<LibraryEntry>, onOpen: (LibraryEntry) -> Unit, onHistory: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("home_continue"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PreferenceCategory(
            title = "继续观看",
            endWidget = {
                // COUI TextButton 只接受纯文本，带箭头的“全部”改成可点击 Row。
                Row(
                    modifier = Modifier.testTag("home_continue_history")
                        .clickable(role = Role.Button, onClick = onHistory)
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text("全部", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyS)
                    Icon(COUIIcons.ChevronForward, "查看观看历史", tint = COUITheme.colorScheme.labelSecondary,
                        modifier = Modifier.size(18.dp))
                }
            },
        )
        Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            LazyRow(
                modifier = Modifier.fillMaxWidth().padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(entries.take(8), key = { it.card.id }) { entry ->
                    Surface(onClick = { onOpen(entry) }, color = COUITheme.colorScheme.container4,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.width(250.dp).testTag(if (entry == entries.first()) "home_continue_play" else "home_continue_${entry.card.id}")) {
                        Row(Modifier.padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Cover(entry.card.cover, entry.card.title, Modifier.width(54.dp).height(72.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(entry.card.title, color = COUITheme.colorScheme.labelPrimary,
                                    style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.SemiBold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(entry.completedCaption ?: "看到第 ${entry.episodeIndex.coerceAtLeast(1)} 集 · ${catalogPosition(entry.positionMs)}",
                                    color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS, maxLines = 1)
                                WatchProgress(entry)
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Thin progress bar: how far into the series the saved episode is.
 * 默认用 COUI 槽位（轨道 divider、填充 primary）；调用处传了显式颜色时（如海报上的
 * 白色轨道）仍用调用处的值。
 */
@Composable
internal fun WatchProgress(entry: LibraryEntry, modifier: Modifier = Modifier, track: Color? = null, fill: Color? = null) {
    val colors = COUITheme.colorScheme
    val trackColor = track ?: colors.divider
    val fillColor = fill ?: colors.primary
    val total = entry.card.episodeCount
    val fraction = if (total > 0) (entry.episodeIndex.coerceAtLeast(1).toFloat() / total).coerceIn(.03f, 1f) else .05f
    Box(modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(trackColor)) {
        Box(Modifier.fillMaxWidth(fraction).height(3.dp).clip(RoundedCornerShape(2.dp)).background(fillColor))
    }
}

/**
 * 发现页（COUI 示例样式，参照 CatalogHomePage）：[CouiPageScaffold] +
 * SettingsHome 可折叠大标题，搜索胶囊 + 榜单入口挂在顶栏下方，
 * 类型是 COUI Chip 行，筛选条件是分组卡片。
 */
@Composable
internal fun CategoryScreen(state: HongguoUiState, model: HongguoViewModel) {
    var expanded by rememberSaveable(state.browseDraft.genre) { mutableStateOf(false) }
    val dirty = state.browseDraft != state.browseApplied
    val filterHeight = (LocalConfiguration.current.screenHeightDp * .34f).coerceIn(150f, 320f).dp
    CouiPageScaffold(
        title = "发现",
        modifier = Modifier.fillMaxSize().testTag("category_screen"),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        backdrop = rememberPageBackdrop(),
        topBarBottomContent = {
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.weight(1f)) { CatalogSearchEntry("搜索剧名或关键词", "category_search") { model.selectTab(AppTab.SEARCH) } }
                RankEntryButton(model, "category_rank")
            }
        },
    ) { scope ->
        CatalogGrid(
            feed = state.category, tagPrefix = "category", emptyTitle = "没有符合条件的剧集",
            emptyHint = "试试减少筛选条件，或切换内容类型。", onOpen = model::openDrama,
            onRefresh = model::applyBrowse, onMore = model::loadMoreBrowse, canLoadMore = !dirty,
            scope = scope,
            header = {
                item(key = "category_genres", span = { GridItemSpan(maxLineSpan) }) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧").forEach { (genre, label) ->
                            SelectorChip(label, state.browseDraft.genre == genre, "genre_$genre") { model.changeGenre(genre) }
                        }
                    }
                }
                item(key = "category_filters", span = { GridItemSpan(maxLineSpan) }) {
                    Card(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                        cornerRadius = 16.dp) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Icon(COUIIcons.Tune, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(if (dirty) "筛选已更改，尚未应用" else "筛选条件",
                                        style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Medium,
                                        color = if (dirty) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary)
                                    val selectedCount = state.browseDraft.options.values.count { it.isNotBlank() }
                                    Text(if (state.filtersLoading) "正在读取可选条件…"
                                        else if (selectedCount > 0) "已选 $selectedCount 项条件" else "按题材、排序等条件查找",
                                        style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelSecondary)
                                }
                                // COUI TextButton 只接受纯文本，带图标的筛选开关改成可点击 Row。
                                Row(
                                    modifier = Modifier.testTag("toggle_filters")
                                        .clickable(role = Role.Button) { expanded = !expanded }
                                        .padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(if (expanded) "收起" else "筛选", style = COUITheme.textStyles.bodyM,
                                        color = COUITheme.colorScheme.primaryText)
                                    Icon(if (expanded) COUIIcons.ExpandLess else COUIIcons.ExpandMore, null,
                                        modifier = Modifier.size(20.dp), tint = COUITheme.colorScheme.primaryText)
                                }
                            }
                            if (expanded) {
                                Column(Modifier.fillMaxWidth().heightIn(max = filterHeight).verticalScroll(rememberScrollState()),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    if (state.filtersLoading) CatalogLoading("正在加载筛选…")
                                    state.filterGroups.forEach { group ->
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            Text(group.label, style = COUITheme.textStyles.bodyS,
                                                color = COUITheme.colorScheme.labelSecondary)
                                            val selected = state.browseDraft.options[group.key].orEmpty()
                                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                item {
                                                    SelectorChip("全部", selected.isBlank(), "filter_${group.key}_") { model.selectFilter(group.key, "") }
                                                }
                                                items(group.options.filter { it.id.isNotBlank() }, key = { it.id }) { option ->
                                                    SelectorChip(option.label, selected == option.id, "filter_${group.key}_${option.id}") {
                                                        model.selectFilter(group.key, option.id)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    if (!state.filtersLoading && state.filterGroups.isEmpty() && state.filtersError == null) {
                                        Text("当前类型暂无更多筛选条件。", style = COUITheme.textStyles.bodyS,
                                            color = COUITheme.colorScheme.labelSecondary)
                                    }
                                }
                            }
                            state.filtersError?.let { FailurePanel(it, model::reloadFilters, "retry_filters") }
                            if (expanded || dirty) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                    Button(onClick = model::resetBrowse,
                                        modifier = Modifier.weight(1f).testTag("reset_filters"),
                                        cornerRadius = 12.dp, minHeight = 48.dp,
                                        colors = ButtonDefaults.buttonColorsTransparent(contentColor = COUITheme.colorScheme.primaryText)) {
                                        Text("重置", style = COUITheme.textStyles.buttonM)
                                    }
                                    Button(onClick = model::applyBrowse, enabled = !state.category.loading,
                                        modifier = Modifier.weight(1f).testTag("apply_filters"),
                                        cornerRadius = 12.dp, minHeight = 48.dp,
                                        colors = ButtonDefaults.buttonColorsPrimary()) {
                                        Text(if (dirty) "应用筛选" else "重新查询", style = COUITheme.textStyles.buttonM)
                                    }
                                }
                            }
                        }
                    }
                }
            },
        )
    }
}

/** 搜索胶囊：点开进搜索页（COUI 里这种只打开别处的胶囊不用 TopAppBarSearchBar）。 */
@Composable
internal fun CatalogSearchEntry(placeholder: String, tag: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(COUITheme.colorScheme.container4)
        .clickable(role = Role.Button, onClick = onClick).heightIn(min = 38.dp)
        .testTag(tag).padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(COUIIcons.Search, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(24.dp))
        Text(placeholder, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyL,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** 筛选 Chip：COUI Chip 默认色（选中 primary 底 + onPrimary 字，未选中 container8 底）。 */
@Composable
private fun SelectorChip(label: String, selected: Boolean, tag: String, onClick: () -> Unit) {
    Chip(selected = selected, onClick = onClick, label = label, modifier = Modifier.testTag(tag))
}

@Composable
private fun CatalogGrid(
    feed: FeedState, tagPrefix: String, emptyTitle: String, emptyHint: String,
    onOpen: (DramaCard) -> Unit, onRefresh: () -> Unit, onMore: () -> Unit,
    canLoadMore: Boolean = true, columns: Int = 0, skipLeading: Int = 0,
    scope: CouiPageContentScope,
    feedTabs: (@Composable () -> Unit)? = null, header: LazyGridScope.() -> Unit,
) {
    val colors = COUITheme.colorScheme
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
        LazyVerticalGrid(columns = if (resultColumns > 0) GridCells.Fixed(resultColumns) else GridCells.Adaptive(minimumCardWidth), state = grid,
            modifier = Modifier.fillMaxSize().testTag("${tagPrefix}_results")
                .overScrollVertical().scrollEndHaptic(),
            contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp).plusNavClearance()),
            horizontalArrangement = Arrangement.spacedBy(if (resultColumns >= 3) 10.dp else 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!wide) {
                header()
                if (feedTabs != null) item(key = "home_feeds", span = { GridItemSpan(maxLineSpan) }) { feedTabs() }
            }
            if (!feed.loaded && feed.items.isEmpty() && feed.error == null) {
                item(key = "${tagPrefix}_initial_loading", span = { GridItemSpan(maxLineSpan) }) {
                    CatalogLoading("正在读取剧集…")
                }
            }
            if (feed.loaded && !feed.loading && feed.items.isEmpty() && feed.error == null) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyPrompt(emptyTitle, emptyHint) }
            }
            itemsIndexed(feed.items.drop(skipLeading), key = { _, card -> card.id }) { index, card ->
                CatalogPoster(card, "${tagPrefix}_result_$index", tall = resultColumns >= 3, Modifier.animateItem()) { onOpen(card) }
            }
            feed.error?.let { error ->
                item(span = { GridItemSpan(maxLineSpan) }) {
                    FailurePanel(error, if (canLoadMore && feed.items.isNotEmpty() && feed.hasMore) onMore else onRefresh, "${tagPrefix}_retry")
                }
            }
            if (feed.hasMore && feed.items.isNotEmpty() && feed.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
                if (canLoadMore) LoadAheadFooter("${tagPrefix}_load_more")
                else Text("请先应用新的筛选条件", Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS)
            }
            if (!feed.loading && !feed.hasMore && feed.items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = colors.labelSecondary, style = COUITheme.textStyles.bodyXS)
            }
        }
    }
    if (wide) {
        // Each pane owns its lazy grid. Keep the home feed controls above the posters while they scroll.
        Row(Modifier.fillMaxSize()) {
            LazyVerticalGrid(columns = GridCells.Fixed(1), state = controlsGrid,
                modifier = Modifier.weight(1f).fillMaxHeight().overScrollVertical().scrollEndHaptic(),
                contentPadding = scope.contentPadding.mergedWith(PaddingValues(horizontal = 20.dp, vertical = 8.dp)),
                verticalArrangement = Arrangement.spacedBy(12.dp), content = header)
            Box(Modifier.width(1.dp).fillMaxHeight().background(colors.divider))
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
        Text(card.title, color = COUITheme.colorScheme.labelPrimary,
            style = if (tall) COUITheme.textStyles.bodyS else COUITheme.textStyles.bodyM,
            fontWeight = FontWeight.Medium, maxLines = if (tall) 2 else 1, overflow = TextOverflow.Ellipsis)
        Text(if (card.episodeCount > 0) "${card.episodeCount} 集" else "查看剧集",
            color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
    }
}

@Composable
private fun CatalogLoading(label: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(label, Modifier.padding(start = 12.dp), color = COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.bodyM)
    }
}

private fun catalogPosition(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}
