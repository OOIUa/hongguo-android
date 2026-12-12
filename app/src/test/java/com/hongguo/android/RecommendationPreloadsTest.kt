package com.hongguo.android

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RecommendationPreloadsTest {
    private val card = DramaCard("drama", "剧", "", 3, "")
    private val episodes = (1..3).map { Episode("vid-$it", it, "") }
    private val detail = DramaDetail(card.id, card.title, "", "", episodes)
    private val watched = LibraryEntry(card, "vid-2", 2, 28_000)
    private val prepared = mutableListOf<String>()
    private val warmed = mutableListOf<Pair<String, Long>>()
    private val released = mutableListOf<String>()

    private fun pool(
        scope: CoroutineScope,
        checkpoint: (String, String?, String, LibraryEntry?) -> Long? = { _, _, _, _ -> null },
        waitForCatalogue: suspend () -> Unit = {},
    ) = RecommendationPreloads(
        scope, details = { requested -> waitForCatalogue(); detail.copy(id = requested.id) },
        prepare = { episode, _, quality ->
            prepared += episode.id
            PreparedVideo(episode.id, "fixture.mp4", qualityLabel = quality)
        },
        warm = { video, position, _ -> warmed += video.episodeId to position },
        release = { released += it.episodeId },
        checkpointPosition = checkpoint,
    )

    @Test fun discardedPreviewSourceWarmsTheRangeWhereTheUserLeftTheFeed() = runTest {
        val preloads = pool(this, checkpoint = { id, owner, episode, resume ->
            assertEquals(card.id, id)
            assertEquals("account", owner)
            assertEquals(watched.episodeId, episode)
            assertEquals(watched, resume)
            38_500L
        })
        preloads.request(card, "account", "", watched)
        runCurrent()
        assertEquals(listOf("vid-2" to 38_500L), warmed)
        preloads.clear()
    }

    @Test fun historyAndFirstEpisodeUsePlaybackSelectionAndWarmTheSavedPosition() = runTest {
        val preloads = pool(this)
        for ((entry, index, expectedPosition) in listOf(
            Triple(null, 0, 0L),
            Triple(watched, 1, 28_000L),
            Triple(watched.copy(episodeId = ""), 1, 28_000L),
            Triple(watched.copy(completed = true), 2, 0L),
            Triple(watched.copy(episodeId = "vid-3", completed = true), 2, 0L),
        )) {
            preloads.request(card, "account", "720p", entry)
            runCurrent()
            assertEquals(episodes[index].id to expectedPosition, warmed.last())
            val (catalogue, video) = preloads.takePreview(card, "account", "720p", entry)!!
            assertEquals(detail, catalogue)
            assertEquals(episodes[index].id, video.episodeId)
            assertEquals("720p", video.qualityLabel)
        }
        assertEquals(emptyList<String>(), released)
    }

    @Test fun inFlightResolutionIsClaimedOnceEvenIfTheResumeTimeMoves() = runTest {
        val gate = CompletableDeferred<Unit>()
        val preloads = pool(this) { gate.await() }
        preloads.request(card, null, "", watched)
        runCurrent()
        val updated = watched.copy(positionMs = 30_000)
        preloads.request(card, null, "", updated)
        val preview = async { preloads.takePreview(card, null, "", updated) }
        runCurrent()
        gate.complete(Unit)
        assertEquals("vid-2", preview.await()!!.second.episodeId)
        assertEquals(listOf("vid-2"), prepared)
        assertEquals(emptyList<Pair<String, Long>>(), warmed)
        assertNull(preloads.takeEpisode(detail, episodes[1], null, ""))
    }

    @Test fun ownerQualityAndChangedEpisodeCannotConsumeAnOldSource() = runTest {
        val preloads = pool(this)
        preloads.request(card, "u1", "q1", watched)
        runCurrent()
        assertNull(preloads.takePreview(card, "u2", "q1", watched))
        assertNull(preloads.takePreview(card, "u1", "q2", watched))
        val finished = watched.copy(completed = true)
        assertNull(preloads.takePreview(card, "u1", "q1", finished))
        preloads.request(card, "u1", "q1", finished)
        runCurrent()
        assertEquals(listOf("vid-2"), released)
        assertNull(preloads.takeEpisode(detail, episodes[1], "u1", "q1"))
        assertEquals("vid-3", preloads.takeEpisode(detail, episodes[2], "u1", "q1")!!.episodeId)
    }

    @Test fun failedOrCancelledSpeculationDoesNotBlockTheNextRequestForTheSameCard() = runTest {
        var attempts = 0
        val preloads = pool(this) {
            when (++attempts) {
                1 -> throw IOException("network unavailable")
                2 -> throw CancellationException("cancelled source")
            }
        }
        repeat(3) {
            preloads.request(card, null, "", watched)
            runCurrent()
        }
        assertEquals(3, attempts)
        assertEquals("vid-2", preloads.takePreview(card, null, "", watched)!!.second.episodeId)
        assertEquals(listOf("vid-2"), prepared)
    }

    @Test fun cancellingAnOldRequestDoesNotRemoveItsReplacement() = runTest {
        var attempts = 0
        val gate = CompletableDeferred<Unit>()
        val preloads = pool(this) { if (++attempts == 1) gate.await() }
        preloads.request(card, null, "", watched)
        runCurrent()
        preloads.clear()
        preloads.request(card, null, "", null)
        runCurrent()
        assertEquals("vid-1", preloads.takePreview(card, null, "", null)!!.second.episodeId)
        assertEquals(listOf("vid-1"), prepared)
    }

    @Test fun leavingHomeReleasesUnclaimedSessionsAndKeepsOnlyTheOpenedCard() = runTest {
        val preloads = pool(this)
        val other = card.copy(id = "next")
        preloads.request(card, null, "", watched)
        preloads.request(other, null, "", null)
        runCurrent()
        preloads.clear(keepCardId = card.id)
        assertNull(preloads.takePreview(other, null, "", null))
        assertEquals(listOf("vid-1"), released)
        preloads.clear()
        preloads.clear()
        assertEquals(listOf("vid-1", "vid-2"), released)
    }
}
