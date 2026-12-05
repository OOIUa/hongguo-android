package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Leaderboard
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.hongguo.account.protocol.RankBoard
import com.hongguo.account.protocol.RankEntry
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.mergedWith
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import java.util.Locale

/** Header button that opens the full boards. */
@Composable
internal fun RankEntryButton(model: HongguoViewModel, tag: String) {
    // COUI 没有榜单图标（phase9 也沿用 Material Leaderboard）。
    IconButton(onClick = model::openRank, modifier = Modifier.testTag(tag)) {
        Icon(Icons.Outlined.Leaderboard, "榜单", tint = COUITheme.colorScheme.labelPrimary)
    }
}

/**
 * The four drama boards and the separate actor ranking（COUI 示例样式）：
 * [CouiPageScaffold] + 固定小顶栏（自带返回按钮）+ 顶栏下的 COUI [TabRow]；
 * 演员子榜是横向滚动的 COUI [Chip] 行。
 */
@Composable
internal fun RankScreen(state: HongguoUiState, model: HongguoViewModel) {
    BackHandler(enabled = LocalPageActive.current, onBack = model::closeRank)
    val listState = key(state.actorRankSelected, state.rankBoard, state.actorRankBoard) { rememberLazyListState() }
    val boards = RankBoard.entries
    val tabs = boards.map { it.label } + "演员榜"
    val selectedIndex = if (state.actorRankSelected) boards.size else state.rankBoard.ordinal
    CouiPageScaffold(
        title = "榜单",
        modifier = Modifier.fillMaxSize().testTag("rank_screen"),
        topBarStyle = CouiTopBarStyle.Small,
        onBack = model::closeRank,
        topBarBottomContent = {
            Column {
                TabRow(
                    tabs = tabs,
                    selectedTabIndex = selectedIndex,
                    onTabSelected = { index ->
                        if (index == boards.size) model.selectActorRank()
                        else model.selectRankBoard(boards[index])
                    },
                    modifier = Modifier.testTag("rank_boards"),
                )
                if (state.actorRankSelected) {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActorRankBoard.entries.forEach { board ->
                            Chip(
                                selected = state.actorRankBoard == board,
                                onClick = { model.selectActorRankBoard(board) },
                                label = board.label,
                                modifier = Modifier.testTag("rank_actor_board_${board.name.lowercase(Locale.ROOT)}"),
                            )
                        }
                    }
                }
            }
        },
    ) { scope ->
        RankList(state, model, listState, scope.contentPadding)
    }
}

@Composable
private fun RankList(state: HongguoUiState, model: HongguoViewModel, listState: LazyListState,
                     hostPadding: PaddingValues) {
    LazyColumn(
        modifier = Modifier.fillMaxSize()
            .overScrollVertical().scrollEndHaptic()
            .testTag("rank_list"),
        state = listState,
        contentPadding = hostPadding.mergedWith(PaddingValues(horizontal = 16.dp, vertical = 12.dp).plusNavClearance()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberCOUIFlingBehavior(),
    ) {
        if (state.actorRankSelected) {
            items(state.actorRankEntries, key = { it.id }) { entry ->
                ActorRankRow(entry) { model.searchRankActor(entry.name) }
            }
        } else {
            items(state.rankEntries, key = { it.series.id }) { entry -> RankRow(entry) { model.openDrama(entry.toCard()) } }
        }
        when {
            state.rankError != null -> item { FailurePanel(state.rankError, model::retryRank) }
            state.rankLoading -> item {
                Box(Modifier.fillMaxWidth().padding(vertical = 20.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
                }
            }
            state.hasMoreRanks -> item {
                LaunchedEffect(state.actorRankSelected, state.rankBoard, state.actorRankBoard, state.rankPage) { model.loadMoreRank() }
            }
            state.actorRankSelected && state.actorRankEntries.isEmpty() -> item {
                EmptyPrompt("暂无演员榜数据", "请稍后再来看看。")
            }
        }
    }
}

@Composable
private fun ActorRankRow(entry: ActorRankEntry, onSearch: () -> Unit) {
    Row(Modifier.fillMaxWidth().testTag("rank_actor_${entry.id}")
        .clickable(role = Role.Button, onClickLabel = "搜索${entry.name}的作品", onClick = onSearch)
        .heightIn(min = 72.dp).padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (entry.rank > 0) entry.rank.toString() else "–", Modifier.widthIn(min = 30.dp),
            color = if (entry.rank in 1..3) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.Bold, maxLines = 1)
        Box(Modifier.size(48.dp).clip(CircleShape).background(COUITheme.colorScheme.container4), contentAlignment = Alignment.Center) {
            Text(entry.name.take(1), color = COUITheme.colorScheme.labelPrimary,
                style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clearAndSetSemantics { })
            if (entry.avatar.isNotBlank()) {
                AsyncImage(model = entry.avatar, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(entry.name, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyXL,
                fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.heat.isNotBlank()) Text(entry.heat, color = COUITheme.colorScheme.primaryText,
                style = COUITheme.textStyles.bodyXS, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (entry.description.isNotBlank()) {
                Text(entry.description, color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyS, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Icon(COUIIcons.Search, contentDescription = null, tint = COUITheme.colorScheme.labelSecondary, modifier = Modifier.size(18.dp))
    }
}

internal fun RankEntry.toCard() = DramaCard(series.id, series.title, series.cover, episodeCount, series.description)

@Composable
private fun RankRow(entry: RankEntry, onOpen: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onOpen).heightIn(min = 112.dp).testTag("rank_${entry.series.id}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (entry.rank > 0) entry.rank.toString() else "–", Modifier.width(30.dp),
            color = if (entry.rank in 1..3) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.headlineXS, fontWeight = FontWeight.Bold, maxLines = 1)
        Cover(entry.series.cover, entry.series.title, Modifier.width(78.dp).height(106.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(entry.series.title, color = COUITheme.colorScheme.labelPrimary,
                style = COUITheme.textStyles.bodyL, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOf(entry.heat, if (entry.episodeCount > 0) "全 ${entry.episodeCount} 集" else "").filter { it.isNotBlank() }.joinToString(" · "),
                color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.bodyXS, maxLines = 1)
            if (entry.series.description.isNotBlank()) Text(entry.series.description,
                color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
