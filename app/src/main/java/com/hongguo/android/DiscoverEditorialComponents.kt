// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

internal val DiscoverGenres = listOf(
    "short_play" to "短剧",
    "comic_series" to "漫剧",
    "ai_series" to "AI 剧",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DiscoverScreen(state: HongguoUiState, model: HongguoViewModel, layout: AppThemeStyle) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val genre = state.browseDraft.genre
    val index = DiscoverGenres.indexOfFirst { it.first == genre }.coerceAtLeast(0)
    val direction = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 1f else -1f
    var drag by remember { mutableFloatStateOf(0f) }
    val position = animateFloatAsState(
        targetValue = (index + drag).coerceIn(0f, DiscoverGenres.lastIndex.toFloat()),
        animationSpec = if (drag == 0f) ChannelScrollSpec else snap(),
        visibilityThreshold = 0.001f,
        label = "discover_genre",
    )
    val header: @Composable (Boolean) -> Unit = { stacked ->
        DiscoverSharedHeader(state, model, layout, index, { position.value }, stacked) { showFilters = true }
    }
    Box(
        Modifier.fillMaxSize().channelSwipe(
            enabled = state.tab == AppTab.CATEGORY && state.selectedCard == null && !showFilters,
            onDrag = { drag = it * direction },
            onSwitch = { dx ->
                val next = index + if (dx * direction > 0f) 1 else -1
                DiscoverGenres.getOrNull(next)?.let { model.changeGenre(it.first) }
            },
        ),
    ) {
        // Switching genres starts a fresh list. Opening details and returning keeps the scroll position.
        key(genre) {
            when (layout) {
                AppThemeStyle.IMMERSIVE -> ImmersiveTheater(state, model, header)
                AppThemeStyle.CARDS -> CardsDiscover(state, model, header)
                AppThemeStyle.WARM -> CategoryScreen(state, model, header)
            }
        }
    }
    if (showFilters) {
        ModalBottomSheet(
            onDismissRequest = { model.discardBrowseDraft(); showFilters = false },
            containerColor = CardSurface,
        ) {
            FilterSheetContent(state, model) { showFilters = false }
        }
    }
}

/** Gold / silver / bronze medal tones for top-3 rank badges, tuned for light and dark palettes. */
@Composable
internal fun editorialRankMedalColor(rank: Int): Color {
    val dark = LocalHongguoPalette.current.isDark
    return when (rank) {
        1 -> if (dark) Color(0xFFF5B841) else Color(0xFFD98A1A)
        2 -> if (dark) Color(0xFFCBD5E1) else Color(0xFF7B8794)
        3 -> if (dark) Color(0xFFE09266) else Color(0xFFB4653E)
        else -> Muted
    }
}

/**
 * Shared Scheme-A editorial header used across all three Discover themes (Warm / Immersive / Cards):
 * 1) Genre channels + compact search entry
 * 2) Dual visual entry cards for 新剧上新日历 and 热门榜单
 * 3) Quick single-row tag chips + filter sheet button
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DiscoverSharedHeader(
    state: HongguoUiState,
    model: HongguoViewModel,
    layout: AppThemeStyle,
    genreIndex: Int,
    genrePosition: () -> Float,
    stacked: Boolean,
    onOpenFilters: () -> Unit,
) {
    val palette = LocalHongguoPalette.current
    val (entryPrefix, genreTagPrefix, filterTag) = when (layout) {
        AppThemeStyle.WARM -> Triple("category_", "genre_", "toggle_filters")
        AppThemeStyle.IMMERSIVE -> Triple("theater_", "theater_genre_", "theater_filters")
        AppThemeStyle.CARDS -> Triple("cards_discover_", "cards_genre_", "cards_filters")
    }
    val appliedCount = state.browseApplied.options.values.count { it.isNotBlank() }
    val quickGroup = state.filterGroups.firstOrNull { it.key == "theme" }
        ?: state.filterGroups.firstOrNull { it.key == "sort" }
        ?: state.filterGroups.firstOrNull()
    val quickSelected = quickGroup?.let { state.browseApplied.options[it.key].orEmpty() }.orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // Row 1: Genre channels and search
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ChannelTabs(
                channels = DiscoverGenres,
                selectedIndex = genreIndex,
                position = genrePosition,
                label = { it.second },
                tag = { genreTagPrefix + it.first },
                modifier = Modifier.weight(1f),
                onSelect = { model.changeGenre(it.first) },
            )
            Surface(
                onClick = { model.selectTab(AppTab.SEARCH) },
                shape = CircleShape,
                color = Cream,
                modifier = Modifier.heightIn(min = 38.dp).testTag(entryPrefix + "search"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(AppIcons.Search, contentDescription = "搜索", tint = Muted, modifier = Modifier.size(16.dp))
                    Text("搜索", color = Muted, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                }
            }
        }

        // Row 2: Dual visual entry cards (New Drama Calendar + Hot Rank)
        val calGradient = if (palette.isDark) {
            listOf(Color(0xFF33211B), Color(0xFF45271E))
        } else {
            listOf(Color(0xFFFFF1E8), Color(0xFFFFE0CE))
        }
        val calTint = if (palette.isDark) Color(0xFFFF9B7A) else Color(0xFFA8381E)
        val rankGradient = if (palette.isDark) {
            listOf(Color(0xFF322719), Color(0xFF44331C))
        } else {
            listOf(Color(0xFFFFF6E6), Color(0xFFFDE5C0))
        }
        val rankTint = if (palette.isDark) Color(0xFFF6B94E) else Color(0xFF9C5B12)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            DiscoverQuickEntryCard(
                title = "上新日历",
                subtitle = "今日新剧 · 预约排期",
                icon = AppIcons.CalendarMonth,
                gradient = calGradient,
                tint = calTint,
                tag = entryPrefix + "calendar",
                onClick = model::openNewDramaCalendar,
            )
            DiscoverQuickEntryCard(
                title = "热门榜单",
                subtitle = "热播 · 漫剧 · 演员榜",
                icon = AppIcons.Leaderboard,
                gradient = rankGradient,
                tint = rankTint,
                tag = entryPrefix + "rank",
                onClick = model::openRank,
            )
        }

        // Row 3: Quick theme/sort pills + Filter drawer trigger
        val filterButton: @Composable () -> Unit = {
            Surface(
                onClick = onOpenFilters,
                shape = CircleShape,
                color = if (appliedCount > 0) Orange else Cream,
                modifier = Modifier.heightIn(min = 34.dp).testTag(filterTag),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        AppIcons.Tune,
                        contentDescription = null,
                        tint = if (appliedCount > 0) OnOrange else Ink,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (appliedCount > 0) "筛选 · $appliedCount" else "筛选",
                        color = if (appliedCount > 0) OnOrange else Ink,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                }
            }
        }

        val quickChips: @Composable () -> Unit = {
            if (quickGroup != null) {
                EditorialTagChip(
                    label = "全部",
                    selected = quickSelected.isBlank(),
                    tag = "discover_quick_${quickGroup.key}_all",
                ) {
                    model.selectFilter(quickGroup.key, "")
                    model.applyBrowse()
                }
                quickGroup.options.filter { it.id.isNotBlank() }.take(12).forEach { option ->
                    val on = quickSelected == option.id
                    EditorialTagChip(
                        label = option.label,
                        selected = on,
                        tag = "discover_quick_${quickGroup.key}_${option.id}",
                    ) {
                        model.selectFilter(quickGroup.key, if (on) "" else option.id)
                        model.applyBrowse()
                    }
                }
            }
        }

        if (stacked) {
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                filterButton()
                quickChips()
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    quickChips()
                }
                filterButton()
            }
        }
    }
}

@Composable
private fun RowScope.DiscoverQuickEntryCard(
    title: String,
    subtitle: String,
    icon: ImageVector,
    gradient: List<Color>,
    tint: Color,
    tag: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Brush.linearGradient(gradient))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(16.dp))
                    Text(
                        text = title,
                        color = tint,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    text = subtitle,
                    color = tint.copy(alpha = 0.78f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                AppIcons.ChevronRight,
                contentDescription = null,
                tint = tint.copy(alpha = 0.72f),
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

@Composable
internal fun EditorialTagChip(
    label: String,
    selected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = CircleShape,
        color = if (selected) SoftOrange else CardSurface,
        border = BorderStroke(1.dp, if (selected) AccentBorder else Line),
        modifier = Modifier
            .heightIn(min = 34.dp)
            .semantics { this.selected = selected }
            .testTag(tag),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (selected) AccentText else Muted,
                fontSize = 12.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                maxLines = 1,
            )
        }
    }
}

/**
 * Editorial poster tile: rounded cover with soft bottom scrim, crisp episode pill, optional top-left badge,
 * and clean title typography below.
 */
@Composable
internal fun EditorialPosterTile(
    card: DramaCard,
    tag: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    topBadge: String? = null,
    topBadgeColor: Color = Orange,
    bottomCaption: String? = null,
    maxTitleLines: Int = 2,
    onClick: () -> Unit,
) {
    val caption = bottomCaption ?: if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else null
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .testTag(tag),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(DramaPosterRatio)
                .clip(RoundedCornerShape(cornerRadius))
                .background(Cream),
        ) {
            Cover(card.cover, card.title, Modifier.fillMaxSize())
            // Soft bottom gradient for legible overlay badges
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Color.Black.copy(alpha = 0.68f)),
                        ),
                    ),
            )
            if (!topBadge.isNullOrBlank()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(topBadgeColor)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = topBadge,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                    )
                }
            }
            if (!caption.isNullOrBlank()) {
                Text(
                    text = caption,
                    color = Color.White.copy(alpha = 0.94f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(horizontal = 7.dp, vertical = 6.dp),
                )
            }
        }
        Text(
            text = card.title,
            color = Ink,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = maxTitleLines,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// These three headers share a softer dark treatment without changing the account page.
internal val HongguoPalette.heroInk get() = if (isDark) ink else Color.White
internal val HongguoPalette.heroControl get() = Color.White.copy(alpha = if (isDark) 0.08f else 0.16f)
internal val HongguoPalette.heroSelection get() = if (isDark) accentText.copy(alpha = 0.16f) else Color.White
internal val HongguoPalette.heroSelectionInk get() = if (isDark) accentText else Color(0xFFA8321B)
internal val HongguoPalette.heroSelectionBorder get() = if (isDark) accentText.copy(alpha = 0.42f) else null

internal fun Modifier.editorialHeroBackground(palette: HongguoPalette, compact: Boolean = false) = drawWithCache {
    val gradient = Brush.linearGradient(
        if (palette.isDark) listOf(palette.softAccent, palette.canvas)
        else listOf(palette.accountHeroStart, palette.accountHeroEnd),
    )
    val glow = if (palette.isDark) palette.accentText.copy(alpha = 0.10f) else palette.accountHeroGlow
    val center = when {
        palette.isDark -> Offset(size.width, 0f)
        compact -> Offset(size.width * 0.86f, size.height * 0.14f)
        else -> Offset(size.width * 0.85f, size.height * 0.12f)
    }
    val radius = when {
        palette.isDark -> if (compact) 200.dp.toPx() else 220.dp.toPx()
        compact -> size.width * 0.60f
        else -> size.width * 0.65f
    }
    val highlight = Brush.radialGradient(listOf(glow, Color.Transparent), center, radius)
    onDrawBehind {
        drawRect(gradient)
        drawRect(highlight)
    }
}

@Composable
internal fun EditorialBackButton(tag: String, onBack: () -> Unit, size: Dp = 36.dp) {
    val palette = LocalHongguoPalette.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(palette.heroControl)
            .clickable(role = Role.Button, onClick = onBack)
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.ArrowBack, contentDescription = "返回", tint = palette.heroInk, modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun EditorialHeroHeader(
    onBack: () -> Unit,
    backTag: String,
    centerContent: @Composable RowScope.() -> Unit,
    trailingAction: (@Composable () -> Unit)? = null,
    bottomContent: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .editorialHeroBackground(LocalHongguoPalette.current)
            .statusBarsPadding()
            .padding(top = 8.dp, bottom = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            EditorialBackButton(backTag, onBack)
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                content = centerContent,
            )
            if (trailingAction != null) {
                trailingAction()
            } else {
                Spacer(Modifier.size(36.dp))
            }
        }
        bottomContent()
    }
}
