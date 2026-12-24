package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountState

internal data class OverviewItems(
    val watching: List<LibraryEntry>,
    val updates: List<FollowingEntry>,
    val favorites: List<LibraryEntry>,
    val released: List<LibraryEntry> = emptyList(),
)

/** The library can briefly lag behind the current account during an owner change. */
internal fun releasedReservations(
    account: AccountState, device: List<LocalReservation>, historyOwnerId: String?,
): List<LibraryEntry> {
    val current = if (historyOwnerId != null && historyOwnerId == account.profile?.id) account else AccountState()
    val shelf = current.withDeviceReservations(device)
    return shelf.reservations.filter { it.card.id in shelf.reservationOnlineIds && !it.card.id.startsWith("reservation:") }
}

/** Deduplicate only the previews. An unfinished episode keeps its place in the recent row. */
internal fun overviewItems(
    history: List<LibraryEntry>,
    following: List<FollowingEntry>,
    favorites: List<ChaseFavorite>,
    columns: Int = 3,
    released: List<LibraryEntry> = emptyList(),
): OverviewItems {
    val follows = following.associateBy { it.card.id }
    val used = mutableSetOf<String>()
    val watching = history.asSequence().filter { entry ->
        val followed = follows[entry.card.id]
        when {
            !entry.completed -> true
            followed != null -> followed.newEpisodeCount == 0 && !followed.isCaughtUp(entry)
            else -> !entry.seriesCompleted && entry.episodeIndex < entry.card.episodeCount
        }
    }.filter { used.add(it.card.id) }.take(columns).toList()
    val updates = following.asSequence().filter { it.newEpisodeCount > 0 && used.add(it.card.id) }.take(2).toList()
    val online = released.asSequence().filter { used.add(it.card.id) }.take(columns).toList()
    val saved = favorites.asSequence().map { it.entry }.filter { used.add(it.card.id) }.take(columns).toList()
    return OverviewItems(watching, updates, saved, online)
}

@Composable
internal fun LibraryOverview(
    state: HongguoUiState, model: HongguoViewModel, released: List<LibraryEntry>,
    onReleased: (DramaCard) -> Unit, onEpisodes: (DramaCard) -> Unit,
) {
    val columns = if (isWideLayout()) 6 else 3
    val items = remember(state.history, state.following, state.chaseFavorites, columns, released) {
        overviewItems(state.history, state.following, state.chaseFavorites, columns, released)
    }
    val history = remember(state.history) { state.history.associateBy { it.card.id } }
    val following = remember(state.following) { state.following.associateBy { it.card.id } }
    val error = state.libraryError ?: state.historyError ?: state.chaseFavoritesError
    LazyColumn(
        Modifier.fillMaxSize().testTag("overview_list"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 18.dp).plusNavClearance(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (error != null) item { FailurePanel(error, model::reloadLibrary, "overview_retry") }
        if (items.watching.isNotEmpty()) item(key = "recent") {
            OverviewTitle("继续观看", AppTab.HISTORY, model)
            OverviewPosters(items.watching, columns, following, AppTab.HISTORY, model::playFromLibrary)
        }
        if (state.following.isNotEmpty()) item(key = "following") {
            val count = state.following.count { it.newEpisodeCount > 0 }
            val hint = when {
                count > 0 -> "$count 部有更新"
                state.following.all { it.isCaughtUp(history[it.card.id]) } -> "已全部追平"
                else -> "暂无更新"
            }
            OverviewTitle("追更动态", AppTab.FOLLOWING, model, hint, count > 0)
            if (items.updates.isNotEmpty()) {
                Surface(shape = RoundedCornerShape(19.dp), color = CardSurface, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                        items.updates.forEachIndexed { index, show ->
                            if (index > 0) HorizontalDivider(Modifier.padding(start = 57.dp), color = Line)
                            OverviewUpdateRow(
                                show = show, action = show.resumeLabel(history[show.card.id]),
                                onOpen = { model.playFromLibrary(show.card) },
                            )
                        }
                    }
                }
            }
        }
        if (items.released.isNotEmpty()) item(key = "released") {
            OverviewTitle("预约已上线", AppTab.RESERVATIONS, model)
            OverviewPosters(items.released, columns, emptyMap(), AppTab.RESERVATIONS, onReleased)
        }
        if (items.favorites.isNotEmpty()) item(key = "favorites") {
            OverviewTitle("最近收藏", AppTab.FAVORITES, model)
            OverviewPosters(items.favorites, columns, following, AppTab.FAVORITES, onEpisodes)
        }
        if (items.watching.isEmpty() && items.released.isEmpty() && items.favorites.isEmpty() && state.following.isEmpty() && error == null) {
            item {
                if (history.isNotEmpty()) OverviewTitle("观看历史", AppTab.HISTORY, model)
                EmptyPrompt(
                    if (history.isEmpty()) "片单还是空的" else "最近看的剧都看完了",
                    "看过的剧、追更、已上线的预约和收藏会在这里汇总。",
                )
            }
        }
    }
}

@Composable
private fun OverviewTitle(title: String, tab: AppTab, model: HongguoViewModel, note: String = "", highlight: Boolean = false) {
    val reservations = tab == AppTab.RESERVATIONS
    Row(Modifier.fillMaxWidth().clickable(role = Role.Button) {
        if (reservations) model.openReservations() else model.selectTab(tab)
    }
        .heightIn(min = 44.dp).testTag("overview_all_${tab.name.lowercase()}"),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = Ink)
        if (note.isNotEmpty()) Text(note, modifier = Modifier.padding(start = 8.dp),
            color = if (highlight) AccentInk else Muted, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        Spacer(Modifier.weight(1f))
        Text(if (reservations) "全部预约" else "全部${tab.channelLabel}", fontSize = 12.sp, color = Muted)
        Icon(AppIcons.ChevronRight, null, Modifier.size(16.dp), tint = Muted)
    }
}

@Composable
private fun OverviewPosters(
    entries: List<LibraryEntry>, columns: Int, following: Map<String, FollowingEntry>,
    tab: AppTab, onClick: (DramaCard) -> Unit,
) {
    val tag = when (tab) {
        AppTab.HISTORY -> "chase_resume"
        AppTab.RESERVATIONS -> "overview_reservation"
        else -> "overview_favorite"
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        entries.forEach { entry ->
            val show = following[entry.card.id]
            val card = show?.card ?: entry.card
            Column(Modifier.weight(1f).clickable(role = Role.Button) { onClick(card) }
                .testTag("${tag}_${card.id}")) {
                Box(Modifier.fillMaxWidth().aspectRatio(.82f).clip(RoundedCornerShape(11.dp)).background(Cream)) {
                    Cover(card.cover, card.title, Modifier.fillMaxSize())
                    if (tab == AppTab.HISTORY) {
                        val next = if (entry.completed) entry.episodeIndex + 1 else entry.episodeIndex.coerceAtLeast(1)
                        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .8f))))
                            .padding(start = 6.dp, end = 3.dp, top = 22.dp, bottom = 9.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Icon(AppIcons.PlayFilled, null, Modifier.size(15.dp), tint = Color.White)
                            Text("第 $next 集", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Color.White,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        WatchProgress(entry.copy(card = card), Modifier.align(Alignment.BottomCenter), Color.White.copy(alpha = .3f))
                        if (show != null && show.newEpisodeCount > 0) {
                            Text("新增 ${show.newEpisodeCount} 集", color = Color.White, fontSize = 11.sp,
                                modifier = Modifier.background(Orange, RoundedCornerShape(bottomEnd = 8.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
                        }
                    }
                }
                Text(card.title, modifier = Modifier.padding(top = 6.dp), fontSize = 14.sp, color = Ink,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        repeat(columns - entries.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun OverviewUpdateRow(show: FollowingEntry, action: String, onOpen: () -> Unit) {
    val card = show.card
    Row(Modifier.testTag("overview_update_${card.id}").fillMaxWidth()
        .clickable(role = Role.Button, onClick = onOpen).padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Cover(card.cover, card.title, Modifier.size(46.dp, 60.dp).clip(RoundedCornerShape(7.dp)).background(Cream))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(card.title, fontSize = 15.sp, color = Ink, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val compact = maxWidth < 141.dp
                Text(buildAnnotatedString {
                    pushStyle(SpanStyle(color = AccentInk))
                    append("更新至 ${card.episodeCount} 集")
                    pop()
                    append(if (compact) "\n" else " · ")
                    append("新增 ${show.newEpisodeCount} 集")
                }, style = TextStyle(fontSize = 12.sp, lineHeight = 17.sp), color = Muted)
            }
        }
        Surface(shape = RoundedCornerShape(22.dp), color = SoftOrange) {
            Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                Icon(AppIcons.PlayFilled, null, Modifier.size(14.dp), tint = AccentInk)
                Text(action, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = AccentInk)
            }
        }
    }
}
