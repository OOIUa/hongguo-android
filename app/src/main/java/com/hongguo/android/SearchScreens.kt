package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.EmptyState
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic

/**
 * 搜索页（COUI 示例样式，参照 CatalogHomePage / CatalogSearchBar）：
 * [CouiPageScaffold] + SettingsHome 大标题 + [TopAppBarSearchBar] +
 * [rememberTopAppBarSearchState] 与顶栏联动：进搜索时标题淡出，
 * 内容列表（大家都在看）淡出、结果列表（联想词 / 状态 / 结果）滑入。
 * 取消搜索即关闭本页（phase9 行为）。
 */
@Composable
internal fun SearchScreen(state: HongguoUiState, model: HongguoViewModel, trending: List<DramaCard> = emptyList()) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val submit = { keyboard?.hide(); focus.clearFocus(); model.search() }
    val close = { keyboard?.hide(); focus.clearFocus(); model.closeSearch() }
    BackHandler(enabled = LocalPageActive.current, onBack = close)
    val open: (DramaCard) -> Unit = { keyboard?.hide(); focus.clearFocus(); model.openDrama(it) }
    val list = rememberLazyListState()
    // 搜索后的内容列表离开搜索时要保住滚动位置，所以状态提到外面。
    val contentList = rememberLazyListState()
    var searching by rememberSaveable { mutableStateOf(false) }
    // 进页即展开搜索（phase9 行为）。
    LaunchedEffect(Unit) { searching = true }
    val searchState = rememberTopAppBarSearchState(active = searching)
    LoadAheadEffect(FeedState(items = state.results, loading = state.searching, loadingMore = state.loadingMore,
        hasMore = state.hasMore, error = state.searchError), { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, state.selectedCard == null, model::loadMore)
    CouiPageScaffold(
        title = "搜索",
        modifier = Modifier.fillMaxSize().testTag("search_screen"),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = state.query,
                onQueryChange = model::updateQuery,
                expanded = searching,
                onExpandedChange = { if (it) searching = true else close() },
                cancelText = "取消",
                modifier = Modifier.testTag("search_input"),
                onSearch = { submit() },
                label = "搜索剧名或关键词",
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
            if (searchState.isContentVisible) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().topAppBarSearchContent(searchState)
                        .overScrollVertical().scrollEndHaptic(),
                    state = contentList,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (trending.isNotEmpty()) item { TrendingList(trending, open) }
                }
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().topAppBarSearchResults(searchState)
                        .overScrollVertical().scrollEndHaptic()
                        .testTag("search_results"),
                    state = list,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (state.suggestions.isNotEmpty() && !state.searching) {
                        item {
                            SuggestionRows(state.suggestions, Modifier.fillMaxWidth()) {
                                keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it)
                            }
                        }
                    }
                    if (state.searching || state.searchedQuery.isNotEmpty()) item { SearchStatus(state, model) }
                    searchResultItems(state, model, trending, open, contentVisible = searchState.isContentVisible)
                }
            }
        }
    }
}

@Composable
private fun SuggestionRows(suggestions: List<String>, modifier: Modifier, onPick: (String) -> Unit) {
    Column(modifier.testTag("search_suggestions")) {
        suggestions.forEach { suggestion ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(suggestion) }
                .heightIn(min = 44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(COUIIcons.Search, null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(20.dp))
                Text(suggestion, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyL,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The searching row and the "……的结果" row, shared by both orientations. */
@Composable
private fun SearchStatus(state: HongguoUiState, model: HongguoViewModel, modifier: Modifier = Modifier) {
    if (state.searching) {
        Row(modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            Text("正在寻找相关短剧…", Modifier.padding(start = 12.dp).weight(1f),
                color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyM)
            TextButton("取消", onClick = model::cancelSearch, modifier = Modifier.testTag("search_cancel"))
        }
    } else if (state.searchedQuery.isNotEmpty()) {
        Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("“${state.searchedQuery}”的结果", fontWeight = FontWeight.Bold,
                style = COUITheme.textStyles.headlineS,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                color = COUITheme.colorScheme.labelPrimary)
            Text("${state.results.size} 部", color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.bodyS)
        }
    }
}

private fun LazyListScope.searchResultItems(
    state: HongguoUiState,
    model: HongguoViewModel,
    trending: List<DramaCard>,
    onOpen: (DramaCard) -> Unit,
    contentVisible: Boolean,
) {
    // 内容列表还在时（进场过渡中）不在结果列表里重复放“大家都在看”（phase9 行为）。
    if (state.results.isEmpty() && !state.searching && state.searchError == null &&
        state.searchedQuery.isBlank() && trending.isNotEmpty() && !contentVisible) {
        item { TrendingList(trending, onOpen) }
    } else if (state.results.isEmpty() && !state.searching && state.searchError == null) {
        item {
            EmptyPrompt(if (state.searchedQuery.isBlank()) "搜索你想看的短剧" else "没有找到相关剧集",
                if (state.searchedQuery.isBlank()) "输入剧名或关键词，查看完整选集。" else "试试缩短关键词，或换个剧名再搜索。")
        }
    }
    itemsIndexed(state.results, key = { _, item -> item.id }) { index, card ->
        DramaResult(card, index, onClick = { onOpen(card) })
    }
    state.searchError?.let { error ->
        item { FailurePanel(error, onRetry = if (state.results.isEmpty()) model::search else model::loadMore) }
    }
    if (state.hasMore && state.searchError == null) item { LoadAheadFooter("search_load_more") }
    if (state.results.isNotEmpty() && !state.hasMore && !state.loadingMore) {
        item { Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 16.dp),
            color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS,
            textAlign = TextAlign.Center) }
    }
}

/** 一条搜索结果：分组卡片（Card 默认 cardBackground），海报 + 标题 + 集数 + 简介。 */
@Composable
internal fun DramaResult(card: DramaCard, index: Int, tag: String = "result_$index", onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(tag), cornerRadius = 16.dp) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(card.cover, card.title, Modifier.width(80.dp).height(108.dp))
            Column(Modifier.weight(1f).heightIn(min = 108.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(card.title, color = COUITheme.colorScheme.labelPrimary,
                    style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (card.episodeCount > 0) "${card.episodeCount} 集" else "查看剧集",
                    style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelSecondary)
                if (card.summary.isNotBlank()) Text(card.summary, color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyS, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("查看选集", color = COUITheme.colorScheme.primaryText,
                        style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Medium)
                    Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.primaryText, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

internal const val DramaPosterRatio = 7f / 10f

@Composable
internal fun PosterImage(url: String, modifier: Modifier) {
    if (url.isNotBlank()) {
        val context = LocalContext.current
        val request = remember(context, url) { ImageRequest.Builder(context).data(url).crossfade(true).build() }
        AsyncImage(model = request, contentDescription = null, modifier = modifier, contentScale = ContentScale.Fit)
    }
}

@Composable
internal fun Cover(url: String, title: String, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(COUITheme.colorScheme.container4), Alignment.Center) {
        // COUI 没有电影胶片图标，用图片图标做海报占位。
        Icon(COUIIcons.Image, null, tint = COUITheme.colorScheme.labelSecondary.copy(alpha = .45f), modifier = Modifier.size(28.dp))
        PosterImage(url, Modifier.fillMaxSize())
    }
}

/** 失败提示：分组卡片，底色是 COUI 的 containerRed（提示红），文字是 primaryText。 */
@Composable
internal fun FailurePanel(message: String, onRetry: () -> Unit, tag: String = "retry_request") {
    Card(modifier = Modifier.fillMaxWidth(), cornerRadius = 16.dp,
        colors = CardDefaults.defaultColors(color = COUITheme.colorScheme.containerRed)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, modifier = Modifier.weight(1f), color = COUITheme.colorScheme.primaryText,
                style = COUITheme.textStyles.bodyM)
            TextButton("重试", onClick = onRetry, modifier = Modifier.testTag(tag))
        }
    }
}

@Composable
internal fun EmptyPrompt(title: String, subtitle: String) {
    EmptyState(title, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), subtitle = subtitle)
}
