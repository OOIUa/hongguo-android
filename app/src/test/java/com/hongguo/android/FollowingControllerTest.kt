package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class FollowingControllerTest {
    private val card = DramaCard("701", "连载剧", "原封面", 3, "简介", firstEpisodeVid = "111")
    private val entry = FollowingEntry(card, baseline = 2, updatedAt = 100, serializing = true, updateFrequency = "日更")
    private val detail = DramaDetail(
        card.id, card.title, "新封面", card.summary,
        (1..4).map { Episode((110 + it).toString(), it, "") },
        serializing = true, updateFrequency = "每周一更新",
    )

    @Test fun accountFollowingAcceptsOnlyDirectSeriesWithSupportedIds() {
        val supported = detail.copy(id = "7702763145030290457")
        assertTrue(supported.supportsAccountFollowing())
        assertFalse(detail.supportsAccountFollowing())
        assertFalse(supported.copy(id = "9223372036854775808").supportsAccountFollowing())
        assertFalse(supported.copy(id = "01000000000").supportsAccountFollowing())
        assertFalse(supported.copy(episodes = emptyList()).supportsAccountFollowing())
        val child = supported.episodes.first().copy(albumId = supported.id)
        assertFalse(supported.copy(episodes = listOf(child)).supportsAccountFollowing())
        assertFalse(supported.copy(episodes = supported.episodes + child).supportsAccountFollowing())
    }

    @Test fun newAvailableEpisodesMoveToFrontWithoutResettingTheSeenBaseline() {
        val updated = entry.withDetail(detail, 200)
        assertEquals(4, updated.card.episodeCount)
        assertEquals(2, updated.newEpisodeCount)
        assertEquals(200L, updated.updatedAt)
        assertEquals("每周一更新", updated.updateFrequency)
        val again = updated.withDetail(detail, 300)
        assertEquals(updated, again)
    }

    @Test fun unrelatedOrIncompleteResponsesDoNotRegressLastKnownCatalogue() {
        assertSame(entry, entry.withDetail(detail.copy(id = "999"), 200))
        assertSame(entry, entry.withDetail(detail.copy(episodes = emptyList()), 200))
        assertSame(entry, entry.withDetail(detail.copy(episodes = detail.episodes.take(2)), 200))
        val sparse = detail.copy(title = card.id, cover = "", summary = "", episodes = detail.episodes.take(3),
            serializing = null, updateFrequency = "")
        assertEquals(entry, entry.withDetail(sparse, 300))
    }

    @Test fun finishingClearsFrequencyWithoutFakingAnEpisodeUpdate() {
        val final = detail.copy(episodes = detail.episodes.take(3), serializing = false)
        val updated = entry.withDetail(final, 200)
        assertEquals(false, updated.serializing)
        assertEquals("", updated.updateFrequency)
        assertEquals(entry.updatedAt, updated.updatedAt)
        assertEquals(entry.newEpisodeCount, updated.newEpisodeCount)
    }

    @Test fun seeingANewEpisodeRemovesItsBadgeButDoesNotMarkItCompleted() {
        val watching = LibraryEntry(card, episodeId = "113", episodeIndex = 3, positionMs = 8200)
        val updated = entry.withHistory(watching)
        assertEquals(0, updated.newEpisodeCount)
        assertFalse(updated.isCaughtUp(watching))
        assertEquals(entry.updatedAt, updated.updatedAt)
        assertSame(updated, updated.withHistory(null))
        assertSame(updated, updated.withHistory(watching.copy(episodeIndex = 1)))
        assertSame(entry, entry.withHistory(watching.copy(card = card.copy(id = "702"))))
        assertEquals(3, entry.withHistory(watching.copy(episodeIndex = 9)).baseline)
    }

    @Test fun undoRestoresOriginalProgressOnlyForItemsStillMissing() {
        val other = entry.copy(card = card.copy(id = "702"))
        val rejoined = entry.copy(baseline = 3, updatedAt = 400)
        val state = HongguoUiState(followingReady = true, following = listOf(rejoined))
        val restored = state.restoringFollowing(null, listOf(entry, other, other))
        assertEquals(listOf(rejoined, other), restored)
        assertEquals(1, restored.last().newEpisodeCount)
        assertEquals(restored, state.copy(following = restored).restoringFollowing(null, listOf(entry, other)))
    }

    @Test fun undoCannotTransferEntriesBetweenProfilesOrRunDuringLoading() {
        val state = HongguoUiState(historyOwnerId = "profile", followingReady = true)
        val removed = listOf(entry)
        assertEquals(removed, state.restoringFollowing("profile", removed))
        assertSame(state.following, state.restoringFollowing(null, removed))
        assertSame(state.following, state.restoringFollowing("other", removed))
        assertSame(state.following, state.copy(historyOwnerId = null).restoringFollowing("profile", removed))
        assertSame(state.following, state.copy(followingReady = false).restoringFollowing("profile", removed))
    }
}
