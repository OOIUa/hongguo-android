package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RecommendPreloadTest {
    private fun card(id: String) = DramaCard(id, "剧 $id", "", 10, "")

    private val items = listOf(card("a"), card("b"), card("c"), card("d"))

    @Test fun nextCardFollowsTheVisiblePosition() {
        assertEquals("b", nextRecommendedCard(items, 0)?.id)
        assertEquals("c", nextRecommendedCard(items, 1)?.id)
    }

    @Test fun lastCardAndOutOfRangeHaveNoNext() {
        assertNull("末尾没有下一部", nextRecommendedCard(items, items.lastIndex))
        assertNull(nextRecommendedCard(items, items.size))
        assertNull("负下标不猜下一部", nextRecommendedCard(items, -1))
        assertNull(nextRecommendedCard(emptyList(), 0))
    }

    @Test fun preloadSkipsWhenDisabledOrNothingFollows() {
        assertFalse(shouldPreloadNextRecommendation(enabled = false, items = items, visibleIndex = 0, previewingId = null))
        assertFalse(shouldPreloadNextRecommendation(enabled = true, items = items, visibleIndex = items.lastIndex, previewingId = null))
        assertTrue(shouldPreloadNextRecommendation(enabled = true, items = items, visibleIndex = 0, previewingId = null))
    }

    @Test fun preloadSkipsTheCardAlreadyPlayingAsPreview() {
        // 沉浸主题的当前页由预览播放器持有，再预热一次会重复取流。
        assertFalse(shouldPreloadNextRecommendation(enabled = true, items = items, visibleIndex = 0, previewingId = "b"))
        assertTrue(shouldPreloadNextRecommendation(enabled = true, items = items, visibleIndex = 0, previewingId = "a"))
    }

    @Test fun gridsFindTheNextCardByVisibleKeys() {
        // 网格里混着 header/footer 的 key，只有剧集 id 能对上列表。
        val keys = listOf<Any?>("home_search", "a", "home_feeds")
        assertEquals("b", nextRecommendedAfterVisibleKeys(items, keys)?.id)
    }

    @Test fun gridsIgnoreVisibleRowsThatAreOnlyHeaders() {
        assertNull(nextRecommendedAfterVisibleKeys(items, listOf<Any?>("home_search", "home_feeds")))
        assertNull(nextRecommendedAfterVisibleKeys(items, emptyList()))
    }

    @Test fun cardsThemeOffsetSkipsTheRankedColumn() {
        // 卡片主题的前五部画在普通 Column 里，网格下标要以 5 为起点换算。
        assertEquals(5, recommendedIndexAfterLeading(0, 5))
        assertEquals(7, recommendedIndexAfterLeading(2, 5))
        assertEquals(-1, recommendedIndexAfterLeading(-1, 5))
        assertEquals(0, recommendedIndexAfterLeading(0, -3))
    }

    @Test fun keepingTwoSlotsCoversThePageTheUserJustScrolledTo() {
        // 用户在第 0 部时预热第 1 部；滑到第 1 部后目标变成第 2 部。
        // 槽位留两个，第 1 部仍在里面，点开就能命中，不会被这次换目标挤掉。
        assertEquals("c", nextRecommendedCard(items, 1)?.id)
        assertEquals("槽位至少要能同时容下相邻两部", 2, RecommendPreloadSlots)
    }
}
