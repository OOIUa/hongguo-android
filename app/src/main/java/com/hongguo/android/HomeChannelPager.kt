// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessTab
import java.io.File

/** 真人剧和漫剧与猜你喜欢共用单列推荐协议，只切换服务端频道类型。 */
internal class HomeChannelPager(
    directory: File,
    private val fetchFeed: suspend (String?, GuessCursor) -> GuessBatch,
) {
    // Keep each channel's recent IDs and recommendation session independent.
    private val histories = mapOf(
        HomeFeed.LIVE_ACTION to RecommendationHistory(directory.resolve("live-action")),
        HomeFeed.COMIC to RecommendationHistory(directory.resolve("comic")),
    )

    private val streams = mutableMapOf<HomeFeed, GuessFeedPager>()

    fun clear() = streams.clear()

    fun supports(feed: HomeFeed) = feed in histories
    fun activeSingleColumn(feed: HomeFeed) = feed in streams

    fun onVisible(feed: HomeFeed, ids: List<String>) {
        streams[feed]?.onVisible(ids)
    }

    suspend fun page(
        feed: HomeFeed,
        historyKey: String,
        previous: FeedState,
        owner: String? = null,
        retryEmpty: Boolean = false,
        isCurrentOwner: () -> Boolean,
    ): DramaPage {
        val history = histories.getValue(feed)
        val last = streams[feed]?.takeIf { it.owner == owner }
        val pager = if (last == null || (previous.items.isEmpty() && !(retryEmpty && last.canRetryEmptyPage))) {
            GuessFeedPager(
                owner = owner, fetch = fetchFeed, previous = last,
                history = history, historyKey = historyKey, pullRefresh = last != null,
                // There is no catalogue fallback. Recycle the oldest first-page candidates only
                // after seeking fresh works for a full batch window, never while appending.
                fallbackOldestOnEmpty = true,
                tab = if (feed == HomeFeed.LIVE_ACTION) GuessTab.LIVE_ACTION else GuessTab.COMIC,
                isCurrentOwner = isCurrentOwner,
            ).also { streams[feed] = it }
        } else {
            last
        }
        return pager.next()
    }
}
