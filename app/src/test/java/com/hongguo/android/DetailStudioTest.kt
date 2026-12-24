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

    @Test fun detailThenCardCreditsSkipTheTitleLookup() = runTest {
        val source = card(studio = "千乘")
        for (credit in listOf("详情制作方", "")) {
            val catalog = StudioCatalog(detail.copy(studio = credit), source, 1) { _, _ ->
                throw AssertionError("unexpected lookup")
            }
            catalog.resolveName()
            assertEquals(credit.ifBlank { "千乘" }, catalog.name)
        }
    }

    @Test fun missingCreditIsResolvedOnceBySeriesIdAndNeverByTitleAlone() = runTest {
        for (match in listOf(false, true)) {
            val requests = mutableListOf<Pair<String, Int>>()
            val catalog = StudioCatalog(detail, card(), 1) { query, offset ->
                requests.add(query to offset)
                val sameTitle = listOf(card("another", "同名作品的制作方"))
                DramaPage(if (match) sameTitle + card(studio = " 千乘 ") else sameTitle, true, 20)
            }
            catalog.resolveName()
            catalog.resolveName()
            assertEquals(if (match) "千乘" else "", catalog.name)
            assertEquals(listOf(detail.title to 0), requests)
            assertTrue(catalog.works.isEmpty())
        }
    }

    @Test fun studioPagesAreExactDistinctAndRetryTheFailedPageWithoutLosingCards() = runTest {
        val offsets = mutableListOf<Int>()
        val catalog = StudioCatalog(detail, card(studio = "千乘"), 1) { query, offset ->
            assertEquals("千乘", query)
            offsets.add(offset)
            when {
                offset == 0 -> DramaPage(listOf(card(studio = "千乘"), card("1", "千乘"), card("2", "千乘影业"),
                    card("3"), card("1", "千乘")), true, 20)
                offsets.size == 2 -> throw IOException("offline")
                else -> DramaPage(listOf(card("1", "千乘"), card("4", " 千乘 ")), true, 20)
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

    @Test fun concurrentOpenDoesNotLoadTwiceAndAnUnrelatedPageCanStillAdvance() = runTest {
        val started = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val offsets = mutableListOf<Int>()
        val catalog = StudioCatalog(detail, card(studio = "千乘"), 1) { _, offset ->
            offsets.add(offset)
            started.complete(Unit)
            resume.await()
            if (offset == 0) DramaPage(listOf(card("2", "其他")), true, 20)
            else DramaPage(listOf(card("3", "千乘")), false, 40)
        }
        val first = launch { catalog.loadFirstPage() }
        started.await()
        catalog.loadMore()
        resume.complete(Unit)
        first.join()
        assertTrue(catalog.works.isEmpty())
        assertTrue(catalog.hasMore)
        catalog.loadMore()
        assertEquals(listOf("3"), catalog.works.map { it.id })
        assertEquals(listOf(0, 20), offsets)
    }
}
