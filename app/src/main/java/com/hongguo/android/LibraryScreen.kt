package com.hongguo.android

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.launch

@Composable
internal fun LibraryScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "library_screen")
}

/** 三套手机主题共用的收藏和观看历史页。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CinemaChaseScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String = "library_screen",
) {
    val activeTab = if (state.tab == AppTab.HISTORY) AppTab.HISTORY else AppTab.FAVORITES
    val history = activeTab == AppTab.HISTORY
    val kind = if (history) "history" else "favorites"
    val order = state.libraryTabOrder
    val activeEntries = if (history) state.history else state.chaseFavorites.map { it.entry }
    val canManage = activeEntries.isNotEmpty() || (!history && state.history.isNotEmpty())

    var managing by rememberSaveable(activeTab, state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(kind, state.historyOwnerId) { mutableStateOf(false) }
    var showTabOrderSheet by rememberSaveable { mutableStateOf(false) }
    val account by accountModel.state.collectAsStateWithLifecycle()
    val owner = accountModel.ownerKey
    var accountAction by rememberSaveable(activeTab) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(canManage) { if (!canManage) managing = false }
    LaunchedEffect(owner) {
        if (owner != null && accountAction?.first != owner) accountAction = null
    }
    LaunchedEffect(history, owner) {
        if (!history) model.backfillPlaceholderFavoritesIfNeeded()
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
                animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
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

    val rawPagerPosition by remember(pagerState) {
        derivedStateOf {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, 1f)
        }
    }
    val pagerPosition = if (appliedOrder != order) order.indexOf(activeTab).toFloat() else rawPagerPosition

    val historyById = remember(state.history) { state.history.associateBy { it.card.id } }
    val wide = isWideLayout()
    val columns = if (wide) 6 else 3
    val tabs = rememberTabIndicator()
    val favoritesListState = rememberLazyListState()
    val historyListState = rememberLazyListState()

    Column(Modifier.fillMaxSize().testTag(rootTag)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = if (wide) 0.dp else 8.dp, bottom = if (wide) 4.dp else 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            Row(
                modifier = Modifier
                    .pagerSlidingIndicator(
                        state = tabs,
                        keys = order.tabs,
                        position = {
                            if (latestAppliedOrder != latestOrder) {
                                latestOrder.indexOf(latestActiveTab).toFloat()
                            } else {
                                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                    .coerceIn(0f, (latestOrder.tabs.lastIndex).coerceAtLeast(0).toFloat())
                            }
                        },
                        color = Orange,
                        width = 20.dp,
                        height = 3.dp,
                    ),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                order.tabs.forEachIndexed { index, tab ->
                    val isFavorites = tab == AppTab.FAVORITES
                    val selected = activeTab == tab
                    val fraction = (1f - abs(pagerPosition - index)).coerceIn(0f, 1f)
                    val labelColor = lerp(Muted, Ink, fraction)
                    val labelSize = (16f + (24f - 16f) * fraction).sp
                    Text(
                        text = if (isFavorites) "收藏" else "历史",
                        color = labelColor,
                        fontSize = labelSize,
                        fontWeight = if (fraction >= 0.5f) FontWeight.Black else FontWeight.Medium,
                        modifier = Modifier
                            .tabAnchor(tabs, tab)
                            .quietSelectable(selected) {
                                if (activeTab != tab) {
                                    model.selectTab(tab)
                                } else if (pagerState.currentPage != index || pagerState.currentPageOffsetFraction != 0f) {
                                    scope.launch {
                                        pagerState.animateScrollToPage(
                                            page = index,
                                            animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow),
                                        )
                                    }
                                }
                            }
                            .heightIn(min = 44.dp)
                            .padding(bottom = 8.dp)
                            .wrapContentHeight(Alignment.Bottom)
                            .testTag(if (isFavorites) "library_favorites" else "library_history"),
                    )
                }
            }
            Spacer(Modifier.weight(1f))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 2.dp),
            ) {
                if (!managing) {
                    TextButton(
                        onClick = { showTabOrderSheet = true },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        modifier = Modifier
                            .semantics { contentDescription = "调整标签顺序" }
                            .testTag("library_tab_order"),
                    ) {
                        Icon(AppIcons.SwapHoriz, contentDescription = null, tint = Muted, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("顺序", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (managing && history && activeEntries.isNotEmpty()) {
                    TextButton(
                        onClick = { confirmClear = true },
                        modifier = Modifier.testTag("clear_$kind"),
                    ) {
                        Text("清空", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                if (canManage) {
                    TextButton(
                        onClick = { managing = !managing },
                        modifier = Modifier.testTag("library_manage"),
                    ) {
                        Text(
                            text = if (managing) "完成" else "管理",
                            color = if (managing) AccentInk else Muted,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            }
        }

        HorizontalPager(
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
            CinemaChasePage(
                state = state,
                model = model,
                account = account,
                accountModel = accountModel,
                owner = owner,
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

@Composable
private fun CinemaChasePage(
    state: HongguoUiState,
    model: HongguoViewModel,
    account: AccountState,
    accountModel: AccountViewModel,
    owner: String?,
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
    val activeEntries = if (history) state.history else state.chaseFavorites.map { it.entry }
    val error = state.libraryError ?: if (history) state.historyError else state.chaseFavoritesError

    Column(Modifier.fillMaxSize()) {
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

            // Wide Theater Resume Carousel on the 追剧 tab
            if (!history && state.history.isNotEmpty()) {
                item(key = "resume_carousel") {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.history.take(8), key = { "resume_${it.card.id}" }) { entry ->
                            TheaterResumeCard(
                                entry = entry,
                                managing = managing,
                                onOpen = { model.openLibrary(entry) },
                                onRemove = { model.removeHistory(entry.card.id) },
                            )
                        }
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
                        text = if (history) "全部看过（${activeEntries.size}）" else "全部收藏（${activeEntries.size}）",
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
                    if (!history && account.busy && state.historyOwnerId != null) {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            AccountNotice("正在同步收藏…", tag = "chase_favorites_loading")
                        }
                    } else if (!history && state.history.isNotEmpty()) {
                        // Compact refined card when user already has continue-watching items above
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = CardSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .border(1.dp, Line, RoundedCornerShape(18.dp)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(SoftOrange),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(AppIcons.Star, null, Modifier.size(20.dp), tint = AccentInk)
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text("还没有收藏的剧集", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                    Text("在短剧详情页点星标收藏，喜欢的故事会留在海报墙中。", color = Muted, fontSize = 12.sp, lineHeight = 18.sp)
                                }
                            }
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

            // Three posters per row in portrait, six in landscape.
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
                        val favorite = if (history) null else state.chaseFavorites[index]
                        val progressEntry = if (history) entry else historyById[entry.card.id] ?: entry
                        CinemaPosterTile(
                            entry = entry,
                            progressEntry = progressEntry,
                            isHistory = history,
                            managing = managing,
                            favorite = favorite,
                            itemTag = "${itemPrefix}_item_$index",
                            removeTag = "${itemPrefix}_remove_$index",
                            modifier = Modifier.weight(1f),
                            onOpen = { model.openLibrary(entry) },
                            onRemove = {
                                if (favorite == null) {
                                    model.removeHistory(entry.card.id)
                                } else {
                                    if (favorite.inAccount && owner != null) {
                                        accountModel.consumeMessage()
                                        onAccountAction(owner to entry.card.id)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryTabOrderSheet(
    current: LibraryTabOrder,
    onDismiss: () -> Unit,
    onSelect: (LibraryTabOrder) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = CardSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "调整标签顺序",
                    color = Ink,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "设置顶部「收藏」与「历史」的排列顺序，排在首位的标签将作为进入片单时的默认页面。",
                    color = Muted,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                )
            }

            LibraryTabOrder.entries.forEach { option ->
                LibraryTabOrderOption(
                    order = option,
                    selected = current == option,
                    onClick = { onSelect(option) },
                )
            }
        }
    }
}

@Composable
private fun LibraryTabOrderOption(
    order: LibraryTabOrder,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val favoritesFirst = order == LibraryTabOrder.FAVORITES_FIRST
    val firstLabel = if (favoritesFirst) "收藏" else "历史"
    val secondLabel = if (favoritesFirst) "历史" else "收藏"
    val subtitle = if (favoritesFirst) "默认展示「收藏」，左滑切换到历史" else "默认展示「历史」，左滑切换到收藏"
    val tag = "library_order_${order.key}"
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (selected) SoftOrange else Canvas,
        border = BorderStroke(1.dp, if (selected) AccentBorder else Line),
        modifier = Modifier
            .fillMaxWidth()
            .semantics { this.selected = selected }
            .testTag(tag),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LibraryOrderStepPill(index = 1, label = firstLabel, primary = true)
                    Icon(AppIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(14.dp))
                    LibraryOrderStepPill(index = 2, label = secondLabel, primary = false)
                }
                Text(
                    text = subtitle,
                    color = if (selected) AccentInk else Muted,
                    fontSize = 12.sp,
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(Orange),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.Check, contentDescription = "已选择", tint = OnOrange, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun LibraryOrderStepPill(index: Int, label: String, primary: Boolean) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = if (primary) Orange.copy(alpha = 0.14f) else CardSurface,
        border = if (primary) null else BorderStroke(1.dp, Line),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = index.toString(),
                color = if (primary) AccentInk else Muted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                color = if (primary) Ink else Muted,
                fontSize = 13.sp,
                fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun TheaterResumeCard(
    entry: LibraryEntry,
    managing: Boolean,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val ep = entry.episodeIndex.coerceAtLeast(1)
    val pct = if (entry.card.episodeCount > 0) {
        ((ep.toFloat() / entry.card.episodeCount).coerceIn(0.01f, 1f) * 100).toInt()
    } else null
    val shape = RoundedCornerShape(20.dp)

    Row(
        modifier = Modifier
            .width(264.dp)
            .clip(shape)
            .background(Color(0xFF2B1814))
            .border(1.dp, Color.White.copy(alpha = 0.12f), shape)
            .testTag("chase_resume_${entry.card.id}")
            .clickable(role = Role.Button, onClick = onOpen)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Cover(entry.card.cover, entry.card.title, Modifier.width(80.dp).aspectRatio(DramaPosterRatio))
        Column(
            modifier = Modifier.weight(1f).heightIn(min = 112.dp).padding(vertical = 4.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.18f),
                ) {
                    Text(
                        text = entry.completedCaption ?: "接着看 · 第 $ep 集",
                        color = Color.White,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                    )
                }
                if (managing) {
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color.Black.copy(alpha = 0.62f))
                            .clickable(role = Role.Button, onClick = onRemove)
                            .semantics { contentDescription = "从本设备移除《${entry.card.title}》的观看记录" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.Close, null, Modifier.size(15.dp), tint = Color.White)
                    }
                } else if (pct != null) {
                    Text(
                        text = "$pct%",
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = entry.card.title,
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(Orange),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(AppIcons.PlayFilled, null, Modifier.size(18.dp), tint = OnOrange)
                    }
                }
                WatchProgress(
                    entry = entry,
                    track = Color.White.copy(alpha = 0.28f),
                    fill = Color.White,
                )
            }
        }
    }
}

@Composable
private fun CinemaPosterTile(
    entry: LibraryEntry,
    progressEntry: LibraryEntry,
    isHistory: Boolean,
    managing: Boolean,
    favorite: ChaseFavorite?,
    itemTag: String,
    removeTag: String,
    modifier: Modifier,
    onOpen: () -> Unit,
    onRemove: () -> Unit,
) {
    val badgeText = progressEntry.completedCaption ?: when {
        progressEntry.episodeIndex > 0 && entry.card.episodeCount > 0 ->
            "看至 ${progressEntry.episodeIndex}/${entry.card.episodeCount} 集"
        progressEntry.episodeIndex > 0 ->
            "第 ${progressEntry.episodeIndex} 集 · ${libraryPositionLabel(progressEntry.positionMs)}"
        entry.card.episodeCount > 0 ->
            "全 ${entry.card.episodeCount} 集"
        else -> "查看剧集"
    }
    val showBar = isHistory || progressEntry.episodeIndex > 0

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
            Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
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
                RemoveBadge(
                    description = if (isHistory) "从本设备移除《${entry.card.title}》的观看记录" else "取消收藏《${entry.card.title}》",
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .testTag(removeTag),
                    onClick = onRemove,
                )
            }
        }
        Text(
            text = entry.card.title,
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

/** The unified history and local favorites pages share this three-column grid. */
@Composable
internal fun LocalLibraryList(
    entries: List<LibraryEntry>,
    history: Boolean,
    managing: Boolean,
    model: HongguoViewModel,
    modifier: Modifier,
    error: String? = null,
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
                            if (managing) RemoveBadge(
                                if (history) "从本设备移除《${entry.card.title}》的观看记录" else "取消收藏${entry.card.title}",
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
