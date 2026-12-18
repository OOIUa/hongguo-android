// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessImpression
import com.hongguo.account.protocol.GuessTab
import com.hongguo.account.protocol.Series
import java.io.IOException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class HomeChannelPagerTest {
    @get:Rule val temp = TemporaryFolder()
    private val live = HomeFeed.LIVE_ACTION
    private val comic = HomeFeed.COMIC
    private val offline: suspend (String?, GuessCursor) -> GuessBatch = { _, _ -> throw IOException("offline") }

    private fun card(id: Int) = DramaCard(id.toString(), "剧$id", "", 10, "")
    private fun batch(vararg ids: Int, next: Int = 18, more: Boolean = false) =
        DramaPage(ids.map(::card), more, next)
    private suspend fun HomeChannelPager.refresh(feed: HomeFeed, owner: String = "anonymous") =
        page(feed, owner, FeedState()) { true }.items.map { it.id }

    private fun grouped(id: Int, group: Int) = GuessCard(
        Series(id.toString(), "剧$id"), 10, GuessImpression(group.toString(), ""),
        filterInfo = """{"rec_group_id":$group}""",
    )

    @Test fun singleColumnRefreshKeepsGroupsAndOnlyRealImpressionsWithinEachChannel() = runBlocking {
        val dir = temp.newFolder()
        val sessions = mutableSetOf<String>()
        val calls = mutableListOf<GuessTab>()
        val pager = HomeChannelPager(dir, { owner, cursor ->
            calls += cursor.tab
            assertTrue(sessions.add(cursor.sessionUuid))
            assertEquals(0, cursor.offset)
            assertTrue(cursor.session.isEmpty())
            val refreshing = calls.size == 3
            assertEquals(refreshing, cursor.pullRefresh)
            if (refreshing) {
                assertEquals(listOf("101", "102"), cursor.filterIds)
                assertEquals(listOf("102"), cursor.recentImprGids)
                assertEquals(listOf(101, 102).map { grouped(1, it).filterInfo }, cursor.pendingRecFilterInfo.toList())
                // Same series under another group, same group under a different series, then a fresh work.
                GuessBatch(listOf(grouped(1, 103), grouped(3, 102), grouped(4, 104)), "new")
            } else {
                assertTrue(cursor.filterIds.isEmpty())
                assertTrue(cursor.recentImprGids.isEmpty())
                assertTrue(cursor.pendingRecFilterInfo.isEmpty())
                assertEquals(if (calls.size == 4) "session:b" else null, owner)
                GuessBatch(listOf(grouped(1, 101), grouped(2, 102)), "first")
            }
        }) { _, _, _, _ -> error("Unexpected fallback") }
        assertEquals(listOf("1", "2"), pager.refresh(live))
        pager.onVisible(live, listOf("2", "2", "99"))
        assertEquals(listOf("1", "2"), pager.refresh(comic))
        pager.onVisible(comic, listOf("1"))
        assertEquals(listOf("4"), pager.refresh(live))
        assertTrue(pager.activeSingleColumn(live))
        assertEquals(listOf("1", "2"), pager.page(live, "account:b", FeedState(), "session:b") { true }.items.map { it.id })
        assertEquals(listOf(GuessTab.LIVE_ACTION, GuessTab.COMIC, GuessTab.LIVE_ACTION, GuessTab.LIVE_ACTION), calls)
        val restarted = HomeChannelPager(dir, { _, cursor ->
            assertTrue(cursor.filterIds.isEmpty())
            assertTrue(cursor.pendingRecFilterInfo.isEmpty())
            assertTrue(cursor.recentImprGids.isEmpty())
            GuessBatch(listOf(grouped(2, 501), grouped(4, 502), grouped(5, 503)), "")
        }) { _, _, _, _ -> error("Unexpected fallback") }
        assertEquals(listOf("5"), restarted.refresh(live))
        assertEquals(listOf("4", "5"), restarted.refresh(comic))
    }

    @Test fun fallbackOnAppendStartsAtZeroAndRefreshRetriesSingleColumn() = runBlocking {
        var attempts = 0
        val offsets = mutableListOf<Int>()
        val pager = HomeChannelPager(temp.newFolder(), { _, cursor ->
            when (++attempts) {
                1 -> GuessBatch(listOf(grouped(1, 101)), "first")
                2 -> throw IOException("continuation unavailable")
                else -> {
                    assertTrue(cursor.pullRefresh)
                    assertEquals(listOf("101"), cursor.filterIds)
                    GuessBatch(listOf(grouped(2, 102), grouped(3, 103), grouped(4, 104)), "next")
                }
            }
        }) { _, offset, _, _ ->
            offsets += offset
            if (offset == 0) batch(1, 2, next = 18, more = true) else batch(1, 2, 3, next = 36)
        }
        val first = pager.page(comic, "anonymous", FeedState()) { true }
        assertTrue(pager.activeSingleColumn(comic))
        val second = pager.page(comic, "anonymous", FeedState(items = first.items, nextOffset = first.nextOffset)) { true }
        assertFalse(pager.activeSingleColumn(comic))
        assertEquals(batch(2, next = 19, more = true), second)
        val third = pager.page(comic, "anonymous", FeedState(items = first.items + second.items, nextOffset = second.nextOffset)) { true }
        assertEquals(batch(3, next = 37), third)
        assertEquals(listOf(0, 18), offsets)
        assertEquals(listOf("4"), pager.refresh(comic))
        assertTrue(pager.activeSingleColumn(comic))
        assertEquals(3, attempts)
    }

    @Test fun repeatsAreRecycledOnlyWhenTheCatalogueHasNoNewCards() = runBlocking {
        for (available in listOf(true, false)) {
            val pager = HomeChannelPager(temp.newFolder(), { _, _ ->
                GuessBatch(listOf(grouped(1, 101), grouped(2, 102)), "session")
            }) { _, _, _, _ ->
                if (available) batch(1, 3) else throw IOException("offline")
            }
            assertEquals(listOf("1", "2"), pager.refresh(live))
            val expected = if (available) listOf("3") else listOf("1", "2")
            assertEquals(expected, pager.refresh(live))
        }
    }

    @Test fun cancelledAndStalePrimaryRequestsDoNotChangeHistoryOrFallBack() = runBlocking {
        val dir = temp.newFolder()
        var attempt = 0
        val pager = HomeChannelPager(dir, { _, _ ->
            if (++attempt == 1) currentCoroutineContext().cancel()
            GuessBatch(listOf(grouped(1, 101)), "session")
        }) { _, _, _, _ -> error("Unexpected fallback") }
        val job = launch { pager.refresh(live) }
        job.join()
        assertTrue(job.isCancelled)
        pager.page(live, "anonymous", FeedState()) { false }
        assertTrue(RecommendationHistory(dir.resolve("live-action")).recent("anonymous").isEmpty())
    }

    @Test fun channelsOwnersAndExistingRecommendationHistoryRemainIndependent() = runBlocking {
        val dir = temp.newFolder()
        RecommendationHistory(dir).remember("anonymous", listOf("1", "2"))
        fun pager() = HomeChannelPager(dir, offline) { feed, _, _, hints ->
            when {
                hints.isEmpty() -> if (feed == live) batch(1, 2) else batch(2, 3)
                feed == live -> { assertEquals(listOf("1", "2"), hints); batch(2, 3, 4) }
                else -> { assertEquals(listOf("2", "3"), hints); batch(1, 2, 4) }
            }
        }
        val first = pager()
        assertFalse(first.supports(HomeFeed.GUESS))
        assertFalse(first.supports(HomeFeed.RECOMMEND))
        assertEquals(listOf("1", "2"), first.refresh(live))
        assertEquals(listOf("2", "3"), first.refresh(comic))
        assertEquals(listOf("1", "2"), first.refresh(live, "account:a"))
        assertEquals(listOf("2", "3"), first.refresh(comic, "account:b"))
        val restarted = pager()
        assertEquals(listOf("3", "4"), restarted.refresh(live))
        assertEquals(listOf("1", "4"), restarted.refresh(comic))
        assertEquals(listOf("1", "2"), restarted.refresh(live, "account:b"))
        assertEquals(listOf("1", "2"), RecommendationHistory(dir).recent("anonymous"))
    }

    @Test fun localWindowFiltersOlderIdsOutsideTheUpstreamLimit() = runBlocking {
        val dir = temp.newFolder()
        val pager = HomeChannelPager(dir, offline) { _, _, _, hints ->
            if (hints.isEmpty()) DramaPage((1..541).map(::card), false, 541)
            else {
                assertEquals((2..541).map(Int::toString), hints)
                batch(1, 2, 201, 541, 542, 542)
            }
        }
        for (feed in listOf(live, comic)) {
            pager.refresh(feed)
            assertEquals(listOf("1", "542"), pager.refresh(feed))
        }
    }

    @Test fun advancesPastRepeatedPagesAndKeepsRealCursorForLoadMore() = runBlocking {
        val offsets = mutableListOf<Int>()
        val pager = HomeChannelPager(temp.newFolder(), offline) { _, offset, seen, hints ->
            offsets += offset
            when {
                hints.isEmpty() -> batch(1, 2, 3)
                offset == 0 -> batch(1, 2, next = 20, more = true)
                offset == 20 -> {
                    assertEquals(listOf("1", "2"), seen)
                    batch(3, 2, next = 53, more = true)
                }
                offset == 53 -> batch(3, 4, 5, 4, next = 80, more = true)
                offset == 80 -> {
                    assertEquals(listOf("4", "5"), seen)
                    assertEquals(listOf("1", "2", "3", "4", "5"), hints)
                    batch(5, 1, next = 98, more = true)
                }
                else -> batch(6, 5, 7, next = 111)
            }
        }
        pager.refresh(comic)
        val first = pager.page(comic, "anonymous", FeedState()) { true }
        assertEquals(batch(4, 5, next = 80, more = true), first)
        val previous = FeedState(items = first.items, nextOffset = first.nextOffset)
        assertEquals(batch(6, 7, next = 111), pager.page(comic, "anonymous", previous) { true })
        assertEquals(listOf(0, 0, 20, 53, 80, 98), offsets)
    }

    @Test fun filteredEmptyCatalogueReopensOnceAndRotatesTheOldestAvailableCards() = runBlocking {
        val calls = mutableListOf<List<String>>()
        val pager = HomeChannelPager(temp.newFolder(), offline) { _, _, _, hints ->
            calls += hints
            when {
                calls.size == 1 -> batch(1, 2, 3, 4, 5, 6, 7, 8)
                hints.isNotEmpty() -> batch(next = 0)
                else -> batch(8, 6, 7, 4, 5, 1, 2, 3)
            }
        }
        pager.refresh(live)
        assertEquals(listOf("1", "2", "3", "4", "5", "6"), pager.refresh(live))
        assertEquals(listOf("7", "8", "1", "2", "3", "4"), pager.refresh(live))
        assertEquals(listOf(0, 8, 0, 8, 0), calls.map { it.size })
    }

    @Test fun stuckOrEndlesslyRepeatedPagesAreBoundedAndNeverReplayedOnAppend() = runBlocking {
        var calls = 0
        val pager = HomeChannelPager(temp.newFolder(), offline) { _, offset, _, _ ->
            calls++
            check(calls <= 6)
            batch(1, 2, next = if (calls == 6) offset else offset + 18, more = true)
        }
        pager.refresh(live)
        assertEquals(listOf("1", "2"), pager.refresh(live))
        assertEquals(5, calls)
        val previous = FeedState(items = listOf(card(1)), nextOffset = 72)
        val tail = pager.page(live, "anonymous", previous) { true }
        assertTrue(tail.items.isEmpty())
        assertFalse(tail.hasMore)
        assertEquals(6, calls)
    }

    @Test fun cancelledOrStaleResponsesDoNotEnterHistory() = runBlocking {
        val dir = temp.newFolder()
        val cancelled = HomeChannelPager(dir, offline) { _, _, _, _ ->
            currentCoroutineContext().cancel()
            batch(1)
        }
        val job = launch { cancelled.refresh(comic) }
        job.join()
        assertTrue(job.isCancelled)
        val pager = HomeChannelPager(dir, offline) { _, _, _, hints ->
            assertTrue(hints.isEmpty())
            batch(1, 2)
        }
        pager.page(comic, "anonymous", FeedState()) { false }
        assertEquals(listOf("1", "2"), pager.refresh(comic))
    }
}
