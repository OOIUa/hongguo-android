// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.cast.CastTransport
import com.hongguo.android.cast.DlnaDevice
import com.hongguo.android.cast.DlnaStatus
import com.hongguo.android.cast.parseRenderer
import com.hongguo.android.cast.ssdpLocation
import com.hongguo.api.util.Config
import java.io.File
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real player, download store and HTTP server. No discovery packets leave the test device. */
@RunWith(AndroidJUnit4::class)
class CastPlaybackTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private class Television : CastTransport {
        private val local = InetAddress.getByName("127.0.0.1") as Inet4Address
        @Volatile var track = DlnaStatus("STOPPED", 0L, 30_000L, null)
        @Volatile var loaded = 0
        @Volatile var stopped = false

        override suspend fun discover(onDevice: (DlnaDevice) -> Unit) {
            val reply = "HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                "LOCATION: http://127.0.0.1:8200/description.xml\r\n\r\n"
            val xml = """<root xmlns="urn:schemas-upnp-org:device-1-0"><device>
                <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
                <friendlyName>客厅电视</friendlyName><serviceList><service>
                <serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
                <controlURL>/control</controlURL></service></serviceList></device></root>"""
            val location = requireNotNull(ssdpLocation(reply, local))
            onDevice(requireNotNull(parseRenderer(xml.toByteArray(), location, local, local)))
        }

        fun readsVideo(url: String): Boolean = runCatching {
            val uri = URI(url)
            require(uri.host == local.hostAddress)
            Socket(local, uri.port).use { socket ->
                socket.soTimeout = 2_000
                socket.getOutputStream().write(("GET ${uri.rawPath} HTTP/1.1\r\nHost: ${uri.rawAuthority}\r\n" +
                    "Range: bytes=4-7\r\nConnection: close\r\n\r\n").toByteArray())
                val reply = socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
                reply.startsWith("HTTP/1.1 206") && reply.endsWith("\r\n\r\nftyp")
            }
        }.getOrDefault(false)

        override suspend fun load(device: DlnaDevice, url: String, title: String, mimeType: String) {
            check(mimeType == "video/mp4" && withContext(Dispatchers.IO) { readsVideo(url) })
            track = track.copy(uri = url, positionMs = 0L)
            loaded++
        }
        override suspend fun play(device: DlnaDevice) { track = track.copy(state = "PLAYING") }
        override suspend fun pause(device: DlnaDevice) { track = track.copy(state = "PAUSED_PLAYBACK") }
        override suspend fun seek(device: DlnaDevice, positionMs: Long) { track = track.copy(positionMs = positionMs) }
        override suspend fun status(device: DlnaDevice) = track
        override suspend fun stop(device: DlnaDevice) { stopped = true }
    }

    private fun offlineCastButton() = compose.onNodeWithTag("player_cast").apply {
        if (compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) {
            assertDoesNotExist()
            compose.onNodeWithTag("player_danmaku").assertDoesNotExist()
            compose.onNodeWithTag("player_more").performClick()
            compose.onNodeWithTag("player_more_danmaku_settings").assertDoesNotExist()
            compose.onNodeWithTag("player_more_quality_auto").assertDoesNotExist()
        }
        assertIsDisplayed()
    }

    @Test fun castDownloadedEpisodeAdvanceAndResumeOnPhone() {
        val tv = Television()
        val app = compose.activity.application
        val model = compose.runOnIdle { HongguoViewModel(app, tv) }
        val manager = model.downloadManager
        val id = System.nanoTime().toULong().toString()
        val episodes = (1..2).map { Episode("$id$it", it, "第 $it 集") }
        val detail = DramaDetail(id, "投屏测试$id", "", "", episodes)
        val files = episodes.map {
            File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache/${it.id}_best.resolution.play.mp4")
        }
        fun records() = manager.downloads.value.filter { it.series.id == id }
        val originalAuto = model.state.value.autoPlayNext
        val originalFormat = manager.settings.value.format
        try {
            grantLegacyDownloadStoragePermission(app)
            files.first().parentFile!!.mkdirs()
            writeDownloadFixtureMp4(files.first(), videoFrames = 300)
            files.first().copyTo(files.last())
            runBlocking {
                manager.setFormat(DownloadFormat.MP4)
                assertEquals(2, manager.enqueue(detail, episodes, ""))
            }
            compose.waitUntil(20_000) { records().count { it.state == DownloadState.COMPLETED } == 2 }
            compose.runOnIdle {
                model.setAutoPlayNext(true)
                model.playDownload(records().first { it.episode.id == episodes.first().id })
            }
            compose.setContent {
                val state by model.state.collectAsState()
                HongguoTheme(applyToWindow = false) {
                    if (state.playerOpen) EpisodePlayerScreen(state, model)
                }
            }
            compose.waitUntil(12_000) { model.state.value.firstFrameRendered }
            offlineCastButton().performClick()
            compose.onNodeWithTag("player_more_sheet").assertDoesNotExist()
            compose.onNodeWithTag("cast_device_0").performClick()
            compose.waitUntil(8_000) { model.cast.state.value.playing }
            val first = requireNotNull(tv.track.uri)
            compose.onNodeWithTag("cast_toggle").performClick()
            compose.waitUntil(4_000) { tv.track.state == "PAUSED_PLAYBACK" }
            compose.runOnIdle { model.cast.seek(29_000L) }
            compose.onNodeWithTag("cast_toggle").performClick()
            compose.waitUntil(4_000) { model.cast.state.value.playing && model.cast.state.value.positionMs == 29_000L }
            // Remote playback and advancing episodes must not depend on Compose receiving frames.
            compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            try {
                tv.track = tv.track.copy(state = "STOPPED", positionMs = 0L)
                compose.waitUntil(10_000) { tv.loaded == 2 && model.cast.state.value.playing }
            } finally {
                compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            }
            assertEquals(1, model.state.value.episodePosition)
            assertFalse(tv.readsVideo(first))
            val second = requireNotNull(tv.track.uri)
            assertNotEquals(first, second)
            compose.runOnIdle { model.cast.seek(8_000L) }
            compose.waitUntil(4_000) { model.cast.state.value.positionMs == 8_000L }
            compose.onNodeWithTag("cast_disconnect").performClick()
            compose.waitUntil(10_000) { !model.cast.active && model.state.value.firstFrameRendered }
            assertTrue(tv.stopped)
            assertFalse(tv.readsVideo(second))
            assertTrue(model.state.value.resumePositionMs in 8_000L..12_000L)
            offlineCastButton()
        } finally {
            compose.runOnIdle {
                model.closePlayer()
                model.setAutoPlayNext(originalAuto)
                model.viewModelScope.cancel()
            }
            manager.deleteMany(records().map { it.id })
            runBlocking { manager.setFormat(originalFormat) }
            files.forEach { it.delete() }
            compose.waitUntil(8_000) { records().isEmpty() }
        }
    }
}
