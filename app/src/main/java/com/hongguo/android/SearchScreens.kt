package com.hongguo.android

import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest

@Composable
internal fun SearchScreen(state: HongguoUiState, model: HongguoViewModel, trending: List<DramaCard> = emptyList()) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val submit = { keyboard?.hide(); focus.clearFocus(); model.search() }
    val close = { keyboard?.hide(); focus.clearFocus(); model.closeSearch() }
    BackHandler(enabled = LocalPageActive.current, onBack = close)
    val open: (DramaCard) -> Unit = { keyboard?.hide(); focus.clearFocus(); model.openDrama(it) }
    val list = rememberLazyListState()
    LoadAheadEffect(FeedState(items = state.results, loading = state.searching, loadingMore = state.loadingMore,
        hasMore = state.hasMore, error = state.searchError), { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount }, state.selectedCard == null, model::loadMore)
    if (isWideLayout()) {
        // 横屏：左列搜索框 + 联想词 / 大家都在看，右列结果；两列顶部留白都随内容滚走。
        Box(Modifier.fillMaxSize().testTag("search_screen")) {
        WarmTwoPane(
            left = {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = close, modifier = Modifier.testTag("search_back")) {
                            Icon(AppIcons.ArrowBack, "返回", tint = Ink)
                        }
                        Text("搜索", color = Ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SearchField(state, model, submit, Modifier.weight(1f))
                        SearchSubmit(state, submit)
                    }
                    if (state.suggestions.isNotEmpty() && !state.searching) {
                        SuggestionRows(state.suggestions, Modifier.fillMaxWidth()) {
                            keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it)
                        }
                    }
                    if (!state.searching && state.searchedQuery.isBlank() && state.searchHistory.isNotEmpty()) {
                        SearchHistorySection(
                            history = state.searchHistory,
                            onPick = { keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it) },
                            onRemove = model::removeSearchHistory,
                            onClear = model::clearSearchHistory,
                        )
                    }
                    if (!state.searching && state.searchedQuery.isBlank() && trending.isNotEmpty()) {
                        TrendingList(trending, open)
                    }
                }
            },
            right = {
                LazyColumn(Modifier.fillMaxSize().testTag("search_results"), state = list,
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (state.searching || state.searchedQuery.isNotEmpty()) item { SearchStatus(state, model) }
                    searchResultItems(state, model, emptyList(), open)
                }
            },
        )
        }
        return
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp).testTag("search_screen")) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            IconButton(onClick = close, modifier = Modifier.testTag("search_back")) {
                Icon(AppIcons.ArrowBack, "返回", tint = Ink)
            }
            SearchField(state, model, submit, Modifier.weight(1f))
            SearchSubmit(state, submit)
        }
        if (state.suggestions.isNotEmpty() && !state.searching) {
            SuggestionRows(state.suggestions, Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it)
            }
        }
        SearchStatus(state, model)
        LazyColumn(Modifier.fillMaxWidth().weight(1f).testTag("search_results"), state = list,
            contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            searchResultItems(state, model, trending, open) {
                keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it)
            }
        }
    }
}

@Composable
private fun SearchField(state: HongguoUiState, model: HongguoViewModel, submit: () -> Unit, modifier: Modifier) {
    OutlinedTextField(value = state.query, onValueChange = model::updateQuery,
        modifier = modifier.testTag("search_input"),
        placeholder = { Text("搜索剧名或关键词", fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        textStyle = TextStyle(fontSize = 16.sp, lineHeight = 24.sp, color = Ink),
        trailingIcon = if (state.query.isNotEmpty()) {
            { IconButton(onClick = { model.updateQuery("") }, modifier = Modifier.testTag("search_clear")) {
                Icon(AppIcons.Close, "清空搜索词", tint = Muted)
            } }
        } else null,
        colors = OutlinedTextFieldDefaults.colors(focusedContainerColor = Cream, unfocusedContainerColor = Cream,
            unfocusedBorderColor = Color.Transparent, focusedBorderColor = Orange),
        singleLine = true, shape = RoundedCornerShape(16.dp),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit() }))
}

@Composable
private fun SearchSubmit(state: HongguoUiState, submit: () -> Unit) {
    Button(onClick = submit, enabled = state.query.isNotBlank(), shape = RoundedCornerShape(12.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
        modifier = Modifier.heightIn(min = 48.dp).testTag("search_button")) { Text("搜索", fontSize = 14.sp) }
}

@Composable
private fun SuggestionRows(suggestions: List<String>, modifier: Modifier, onPick: (String) -> Unit) {
    Column(modifier.testTag("search_suggestions")) {
        suggestions.forEach { suggestion ->
            Row(Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(suggestion) }
                .heightIn(min = 44.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(AppIcons.Search, null, tint = Muted, modifier = Modifier.size(20.dp))
                Text(suggestion, color = Ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            Text("正在寻找相关短剧…", Modifier.padding(start = 12.dp).weight(1f), color = Muted, fontSize = 14.sp)
            TextButton(onClick = model::cancelSearch, modifier = Modifier.testTag("search_cancel")) { Text("取消", fontSize = 14.sp) }
        }
    } else if (state.searchedQuery.isNotEmpty()) {
        Row(modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("“${state.searchedQuery}”的结果", fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 26.sp,
                modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis, color = Ink)
            Text("${state.results.size} 部", color = Muted, fontSize = 13.sp)
        }
    }
}

private fun LazyListScope.searchResultItems(
    state: HongguoUiState,
    model: HongguoViewModel,
    trending: List<DramaCard>,
    onOpen: (DramaCard) -> Unit,
    onPickHistory: ((String) -> Unit)? = null,
) {
    if (!state.searching && state.searchedQuery.isBlank() && state.searchHistory.isNotEmpty() && onPickHistory != null) {
        item(key = "search_history") {
            SearchHistorySection(
                history = state.searchHistory,
                onPick = onPickHistory,
                onRemove = model::removeSearchHistory,
                onClear = model::clearSearchHistory,
            )
        }
    }
    if (state.results.isEmpty() && !state.searching && state.searchError == null &&
        state.searchedQuery.isBlank() && trending.isNotEmpty()) {
        item { TrendingList(trending, onOpen) }
    } else if (state.results.isEmpty() && !state.searching && state.searchError == null &&
        (state.searchedQuery.isNotBlank() || state.searchHistory.isEmpty())) {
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
        item { Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 16.dp), color = Muted,
            fontSize = 12.sp, textAlign = TextAlign.Center) }
    }
}

@Composable
internal fun DramaResult(card: DramaCard, index: Int, tag: String = "result_$index", onClick: () -> Unit) {
    Card(onClick = onClick, modifier = Modifier.fillMaxWidth().testTag(tag),
        shape = RoundedCornerShape(16.dp), colors = CardDefaults.cardColors(containerColor = Color.Transparent)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Cover(card.cover, card.title, Modifier.width(80.dp).aspectRatio(DramaPosterRatio))
            Column(Modifier.weight(1f).heightIn(min = 108.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(card.title, color = Ink, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(if (card.episodeCount > 0) "${card.episodeCount} 集" else "查看剧集", fontSize = 13.sp, lineHeight = 20.sp, color = Muted)
                if (card.summary.isNotBlank()) Text(card.summary, color = Muted, fontSize = 13.sp, lineHeight = 20.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("查看选集", color = AccentText, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Icon(AppIcons.ChevronRight, null, tint = AccentText, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

internal const val DramaPosterRatio = 7f / 10f

@Composable
internal fun PosterImage(url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Fit) {
    if (url.isNotBlank()) {
        AsyncImage(model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
            contentDescription = null, modifier = modifier, contentScale = contentScale)
    }
}

@Composable
internal fun Cover(url: String, title: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Crop) {
    Box(modifier.clip(RoundedCornerShape(12.dp)).background(Cream), Alignment.Center) {
        Icon(AppIcons.Movie, null, tint = Muted.copy(alpha = .45f), modifier = Modifier.size(28.dp))
        PosterImage(url, Modifier.fillMaxSize(), contentScale)
    }
}

@Composable
internal fun FailurePanel(message: String, onRetry: () -> Unit, tag: String = "retry_request") {
    Surface(color = NoticeBackground, shape = RoundedCornerShape(16.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(message, modifier = Modifier.weight(1f), color = NoticeText, fontSize = 14.sp, lineHeight = 22.sp)
            TextButton(onClick = onRetry, modifier = Modifier.testTag(tag)) { Text("重试", fontSize = 14.sp) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchHistorySection(
    history: List<String>,
    onPick: (String) -> Unit,
    onRemove: (String) -> Unit,
    onClear: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp).testTag("search_history"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("最近搜索", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Text(
                text = "清空",
                color = Muted,
                fontSize = 13.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = "清空搜索历史", onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("search_history_clear"),
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            history.forEach { term ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Cream,
                ) {
                    Row(
                        modifier = Modifier
                            .clickable(role = Role.Button, onClickLabel = "搜索 $term") { onPick(term) }
                            .padding(start = 12.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = term,
                            color = Ink,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(role = Role.Button, onClickLabel = "删除搜索记录 $term") { onRemove(term) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(AppIcons.Close, null, tint = Muted, modifier = Modifier.size(13.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyPrompt(title: String, subtitle: String) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Cream), Alignment.Center) {
            Icon(AppIcons.VideoLibrary, null, modifier = Modifier.size(30.dp), tint = Muted)
        }
        Text(title, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, color = Ink, textAlign = TextAlign.Center)
        Text(subtitle, fontSize = 14.sp, lineHeight = 22.sp, color = Muted, textAlign = TextAlign.Center)
    }
}
