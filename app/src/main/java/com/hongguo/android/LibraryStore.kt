package com.hongguo.android

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.WeakHashMap

/** Guest and account histories have separate snapshots. Each snapshot has one observable state across store instances. */
class LibraryStore internal constructor(
    private val preferences: SharedPreferences,
    private val snapshotKey: String = SNAPSHOT_KEY,
    loadImmediately: Boolean = true,
) {
    constructor(context: Context) : this(context, loadImmediately = true)
    internal constructor(context: Context, loadImmediately: Boolean) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE),
        loadImmediately = loadImmediately,
    )
    private val mutableState: MutableStateFlow<LibrarySnapshot>
    val state: StateFlow<LibrarySnapshot>
    private val accountStores = mutableMapOf<String, LibraryStore>()
    @Volatile private var loaded = false

    init {
        synchronized(LOCK) {
            mutableState = STATES.getOrPut(preferences) { mutableMapOf() }
                .getOrPut(snapshotKey) { MutableStateFlow(LibrarySnapshot()) }
        }
        state = mutableState.asStateFlow()
        if (loadImmediately) reload()
    }

    fun reload() = synchronized(LOCK) { reloadLocked() }

    private fun reloadLocked() {
        try { mutableState.value = LibraryCodec.decodeChecked(preferences.getString(snapshotKey, null)) }
        catch (_: Exception) {
            mutableState.value = mutableState.value.copy(storageError = "本机片单读取失败，原数据已保留，已暂停写入。请稍后重试读取。")
        } finally {
            loaded = true
        }
    }

    /** Called on the device store with a stable profile ID, independently of the session's upload generation. */
    fun forHistoryOwner(ownerId: String?): LibraryStore {
        if (ownerId == null) return this
        return synchronized(LOCK) {
            accountStores.getOrPut(ownerId) { LibraryStore(preferences, "account_history_$ownerId") }
        }
    }

    fun toggleFavorite(card: DramaCard) = change { LibraryCodec.toggleFavorite(it, card, System.currentTimeMillis()) }
    fun removeFavorite(id: String) = change { snapshot ->
        snapshot.copy(favorites = snapshot.favorites.filterNot { it.card.id == id })
    }

    /** Call only after a real rendered first frame, never after selecting/preparing an episode. */
    fun recordPlayback(card: DramaCard, episodeId: String, episodeIndex: Int, positionMs: Long) =
        change { LibraryCodec.recordPlayback(it, card, episodeId, episodeIndex, positionMs, System.currentTimeMillis()) }

    /** Updates only matching existing episodes; does not resurrect a deleted history entry. */
    fun updatePosition(card: DramaCard, episodeId: String, episodeIndex: Int, positionMs: Long, completed: Boolean = false) =
        change { LibraryCodec.updatePosition(it, card, episodeId, episodeIndex, positionMs, System.currentTimeMillis(), completed) }

    fun deleteHistory(id: String) = change { LibraryCodec.deleteHistory(it, id) }
    fun clearHistory() = change(LibraryCodec::clearHistory)
    fun deleteHistory(entry: LibraryEntry) = change {
        if (snapshotKey == SNAPSHOT_KEY) LibraryCodec.deleteHistory(it, entry.card.id)
        else LibraryCodec.hideHistory(it, entry, System.currentTimeMillis())
    }
    fun clearHistory(visible: List<LibraryEntry>) = change {
        if (snapshotKey == SNAPSHOT_KEY) LibraryCodec.clearHistory(it)
        else LibraryCodec.hideAllHistory(it, visible, System.currentTimeMillis())
    }
    fun clearFavorites() = change(LibraryCodec::clearFavorites)
    fun refreshCard(card: DramaCard) = change { LibraryCodec.refreshCard(it, card) }

    /** Backups must never use a signed-in profile's history or the combined display list. */
    internal fun deviceForBackup(): LibrarySnapshot = synchronized(LOCK) {
        check(snapshotKey == SNAPSHOT_KEY)
        if (!loaded) reloadLocked()
        mutableState.value.also { check(it.storageError == null) }
    }

    internal fun restoreMissing(incoming: LibrarySnapshot): Pair<Int, Int> = synchronized(LOCK) {
        val current = deviceForBackup()
        val next = current.addMissingFrom(incoming)
        if (next != current) {
            val json = LibraryCodec.encodeNormalized(next)
            LibraryCodec.decodeChecked(json) // Ensure the merged file is still within the reader's limits.
            check(preferences.edit().putString(snapshotKey, json).commit())
            mutableState.value = next
        }
        (next.favorites.size - current.favorites.size) to (next.history.size - current.history.size)
    }

    private fun change(transform: (LibrarySnapshot) -> LibrarySnapshot) {
        synchronized(LOCK) {
            if (!loaded) reloadLocked()
            val current = mutableState.value
            if (current.storageError != null) return
            var next = transform(current)
            if (next == current) return
            // Preserve checkpoints and favorites ahead of optional marks when approaching the reader's limit.
            var json = LibraryCodec.encodeNormalized(next)
            while (json.length > LibraryCodec.MAX_JSON_CHARS && next.history.any { it.previousEpisodeIds.isNotEmpty() }) {
                next = next.copy(history = next.history.map {
                    it.copy(previousEpisodeIds = it.previousEpisodeIds.take(it.previousEpisodeIds.size / 2))
                })
                json = LibraryCodec.encodeNormalized(next)
            }
            if (json.length > LibraryCodec.MAX_JSON_CHARS) {
                mutableState.value = current.copy(storageError = "本机片单过大，原数据已保留。请稍后重试读取。")
                return
            }
            // One preference value commits both lists together; apply updates its memory synchronously.
            preferences.edit().putString(snapshotKey, json).apply()
            mutableState.value = next
        }
    }

    companion object {
        internal const val PREFERENCES = "hongguo_library"
        internal const val SNAPSHOT_KEY = "snapshot"
        private val LOCK = Any()
        private val STATES = WeakHashMap<SharedPreferences, MutableMap<String, MutableStateFlow<LibrarySnapshot>>>()
    }
}
