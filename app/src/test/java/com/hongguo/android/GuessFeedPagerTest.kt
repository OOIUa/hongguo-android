package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCheckpoint
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessFlow
import com.hongguo.account.protocol.GuessImpression
import com.hongguo.account.protocol.Series
import java.io.IOException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CancellationException
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.*
import org.junit.Test

class GuessFeedPagerTest {
    @get:Rule val temporary = TemporaryFolder()
    private fun card(id: Int) = GuessCard(Series("73000000000000$id", "剧$id"), 10)

    @Test fun firstBatchIsVisibleBeforeFetchingMoreAndNextPageFillsUsingTheSameCursor() = runBlocking {
        val cursors = mutableListOf<GuessCursor>()
        val filters = mutableListOf<List<String>>()
        val pager = GuessFeedPager("owner:1", { owner, cursor ->
            assertEquals("owner:1", owner)
            cursors += cursor
            filters += cursor.filterIds
            val batch = GuessBatch((0 until 3).map { card(cursor.offset + it) }, "srv", served = 3)
            cursor.offset += 3
            batch
        })
        val first = pager.next(autoContinueEmpty = true)
        assertEquals((0..2).map { card(it).series.id }, first.items.map { it.id })
        assertEquals(1, cursors.size)
        assertTrue(first.hasMore)
        assertEquals(1, first.nextOffset)

        val second = pager.next()
        assertEquals((3..8).map { card(it).series.id }, second.items.map { it.id })
        assertEquals(3, second.nextOffset)
        assertEquals(3, cursors.size)
        assertTrue(cursors.all { it === cursors.first() })
        assertEquals(first.items.map { it.id }, filters[1])
        assertEquals((0..5).map { card(it).series.id }, filters[2])
    }

    @Test fun duplicateOnlyBatchesEndTheRoundAfterThreeRequests() = runBlocking {
        var requests = 0
        val pager = GuessFeedPager(null, { _, cursor -> requests++; cursor.offset++; GuessBatch(listOf(card(1), card(2)), "srv") })
        assertEquals(2, pager.next().items.size)
        assertEquals(1, requests)
        val tail = pager.next()
        assertTrue(tail.items.isEmpty())
        assertFalse(tail.hasMore)
        assertEquals(4, requests)
    }

    @Test fun firstPageContinuesPastEmptyAndDuplicateBatchesUntilItHasNewCards() = runBlocking {
        val previous = GuessFeedPager(null, { _, _ -> GuessBatch(listOf(card(1)), "") })
        previous.next()
        val batches = listOf(emptyList(), listOf(card(1)), listOf(card(1), card(2), card(3)))
        var requests = 0
        val pager = GuessFeedPager(null, { _, cursor ->
            cursor.offset++
            GuessBatch(batches[requests++], "")
        }, previous = previous)
        val first = pager.next()
        assertEquals(listOf(card(2).series.id, card(3).series.id), first.items.map { it.id })
        assertEquals(3, requests)
        assertTrue(first.hasMore)
    }

    @Test fun retryAfterEmptyFirstPageKeepsCursorAndReturnsFirstNewBatch() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        val remembered = listOf(card(1).series.id, card(2).series.id)
        history.remember("anonymous", remembered)
        val offsets = mutableListOf<Int>()
        val cursors = mutableListOf<GuessCursor>()
        val pager = GuessFeedPager(null, { _, cursor ->
            offsets += cursor.offset
            cursors += cursor
            assertEquals(remembered, cursor.filterIds)
            val cards = when (cursor.offset) {
                0, 6, 12 -> listOf(card(1), card(2))
                18 -> {
                    assertEquals("same-session", cursor.session)
                    listOf(card(1), card(3))
                }
                else -> error("unexpected recommendation request at offset ${cursor.offset}")
            }
            cursor.session = "same-session"
            cursor.offset += 6
            GuessBatch(cards, cursor.session)
        }, history = history)

        val first = pager.next()
        assertTrue(first.items.isEmpty())
        assertEquals(listOf(0, 6, 12), offsets)
        assertTrue(pager.canRetryEmptyPage)
        assertEquals(remembered, history.recent("anonymous"))

        val retry = pager.next()
        assertEquals(listOf(card(3).series.id), retry.items.map { it.id })
        assertEquals(listOf(0, 6, 12, 18), offsets)
        cursors.forEach { assertSame(cursors.first(), it) }
        assertEquals(remembered + card(3).series.id, history.recent("anonymous"))
        assertFalse(pager.canRetryEmptyPage)
    }

    @Test fun emptyFirstPageAutomaticallyContinuesUntilTheFirstNewBatch() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        val seen = card(1).series.id
        history.remember("anonymous", listOf(seen))
        val offsets = mutableListOf<Int>()
        val cursors = mutableListOf<GuessCursor>()
        val pager = GuessFeedPager(null, { _, cursor ->
            offsets += cursor.offset
            cursors += cursor
            assertEquals(listOf(seen), cursor.filterIds)
            if (cursor.offset > 0) assertEquals("same-session", cursor.session)
            val cards = if (cursor.offset == 36) listOf(card(1), card(2)) else listOf(card(1))
            cursor.session = "same-session"
            cursor.offset += 6
            GuessBatch(cards, cursor.session)
        }, history = history)

        val page = pager.next(autoContinueEmpty = true)
        assertEquals(listOf(0, 6, 12, 18, 24, 30, 36), offsets)
        cursors.forEach { assertSame(cursors.first(), it) }
        assertEquals(listOf(card(2).series.id), page.items.map { it.id })
        assertTrue(page.hasMore)
        assertEquals(listOf(seen, card(2).series.id), history.recent("anonymous"))
    }

    @Test fun autoContinuationStopsAfterNineDuplicateBatchesAndLeavesCursorForManualRetry() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        history.remember("anonymous", listOf(card(1).series.id))
        val offsets = mutableListOf<Int>()
        val pager = GuessFeedPager(null, { _, cursor ->
            offsets += cursor.offset
            if (cursor.offset > 0) assertEquals("same-session", cursor.session)
            val result = if (cursor.offset == 54) card(2) else card(1)
            cursor.session = "same-session"
            cursor.offset += 6
            GuessBatch(listOf(result), cursor.session)
        }, history = history)

        val page = pager.next(autoContinueEmpty = true)
        assertEquals((0..48 step 6).toList(), offsets)
        assertTrue(page.items.isEmpty())
        assertFalse(page.hasMore)
        assertTrue(pager.canRetryEmptyPage)

        val retry = pager.next()
        assertEquals((0..54 step 6).toList(), offsets)
        assertEquals(listOf(card(2).series.id), retry.items.map { it.id })
    }

    @Test fun partialPageSurvivesNetworkFailureAndCanContinueWithoutRepeatingCards() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        val failure = IOException("offline")
        var attempts = 0
        val pager = GuessFeedPager(null, { _, cursor ->
            val cards = when (++attempts) {
                1 -> listOf(card(1))
                2 -> listOf(card(1), card(2))
                3, 4 -> throw failure
                else -> (2..8).map(::card)
            }
            cursor.offset += cards.size
            GuessBatch(cards, "")
        }, history = history)
        pager.next()
        val partial = pager.next()
        assertEquals(listOf(card(2).series.id), partial.items.map { it.id })
        assertTrue(partial.hasMore)
        assertEquals(2, partial.nextOffset)
        assertEquals((1..2).map { card(it).series.id }, history.recent("anonymous"))

        try { pager.next(); fail("A failure before any new cards must reach the caller") }
        catch (caught: IOException) { assertSame(failure, caught) }
        val retried = pager.next()
        assertEquals((3..8).map { card(it).series.id }, retried.items.map { it.id })
        assertEquals(3, retried.nextOffset)
    }

    @Test fun cancelledContinuationDoesNotPublishItsPartialBatchOrRememberItsCards() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        var requests = 0
        val pager = GuessFeedPager(null, { _, cursor ->
            if (++requests == 3) throw CancellationException("left the feed")
            cursor.offset++
            GuessBatch(listOf(card(requests)), "")
        }, history = history)
        pager.next()
        try { pager.next(); fail("A cancellation after a partial batch must reach the caller") }
        catch (_: CancellationException) { }
        assertEquals(1, pager.rememberedCount)
        assertEquals(listOf(card(1).series.id), history.recent("anonymous"))
    }

    @Test fun roundStopsPastTheOffsetLimit() = runBlocking {
        var requests = 0
        val pager = GuessFeedPager(null, { _, cursor -> requests++; cursor.offset = GuessFeedPager.MAX_OFFSET + 1
            GuessBatch(listOf(card(requests)), "srv") })
        val page = pager.next()
        assertEquals(1, requests)
        assertFalse(page.hasMore)
        assertFalse(pager.canRetryEmptyPage)
    }

    @Test fun refreshBySameOwnerKeepsDedupeButAnotherOwnerStartsClean() = runBlocking {
        val fetch: suspend (String?, GuessCursor) -> GuessBatch = { _, cursor -> cursor.offset++; GuessBatch(listOf(card(1)), "srv") }
        val first = GuessFeedPager("a", fetch)
        assertEquals(1, first.next().items.size)
        val refreshed = GuessFeedPager("a", fetch, previous = first)
        assertTrue("旧批次不当新推荐重播", refreshed.next().items.isEmpty())
        assertEquals(1, refreshed.rememberedCount)
        assertEquals(1, GuessFeedPager("b", fetch, previous = refreshed).next().items.size)
    }

    @Test fun newPagerRestoresDiskHistoryWithAStableAccountKey() = runBlocking {
        val directory = temporary.newFolder()
        val history = RecommendationHistory(directory)
        val first = GuessFeedPager("a:session1", { _, cursor -> cursor.offset++; GuessBatch((1..6).map(::card), "") },
            history = history, historyKey = "account:a")
        assertEquals(6, first.next().items.size)
        val restarted = GuessFeedPager("a:session2", { _, cursor ->
            assertTrue(cursor.filterIds.contains(card(1).series.id))
            cursor.offset++; GuessBatch((1..12).map(::card), "")
        }, history = RecommendationHistory(directory), historyKey = "account:a")
        assertEquals((7..12).map { card(it).series.id }, restarted.next().items.map { it.id })
        val other = GuessFeedPager("b:session1", { _, cursor -> cursor.offset++; GuessBatch((1..6).map(::card), "") },
            history = RecommendationHistory(directory), historyKey = "account:b")
        assertEquals(6, other.next().items.size)
    }

    @Test fun coldStartResumesSavedSessionAndStoresTheAdvancedCheckpoint() = runBlocking {
        val directory = temporary.newFolder()
        val owner = "account:a"
        val seen = card(1).series.id
        val saved = GuessCheckpoint("saved-session", 30, GuessFlow("9001", "8001", "fixture-v7"),
            unsigned = false, deviceKey = "a".repeat(64), pendingRecFilterInfo = listOf("""{"group_id":6001}"""))
        RecommendationHistory(directory).remember(owner, listOf(seen), saved)
        val nextFilter = """{"group_id":6002}"""
        var requests = 0
        val pager = GuessFeedPager(owner, { _, cursor ->
            requests++
            assertEquals(saved.session, cursor.session)
            assertEquals(saved.offset, cursor.offset)
            assertEquals(saved.flow, cursor.flow)
            assertEquals(saved.unsigned, cursor.unsigned)
            assertEquals(saved.pendingRecFilterInfo, cursor.pendingRecFilterInfo.toList())
            assertEquals(listOf(seen), cursor.filterIds)
            assertTrue(cursor.continueSessionOnly)
            cursor.offset += 6
            cursor.pendingRecFilterInfo.clear()
            cursor.pendingRecFilterInfo.add(nextFilter)
            GuessBatch(listOf(card(1), card(2)), cursor.session)
        }, history = RecommendationHistory(directory), historyKey = owner, restoreCheckpoint = true)

        val page = pager.next(autoContinueEmpty = true)
        assertEquals(1, requests)
        assertEquals(listOf(card(2).series.id), page.items.map { it.id })
        val stored = RecommendationHistory(directory)
        assertEquals(listOf(seen, card(2).series.id), stored.recent(owner))
        val checkpoint = checkNotNull(stored.recentCheckpoint(owner))
        assertEquals(saved.session, checkpoint.session)
        assertEquals(36, checkpoint.offset)
        assertEquals(saved.flow, checkpoint.flow)
        assertEquals(listOf(nextFilter), checkpoint.pendingRecFilterInfo)
    }

    @Test fun failedColdStartContinuationFallsBackToFreshEntryWithSameHistory() = runBlocking {
        val directory = temporary.newFolder()
        val owner = "account:a"
        val seen = card(1).series.id
        val saved = GuessCheckpoint("stale-session", 30, GuessFlow("9001", "8001", "fixture-v7"),
            unsigned = false, deviceKey = "", pendingRecFilterInfo = listOf("""{"group_id":6001}"""))
        RecommendationHistory(directory).remember(owner, listOf(seen), saved)
        val offsets = mutableListOf<Int>()
        val pager = GuessFeedPager(owner, { _, cursor ->
            offsets += cursor.offset
            assertEquals(listOf(seen), cursor.filterIds)
            if (offsets.size == 1) {
                assertEquals(saved.session, cursor.session)
                assertTrue(cursor.continueSessionOnly)
                throw IOException("saved session expired")
            }
            assertEquals(0, cursor.offset)
            assertEquals("", cursor.session)
            assertNull(cursor.flow)
            assertTrue(cursor.pendingRecFilterInfo.isEmpty())
            assertFalse(cursor.continueSessionOnly)
            cursor.session = "fresh-session"
            cursor.offset = 6
            GuessBatch(listOf(card(1), card(2)), cursor.session)
        }, history = RecommendationHistory(directory), historyKey = owner, restoreCheckpoint = true)

        val page = pager.next(autoContinueEmpty = true)
        assertEquals(listOf(30, 0), offsets)
        assertEquals(listOf(card(2).series.id), page.items.map { it.id })
    }

    @Test fun cancelledResponseDoesNotConsumeOrPersistRecommendations() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        val request = async {
            GuessFeedPager(null, { _, _ -> currentCoroutineContext().cancel(); GuessBatch(listOf(card(1)), "") }, history = history).next()
        }
        try { request.await(); fail("Cancelled batch was accepted") } catch (_: CancellationException) { }
        assertTrue(history.recent("anonymous").isEmpty())
    }

    @Test fun manualRefreshCanContinueActiveSessionAndEmitImpressions() = runBlocking {
        val reported = mutableListOf<GuessImpression>()
        val flow = GuessFlow("9001", "8001", "")
        val first = GuessFeedPager("owner:1", { _, cursor ->
            cursor.flow = flow
            cursor.session = "active-session"
            cursor.offset = 12
            val imp = GuessImpression("7701000000000000001", """{"req":"1"}""", 1004, 407)
            GuessBatch(listOf(card(1).copy(impression = imp, filterInfo = """{"old":1}""")), "active-session")
        })
        assertEquals(1, first.next().items.size)
        first.onVisible(listOf(card(1).series.id))
        val checkpoint = checkNotNull(first.activeCheckpoint())

        val refreshed = GuessFeedPager(
            owner = "owner:1",
            fetch = { _, cursor ->
                assertEquals("active-session", cursor.session)
                assertEquals(12, cursor.offset)
                assertTrue(cursor.pendingRecFilterInfo.isEmpty())
                assertEquals(listOf("7701000000000000001"), cursor.recentImprGids)
                cursor.offset = 18
                val imp = GuessImpression("7701000000000000002", """{"req":"2"}""", 1004, 407)
                GuessBatch(listOf(card(2).copy(impression = imp)), "active-session")
            },
            previous = first,
            initialCheckpoint = checkpoint,
            pullRefresh = true,
            onImpressions = { _, list -> reported += list },
        )
        val page = refreshed.next(autoContinueEmpty = true)
        assertEquals(listOf(card(2).series.id), page.items.map { it.id })
        assertTrue(reported.isEmpty())
        refreshed.onVisible(listOf(card(1).series.id, card(2).series.id))
        refreshed.onVisible(listOf(card(2).series.id))
        assertEquals(listOf("7701000000000000002"), reported.map { it.groupId })
    }

    @Test fun newGroupForOldSeriesIsFilteredWithoutBeingMarkedExposed() = runBlocking {
        fun group(id: Int, gid: Int) = card(id).copy(impression = GuessImpression(gid.toString(), ""))
        var call = 0
        val reported = mutableListOf<String>()
        val pager = GuessFeedPager(null, { _, cursor ->
            when (++call) {
                1 -> GuessBatch(listOf(group(1, 100), group(2, 102)), "")
                2 -> {
                    assertEquals(listOf("100", "102"), cursor.filterIds)
                    assertEquals(listOf("102"), cursor.recentImprGids)
                    GuessBatch(listOf(group(1, 101), group(3, 100)), "")
                }
                else -> {
                    assertEquals(listOf("100", "102", "101"), cursor.filterIds)
                    assertEquals(listOf("102"), cursor.recentImprGids)
                    GuessBatch((4..9).map { group(it, 100 + it) }, "")
                }
            }
        }, onImpressions = { _, entries -> reported += entries.map { it.groupId } })
        pager.next()
        pager.onVisible(listOf(card(2).series.id))
        assertEquals((4..9).map { card(it).series.id }, pager.next().items.map { it.id })
        pager.onVisible((1..4).map { card(it).series.id })
        assertEquals(listOf("102", "100", "104"), reported)
    }

    @Test fun singleRoundDoesNotReplayWorksThatHaveLeftThePersistentWindow() = runBlocking {
        var call = 0
        val pager = GuessFeedPager(null, { _, _ ->
            val cards = when (++call) {
                1 -> (1..541).map(::card)
                2 -> listOf(card(1))
                else -> (542..547).map(::card)
            }
            GuessBatch(cards, "")
        })
        assertEquals(541, pager.next().items.size)
        assertEquals(540, pager.rememberedCount)
        assertEquals((542..547).map { card(it).series.id }, pager.next().items.map { it.id })
    }

    @Test fun fallbackOldestOnEmptyRecyclesLeastRecentlySeenCardsInsteadOfFailing() = runBlocking {
        val history = RecommendationHistory(temporary.newFolder())
        history.remember("anonymous", listOf(card(1).series.id, card(2).series.id, card(3).series.id))
        val pager = GuessFeedPager(
            owner = null,
            fetch = { _, cursor ->
                cursor.offset += 6
                GuessBatch(listOf(card(3), card(1), card(2)), "same-session")
            },
            history = history,
            fallbackOldestOnEmpty = true,
        )
        val page = pager.next(autoContinueEmpty = true)
        assertEquals(listOf(card(1).series.id, card(2).series.id, card(3).series.id), page.items.map { it.id })
        assertTrue(page.hasMore)
    }
}
