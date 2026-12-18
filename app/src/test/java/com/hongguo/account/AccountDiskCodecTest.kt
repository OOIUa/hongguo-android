package com.hongguo.account

import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountCredentialSource
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.WebsiteProfile
import com.hongguo.api.util.Json
import com.hongguo.android.DramaCard
import com.hongguo.android.LibraryEntry
import org.junit.Assert.*
import org.junit.Test

class AccountDiskCodecTest {
    @Test fun roundTripKeepsNineteenDigitIdentityQueueAndAccountIsolation() {
        val uid = "7000000000000000001"
        val other = "7000000000000000002"
        val entry = LibraryEntry(DramaCard("7300000000000000001", "甲", "", 80, ""), "7400000000000000001", 4, 9999, 1700000000000)
        val cache = AccountCache(history = listOf(entry), favorites = listOf(entry), reservations = listOf(entry),
            reservationOnlineIds = setOf(entry.card.id),
            reservationReleaseTexts = mapOf(entry.card.id to "预计11月21日上线", "reservation:7500000000000000001" to "明天上线"), pending = mapOf(entry.card.id to PendingProgress(entry, 60000, 42)),
            favoriteAttempts = mapOf(entry.card.id to FavoriteAttempt(true, 1700000000001)), syncEnabled = true)
        val source = AccountDisk(AccountCredentials("sessionid=fixture-private", "7100000000000000001", "7200000000000000001"),
            CloudProfile(uid, "测试"), mapOf(uid to cache, other to AccountCache()), 1700000060000)
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(source))
        assertEquals(source, decoded)
        assertEquals(entry.card.id, decoded.accounts.getValue(uid).pending.keys.single())
        assertTrue(decoded.accounts.getValue(other).history.isEmpty())
        assertFalse(source.toString().contains("fixture-private"))
    }

    @Test fun opaqueBusinessIdentityAndCaseDistinctCachesRoundTripExactly() {
        val uid = "00AbC_business-Id+/="
        val other = "00abc_business-id+/="
        val entry = LibraryEntry(DramaCard("7300000000000000001", "甲", "", 80, ""),
            "7400000000000000001", 4, 9999, 1700000000000)
        val source = AccountDisk(AccountCredentials("sessionid=opaque-fixture"), CloudProfile(uid, "测试"),
            mapOf(uid to AccountCache(history = listOf(entry), hiddenFavoriteIds = setOf(entry.card.id)), other to AccountCache()))
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(source))
        assertEquals(source, decoded)
        assertEquals(uid, decoded.profile?.id)
        assertEquals(setOf(uid, other), decoded.accounts.keys)
        assertEquals(entry, decoded.accounts.getValue(uid).history.single())
        assertEquals(setOf(entry.card.id), decoded.accounts.getValue(uid).hiddenFavoriteIds)
        assertTrue(decoded.accounts.getValue(other).hiddenFavoriteIds.isEmpty())
        assertTrue(decoded.accounts.getValue(other).history.isEmpty())
    }

    @Test fun hiddenFavoritesDefaultToEmptyForOldCachesAndAcceptOnlyValidContentIdStrings() {
        val uid = "AbC_business-Id"
        val id = "7300000000000000001"
        val longId = "9".repeat(30)
        fun decode(cache: Map<String, Any>) = AccountDiskCodec.decode(Json.stringify(mapOf(
            "version" to 1, "accounts" to mapOf(uid to cache),
        ))).accounts.getValue(uid)
        val legacy = mapOf("syncEnabled" to true)
        assertEquals(AccountCache(syncEnabled = true), decode(legacy))
        val ids = listOf(id, id, longId, uid, "0", "000", "9".repeat(31), "-1", "1.2", "reservation:123", 123)
        assertEquals(setOf(id, longId), decode(legacy + ("hiddenFavoriteIds" to ids)).hiddenFavoriteIds)
    }

    @Test fun opaqueAccountKeysDoNotRelaxNumericContentKeys() {
        val uid = "AbC_business-Id"
        val numeric = "7300000000000000001"
        val cache = AccountCache(reservationOnlineIds = setOf(numeric, uid, "0"),
            favoriteAttempts = mapOf(numeric to FavoriteAttempt(true, 1), uid to FavoriteAttempt(true, 2), "0" to FavoriteAttempt(false, 3)))
        val source = AccountDisk(AccountCredentials("sessionid=opaque-fixture"), CloudProfile(uid, "测试"),
            mapOf(uid to cache, "bad key" to AccountCache(), "null" to AccountCache()))
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(source))
        assertEquals(setOf(uid), decoded.accounts.keys)
        assertEquals(setOf(numeric), decoded.accounts.getValue(uid).reservationOnlineIds)
        assertEquals(setOf(numeric), decoded.accounts.getValue(uid).favoriteAttempts.keys)
    }

    @Test fun reservationReleaseTextsKeepOnlyContentKeysAndShortText() {
        val uid = "7000000000000000001"
        val numeric = "7300000000000000001"
        val cache = AccountCache(reservationReleaseTexts = mapOf(numeric to "预计11月21日上线", "reservation:7500000000000000001" to "  明天上线 ",
            "bad" to "x", "0" to "y", "7300000000000000002" to "长".repeat(80)))
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(AccountDisk(AccountCredentials("sessionid=release-fixture"),
            CloudProfile(uid, "测试"), mapOf(uid to cache)))).accounts.getValue(uid).reservationReleaseTexts
        assertEquals(setOf(numeric, "reservation:7500000000000000001", "7300000000000000002"), decoded.keys)
        assertEquals("明天上线", decoded["reservation:7500000000000000001"])
        assertEquals(40, decoded.getValue("7300000000000000002").length)
        // Data saved before 0.7.25 has no release texts.
        val legacy = AccountDiskCodec.encode(AccountDisk(AccountCredentials("sessionid=legacy-fixture"), CloudProfile(uid, "测试"),
            mapOf(uid to AccountCache()))).replace(",\"releaseTexts\":{}", "")
        assertFalse(legacy.contains("releaseTexts"))
        assertTrue(AccountDiskCodec.decode(legacy).accounts.getValue(uid).reservationReleaseTexts.isEmpty())
    }

    @Test fun avatarAndWebsiteProfileRoundTrip() {
        val uid = "7000000000000000001"
        val source = AccountDisk(AccountCredentials("sessionid=avatar-fixture"), CloudProfile(uid, "测试", "https://p3.example/a.jpeg"))
        assertEquals(source, AccountDiskCodec.decode(AccountDiskCodec.encode(source)))
        val website = AccountDisk(websiteCredentials = AccountCredentials("sessionid=web-fixture", source = AccountCredentialSource.WEBSITE),
            websiteProfile = WebsiteProfile("果果", "https://p6.example/t.webp"))
        assertEquals(website, AccountDiskCodec.decode(AccountDiskCodec.encode(website)))
        // A website profile without its session is never kept.
        assertNull(AccountDiskCodec.decode(AccountDiskCodec.encode(website.copy(websiteCredentials = null))).websiteProfile)
    }

    @Test fun unsafeStoredAvatarIsDropped() {
        val text = AccountDiskCodec.encode(AccountDisk(AccountCredentials("sessionid=avatar-fixture"),
            CloudProfile("7000000000000000001", "测试", "javascript:alert(1)")))
        assertEquals("", AccountDiskCodec.decode(text).profile?.avatarUrl)
    }

    @Test fun partialCredentialProfileSnapshotIsRejected() {
        val result = runCatching { AccountDiskCodec.decode("{\"version\":1,\"profile\":{\"id\":\"7000000000000000001\"},\"accounts\":{}}") }
        assertTrue(result.isFailure)
    }

    @Test fun preWebsiteSnapshotStillReadsWithoutInventingAWebsiteSession() {
        val legacyCredential = """{"cookie":"sessionid=legacy-fixture","deviceId":"7100000000000000001","installId":"7200000000000000001","device":{}}"""
        val legacy = Json.stringify(mapOf("version" to 1, "credentials" to legacyCredential,
            "profile" to mapOf("id" to "7000000000000000001", "nickname" to "原账号"),
            "smsRetryAt" to 1700000060000L, "accounts" to emptyMap<String, Any>()))
        val decoded = AccountDiskCodec.decode(legacy)
        assertEquals("7000000000000000001", decoded.profile?.id)
        assertEquals("sessionid=legacy-fixture", decoded.credentials?.cookie)
        assertEquals(1700000060000L, decoded.smsRetryAt)
        assertNull(decoded.websiteCredentials)
    }

    @Test fun websiteOnlySessionRoundTripsWithoutClaimingABusinessIdentity() {
        val website = AccountCredentials("sessionid=website-private-fixture", source = AccountCredentialSource.WEBSITE)
        val source = AccountDisk(websiteCredentials = website, smsRetryAt = 1700000060000L)
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(source))
        assertEquals(source, decoded)
        assertNull(decoded.credentials)
        assertNull(decoded.profile)
        assertTrue(decoded.accounts.isEmpty())
        assertEquals(AccountCredentialSource.WEBSITE, decoded.websiteCredentials?.source)
        assertFalse(source.toString().contains("website-private-fixture"))
        assertFalse(decoded.toString().contains("website-private-fixture"))
        assertFalse(website.toString().contains("website-private-fixture"))
    }

    @Test fun pendingWebsiteSessionNeverOverwritesTheActiveAppAccount() {
        val active = AccountCredentials("sessionid=active-app-fixture", "7100000000000000001", "7200000000000000001",
            source = AccountCredentialSource.APP)
        val website = AccountCredentials("sessionid=pending-website-fixture", source = AccountCredentialSource.WEBSITE)
        val source = AccountDisk(active, CloudProfile("7000000000000000001", "原账号"),
            websiteCredentials = website)
        val decoded = AccountDiskCodec.decode(AccountDiskCodec.encode(source))
        assertEquals(active, decoded.credentials)
        assertEquals(source.profile, decoded.profile)
        assertEquals(website, decoded.websiteCredentials)
        assertFalse(decoded.toString().contains("active-app-fixture"))
        assertFalse(decoded.toString().contains("pending-website-fixture"))
    }

    @Test fun appCredentialsCannotBeEncodedOrDecodedAsVerifiedWebsiteCredentials() {
        val app = AccountCredentials("sessionid=app-private-fixture", source = AccountCredentialSource.APP)
        assertThrows(java.io.IOException::class.java) {
            AccountDiskCodec.encode(AccountDisk(websiteCredentials = app))
        }
        val encoded = Json.stringify(mapOf("version" to 1, "websiteCredentials" to app.toJson(),
            "accounts" to emptyMap<String, Any>()))
        assertThrows(java.io.IOException::class.java) { AccountDiskCodec.decode(encoded) }
    }

    @Test fun websiteFieldRequiresExplicitKnownProvenanceAndCorrectValueType() {
        val legacy = """{"cookie":"sessionid=fixture"}"""
        val unknown = """{"cookie":"sessionid=fixture","source":"UNRECOGNIZED"}"""
        for (value in listOf<Any>(legacy, unknown, mapOf("cookie" to "sessionid=fixture", "source" to "WEBSITE"))) {
            val encoded = Json.stringify(mapOf("version" to 1, "websiteCredentials" to value,
                "accounts" to emptyMap<String, Any>()))
            assertThrows(java.io.IOException::class.java) { AccountDiskCodec.decode(encoded) }
        }
    }

    @Test fun websiteSessionDoesNotRelaxTheExistingActiveCredentialProfilePairInvariant() {
        val website = AccountCredentials("sessionid=website-fixture", source = AccountCredentialSource.WEBSITE)
        for (partial in listOf(
            mapOf("profile" to mapOf("id" to "7000000000000000001")),
            mapOf("credentials" to website.toJson()),
        )) {
            val encoded = Json.stringify(mapOf("version" to 1, "websiteCredentials" to website.toJson(),
                "accounts" to emptyMap<String, Any>()) + partial)
            assertThrows(java.io.IOException::class.java) { AccountDiskCodec.decode(encoded) }
        }
    }
}
