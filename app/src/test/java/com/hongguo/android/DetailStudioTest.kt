// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class DetailStudioTest {
    private val detail = DramaDetail("7712772763173276734", "龙的盛宴", "", "", emptyList())
    private fun card(id: String = detail.id, studio: String = "") =
        DramaCard(id, detail.title, "", 20, "", studio = studio)
    private val noLookup: suspend (String, Int) -> DramaPage = { _, _ -> throw AssertionError("unexpected title lookup") }
    private val noWorks: suspend (String, StudioCursor) -> StudioPage = { _, _ -> throw AssertionError("unexpected works lookup") }

    @Test fun detailThenCardCreditsSkipTheTitleLookup() = runTest {
        val source = card(studio = "千乘")
        for (credit in listOf("详情制作方", "")) {
            val catalog = StudioCatalog(detail.copy(studio = credit), source, 1, noLookup, noWorks)
            catalog.resolveName()
            assertEquals(credit.ifBlank { "千乘" }, catalog.name)
        }
    }

    @Test fun missingCreditIsResolvedOnceBySeriesIdAndNeverByTitleAlone() = runTest {
        for (match in listOf(false, true)) {
            val requests = mutableListOf<Pair<String, Int>>()
            val catalog = StudioCatalog(detail, card(), 1, { query, offset ->
                requests.add(query to offset)
                val sameTitle = listOf(card("another", "同名作品的制作方"))
                DramaPage(if (match) sameTitle + card(studio = " 千乘 ") else sameTitle, true, 20)
            }, noWorks)
            catalog.resolveName()
            catalog.resolveName()
            assertEquals(if (match) "千乘" else "", catalog.name)
            assertEquals(listOf(detail.title to 0), requests)
            assertTrue(catalog.works.isEmpty())
        }
    }

    @Test fun studioPagesAreExactDistinctAndRetryTheFailedPageWithoutLosingCards() = runTest {
        val offsets = mutableListOf<Int>()
        val catalog = StudioCatalog(detail, card(studio = "千乘"), 1, noLookup) { query, cursor ->
            assertEquals("千乘", query)
            offsets.add(cursor.offset)
            when {
                cursor.offset == 0 -> StudioPage(listOf(card(studio = "千乘"), card("1", "千乘"), card("2", "千乘影业"),
                    card("3"), card("1", "千乘")), StudioCursor(20))
                offsets.size == 2 -> throw IOException("offline")
                else -> StudioPage(listOf(card("1", "千乘"), card("4", " 千乘 ")), StudioCursor(20))
            }
        }
        catalog.loadFirstPage()
        catalog.loadFirstPage()
        catalog.loadMore()
        assertTrue(catalog.failed)
        assertEquals(listOf("1"), catalog.works.map { it.id })
        catalog.loadMore()
        catalog.loadMore()
        assertFalse(catalog.failed)
        assertFalse(catalog.hasMore)
        assertEquals(listOf("1", "4"), catalog.works.map { it.id })
        assertEquals(listOf(0, 20, 20), offsets)
    }

    @Test fun concurrentOpenDoesNotLoadTwiceAndUnrelatedBatchesAdvanceWithoutAnotherTap() = runTest {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val offsets = mutableListOf<Int>()
        val catalog = StudioCatalog(detail, card(studio = "千乘"), 1, noLookup) { _, cursor ->
            offsets.add(cursor.offset)
            started.complete(Unit)
            resume.await()
            if (cursor.offset == 0) StudioPage(listOf(card("2", "其他")), StudioCursor(20))
            else StudioPage(listOf(card("3", "千乘")))
        }
        val first = launch { catalog.loadFirstPage() }
        started.await()
        catalog.loadMore()
        resume.complete(Unit)
        first.join()
        assertEquals(listOf("3"), catalog.works.map { it.id })
        assertEquals(listOf(0, 20), offsets)
        assertFalse(catalog.hasMore)
    }

    @Test fun sparseResultsStopAfterThreeBatchesAndResumeAtTheNextCursor() = runTest {
        val cursors = mutableListOf<StudioCursor>()
        val catalog = StudioCatalog(detail, card(studio = "希光传媒"), 1, noLookup) { _, cursor ->
            cursors.add(cursor)
            when (cursor.offset) {
                0 -> StudioPage(listOf(card("1", "希光传媒")), StudioCursor(10))
                10 -> StudioPage(listOf(card("1", "希光传媒")), StudioCursor(20))
                20 -> StudioPage(listOf(card("2", "其他")), StudioCursor(30))
                30 -> StudioPage(emptyList(), StudioCursor(40, "continue", "session"))
                else -> StudioPage(listOf(card("3", "希光传媒")))
            }
        }
        catalog.loadFirstPage()
        assertEquals(listOf(StudioCursor()), cursors)
        catalog.loadMore()
        assertTrue(catalog.noNewWorks)
        assertTrue(catalog.hasMore)
        assertFalse(catalog.failed)
        assertEquals(listOf("1"), catalog.works.map { it.id })
        catalog.loadFirstPage()
        assertEquals(listOf(0, 10, 20, 30), cursors.map { it.offset })
        catalog.loadMore()
        assertEquals(StudioCursor(40, "continue", "session"), cursors.last())
        assertEquals(listOf("1", "3"), catalog.works.map { it.id })
        assertFalse(catalog.noNewWorks)
        assertFalse(catalog.hasMore)
    }

    @Test fun failureAfterAnUnrelatedBatchRetriesOnlyTheFailedCursor() = runTest {
        val cursors = mutableListOf<StudioCursor>()
        val next = StudioCursor(7, "pass", "search")
        val catalog = StudioCatalog(detail, card(studio = "希光传媒"), 1, noLookup) { _, cursor ->
            cursors.add(cursor)
            when (cursors.size) {
                1 -> StudioPage(listOf(card(studio = "希光传媒")), next)
                2 -> throw IOException("offline")
                else -> StudioPage(listOf(card("2", "希光传媒")))
            }
        }
        catalog.loadFirstPage()
        assertTrue(catalog.failed)
        assertFalse(catalog.loading)
        catalog.loadFirstPage()
        assertEquals(2, cursors.size)
        catalog.loadMore()
        assertEquals(listOf(StudioCursor(), next, next), cursors)
        assertEquals(listOf("2"), catalog.works.map { it.id })
        assertFalse(catalog.failed)
    }
}
