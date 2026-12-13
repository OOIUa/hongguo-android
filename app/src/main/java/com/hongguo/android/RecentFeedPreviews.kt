package com.hongguo.android

import android.util.Log
import com.hongguo.api.service.Stream
import java.io.File
import kotlinx.coroutines.launch

/** Sources can be evicted under storage or heap pressure. The small per-card position survives until the feed resets. */
internal class RecentFeedPreviews(
    private val retain: (PreparedVideo) -> Boolean = { it.session?.retain() ?: it.path.isNotBlank() },
    private val release: (PreparedVideo) -> Unit = { releaseSessionAsync(it.session) },
    private val hasBlocks: (PreparedVideo) -> Boolean = { it.session?.hasCachedBlocks() == true },
    private val indexBytes: (PreparedVideo) -> Long = { it.session?.retainedIndexBytes() ?: 0 },
    private val indexBudgetBytes: Long = minOf(32L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8),
) {
    internal class Entry(
        val detail: DramaDetail?,
        val video: PreparedVideo,
        val positionMs: Long,
        private var onRelease: (() -> Unit)?,
    ) {
        fun release() {
            val release = onRelease ?: return
            onRelease = null
            release()
        }
    }

    private data class WatchPoint(val id: String, val index: Int, val positionMs: Long, val completed: Boolean) {
        fun sameEpisode(other: WatchPoint): Boolean = if (id.isNotBlank() && other.id.isNotBlank()) id == other.id
            else index > 0 && index == other.index
    }

    private fun LibraryEntry.watchPoint() = WatchPoint(episodeId, episodeIndex, positionMs, completed)

    private class Checkpoint(
        val owner: String?, val episodeId: String, val positionMs: Long, val history: WatchPoint?,
    ) {
        fun stillCurrent(now: WatchPoint?): Boolean = history == now || (history != null && now != null &&
            history.sameEpisode(now) && history.completed == now.completed && history.positionMs == now.positionMs)
    }

    private class Parked(
        val quality: String, val video: PreparedVideo, val detail: DramaDetail?, val checkpoint: Checkpoint,
        val weight: Long,
    ) {
        val local get() = video.path.isNotBlank() && video.session == null

        fun matches(card: DramaCard, owner: String?, requestedQuality: String, resume: LibraryEntry?): Boolean {
            if (checkpoint.owner != owner || quality != requestedQuality) return false
            val saved = checkpoint.history
            return matchesRecentFeedEpisode(card, video.episodeId, detail,
                saved?.let { LibraryEntry(card, it.id, it.index, it.positionMs, completed = it.completed) }, resume)
        }
    }

    private val checkpoints = mutableMapOf<String, Checkpoint>()
    private val sources = LinkedHashMap<String, Parked>()

    /** Returns only a position for the exact resolved episode and unchanged authoritative watch history. */
    fun checkpointPosition(cardId: String, ownerId: String?, episodeId: String, resume: LibraryEntry?): Long? =
        checkpoints[cardId]?.takeIf {
            it.owner == ownerId && it.episodeId == episodeId && it.stillCurrent(resume?.watchPoint())
        }?.positionMs

    fun remember(
        card: DramaCard, ownerId: String?, quality: String, detail: DramaDetail?, video: PreparedVideo,
        positionMs: Long, resumeAtStart: LibraryEntry?, keepMedia: Boolean = true,
    ) {
        if (detail != null && detail.id != card.id) return
        val point = Checkpoint(ownerId, video.episodeId, positionMs.coerceAtLeast(0L), resumeAtStart?.watchPoint())
        checkpoints[card.id] = point
        val previous = sources.remove(card.id)
        val retained = keepMedia && retain(video)
        previous?.let { release(it.video) }
        if (retained) {
            // Completed files already have an independent disk quota. Keep only their locator while idle.
            val catalogue = detail?.takeUnless { video.session == null && video.path.isNotBlank() }
            sources[card.id] = Parked(quality, video, catalogue, point, indexBytes(video) + catalogue.retainedBytes())
        }
        trimSources()
        if (BuildConfig.DEBUG) Log.d("FeedPreload", "recent-store card=${card.id} episode=${video.episodeId} " +
            "positionMs=${point.positionMs} retained=${card.id in sources}")
    }

    private fun trimSources() {
        var totalBytes = 0L
        val entries = sources.values.iterator()
        while (entries.hasNext()) {
            val source = entries.next()
            if (source.local || hasBlocks(source.video)) totalBytes += source.weight
            else {
                entries.remove()
                release(source.video)
            }
        }
        if (totalBytes <= indexBudgetBytes) return
        val oldest = sources.values.iterator()
        while (oldest.hasNext() && totalBytes > indexBudgetBytes) {
            val source = oldest.next()
            if (source.weight == 0L) continue
            oldest.remove()
            totalBytes -= source.weight
            release(source.video)
        }
    }

    fun contains(card: DramaCard, ownerId: String?, quality: String, resume: LibraryEntry?): Boolean {
        val source = sources[card.id] ?: return false
        if (!source.matches(card, ownerId, quality, resume)) return false
        return if (source.local) localExists(source.video) else hasBlocks(source.video)
    }

    /** Transfers one retained reference. Release the entry after the new playback slot has acquired its own. */
    fun take(card: DramaCard, ownerId: String?, quality: String, resume: LibraryEntry?): Entry? {
        val source = sources.remove(card.id) ?: return null
        val video = source.video
        if (!source.matches(card, ownerId, quality, resume) ||
            !(if (source.local) pinForPlayback(video) else hasBlocks(video))) {
            release(video)
            return null
        }
        val positionMs = checkpointPosition(card.id, ownerId, video.episodeId, resume) ?: when {
            resume == null || resume.completed -> 0L
            source.detail != null -> historyResume(source.detail.episodes, resume)?.positionMs?.coerceAtLeast(0L) ?: 0L
            else -> resume.positionMs.coerceAtLeast(0L)
        }
        val entry = Entry(source.detail, video, positionMs) {
            release(video)
            if (source.local && !video.path.startsWith("content://")) unpinLocal(video.path)
        }
        if (BuildConfig.DEBUG) Log.d("FeedPreload", "take-recent card=${card.id} episode=${video.episodeId} positionMs=${entry.positionMs}")
        return entry
    }

    fun forget(cardId: String) {
        checkpoints.remove(cardId)
        sources.remove(cardId)?.let { release(it.video) }
    }

    fun clearMedia() {
        sources.values.forEach { release(it.video) }
        sources.clear()
    }

    fun clear() {
        clearMedia()
        checkpoints.clear()
    }
}

private fun DramaDetail?.retainedBytes(): Long {
    if (this == null) return 0L
    val episodeBytes = episodes.sumOf { 96L + 2L * (it.id.length + it.title.length) }
    val castBytes = cast.sumOf { 144L + 2L * (it.id.length + it.name.length + it.role.length + it.avatar.length + it.intro.length) }
    return 256L + 2L * (id.length + title.length + cover.length + summary.length + heatText.length) + episodeBytes + castBytes
}

private fun localExists(video: PreparedVideo) = video.path.startsWith("content://") || File(video.path).isFile

private fun pinForPlayback(video: PreparedVideo): Boolean {
    if (video.path.startsWith("content://")) return true
    Stream.pin(video.path)
    if (File(video.path).isFile) return true
    unpinLocal(video.path)
    return false
}

private fun unpinLocal(path: String) { mediaCleanup.launch { Stream.unpin(path) } }

/** Frames and sources can only be restored for the episode the current feed would actually open. */
internal fun matchesRecentFeedEpisode(
    card: DramaCard, episodeId: String, detail: DramaDetail?, history: LibraryEntry?, resume: LibraryEntry?,
): Boolean {
    if (detail != null) return detail.id == card.id && detail.episodes.isNotEmpty() && previewEpisode(detail, resume).id == episodeId
    // The fast preview path may be playing before the episode catalogue has arrived.
    if (resume == null) return if (card.firstEpisodeVid.isBlank()) history == null else episodeId == card.firstEpisodeVid
    if (!resume.completed && resume.episodeId.isNotBlank()) return episodeId == resume.episodeId
    // A legacy index or completion needs the catalogue. An unchanged target can reuse the previous resolution.
    return history != null && history.episodeId == resume.episodeId && history.episodeIndex == resume.episodeIndex &&
        history.completed == resume.completed
}
