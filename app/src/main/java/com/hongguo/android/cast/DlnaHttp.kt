// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import java.io.IOException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URI
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.suspendCancellableCoroutine
import okio.Buffer
import okio.BufferedSource
import okio.buffer
import okio.sink
import okio.source

private const val MAX_HEADERS = 16 * 1024
internal const val DLNA_XML_LIMIT = 256 * 1024

/** No DNS, userinfo, redirects, alternate IP spellings or cross-device control URLs. */
internal fun peerUrl(value: String, peer: Inet4Address, base: URI? = null): URI? {
    if (value.isBlank() || value.length > 2048 || value.any { it.code !in 33..126 } ||
        '\\' in value || value.startsWith("//")) return null
    val url = try {
        base?.resolve(value) ?: URI.create(value)
    } catch (_: IllegalArgumentException) {
        return null
    }
    val port = url.port
    if (port != -1 && port !in 1..65535) return null
    val expected = (peer.hostAddress ?: return null) + if (port == -1) "" else ":$port"
    return url.takeIf {
        it.scheme.equals("http", true) && it.rawAuthority == expected && it.host == peer.hostAddress &&
            it.rawFragment == null && !it.rawPath.orEmpty().startsWith("//") && it.toString().length <= 2048
    }
}

/** Short, network-bound UPnP transactions only. This does not change the app's HTTP policy. */
internal class DlnaHttp(
    private val local: Inet4Address,
    private val peer: Inet4Address,
    private val newSocket: () -> Socket,
) {
    suspend fun request(url: URI, action: String? = null, body: String = ""): ByteArray {
        if (peerUrl(url.toString(), peer) == null || action?.any { it.code !in 33..126 || it == '"' } == true) {
            throw IOException("无效的电视地址。")
        }
        val port = if (url.port == -1) 80 else url.port
        val path = url.rawPath.orEmpty().ifEmpty { "/" } + (url.rawQuery?.let { "?$it" } ?: "")
        val data = body.toByteArray()
        val headers = buildString {
            append(if (action == null) "GET" else "POST")
            append(" $path HTTP/1.1\r\nHost: ${url.rawAuthority}\r\nConnection: close\r\n")
            append("User-Agent: Android UPnP/1.1 Hongguo/1\r\n")
            if (action != null) {
                append("Content-Type: text/xml; charset=\"utf-8\"\r\nSOAPAction: \"$action\"\r\n")
                append("Content-Length: ${data.size}\r\n")
            }
            append("\r\n")
        }
        return suspendCancellableCoroutine { continuation ->
            val socket = newSocket()
            continuation.invokeOnCancellation { runCatching { socket.close() } }
            continuation.resumeWith(runCatching {
                socket.use {
                    it.bind(InetSocketAddress(local, 0))
                    it.connect(InetSocketAddress(peer, port), 1500)
                    val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(2500)
                    val sink = it.sink().buffer()
                    sink.timeout().deadlineNanoTime(deadline)
                    sink.writeUtf8(headers).write(data).flush()
                    val source = it.source().buffer()
                    source.timeout().deadlineNanoTime(deadline)
                    readDlnaResponse(source)
                }
            })
        }
    }
}

internal fun readDlnaResponse(input: BufferedSource): ByteArray {
    fun invalid(): Nothing = throw IOException("电视返回的响应无效。")
    var budget = MAX_HEADERS
    fun line(): String {
        if (budget <= 0) invalid()
        val text = input.readUtf8LineStrict(minOf(budget, 4096).toLong())
        budget -= text.length + 2
        if (budget < 0 || text.any { it.isISOControl() && it != '\t' }) invalid()
        return text
    }
    if (!line().matches(Regex("HTTP/1\\.[01] 200(?: .*)?"))) invalid()
    var length: Long? = null
    var chunked = false
    while (true) {
        val header = line()
        if (header.isEmpty()) break
        if (header.indexOf(':') < 1 || header.first().isWhitespace()) invalid()
        val value = header.substringAfter(':').trim()
        when (header.substringBefore(':').lowercase()) {
            "content-length" -> {
                if (length != null || chunked || !value.matches(Regex("[0-9]{1,9}"))) invalid()
                length = value.toLong().takeIf { it <= DLNA_XML_LIMIT } ?: invalid()
            }
            "transfer-encoding" -> {
                if (chunked || length != null || !value.equals("chunked", true)) invalid()
                chunked = true
            }
            "content-encoding" -> if (!value.equals("identity", true)) invalid()
        }
    }
    if (length != null) return input.readByteArray(length)
    val body = Buffer()
    if (chunked) {
        while (true) {
            val size = line().substringBefore(';')
            if (!size.matches(Regex("[A-Fa-f0-9]{1,8}"))) invalid()
            val n = size.toLong(16)
            if (n == 0L) {
                while (line().isNotEmpty()) { /* discard trailers */ }
                break
            }
            if (n > DLNA_XML_LIMIT - body.size) invalid()
            input.readFully(body, n)
            if (line().isNotEmpty()) invalid()
        }
    } else {
        while (input.read(body, 8192) != -1L) if (body.size > DLNA_XML_LIMIT) invalid()
    }
    return body.readByteArray()
}
