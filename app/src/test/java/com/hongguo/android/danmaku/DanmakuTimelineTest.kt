// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import org.junit.Assert.*
import org.junit.Test

class DanmakuTimelineTest {
    @Test fun firstTimestampSetsTheInclusiveWindowAndKeepsItsOwnBadge() {
        val first = Danmaku("1", 1_000, "  好看 ", 17)
        val rows = listOf(
            first, Danmaku("2", 2_900, "好看", 999), Danmaku("3", 3_000, "其他", 3),
            Danmaku("4", 4_000, "好看", 14), Danmaku("5", 4_001, "好看", 22),
            Danmaku("6", 7_001, "好看", 1),
        )
        val timeline = DanmakuTimeline(rows.reversed())
        val display = timeline.between(0, 8_000, true)
        assertEquals(listOf("好看 ×3", "其他", "好看 ×2"), display.map { it.text })
        assertSame(first, display.first().original)
        assertEquals(17, display.first().original.diggCount)
        assertEquals(listOf(1_000L, 3_000L, 4_001L), display.map { it.original.offsetMs })
        assertEquals(rows, timeline.between(0, 8_000, false).map { it.original })
        assertEquals("  好看 ", first.text)
    }

    @Test fun onlyLeadingAndTrailingWhitespaceAreIgnoredAndEqualOffsetsStayInOrder() {
        val rows = listOf("Hi [笑]", "Hi[笑]", "hi [笑]", "Hi [笑]\n", "Hi [笑]！")
            .mapIndexed { index, text -> Danmaku(index.toString(), 100, text, 0) }
        val timeline = DanmakuTimeline(rows)
        assertTrue(timeline.between(0, 100, true).isEmpty())
        assertEquals(listOf("Hi [笑] ×2", "Hi[笑]", "hi [笑]", "Hi [笑]！"),
            timeline.between(100, 101, true).map { it.text })
        assertEquals(rows, timeline.between(100, 101, false).map { it.original })
        assertTrue(timeline.between(101, 200, false).isEmpty())
    }

    @Test fun defaultIsOnAndNormalizationPreservesAnExplicitOptOut() {
        assertTrue(DanmakuSettings().normalized().mergeDuplicates)
        assertFalse(DanmakuSettings(mergeDuplicates = false).normalized().mergeDuplicates)
    }
}
