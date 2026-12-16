// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import com.hongguo.api.util.Json
import java.io.InterruptedIOException
import java.net.URI
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit

/** Only builds the batch GET. Transport, response validation and playback stay in AppSource. */
internal object UpstreamVideoTab {
    fun interface Engine {
        fun evaluate(arguments: String, deadlineNanos: Long): String?
    }

    @Volatile var engine: Engine? = null
    private val number = Regex("[1-9][0-9]{0,29}")
    private val client = Regex("[a-zA-Z0-9_-]{1,128}")
    private val field = Regex("[a-z_][a-z_0-9]*")
    private val allowedHeaders = setOf("x-khronos", "x-medusa", "x-helios", "accept", "user-agent")

    /** A null result only permits the existing local builder before any network request. */
    @JvmStatic
    @Throws(InterruptedIOException::class)
    fun request(episode: String, device: String, install: String, cdid: String, deadline: Long): MobilePlayerV5.TabRequest? {
        val runtime = engine ?: return null
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("播放请求已取消")
        if (!number.matches(episode) || !number.matches(device) || !number.matches(install) || !client.matches(cdid)) return null
        // The caller has already reserved time for the public source. Leave room for the actual GET.
        val now = System.nanoTime()
        val remaining = deadline - now - TimeUnit.MILLISECONDS.toNanos(500)
        if (remaining <= 0) return null
        val localDeadline = now + minOf(remaining, TimeUnit.SECONDS.toNanos(2))
        return try {
            val arguments = Json.stringify(listOf(episode, device, install, cdid))
            val raw = runtime.evaluate(arguments, localDeadline) ?: return null
            if (raw.length !in 1..32768 || System.nanoTime() >= localDeadline) return null
            val result = Json.parseObject(raw)
            val url = result["url"] as? String ?: return null
            if (!url.startsWith(MobilePlayerV5.TAB_ENDPOINT + "?") || url.length > 8192) return null
            val uri = URI.create(url)
            if (uri.rawFragment != null || ';' in uri.rawQuery) return null
            val query = mutableMapOf<String, String>()
            for (pair in uri.rawQuery.split('&')) {
                val name = pair.substringBefore('=')
                if (!field.matches(name) || '=' !in pair || query.put(name, pair.substringAfter('=')) != null) return null
            }
            if (query["video_id"] != episode || query["device_id"] != device ||
                query["iid"] != install || query["cdid"] != cdid) return null

            val headers = result["headers"] as? Map<*, *> ?: return null
            val expected = allowedHeaders.toMutableSet()
            val checked = linkedMapOf<String, String>()
            for ((name, value) in headers) {
                if (name !is String || name.any { it.code > 127 } || !expected.remove(name.lowercase())) return null
                if (value !is String || value.isBlank() || value.length > 8192 || value.any { it.code !in 32..126 }) return null
                checked[name] = value
            }
            if (expected.isEmpty()) MobilePlayerV5.TabRequest(url, checked) else null
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            throw InterruptedIOException("播放请求已取消")
        } catch (cancelled: InterruptedIOException) {
            throw cancelled
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // Never retain a parser exception containing the URL or the script's return value.
            null
        }
    }
}
