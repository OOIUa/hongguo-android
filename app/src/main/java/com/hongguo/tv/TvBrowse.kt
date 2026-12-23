// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.protocol.RankBoard
import com.hongguo.android.*

@Composable
internal fun TvBrowse(
    state: HongguoUiState,
    model: HongguoViewModel,
    entryFocus: FocusRequester,
    focusRail: (() -> Unit)? = null,
) {
    when (state.tab) {
        AppTab.HOME -> TvHome(state, model, entryFocus, focusRail)
        AppTab.CATEGORY -> Discover(state, model, entryFocus, focusRail)
        AppTab.RANK -> Ranking(state, model, entryFocus, focusRail)
        AppTab.SEARCH -> TvSearchWorkspace(state, model, entryFocus, focusRail)
        else -> Unit
    }
}

@Composable
private fun TvPageTitle(text: String) = Text(
    text = text,
    color = Color.White,
    fontSize = 26.sp,
    fontWeight = FontWeight.Bold,
    maxLines = 1,
    overflow = TextOverflow.Ellipsis,
)

@Composable
private fun Discover(
    state: HongguoUiState,
    model: HongguoViewModel,
    entry: FocusRequester,
    focusRail: (() -> Unit)?,
) {
    var filtersOpen by rememberSaveable { mutableStateOf(false) }
    val filterFocus = remember { FocusRequester() }
    var restoreFilter by rememberSaveable { mutableStateOf(false) }

    fun closeFilters(apply: Boolean) {
        if (apply) model.applyBrowse() else model.discardBrowseDraft()
        filtersOpen = false
        restoreFilter = true
    }

    val appliedLabels = remember(state.browseApplied, state.filterGroups) {
        state.filterGroups.mapNotNull { group ->
            val selectedId = state.browseApplied.options[group.key].orEmpty()
            if (selectedId.isBlank()) null
            else group.options.firstOrNull { it.id == selectedId }?.label
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().testTag("tv_discover"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            TvPageTitle("发现")
            Spacer(Modifier.width(4.dp))
            val genres = listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧")
            genres.forEachIndexed { idx, (genre, label) ->
                val selected = genre == state.browseDraft.genre
                TvChip(
                    label = label,
                    selected = selected,
                    onClick = { model.changeGenre(genre) },
                    modifier = Modifier
                        .then(if (selected) Modifier.focusRequester(entry) else Modifier)
                        .onPreviewKeyEvent { ev ->
                            if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                                focusRail(); true
                            } else false
                        },
                )
            }
            TvChip(
                label = "热播榜单",
                selected = false,
                onClick = model::openRank,
                modifier = Modifier.testTag("tv_open_rank"),
                icon = AppIcons.Leaderboard,
            )
            Spacer(Modifier.weight(1f))
            TvButton(
                label = if (appliedLabels.isNotEmpty()) "筛选 (${appliedLabels.size})" else "筛选",
                onClick = { filtersOpen = true },
                modifier = Modifier.focusRequester(filterFocus).testTag("tv_open_filters"),
                selected = appliedLabels.isNotEmpty(),
                icon = AppIcons.Tune,
                compact = true,
            )
        }

        if (appliedLabels.isNotEmpty()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "当前条件：${appliedLabels.joinToString(" · ")}",
                    color = TvPalette.Peach,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        key(state.browseApplied) {
            val feed = state.category
            TvCatalogGrid(
                cards = feed.items,
                open = model::openDrama,
                loading = feed.loading || feed.loadingMore,
                error = feed.error,
                retry = if (feed.items.isEmpty()) model::applyBrowse else model::loadMoreBrowse,
                hasMore = feed.hasMore,
                more = model::loadMoreBrowse,
                empty = "当前分类没有剧集",
                focusRail = focusRail,
            )
        }
    }

    if (filtersOpen) {
        val applyFocus = remember { FocusRequester() }
        TvSideSheet(
            title = "筛选条件",
            onDismiss = { closeFilters(false) },
            widthFraction = 0.50f,
            subtitle = "选择条件后点击查看结果",
        ) {
            Column(
                modifier = Modifier.fillMaxSize().testTag("tv_filters"),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton(
                        label = "查看结果",
                        onClick = { closeFilters(true) },
                        modifier = Modifier.focusRequester(applyFocus),
                        primary = true,
                        compact = true,
                    )
                    TvButton(
                        label = "重置",
                        onClick = { model.resetBrowse(); filtersOpen = false; restoreFilter = true },
                        compact = true,
                    )
                    TvButton(
                        label = "取消",
                        onClick = { closeFilters(false) },
                        compact = true,
                    )
                }
                if (state.filtersLoading) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = TvPalette.Peach)
                        Text("正在加载筛选项…", color = TvPalette.Muted, fontSize = 14.sp)
                    }
                }
                state.filtersError?.let { issue ->
                    Text(issue, color = TvPalette.DangerInk, fontSize = 14.sp)
                    TvButton("重试", model::reloadFilters, compact = true)
                }
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(vertical = 4.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    items(state.filterGroups, key = { it.key }) { group ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(group.label, color = TvPalette.Muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            Row(
                                Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 3.dp, horizontal = 2.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                group.options.forEach { option ->
                                    TvChip(
                                        label = option.label,
                                        selected = state.browseDraft.options[group.key].orEmpty() == option.id,
                                        onClick = { model.selectFilter(group.key, option.id) },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { applyFocus.requestFocus() }
            }
        }
    }

    LaunchedEffect(filtersOpen) {
        if (!filtersOpen && restoreFilter) {
            withFrameNanos { }
            runCatching { filterFocus.requestFocus() }
            restoreFilter = false
        }
    }
}

@Composable
private fun Ranking(
    state: HongguoUiState,
    model: HongguoViewModel,
    entry: FocusRequester,
    focusRail: (() -> Unit)?,
) {
    Column(
        modifier = Modifier.fillMaxSize().testTag("tv_rank"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TvPageTitle("热播榜单")
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                RankBoard.entries.forEachIndexed { idx, board ->
                    val selected = board == state.rankBoard
                    TvChip(
                        label = board.label,
                        selected = selected,
                        onClick = { model.selectRankBoard(board) },
                        modifier = Modifier
                            .then(if (selected) Modifier.focusRequester(entry) else Modifier)
                            .onPreviewKeyEvent { ev ->
                                if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                                    focusRail(); true
                                } else false
                            },
                    )
                }
            }
        }
        key(state.rankBoard) {
            val cards = remember(state.rankEntries) { state.rankEntries.map { it.toCard() } }
            val ranks = remember(state.rankEntries) { state.rankEntries.associate { it.series.id to it.rank } }
            TvCatalogGrid(
                cards = cards,
                open = model::openDrama,
                loading = state.rankLoading,
                error = state.rankError,
                retry = model::retryRank,
                hasMore = state.rankPage < state.rankTotalPages,
                more = model::loadMoreRank,
                empty = "暂无榜单内容",
                ranks = ranks,
                focusRail = focusRail,
            )
        }
    }
}

/**
 * 10-foot TV poster grid: large 3:4 portrait posters (~5 columns on 1080p TV),
 * automatic pagination near bottom, focus restoration on back, and Left-edge return to nav rail.
 */
@Composable
internal fun TvCatalogGrid(
    cards: List<DramaCard>,
    open: (DramaCard) -> Unit,
    loading: Boolean,
    error: String?,
    retry: () -> Unit,
    hasMore: Boolean,
    more: () -> Unit,
    empty: String,
    ranks: Map<String, Int> = emptyMap(),
    firstFocus: FocusRequester? = null,
    focusRail: (() -> Unit)? = null,
    columns: GridCells = GridCells.Adaptive(minSize = 148.dp),
) {
    var returnId by rememberSaveable { mutableStateOf("") }
    val restore = remember { FocusRequester() }
    val layout = rememberLazyGridState()

    // Automatic pagination as the user navigates near the end of the grid (no manual "Load more" click needed)
    LaunchedEffect(layout, cards.size, hasMore, loading, error) {
        snapshotFlow { layout.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 }
            .collect { lastVisible ->
                if (hasMore && !loading && error == null && cards.isNotEmpty() && lastVisible >= cards.lastIndex - 5) {
                    more()
                }
            }
    }

    LazyVerticalGrid(
        columns = columns,
        state = layout,
        modifier = Modifier.fillMaxSize(),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
    ) {
        itemsIndexed(cards, key = { _, card -> card.id }) { index, card ->
            val isReturn = card.id == returnId
            val extra = when {
                isReturn && index == 0 && firstFocus != null -> Modifier.focusRequester(firstFocus).focusRequester(restore)
                isReturn -> Modifier.focusRequester(restore)
                index == 0 && firstFocus != null -> Modifier.focusRequester(firstFocus)
                else -> Modifier
            }
            TvPosterCard(
                card = card,
                onClick = { returnId = card.id; open(card) },
                modifier = extra.onPreviewKeyEvent { ev ->
                    // Let leftmost cards cleanly jump back to the breathing rail if focus has no left sibling
                    if (index == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                        focusRail(); true
                    } else false
                },
                rank = ranks[card.id],
            )
            if (isReturn) {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    runCatching { restore.requestFocus() }
                    returnId = ""
                }
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(
                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                when {
                    loading -> Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = TvPalette.Peach)
                        Text("正在加载更多剧集…", color = TvPalette.Muted, fontSize = 14.sp)
                    }
                    error != null -> {
                        Text(error, color = TvPalette.DangerInk, fontSize = 14.sp)
                        TvButton("重试", retry, primary = true, compact = true)
                    }
                    cards.isEmpty() -> Text(empty, color = TvPalette.Muted, fontSize = 15.sp)
                    hasMore -> TvButton("加载更多", more, compact = true)
                }
            }
        }
    }
}
