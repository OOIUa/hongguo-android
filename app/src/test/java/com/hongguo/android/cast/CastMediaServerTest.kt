// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import com.hongguo.api.util.Config
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.Socket
import java.net.SocketException
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** Only local, synthetic data and loopback sockets. */
class CastMediaServerTest {
    @get:Rule val temp = TemporaryFolder()
    private val local = InetAddress.getByName("127.0.0.1") as Inet4Address
    private val data = "0123456789"
    private val opens = AtomicInteger()
    private val releases = AtomicInteger()
    private val released = CountDownLatch(1)

    private fun fixture() = CastMediaSource(data.length.toLong(), CastMediaSource.MP4, {
        releases.incrementAndGet()
        released.countDown()
    }) {
        opens.incrementAndGet()
        CastMediaReader { position, buffer, count ->
            val n = minOf(count, 2) // A real reader may stop at a sample or block boundary.
            data.toByteArray().copyInto(buffer, 0, position.toInt(), position.toInt() + n)
            n
        }
    }

    private fun request(server: CastMediaServer, method: String = "GET", headers: String = "", path: String? = null): String {
        val uri = URI(server.url)
        return Socket(local, uri.port).use { socket ->
            socket.soTimeout = 3_000
            val text = "$method ${path ?: uri.rawPath} HTTP/1.1\r\nHost: ${uri.authority}\r\n$headers\r\n"
            socket.getOutputStream().write(text.toByteArray())
            socket.getInputStream().readBytes().toString(Charsets.ISO_8859_1)
        }
    }

    @Test fun headIsMetadataOnlyAndGetLoopsAcrossShortReads() {
        CastMediaServer.open(fixture(), local, local).use { server ->
            assertEquals(local.hostAddress, URI(server.url).host)
            assertEquals("video/mp4", server.mimeType)
            val head = request(server, method = "HEAD")
            assertTrue(head.startsWith("HTTP/1.1 200 "))
            assertTrue(head.contains("Content-Length: 10\r\n"))
            assertTrue(head.contains("Content-Type: video/mp4\r\n"))
            assertTrue(head.contains("Accept-Ranges: bytes\r\n"))
            assertTrue(head.endsWith("\r\n\r\n"))
            assertEquals(0, opens.get())
            assertEquals(data, request(server).substringAfter("\r\n\r\n"))
            assertEquals(1, opens.get())
        }
    }

    @Test fun singleRangeSupportsSeekingOpenEndsSuffixesAndClamping() {
        CastMediaServer.open(fixture(), local, local).use { server ->
            for ((range, expected, span) in listOf(
                Triple("3-6", "3456", "3-6"), Triple("8-", "89", "8-9"),
                Triple("-3", "789", "7-9"), Triple("7-99", "789", "7-9"),
                Triple("0-0", "0", "0-0"), Triple("-99", data, "0-9"),
            )) {
                val response = request(server, headers = "rAnGe: bytes=$range\r\n")
                assertTrue(response.startsWith("HTTP/1.1 206 "))
                assertTrue(response.contains("Content-Range: bytes $span/10\r\n"))
                assertTrue(response.contains("Content-Length: ${expected.length}\r\n"))
                assertEquals(expected, response.substringAfter("\r\n\r\n"))
            }
        }
    }

    @Test fun refusesInvalidRangesWrongMethodsAndAnyPathExceptThisEpisode() {
        CastMediaServer.open(fixture(), local, local).use { server ->
            for (range in listOf("10-", "9-3", "-0", "-", "1-2,4-5", "9999999999999999999999-")) {
                val response = request(server, headers = "Range: bytes=$range\r\n")
                assertTrue(response.startsWith("HTTP/1.1 416 "))
                assertTrue(response.contains("Content-Range: bytes */10\r\n"))
            }
            assertTrue(request(server, headers = "Range: bytes=0-\r\nRange: bytes=2-\r\n").startsWith("HTTP/1.1 400 "))
            assertTrue(request(server, method = "POST").startsWith("HTTP/1.1 405 "))
            for (path in listOf("/", "/video.mp4", "/../index.json", URI(server.url).path + "?id=123")) {
                assertTrue(request(server, path = path).startsWith("HTTP/1.1 404 "))
            }
            CastMediaServer.open(fixture(), local, local).use { other ->
                assertTrue(request(other, path = URI(server.url).path).startsWith("HTTP/1.1 404 "))
            }
            assertEquals(0, opens.get())
        }
    }

    @Test fun seekingInANonSeekableDocumentDoesNotBlockOnThePreviousRequest() {
        val firstRead = CountDownLatch(1)
        val resume = CountDownLatch(1)
        val source = CastMediaSource(data.length.toLong(), CastMediaSource.MP4, {}) {
            val first = opens.incrementAndGet() == 1
            CastMediaDocumentReader(object : ByteArrayInputStream(data.toByteArray()) {
                override fun skip(n: Long): Long = throw IOException("not seekable")
                override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                    if (first) {
                        firstRead.countDown()
                        check(resume.await(5, TimeUnit.SECONDS))
                    }
                    return super.read(buffer, offset, minOf(length, 2))
                }
            })
        }
        CastMediaServer.open(source, local, local).use { server ->
            val executor = Executors.newSingleThreadExecutor()
            try {
                val initial = executor.submit<String> { request(server, headers = "Range: bytes=0-3\r\n") }
                assertTrue(firstRead.await(2, TimeUnit.SECONDS))
                assertEquals("6789", request(server, headers = "Range: bytes=6-\r\n").substringAfter("\r\n\r\n"))
                resume.countDown()
                assertEquals("0123", initial.get(2, TimeUnit.SECONDS).substringAfter("\r\n\r\n"))
                assertEquals(2, opens.get())
            } finally {
                resume.countDown()
                executor.shutdownNow()
            }
        }
    }

    @Test fun evenTheCorrectPathIsInaccessibleFromAnotherIp() {
        val differentDevice = InetAddress.getByName("127.0.0.2") as Inet4Address
        CastMediaServer.open(fixture(), local, differentDevice).use { server ->
            try {
                assertEquals("", request(server))
            } catch (_: SocketException) {
                // The server rejects this connection before reading the request.
            }
            assertEquals(0, opens.get())
        }
    }

    @Test fun failedStartupReleasesSourceAndNeverBindsToWildcard() {
        val wildcard = InetAddress.getByName("0.0.0.0") as Inet4Address
        assertThrows(IllegalArgumentException::class.java) { CastMediaServer.open(fixture(), wildcard, local) }
        assertEquals(1, releases.get())
        val empty = CastMediaSource(0, CastMediaSource.MP4, { releases.incrementAndGet() }) { error("empty") }
        assertThrows(IOException::class.java) { CastMediaServer.open(empty, local, local) }
        assertEquals(2, releases.get())
    }

    @Test fun closeInterruptsInFlightReadersAndReleasesExactlyOnce() {
        val reading = CountDownLatch(1)
        val readerClosed = CountDownLatch(1)
        val closes = AtomicInteger()
        val source = CastMediaSource(100, CastMediaSource.MP4, {
            releases.incrementAndGet()
            released.countDown()
        }) {
            object : CastMediaReader {
                override fun read(position: Long, buffer: ByteArray, count: Int): Int {
                    reading.countDown()
                    readerClosed.await(5, TimeUnit.SECONDS)
                    return -1
                }
                override fun close() {
                    closes.incrementAndGet()
                    readerClosed.countDown()
                }
            }
        }
        CastMediaServer.open(source, local, local).use { server ->
            val uri = URI(server.url)
            Socket(local, uri.port).use { active ->
                active.getOutputStream().write("GET ${uri.path} HTTP/1.0\r\n\r\n".toByteArray())
                assertTrue(reading.await(3, TimeUnit.SECONDS))
                server.close()
                server.close()
                assertTrue(readerClosed.await(3, TimeUnit.SECONDS))
                assertTrue(released.await(3, TimeUnit.SECONDS))
                assertEquals(1, releases.get())
                assertEquals(1, closes.get())
                assertThrows(IOException::class.java) { request(server) }
            }
        }
    }

    @Test fun localFileKeepsAnIndependentDescriptorAndSupports3gp() {
        Config.initialize("{}", temp.root.absolutePath, "1000000000000000")
        val file = temp.newFile("private-episode.3gp").apply { writeText(data) }
        CastMediaServer.open(CastMediaSource.localFile(file), local, local).use { server ->
            assertEquals("video/3gpp", server.mimeType)
            assertTrue(server.url.endsWith(".3gp"))
            assertFalse(server.url.contains(file.name))
            // Replacing a path must never switch the episode being served.
            assertTrue(file.renameTo(temp.root.resolve("old.3gp")))
            file.writeText("replacement")
            assertEquals("89", request(server, headers = "Range: bytes=8-\r\n").substringAfter("\r\n\r\n"))
            assertEquals(data, request(server).substringAfter("\r\n\r\n"))
        }
    }
}
