// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.api.core.Safeguards
import com.hongguo.api.service.Client
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible

/** One public search page and at most one catalogue lookup per pending reservation. */
internal class ReservationLookup(
    private val release: suspend (String, String) -> Map<String, Any?>?,
    private val details: suspend (List<DramaCard>) -> Map<String, DramaDetail>,
) {
    constructor(repository: DramaRepository) : this(
        release = { id, title -> runInterruptible(Dispatchers.IO) { Client.upcomingRelease(id, title) } },
        details = repository::freshDetailsBatch,
    )

    suspend fun check(item: LocalReservation): LocalReservation {
        if (item.online || !ID.matches(item.id)) return item
        // An unavailable search result does not invalidate the saved link. Both calls use the
        // same host, so do not repeat a connection failure or proceed past an account/rate limit.
        val info = try {
            release(item.id, item.card.title)
        } catch (error: IOException) {
            if (error is UnknownHostException || error is NoRouteToHostException || error is ConnectException) throw error
            null
        } catch (_: Safeguards.UpstreamResponseError) {
            null
        }
        currentCoroutineContext().ensureActive()
        val date = (info?.get("publish_at") as? Number)?.toLong()?.takeIf { it > 0 } ?: item.publishAt
        val text = (info?.get("text") as? String)?.trim().orEmpty()
        val pending = item.copy(
            publishAt = date,
            // Let releaseLabel format a changed date if the platform omitted the new wording.
            releaseText = if (text.isNotEmpty() || date != item.publishAt) text else item.releaseText,
        )
        if (info?.get("series_conflict") == true) return pending

        // The reservation may disappear from search once released. Keep its last explicit link.
        val seriesId = (info?.get("series_id") as? String)?.takeIf(ID::matches)
            ?: item.card.id.takeIf(ID::matches) ?: item.id
        val linked = pending.copy(card = item.card.copy(id = seriesId))
        val catalogue = try {
            details(listOf(linked.card))
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            // Retain a newly discovered mapping even if the second request lost its connection.
            if (linked == item || (e !is IOException && e !is Safeguards.ApiError)) throw e
            return linked.copy(checkFailed = true)
        }
        val detail = catalogue[seriesId]?.takeIf { it.id == seriesId } ?: return linked
        val episodes = detail.episodes.filter {
            it.index > 0 && ID.matches(it.id) && it.title.trim() !in PREVIEW_LABELS
        }
        val first = episodes.minByOrNull { it.index } ?: return linked
        return linked.copy(
            online = true,
            card = linked.card.copy(
                title = detail.title.takeUnless { it.isBlank() || it == seriesId } ?: item.card.title,
                cover = detail.cover.ifBlank { item.card.cover },
                summary = detail.summary.ifBlank { item.card.summary },
                episodeCount = episodes.maxOf { it.index },
                firstEpisodeVid = first.id.takeIf { first.albumId.isEmpty() }.orEmpty(),
            ),
        )
    }

    private companion object {
        val ID = Regex("[1-9][0-9]{0,29}")
        val PREVIEW_LABELS = setOf("预告", "预告片")
    }
}
