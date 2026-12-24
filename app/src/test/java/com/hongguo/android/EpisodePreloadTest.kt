package com.hongguo.android

import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EpisodePreloadTest {
    private val video = PreparedVideo("next", "fixture.mp4")
    private val released = mutableListOf<PreparedVideo>()
    private val preload = EpisodePreload(video.episodeId) { released += it }

    @Test fun switchingDuringResolutionReusesTheRequestAndSkipsWarmup() = runTest {
        val response = CompletableDeferred<PreparedVideo>()
        var requests = 0
        var warmups = 0
        preload.start(this, { requests++; response.await() }, { _, _ -> warmups++ })
        runCurrent()
        assertEquals(1, requests)
        assertNull(preload.takeReady())
        val foreground = async { preload.awaitVideo() }
        runCurrent()
        assertFalse(foreground.isCompleted)

        response.complete(video)
        assertSame(video, foreground.await())
        assertEquals(1, requests)
        assertEquals(0, warmups)
        assertTrue(released.isEmpty())
    }

    @Test fun readySourceTransfersImmediatelyWhileWarmupIsBlocked() = runTest {
        var warming = false
        preload.start(this, { video }) { _, _ ->
            warming = true
            try { awaitCancellation() } finally { warming = false }
        }
        runCurrent()
        assertTrue(warming)
        assertSame(video, preload.takeReady())
        runCurrent()
        assertFalse(warming)
        assertTrue(released.isEmpty())
    }

    @Test fun discardReleasesAnUnclaimedPreparedSourceExactlyOnce() = runTest {
        preload.start(this, { video }) { _, _ -> }
        runCurrent()
        assertTrue(released.isEmpty())
        preload.discard()
        preload.discard()
        assertEquals(listOf(video), released)
    }

    @Test fun cancellingTheWaiterDisposesOfALateSourceExactlyOnce() = runTest {
        // Model a prepare call that returns a resource even as cancellation arrives.
        preload.start(this, {
            try { awaitCancellation() } catch (_: CancellationException) { video }
        }) { _, _ -> }
        runCurrent()
        assertNull(preload.takeReady())
        val foreground = async { preload.awaitVideo() }
        runCurrent()
        foreground.cancel()
        runCurrent()
        assertTrue(foreground.isCancelled)
        assertEquals(listOf(video), released)
        preload.discard()
        assertEquals(1, released.size)
    }

    @Test fun cancellationAfterDeliveryBeforeTheWaiterResumesReleasesTheSource() = runTest {
        val response = CompletableDeferred<PreparedVideo>()
        preload.start(this, { response.await() }) { _, _ -> }
        assertNull(preload.takeReady())
        val foreground = async { preload.awaitVideo() }
        runCurrent()

        // Queue cancellation behind the producer and ahead of the receiver's resumption.
        response.complete(video)
        launch { foreground.cancel() }
        runCurrent()
        assertTrue(foreground.isCancelled)
        assertEquals(listOf(video), released)
    }

    @Test fun failedPreparationLetsTheWaitingForegroundRetry() = runTest {
        val response = CompletableDeferred<PreparedVideo>()
        var warmups = 0
        preload.start(this, { response.await() }) { _, _ -> warmups++ }
        assertNull(preload.takeReady())
        val foreground = async { preload.awaitVideo() }
        runCurrent()
        response.completeExceptionally(IOException("fixture unavailable"))
        assertNull(foreground.await())
        assertEquals(0, warmups)
        assertTrue(released.isEmpty())
    }

    @Test fun readyCallbackHandsOffOwnershipWithoutWarmupOrDiscardRelease() = runTest {
        var handedOff: PreparedVideo? = null
        var warmups = 0
        preload.start(this, { video }, onReady = { ready ->
            handedOff = ready
            true
        }) { _, _ -> warmups++ }
        runCurrent()
        assertSame(video, handedOff)
        assertEquals(0, warmups)
        assertNull(preload.takeReady())
        preload.discard()
        assertTrue(released.isEmpty())
    }

    @Test fun queueCanReadImmediatelyWhileItsCancellableWarmupIsPending() = runTest {
        var queued: PreparedVideo? = null
        var warming = false
        preload.start(this, { video }, onReady = { queued = it; true }, warmAfterHandoff = true) { prepared, _ ->
            assertSame(queued, prepared)
            warming = true
            try { awaitCancellation() } finally { warming = false }
        }
        runCurrent()
        assertSame(video, queued)
        assertTrue(warming)
        assertNull(preload.takeReady())
        preload.discard()
        runCurrent()
        assertFalse(warming)
        assertTrue(released.isEmpty())
    }

    @Test fun failedSpeculativeReadCannotReleaseAQueuedSource() = runTest {
        var queued: PreparedVideo? = null
        preload.start(this, { video }, onReady = { queued = it; true }, warmAfterHandoff = true) { _, _ ->
            throw IOException("slow connection")
        }
        runCurrent()
        preload.discard()
        assertSame(video, queued)
        assertTrue(released.isEmpty())
    }

    @Test fun lastAdjacentStreamIsTransferredExactlyOnceAndExpires() {
        var now = 100L
        var resident = true
        val slot = AdjacentEpisode(released::add, { now }) { resident }
        slot.replace(video)
        assertNull(slot.take("other"))
        assertSame(video, slot.take(video.episodeId))
        assertNull(slot.take(video.episodeId))
        assertTrue(released.isEmpty())
        slot.replace(video)
        now += 120_001L
        assertNull(slot.take(video.episodeId))
        assertEquals(listOf(video), released)
        val other = video.copy(episodeId = "other")
        slot.replace(other)
        resident = false
        assertNull(slot.take("other"))
        slot.replace(null)
        assertEquals(listOf(video, other), released)
    }

    @Test fun replacingOrLeavingNeverKeepsMoreThanOneParkedSource() {
        val slot = AdjacentEpisode(released::add, { 0L }) { true }
        val next = video.copy(episodeId = "other")
        slot.replace(video)
        slot.replace(next)
        assertEquals(listOf(video), released)
        slot.replace(null)
        slot.replace(null)
        assertEquals(listOf(video, next), released)
    }
}
