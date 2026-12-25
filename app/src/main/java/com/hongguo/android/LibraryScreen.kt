package com.hongguo.android

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.FavoriteFolder
import java.util.Locale
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "library_screen")
}

/** 三套手机主题共用的片单频道。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CinemaChaseScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String = "library_screen",
) {
    val activeTab = state.tab.takeIf { it.isLibrary } ?: state.libraryTabOrder.defaultTab
    val history = activeTab == AppTab.HISTORY
    val kind = if (history) "history" else "favorites"
    val order = state.libraryTabOrder
    val account by accountModel.state.collectAsStateWithLifecycle()
    val owner = accountModel.ownerKey
    val folderFilter = rememberFavoriteFolderFilter(owner, account, state.historyOwnerId)
    val canManage = when (activeTab) {
        AppTab.FAVORITES -> folderFilter.current == null && state.chaseFavorites.isNotEmpty()
        AppTab.HISTORY -> state.history.isNotEmpty()
        AppTab.FOLLOWING -> state.following.isNotEmpty()
        else -> false
    }
    var chooser by remember(state.historyOwnerId) { mutableStateOf<DramaCard?>(null) }
    chooser?.let { card -> LibraryEpisodeSheet(card, state, model, accountModel) { chooser = null } }

    var managing by rememberSaveable(activeTab, state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(kind, state.historyOwnerId) { mutableStateOf(false) }
    var showTabOrderSheet by rememberSaveable { mutableStateOf(false) }
    var accountAction by rememberSaveable(activeTab) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(canManage) { if (!canManage) managing = false }
    LaunchedEffect(owner) {
        if (owner != null && accountAction?.first != owner) accountAction = null
    }
    LaunchedEffect(activeTab, owner) {
        if (activeTab == AppTab.FAVORITES || activeTab == AppTab.OVERVIEW) model.backfillPlaceholderFavoritesIfNeeded()
    }
    if (state.followingReady && (activeTab == AppTab.OVERVIEW || activeTab == AppTab.FOLLOWING)) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { model.refreshFollowing() }
        LaunchedEffect(activeTab, state.historyOwnerId) { model.refreshFollowing() }
    }

    val pagerState = rememberPagerState(
        initialPage = order.indexOf(activeTab),
        pageCount = { order.tabs.size },
    )
    val scope = rememberCoroutineScope()
    var appliedOrder by remember { mutableStateOf(order) }
    var lastSyncedTab by remember { mutableStateOf(activeTab) }
    val latestActiveTab by rememberUpdatedState(activeTab)
    val latestOrder by rememberUpdatedState(order)
    val latestAppliedOrder by rememberUpdatedState(appliedOrder)

    LaunchedEffect(activeTab, order) {
        lastSyncedTab = activeTab
        val targetPage = order.indexOf(activeTab)
        if (appliedOrder != order) {
            if (pagerState.currentPage != targetPage || pagerState.currentPageOffsetFraction != 0f) {
                pagerState.scrollToPage(targetPage)
            }
            appliedOrder = order
        } else if (pagerState.currentPage != targetPage || pagerState.currentPageOffsetFraction != 0f) {
            pagerState.animateScrollToPage(
                page = targetPage,
                animationSpec = ChannelScrollSpec,
            )
        }
    }

    LaunchedEffect(pagerState) {
        snapshotFlow { pagerState.settledPage to pagerState.isScrollInProgress }
            .collect { (settled, scrolling) ->
                if (scrolling || appliedOrder != latestOrder) return@collect
                val expectedPage = latestOrder.indexOf(latestActiveTab)
                if (settled != expectedPage && latestActiveTab == lastSyncedTab) {
                    val swipedTab = latestOrder.tabAt(settled)
                    lastSyncedTab = swipedTab
                    model.selectTab(swipedTab)
                }
            }
    }

    val pagerPosition = {
        when {
            latestAppliedOrder != latestOrder -> latestOrder.indexOf(latestActiveTab).toFloat()
            // The pager can retain a one-pixel offset after settling. Finish on the exact label size.
            !pagerState.isScrollInProgress -> pagerState.currentPage.toFloat()
            else -> (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, latestOrder.tabs.lastIndex.toFloat())
        }
    }

    val historyById = remember(state.history) { state.history.associateBy { it.card.id } }
    val wide = isWideLayout()
    val columns = if (wide) 6 else 3
    val hasUpdates = remember(state.following) { state.following.any { it.newEpisodeCount > 0 } }
    val favoritesListState = rememberLazyListState()
    val historyListState = rememberLazyListState()

    Column(Modifier.fillMaxSize().testTag(rootTag)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = if (wide) 0.dp else 8.dp, bottom = if (wide) 4.dp else 6.dp)
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ChannelTabs(
                channels = order.tabs,
                selectedIndex = order.indexOf(activeTab),
                position = pagerPosition,
                label = { it.channelLabel },
                tag = { "library_${it.name.lowercase()}" },
                modifier = Modifier.weight(1f),
                updatedChannel = AppTab.FOLLOWING.takeIf { hasUpdates },
            ) { tab ->
                val index = order.indexOf(tab)
                if (activeTab != tab) {
                    model.selectTab(tab)
                } else if (pagerState.currentPage != index || pagerState.currentPageOffsetFraction != 0f) {
                    scope.launch { pagerState.animateScrollToPage(index, animationSpec = ChannelScrollSpec) }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!managing && (activeTab != AppTab.FOLLOWING || !canManage)) {
                    IconButton(
                        onClick = { showTabOrderSheet = true },
                        modifier = Modifier.size(44.dp).testTag("library_tab_order"),
                    ) {
                        Icon(AppIcons.SwapVert, "频道排序", tint = Ink, modifier = Modifier.size(21.dp))
                    }
                }
                if (managing && history && state.history.isNotEmpty()) {
                    TextButton(
                        onClick = { confirmClear = true },
                        contentPadding = PaddingValues(horizontal = 5.dp),
                        modifier = Modifier.width(48.dp).testTag("clear_$kind"),
                    ) {
                        Text("清空", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, softWrap = false)
                    }
                }
                if (canManage) {
                    TextButton(
                        onClick = { managing = !managing },
                        contentPadding = PaddingValues(horizontal = 5.dp),
                        modifier = Modifier.width(48.dp).testTag("library_manage"),
                    ) {
                        Text(
                            text = if (managing) "完成" else if (activeTab == AppTab.FOLLOWING) "编辑" else "管理",
                            color = if (managing) AccentInk else Muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        if (activeTab == AppTab.FOLLOWING || activeTab == AppTab.OVERVIEW) {
            state.followingError?.let { error ->
                Box(Modifier.padding(horizontal = 16.dp)) {
                    AccountNotice(error, "重试", onAction = { model.refreshFollowing(force = true) }, tag = "following_error")
                }
            }
        }
        HorizontalPager(
            userScrollEnabled = !managing,
            state = pagerState,
            key = { page -> order.tabAt(page) },
            beyondViewportPageCount = 0,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("library_pager"),
        ) { page ->
            val pageTab = order.tabAt(page)
            val pageHistory = pageTab == AppTab.HISTORY
            when (pageTab) {
                AppTab.OVERVIEW -> {
                    val local by accountModel.localState.collectAsStateWithLifecycle()
                    val released = remember(account, local.entries, state.historyOwnerId) {
                        releasedReservations(account, local.entries, state.historyOwnerId)
                    }
                    LibraryOverview(state, model, released, onReleased = { card ->
                        if (accountModel.ownerKey == owner) model.openDrama(card)
                    }, onEpisodes = { chooser = it })
                }
                AppTab.FOLLOWING -> Box(Modifier.fillMaxSize()) {
                    val undo = remember(state.historyOwnerId) { SnackbarHostState() }
                    val pageScope = rememberCoroutineScope()
                    FollowingScreen(
                        entries = state.following, history = state.history,
                        editing = managing && pageTab == activeTab,
                        onEditingChange = { managing = it },
                        onOpen = model::playFromLibrary, onEpisodes = { chooser = it },
                        onRemove = { ids ->
                            val removed = state.following.filter { it.card.id in ids }
                            model.removeFollowing(ids)
                            pageScope.launch {
                                undo.currentSnackbarData?.dismiss()
                                val result = undo.showSnackbar("已取消追更 ${removed.size} 部剧", "撤销", duration = SnackbarDuration.Short)
                                if (result == SnackbarResult.ActionPerformed) model.restoreFollowing(state.historyOwnerId, removed)
                            }
                        },
                        refreshing = state.followingRefreshing,
                        onRefresh = { model.refreshFollowing(force = true) },
                    )
                    SnackbarHost(undo, Modifier.align(Alignment.BottomCenter).padding(bottom = LocalNavClearance.current))
                }
                else -> CinemaChasePage(
                    state = state,
                    model = model,
                    account = account,
                    accountModel = accountModel,
                    owner = owner,
                    folderFilter = folderFilter,
                    history = pageHistory,
                    managing = managing && pageTab == activeTab,
                    columns = columns,
                    historyById = historyById,
                    listState = if (pageHistory) historyListState else favoritesListState,
                    accountAction = if (pageHistory) null else accountAction,
                    onAccountAction = { accountAction = it },
                    onConfirmClearFavorites = { confirmClear = true },
                )
            }
        }
    }

    if (confirmClear) LocalClearDialog(history, model) { confirmClear = false }
    if (showTabOrderSheet) {
        LibraryTabOrderSheet(
            current = order,
            onDismiss = { showTabOrderSheet = false },
            onSelect = { nextOrder ->
                showTabOrderSheet = false
                if (nextOrder != order) {
                    model.setLibraryTabOrder(nextOrder)
                }
            },
        )
    }
}

/** Each shelf owns its selection. A saved selection is scoped to the verified session even
 * when two accounts use the same folder ID and the pager recreates its page. */
internal class FavoriteFolderFilter(
    val folders: List<FavoriteFolder>,
    val current: FavoriteFolder?,
    val unavailable: Boolean,
    val select: (String?) -> Unit,
)

@Composable
internal fun rememberFavoriteFolderFilter(
    owner: String?, account: AccountState, shelfOwner: String? = account.profile?.id,
): FavoriteFolderFilter {
    val profile = account.profile?.id
    val active = owner != null && profile != null && shelfOwner == profile && account.sessionStatus == AccountSessionStatus.LOGGED_IN
    val folders = if (active) account.favoriteFolders else emptyList()
    return key(owner, profile, active) {
        var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
        val selected = folders.firstOrNull { it.id == selectedId }
        LaunchedEffect(selectedId, selected, account.busy) {
            if (!account.busy && selected == null) selectedId = null
        }
        FavoriteFolderFilter(folders, selected, active && account.foldersUnavailable) { selectedId = it }
    }
}

internal fun FavoriteFolder.emptyMessage() = when {
    partial -> "这个收藏夹的作品尚未同步完整"
    seriesIds.isEmpty() -> "这个收藏夹是空的"
    else -> "这个收藏夹暂无可显示的作品"
}

@Composable
internal fun FavoriteFolderBar(
    filter: FavoriteFolderFilter,
    allCount: Int,
    visibleCloudIds: Set<String>,
    horizontalPadding: Dp,
    onSelected: () -> Unit = {},
) {
    val current = filter.current
    if (filter.folders.isNotEmpty()) {
        LazyRow(
            Modifier.fillMaxWidth().testTag("favorite_folders"),
            contentPadding = PaddingValues(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(key = "all") {
                FilterChip(
                    selected = current == null,
                    onClick = { filter.select(null); onSelected() },
                    label = { Text("全部收藏 $allCount") },
                    modifier = Modifier.testTag("favorite_folder_all"),
                )
            }
            items(filter.folders, key = { it.id }) { folder ->
                val visible = folder.seriesIds.count { it in visibleCloudIds }
                FilterChip(
                    selected = current?.id == folder.id,
                    onClick = { filter.select(folder.id); onSelected() },
                    label = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(folder.name, Modifier.widthIn(max = 160.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(if (folder.partial) "可见 $visible" else visible.toString(), fontSize = 12.sp)
                        }
                    },
                    modifier = Modifier.testTag("favorite_folder_" + folder.id),
                )
            }
        }
    }
    val notice = when {
        filter.unavailable && filter.folders.isEmpty() -> "收藏夹暂时无法同步，仍可查看全部收藏"
        filter.unavailable -> "收藏夹暂时无法同步，已保留上次记录"
        current?.detailUnavailable == true -> "这个收藏夹暂时无法完整刷新，仅显示已同步的作品"
        current?.partial == true -> "仅显示已同步到片单的作品"
        else -> null
    }
    if (notice != null) {
        Text(notice, Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp), color = Muted, fontSize = 12.sp)
    }
    if (current != null) {
        Text("请在「全部收藏」中管理收藏", Modifier.padding(horizontal = horizontalPadding, vertical = 4.dp),
            color = Muted, fontSize = 12.sp)
    }
}

@Composable
internal fun CinemaChasePage(
    state: HongguoUiState,
    model: HongguoViewModel,
    account: AccountState,
    accountModel: AccountViewModel,
    owner: String?,
    folderFilter: FavoriteFolderFilter,
    history: Boolean,
    managing: Boolean,
    columns: Int,
    historyById: Map<String, LibraryEntry>,
    listState: LazyListState,
    accountAction: Pair<String, String>?,
    onAccountAction: (Pair<String, String>?) -> Unit,
    onConfirmClearFavorites: () -> Unit,
) {
    val kind = if (history) "history" else "favorites"
    val itemPrefix = if (history) "history" else "favorite"
    val folder = folderFilter.current.takeUnless { history }
    val favorites = remember(state.chaseFavorites, folder) {
        if (folder == null) state.chaseFavorites
        else state.chaseFavorites.filter { it.inAccount && it.entry.card.id in folder.seriesIds }
    }
    val activeEntries = if (history) state.history else favorites.map { it.entry }
    val followingById = remember(state.following) { state.following.associateBy { it.card.id } }
    val error = state.libraryError ?: if (history) state.historyError else state.chaseFavoritesError

    Column(Modifier.fillMaxSize()) {
        if (!history && (folderFilter.folders.isNotEmpty() || folderFilter.unavailable)) {
            val folderScope = rememberCoroutineScope()
            val cloudIds = remember(state.chaseFavorites) {
                state.chaseFavorites.filter { it.inAccount }.mapTo(hashSetOf()) { it.entry.card.id }
            }
            FavoriteFolderBar(folderFilter, state.chaseFavorites.size, cloudIds, horizontalPadding = 16.dp) {
                folderScope.launch { listState.scrollToItem(0) }
            }
        }
        accountAction?.takeIf { owner == null || it.first == owner }?.let { (_, id) ->
            val busy = id in account.favoriteBusyIds
            val uncertain = id in account.favoriteUncertainIds
            val message = when {
                busy -> "正在同步收藏…"
                uncertain -> account.message ?: "本次收藏变更尚未确认。"
                else -> account.message
            }
            if (message != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                AccountNotice(message, when {
                    busy -> null
                    uncertain -> "核对状态"
                    else -> "知道了"
                }, onAction = {
                    if (uncertain) {
                        if (owner != null && owner == accountModel.ownerKey) accountModel.resolveFavorite(id)
                    } else {
                        onAccountAction(null)
                        accountModel.consumeMessage()
                    }
                }, enabled = !busy && (!uncertain || owner != null), tag = "chase_favorite_feedback")
            }
        }
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .testTag("${kind}_list"),
            contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp).plusNavClearance(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (error != null) {
                item(key = "storage_error") {
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        FailurePanel(error, model::reloadLibrary, "${kind}_storage_retry")
                    }
                }
            }

            // Section header for the poster wall
            item(key = "wall_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = (if (history) "全部看过" else folder?.name ?: "全部收藏") + "（" + activeEntries.size + "）",
                        modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = Muted,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (managing && history) {
                        Text("从本设备移除", color = AccentInk, fontSize = 11.sp)
                    } else if (managing && state.historyOwnerId == null && state.favorites.isNotEmpty()) {
                        TextButton(onClick = onConfirmClearFavorites, modifier = Modifier.testTag("clear_favorites")) {
                            Text("清空", color = AccentInk, fontSize = 12.sp)
                        }
                    }
                }
            }

            if (activeEntries.isEmpty() && error == null) {
                item(key = "empty") {
                    if (folder != null) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            EmptyPrompt(title = folder.emptyMessage(), subtitle = "切换到全部收藏可查看其他作品。")
                        }
                    } else if (!history && account.busy && state.historyOwnerId != null) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            AccountNotice("正在同步收藏…", tag = "chase_favorites_loading")
                        }
                    } else {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            EmptyPrompt(
                                title = if (history) "还没有观看记录" else "还没有收藏的剧集",
                                subtitle = if (history) "开始播放后，这里会记住集数和进度。"
                                else "在剧集详情或播放器中点收藏，喜欢的故事就会留在这里。",
                            )
                        }
                    }
                }
            }

            // History and favorites share a continuous poster grid, including across day boundaries.
            itemsIndexed(activeEntries.chunked(columns), key = { _, row -> "${kind}_row_${row.first().card.id}" }) { rowIndex, row ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateItem()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    row.forEachIndexed { column, entry ->
                        val index = rowIndex * columns + column
                        val follow = followingById[entry.card.id]
                        val card = follow?.card ?: entry.card
                        val progress = if (history) entry else historyById[card.id] ?: entry
                        CinemaPosterTile(
                            progressEntry = progress.copy(card = card),
                            following = follow,
                            history = history,
                            account = account,
                            managing = managing && folder == null,
                            itemTag = "${itemPrefix}_item_$index",
                            removeTag = "${itemPrefix}_remove_$index",
                            modifier = Modifier.weight(1f),
                            onOpen = { if (history) model.playFromLibrary(card) else model.openLibrary(entry) },
                            onRemove = {
                                if (history) {
                                    model.removeHistory(card.id)
                                } else {
                                    if (favorites[index].inAccount && owner != null) {
                                        accountModel.consumeMessage()
                                        onAccountAction(owner to card.id)
                                    }
                                    model.removeFavorite(entry.card)
                                }
                            },
                        )
                    }
                    repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun CinemaPosterTile(
    progressEntry: LibraryEntry,
    following: FollowingEntry?,
    history: Boolean,
    account: AccountState,
    managing: Boolean,
    itemTag: String,
    removeTag: String,
    modifier: Modifier,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val card = progressEntry.card
    val serial = following?.takeIf { it.serializing != false }
    val badgeText = when {
        serial?.isCaughtUp(progressEntry) == true -> "已追平"
        !history && serial != null -> "更新至 ${card.episodeCount} 集"
        else -> progressEntry.completedCaption
    } ?: when {
        progressEntry.episodeIndex > 0 && card.episodeCount > 0 ->
            "看至 ${progressEntry.episodeIndex}/${card.episodeCount} 集"
        progressEntry.episodeIndex > 0 ->
            "第 ${progressEntry.episodeIndex} 集 · ${libraryPositionLabel(progressEntry.positionMs)}"
        card.episodeCount > 0 ->
            "全 ${card.episodeCount} 集"
        else -> "查看剧集"
    }
    val showBar = history || progressEntry.episodeIndex > 0

    Column(
        modifier = modifier
            .clickable(role = Role.Button, onClick = onOpen)
            .testTag(itemTag),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(DramaPosterRatio)
                .clip(RoundedCornerShape(16.dp))
                .background(Cream),
        ) {
            Cover(card.cover, card.title, Modifier.fillMaxSize())
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)))),
            )
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.48f),
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, end = 6.dp, bottom = if (showBar) 8.dp else 6.dp),
            ) {
                Text(
                    text = badgeText,
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            if (showBar) {
                WatchProgress(
                    entry = progressEntry,
                    track = Color.White.copy(alpha = 0.3f),
                    fill = Orange,
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }
            if (managing) {
                LibraryRemoveBadge(
                    card, history, account,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag(removeTag),
                    onClick = onRemove,
                )
            }
        }
        Text(
            text = card.title,
            color = Ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

internal val LibraryEntry.completedCaption: String?
    get() = when {
        seriesCompleted -> "已看完"
        completed && episodeIndex in 1 until card.episodeCount -> "接着看第 ${episodeIndex + 1} 集"
        completed && episodeIndex > 0 -> "第 $episodeIndex 集已看完"
        else -> null
    }

private fun entryCaption(entry: LibraryEntry) = entry.completedCaption ?: when {
    entry.episodeIndex > 0 -> "第${entry.episodeIndex}集 · ${libraryPositionLabel(entry.positionMs)}"
    entry.card.episodeCount > 0 -> "${entry.card.episodeCount} 集"
    else -> "查看剧集"
}

/** One poster of the three-across library grid, shared by cloud lists and sub-pages. */
@Composable
internal fun LibraryPosterCell(
    entry: LibraryEntry,
    caption: String?,
    tag: String,
    modifier: Modifier,
    enabled: Boolean = true,
    showProgress: Boolean = false,
    onOpen: () -> Unit,
    badge: @Composable BoxScope.() -> Unit = {},
    footer: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier
            .clickable(enabled = enabled, role = Role.Button, onClick = onOpen)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio).clip(RoundedCornerShape(14.dp))) {
            Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
            if (showProgress) WatchProgress(entry, track = Color.White.copy(alpha = .3f), fill = Orange, modifier = Modifier.align(Alignment.BottomCenter))
            badge()
        }
        Text(entry.card.title, color = Ink, fontSize = 13.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption != null) Text(caption, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        footer()
    }
}

internal fun libraryPositionLabel(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

@Composable
internal fun LibraryRemoveBadge(
    card: DramaCard, history: Boolean, account: AccountState?, modifier: Modifier, onClick: () -> Unit,
) {
    val busy = !history && account?.favoriteBusyIds?.contains(card.id) == true
    val uncertain = !history && account?.favoriteUncertainIds?.contains(card.id) == true
    if (!busy && !uncertain) {
        RemoveBadge(if (history) "从本设备移除《${card.title}》的观看记录" else "取消收藏《${card.title}》", modifier, onClick)
        return
    }
    Box(modifier.size(48.dp).clickable(enabled = !busy, role = Role.Button, onClick = onClick).semantics {
        contentDescription = if (busy) "正在同步《${card.title}》的收藏状态" else "核对《${card.title}》的收藏状态"
    },
        contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(16.dp), color = Color.Black.copy(alpha = .72f)) {
            if (busy) CircularProgressIndicator(Modifier.padding(8.dp).size(16.dp), color = Color.White, strokeWidth = 2.dp)
            else Text("核对", color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp))
        }
    }
}

/** The unified history and local favorites pages share this three-column grid. */
@Composable
internal fun LocalLibraryList(
    entries: List<LibraryEntry>,
    history: Boolean,
    managing: Boolean,
    model: HongguoViewModel,
    modifier: Modifier,
    error: String? = null,
    account: AccountState? = null,
) {
    val kind = if (history) "history" else "favorites"
    val itemPrefix = if (history) "history" else "favorite"
    // 横屏一行 6 个，竖屏仍是 3 个。
    val columns = if (isWideLayout()) 6 else 3
    LazyColumn(
        modifier.testTag("${kind}_list"),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp).plusNavClearance(),
    ) {
        if (error != null) item { FailurePanel(error, model::reloadLibrary, "${kind}_storage_retry") }
        if (history && managing && entries.isNotEmpty()) item {
            Text("从本设备移除", color = Muted, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp))
        }
        if (entries.isEmpty() && error == null) item {
            EmptyPrompt(
                if (history) "还没有观看记录" else "还没有收藏的剧集",
                if (history) "开始播放后，这里会记住集数和进度。" else "在剧集详情或播放器中收藏，喜欢的故事就会留在这里。",
            )
        }
        itemsIndexed(entries.chunked(columns), key = { _, row -> row.first().card.id }) { rowIndex, row ->
            Row(Modifier.fillMaxWidth().animateItem().padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEachIndexed { column, entry ->
                    val index = rowIndex * columns + column
                    LibraryPosterCell(
                        entry = entry,
                        caption = entryCaption(entry),
                        tag = "${itemPrefix}_item_$index",
                        modifier = Modifier.weight(1f),
                        showProgress = history,
                        onOpen = { model.openLibrary(entry) },
                        badge = {
                            if (managing) LibraryRemoveBadge(
                                entry.card, history, account,
                                Modifier.align(Alignment.TopEnd).testTag("${itemPrefix}_remove_$index"),
                            ) {
                                if (history) model.removeHistory(entry.card.id) else model.removeFavorite(entry.card)
                            }
                        },
                    )
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}

@Composable
internal fun LocalClearDialog(history: Boolean, model: HongguoViewModel, onDismiss: () -> Unit) {
    val kind = if (history) "history" else "favorites"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (history) "清空观看历史？" else "清空全部收藏？") },
        text = { Text(if (history) "从本设备移除当前列表中的全部观看记录，账号云端记录仍会保留。" else "将移除当前列表中的全部收藏。") },
        confirmButton = {
            TextButton(
                onClick = {
                    onDismiss()
                    if (history) model.clearHistory() else model.clearFavorites()
                },
                modifier = Modifier.testTag("confirm_clear_$kind"),
            ) { Text("确认清空") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
