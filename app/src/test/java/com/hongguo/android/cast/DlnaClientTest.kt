// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaClientTest {
    private val phone = ip(192, 168, 1, 10)
    private val tv = ip(192, 168, 1, 25)
    private val loop = ip(127, 0, 0, 1)
    private val location = URI("http://192.168.1.25:8000/tv/root.xml")

    private fun ip(vararg octets: Int) = InetAddress.getByAddress(
        ByteArray(4) { octets[it].toByte() },
    ) as Inet4Address

    private fun description(control: String = "avt", base: String = "") =
        """<root xmlns="urn:schemas-upnp-org:device-1-0">$base<device>
          <deviceType>${MEDIA_RENDERER}1</deviceType><friendlyName>客厅 &amp; 电视</friendlyName>
          <UDN>uuid:my-tv</UDN><serviceList><service>
          <serviceType>${AV_TRANSPORT}1</serviceType><controlURL>$control</controlURL>
          </service></serviceList></device></root>""".toByteArray()

    @Test fun discoveryRequiresDirectLanPeerAndMatchingLiteralAddresses() {
        assertTrue(sameLan(phone, 24, tv))
        for (other in listOf(phone, loop, ip(192, 168, 1, 255), ip(192, 168, 1, 0),
            ip(192, 168, 2, 25), ip(8, 8, 8, 8))) {
            assertFalse(sameLan(phone, 24, other))
        }
        val reply = "HTTP/1.1 200 OK\r\nST: ${MEDIA_RENDERER}1\r\nLocation: $location\r\n"
        assertEquals(location, ssdpLocation("$reply\r\n", tv))
        assertNull(ssdpLocation(reply, phone))
        assertNull(ssdpLocation(reply + "LOCATION: $location\r\n", tv))
        assertNull(ssdpLocation(reply.replace("MediaRenderer", "MediaServer"), tv))
        for (bad in listOf("http://localhost/a", "http://192.168.1.25@192.168.1.25/",
            "//192.168.1.10/", "http://192.168.1.25:0/", "http://192.168.1.25:70000/",
            "http://192.168.1.25/a#b", "file:///data/local", "http://192.168.1.10:80/", "a\r\nX:1")) {
            assertNull(bad, peerUrl(bad, tv, location))
        }
    }

    @Test fun descriptionResolvesControlOnlyWithinResponderAndValidatesXml() {
        val parsed = requireNotNull(parseRenderer(description(), location, phone, tv))
        assertEquals("客厅 & 电视", parsed.name)
        assertEquals("uuid:my-tv", parsed.id)
        assertEquals(URI("http://192.168.1.25:8000/tv/avt"), parsed.controlUrl)
        val base = "<URLBase>http://192.168.1.25:9000/services/</URLBase>"
        assertEquals(URI("http://192.168.1.25:9000/services/avt"),
            parseRenderer(description(base = base), location, phone, tv)?.controlUrl)
        assertNull(parseRenderer(description("http://other.test/"), location, phone, tv))
        assertNull(parseRenderer(description(base = "<URLBase>http://192.168.1.4/</URLBase>"), location, phone, tv))
        for (bad in listOf("<!DOCTYPE root [<!ENTITY x 'x'>]><root>&x;</root>".toByteArray(),
            "<x>".repeat(40).toByteArray(), ByteArray(DLNA_XML_LIMIT + 1), "<bad".toByteArray())) {
            assertThrows(IOException::class.java) { parseRenderer(bad, location, phone, tv) }
        }
    }

    @Test fun refusesRedirectsExcessBytesAndConflictingFraming() {
        for (response in listOf("302 Found\r\nLocation: http://other.test/\r\n\r\n",
            "200 OK\r\nContent-Length: 999999\r\n\r\n",
            "200 OK\r\nContent-Length: 1\r\nTransfer-Encoding: chunked\r\n\r\n0\r\n\r\n",
            "200 OK\r\nTransfer-Encoding: chunked\r\n\r\nFFFFFFFF\r\n",
            "200 OK\r\nX: ${"x".repeat(5000)}\r\n\r\n")) {
            assertThrows(IOException::class.java) {
                readDlnaResponse(Buffer().writeUtf8("HTTP/1.1 $response"))
            }
        }
    }

    private fun soap(action: String, fields: String = "") = MockResponse().setBody(
        """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>""" +
            """<u:${action}Response xmlns:u="${AV_TRANSPORT}1">$fields</u:${action}Response>""" +
            "</s:Body></s:Envelope>",
    )

    @Test fun loopbackRendererHandlesAllControlsAndOptionalPosition() = runBlocking {
        MockWebServer().use { server ->
            server.start(loop, 0)
            val renderer = URI("http://127.0.0.1:${server.port}/root.xml")
            val http = DlnaHttp(loop, loop, ::Socket)
            server.enqueue(MockResponse().setChunkedBody(Buffer().write(description("/avt")), 23))
            val device = requireNotNull(parseRenderer(http.request(renderer), renderer, loop, loop))
            val ctl = DlnaTransport(device, http)
            val media = "http://127.0.0.1:22001/episode.mp4"
            fun request(action: String): String {
                val req = requireNotNull(server.takeRequest(2, TimeUnit.SECONDS))
                assertEquals("POST", req.method)
                assertEquals("/avt", req.path)
                assertEquals("\"${AV_TRANSPORT}1#$action\"", req.getHeader("SOAPACTION"))
                return req.body.readUtf8().also { assertTrue(it.contains("<InstanceID>0</InstanceID>")) }
            }
            assertEquals("/root.xml", server.takeRequest(2, TimeUnit.SECONDS)?.path)
            listOf("SetAVTransportURI", "Play", "Pause", "Seek", "Stop").forEach { server.enqueue(soap(it)) }
            ctl.load(media, "A & <B>", "video/mp4")
            val load = request("SetAVTransportURI")
            assertTrue(load.contains("<CurrentURI>$media</CurrentURI>"))
            assertTrue(load.contains("A &amp;amp; &amp;lt;B&amp;gt;"))
            assertTrue(load.contains("http-get:*:video/mp4:*"))
            assertEquals(2, server.requestCount)
            ctl.play()
            assertTrue(request("Play").contains("<Speed>1</Speed>"))
            ctl.pause()
            request("Pause")
            ctl.seek(3_661_889)
            assertTrue(request("Seek").contains("<Unit>REL_TIME</Unit><Target>01:01:01</Target>"))
            ctl.stop()
            request("Stop")
            server.enqueue(soap("GetTransportInfo", "<CurrentTransportState>PLAYING</CurrentTransportState>"))
            server.enqueue(soap("GetPositionInfo", "<RelTime>00:00:12.34</RelTime>" +
                "<TrackDuration>00:01:10</TrackDuration><TrackURI>$media</TrackURI>"))
            assertEquals(DlnaStatus("PLAYING", 12_340, 70_000, media), ctl.status())
            request("GetTransportInfo")
            request("GetPositionInfo")
            server.enqueue(soap("GetTransportInfo", "<CurrentTransportState>PAUSED_PLAYBACK</CurrentTransportState>"))
            server.enqueue(MockResponse().setResponseCode(500))
            assertEquals(DlnaStatus("PAUSED_PLAYBACK", null, null, null), ctl.status())
            server.enqueue(soap("Pause"))
            assertTrue(runCatching { ctl.play() }.exceptionOrNull() is IOException)
            val count = server.requestCount
            assertTrue(runCatching { ctl.load("http://other.test:8888/a", "A", "video/mp4") }.exceptionOrNull() is IOException)
            assertEquals(count, server.requestCount)
        }
    }
}
