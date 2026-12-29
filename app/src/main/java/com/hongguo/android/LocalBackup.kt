// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.api.util.Json
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.roundToLong
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Import never displaces an existing title, including when the list is already at capacity. */
internal fun LibrarySnapshot.addMissingFrom(source: LibrarySnapshot): LibrarySnapshot {
    fun append(local: List<LibraryEntry>, incoming: List<LibraryEntry>): List<LibraryEntry> {
        val existing = local.mapTo(hashSetOf()) { it.card.id }
        val space = (LibraryCodec.MAX_ENTRIES - local.size).coerceAtLeast(0)
        return local + incoming.filter { existing.add(it.card.id) }.take(space)
    }
    // A favorite retains its resume point even after the user clears guest history.
    // Do not let normalization overwrite it with an older checkpoint from the backup.
    val fallback = favorites.filter { it.episodeId.isNotEmpty() }.associateBy { it.card.id }
    val incomingHistory = source.history.map { incoming ->
        fallback[incoming.card.id]?.let { saved ->
            incoming.copy(episodeId = saved.episodeId, episodeIndex = saved.episodeIndex,
                positionMs = saved.positionMs, completed = saved.completed)
        } ?: incoming
    }
    return LibraryCodec.normalize(copy(
        favorites = append(favorites, source.favorites),
        history = append(history, incomingHistory),
    ))
}

internal fun List<LocalReservation>.addMissingFrom(source: List<LocalReservation>): List<LocalReservation> {
    val existing = hashSetOf<String>()
    fun remember(item: LocalReservation) {
        existing.add(item.id)
        existing.add(item.card.id)
        existing.addAll(item.aliases)
    }
    forEach(::remember)
    val merged = toMutableList()
    for (entry in source) {
        if (entry.id in existing || entry.card.id in existing || entry.aliases.any(existing::contains)) continue
        remember(entry)
        merged.add(entry)
    }
    return merged
}

/** Explicit opt-in allowlist. Never serialize a SharedPreferences dump, account, download or search data. */
internal data class BackupSettings(
    val theme: AppThemeStyle,
    val mode: ThemeMode,
    val popup: PlaybackSpeedStyle,
    val speed: Float,
    val quality: String,
    val landscapeAspect: PlayerAspectMode,
    val portraitAspect: PlayerAspectMode,
    val framing: FeedFraming,
    val autoNext: Boolean,
    val muted: Boolean,
    val landscapeStatus: Boolean,
    val danmaku: Boolean,
    val mergeDanmaku: Boolean,
) {
    constructor(state: HongguoUiState) : this(
        state.themeStyle, state.themeMode ?: ThemeMode.SYSTEM, state.playbackSpeedStyle,
        state.playbackSpeed, state.playbackQuality, state.landscapeAspectMode, state.portraitAspectMode,
        state.feedFraming,
        state.autoPlayNext, state.defaultMuted, state.landscapeStatusAlwaysVisible,
        state.danmaku.enabled, state.danmaku.mergeDuplicates,
    )

    fun applyTo(model: HongguoViewModel) {
        model.setThemeStyle(theme)
        model.setThemeMode(mode)
        model.setPlaybackSpeedStyle(popup)
        model.setPlaybackSpeed(speed)
        model.setDefaultPlaybackQuality(quality)
        model.setPlayerAspectMode(landscapeAspect, landscape = true)
        model.setPlayerAspectMode(portraitAspect, landscape = false)
        model.setFeedFraming(framing)
        model.setAutoPlayNext(autoNext)
        model.setDefaultMuted(muted)
        model.setLandscapeStatusAlwaysVisible(landscapeStatus)
        model.setDanmaku(model.state.value.danmaku.copy(enabled = danmaku, mergeDuplicates = mergeDanmaku))
    }

    fun encode() = mapOf(
        "theme" to theme.key, "mode" to mode.key, "popup" to popup.key, "speed100" to (speed * 100).roundToLong(),
        "quality" to quality, "aspect" to landscapeAspect.key, "portraitAspect" to portraitAspect.key,
        "framing" to framing.key, "autoNext" to autoNext,
        "muted" to muted, "landscapeStatus" to landscapeStatus,
        "danmaku" to danmaku, "mergeDanmaku" to mergeDanmaku,
    )

    companion object {
        fun decode(row: Map<*, *>) = BackupSettings(
            AppThemeStyle.entries.first { it.key == row["theme"] },
            ThemeMode.entries.first { it.key == row["mode"] },
            PlaybackSpeedStyle.entries.first { it.key == row["popup"] },
            requireNotNull(normalizedPlaybackSpeed((row["speed100"] as Long) / 100f)),
            PlaybackQualities.first { it == row["quality"] },
            PlayerAspectMode.entries.first { it.key == row["aspect"] },
            PlayerAspectMode.entries.first { it.key == row["portraitAspect"] },
            FeedFraming.entries.first { it.key == row["framing"] },
            row["autoNext"] as Boolean, row["muted"] as Boolean, row["landscapeStatus"] as Boolean,
            row["danmaku"] as Boolean, row["mergeDanmaku"] as Boolean,
        )
    }
}

internal data class LocalBackup(
    val library: LibrarySnapshot,
    val reservations: List<LocalReservation>,
    val settings: BackupSettings,
    val createdAt: Long = System.currentTimeMillis(),
) {
    private fun payload(): Map<String, Any> {
        check(library.storageError == null)
        fun clean(entry: LibraryEntry): LibraryEntry {
            require(entry.episodeId.isEmpty() || identifier.matches(entry.episodeId))
            require(entry.previousEpisodeIds.all(identifier::matches))
            return entry.copy(card = entry.card.forBackup())
        }
        val guest = LibrarySnapshot(library.favorites.map(::clean), library.history.map(::clean))
        val local = LocalReservationState(entries = reservations.mergeSeries().map {
            require(it.card.firstEpisodeVid.isEmpty() || identifier.matches(it.card.firstEpisodeVid))
            it.copy(card = it.card.forBackup())
        })
        return mapOf(
            "format" to FORMAT, "version" to VERSION, "createdAt" to createdAt,
            "library" to Json.parseObject(LibraryCodec.encode(guest)),
            "reservations" to Json.parseObject(LocalReservationFile.encode(local)).getValue("entries"),
            "settings" to settings.encode(),
        )
    }

    fun encode(): ByteArray {
        val raw = Json.stringify(payload())
        require(LibraryCodec.safeNesting(raw))
        return raw.encodeToByteArray().also { require(it.size <= MAX_BYTES) }
    }

    companion object {
        private const val FORMAT = "hongguo-android-local"
        private const val VERSION = 1L
        internal const val MAX_BYTES = 8 * 1024 * 1024
        private val identifier = Regex("[A-Za-z0-9_-]{1,128}")

        // Do not carry device file paths, URL credentials or expiring signed query parameters.
        private fun DramaCard.forBackup(): DramaCard {
            require(identifier.matches(id))
            val url = cover.toHttpUrlOrNull()?.takeIf { it.isHttps && it.username.isEmpty() && it.password.isEmpty() }
            val publicCover = url?.newBuilder()?.query(null)?.fragment(null)?.build()?.toString()
                ?.takeIf { it.length <= 2048 }.orEmpty()
            return copy(cover = publicCover)
        }

        fun read(stream: InputStream): LocalBackup {
            // Providers can return an unknown or incorrect size. Enforce the limit during reading.
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                require(n > 0 && output.size() + n <= MAX_BYTES)
                output.write(buffer, 0, n)
            }
            val raw = output.toByteArray().decodeToString(throwOnInvalidSequence = true)
            require(LibraryCodec.safeNesting(raw))
            val root = Json.parseObject(raw)
            require(root["format"] == FORMAT && root["version"] == VERSION)
            val library = LibraryCodec.decodeChecked(Json.stringify(root["library"]))
            val reservations = LocalReservationFile.decode(Json.stringify(mapOf("entries" to root["reservations"])))
            // Older backups have one shared aspect. Keep it for landscape only, just like app upgrades.
            val settings = requireNotNull(Json.optObj(root["settings"]))
            if ("portraitAspect" !in settings) settings["portraitAspect"] = PlayerAspectMode.FIT.key
            val backup = LocalBackup(library, reservations.entries, BackupSettings.decode(settings), root["createdAt"] as Long)
            // The local codecs tolerate legacy and damaged rows. Refuse lossy or unexpected input here.
            require(backup.createdAt > 0 && backup.payload() == root)
            return backup
        }
    }
}
