package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowingEntryTest {
    private val card = DramaCard("001", "连载剧", "", 70, "")
    private val joined = FollowingEntry(card, baseline = 70, updatedAt = 101L, serializing = true)
    private val history = LibraryEntry(card, episodeIndex = 66, completed = true)

    @Test fun unwatchedEpisodesFromBeforeJoiningDoNotCountAsUpdates() {
        assertEquals(0, joined.newEpisodeCount)
        assertEquals(FollowingGroup.WATCHING, joined.group(history))
        assertEquals("看第 67 集", joined.resumeLabel(history))
        assertEquals("看第 1 集", joined.resumeLabel(null))
        assertFalse(joined.isCaughtUp(history))
    }

    @Test fun partialPlaybackAndCompletedPlaybackHaveDifferentNextActions() {
        val updated = joined.copy(baseline = 66)
        assertEquals(4, updated.newEpisodeCount)
        assertEquals(FollowingGroup.UPDATED, updated.group(history))
        assertEquals("续看第 66 集", updated.resumeLabel(history.copy(completed = false)))
        assertEquals("看第 67 集", updated.resumeLabel(history))
    }

    @Test fun onlyCompletingTheLatestEpisodeCatchesUpAndNewEpisodesReopenTheSeries() {
        val latest = history.copy(episodeIndex = 70)
        assertFalse(joined.isCaughtUp(latest.copy(completed = false)))
        assertTrue(joined.isCaughtUp(latest))
        assertEquals(FollowingGroup.CAUGHT_UP, joined.group(latest))
        assertEquals("回看第 70 集", joined.resumeLabel(latest))
        val nextDay = joined.copy(card = card.copy(episodeCount = 71))
        assertEquals(1, nextDay.newEpisodeCount)
        assertEquals(FollowingGroup.UPDATED, nextDay.group(latest))
        assertEquals("看第 71 集", nextDay.resumeLabel(latest))
    }

    @Test fun temporarilyShorterCatalogueAndUnrelatedHistoryDoNotInventProgress() {
        val shorter = joined.copy(card = card.copy(episodeCount = 68))
        val other = history.copy(card = card.copy(id = "002"), episodeIndex = 70)
        assertEquals(0, shorter.newEpisodeCount)
        assertFalse(shorter.isCaughtUp(other))
        assertEquals("看第 1 集", shorter.resumeLabel(other))
    }
}
