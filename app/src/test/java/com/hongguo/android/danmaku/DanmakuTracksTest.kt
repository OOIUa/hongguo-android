// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DanmakuTracksTest {
    @Test fun eachRoundCoversTheBandInShuffledOrder() {
        val picker = DanmakuTracks(Random(166))
        val rounds = List(4) { List(8) { picker.pick(8) { true } } }
        for (round in rounds) assertEquals((0 until 8).toSet(), round.toSet())
        assertTrue(rounds.distinct().size > 1)
        assertTrue(rounds.any { it != (0 until 8).toList() })
    }

    @Test fun occupiedTracksAreSkippedAndResizingResetsThePool() {
        val picker = DanmakuTracks(Random(166))
        repeat(3) { assertEquals(3, picker.pick(6) { it == 3 }) }
        assertNull(picker.pick(6) { false })
        assertEquals(setOf(0, 1, 2, 4, 5), List(5) { picker.pick(6) { true } }.toSet())
        assertEquals(0, picker.pick(1) { true })
        assertNull(picker.pick(1) { false })
    }
}
