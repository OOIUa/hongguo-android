package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal enum class FollowingGroup(val label: String) {
    UPDATED("有更新"), WATCHING("继续追看"), CAUGHT_UP("已追平")
}

internal fun FollowingEntry.group(history: LibraryEntry?): FollowingGroup = when {
    isCaughtUp(history) -> FollowingGroup.CAUGHT_UP
    newEpisodeCount > 0 -> FollowingGroup.UPDATED
    else -> FollowingGroup.WATCHING
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FollowingScreen(
    entries: List<FollowingEntry>,
    history: List<LibraryEntry>,
    editing: Boolean,
    onEditingChange: (Boolean) -> Unit,
    onOpen: (DramaCard) -> Unit,
    onEpisodes: (DramaCard) -> Unit,
    onRemove: (Set<String>) -> Unit,
    refreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val byId = remember(history) { history.associateBy { it.card.id } }
    val groups = remember(entries, byId) {
        entries.sortedByDescending { it.updatedAt }.groupBy { it.group(byId[it.card.id]) }.toSortedMap()
    }
    val allIds = remember(entries) { entries.mapTo(linkedSetOf()) { it.card.id } }
    var selected by remember(editing, allIds) { mutableStateOf(emptySet<String>()) }
    var confirming by remember(editing, allIds) { mutableStateOf(false) }
    BackHandler(enabled = editing && !confirming) { onEditingChange(false) }

    Column(Modifier.fillMaxSize().testTag("following_screen")) {
        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = { if (!refreshing && !editing) onRefresh() },
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val columns = if (maxWidth >= 720.dp) 2 else 1
                val side = if (maxWidth < 350.dp) 10.dp else 16.dp
                val bottom = if (editing) 12.dp else LocalNavClearance.current + 24.dp
                LazyColumn(
                    modifier = Modifier.fillMaxSize().testTag("following_list"),
                    contentPadding = PaddingValues(start = side, end = side, top = 6.dp, bottom = bottom),
                ) {
                    if (entries.isEmpty()) {
                        item {
                            EmptyPrompt("还没有追更的剧", "在连载剧的详情页或选集面板追更。")
                        }
                    }
                    groups.forEach { (group, shows) ->
                        val first = group == groups.firstKey()
                        item(key = "header_$group") {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(top = if (first) 0.dp else 14.dp)
                                    .background(CardSurface, RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                                    .heightIn(min = 42.dp).padding(start = 16.dp, end = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                if (group == FollowingGroup.UPDATED) {
                                    Box(Modifier.size(7.dp).background(Orange, CircleShape))
                                }
                                Text(group.label, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Ink)
                                Text(shows.size.toString(), fontSize = 13.sp,
                                    color = if (group == FollowingGroup.UPDATED) AccentInk else Muted)
                                if (first && !editing) {
                                    Spacer(Modifier.weight(1f))
                                    IconButton(onClick = onRefresh, enabled = !refreshing,
                                        modifier = Modifier.testTag("following_refresh")) {
                                        Icon(AppIcons.Refresh, "刷新追更", tint = Muted, modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                        }
                        val rows = shows.chunked(columns)
                        itemsIndexed(rows, key = { _, row -> "following_${row.first().card.id}" }) { index, row ->
                            val last = index == rows.lastIndex
                            val shape = if (last) RoundedCornerShape(bottomStart = 20.dp, bottomEnd = 20.dp) else RectangleShape
                            Row(
                                modifier = Modifier.fillMaxWidth().background(CardSurface, shape)
                                    .padding(horizontal = side),
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                row.forEach { entry ->
                                    val id = entry.card.id
                                    Column(Modifier.weight(1f)) {
                                        if (index != 0) HorizontalDivider(color = Line)
                                        FollowingRow(
                                            entry, byId[id], editing, id in selected,
                                            onSelect = { selected = if (it) selected + id else selected - id },
                                            onOpen = { onOpen(entry.card) },
                                            onEpisodes = { onEpisodes(entry.card) },
                                        )
                                    }
                                }
                                if (row.size < columns) Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        if (editing && entries.isNotEmpty()) {
            HorizontalDivider(color = Line)
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    .padding(top = 8.dp, bottom = LocalNavClearance.current + 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val all = selected == allIds
                Row(
                    modifier = Modifier.toggleable(all, role = Role.Checkbox) {
                        selected = if (it) allIds else emptySet()
                    }.heightIn(min = 48.dp).testTag("following_select_all"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FollowingCheck(all)
                    Text("全选", color = Ink, fontSize = 14.sp)
                }
                Button(
                    onClick = { confirming = true }, enabled = selected.isNotEmpty(),
                    colors = ButtonDefaults.buttonColors(containerColor = Orange, contentColor = OnOrange),
                    modifier = Modifier.testTag("following_remove"),
                ) {
                    Text(if (selected.isEmpty()) "取消追更" else "取消追更（${selected.size}）")
                }
            }
        }
    }
    if (confirming) {
        val subject = if (selected.size == 1) "《${entries.first { it.card.id in selected }.card.title}》"
            else "这 ${selected.size} 部剧"
        AlertDialog(
            onDismissRequest = { confirming = false },
            title = { Text("取消追更$subject？") },
            text = { Text("只移除本机追更，不影响账号追更、收藏和观看历史。") },
            dismissButton = { TextButton(onClick = { confirming = false }) { Text("保留追更") } },
            confirmButton = {
                TextButton(onClick = {
                    confirming = false
                    onRemove(selected)
                    onEditingChange(false)
                }, modifier = Modifier.testTag("following_confirm_remove")) { Text("取消追更", color = AccentInk) }
            },
        )
    }
}

@Composable
private fun FollowingRow(
    entry: FollowingEntry, history: LibraryEntry?, editing: Boolean, selected: Boolean,
    onSelect: (Boolean) -> Unit, onOpen: () -> Unit, onEpisodes: () -> Unit,
) {
    val card = entry.card
    val caughtUp = entry.isCaughtUp(history)
    val showBadge = !caughtUp && entry.newEpisodeCount > 0
    val click = if (editing) Modifier.toggleable(selected, role = Role.Checkbox, onValueChange = onSelect)
        else Modifier.clickable(role = Role.Button, onClick = onOpen)
    Row(
        modifier = Modifier.fillMaxWidth().testTag("following_item_${card.id}").then(click)
            .padding(vertical = if (editing) 10.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val poster = if (editing) Modifier.size(60.dp, 80.dp) else Modifier.size(76.dp, 101.dp)
        Box(
            modifier = poster.clip(RoundedCornerShape(12.dp))
                .then(if (editing) Modifier else Modifier.clickable(onClickLabel = "选集", onClick = onEpisodes)),
        ) {
            Cover(card.cover, card.title, Modifier.fillMaxSize())
            if (showBadge) {
                Text(
                    "新增 ${entry.newEpisodeCount} 集", color = OnOrange,
                    fontSize = 11.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    modifier = Modifier.align(Alignment.BottomStart).background(Orange, RoundedCornerShape(topEnd = 8.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                card.title, color = Ink, fontSize = 16.sp, lineHeight = 22.sp,
                fontWeight = FontWeight.Bold, overflow = TextOverflow.Ellipsis, maxLines = 2,
            )
            val status = when {
                entry.serializing == false -> "已完结"
                entry.updateFrequency.isNotBlank() -> entry.updateFrequency
                entry.serializing == true -> "连载中"
                else -> ""
            }
            val latestColor = if (showBadge) AccentInk else Muted
            val caption = buildAnnotatedString {
                when {
                    history == null || history.episodeIndex <= 0 -> append("还没看")
                    history.completed -> append("看完第 ${history.episodeIndex} 集")
                    else -> append("看到第 ${history.episodeIndex} 集")
                }
                if (caughtUp && status.isNotBlank()) append(" · $status")
                if (!caughtUp && card.episodeCount > 0) {
                    append(" / ")
                    withStyle(SpanStyle(color = latestColor)) {
                        append(if (entry.serializing == false) "全 ${card.episodeCount} 集" else "更新至 ${card.episodeCount} 集")
                    }
                }
            }
            Text(caption, fontSize = 13.sp, lineHeight = 19.sp, color = Muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!editing) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    val playColor = if (caughtUp) Ink else AccentInk
                    Row(
                        modifier = Modifier.background(if (caughtUp) Cream else SoftOrange, CircleShape)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(if (caughtUp) AppIcons.History else AppIcons.PlayFilled, null, Modifier.size(14.dp), tint = playColor)
                        Text(entry.resumeLabel(history), fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = playColor)
                    }
                    Row(
                        modifier = Modifier.clickable(role = Role.Button, onClick = onEpisodes).heightIn(min = 44.dp)
                            .testTag("following_episodes_${card.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(AppIcons.FormatListBulleted, null, modifier = Modifier.size(16.dp), tint = Muted)
                        Text("选集", fontSize = 13.sp, color = Muted)
                    }
                }
            }
        }
        if (editing) FollowingCheck(selected)
    }
}

@Composable
private fun FollowingCheck(selected: Boolean) {
    if (selected) {
        Box(Modifier.size(21.dp).background(Orange, CircleShape), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Check, null, Modifier.size(15.dp), tint = OnOrange)
        }
    } else Box(Modifier.size(21.dp).border(1.5.dp, Muted, CircleShape))
}
