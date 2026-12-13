package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentFeedPreviewsTest {
    private val released = mutableListOf<String>()
    private val missing = mutableSetOf<String>()
    private val cache = RecentFeedPreviews(retain = { true }, release = { released += it.episodeId },
        hasBlocks = { it.episodeId !in missing })
    private val card = DramaCard("A", "A", "", 3, "", firstEpisodeVid = "A1")
    private val detail = DramaDetail("A", "A", "", "", (1..3).map { Episode("A$it", it, "") })
    private val watched = LibraryEntry(card, "A2", 2, 12_300L, updatedAt = 5L)

    @Test fun leavingHomeKeepsOnlyTheMatchingPositionUntilHistoryOrTheFeedChanges() {
        val positions = RecentFeedPreviews(retain = { error("Navigation must not retain a source") })
        val video = PreparedVideo("A2", "")
        positions.remember(card, "user", "720p", detail, video, 18_500L, watched, keepMedia = false)
        positions.clearMedia()
        assertNull(positions.take(card, "user", "720p", watched))
        assertEquals(18_500L, positions.checkpointPosition(card.id, "user", "A2", watched))
        assertNull(positions.checkpointPosition(card.id, null, "A2", watched))
        assertNull(positions.checkpointPosition(card.id, "user", "A3", watched))
        assertNull(positions.checkpointPosition(card.id, "user", "A2", watched.copy(positionMs = 22_000L)))
        assertNull(positions.checkpointPosition(card.id, "user", "A2", watched.copy(completed = true)))
        assertNull(positions.checkpointPosition(card.id, "user", "A2", null))
        positions.clear()
        assertNull(positions.checkpointPosition(card.id, "user", "A2", watched))
    }

    @Test fun forgettingOneCardDropsItsPositionAndMediaOnly() {
        cache.remember(card, null, "", detail, PreparedVideo("A1", ""), 7_000L, null)
        val other = card.copy(id = "B", firstEpisodeVid = "B1")
        cache.remember(other, null, "", null, PreparedVideo("B1", ""), 8_000L, null, keepMedia = false)
        cache.forget(card.id)
        assertEquals(listOf("A1"), released)
        assertNull(cache.take(card, null, "", null))
        assertNull(cache.checkpointPosition(card.id, null, "A1", null))
        assertEquals(8_000L, cache.checkpointPosition(other.id, null, "B1", null))
    }

    @Test fun anyNumberOfResidentSourcesCanBeRevisitedWithoutPreparingAgain() {
        val cards = (1..80).map { card.copy(id = it.toString(), firstEpisodeVid = "ep$it") }
        val sources = cards.map { PreparedVideo(it.firstEpisodeVid, "") }
        cards.forEachIndexed { i, c -> cache.remember(c, null, "", null, sources[i], i + 732L, null) }
        for (i in cards.indices.reversed()) {
            val entry = cache.take(cards[i], null, "", null)!!
            assertSame(sources[i], entry.video)
            assertEquals(i + 732L, entry.positionMs)
            entry.release()
            entry.release()
        }
        cache.clear()
        assertEquals(sources.map { it.episodeId }.reversed(), released)
    }

    @Test fun evictingTheActualMediaBlocksLeavesTheIndependentPositionUntilFeedReset() {
        cache.remember(card, "user", "720p", detail, PreparedVideo("A2", ""), 900L, watched)
        missing += "A2"
        assertFalse(cache.contains(card, "user", "720p", watched))
        assertNull(cache.take(card, "user", "720p", watched))
        assertEquals(listOf("A2"), released)
        assertEquals(900L, cache.checkpointPosition(card.id, "user", "A2", watched))
        assertNull(cache.checkpointPosition(card.id, "user", "A2", watched.copy(positionMs = 123)))
        assertNull(cache.checkpointPosition(card.id, "other user", "A2", watched))
        assertNull(cache.checkpointPosition(card.id, "user", "A3", watched))
        cache.clear()
        assertNull(cache.checkpointPosition(card.id, "user", "A2", watched))
    }

    @Test fun heapBudgetAndMediaCleanupPreserveEachCardsCheckpoint() {
        val limited = RecentFeedPreviews(retain = { true }, release = { released += it.episodeId },
            hasBlocks = { true }, indexBytes = { 100L }, indexBudgetBytes = 300L)
        for (letter in 'A'..'E') {
            val c = card.copy(id = letter.toString(), firstEpisodeVid = "${letter}1")
            limited.remember(c, null, "", null, PreparedVideo(c.firstEpisodeVid, ""), 921L, null)
        }
        assertEquals(listOf("A1", "B1"), released)
        assertNull(limited.take(card, null, "", null))
        assertEquals(921L, limited.checkpointPosition("A", null, "A1", null))
        limited.clearMedia()
        assertEquals(('A'..'E').map { "${it}1" }, released)
        assertEquals(921L, limited.checkpointPosition("E", null, "E1", null))
    }

    @Test fun failedRetainStillRecordsPositionForTheOrdinarySourcePath() {
        val noSource = RecentFeedPreviews(retain = { false })
        noSource.remember(card, "user", "720p", detail, PreparedVideo("A2", ""), 6789L, watched)
        assertNull(noSource.take(card, "user", "720p", watched))
        assertEquals(6789L, noSource.checkpointPosition(card.id, "user", "A2", watched))
        assertEquals(6789L, noSource.checkpointPosition(card.id, "user", "A2", watched.copy(episodeId = "")))
    }

    @Test fun recordingAnotherCardReleasesSessionsWhoseBlocksHaveAllBeenEvicted() {
        cache.remember(card, null, "", detail, PreparedVideo("A2", ""), 77L, watched)
        missing += "A2"
        val next = card.copy(id = "B", firstEpisodeVid = "B1")
        cache.remember(next, null, "", null, PreparedVideo("B1", ""), 11L, null)
        assertEquals(listOf("A2"), released)
        assertEquals(77L, cache.checkpointPosition("A", null, "A2", watched))
        assertTrue(cache.contains(next, null, "", null))
    }

    @Test fun staleHistoryForAnUnknownEpisodeDoesNotApplyItsPositionToTheFirstEpisode() {
        val first = PreparedVideo("A1", "")
        cache.remember(card, null, "", detail, first, 9_000L, null)
        val unknown = watched.copy(episodeId = "missing", episodeIndex = 180, positionMs = 98_000L)
        val entry = cache.take(card, null, "", unknown)!!
        assertSame(first, entry.video)
        assertEquals(0L, entry.positionMs)
        entry.release()
    }

    @Test fun realProgressTakesPrecedenceOnlyWhenItChanges() {
        fun restore(updated: LibraryEntry): Long {
            cache.remember(card, "user", "720p", detail, PreparedVideo("A2", ""), 34_000L, watched)
            val entry = cache.take(card, "user", "720p", updated)!!
            entry.release()
            return entry.positionMs
        }
        assertEquals(34_000L, restore(watched.copy(updatedAt = 55)))
        assertEquals(34_000L, restore(watched.copy(episodeId = "", updatedAt = 55)))
        assertEquals(20_000L, restore(watched.copy(positionMs = 20_000)))
    }

    @Test fun qualityAccountAndChangedEpisodeCannotReuseTheOldSourceOrFrame() {
        val video = PreparedVideo("A2", "")
        cache.remember(card, "u1", "720p", detail, video, 34_000L, watched)
        assertFalse(cache.contains(card, "u2", "720p", watched))
        assertFalse(cache.contains(card, "u1", "1080p", watched))
        assertFalse(cache.contains(card, "u1", "720p", watched.copy(completed = true)))
        assertTrue(cache.contains(card, "u1", "720p", watched.copy(episodeId = "")))
        assertNull(cache.take(card, "u1", "720p", watched.copy(completed = true)))
        assertEquals(listOf("A2"), released)
    }
}
