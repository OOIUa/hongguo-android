// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import android.content.Context
import com.hongguo.android.PreparedVideo
import java.io.BufferedInputStream
import java.io.IOException
import java.io.OutputStream
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** One episode, one chosen renderer, one randomly named resource. No filesystem or URL routing. */
internal class CastMediaServer private constructor(
    private val source: CastMediaSource,
    private val listener: ServerSocket,
    private val deviceAddress: Inet4Address,
) : CastSource {
    override val mimeType = source.mimeType
    private val path = "/${UUID.randomUUID()}." + if (mimeType == CastMediaSource.THREE_GP) "3gp" else "mp4"
    override val url = "http://${listener.inetAddress.hostAddress}:${listener.localPort}$path"
    private val guard = Any()
    private val clients = mutableSetOf<Socket>()
    private val readers = mutableSetOf<CastMediaReader>()
    @Volatile private var closed = false
    private val workers = ThreadPoolExecutor(0, 4, 15, TimeUnit.SECONDS, SynchronousQueue()) { task ->
        Thread(task, "CastMediaRead").apply { isDaemon = true }
    }

    companion object {
        fun open(context: Context, video: PreparedVideo, localAddress: Inet4Address, deviceAddress: Inet4Address) =
            open(CastMediaSource.acquire(context, video), localAddress, deviceAddress)

        internal fun open(source: CastMediaSource, localAddress: Inet4Address, deviceAddress: Inet4Address): CastMediaServer {
            try {
                require(!localAddress.isAnyLocalAddress && !localAddress.isMulticastAddress)
                require(!deviceAddress.isAnyLocalAddress && !deviceAddress.isMulticastAddress)
                if (source.length <= 0) throw IOException("本集没有可供投屏的视频内容。")
                val listener = ServerSocket()
                try {
                    listener.bind(InetSocketAddress(localAddress, 0), 4)
                    val server = CastMediaServer(source, listener, deviceAddress)
                    thread(name = "CastMediaAccept", isDaemon = true) { server.acceptClients() }
                    return server
                } catch (failure: Throwable) {
                    listener.close()
                    throw failure
                }
            } catch (failure: Throwable) {
                source.close()
                throw failure
            }
        }

        private const val HEADER_LIMIT = 16 * 1024
        private val BYTE_RANGE = Regex("""bytes=(\d*)-(\d*)""", RegexOption.IGNORE_CASE)
    }

    private fun acceptClients() {
        try {
            while (!closed) {
                val socket = listener.accept()
                if (socket.inetAddress != deviceAddress || !synchronized(guard) { !closed && clients.add(socket) }) {
                    socket.close()
                    continue
                }
                try {
                    workers.execute {
                        try {
                            socket.use { serve(it) }
                        } catch (_: Exception) {
                            // Seeking often interrupts an in-flight GET. Never log the request or media URL.
                        } finally {
                            synchronized(guard) { clients.remove(socket) }
                        }
                    }
                } catch (_: RejectedExecutionException) {
                    synchronized(guard) { clients.remove(socket) }
                    socket.close()
                }
            }
        } catch (_: IOException) {
            // Closing the listener interrupts accept().
        } finally {
            close()
        }
    }

    override fun close() {
        synchronized(guard) {
            if (closed) return
            closed = true
        }
        // Reader cancellation can disconnect an upstream request, and unpinning may prune the cache.
        thread(name = "CastMediaClose", isDaemon = true) {
            runCatching { listener.close() }
            val (connections, active) = synchronized(guard) {
                (clients.toList() to readers.toList()).also { clients.clear(); readers.clear() }
            }
            connections.forEach { runCatching { it.close() } }
            workers.shutdownNow()
            active.forEach { runCatching { it.close() } }
            runCatching { source.close() }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 5_000
        val output = socket.getOutputStream()
        val headers = readHeaders(socket) ?: return output.error("400 Bad Request")
        val request = headers.first().split(' ')
        if (request.size != 3 || (request[2] != "HTTP/1.1" && request[2] != "HTTP/1.0")) {
            return output.error("400 Bad Request")
        }
        if (request[1] != path) return output.error("404 Not Found")
        val head = request[0] == "HEAD"
        if (!head && request[0] != "GET") return output.error("405 Method Not Allowed", "Allow: GET, HEAD\r\n")
        var range: String? = null
        for (line in headers.drop(1)) {
            val colon = line.indexOf(':')
            if (colon <= 0) return output.error("400 Bad Request")
            if (line.substring(0, colon).equals("Range", ignoreCase = true)) {
                if (range != null) return output.error("400 Bad Request")
                range = line.substring(colon + 1).trim()
            }
        }

        val length = source.length
        val partial = !head && range != null
        val span = if (partial) parseRange(requireNotNull(range), length)
            ?: return output.error("416 Range Not Satisfiable", "Content-Range: bytes */$length\r\n")
        else 0L until length
        val response = buildString {
            append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
            append("Content-Type: $mimeType\r\n")
            append("Content-Length: ${span.last - span.first + 1}\r\n")
            if (partial) append("Content-Range: bytes ${span.first}-${span.last}/$length\r\n")
            append("Accept-Ranges: bytes\r\n")
            append("transferMode.dlna.org: Streaming\r\n")
            append("contentFeatures.dlna.org: DLNA.ORG_OP=01;DLNA.ORG_CI=0\r\n")
            append("Cache-Control: no-store\r\nConnection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        if (head) return output.write(response)
        val reader = try { source.newReader() } catch (_: Exception) {
            return output.error("503 Service Unavailable")
        }
        if (!synchronized(guard) { !closed && readers.add(reader) }) return reader.close()
        try {
            output.write(response)
            val buffer = ByteArray(64 * 1024)
            var position = span.first
            while (!closed && position <= span.last) {
                val wanted = minOf(buffer.size.toLong(), span.last - position + 1).toInt()
                val n = reader.read(position, buffer, wanted)
                if (n !in 1..wanted) break
                output.write(buffer, 0, n)
                position += n
            }
        } finally {
            if (synchronized(guard) { readers.remove(reader) }) reader.close()
        }
    }

    private fun readHeaders(socket: Socket): List<String>? {
        val input = BufferedInputStream(socket.getInputStream())
        val text = StringBuilder()
        while (text.length < HEADER_LIMIT) {
            val value = input.read()
            if (value < 0) return null
            text.append(value.toChar())
            if (value == 10 && text.endsWith("\r\n\r\n")) return text.dropLast(4).toString().split("\r\n")
        }
        return null
    }

    private fun OutputStream.error(status: String, extra: String = "") {
        write("HTTP/1.1 $status\r\n${extra}Content-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
    }

    private fun parseRange(value: String, length: Long): LongRange? {
        val (from, to) = BYTE_RANGE.matchEntire(value)?.destructured ?: return null
        if (from.isEmpty()) {
            val suffix = to.toLongOrNull()?.takeIf { it > 0 } ?: return null
            return (length - suffix).coerceAtLeast(0) until length
        }
        val start = from.toLongOrNull()?.takeIf { it < length } ?: return null
        val last = if (to.isEmpty()) length - 1 else to.toLongOrNull() ?: return null
        if (last < start) return null
        return start..minOf(last, length - 1)
    }
}
