package com.hongguo.android

import android.os.SystemClock
import com.hongguo.account.protocol.FollowingProtocol
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** An album ID or its children cannot be submitted as a direct series follow. */
internal fun DramaDetail.supportsAccountFollowing() = FollowingProtocol.supports(id) &&
    episodes.isNotEmpty() && episodes.none { it.albumId.isNotEmpty() }

/** The announced total can include episodes which aren't available for playback yet. */
internal fun DramaDetail.followCard() = DramaCard(
    id, title, cover, episodes.maxOfOrNull { it.index }?.takeIf { it > 0 } ?: episodes.size,
    summary, firstEpisodeVid = episodes.firstOrNull()?.takeIf { it.albumId.isEmpty() }?.id.orEmpty(),
    score = score, studio = studio,
)

internal fun FollowingEntry.withDetail(detail: DramaDetail, now: Long): FollowingEntry {
    if (detail.id != card.id || detail.episodes.isEmpty()) return this
    val next = detail.followCard()
    // A partial catalogue must not erase the high-water mark or generate a second alert on recovery.
    if (next.episodeCount < card.episodeCount) return this
    return copy(
        card = next.copy(
            title = next.title.takeUnless { it.isBlank() || it == card.id } ?: card.title,
            cover = next.cover.ifBlank { card.cover },
            summary = next.summary.ifBlank { card.summary },
            score = next.score ?: card.score,
            studio = next.studio.ifBlank { card.studio },
            firstEpisodeVid = if (detail.episodes.first().albumId.isNotEmpty()) ""
                else next.firstEpisodeVid.ifBlank { card.firstEpisodeVid },
        ),
        updatedAt = if (next.episodeCount > card.episodeCount) now else updatedAt,
        serializing = detail.serializing ?: serializing,
        updateFrequency = if (detail.serializing == false) "" else detail.updateFrequency.ifBlank { updateFrequency },
    )
}

internal fun FollowingEntry.withHistory(history: LibraryEntry?): FollowingEntry {
    if (history == null || history.card.id != card.id || history.episodeIndex <= baseline) return this
    val seen = history.episodeIndex.coerceAtMost(card.episodeCount)
    return if (seen > baseline) copy(baseline = seen) else this
}

internal fun HongguoUiState.restoringFollowing(ownerId: String?, removed: List<FollowingEntry>): List<FollowingEntry> {
    if (!followingReady || historyOwnerId != ownerId || removed.isEmpty()) return following
    // A new follow while the undo prompt was visible owns its own baseline and timestamps.
    return (following + removed).distinctBy { it.card.id }
}

/** All list mutations run on main. The same serial queue persists changes and loads the next profile. */
internal class FollowingController(
    private val scope: CoroutineScope,
    private val state: MutableStateFlow<HongguoUiState>,
    private val store: FollowingStore,
    private val repository: DramaRepository,
    private val currentOwner: () -> String?,
) {
    private var owner: String? = null
    private var reading: Job? = null
    private var refreshing: Job? = null
    private var checkedAt: Long? = null
    private var generation = 0L
    private var refreshError: String? = null

    // Keep only the newest uncommitted snapshot per profile, including removal of the last show.
    private class PendingSave(val entries: List<FollowingEntry>, var failed: Boolean = false)
    private val pending = mutableMapOf<String?, PendingSave>()

    private fun errorMessage(): String? =
        if (pending[owner]?.failed == true) "追更记录保存失败，请重试" else refreshError

    fun switchOwner(id: String?) {
        owner = id
        val session = ++generation
        reading?.cancel()
        refreshing?.cancel()
        checkedAt = null
        refreshError = null
        state.update { it.copy(following = emptyList(), followingReady = false, followingRefreshing = false, followingError = null) }
        reading = scope.launch {
            try {
                val list = pending[id]?.entries ?: libraryPersistence.async { store.load(id) }.await()
                if (session != generation || id != currentOwner()) return@launch
                state.update { it.copy(following = list, followingReady = true, followingError = errorMessage()) }
                markWatched(state.value.history)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (session == generation && id == currentOwner()) {
                    state.update { it.copy(followingError = "追更记录读取失败，请重试") }
                }
            }
        }
    }

    private fun active() = state.value.followingReady && state.value.historyOwnerId == owner && owner == currentOwner()

    private fun replace(entries: List<FollowingEntry>) {
        if (!active() || state.value.following == entries) return
        val ordered = entries.sortedByDescending { it.updatedAt }
        if (ordered.isEmpty()) refreshError = null
        state.update { it.copy(following = ordered, followingError = errorMessage()) }
        save(ordered)
    }

    private fun save(entries: List<FollowingEntry>) {
        val target = owner
        val write = PendingSave(entries)
        pending[target] = write
        val result = libraryPersistence.async { store.save(target, entries) }
        scope.launch {
            val saved = result.await()
            if (pending[target] !== write) return@launch
            if (saved) pending.remove(target) else write.failed = true
            if (owner == target && currentOwner() == target && state.value.followingReady) {
                state.update { it.copy(followingError = errorMessage()) }
            }
        }
    }

    fun set(detail: DramaDetail, enabled: Boolean) {
        if (!active()) return
        val entries = state.value.following
        if (entries.any { it.card.id == detail.id } == enabled) return
        if (!enabled) {
            remove(setOf(detail.id))
        } else if (detail.serializing == true && detail.episodes.isNotEmpty()) {
            val card = detail.followCard()
            replace(listOf(FollowingEntry(card, card.episodeCount, System.currentTimeMillis(), true, detail.updateFrequency)) + entries)
        }
    }

    fun remove(ids: Set<String>) = replace(state.value.following.filterNot { it.card.id in ids })

    fun restore(ownerId: String?, entries: List<FollowingEntry>) =
        replace(state.value.restoringFollowing(ownerId, entries))

    fun markWatched(history: List<LibraryEntry>) {
        if (!active() || state.value.following.isEmpty()) return
        val watched = history.associateBy { it.card.id }
        replace(state.value.following.map { it.withHistory(watched[it.card.id]) })
    }

    fun updateDetail(detail: DramaDetail) {
        if (!active() || state.value.following.none { it.card.id == detail.id }) return
        val history = state.value.history.firstOrNull { it.card.id == detail.id }
        replace(state.value.following.map {
            if (it.card.id == detail.id) it.withDetail(detail, System.currentTimeMillis()).withHistory(history) else it
        })
    }

    fun refresh(force: Boolean) {
        if (!state.value.followingReady && force && reading?.isActive != true) {
            switchOwner(currentOwner())
            return
        }
        if (!active()) return
        if (force && pending[owner]?.failed == true) save(state.value.following)
        if (refreshing?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (!force && checkedAt?.let { now - it < 10 * 60_000L } == true) return
        val cards = state.value.following.filter { it.serializing != false || force }.map { it.card }
        if (cards.isEmpty()) return
        val session = generation
        checkedAt = now
        refreshError = null
        state.update { it.copy(followingRefreshing = true, followingError = errorMessage()) }
        refreshing = scope.launch {
            try {
                val details = try {
                    repository.refreshedDetails(cards)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyMap()
                }
                if (!active() || session != generation) return@launch
                val watched = state.value.history.associateBy { it.card.id }
                val time = System.currentTimeMillis()
                // Merge into the current list so a removal during the request stays removed.
                replace(state.value.following.map { entry ->
                    val detail = details[entry.card.id] ?: return@map entry
                    entry.withDetail(detail, time).withHistory(watched[entry.card.id])
                })
                val failed = cards.mapNotNullTo(mutableSetOf()) { it.id.takeUnless(details::containsKey) }
                if (state.value.following.any { it.card.id in failed }) {
                    refreshError = "部分剧集未能刷新，已保留上次记录"
                }
            } finally {
                if (session == generation) {
                    state.update { it.copy(followingRefreshing = false, followingError = errorMessage()) }
                }
            }
        }
    }
}
