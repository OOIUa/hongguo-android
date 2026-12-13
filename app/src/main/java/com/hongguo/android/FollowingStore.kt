package com.hongguo.android

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/** The baseline is the last known episode on joining, advanced only as new episodes are seen. */
data class FollowingEntry(
    val card: DramaCard,
    val baseline: Int,
    val updatedAt: Long,
    val serializing: Boolean? = null,
    val updateFrequency: String = "",
) {
    val newEpisodeCount: Int get() = (card.episodeCount - baseline).coerceAtLeast(0)

    fun isCaughtUp(history: LibraryEntry?): Boolean =
        history?.card?.id == card.id && history.completed &&
            card.episodeCount > 0 && history.episodeIndex >= card.episodeCount

    fun resumeLabel(history: LibraryEntry?): String {
        if (history == null || history.card.id != card.id || history.episodeIndex < 1) return "看第 1 集"
        return when {
            isCaughtUp(history) -> "回看第 ${card.episodeCount} 集"
            history.completed && history.episodeIndex < card.episodeCount -> "看第 ${history.episodeIndex + 1} 集"
            else -> "续看第 ${history.episodeIndex} 集"
        }
    }
}

/** Independent local lists. A signed-in profile never writes to the guest's list or to cloud favorites. */
internal class FollowingStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences("hongguo_following", Context.MODE_PRIVATE)
    )

    private fun key(owner: String?): String = if (owner == null) "guest" else "account_$owner"

    /** Only a missing key represents an empty list. A read failure must not trigger an empty write. */
    fun load(owner: String?): List<FollowingEntry> {
        val raw = preferences.getString(key(owner), null) ?: return emptyList()
        val rows = JSONArray(raw)
        return List(rows.length()) { index ->
            val row = rows.getJSONObject(index)
            val card = DramaCard(
                id = row.getString("id"),
                title = row.getString("title"),
                cover = row.getString("cover"),
                episodeCount = row.getInt("latest"),
                summary = row.optString("summary"),
                firstEpisodeVid = row.optString("first_video"),
                commentCount = row.optLong("comments"),
            )
            val baseline = row.getInt("baseline")
            require(card.id.isNotBlank() && card.episodeCount >= 0 && baseline >= 0)
            FollowingEntry(card, baseline, row.getLong("updated"), row.opt("serializing") as? Boolean,
                row.optString("update_frequency"))
        }.distinctBy { it.card.id }
    }

    /** Called on the library persistence dispatcher so the caller can surface a failed commit. */
    @SuppressLint("UseKtx", "ApplySharedPref") // Both alternatives discard the result needed for retry.
    fun save(owner: String?, entries: List<FollowingEntry>): Boolean = try {
        val rows = JSONArray()
        for (entry in entries.distinctBy { it.card.id }) {
            val card = entry.card
            require(card.id.isNotBlank() && card.episodeCount >= 0 && entry.baseline >= 0)
            rows.put(JSONObject().apply {
                put("id", card.id)
                put("title", card.title.take(256))
                put("cover", card.cover.take(2048))
                put("latest", card.episodeCount)
                put("summary", card.summary.take(4000))
                put("first_video", card.firstEpisodeVid)
                put("comments", card.commentCount)
                put("baseline", entry.baseline)
                put("updated", entry.updatedAt)
                entry.serializing?.let { put("serializing", it) }
                put("update_frequency", entry.updateFrequency)
            })
        }
        preferences.edit().putString(key(owner), rows.toString()).commit()
    } catch (_: Exception) {
        false
    }
}
