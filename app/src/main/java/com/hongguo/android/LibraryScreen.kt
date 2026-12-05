package com.hongguo.android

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.layout.DialogButtonBar
import io.github.suqi8.coui.kmp.layout.DialogButtonBarAction
import io.github.suqi8.coui.kmp.layout.DialogDefaults
import io.github.suqi8.coui.kmp.overlay.OverlayDialog
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import java.util.Locale

@Composable
internal fun LibraryScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "library_screen")
}

/**
 * 收藏和观看历史页。
 * [CouiPageScaffold] + SettingsHome 可折叠大标题，收藏 / 历史是 COUI [TabRow]，
 * 继续观看与海报墙是分组卡片。
 */
@Composable
internal fun CinemaChaseScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String = "library_screen",
) {
    val history = state.tab == AppTab.HISTORY
    val kind = if (history) "history" else "favorites"
    val activeEntries = if (history) state.history else state.chaseFavorites.map { it.entry }
    val canManage = activeEntries.isNotEmpty() || (!history && state.history.isNotEmpty())
    val canClear = if (history) activeEntries.isNotEmpty() else state.historyOwnerId == null && state.favorites.isNotEmpty()

    var managing by rememberSaveable(state.tab, state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(kind, state.historyOwnerId) { mutableStateOf(false) }
    val account by accountModel.state.collectAsStateWithLifecycle()
    val owner = accountModel.ownerKey
    var accountAction by rememberSaveable(state.tab) { mutableStateOf<Pair<String, String>?>(null) }
    LaunchedEffect(canManage) { if (!canManage) managing = false }
    LaunchedEffect(owner) {
        if (owner != null && accountAction?.first != owner) accountAction = null
    }

    val historyById = remember(state.history) { state.history.associateBy { it.card.id } }
    val wide = isWideLayout()
    val columns = if (wide) 6 else 3

    CouiPageScaffold(
        title = "片单",
        modifier = Modifier.fillMaxSize().testTag(rootTag),
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        actions = {
            if (canManage) {
                if (managing && canClear) {
                    TextButton("清空", onClick = { confirmClear = true }, modifier = Modifier.testTag("clear_$kind"))
                }
                TextButton(if (managing) "完成" else "管理", onClick = { managing = !managing },
                    modifier = Modifier.testTag("library_manage"))
            }
        },
    ) { scope ->
        Column(Modifier.fillMaxSize().padding(scope.contentPadding)) {
            TabRow(
                tabs = listOf("收藏", "历史"),
                selectedTabIndex = if (history) 1 else 0,
                onTabSelected = { model.selectTab(if (it == 0) AppTab.FAVORITES else AppTab.HISTORY) },
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(top = if (wide) 0.dp else 8.dp, bottom = if (wide) 4.dp else 6.dp)
                    .testTag("library_tabs"),
            )

            val itemPrefix = if (history) "history" else "favorite"
            val error = state.libraryError ?: if (history) state.historyError else state.chaseFavoritesError
            accountAction?.takeIf { owner == null || it.first == owner }?.let { (_, id) ->
                val busy = id in account.favoriteBusyIds
                val uncertain = id in account.favoriteUncertainIds
                val message = when {
                    busy -> "正在同步收藏…"
                    uncertain -> account.message ?: "本次收藏变更尚未确认。"
                    else -> account.message
                }
                if (message != null) Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                    AccountNotice(message, when {
                        busy -> null
                        uncertain -> "核对状态"
                        else -> "知道了"
                    }, onAction = {
                        if (uncertain) {
                            if (owner != null && owner == accountModel.ownerKey) accountModel.resolveFavorite(id)
                        } else {
                            accountAction = null
                            accountModel.consumeMessage()
                        }
                    }, enabled = !busy && (!uncertain || owner != null), tag = "chase_favorite_feedback")
                }
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .overScrollVertical()
                    .scrollEndHaptic()
                    .testTag("${kind}_list"),
                contentPadding = PaddingValues(top = 6.dp, bottom = 28.dp).plusNavClearance(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                flingBehavior = rememberCOUIFlingBehavior(),
            ) {
                if (error != null) {
                    item(key = "storage_error") {
                        Box(Modifier.padding(horizontal = 16.dp)) {
                            FailurePanel(error, model::reloadLibrary, "${kind}_storage_retry")
                        }
                    }
                }

                // Continue-watching carousel on the favorites tab
                if (!history && state.history.isNotEmpty()) {
                    item(key = "resume_header") {
                        PreferenceCategory(title = "继续观看")
                    }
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
                    PreferenceCategory(
                        title = if (history) "全部看过（${activeEntries.size}）" else "全部收藏（${activeEntries.size}）",
                        endWidget = {
                            if (managing && history) {
                                Text("从本设备移除", color = COUITheme.colorScheme.primaryText,
                                    style = COUITheme.textStyles.tag)
                            }
                        },
                    )
                }

                if (activeEntries.isEmpty() && error == null) {
                    item(key = "empty") {
                        if (!history && account.busy && state.historyOwnerId != null) {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                AccountNotice("正在同步收藏…", tag = "chase_favorites_loading")
                            }
                        } else if (!history && state.history.isNotEmpty()) {
                            // Compact refined card when user already has continue-watching items above
                            Card(
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                                cornerRadius = 18.dp,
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
                                            .background(COUITheme.colorScheme.containerRed),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(COUIIcons.Favorites, null, Modifier.size(20.dp), tint = COUITheme.colorScheme.primary)
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text("还没有收藏的剧集", color = COUITheme.colorScheme.labelPrimary,
                                            style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.SemiBold)
                                        Text("在短剧详情页点星标收藏，喜欢的故事会留在海报墙中。",
                                            color = COUITheme.colorScheme.labelSecondary,
                                            style = COUITheme.textStyles.bodyXS)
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
                                            accountAction = owner to entry.card.id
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

        if (confirmClear && canClear) LocalClearDialog(history, model) { confirmClear = false }
    }
}

/**
 * 影院风继续观看卡：深色底板是刻意保留的品牌深色（亮 / 暗主题下都保持深色，
 * 才能衬出海报上的白字），不是主题色——因此底色 hex 0xFF2B1814 保留；
 * 卡内的白字 / 白色半透明遮罩、黑色半透明遮罩同样是海报上的可读性遮罩，
 * 不是 UI 主题色，保留 Color.White / Color.Black 的 alpha 用法。
 */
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
            // 深色卡片上的白色细边（alpha 白，非主题色）：勾出卡片边缘。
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
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 9.dp, vertical = 3.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = entry.completedCaption ?: "接着看 · 第 $ep 集",
                        color = Color.White,
                        style = COUITheme.textStyles.tag,
                        fontWeight = FontWeight.SemiBold,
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
                        Icon(COUIIcons.Close, null, Modifier.size(15.dp), tint = Color.White)
                    }
                } else if (pct != null) {
                    Text(
                        text = "$pct%",
                        color = Color.White.copy(alpha = 0.82f),
                        style = COUITheme.textStyles.tag,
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
                        style = COUITheme.textStyles.bodyL,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(COUITheme.colorScheme.primary),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(COUIIcons.Play, null, Modifier.size(18.dp), tint = COUITheme.colorScheme.onPrimary)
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
                .background(COUITheme.colorScheme.container4),
        ) {
            Cover(entry.card.cover, entry.card.title, Modifier.fillMaxSize())
            // 海报底部渐变遮罩：保证白字在任何海报上都可读，是图片上的遮罩不是 UI 主题色，保留黑色 alpha。
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(48.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)))),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 6.dp, end = 6.dp, bottom = if (showBar) 8.dp else 6.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.Black.copy(alpha = 0.48f))
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = badgeText,
                    color = Color.White.copy(alpha = 0.94f),
                    style = COUITheme.textStyles.tag,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (showBar) {
                WatchProgress(
                    entry = progressEntry,
                    track = Color.White.copy(alpha = 0.3f),
                    fill = COUITheme.colorScheme.primary,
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
            color = COUITheme.colorScheme.labelPrimary,
            style = COUITheme.textStyles.bodyS,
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
            // 海报底部进度条：轨道是海报上的白色半透明，填充用 COUI primary。
            if (showProgress) WatchProgress(entry, track = Color.White.copy(alpha = .3f),
                fill = COUITheme.colorScheme.primary, modifier = Modifier.align(Alignment.BottomCenter))
            badge()
        }
        Text(entry.card.title, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyS,
            fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (caption != null) Text(caption, color = COUITheme.colorScheme.labelSecondary,
            style = COUITheme.textStyles.bodyXS, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
            Text("从本设备移除", color = COUITheme.colorScheme.labelSecondary,
                style = COUITheme.textStyles.bodyXS, modifier = Modifier.padding(bottom = 8.dp))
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
    val blur = panelBlur(MaterialBlurDefaults::dialog)
    OverlayDialog(
        show = true,
        title = if (history) "清空观看历史？" else "清空全部收藏？",
        summary = if (history) "从本设备移除当前列表中的全部观看记录，账号云端记录仍会保留。" else "将移除当前列表中的全部收藏。",
        backgroundModifier = blur?.backgroundModifier ?: Modifier,
        backgroundColor = blur?.backgroundColor ?: DialogDefaults.backgroundColor(),
        materialStroke = blur != null,
        onDismissRequest = onDismiss,
    ) {
        DialogButtonBar(
            negative = DialogButtonBarAction("取消", onClick = onDismiss),
            positive = DialogButtonBarAction("确认清空", recommended = true) {
                onDismiss()
                if (history) model.clearHistory() else model.clearFavorites()
            },
            // DialogButtonBar 没有单按钮 testTag，确认按钮的 tag 落在按钮栏上。
            modifier = Modifier.testTag("confirm_clear_$kind"),
        )
    }
}
