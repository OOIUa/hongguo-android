// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessImpression
import com.hongguo.account.protocol.GuessTab
import com.hongguo.account.protocol.Series
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeChannelPagerTest {
    @get:Rule val temporary = TemporaryFolder()

    private fun card(id: Int, group: Int = id) = GuessCard(
        Series(id.toString(), "剧$id"),
        10,
        GuessImpression(group.toString(), ""),
        filterInfo = "{\"rec_group_id\":$group}",
    )

    @Test fun channelsUseTheirRecommendationTabs() = runBlocking {
        val calls = mutableListOf<GuessTab>()
        val pager = HomeChannelPager(temporary.newFolder()) { _, cursor ->
            calls += cursor.tab
            cursor.session = "session-${calls.size}"
            cursor.offset += 6
            GuessBatch(listOf(card(calls.size)), cursor.session, served = 6)
        }

        val live = pager.page(HomeFeed.LIVE_ACTION, "anonymous", FeedState()) { true }
        val comic = pager.page(HomeFeed.COMIC, "anonymous", FeedState()) { true }

        assertEquals(listOf(GuessTab.LIVE_ACTION, GuessTab.COMIC), calls)
        assertEquals(listOf("1"), live.items.map { it.id })
        assertEquals(listOf("2"), comic.items.map { it.id })
        assertTrue(pager.supports(HomeFeed.LIVE_ACTION))
        assertTrue(pager.supports(HomeFeed.COMIC))
        assertFalse(pager.supports(HomeFeed.GUESS))
        assertTrue(pager.activeSingleColumn(HomeFeed.LIVE_ACTION))
        assertTrue(pager.activeSingleColumn(HomeFeed.COMIC))
    }

    @Test fun appendReusesTheSameChannelRecommendationPager() = runBlocking {
        val calls = mutableListOf<GuessCursor>()
        val pager = HomeChannelPager(temporary.newFolder()) { _, cursor ->
            calls += cursor
            cursor.session = "session"
            cursor.offset += 6
            val cards = if (calls.size == 1) listOf(card(1)) else (2..7).map(::card)
            GuessBatch(cards, cursor.session, served = 6)
        }

        val first = pager.page(HomeFeed.LIVE_ACTION, "anonymous", FeedState()) { true }
        val second = pager.page(
            HomeFeed.LIVE_ACTION,
            "anonymous",
            FeedState(items = first.items, nextOffset = first.nextOffset),
        ) { true }

        assertEquals(2, calls.size)
        assertTrue(calls.all { it.tab == GuessTab.LIVE_ACTION })
        assertEquals(listOf("1"), first.items.map { it.id })
        assertEquals((2..7).map(Int::toString), second.items.map { it.id })
        assertTrue(pager.activeSingleColumn(HomeFeed.LIVE_ACTION))
    }

    @Test fun refreshReusesOldestChannelCardsOnlyWhenAllBatchesRepeat() = runBlocking {
        for (feed in listOf(HomeFeed.LIVE_ACTION, HomeFeed.COMIC)) {
            var calls = 0
            val pager = HomeChannelPager(temporary.newFolder()) { _, cursor ->
                cursor.offset += 3
                cursor.session = "session"
                val ids = if (++calls == 1) listOf(1, 2, 3) else listOf(3, 2, 1)
                GuessBatch(ids.map(::card), cursor.session, served = 3)
            }
            pager.page(feed, "anonymous", FeedState()) { true }
            val refreshed = pager.page(feed, "anonymous", FeedState()) { true }
            assertEquals(listOf("1", "2", "3"), refreshed.items.map { it.id })
            assertEquals(1 + GuessFeedPager.MAX_REQUESTS, calls)
            val more = pager.page(feed, "anonymous", FeedState(items = refreshed.items)) { true }
            assertTrue(more.items.isEmpty())
            assertFalse(more.hasMore)
        }
    }

    @Test fun refreshStillPrefersNewWorksOverPreviouslyShownCandidates() = runBlocking {
        var calls = 0
        val pager = HomeChannelPager(temporary.newFolder()) { _, _ ->
            GuessBatch(listOf(card(if (++calls == 3) 2 else 1)), "session")
        }
        pager.page(HomeFeed.COMIC, "anonymous", FeedState()) { true }
        val refreshed = pager.page(HomeFeed.COMIC, "anonymous", FeedState()) { true }
        assertEquals(listOf("2"), refreshed.items.map { it.id })
    }

    @Test fun retryAfterEmptyBatchesContinuesOnlyTheSameOwnersChannel() = runBlocking {
        val pager = HomeChannelPager(temporary.newFolder()) { _, cursor ->
            cursor.session = "same"
            cursor.offset++
            val items = if (cursor.offset > GuessFeedPager.MAX_REQUESTS) listOf(card(8)) else emptyList()
            GuessBatch(items, cursor.session)
        }
        suspend fun page(owner: String, retry: Boolean) =
            pager.page(HomeFeed.COMIC, owner, FeedState(), owner, retry) { true }
        assertTrue(page("A", false).items.isEmpty())
        assertTrue(page("B", true).items.isEmpty())
        assertEquals(listOf("8"), page("B", true).items.map { it.id })
    }

    @Test fun cancelledRequestDoesNotPersistRecommendationHistory() = runBlocking {
        val directory = temporary.newFolder()
        val pager = HomeChannelPager(directory) { _, _ ->
            currentCoroutineContext().cancel()
            GuessBatch(listOf(card(1)), "session")
        }

        val job = launch {
            pager.page(HomeFeed.COMIC, "anonymous", FeedState()) { true }
        }
        job.join()

        assertTrue(job.isCancelled)
        assertTrue(RecommendationHistory(directory.resolve("comic")).recent("anonymous").isEmpty())
    }
}
