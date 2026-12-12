package com.hongguo.android

import android.util.Log
import com.hongguo.api.service.ProgressiveMedia
import kotlinx.coroutines.CoroutineScope

/** Home previews and speculative loads must resolve completed and legacy history identically. */
internal fun previewEpisode(detail: DramaDetail, resume: LibraryEntry?): Episode {
    val index = resume?.let { historyResume(detail.episodes, it)?.episodePosition } ?: 0
    return detail.episodes[index]
}

/** Main-thread owner of the last two recommendations. Claiming removes the slot before suspending. */
internal class RecommendationPreloads(
    private val scope: CoroutineScope,
    private val details: suspend (DramaCard) -> DramaDetail,
    private val prepare: suspend (Episode, String, String) -> PreparedVideo,
    private val warm: suspend (PreparedVideo, Long, (ProgressiveMedia.Reader?) -> Unit) -> Unit,
    private val release: (PreparedVideo) -> Unit,
    private val checkpointPosition: (String, String?, String, LibraryEntry?) -> Long? = { _, _, _, _ -> null },
) {
    private class Slot(
        val card: DramaCard, val owner: String?, val quality: String,
        val resume: LibraryEntry?, val source: EpisodePreload,
    ) {
        var detail: DramaDetail? = null
        var episodeId: String? = null

        fun matches(newResume: LibraryEntry?): Boolean {
            val catalogue = detail
            return if (catalogue != null) previewEpisode(catalogue, newResume).id == episodeId
            else resume?.episodeId == newResume?.episodeId && resume?.episodeIndex == newResume?.episodeIndex &&
                resume?.completed == newResume?.completed
        }

        fun log(event: String) {
            if (BuildConfig.DEBUG) Log.d("FeedPreload", "$event card=${card.id} episode=${episodeId.orEmpty()}")
        }
    }

    private val slots = LinkedHashMap<String, Slot>()

    fun request(card: DramaCard, owner: String?, quality: String, resume: LibraryEntry?) {
        slots.remove(card.id)?.let { old ->
            if (old.owner == owner && old.quality == quality && old.matches(resume)) {
                slots[card.id] = old
                return
            }
            old.source.discard()
        }
        if (slots.size == 2) slots.remove(slots.keys.first())?.source?.discard()
        val slot = Slot(card, owner, quality, resume, EpisodePreload(card.id, release))
        slots[card.id] = slot
        var position = 0L
        slot.source.start(scope, prepare = {
            val catalogue = details(card)
            val episode = previewEpisode(catalogue, resume)
            slot.detail = catalogue
            slot.episodeId = episode.id
            position = checkpointPosition(card.id, owner, episode.id, resume)
                ?: resume?.let { historyResume(catalogue.episodes, it)?.positionMs } ?: 0L
            slot.log("start")
            prepare(episode, card.id, quality)
        }, onReady = {
            slot.log("ready")
            false
        }, onUnavailable = {
            if (slots.remove(card.id, slot)) slot.log("discard-unavailable")
        }, warm = { video, onReader ->
            warm(video, position, onReader)
            slot.log("warm")
        })
    }

    fun cachedDetail(cardId: String, owner: String?): DramaDetail? = slots[cardId]?.takeIf { it.owner == owner }?.detail

    suspend fun takePreview(card: DramaCard, owner: String?, quality: String, resume: LibraryEntry?): Pair<DramaDetail, PreparedVideo>? {
        val slot = slots[card.id] ?: return null
        if (slot.owner != owner || slot.quality != quality || !slot.matches(resume)) return null
        val video = consume(slot) ?: return null
        return checkNotNull(slot.detail) to video
    }

    suspend fun takeEpisode(detail: DramaDetail, episode: Episode, owner: String?, quality: String): PreparedVideo? {
        val slot = slots[detail.id] ?: return null
        if (slot.owner != owner || slot.quality != quality || previewEpisode(detail, slot.resume).id != episode.id) return null
        val video = consume(slot) ?: return null
        if (video.episodeId == episode.id) return video
        release(video)
        return null
    }

    private suspend fun consume(slot: Slot): PreparedVideo? {
        slots.remove(slot.card.id)
        slot.source.takeReady()?.let {
            slot.log("take-ready")
            return it
        }
        slot.log("take-inflight")
        return slot.source.awaitVideo().also { if (it == null) slot.log("fallback") }
    }

    fun clear(keepCardId: String? = null) {
        val iterator = slots.entries.iterator()
        while (iterator.hasNext()) {
            val (id, slot) = iterator.next()
            if (id != keepCardId) {
                iterator.remove()
                slot.source.discard()
            }
        }
    }
}
