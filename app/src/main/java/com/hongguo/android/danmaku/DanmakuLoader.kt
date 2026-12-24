// SPDX-License-Identifier: GPL-3.0-only
// Ported from hongguoTV (HGPlayer) core/src/main/kotlin/com/hongguotv/core/DanmakuLoader.kt.
package com.hongguo.android.danmaku

import java.util.concurrent.atomic.AtomicBoolean

/** The count belongs to the view only. Filtering, badges and timing use the first original comment. */
internal data class DisplayDanmaku(val original: Danmaku, val count: Int = 1) {
    val text: String get() = if (count == 1) original.text else "${original.text.trim()} ×$count"
}

/** Immutable snapshot, prepared once per fetched window. Only scrolling comments are supported. */
internal class DanmakuTimeline(comments: List<Danmaku>) {
    private val raw = comments.sortedBy { it.offsetMs }.map { DisplayDanmaku(it) }
    private val merged = ArrayList<DisplayDanmaku>(raw.size)
    val size: Int get() = raw.size

    init {
        val anchors = mutableMapOf<String, Int>()
        for (item in raw) {
            val key = item.original.text.trim()
            val index = anchors[key]
            if (index != null && item.original.offsetMs - merged[index].original.offsetMs <= 3_000L) {
                val first = merged[index]
                merged[index] = first.copy(count = first.count + 1)
            } else {
                anchors[key] = merged.size
                merged.add(item)
            }
        }
    }

    fun between(fromMs: Long, toMs: Long, mergeDuplicates: Boolean): List<DisplayDanmaku> {
        if (fromMs >= toMs) return emptyList()
        val rows = if (mergeDuplicates) merged else raw
        // Look up the first offset >= fromMs, including all comments sharing that timestamp.
        var start = 0
        var end = rows.size
        while (start < end) {
            val mid = (start + end) ushr 1
            if (rows[mid].original.offsetMs < fromMs) start = mid + 1 else end = mid
        }
        while (end < rows.size && rows[end].original.offsetMs < toMs) end++
        return if (start == end) emptyList() else rows.subList(start, end)
    }
}

/**
 * Buffers official comments for one episode ahead of the playback position. Call [loadUpTo]
 * from a background thread as playback advances (it is cheap and re-entrant); read visible
 * comments with [between] from the UI thread. Failures back off silently — comments are a
 * decoration and must never interrupt playback.
 */
internal class DanmakuLoader(
    private val repository: DanmakuRepository,
    private val seriesId: String,
    private val vid: String,
    @Volatile var durationMs: Long,
    private val leadMs: Long = 60_000L,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Reports failed windows; the host logs them, tests stay silent. */
    private val onFailure: (Throwable) -> Unit = {},
) {
    private val comments = ArrayList<Danmaku>()
    private val seen = HashSet<String>()
    @Volatile private var timeline = DanmakuTimeline(emptyList())
    private val loading = AtomicBoolean(false)
    private var frontier = 0L
    private var exhausted = false
    private var failures = 0
    private var retryAfter = 0L

    /** Fetch windows until buffered past [positionMs] + lead. No-op while another load runs. */
    fun loadUpTo(positionMs: Long) {
        if (durationMs <= 0 || !loading.compareAndSet(false, true)) return
        try {
            while (true) {
                val start = synchronized(this) {
                    when {
                        exhausted || clock() < retryAfter -> return
                        frontier >= durationMs -> { exhausted = true; return }
                        positionMs > frontier -> {
                            // A forward seek skips windows that will never be watched.
                            frontier = positionMs / DanmakuRepository.WINDOW_MS * DanmakuRepository.WINDOW_MS
                            if (frontier > positionMs + leadMs) return
                            frontier
                        }
                        frontier > positionMs + leadMs -> return
                        else -> frontier
                    }
                }
                val window = try {
                    repository.window(seriesId, vid, durationMs, start)
                } catch (failed: Exception) {
                    synchronized(this) {
                        failures++
                        // Back off instead of retrying in a tight loop: the first request can trip
                        // risk control and a retry a second later usually goes through. Ten consecutive
                        // failures mean something is really wrong, so stop instead of hammering the API.
                        retryAfter = clock() + backoffMs(failures)
                        if (failures >= MAX_FAILURES) exhausted = true
                    }
                    onFailure(failed)
                    return
                }
                // Only the thread holding the loading flag mutates the buffer. Rebuild across
                // window boundaries so a repeat immediately after a boundary keeps its first anchor.
                for (comment in window.comments) {
                    val key = if (comment.id.isNotEmpty()) "id:${comment.id}" else "anonymous:${comment.offsetMs}:${comment.text}"
                    if (seen.add(key)) comments.add(comment)
                }
                if (timeline.size != comments.size) timeline = DanmakuTimeline(comments)
                synchronized(this) {
                    failures = 0
                    frontier = if (window.nextStartMs > start) window.nextStartMs else start + DanmakuRepository.WINDOW_MS
                    if (frontier >= durationMs) exhausted = true
                }
            }
        } finally {
            loading.set(false)
        }
    }

    /** Comments anchored in [fromMs, [toMs]); the list is sorted by offset. UI-thread safe. */
    fun between(fromMs: Long, toMs: Long, mergeDuplicates: Boolean = true): List<DisplayDanmaku> =
        timeline.between(fromMs, toMs, mergeDuplicates)

    /** Total distinct comments buffered so far; mainly for diagnostics and tests. */
    val buffered: Int get() = timeline.size

    companion object {
        /** Ten consecutive failures before the loader gives up on this episode. */
        private const val MAX_FAILURES = 10
        /** 1 s, 4 s, then 15 s for every further consecutive failure. */
        internal fun backoffMs(failures: Int): Long = when {
            failures <= 1 -> 1_000L
            failures == 2 -> 4_000L
            else -> 15_000L
        }
    }
}
