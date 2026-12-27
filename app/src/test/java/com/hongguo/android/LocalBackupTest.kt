// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.api.util.Json
import org.junit.Assert.*
import org.junit.Test

class LocalBackupTest {
    private val card = DramaCard("99887766554433221133", "测试 🍊", "https://example.com/cover.jpg", 8, "简介")
    private val row = LibraryEntry(card, "12121212121212121212", 4, 127_400L, 9988, completed = true)
    private val entry = LocalReservation("15", card.copy(firstEpisodeVid = row.episodeId),
        releaseText = "已上线", online = true, aliases = setOf("12", "18"))
    private val settings = BackupSettings(HongguoUiState(themeMode = ThemeMode.DARK,
        playbackSpeed = 1.37f, playbackQuality = "720p", defaultMuted = true, landscapeStatusAlwaysVisible = true))
    private val backup = LocalBackup(LibrarySnapshot(listOf(row), listOf(row)), listOf(entry), settings)

    @Test fun versionedBackupRestoresExactIdsCheckpointsAliasesAndSettings() {
        assertEquals(backup, LocalBackup.read(backup.encode().inputStream()))
        val empty = LocalBackup(LibrarySnapshot(), emptyList(), settings)
        assertEquals(empty, LocalBackup.read(empty.encode().inputStream()))
    }

    @Test fun aspectChoicesRoundTripIndependentlyAndLegacyZoomOnlyAppliesInLandscape() {
        val source = backup.copy(settings = BackupSettings(HongguoUiState(
            landscapeAspectMode = PlayerAspectMode.ZOOM, portraitAspectMode = PlayerAspectMode.FILL,
        )))
        val bytes = source.encode()
        assertEquals(source, LocalBackup.read(bytes.inputStream()))
        val root = Json.parseObject(bytes.decodeToString())
        val encoded = requireNotNull(Json.optObj(root["settings"]))
        assertEquals("zoom", encoded["aspect"])
        assertEquals("fill", encoded.remove("portraitAspect"))
        val legacy = LocalBackup.read(Json.stringify(root).byteInputStream())
        assertEquals(source.copy(settings = source.settings.copy(portraitAspect = PlayerAspectMode.FIT)), legacy)
    }

    @Test fun excludesPathsUrlSecretsAccountAndSearchMetadata() {
        val local = row.copy(card = card.copy(cover = "content://hidden/phone/path"))
        val other = row.copy(card = card.copy(cover = "https://example.com/cover.jpg?token=hidden#secret"))
        val device = LibrarySnapshot(listOf(local), listOf(other), historyHiddenThrough = mapOf("hidden" to 3),
            historyClearedThrough = 800L)
        val prefs = BackupSettings(HongguoUiState(historyOwnerId = "hidden", searchHistory = listOf("secret"),
            favorites = listOf(row.copy(card = card.copy(title = "private")))))
        val backup = LocalBackup(device, listOf(entry.copy(card = card.copy(cover = "https://hidden:p@host/test"))), prefs)
        val bytes = backup.encode()
        val json = bytes.decodeToString()
        for (text in listOf("hidden", "secret", "private", "content://", "token", "history_cleared_through")) {
            assertFalse(json.contains(text))
        }
        val decoded = LocalBackup.read(bytes.inputStream())
        assertEquals("", decoded.library.favorites.single().card.cover)
        assertEquals(card.cover, decoded.library.history.single().card.cover)
        assertEquals("", decoded.reservations.single().card.cover)
    }

    @Test fun malformedOversizedOrLossyInputCannotBecomeAnImport() {
        val json = backup.encode().decodeToString()
        val root = Json.parseObject(json)
        val examples = listOf(
            "not-json", "{}", json.dropLast(1), "[".repeat(100) + "]".repeat(100),
            Json.stringify(root + ("version" to 2)),
            Json.stringify(root + ("reservations" to listOf(mapOf("id" to "1")))),
            Json.stringify(root + ("library" to mapOf("history" to listOf("not a row")))),
            Json.stringify(root + ("settings" to (settings.encode() + ("portraitAspect" to "unknown")))),
            Json.stringify(root + ("settings" to (settings.encode() + ("portraitAspect" to null)))),
            Json.stringify(root + ("settings" to (settings.encode() - "portraitAspect" + ("unexpected" to true)))),
            json.replace("720p", "unrecognized"),
            json.replace("https://example.com/cover.jpg", "file:///data/private.png"),
            json.replace(row.episodeId, "../bad-path"),
        )
        for (invalid in examples) assertThrows(Exception::class.java) { LocalBackup.read(invalid.byteInputStream()) }
        assertThrows(Exception::class.java) { LocalBackup.read(ByteArray(LocalBackup.MAX_BYTES + 1).inputStream()) }
        assertThrows(Exception::class.java) { LocalBackup.read(byteArrayOf(0x80.toByte()).inputStream()) }
    }

    @Test fun mergeNeverReplacesExistingProgressOrEvictsAnOlderEntryAtCapacity() {
        val existing = row.copy(episodeId = "777", episodeIndex = 2, positionMs = 3_000L, completed = false, updatedAt = 1)
        val history = (1 until LibraryCodec.MAX_ENTRIES).map { existing.copy(card = card.copy(id = it.toString())) }
        val device = LibrarySnapshot(listOf(existing), history + existing)
        val incoming = row.copy(card = card.copy(id = "300"))
        val source = LibrarySnapshot(listOf(incoming, row), listOf(incoming, row))
        val merged = device.addMissingFrom(source)
        assertEquals(device.history, merged.history)
        assertEquals(listOf(incoming, existing), merged.favorites)
        assertEquals(merged, merged.addMissingFrom(source))
    }

    @Test fun reservationSeriesNumbersAndAliasesBlockDuplicateImports() {
        val own = entry.copy(online = false)
        val more = entry.copy(id = "23", card = card.copy(id = "24"), aliases = emptySet())
        val source = listOf(entry, more.copy(id = "12"), more.copy(id = "30", aliases = setOf("15")),
            more, more.copy(id = "25"))
        val result = listOf(own).addMissingFrom(source)
        assertEquals(listOf(own, more), result)
        assertSame(own, result.first())
        assertEquals(result, result.addMissingFrom(source))
    }

    @Test fun restoringClearedHistoryCannotRewindAFavoriteCheckpoint() {
        val current = row.copy(episodeId = "123", episodeIndex = 7, positionMs = 70_000L, completed = false)
        val merged = LibrarySnapshot(favorites = listOf(current)).addMissingFrom(backup.library)
        assertEquals(current, merged.favorites.single())
        assertEquals(current, merged.history.single())
    }
}
