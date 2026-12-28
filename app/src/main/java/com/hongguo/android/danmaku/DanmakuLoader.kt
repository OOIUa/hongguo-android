// SPDX-License-Identifier: GPL-3.0-only
// Ported from hongguoTV (HGPlayer) core/src/main/kotlin/com/hongguotv/core/DanmakuLoader.kt.
package com.hongguo.android.danmaku

import java.util.TreeMap
import java.util.concurrent.atomic.AtomicBoolean

/** The count belongs to the view only. Filtering, badges and timing use the first original comment. */
internal data class DisplayDanmaku(val original: Danmaku, val count: Int = 1) {
    val text: String get() = if (count == 1) original.text else "${original.text.trim()} ×$count"
}

/** Immutable snapshot, prepared once per fetched page. Only scrolling comments are supported. */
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
    @Volatile var timeline = DanmakuTimeline(emptyList())
        private set
    private val loading = AtomicBoolean(false)
    // Half-open ranges, including successfully loaded empty lists. A resume near the end
    // says nothing about earlier windows that the viewer may subsequently seek back to.
    private val loaded = TreeMap<Long, Long>()
    private var failures = 0
    private var retryAfter = 0L

    /** Fetch windows until buffered past [positionMs] + lead. No-op while another load runs. */
    fun loadUpTo(positionMs: Long) {
        val position = positionMs.coerceAtLeast(0L)
        if (position >= durationMs || !loading.compareAndSet(false, true)) return
        try {
            if (failures >= MAX_FAILURES || clock() < retryAfter) return
            val aligned = position - position % DanmakuRepository.WINDOW_MS
            var start = maxOf(aligned, loaded.floorEntry(position)?.value ?: 0L)
            while (start < durationMs && start <= position + leadMs) {
                val window = try {
                    repository.window(seriesId, vid, durationMs, start, ::appendPage)
                } catch (failed: Exception) {
                    failures++
                    retryAfter = clock() + backoffMs(failures)
                    onFailure(failed)
                    return
                }
                failures = 0
                start = recordRange(start, window.nextStartMs)
            }
        } finally {
            loading.set(false)
        }
    }

    // Keep already downloaded rows even if the next page fails. The retry may repeat them.
    private fun appendPage(page: List<Danmaku>) {
        for (comment in page) {
            val key = if (comment.id.isNotEmpty()) "id:${comment.id}" else "anonymous:${comment.offsetMs}:${comment.text}"
            if (seen.add(key)) comments.add(comment)
        }
        if (timeline.size != comments.size) timeline = DanmakuTimeline(comments)
    }

    /** Merge touching ranges and skip over any already buffered tail. Only the loader writes. */
    private fun recordRange(start: Long, end: Long): Long {
        val previous = loaded.floorEntry(start)
        val from = if (previous != null && previous.value == start) previous.key else start
        val until = maxOf(end, loaded.floorEntry(end)?.value ?: end)
        loaded.subMap(from, true, end, true).clear()
        loaded[from] = until
        return until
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
