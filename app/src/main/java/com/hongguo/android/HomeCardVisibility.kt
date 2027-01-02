// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest

internal val LocalHomeRatings = staticCompositionLocalOf<Map<String, Double>> { emptyMap() }

/** Keep only saveable UI state for inactive channels, never a composition or its player.
 * A replacement first card starts a new list, while pagination leaves the position intact. */
@Composable
internal fun HomeChannelContent(
    state: HongguoUiState,
    owner: String? = state.historyOwnerId,
    content: @Composable () -> Unit,
) {
    key(owner) {
        val channels = rememberSaveableStateHolder()
        channels.SaveableStateProvider(state.homeFeed.name) {
            key(state.home.items.firstOrNull()?.id) { content() }
        }
    }
}

internal val HomeFeed.channelLabel: String
    get() = when (this) {
        HomeFeed.LIVE_ACTION -> "真人剧"
        HomeFeed.COMIC -> "漫剧"
        else -> "推荐"
    }

internal val HomeFeed.loadingLabel: String
    get() = "正在查找新${channelLabel}…"

internal fun HongguoUiState.canReportHomeCards(): Boolean =
    tab == AppTab.HOME && selectedCard == null && !playerOpen && !themeOnboardingPending &&
        home.items.isNotEmpty() &&
        (homeFeed == HomeFeed.GUESS || homeFeed == HomeFeed.LIVE_ACTION || homeFeed == HomeFeed.COMIC)

/** Lazy grids can retain precomposed or animating entries outside their viewport. */
internal fun MutableMap<String, Int>.addVisibleCard(key: Any, top: Int, height: Int, start: Int, end: Int) {
    if (key is String && height > 0 && end > start && top < end && top + height > start) put(key, top)
}

/** Ignore non-card keys (search, continue watching, headers) and retain feed order across panes. */
internal fun FeedState.visibleCardIds(positions: Map<String, Int>): List<String> =
    items.mapNotNull { it.id.takeIf(positions::containsKey) }

/** Keep positions in the snapshot so a scrolling pane with unchanged card IDs cannot count as stationary. */
@Composable
internal fun HomeCardVisibilityEffect(
    state: HongguoUiState,
    model: HongguoViewModel,
    visiblePositions: (bottomInset: Int) -> Map<String, Int>,
) {
    if (!state.canReportHomeCards() || !LocalPageActive.current || !LocalWindowInfo.current.isWindowFocused) return
    val feed = state.homeFeed
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val bottomInset = with(LocalDensity.current) { LocalNavClearance.current.roundToPx() }
    val positions by rememberUpdatedState(visiblePositions)
    LaunchedEffect(model, lifecycle, feed, bottomInset) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            snapshotFlow { positions(bottomInset) }.collectLatest { visible ->
                if (visible.isEmpty()) return@collectLatest
                // Let an incoming page finish sliding in. A new scroll or layout cancels this delay.
                delay(300)
                val current = model.state.value
                if (!current.canReportHomeCards() || current.homeFeed != feed ||
                    positions(bottomInset) != visible) return@collectLatest
                val ids = current.home.visibleCardIds(visible)
                if (ids.isNotEmpty()) {
                    model.onHomeCardsVisible(feed, ids)
                    // Immersive already receives the rating from the current preview.
                    if (current.themeStyle != AppThemeStyle.IMMERSIVE) model.loadHomeRatings(ids)
                }
            }
        }
    }
}
