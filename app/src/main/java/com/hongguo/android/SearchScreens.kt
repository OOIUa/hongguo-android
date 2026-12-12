package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
    val play: (DramaCard) -> Unit = { keyboard?.hide(); focus.clearFocus(); model.playDrama(it) }
    val pickKeyword: (String) -> Unit = { keyboard?.hide(); focus.clearFocus(); model.pickSuggestion(it) }
    val list = rememberLazyListState()
    val wide = isWideLayout()
    val showSuggestions = state.suggestions.isNotEmpty() && !state.searching
    // 只有竖屏会把联想词插入结果列表。记住显示状态，避免从详情返回时覆盖已恢复的滚动位置。
    var hadSuggestions by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(showSuggestions, wide) {
        val inserted = showSuggestions && !hadSuggestions
        hadSuggestions = showSuggestions
        if (inserted && !wide) list.scrollToItem(0)
    }
    LoadAheadEffect(
        FeedState(
            items = state.results,
            loading = state.searching,
            loadingMore = state.loadingMore,
            hasMore = state.hasMore,
            error = state.searchError,
        ),
        { list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { list.layoutInfo.totalItemsCount },
        state.selectedCard == null,
        model::loadMore,
    )

    Column(Modifier.fillMaxSize().background(Canvas).testTag("search_screen")) {
        SearchHeroHeader(state = state, model = model, onBack = close, onSubmit = submit)

        if (wide) {
            WarmTwoPane(
                left = {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        if (showSuggestions) {
                            SuggestionRows(state.suggestions, state.query, Modifier.fillMaxWidth(), pickKeyword)
                        }
                        if (!state.searching && state.searchedQuery.isBlank() && state.searchHistory.isNotEmpty()) {
                            SearchHistorySection(
                                history = state.searchHistory,
                                onPick = pickKeyword,
                                onRemove = model::removeSearchHistory,
                                onClear = model::clearSearchHistory,
                            )
                        }
                        if (!state.searching && state.searchedQuery.isBlank() && trending.isNotEmpty()) {
                            SearchTrendingSection(trending = trending, onOpen = open)
                        }
                    }
                },
                dividerColor = Line,
                right = {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize().testTag("search_results"),
                        state = list,
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (state.searching || state.searchedQuery.isNotEmpty()) {
                            item(key = "search_status") { SearchStatus(state, model) }
                        }
                        searchResultItems(state, model, emptyList(), open, play)
                    }
                },
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f).testTag("search_results"),
                state = list,
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (showSuggestions) {
                    item(key = "search_suggestions_block") {
                        SuggestionRows(state.suggestions, state.query, Modifier.fillMaxWidth(), pickKeyword)
                    }
                }
                if (state.searching || state.searchedQuery.isNotEmpty()) {
                    item(key = "search_status") { SearchStatus(state, model) }
                }
                searchResultItems(state, model, trending, open, play, pickKeyword)
            }
        }
    }
}

/**
 * Scheme-2 warm cinema gradient header matching RankScreen and NewDramaCalendarScreen,
 * housing a high-contrast pure white pill search bar with embedded clear and submit pill buttons.
 */
@Composable
private fun SearchHeroHeader(
    state: HongguoUiState,
    model: HongguoViewModel,
    onBack: () -> Unit,
    onSubmit: () -> Unit,
) {
    val start = AccountHeroStart
    val end = AccountHeroEnd
    val glow = AccountHeroGlow
    val fieldInk = Color(0xFF292421)
    val fieldMuted = Color(0xFF6B625C)
    val canSubmit = state.query.isNotBlank()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(Brush.linearGradient(listOf(start, end)))
            .drawBehind {
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(glow, Color.Transparent),
                        center = Offset(size.width * 0.86f, size.height * 0.14f),
                        radius = size.width * 0.6f,
                    ),
                    radius = size.width * 0.6f,
                    center = Offset(size.width * 0.86f, size.height * 0.14f),
                )
            }
            .statusBarsPadding()
            .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.16f))
                    .clickable(role = Role.Button, onClick = onBack)
                    .testTag("search_back"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.ArrowBack, contentDescription = "返回", tint = Color.White, modifier = Modifier.size(20.dp))
            }

            // Pure white high-contrast search capsule
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 42.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .padding(start = 14.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(AppIcons.Search, contentDescription = null, tint = fieldMuted, modifier = Modifier.size(18.dp))
                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (state.query.isEmpty()) {
                        Text(
                            text = "搜索剧名、演员或关键词",
                            color = fieldMuted.copy(alpha = 0.8f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = state.query,
                        onValueChange = model::updateQuery,
                        singleLine = true,
                        textStyle = TextStyle(color = fieldInk, fontSize = 14.sp, lineHeight = 20.sp),
                        cursorBrush = SolidColor(Orange),
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { if (canSubmit) onSubmit() }),
                        modifier = Modifier.fillMaxWidth().testTag("search_input"),
                    )
                }
                if (state.query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFF0EAE4))
                            .clickable(role = Role.Button, onClickLabel = "清空搜索词") { model.updateQuery("") }
                            .testTag("search_clear"),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Close, contentDescription = "清空搜索词", tint = fieldMuted, modifier = Modifier.size(13.dp))
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (canSubmit) Orange else Orange.copy(alpha = 0.45f))
                        .clickable(enabled = canSubmit, role = Role.Button, onClick = onSubmit)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("search_button"),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "搜索",
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

private fun highlightQueryText(text: String, query: String, highlightColor: Color): AnnotatedString {
    val q = query.trim()
    if (q.isEmpty()) return AnnotatedString(text)
    val start = text.indexOf(q, ignoreCase = true)
    if (start < 0) return AnnotatedString(text)
    return buildAnnotatedString {
        append(text.substring(0, start))
        withStyle(SpanStyle(color = highlightColor, fontWeight = FontWeight.Bold)) {
            append(text.substring(start, start + q.length))
        }
        append(text.substring(start + q.length))
    }
}

@Composable
private fun SuggestionRows(
    suggestions: List<String>,
    query: String,
    modifier: Modifier,
    onPick: (String) -> Unit,
) {
    Surface(
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Line),
        modifier = modifier.testTag("search_suggestions"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            suggestions.forEachIndexed { index, suggestion ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onPick(suggestion) }
                        .heightIn(min = 46.dp)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(AppIcons.Search, contentDescription = null, tint = Muted, modifier = Modifier.size(17.dp))
                    Text(
                        text = highlightQueryText(suggestion, query, AccentText),
                        color = Ink,
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(AppIcons.ChevronRight, contentDescription = null, tint = Muted.copy(alpha = 0.6f), modifier = Modifier.size(16.dp))
                }
                if (index < suggestions.lastIndex) {
                    HorizontalDivider(modifier = Modifier.padding(horizontal = 14.dp), color = Line, thickness = 0.8.dp)
                }
            }
        }
    }
}

/** The searching row and the "……的搜索结果" row, shared by both orientations. */
@Composable
private fun SearchStatus(state: HongguoUiState, model: HongguoViewModel, modifier: Modifier = Modifier) {
    if (state.searching) {
        Row(
            modifier = modifier.fillMaxWidth().padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Orange)
            Text("正在寻找相关短剧…", Modifier.padding(start = 10.dp).weight(1f), color = Muted, fontSize = 14.sp)
            TextButton(onClick = model::cancelSearch, modifier = Modifier.testTag("search_cancel")) {
                Text("取消", fontSize = 13.sp, color = AccentInk)
            }
        }
    } else if (state.searchedQuery.isNotEmpty()) {
        Row(
            modifier = modifier.fillMaxWidth().padding(top = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = "“${state.searchedQuery}”的搜索结果",
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                lineHeight = 22.sp,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = Ink,
            )
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(SoftOrange)
                    .padding(horizontal = 9.dp, vertical = 3.dp),
            ) {
                Text("${state.results.size} 部", color = AccentText, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun LazyListScope.searchResultItems(
    state: HongguoUiState,
    model: HongguoViewModel,
    trending: List<DramaCard>,
    onOpen: (DramaCard) -> Unit,
    onPlay: (DramaCard) -> Unit,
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
        state.searchedQuery.isBlank() && trending.isNotEmpty()
    ) {
        item(key = "search_trending_block") {
            SearchTrendingSection(trending = trending, onOpen = onOpen)
        }
    } else if (state.results.isEmpty() && !state.searching && state.searchError == null &&
        (state.searchedQuery.isNotBlank() || state.searchHistory.isEmpty())
    ) {
        item(key = "search_empty") {
            EmptyPrompt(
                if (state.searchedQuery.isBlank()) "搜索你想看的短剧" else "没有找到相关剧集",
                if (state.searchedQuery.isBlank()) "输入剧名或关键词，查看完整选集。" else "试试缩短关键词，或换个剧名再搜索。",
            )
        }
    }
    itemsIndexed(state.results, key = { _, item -> item.id }) { index, card ->
        DramaResult(
            card = card,
            index = index,
            highlightQuery = state.searchedQuery,
            onPlay = { onPlay(card) },
            onClick = { onOpen(card) },
        )
    }
    state.searchError?.let { error ->
        item(key = "search_error") {
            FailurePanel(error, onRetry = if (state.results.isEmpty()) model::search else model::loadMore)
        }
    }
    if (state.hasMore && state.searchError == null) {
        item(key = "search_load_more") { LoadAheadFooter("search_load_more") }
    }
    if (state.results.isNotEmpty() && !state.hasMore && !state.loadingMore) {
        item(key = "search_end") {
            Text(
                "已经到底了",
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                color = Muted,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/** Scheme-2 trending section: horizontal TOP-5 poster rail with big italic rank numerals + hot title chips below. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SearchTrendingSection(trending: List<DramaCard>, onOpen: (DramaCard) -> Unit) {
    val topRail = trending.take(5)
    val moreTitles = trending.drop(5)
    Column(
        modifier = Modifier.fillMaxWidth().testTag("search_trending"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(AppIcons.Fire, contentDescription = null, tint = AccentInk, modifier = Modifier.size(16.dp))
                Text("热门搜剧榜", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                Text("滑动看更多", color = Muted, fontSize = 11.sp)
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(topRail.indices.toList(), key = { idx -> topRail[idx].id }) { idx ->
                    val card = topRail[idx]
                    val numColor = when (idx) {
                        0 -> Color(0xFFFF8B74)
                        1 -> Color(0xFFFBBF24)
                        2 -> Color(0xFFE2E8F0)
                        else -> Color.White.copy(alpha = 0.9f)
                    }
                    Column(
                        modifier = Modifier
                            .width(98.dp)
                            .clickable(role = Role.Button) { onOpen(card) }
                            .testTag("search_trending_$idx"),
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
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(54.dp)
                                    .align(Alignment.BottomCenter)
                                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.76f)))),
                            )
                            Text(
                                text = "${idx + 1}",
                                color = numColor,
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Black,
                                fontStyle = FontStyle.Italic,
                                style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 3f), 10f)),
                                modifier = Modifier.align(Alignment.BottomStart).padding(start = 7.dp, bottom = 2.dp),
                            )
                        }
                        Text(
                            text = card.title,
                            color = Ink,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        if (moreTitles.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("更多热搜剧名", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    moreTitles.forEachIndexed { idx, card ->
                        Surface(
                            onClick = { onOpen(card) },
                            shape = RoundedCornerShape(12.dp),
                            color = CardSurface,
                            border = BorderStroke(1.dp, Line),
                            modifier = Modifier.testTag("search_trending_${idx + topRail.size}"),
                        ) {
                            Text(
                                text = card.title,
                                color = Ink,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun DramaResult(
    card: DramaCard,
    index: Int,
    tag: String = "result_$index",
    highlightQuery: String = "",
    onPlay: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = CardSurface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, Line),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .width(76.dp)
                    .aspectRatio(DramaPosterRatio)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Cream),
            ) {
                Cover(card.cover, card.title, Modifier.fillMaxSize())
                if (card.episodeCount > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(34.dp)
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
                    )
                    Text(
                        text = "全${card.episodeCount}集",
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f).heightIn(min = 106.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = highlightQueryText(card.title, highlightQuery, AccentText),
                    color = Ink,
                    fontSize = 15.sp,
                    lineHeight = 21.sp,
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
                Spacer(Modifier.weight(1f))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("详情", color = Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                        Icon(AppIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(15.dp))
                    }
                    if (onPlay != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(Orange)
                                .clickable(role = Role.Button, onClick = onPlay)
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Icon(AppIcons.PlayFilled, contentDescription = null, tint = OnOrange, modifier = Modifier.size(13.dp))
                                Text("立即看", color = OnOrange, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    } else if (card.episodeCount > 0) {
                        Text("全 ${card.episodeCount} 集", color = AccentText, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
        }
    }
}

internal const val DramaPosterRatio = 7f / 10f

@Composable
internal fun PosterImage(url: String, modifier: Modifier, contentScale: ContentScale = ContentScale.Fit) {
    if (url.isNotBlank()) {
        AsyncImage(
            model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale,
        )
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
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
        modifier = Modifier.fillMaxWidth().testTag("search_history"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("最近搜索", color = Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(role = Role.Button, onClickLabel = "清空搜索历史", onClick = onClear)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("search_history_clear"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(AppIcons.Delete, contentDescription = null, tint = Muted, modifier = Modifier.size(14.dp))
                Text("清空", color = Muted, fontSize = 12.sp)
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            history.forEach { term ->
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Cream),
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
                                .clip(CircleShape)
                                .clickable(role = Role.Button, onClickLabel = "删除搜索记录 $term") { onRemove(term) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(AppIcons.Close, null, tint = Muted, modifier = Modifier.size(12.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun EmptyPrompt(title: String, subtitle: String) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(64.dp).clip(RoundedCornerShape(16.dp)).background(Cream), Alignment.Center) {
            Icon(AppIcons.VideoLibrary, null, modifier = Modifier.size(30.dp), tint = Muted)
        }
        Text(title, fontSize = 18.sp, lineHeight = 26.sp, fontWeight = FontWeight.Medium, color = Ink, textAlign = TextAlign.Center)
        Text(subtitle, fontSize = 14.sp, lineHeight = 22.sp, color = Muted, textAlign = TextAlign.Center)
    }
}
