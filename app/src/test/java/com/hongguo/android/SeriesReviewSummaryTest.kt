// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.protocol.RankEntry
import com.hongguo.account.protocol.Series
import com.hongguo.android.comments.SeriesReviewPages
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeriesReviewSummaryTest {
    private val id = "7719494300257504318"
    private val card = RankEntry(Series(id, "测试剧"), 1, "", 341, 9.0).toCard()
    private val detail = DramaDetail(id, card.title, "", "", emptyList(), score = 8.9)
    private val ranked = HongguoUiState(tab = AppTab.RANK, selectedCard = card, detail = detail)
    private val reviews = SeriesReviewPages.parse(JSONObject("""
        {"isSuccess":true,"data":{"book_info":{"score":"8.2"},"comment_cnt":266,
         "total_count":"1479","has_more":true,"next_offset":20,
         "items":[{"id":"7711111111111111111","group_id":"$id","content":"好看","rating":10}]}}
    """), id, 0)

    @Test fun rankScoreSurvivesCachedDetailAndDelayedReviewPage() {
        assertEquals(9.0, ranked.reviewScore)
        val loaded = ranked.copy(reviewFirstPage = reviews)
        assertEquals(9.0, loaded.reviewScore)
        assertEquals(1479, loaded.reviewCount)
        assertEquals(10.0, reviews.items.single().score, 0.0)
    }

    @Test fun catalogueIsUsedForLibraryCardsOrMissingRankScores() {
        assertEquals(8.9, ranked.copy(tab = AppTab.FAVORITES).reviewScore)
        for (score in listOf(null, 0.0, Double.NaN, 11.0)) {
            assertEquals(8.9, ranked.copy(selectedCard = card.copy(score = score)).reviewScore)
        }
    }

    @Test fun anUnratedOrDifferentDramaNeverInheritsTheBookScoreOrLastCardScore() {
        val loaded = ranked.copy(reviewFirstPage = reviews)
        assertNull(loaded.copy(selectedCard = card.copy(score = null), detail = detail.copy(score = null)).reviewScore)
        assertNull(loaded.copy(detail = detail.copy(id = "7719494300257504319")).reviewScore)
    }

    @Test fun duplicateOrFilteredPagesAdvanceWithoutChangingTheFirstPageTotal() = runTest {
        val state = ReviewListState()
        val offsets = mutableListOf<Int>()
        val second = reviews.items.single().copy(id = "7711111111111111112")
        state.load({ error("expected cached first page") }, reviews)
        state.load({ offset ->
            offsets += offset
            when (offset) {
                20 -> reviews.copy(nextOffset = 40)
                40 -> reviews.copy(items = emptyList(), nextOffset = 60)
                60 -> reviews.copy(items = listOf(second), total = 1500, hasMore = false, nextOffset = 80)
                else -> error("unexpected offset")
            }
        })
        assertEquals(listOf(20, 40, 60), offsets)
        assertEquals(reviews.items + second, state.page?.items)
        assertEquals(1479, state.page?.total)
        assertFalse(state.needsTap)
    }

    @Test fun filteredBatchesPauseAutomaticLoadingAndKeepTheCursorForRetry() = runTest {
        val state = ReviewListState()
        state.load({ offset -> reviews.copy(items = emptyList(), nextOffset = offset + 20) })
        assertEquals(60, state.page?.nextOffset)
        assertTrue(state.needsTap)
        state.load({ throw java.io.IOException("offline") })
        assertTrue(state.failed)
        assertEquals(60, state.page?.nextOffset)
        state.load({ offset -> reviews.copy(nextOffset = offset + 20) })
        assertFalse(state.failed)
        assertFalse(state.needsTap)
        assertEquals(80, state.page?.nextOffset)
        assertEquals(reviews.items, state.page?.items)
    }
}
