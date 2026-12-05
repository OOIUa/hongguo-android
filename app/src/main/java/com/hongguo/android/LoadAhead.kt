package com.hongguo.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp

/** How many grid items may remain below the viewport before the next page is requested. */
internal const val LoadAheadItems = 12

/** A failed page waits for the retry button, so a dead network cannot turn scrolling into a request loop. */
internal fun shouldLoadAhead(feed: FeedState, remaining: Int): Boolean =
    feed.items.isNotEmpty() && feed.hasMore && !feed.loading && !feed.loadingMore && feed.error == null &&
        remaining <= LoadAheadItems

/**
 * Requests the next page as the visible position nears the end, so it is already in the list when the user gets
 * there. Re-evaluated after each page, which also keeps loading while a short page still leaves the end in reach.
 */
@Composable
internal fun LoadAheadEffect(
    feed: FeedState, lastVisibleIndex: () -> Int, totalItems: () -> Int, enabled: Boolean = true, onLoad: () -> Unit,
) {
    val currentFeed by rememberUpdatedState(feed)
    val currentEnabled by rememberUpdatedState(enabled && LocalPageActive.current)
    val currentLastVisible by rememberUpdatedState(lastVisibleIndex)
    val currentTotalItems by rememberUpdatedState(totalItems)
    val currentLoad by rememberUpdatedState(onLoad)
    LaunchedEffect(Unit) {
        snapshotFlow {
            if (!currentEnabled) return@snapshotFlow false
            val last = currentLastVisible()
            last >= 0 && shouldLoadAhead(currentFeed, currentTotalItems() - 1 - last)
        }
            .collect { if (it) currentLoad() }
    }
}

/** Shown under the list while more pages exist; only visible when scrolling outruns the request. */
@Composable
internal fun LoadAheadFooter(tag: String) {
    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(strokeWidth = 2.dp, size = 18.dp)
    }
}
