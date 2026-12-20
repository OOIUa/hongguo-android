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
        isCurrentOwner: () -> Boolean,
    ): DramaPage {
        val history = histories.getValue(feed)
        val last = streams[feed]?.takeIf { it.owner == owner }
        val pager = if (previous.items.isEmpty() || last == null) {
            GuessFeedPager(
                owner = owner, fetch = fetchFeed, previous = last,
                history = history, historyKey = historyKey, pullRefresh = last != null,
                tab = if (feed == HomeFeed.LIVE_ACTION) GuessTab.LIVE_ACTION else GuessTab.COMIC,
                isCurrentOwner = isCurrentOwner,
            ).also { streams[feed] = it }
        } else {
            last
        }
        return pager.next()
    }
}
