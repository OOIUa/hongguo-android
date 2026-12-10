package com.hongguo.android

import com.hongguo.account.protocol.GuessCheckpoint
import com.hongguo.account.protocol.GuessFeedClient
import com.hongguo.account.protocol.GuessFlow
import com.hongguo.api.util.Json
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/** Bounded recent series IDs and a short-lived recommendation checkpoint per hashed owner. */
internal class RecommendationHistory(
    private val directory: File,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private data class Record(val ids: List<String>, val updatedAt: Long, val checkpoint: GuessCheckpoint?)
    private data class HomeCacheRecord(val cards: List<DramaCard>, val updatedAt: Long)
    private val file = File(directory, "recommendations-v1.json")
    private val homeCacheFile = File(directory, "home-cache-v1.json")
    private var records: MutableMap<String, Record>? = null
    private var homeCache: MutableMap<String, HomeCacheRecord>? = null
    private var writable = true
    private var homeCacheWritable = true

    @Synchronized fun recent(owner: String): List<String> = load()[key(owner)]?.ids.orEmpty()

    @Synchronized fun recentCheckpoint(owner: String): GuessCheckpoint? {
        val record = load()[key(owner)] ?: return null
        val time = now()
        return record.checkpoint?.takeIf { record.updatedAt in 1..time && time - record.updatedAt < CHECKPOINT_TTL_MS }
    }

    /** Drop seen IDs and the checkpoint for one owner: the exhaustion fallback restarts a fresh round. */
    @Synchronized fun clear(owner: String) {
        load()[key(owner)] = Record(emptyList(), now(), null)
    }

    @Synchronized fun remember(owner: String, ids: List<String>, checkpoint: GuessCheckpoint? = null) {
        val current = load()
        val ownerKey = key(owner)
        current[ownerKey] = Record(normalized(current[ownerKey]?.ids.orEmpty() + ids), now(), checkpoint?.validated())
        val keep = current.entries.sortedByDescending { it.value.updatedAt }.take(8).map { it.key }.toSet()
        current.keys.retainAll(keep)
        if (!writable) return
        var temporary: File? = null
        try {
            check(directory.isDirectory || directory.mkdirs())
            temporary = File.createTempFile("recommendations-", ".tmp", directory)
            temporary.writeText(Json.stringify(current.mapValues { (_, row) ->
                buildMap {
                    put("ids", row.ids)
                    put("updated_at", row.updatedAt)
                    row.checkpoint?.let { put("checkpoint", it.toJson()) }
                }
            }))
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) { /* Optional cache: continue recommending if storage is unavailable. */ }
        finally { temporary?.delete() }
    }

    @Synchronized fun recentHomeCards(owner: String): List<DramaCard> {
        val record = loadHomeCache()[key(owner)] ?: return emptyList()
        val time = now()
        return if (record.updatedAt in 1..time && time - record.updatedAt < HOME_CACHE_TTL_MS) record.cards else emptyList()
    }

    @Synchronized fun rememberHomeCards(owner: String, cards: List<DramaCard>) {
        val cleaned = cards.asSequence()
            .filter { it.id.matches(NUMERIC_ID) && it.title.isNotBlank() }
            .distinctBy { it.id }
            .take(HOME_CACHE_LIMIT)
            .toList()
        if (cleaned.isEmpty()) return
        val current = loadHomeCache()
        val ownerKey = key(owner)
        current[ownerKey] = HomeCacheRecord(cleaned, now())
        val keep = current.entries.sortedByDescending { it.value.updatedAt }.take(8).map { it.key }.toSet()
        current.keys.retainAll(keep)
        if (!homeCacheWritable) return
        var temporary: File? = null
        try {
            check(directory.isDirectory || directory.mkdirs())
            temporary = File.createTempFile("home-cache-", ".tmp", directory)
            temporary.writeText(Json.stringify(current.mapValues { (_, row) ->
                mapOf(
                    "updated_at" to row.updatedAt,
                    "cards" to row.cards.map { card ->
                        buildMap<String, Any> {
                            put("id", card.id)
                            put("title", card.title)
                            put("cover", card.cover)
                            put("episode_cnt", card.episodeCount)
                            put("summary", card.summary)
                            if (card.firstEpisodeVid.isNotBlank()) put("vid", card.firstEpisodeVid)
                        }
                    },
                )
            }))
            Files.move(temporary.toPath(), homeCacheFile.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: Exception) { /* Optional startup cache: ignore IO failures. */ }
        finally { temporary?.delete() }
    }

    private fun loadHomeCache(): MutableMap<String, HomeCacheRecord> {
        homeCache?.let { return it }
        val loaded = linkedMapOf<String, HomeCacheRecord>()
        try {
            if (homeCacheFile.exists()) {
                require(homeCacheFile.length() <= 512 * 1024)
                val root = Json.parseObject(homeCacheFile.readText())
                require(root.size <= 8)
                root.forEach { (owner, value) ->
                    require(SHA256.matches(owner))
                    val row = Json.optObj(value) ?: error("Invalid home cache")
                    val cards = Json.optArr(row["cards"]).mapNotNull { raw ->
                        val item = Json.optObj(raw) ?: return@mapNotNull null
                        val id = Json.optStr(item["id"]).trim()
                        val title = Json.optStr(item["title"]).trim()
                        if (!id.matches(NUMERIC_ID) || title.isBlank()) return@mapNotNull null
                        val vid = Json.optStr(item["vid"]).trim().takeIf { it.matches(NUMERIC_ID) }.orEmpty()
                        DramaCard(
                            id = id,
                            title = title,
                            cover = Json.optStr(item["cover"]).trim(),
                            episodeCount = Json.optInt(item["episode_cnt"], 0).coerceAtLeast(0),
                            summary = Json.optStr(item["summary"]).trim(),
                            firstEpisodeVid = vid,
                        )
                    }.distinctBy { it.id }.take(HOME_CACHE_LIMIT)
                    loaded[owner] = HomeCacheRecord(cards, Json.optLong(row["updated_at"], 0))
                }
            }
        } catch (_: Exception) { loaded.clear(); homeCacheWritable = false }
        homeCache = loaded
        return loaded
    }

    private fun load(): MutableMap<String, Record> {
        records?.let { return it }
        val loaded = linkedMapOf<String, Record>()
        try {
            if (file.exists()) {
                require(file.length() <= 2 * 1024 * 1024)
                val root = Json.parseObject(file.readText())
                require(root.size <= 8)
                root.forEach { (owner, value) ->
                    require(SHA256.matches(owner))
                    val row = Json.optObj(value) ?: error("Invalid recommendation history")
                    loaded[owner] = Record(normalized(Json.optArr(row["ids"]).filterIsInstance<String>()),
                        Json.optLong(row["updated_at"], 0), readCheckpoint(row["checkpoint"]))
                }
            }
        } catch (_: Exception) { loaded.clear(); writable = false }
        records = loaded
        return loaded
    }

    private fun readCheckpoint(value: Any?): GuessCheckpoint? {
        val row = Json.optObj(value) ?: return null
        val session = row["session"] as? String ?: return null
        val offset = (row["offset"] as? Long)?.takeIf { it in 0..GuessFeedClient.MAX_OFFSET }?.toInt() ?: return null
        val cellId = row["cell_id"] as? String ?: return null
        val planId = row["plan_id"] as? String ?: return null
        val versionTag = row["version_tag"] as? String ?: return null
        val unsigned = row["unsigned"] as? Boolean ?: return null
        val deviceKey = row["device_key"] as? String ?: return null
        val records = row["rec_filter_info_list"] as? List<*> ?: return null
        if (records.size > MAX_FILTER_RECORDS) return null
        val raw = records.map { it as? String ?: return null }
        return GuessCheckpoint(session, offset, GuessFlow(cellId, planId, versionTag), unsigned, deviceKey, raw).validated()
    }

    private fun GuessCheckpoint.validated(): GuessCheckpoint? {
        if (session.isBlank() || session.length > MAX_TOKEN_LENGTH || session.any(Char::isISOControl) ||
            offset !in 0..GuessFeedClient.MAX_OFFSET ||
            !FLOW_ID.matches(flow.cellId) || !FLOW_ID.matches(flow.planId) ||
            flow.versionTag.length > MAX_TOKEN_LENGTH || flow.versionTag.any(Char::isISOControl) ||
            (deviceKey.isNotEmpty() && !SHA256.matches(deviceKey)) || pendingRecFilterInfo.size > MAX_FILTER_RECORDS) return null
        var filterBytes = 0
        for (raw in pendingRecFilterInfo) {
            if (raw.length > MAX_FILTER_BYTES - filterBytes) return null
            filterBytes += raw.toByteArray(Charsets.UTF_8).size
            if (filterBytes > MAX_FILTER_BYTES || runCatching { Json.optObj(Json.parse(raw)) }.getOrNull() == null) return null
        }
        return copy(pendingRecFilterInfo = pendingRecFilterInfo.toList())
    }

    private fun GuessCheckpoint.toJson() = mapOf(
        "session" to session,
        "offset" to offset,
        "cell_id" to flow.cellId,
        "plan_id" to flow.planId,
        "version_tag" to flow.versionTag,
        "unsigned" to unsigned,
        "device_key" to deviceKey,
        "rec_filter_info_list" to pendingRecFilterInfo,
    )

    private fun key(owner: String) = MessageDigest.getInstance("SHA-256").digest(owner.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

    companion object {
        const val LIMIT = 540
        private const val HOME_CACHE_LIMIT = 12
        private const val HOME_CACHE_TTL_MS = 24 * 60 * 60 * 1000L
        private const val CHECKPOINT_TTL_MS = 10 * 60 * 1000L
        private const val MAX_TOKEN_LENGTH = 4096
        private const val MAX_FILTER_RECORDS = 64
        private const val MAX_FILTER_BYTES = 16 * 1024
        private val FLOW_ID = Regex("[1-9][0-9]{0,29}")
        private val NUMERIC_ID = Regex("[0-9]{1,30}")
        private val SHA256 = Regex("[a-f0-9]{64}")

        fun normalized(ids: List<String>): List<String> = ids.asReversed().asSequence()
            .filter { it.matches(Regex("[0-9]{1,30}")) && it.any { digit -> digit != '0' } }
            .distinct().take(LIMIT).toList().asReversed()
    }
}
