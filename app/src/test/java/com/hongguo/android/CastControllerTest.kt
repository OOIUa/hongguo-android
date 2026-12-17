// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.android.cast.CastSource
import com.hongguo.android.cast.CastTransport
import com.hongguo.android.cast.DlnaDevice
import com.hongguo.android.cast.DlnaStatus
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class CastControllerTest {
    private class Renderer : CastTransport {
        private val address = InetAddress.getByName("127.0.0.1") as Inet4Address
        val device = DlnaDevice("test", "电视", address, address)
        var track = DlnaStatus("STOPPED", 0L, 60_000L, null)
        var lost = false
        var rejectLoad = false
        val calls = mutableListOf<String>()
        override suspend fun discover(onDevice: (DlnaDevice) -> Unit) {
            onDevice(device)
            onDevice(device)
        }
        override suspend fun load(device: DlnaDevice, url: String, title: String, mimeType: String) {
            if (rejectLoad) throw IOException()
            calls.add("load $title")
            track = track.copy(uri = url, positionMs = 0L)
        }
        override suspend fun play(device: DlnaDevice) { track = track.copy(state = "PLAYING") }
        override suspend fun pause(device: DlnaDevice) { track = track.copy(state = "PAUSED_PLAYBACK") }
        override suspend fun stop(device: DlnaDevice) {
            delay(5)
            calls.add("stop")
            track = track.copy(state = "STOPPED")
        }
        override suspend fun seek(device: DlnaDevice, positionMs: Long) { track = track.copy(positionMs = positionMs) }
        override suspend fun status(device: DlnaDevice): DlnaStatus {
            if (lost) throw IOException()
            return track
        }
    }

    private class Fixture(scope: CoroutineScope) {
        val tv = Renderer()
        var waitForOpen: CountDownLatch? = null
        val opened = CountDownLatch(1)
        val closed = CountDownLatch(1)
        val returned = mutableListOf<Pair<Long, Boolean>>()
        val ends = mutableListOf<String>()
        val controller = CastController(scope, tv, open = { video, _ ->
            opened.countDown()
            waitForOpen?.await(2L, TimeUnit.SECONDS)
            object : CastSource {
                override val url = "http://127.0.0.1:1234/" + video.episodeId
                override val mimeType = "video/mp4"
                override fun close() = closed.countDown()
            }
        }, onProgress = { _, _ -> }, onEnded = { video, _ -> ends.add(video.episodeId) },
            onReturn = { _, last, playing, _ -> returned.add(last.positionMs to playing) }, pollMs = 10L)
        suspend fun connect() {
            controller.search()
            val picker = controller.state.first { !it.scanning }
            assertEquals(listOf(tv.device), picker.devices)
            controller.connect(tv.device, PreparedVideo("one", "test"), "one", 7_000L, 60_000L)
        }
        suspend fun ready() { controller.state.first { it.playing } }
        suspend fun done() { controller.state.first { it.device == null } }
    }

    private fun exercise(block: suspend Fixture.() -> Unit) = runBlocking {
        withTimeout(4_000L) {
            val fixture = Fixture(this)
            try { fixture.block() } finally { fixture.controller.disconnect() }
        }
    }

    @Test fun controlsResumeAndReleaseOnlyTheSelectedSource() = exercise {
        connect()
        ready()
        assertEquals(7_000L, tv.track.positionMs)
        controller.toggle()
        controller.state.first { !it.playing }
        controller.seek(31_000L)
        controller.state.first { it.positionMs == 31_000L }
        controller.toggle()
        ready()
        controller.pauseForTimer()
        controller.state.first { !it.playing }
        controller.disconnect()
        assertEquals(listOf(31_000L to false), returned)
        assertEquals(0L, closed.count)
        while ("stop" !in tv.calls) delay(5)
    }

    @Test fun slowStopCannotOvertakeNextLoadAndOnlyEndOfTrackAdvances() = exercise {
        connect()
        ready()
        controller.preparingNext()
        controller.load(PreparedVideo("two", "test"), "two", 0)
        ready()
        assertEquals(listOf("load one", "stop", "load two"), tv.calls)
        tv.track = tv.track.copy(positionMs = 59_000L)
        controller.state.first { it.positionMs == 59_000L }
        tv.track = tv.track.copy(state = "STOPPED", positionMs = 0L)
        controller.state.first { it.ended }
        assertEquals(listOf("two"), ends)
        controller.toggle()
        ready()
        assertEquals(0L, controller.state.value.positionMs)
        tv.track = tv.track.copy(state = "STOPPED")
        done()
        assertEquals(listOf("two"), ends)
        assertFalse(returned.single().second)
    }

    @Test fun anotherSenderOwnsTheTvSoNoStopIsSent() = exercise {
        connect()
        ready()
        tv.track = tv.track.copy(uri = "http://other/film")
        done()
        assertEquals(listOf("load one"), tv.calls)
        assertEquals(0L, closed.count)
        assertFalse(returned.single().second)
    }

    @Test fun failedLoadReturnsPausedAndClosesServer() = exercise {
        tv.rejectLoad = true
        connect()
        done()
        assertEquals(listOf(7_000L to false), returned)
        assertEquals(0L, closed.count)
    }

    @Test fun timerDuringEpisodePreparationPreventsLatePlayback() = exercise {
        connect()
        ready()
        controller.preparingNext()
        controller.pauseForTimer()
        controller.load(PreparedVideo("two", "test"), "two", 0)
        done()
        assertFalse(returned.single().second)
        assertFalse("load two" in tv.calls)
    }

    @Test fun connectionLossKeepsLastSampleAndReturnsPaused() = exercise {
        connect()
        ready()
        tv.lost = true
        done()
        assertEquals(listOf(7_000L to false), returned)
        assertTrue(ends.isEmpty())
    }

    @Test fun disconnectWhileOpeningCannotLeaveAnOrphanServer() = exercise {
        waitForOpen = CountDownLatch(1)
        connect()
        while (opened.count > 0) delay(5)
        controller.disconnect()
        waitForOpen!!.countDown()
        while (closed.count > 0) delay(5)
        assertTrue(tv.calls.isEmpty())
    }
}
