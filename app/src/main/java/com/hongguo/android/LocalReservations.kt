// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.util.AtomicFile
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.protocol.validIdentifier
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException

/** id is the immutable reservation number. The playable series can acquire a different id. */
internal data class LocalReservation(
    val id: String,
    val card: DramaCard,
    val releaseText: String = "",
    val publishAt: Long = 0L,
    val online: Boolean = false,
    val checkedAt: Long = 0L,
    val checkFailed: Boolean = false,
    val aliases: Set<String> = emptySet(),
)

/** Two reservation numbers can resolve to one series after a catalogue refresh. */
internal fun List<LocalReservation>.mergeSeries(): List<LocalReservation> {
    val result = linkedMapOf<String, LocalReservation>()
    for (item in this) {
        val existing = result[item.card.id]
        result[item.card.id] = if (existing == null) item else {
            val best = if (existing.online || !item.online) existing else item
            val aliases = existing.aliases + item.aliases + existing.id + item.id
            best.copy(aliases = aliases - best.id)
        }
    }
    return result.values.toList()
}

internal data class LocalReservationState(
    val entries: List<LocalReservation> = emptyList(),
    val remindersEnabled: Boolean = false,
    val ready: Boolean = false,
    val refreshing: Boolean = false,
    val error: String? = null,
)

internal interface LocalReservationStorage {
    fun read(): LocalReservationState
    fun write(state: LocalReservationState)
}

/** Device-wide list, independent of account logout, cloud sync and library cleanup. */
internal class LocalReservationFile(private val path: File) : LocalReservationStorage {
    private val file = AtomicFile(path)

    override fun read(): LocalReservationState {
        val bytes = try {
            file.readFully()
        } catch (e: FileNotFoundException) {
            if (path.exists()) throw e
            return LocalReservationState(ready = true)
        }
        return decode(bytes.toString(Charsets.UTF_8))
    }

    override fun write(state: LocalReservationState) {
        val bytes = encode(state).toByteArray(Charsets.UTF_8)
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    companion object {
        fun encode(state: LocalReservationState): String {
            val rows = JSONArray()
            for (entry in state.entries) {
                val card = entry.card
                rows.put(JSONObject().put("id", entry.id).put("series", card.id)
                    .put("title", card.title.take(256)).put("cover", card.cover.take(2048))
                    .put("episodes", card.episodeCount).put("summary", card.summary.take(4000))
                    .put("firstVideo", card.firstEpisodeVid)
                    .put("release", entry.releaseText.take(100)).put("publishAt", entry.publishAt)
                    .put("online", entry.online).put("checkedAt", entry.checkedAt)
                    .put("checkFailed", entry.checkFailed).put("aliases", JSONArray(entry.aliases)))
            }
            return JSONObject().put("reminders", state.remindersEnabled).put("entries", rows).toString()
        }

        fun decode(raw: String): LocalReservationState {
            val json = JSONObject(raw)
            val rows = json.getJSONArray("entries")
            val items = List(rows.length()) { index ->
                val row = rows.getJSONObject(index)
                val id = row.getString("id")
                val card = DramaCard(row.getString("series"), row.getString("title"), row.optString("cover"),
                    row.optInt("episodes"), row.optString("summary"), row.optString("firstVideo"))
                require(validIdentifier(id) && validIdentifier(card.id) && card.title.isNotBlank())
                val aliases = row.optJSONArray("aliases")
                val ids = if (aliases == null) emptySet() else
                    (0 until aliases.length()).map { aliases.getString(it) }.filter(::validIdentifier).toSet()
                LocalReservation(id, card, row.optString("release"), row.optLong("publishAt"),
                    row.getBoolean("online"), row.optLong("checkedAt"), row.optBoolean("checkFailed"), ids)
            }
            return LocalReservationState(items.distinctBy { it.id }.mergeSeries(), json.optBoolean("reminders"), ready = true)
        }
    }
}

/** Build a display-only shelf. The account cache and the arguments for its writes remain untouched. */
internal fun AccountState.withDeviceReservations(device: List<LocalReservation>): AccountState {
    val signedIn = sessionStatus == AccountSessionStatus.LOGGED_IN
    val cloud = if (signedIn) reservations else emptyList()
    val byId = linkedMapOf<String, LibraryEntry>()
    for (entry in cloud) {
        byId[entry.card.id.removePrefix("reservation:")] = entry
        reservationItemIds[entry.card.id]?.let { byId[it] = entry }
    }
    val items = linkedMapOf<String, LibraryEntry>()
    val online = mutableSetOf<String>()
    val aliases = mutableMapOf<String, String>()
    val labels = mutableMapOf<String, String>()
    val localIds = mutableMapOf<String, String>()
    val originals = mutableMapOf<String, DramaCard>()
    val localAliases = mutableMapOf<String, String>()
    val matched = mutableSetOf<String>()
    for (record in device) {
        val remote = byId[record.id] ?: byId[record.card.id] ?: record.aliases.firstNotNullOfOrNull { byId[it] }
        val remoteId = remote?.card?.id
        val released = remoteId != null && remoteId in reservationOnlineIds
        val display = when {
            remote != null && (released || !record.online) -> remote.card
            record.online -> record.card
            else -> record.card.copy(id = "reservation:" + record.card.id)
        }
        val key = display.id
        if (remoteId != null) {
            matched.add(remoteId)
            originals[key] = remote.card
            reservationItemIds[remoteId]?.let { aliases[key] = it }
        }
        val date = remote?.updatedAt?.takeIf { it > 0 } ?: record.publishAt
        items[key] = LibraryEntry(display, updatedAt = date)
        localIds[key] = record.id
        localAliases[record.card.id] = key
        for (alias in record.aliases) localAliases[alias] = key
        if (released || record.online) online.add(key)
        else labels[key] = remoteId?.let { reservationReleaseTexts[it] }.orEmpty().ifBlank { record.releaseText }
    }
    for (entry in cloud) {
        val key = entry.card.id
        if (key in matched) continue
        items[key] = entry
        if (key in reservationOnlineIds) online.add(key)
        reservationItemIds[key]?.let { aliases[key] = it }
        reservationReleaseTexts[key]?.let { labels[key] = it }
    }
    return copy(reservations = items.values.toList(), reservationOnlineIds = online, reservationItemIds = aliases,
        reservationReleaseTexts = labels, localReservationIds = localIds, cloudReservationCards = originals,
        localReservationAliases = localAliases,
        reservationsError = if (signedIn) reservationsError else null)
}
