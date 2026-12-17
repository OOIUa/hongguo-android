// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessTab
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** 真人剧和漫剧优先使用各自的单列推荐流，备用目录与主流共享本频道的近期作品记录。 */
internal class HomeChannelPager(
    directory: File,
    private val fetchFeed: suspend (String?, GuessCursor) -> GuessBatch,
    private val fetch: suspend (HomeFeed, Int, List<String>, List<String>) -> DramaPage,
) {
    // Keep the original recommendation file, account limit and server checkpoints independent.
    private val histories = mapOf(
        HomeFeed.LIVE_ACTION to RecommendationHistory(directory.resolve("live-action")),
        HomeFeed.COMIC to RecommendationHistory(directory.resolve("comic")),
    )

    private val streams = mutableMapOf<HomeFeed, GuessFeedPager>()
    private val catalogueBases = mutableMapOf<HomeFeed, Int>()

    fun supports(feed: HomeFeed) = feed in histories
    fun activeSingleColumn(feed: HomeFeed) = feed in streams && feed !in catalogueBases

    fun onVisible(feed: HomeFeed, ids: List<String>) {
        // The visible list may still contain single-column cards after a fallback on append.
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
        if (previous.items.isEmpty() || last == null) {
            catalogueBases.remove(feed)
            streams[feed] = GuessFeedPager(
                owner = owner, fetch = fetchFeed, previous = last,
                history = history, historyKey = historyKey, pullRefresh = last != null,
                tab = if (feed == HomeFeed.LIVE_ACTION) GuessTab.LIVE_ACTION else GuessTab.COMIC,
                isCurrentOwner = isCurrentOwner,
            )
        }
        if (feed !in catalogueBases) {
            val primary = try {
                streams.getValue(feed).next()
            } catch (_: IOException) {
                currentCoroutineContext().ensureActive()
                null
            }
            if (primary != null && primary.items.isNotEmpty()) return primary
            if (!isCurrentOwner()) return DramaPage(emptyList(), false, previous.nextOffset)
            // Keep the UI offset monotonic, but always start the catalogue with its own offset 0.
            catalogueBases[feed] = previous.nextOffset
        }
        val base = catalogueBases.getValue(feed)
        val reserve = if (previous.items.isEmpty()) streams.getValue(feed).repeatedFirstPage else emptyList()
        return withContext(Dispatchers.IO) {
            val recent = history.recent(historyKey)
            val page = findPage(feed, previous.copy(nextOffset = previous.nextOffset - base), recent, reserve)
            currentCoroutineContext().ensureActive()
            if (page.items.isNotEmpty() && isCurrentOwner()) {
                history.remember(historyKey, page.items.map { it.id })
            }
            page.copy(nextOffset = base + page.nextOffset)
        }
    }

    private suspend fun findPage(
        feed: HomeFeed, previous: FeedState, recent: List<String>, reserve: List<DramaCard>,
    ): DramaPage {
        val first = previous.items.isEmpty()
        val shown = previous.items.mapTo(linkedSetOf()) { it.id }
        val remembered = recent.toHashSet()
        val repeats = reserve.associateByTo(mutableMapOf()) { it.id }
        fun oldest() = recent.asSequence().mapNotNull(repeats::get).take(GuessFeedPager.TARGET).toList()
        var offset = previous.nextOffset
        var hints = recent
        var requests = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            val page = try {
                fetch(feed, offset, shown.toList(), hints)
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                val recycled = oldest()
                if (recycled.isEmpty()) throw failure
                return DramaPage(recycled, false, offset)
            }
            requests++
            // The server can exclude the entire catalogue. Reopen it once to find recyclable cards.
            if (first && requests == 1 && hints.isNotEmpty() && page.items.isEmpty()) {
                hints = emptyList()
                continue
            }
            val fresh = mutableListOf<DramaCard>()
            for (card in page.items) {
                if (!shown.add(card.id)) continue
                if (card.id !in remembered) fresh += card
                else if (first) repeats[card.id] = card
            }
            val advances = page.hasMore && page.nextOffset > offset
            if (fresh.isNotEmpty()) return page.copy(items = fresh, hasMore = advances)
            if (!advances || requests >= MAX_PAGES) {
                // Rotate oldest candidates on refresh only. Appending never replays old cards.
                val recycled = oldest()
                return page.copy(items = recycled, hasMore = recycled.isNotEmpty() && advances)
            }
            offset = page.nextOffset
        }
    }

    private companion object {
        const val MAX_PAGES = 4
    }
}
