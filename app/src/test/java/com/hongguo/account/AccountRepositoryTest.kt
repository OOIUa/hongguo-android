package com.hongguo.account

import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountCredentialSource
import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.WebsiteProfile
import com.hongguo.account.protocol.AccountVerificationStage
import com.hongguo.account.protocol.CloudFavorite
import com.hongguo.account.protocol.FavoriteShelf
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.CloudProgress
import com.hongguo.account.protocol.CloudReservation
import com.hongguo.account.protocol.FavoriteFolder
import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.PhoneLogin
import com.hongguo.account.protocol.ReservationOrigin
import com.hongguo.account.protocol.Series
import com.hongguo.account.protocol.WebLogin
import com.hongguo.android.DramaCard
import com.hongguo.android.LibraryEntry
import kotlinx.coroutines.async
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class AccountRepositoryTest {
    private val uid = "7000000000000000001"
    private val series = Series("7300000000000000001", "测试短剧", "https://example.invalid/cover", "简介", "全 80 集")
    private val card = DramaCard(series.id, series.title, series.cover, 80, series.description)
    private val entry get() = LibraryEntry(card, "7400000000000000001", 3, 12000, 1700000000000)
    private val credentials = AccountCredentials("sessionid=test-private-fixture", "7100000000000000001", "7200000000000000001")

    private class MemoryStore(var value: AccountDisk = AccountDisk()) : AccountPersistence {
        var writes = 0
        var failSave = false
        var failLoad = false
        var failErase = false
        var erases = 0
        var onLoad: (() -> Unit)? = null
        override fun load(): AccountDisk {
            onLoad?.invoke()
            if (failLoad) throw IOException("fixture")
            return value
        }
        override fun save(value: AccountDisk) {
            if (failSave) throw IOException("fixture")
            this.value = value; writes++
        }
        override fun erase() {
            if (failErase) throw IOException("fixture")
            value = AccountDisk(); erases++
        }
    }

    private inner class Gateway : AccountGateway {
        var readHistoryValue = emptyList<CloudProgress>()
        var readHistoryError: Exception? = null
        var likesValue = emptyList<com.hongguo.account.protocol.CloudLike>()
        var statsValue = com.hongguo.account.protocol.CloudStats()
        override fun readHistory(credentials: AccountCredentials): List<CloudProgress> { readHistoryError?.let { throw it }; return readHistoryValue }
        override fun likes(credentials: AccountCredentials) = likesValue
        override fun stats(credentials: AccountCredentials) = statsValue
        val reserved = mutableListOf<String>()
        var applyReserve = true
        var reserveError: Exception? = null
        var afterReserve: (() -> Unit)? = null
        var reservationsError: Exception? = null
        val cancelledReservations = mutableListOf<Pair<String, Boolean>>()
        var completeCancellation = true
        var afterCancellation: (() -> Unit)? = null
        override fun reserve(credentials: AccountCredentials, work: com.hongguo.account.protocol.RelatedWork) {
            reserveError?.let { throw it }
            reserved += work.series.id
            if (applyReserve) reservationsValue = reservationsValue + CloudReservation(work.series, false, 0)
            afterReserve?.invoke()
        }
        val cancelOrigins = mutableListOf<ReservationOrigin>()
        override fun cancelReservation(credentials: AccountCredentials, reservation: CloudReservation, origin: ReservationOrigin) {
            cancelOrigins += origin
            cancelledReservations += reservation.itemId to reservation.online
            if (completeCancellation) reservationsValue = reservationsValue.filterNot { it.itemId == reservation.itemId }
            afterCancellation?.invoke()
        }
        var profileValue = CloudProfile(uid, "测试账号")
        var profileError: Exception? = null
        var historyError: Exception? = null
        var favoritesError: Exception? = null
        var writeError: Exception? = null
        var uploadError: Exception? = null
        var favoritesValue = emptyList<CloudFavorite>()
        var incompleteShelf = false
        val favoriteWrites = mutableListOf<Triple<String, Boolean, Int>>()
        var folderValue: List<FavoriteFolder>? = emptyList()
        var beforeFolderReturn: (() -> Unit)? = null
        override fun favoriteFolders(credentials: AccountCredentials, ownerId: String, shelf: List<CloudFavorite>): List<FavoriteFolder> {
            assertEquals(profileValue.id, ownerId)
            beforeFolderReturn?.invoke()
            return folderValue ?: throw java.io.IOException("unavailable")
        }
        var historyValue = emptyList<CloudProgress>()
        var reservationsValue = emptyList<CloudReservation>()
        var setFavoriteCalls = 0
        val favoriteWriteCredentials = mutableListOf<AccountCredentials>()
        var uploaded = mutableListOf<CloudProgress>()
        var onProfile: (() -> Unit)? = null
        var onUpload: (() -> Unit)? = null
        var beforeFavoriteWrite: (() -> Unit)? = null
        var beforeFavoriteReadReturn: (() -> Unit)? = null
        var applyFavorite = true
        var followed = false
        var followReads = 0
        val followWrites = mutableListOf<Boolean>()
        var onFollowRead: (() -> Unit)? = null
        var onFollowWrite: (Boolean) -> Unit = { followed = it }
        override fun isFollowing(credentials: AccountCredentials, id: String, beforeExecute: () -> Unit): Boolean {
            beforeExecute()
            followReads++
            onFollowRead?.invoke()
            return followed
        }
        override fun setFollowing(credentials: AccountCredentials, id: String, add: Boolean, beforeExecute: () -> Unit) {
            beforeExecute()
            followWrites += add
            onFollowWrite(add)
        }
        val profileCredentials = mutableListOf<AccountCredentials>()
        var historyCalls = 0
        var favoritesCalls = 0
        override fun prepareCredentials(credentials: AccountCredentials) = credentials.copy(deviceId = "7100000000000000001", installId = "7200000000000000001")
        var websiteValue: WebsiteProfile? = null
        override fun profile(credentials: AccountCredentials, onWebsite: (WebsiteProfile) -> Unit): CloudProfile {
            profileCredentials += credentials
            websiteValue?.let(onWebsite)
            onProfile?.invoke(); profileError?.let { throw it }; return profileValue
        }
        override fun history(credentials: AccountCredentials): List<CloudProgress> { historyCalls++; historyError?.let { throw it }; return historyValue }
        override fun favorites(credentials: AccountCredentials): FavoriteShelf {
            favoritesCalls++
            favoritesError?.let { throw it }
            val snapshot = FavoriteShelf(favoritesValue, incomplete = incompleteShelf)
            beforeFavoriteReadReturn?.invoke()
            return snapshot
        }
        override fun reservations(credentials: AccountCredentials, online: Boolean): List<CloudReservation> {
            reservationsError?.let { throw it }
            return reservationsValue.filter { it.online == online }
        }
        override fun setFavorite(credentials: AccountCredentials, id: String, add: Boolean, bookType: Int) {
            favoriteWrites += Triple(id, add, bookType)
            favoriteWriteCredentials += credentials
            beforeFavoriteWrite?.invoke(); setFavoriteCalls++; writeError?.let { throw it }
            if (applyFavorite) favoritesValue = if (add) listOf(CloudFavorite(series, 1700000000000)) else emptyList()
        }
        override fun upload(credentials: AccountCredentials, progress: CloudProgress, episodeCount: Int) {
            uploaded += progress; onUpload?.invoke(); uploadError?.let { throw it }
        }
        val guessCredentials = mutableListOf<AccountCredentials?>()
        override fun recommendations(credentials: AccountCredentials?, cursor: GuessCursor): GuessBatch {
            guessCredentials += credentials
            return GuessBatch(listOf(GuessCard(series, 80)), "s${cursor.offset}")
        }
        override fun cancelAll() = Unit
    }

    private class Login : AccountLogin {
        var sends = 0
        var verifies = 0
        var polls = 0
        var sendError: Exception? = null
        var verifyError: Exception? = null
        var qrExpiry = 3
        var confirmed = false
        override fun qr() = WebLogin.Qr(byteArrayOf(1, 2, 3), qrExpiry)
        override fun poll(): Boolean { polls++; return confirmed }
        override fun credentials() = AccountCredentials("sessionid=fixture")
        override fun send(number: String): PhoneLogin.Sent { sends++; sendError?.let { throw it }; return PhoneLogin.Sent("138****0000", 60) }
        override fun verify(code: String): AccountCredentials { verifies++; verifyError?.let { throw it }; return credentials() }
        override fun cancel() = Unit
    }

    private fun TestScope.repository(store: MemoryStore, api: Gateway, login: Login = Login()) = AccountRepository(
        store, api, { login }, backgroundScope, StandardTestDispatcher(testScheduler), { 1700000000000 + testScheduler.currentTime })

    private fun signedStore(cache: AccountCache = AccountCache()) = MemoryStore(AccountDisk(credentials, CloudProfile(uid, "测试账号"), mapOf(uid to cache)))

    private val upcomingWork get() = com.hongguo.account.protocol.RelatedWork(series, "第2季", true, 2)

    @Test fun directFollowingReadsBeforeWritingOnceAndConfirmsBothDirections() = runTest {
        val api = Gateway()
        val store = signedStore()
        val repo = repository(store, api); runCurrent()
        val owner = checkNotNull(repo.ownerKey)
        assertNull(repo.syncFollowing(card.id, null, owner))
        assertEquals(FollowingStatus(false), repo.state.value.followingStatus[card.id])
        assertTrue(api.followWrites.isEmpty())
        api.onFollowWrite = { add ->
            assertTrue(repo.state.value.followingStatus.getValue(card.id).busy)
            assertEquals(add, store.value.accounts.getValue(uid).pendingFollowing[card.id])
            api.followed = add
        }
        for (target in listOf(true, false)) {
            val reads = api.followReads
            val first = async { repo.syncFollowing(card.id, target, owner) }
            val second = async { repo.syncFollowing(card.id, target, owner) }
            assertEquals(target, first.await())
            assertNull(second.await())
            assertEquals(reads + 2, api.followReads)
            assertEquals(FollowingStatus(target), repo.state.value.followingStatus[card.id])
            assertTrue(repo.state.value.pendingFollowing.isEmpty())
            assertEquals(target, repo.syncFollowing(card.id, target, owner))
            assertEquals(reads + 3, api.followReads)
        }
        assertEquals(listOf(true, false), api.followWrites)
        assertEquals(0, api.setFavoriteCalls)
        assertTrue(api.reserved.isEmpty())
    }

    @Test fun unconfirmedCancellationSurvivesRestartAndOnlyReadsUntilItMatches() = runTest {
        val api = Gateway().apply {
            followed = true
            onFollowWrite = { throw IOException("lost reply") }
        }
        val store = signedStore()
        val repo = repository(store, api); runCurrent()
        assertNull(repo.syncFollowing(card.id, false, checkNotNull(repo.ownerKey)))
        assertEquals(false, repo.state.value.pendingFollowing[card.id])
        val restored = MemoryStore(AccountDiskCodec.decode(AccountDiskCodec.encode(store.value)))
        val reopened = repository(restored, api); runCurrent()
        val owner = checkNotNull(reopened.ownerKey)
        assertEquals(false, reopened.state.value.pendingFollowing[card.id])
        assertNull(reopened.syncFollowing(card.id, true, owner))
        assertEquals(false, reopened.state.value.pendingFollowing[card.id])
        api.followed = false
        assertEquals(false, reopened.syncFollowing(card.id, null, owner))
        assertEquals(listOf(false), api.followWrites)
        assertTrue(restored.value.accounts.getValue(uid).pendingFollowing.isEmpty())
    }

    @Test fun followingCanConfirmLostReplyOrExplicitlyReleaseGuardWithoutWritingAgain() = runTest {
        val store = signedStore()
        val api = Gateway().apply {
            onFollowWrite = { followed = it; throw IOException("lost reply") }
        }
        val repo = repository(store, api); runCurrent()
        val owner = checkNotNull(repo.ownerKey)
        assertEquals(true, repo.syncFollowing(card.id, true, owner))
        api.onFollowWrite = {}
        assertNull(repo.syncFollowing(card.id, false, owner))
        repo.discardFollowingCheck(card.id, "other"); runCurrent()
        assertEquals(false, repo.state.value.pendingFollowing[card.id])
        repo.discardFollowingCheck(card.id, owner); runCurrent()
        assertTrue(repo.state.value.pendingFollowing.isEmpty())
        assertTrue(store.value.accounts.getValue(uid).pendingFollowing.isEmpty())
        assertEquals(listOf(true, false), api.followWrites)
    }

    @Test fun followingRejectsInvalidReadsUnavailableStorageAndDefiniteBusinessErrors() = runTest {
        val api = Gateway()
        val store = signedStore()
        val repo = repository(store, api); runCurrent()
        val owner = checkNotNull(repo.ownerKey)
        assertNull(repo.syncFollowing("9223372036854775808", true, owner))
        assertNull(repo.syncFollowing(card.id, true, "other"))
        assertEquals(0, api.followReads)
        api.onFollowRead = { throw IOException("private") }
        assertNull(repo.syncFollowing(card.id, true, owner))
        assertNull(repo.state.value.followingStatus.getValue(card.id).followed)
        assertFalse(repo.state.value.followingStatus.getValue(card.id).message.orEmpty().contains("private"))
        api.onFollowRead = null
        store.failSave = true
        assertNull(repo.syncFollowing(card.id, true, owner))
        assertTrue(api.followWrites.isEmpty())
        store.failSave = false
        api.onFollowWrite = { throw AccountProtocolException("private", 101144, businessRefusal = true) }
        assertNull(repo.syncFollowing(card.id, true, owner))
        assertTrue(repo.state.value.followingStatus.getValue(card.id).message.orEmpty().contains("101144"))
        assertTrue(repo.state.value.pendingFollowing.isEmpty())
        assertEquals(listOf(true), api.followWrites)
    }

    @Test fun switchingSessionDuringFollowingReadCannotWriteOrUpdateANewProfile() = runTest {
        val api = Gateway()
        val repo = repository(signedStore(), api); runCurrent()
        val owner = checkNotNull(repo.ownerKey)
        api.onFollowRead = { repo.logout() }
        val action = async { repo.syncFollowing(card.id, true, owner) }
        try { assertNull(action.await()) } catch (_: CancellationException) { /* Session closed. */ }
        assertTrue(api.followWrites.isEmpty())
        assertTrue(repo.state.value.followingStatus.isEmpty())
        api.onFollowRead = null
        api.profileValue = CloudProfile("7300000000000000022", "另一账号")
        repo.importCookie("sessionid=test-alternate"); runCurrent()
        assertNotNull(repo.ownerKey)
        assertNull(repo.syncFollowing(card.id, true, owner))
        assertTrue(repo.state.value.pendingFollowing.isEmpty())
        assertTrue(repo.state.value.followingStatus.isEmpty())
        assertTrue(api.followWrites.isEmpty())
    }

    @Test fun followingGuardsRemainPrivateWhenLoginExpiresDuringSubmission() = runTest {
        val store = signedStore()
        val api = Gateway().apply {
            onFollowWrite = { throw AccountProtocolException("expired", 1003, requiresLogin = true) }
        }
        val repo = repository(store, api); runCurrent()
        assertNull(repo.syncFollowing(card.id, true, checkNotNull(repo.ownerKey)))
        assertTrue(repo.state.value.sessionExpired)
        assertNull(repo.ownerKey)
        assertTrue(repo.state.value.pendingFollowing.isEmpty())
        assertEquals(true, store.value.accounts.getValue(uid).pendingFollowing[card.id])
        api.profileValue = CloudProfile("7300000000000000022", "另一账号")
        repo.importCookie("sessionid=test-alternate"); runCurrent()
        assertNotNull(repo.ownerKey)
        assertTrue(repo.state.value.pendingFollowing.isEmpty())
        assertTrue(repo.state.value.followingStatus.isEmpty())
        assertEquals(listOf(true), api.followWrites)
    }

    @Test fun restoredSmsSessionKeepsItsOriginalDeviceForCloudWrites() = runTest {
        val previous = credentials.copy(deviceId = "7600000000000000001", installId = "7700000000000000001",
            source = AccountCredentialSource.APP)
        val store = signedStore().apply { value = value.copy(credentials = previous) }
        val api = Gateway()
        val repo = repository(store, api); runCurrent()
        assertEquals(listOf(previous), api.profileCredentials)
        repo.setFavorite(card, add = true)
        runCurrent()
        assertEquals(listOf(previous), api.favoriteWriteCredentials)
        assertEquals(previous, store.value.credentials)
    }

    @Test fun refreshLoadsLikesStatsAndMergesWatchRecords() = runTest {
        val api = Gateway(); val other = Series("7000000000000000009", "另一部")
        api.likesValue = listOf(com.hongguo.account.protocol.CloudLike(series, 1700000000000))
        api.statsValue = com.hongguo.account.protocol.CloudStats(follows = 1, fans = 2, likes = 3)
        api.readHistoryValue = listOf(CloudProgress(other, "7100000000000000001", 4, 5000, 60000, 1700000000000))
        val repo = repository(signedStore(), api); runCurrent()
        repo.refresh(); runCurrent()
        assertEquals(listOf(series.id), repo.state.value.likes.map { it.card.id })
        assertEquals(3, repo.state.value.stats?.likes)
        val merged = repo.state.value.history.single { it.card.id == other.id }
        assertEquals(5, merged.episodeIndex)
        assertFalse(merged.completed)
    }

    @Test fun completedCloudEpisodeSurvivesOfflineCacheAndNewerRewatchWins() = runTest {
        val progressed = CloudProgress(series, entry.episodeId, 5, 60000, 60000, 1700000000000, 10)
        val api = Gateway().apply { historyValue = listOf(progressed) }
        val store = signedStore()
        val repo = repository(store, api); runCurrent()
        val cached = AccountDiskCodec.decode(AccountDiskCodec.encode(store.value))
        assertTrue(cached.accounts.getValue(uid).history.single().completed)
        api.readHistoryValue = listOf(progressed.copy(episodeIndex = 1, position = 12000, updatedAt = progressed.updatedAt + 1000))
        repo.refresh(); runCurrent()
        val replay = repo.state.value.history.single()
        assertEquals(2, replay.episodeIndex)
        assertEquals(12000L, replay.positionMs)
        assertFalse(replay.completed)
    }

    @Test fun watchRecordFailureKeepsTheProgressList() = runTest {
        val api = Gateway(); api.readHistoryError = java.io.IOException("offline")
        val repo = repository(signedStore(), api); runCurrent()
        repo.refresh(); runCurrent()
        assertNull(repo.state.value.historyError)
    }

    @Test fun reservationIsConfirmedByASeparateRead() = runTest {
        val api = Gateway(); val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertEquals(listOf(series.id), api.reserved)
        assertTrue(repo.state.value.reservations.any { it.card.id == series.id })
        assertTrue(repo.state.value.reservationBusyIds.isEmpty())
        assertTrue(repo.state.value.message!!.contains("确认"))
        assertEquals(series.id, repo.state.value.reservationResult!!.seriesId)
        assertEquals(series.title, repo.state.value.reservationResult!!.title)
        assertEquals(repo.state.value.message, repo.state.value.reservationResult!!.message)
    }

    @Test fun existingReservationIsNotWrittenAgain() = runTest {
        val api = Gateway(); api.reservationsValue = listOf(CloudReservation(series, false, 0))
        val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertTrue(api.reserved.isEmpty())
    }

    @Test fun calendarCancelRequiresTheSameItemOnTheFreshRead() = runTest {
        val itemId = "7500000000000000001"
        for (changed in listOf(false, true)) {
            val row = CloudReservation(series, false, 0, itemId = itemId)
            val api = Gateway().apply { reservationsValue = listOf(row) }
            val repo = repository(signedStore(), api); runCurrent()
            assertEquals(card.id, repo.state.value.reservationCard(itemId)?.id)
            if (changed) api.reservationsValue = listOf(row.copy(itemId = "7500000000000000002"))
            repo.cancelReservation(card, repo.ownerKey, ReservationOrigin.DRAMA_CALENDAR); runCurrent()
            if (changed) assertTrue(api.cancelOrigins.isEmpty())
            else assertEquals(listOf(ReservationOrigin.DRAMA_CALENDAR), api.cancelOrigins)
        }
    }

    @Test fun cancellingAListedWorkUsesItsRawReservationIdentityAndRefreshesTheShelf() = runTest {
        val itemId = "7500000000000000001"
        val api = Gateway().apply { reservationsValue = listOf(CloudReservation(series, true, 0, itemId = itemId)) }
        val store = signedStore(AccountCache(reservations = listOf(LibraryEntry(card))))
        val repo = repository(store, api); runCurrent()

        repo.cancelReservation(card, repo.ownerKey)
        repo.cancelReservation(card, repo.ownerKey)
        runCurrent()

        assertEquals(listOf(itemId to true), api.cancelledReservations)
        assertTrue(repo.state.value.reservations.isEmpty())
        assertTrue(repo.state.value.reservationOnlineIds.isEmpty())
        assertTrue(repo.state.value.reservationItemIds.isEmpty())
        assertTrue(repo.state.value.reservationBusyIds.isEmpty())
        assertEquals("已确认云端取消预约成功", repo.state.value.reservationResult?.message)
        assertTrue(store.value.accounts.getValue(uid).reservations.isEmpty())
    }

    @Test fun aReservationThatMovesToTheOnlineListIsNotConfirmedCancelled() = runTest {
        val itemId = "7500000000000000001"
        val upcoming = series.copy(id = "reservation:$itemId")
        val api = Gateway().apply {
            reservationsValue = listOf(CloudReservation(upcoming, false, 0, itemId = itemId))
            afterCancellation = { reservationsValue = listOf(CloudReservation(series, true, 0, itemId = itemId)) }
        }
        val repo = repository(signedStore(), api); runCurrent()

        repo.cancelReservation(card.copy(id = upcoming.id), repo.ownerKey); runCurrent()

        assertEquals(listOf(itemId to false), api.cancelledReservations)
        assertEquals(series.id, repo.state.value.reservations.single().card.id)
        assertTrue(repo.state.value.reservationResult!!.message.contains("未确认"))
    }

    @Test fun cancellationFindsTheSameItemWhenTheSeriesIdChangesBeforeTheWrite() = runTest {
        val itemId = "7500000000000000001"
        val api = Gateway().apply { reservationsValue = listOf(CloudReservation(series, false, 0, itemId = itemId)) }
        val repo = repository(signedStore(), api); runCurrent()
        val onlineSeries = series.copy(id = "7300000000000000002")
        api.reservationsValue = listOf(CloudReservation(onlineSeries, true, 0, itemId = itemId))

        repo.cancelReservation(card, repo.ownerKey); runCurrent()

        assertEquals(listOf(itemId to true), api.cancelledReservations)
        assertTrue(repo.state.value.reservations.isEmpty())
        assertEquals("已确认云端取消预约成功", repo.state.value.reservationResult?.message)
    }

    @Test fun missingRawReservationIdPreventsASpeculativeWrite() = runTest {
        val api = Gateway().apply { reservationsValue = listOf(CloudReservation(series, false, 0)) }
        val repo = repository(signedStore(), api); runCurrent()

        repo.cancelReservation(card, repo.ownerKey); runCurrent()

        assertTrue(api.cancelledReservations.isEmpty())
        assertEquals(series.id, repo.state.value.reservations.single().card.id)
        assertTrue(repo.state.value.reservationResult!!.message.contains("编号"))
    }

    @Test fun cancellationDoesNotClearTheShelfWhenReadbackFails() = runTest {
        val api = Gateway().apply {
            reservationsValue = listOf(CloudReservation(series, false, 0, itemId = "7500000000000000001"))
            afterCancellation = { reservationsError = IOException("page failed") }
        }
        val repo = repository(signedStore(), api); runCurrent()

        repo.cancelReservation(card, repo.ownerKey); runCurrent()

        assertEquals(1, api.cancelledReservations.size)
        assertEquals(series.id, repo.state.value.reservations.single().card.id)
        assertTrue(repo.state.value.reservationResult!!.message.contains("不确定"))
    }

    @Test fun refusedReadAfterAcknowledgedReservationDoesNotClaimTheWriteWasRefused() = runTest {
        val api = Gateway()
        val repo = repository(signedStore(), api); runCurrent()
        api.afterReserve = { api.reservationsError = AccountProtocolException("read refused", 101144, businessRefusal = true) }
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertEquals(listOf(series.id), api.reserved)
        assertTrue(repo.state.value.message!!.contains("不确定"))
        assertTrue(repo.state.value.message!!.contains("回读"))
        assertTrue(repo.state.value.message!!.contains("101144"))
        assertFalse(repo.state.value.message!!.contains("未写入"))
    }

    @Test fun upcomingRowListedByItemIdCountsAsReserved() = runTest {
        val api = Gateway(); api.reservationsValue = listOf(CloudReservation(series.copy(id = "reservation:" + series.id), false, 0))
        val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertTrue(api.reserved.isEmpty())
    }

    @Test fun unconfirmedOrFailedReservationIsReportedAndNotRetried() = runTest {
        val api = Gateway(); api.applyReserve = false
        val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertEquals(1, api.reserved.size)
        assertTrue(repo.state.value.message!!.contains("未确认"))
        api.reserveError = java.io.IOException("offline")
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertEquals(1, api.reserved.size)
        assertTrue(repo.state.value.message!!.contains("不确定"))
    }

    @Test fun businessRefusalOfAReservationIsReportedAsNotWritten() = runTest {
        val api = Gateway(); api.reserveError = AccountProtocolException("账号接口不可用（错误码 101144）", 101144, businessRefusal = true)
        val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertTrue(repo.state.value.message!!.contains("风控"))
        assertTrue(repo.state.value.message!!.contains("未写入"))
        assertEquals(repo.state.value.message, repo.state.value.reservationResult!!.message)
        assertTrue(repo.state.value.reservationBusyIds.isEmpty())
        // An HTTP status is not a business answer: the outcome stays unknown.
        assertTrue(AccountRepository.reserveFailure(AccountProtocolException("HTTP 502", 502), true).contains("不确定"))
        assertTrue(AccountRepository.reserveFailure(AccountProtocolException("x", 4, businessRefusal = true), true).contains("错误码 4"))
    }

    @Test fun refusalDuringReservationPrecheckRetainsTheCodeAndDoesNotSubmit() = runTest {
        val api = Gateway()
        val repo = repository(signedStore(), api); runCurrent()
        api.reservationsError = AccountProtocolException("refused", 101144, businessRefusal = true)
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertTrue(api.reserved.isEmpty())
        val result = repo.state.value.reservationResult!!
        assertTrue(result.message.contains("读取预约列表"))
        assertTrue(result.message.contains("101144"))
        assertTrue(result.message.contains("未提交"))
        assertFalse(result.message.contains("检查网络"))
    }

    @Test fun dismissingAnOlderReservationResultDoesNotClearTheNewerResult() = runTest {
        val api = Gateway()
        val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        val previous = repo.state.value.reservationResult!!
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        val next = repo.state.value.reservationResult!!
        repo.consumeReservationResult(previous)
        assertSame(next, repo.state.value.reservationResult)
        repo.consumeReservationResult(next)
        assertNull(repo.state.value.reservationResult)
    }

    @Test fun startingAnotherLoginClearsReservationResultsAndCancelledBusyState() = runTest {
        val repo = repository(signedStore(), Gateway()); runCurrent()
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertNotNull(repo.state.value.reservationResult)
        repo.reserve(upcomingWork, repo.ownerKey)
        assertTrue(repo.state.value.reservationBusyIds.isNotEmpty())
        repo.startQrLogin(); runCurrent()
        assertNull(repo.state.value.reservationResult)
        assertTrue(repo.state.value.reservationBusyIds.isEmpty())
        repo.logout()
        assertNull(repo.state.value.reservationResult)
    }

    @Test fun expiredSessionDuringReservationAlsoHasAnImmediateResult() = runTest {
        val api = Gateway()
        val repo = repository(signedStore(), api); runCurrent()
        api.reserveError = AccountProtocolException("expired", 1003, requiresLogin = true, businessRefusal = true)
        repo.reserve(upcomingWork, repo.ownerKey); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertTrue(repo.state.value.reservationResult!!.message.contains("重新登录"))
        assertTrue(repo.state.value.reservationBusyIds.isEmpty())
    }

    @Test fun reservationNeedsTheSameOwnerAndAnUpcomingWork() = runTest {
        val api = Gateway(); val repo = repository(signedStore(), api); runCurrent()
        repo.reserve(upcomingWork, "other-owner"); runCurrent()
        repo.reserve(upcomingWork.copy(upcoming = false), repo.ownerKey); runCurrent()
        assertTrue(api.reserved.isEmpty())
    }

    @Test fun qrLoginAndSyncChoiceSurviveRestartWithoutNewScan() = runTest {
        val store = MemoryStore()
        val login = Login().apply { confirmed = true }
        val api = Gateway()
        val repo = repository(store, api, login); runCurrent()
        repo.startQrLogin(); advanceTimeBy(2_001); runCurrent()
        assertNotNull(repo.ownerKey)
        assertFalse(repo.state.value.syncEnabled)
        repo.setSyncEnabled(true)
        val saved = checkNotNull(store.value.credentials)
        val restarted = repository(store, api, login); runCurrent()
        assertNotNull(restarted.ownerKey)
        assertTrue(restarted.state.value.syncEnabled)
        assertEquals(listOf(saved, saved), api.profileCredentials)
        assertEquals(1, login.polls)
    }

    @Test fun transientLocalFailureRecoversBeforeShowingLoginOrAllowingNewQr() = runTest {
        var attempts = 0
        val store = signedStore().apply { onLoad = { failLoad = ++attempts < 3 } }
        val api = Gateway()
        val repo = repository(store, api); runCurrent()
        repo.startQrLogin(); repo.refresh(); advanceTimeBy(999); runCurrent()
        assertEquals(AccountSessionStatus.RESTORING, repo.state.value.sessionStatus)
        assertNull(repo.state.value.qrBytes)
        assertEquals(0, store.writes)
        advanceTimeBy(1); runCurrent()
        assertEquals(3, attempts)
        assertEquals(credentials, api.profileCredentials.single())
        assertNotNull(repo.ownerKey)
    }

    @Test fun unreadableAccountIsProtectedUntilExplicitReadRetry() = runTest {
        var attempts = 0
        val store = signedStore().apply { failLoad = true; onLoad = { attempts++ } }
        val login = Login()
        val api = Gateway()
        val repo = repository(store, api, login)
        advanceTimeBy(5_000); runCurrent()
        repo.consumeMessage()
        assertTrue(repo.state.value.localReadFailed)
        assertFalse(repo.state.value.busy)
        assertEquals(AccountSessionStatus.NEEDS_VERIFICATION, repo.state.value.sessionStatus)
        repo.startQrLogin(); repo.completeWebLogin("sessionid=fixture"); repo.sendSms("13800138000")
        repo.onNetworkAvailable(); advanceTimeBy(2_000); runCurrent()
        assertEquals(3, attempts)
        assertEquals(0, login.sends)
        assertNull(repo.state.value.qrBytes)
        assertTrue(api.profileCredentials.isEmpty())
        assertEquals(0, store.writes + store.erases)
        store.failLoad = false
        repo.refresh(); repo.refresh(); runCurrent()
        assertEquals(4, attempts)
        assertFalse(repo.state.value.localReadFailed)
        assertNotNull(repo.ownerKey)
    }

    @Test fun coldTvKeystoreCanRecoverAfterTheOrdinaryReadWindowWithoutRescanning() = runTest {
        var attempts = 0
        val store = signedStore().apply {
            onLoad = { if (++attempts < 4) throw AccountReadFailure(AccountReadStage.KEYSTORE) }
        }
        val api = Gateway()
        val repo = repository(store, api)
        advanceTimeBy(2_999); runCurrent()
        assertEquals(AccountSessionStatus.RESTORING, repo.state.value.sessionStatus)
        repo.startQrLogin()
        assertNull(repo.state.value.qrBytes)
        assertEquals(0, store.writes + store.erases)
        advanceTimeBy(1); runCurrent()
        assertEquals(4, attempts)
        assertEquals(credentials, api.profileCredentials.single())
        assertNotNull(repo.ownerKey)
    }

    @Test fun firstAuthenticationFailureRetriesBeforeUsingAnyCredentials() = runTest {
        var attempts = 0
        val store = signedStore().apply {
            onLoad = { if (++attempts == 1) throw AccountReadFailure(AccountReadStage.INTEGRITY) }
        }
        val api = Gateway()
        val repo = repository(store, api)
        advanceTimeBy(249); runCurrent()
        assertEquals(1, attempts)
        assertEquals(AccountSessionStatus.RESTORING, repo.state.value.sessionStatus)
        assertNull(repo.ownerKey)
        assertTrue(api.profileCredentials.isEmpty())
        assertEquals(0, store.writes + store.erases)
        advanceTimeBy(1); runCurrent()
        assertEquals(2, attempts)
        assertEquals(credentials, api.profileCredentials.single())
        assertNotNull(repo.ownerKey)
        assertNull(repo.state.value.loginDiagnostic)
    }

    @Test fun failedAuthenticationIsReportedLocallyWithoutLosingTheSavedSnapshot() = runTest {
        var attempts = 0
        val store = signedStore().apply {
            onLoad = { attempts++; throw AccountReadFailure(AccountReadStage.INTEGRITY) }
        }
        val api = Gateway()
        val repo = repository(store, api)
        advanceTimeBy(5_000); runCurrent()
        assertEquals(2, attempts)
        assertTrue(repo.state.value.localReadFailed)
        assertEquals("ACCOUNT_LOCAL_INTEGRITY", repo.state.value.loginDiagnostic)
        assertTrue(api.profileCredentials.isEmpty())
        assertEquals(0, store.writes + store.erases)
        assertEquals(credentials, store.value.credentials)
        store.onLoad = null
        repo.refresh(); runCurrent()
        assertNull(repo.state.value.loginDiagnostic)
        assertNotNull(repo.ownerKey)
    }

    @Test fun clearingUnreadableAccountDoesNotRewriteItWithAnEmptySnapshot() = runTest {
        val store = signedStore().apply { failLoad = true }
        val repo = repository(store, Gateway())
        advanceTimeBy(1_001); runCurrent()
        repo.logout()
        assertEquals(0, store.writes)
        assertEquals(1, store.erases)
        assertNull(store.value.credentials)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
    }

    @Test fun profileSaveFailureLeavesRestoreRetryableAndStopsCloudUpdates() = runTest {
        val store = signedStore().apply { failSave = true }
        val api = Gateway()
        val repo = repository(store, api); runCurrent()
        assertNull(repo.ownerKey)
        assertFalse(repo.state.value.busy)
        assertEquals(AccountSessionStatus.NEEDS_VERIFICATION, repo.state.value.sessionStatus)
        assertEquals(credentials, store.value.credentials)
        assertEquals(0, api.historyCalls)
        store.failSave = false
        repo.refresh(); runCurrent()
        assertNotNull(repo.ownerKey)
        assertEquals(1, api.historyCalls)
    }

    @Test fun reconnectionCoalescesCallbacksAndRestoresOnlyAfterProfileVerification() = runTest {
        val store = signedStore(AccountCache(history = listOf(entry), syncEnabled = true))
        val api = Gateway().apply {
            profileError = AccountProtocolException("offline", networkFailure = true)
        }
        val repo = repository(store, api); runCurrent()
        assertNull(repo.ownerKey)
        assertTrue(repo.state.value.waitingForNetwork)
        assertEquals(entry, repo.state.value.history.single())
        api.profileError = null
        repeat(3) { repo.onNetworkAvailable() }
        assertEquals(0, api.historyCalls)
        advanceTimeBy(1_000); runCurrent()
        assertTrue(repo.state.value.syncEnabled)
        assertFalse(repo.state.value.waitingForNetwork)
        assertNotNull(repo.ownerKey)
        repo.onNetworkAvailable(); advanceTimeBy(5_000); runCurrent()
        assertEquals(listOf(credentials, credentials), api.profileCredentials)
        assertEquals(1, api.historyCalls)
    }

    @Test fun connectionReturningDuringFailedVerificationTriggersOnlyOneRetry() = runTest {
        val api = Gateway().apply { profileError = IOException("offline") }
        val repo = repository(signedStore(), api)
        api.onProfile = { repo.onNetworkAvailable(); api.onProfile = null }
        advanceTimeBy(10_000); runCurrent()
        assertEquals(2, api.profileCredentials.size)
        assertNull(repo.ownerKey)
        assertEquals(AccountSessionStatus.NEEDS_VERIFICATION, repo.state.value.sessionStatus)
    }

    @Test fun logoutCancelsScheduledReverificationAndLocalReadRetry() = runTest {
        for (failedRead in listOf(false, true)) {
            val store = signedStore().apply { failLoad = failedRead }
            val api = Gateway().apply { profileError = IOException("offline") }
            val repo = repository(store, api); runCurrent()
            repo.onNetworkAvailable()
            store.failLoad = false
            api.profileError = null
            repo.logout(); advanceTimeBy(4_000); runCurrent()
            assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
            assertNull(store.value.credentials)
            assertEquals(if (failedRead) 0 else 1, api.profileCredentials.size)
        }
    }

    @Test fun networkRestorePreservesCredentialsAndCachedListsButDoesNotAllowWrites() = runTest {
        val store = signedStore(AccountCache(history = listOf(entry), syncEnabled = true))
        val api = Gateway().apply { profileError = AccountProtocolException("offline", verificationStage = AccountVerificationStage.PROFILE,
            diagnostic = "profile-v1;class=BUSINESS_ID_MISSING") }
        val repo = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.NEEDS_VERIFICATION, repo.state.value.sessionStatus)
        assertNotNull(repo.state.value.loginDiagnostic)
        assertEquals(entry, repo.state.value.history.single())
        assertEquals(credentials, store.value.credentials)
        assertNull(repo.ownerKey)
        repo.reportProgress(entry, 60000, true, "$uid:0"); runCurrent()
        assertTrue(api.uploaded.isEmpty())
        repo.onNetworkAvailable(); advanceTimeBy(2_000); runCurrent()
        assertEquals(1, api.profileCredentials.size)
        api.profileError = null; repo.refresh(); runCurrent()
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
        assertNull(repo.state.value.loginDiagnostic)
    }

    @Test fun confirmedExpiredSessionClearsCredentialsAndPendingWithoutDeletingAccountCache() = runTest {
        val queued = PendingProgress(entry, 60000, 1)
        val store = signedStore(AccountCache(history = listOf(entry), pending = mapOf(card.id to queued), syncEnabled = true))
        val api = Gateway().apply { profileError = AccountProtocolException("expired", requiresLogin = true) }
        val repo = repository(store, api); runCurrent()
        repo.consumeMessage()
        assertTrue(repo.state.value.sessionExpired)
        repo.onNetworkAvailable(); advanceTimeBy(2_000); runCurrent()
        assertEquals(1, api.profileCredentials.size)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(store.value.credentials)
        assertTrue(store.value.accounts.getValue(uid).pending.isEmpty())
        assertEquals(entry, store.value.accounts.getValue(uid).history.single())
        assertTrue(api.uploaded.isEmpty())
    }

    @Test fun failedLogoutRewriteErasesCredentialsBeforeAFreshRepositoryCanRestoreThem() = runTest {
        val store = signedStore(AccountCache(history = listOf(entry)))
        val api = Gateway(); val repo = repository(store, api); runCurrent()
        store.failSave = true
        repo.logout()
        assertEquals(1, store.erases)
        assertNull(store.value.credentials)
        assertTrue(store.value.accounts.isEmpty())
        assertFalse(repo.state.value.localClearFailed)
        assertTrue(repo.state.value.message.orEmpty().contains("账号缓存"))
        val restarted = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, restarted.state.value.sessionStatus)
        assertNull(restarted.ownerKey)
    }

    @Test fun normalLogoutKeepsAccountListsWithoutInvokingDestructiveFallback() = runTest {
        val store = signedStore(AccountCache(history = listOf(entry)))
        val api = Gateway(); val repo = repository(store, api); runCurrent()
        repo.logout()
        assertEquals(0, store.erases)
        assertNull(store.value.credentials)
        assertEquals(listOf(entry), store.value.accounts.getValue(uid).history)
    }

    @Test fun failedRewriteAndEraseExposeRecoverableClearFailureEvenAfterMessageDismissed() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        store.failSave = true; store.failErase = true
        repo.logout()
        assertNull(repo.ownerKey)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertTrue(repo.state.value.localClearFailed)
        assertNotNull(store.value.credentials)
        repo.consumeMessage()
        assertTrue(repo.state.value.localClearFailed)
        store.failSave = false
        repo.logout()
        assertFalse(repo.state.value.localClearFailed)
        assertNull(store.value.credentials)
    }

    @Test fun expiredSessionAlsoErasesOldCredentialSnapshotWhenRewriteFails() = runTest {
        val store = signedStore().apply { failSave = true }
        val api = Gateway().apply { profileError = AccountProtocolException("expired", requiresLogin = true) }
        val repo = repository(store, api); runCurrent()
        assertEquals(1, store.erases)
        assertNull(store.value.credentials)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
    }

    @Test fun canceledLateLoginCannotRestoreAccountAndLeavingSuccessfulScreenKeepsOwner() = runTest {
        val store = MemoryStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        api.onProfile = { repo.cancelLogin() }
        repo.completeWebLogin("sessionid=fixture"); runCurrent()
        assertNull(store.value.credentials)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        api.onProfile = null
        repo.completeWebLogin("sessionid=fixture"); runCurrent()
        val owner = repo.ownerKey
        assertNotNull(owner)
        repo.cancelLogin()
        assertEquals(owner, repo.ownerKey)
    }

    @Test fun guessFeedCarriesCredentialsOnlyForTheCurrentOwner() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        val owner = repo.ownerKey
        assertNotNull(owner)
        assertEquals("s0", repo.recommendations(owner, GuessCursor()).session)
        assertEquals(credentials, api.guessCredentials.last())
        repo.recommendations(null, GuessCursor())
        assertNull("匿名轮次不得携带账号凭据", api.guessCredentials.last())
        assertThrows(AccountProtocolException::class.java) {
            kotlinx.coroutines.runBlocking { repo.recommendations("$uid:999", GuessCursor()) }
        }
        assertEquals(2, api.guessCredentials.size)
    }

    @Test fun startingThenCancelingAnotherLoginKeepsTheVerifiedPlayersOwner() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val owner = repo.ownerKey
        repo.startQrLogin(); runCurrent()
        assertEquals(owner, repo.ownerKey)
        repo.cancelLogin(); runCurrent()
        assertEquals(owner, repo.ownerKey)
        repo.reportProgress(entry, 60000, true, owner); runCurrent()
        assertEquals(1, api.uploaded.size)
        assertEquals(uid, repo.state.value.profile?.id)
    }

    @Test fun confirmedQrIsRemovedWhenLoginCannotBeSavedAndANewScanCanSucceed() = runTest {
        val store = MemoryStore().apply { failSave = true }
        val login = Login().apply { confirmed = true }
        val repo = repository(store, Gateway(), login); runCurrent()
        repo.startQrLogin(); runCurrent()
        assertNotNull(repo.state.value.qrBytes)
        advanceTimeBy(2_001); runCurrent()
        assertNull(repo.ownerKey)
        assertNull(repo.state.value.qrBytes)
        assertEquals(0, repo.state.value.qrRemainingSeconds)
        assertFalse(repo.state.value.busy)
        assertTrue(repo.state.value.message.orEmpty().contains("保存失败"))
        assertNull(store.value.credentials)
        store.failSave = false
        repo.startQrLogin(); advanceTimeBy(2_001); runCurrent()
        assertNotNull(repo.ownerKey)
    }

    @Test fun loginDoesNotExposeSuccessIfEncryptedStoreCannotCommit() = runTest {
        val store = MemoryStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        store.failSave = true
        repo.completeWebLogin("sessionid=fixture"); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(repo.ownerKey)
        assertNotNull(repo.state.value.message)
    }

    @Test fun postLoginFailureShowsSafeStageAndNeverPersistsUnverifiedIdentity() = runTest {
        val store = MemoryStore()
        val api = Gateway().apply {
            profileError = AccountProtocolException("官网登录会话已失效（错误码 13）", 13, true,
                AccountVerificationStage.WEBSITE)
        }
        val repo = repository(store, api); runCurrent()
        repo.completeWebLogin("sessionid=private-browser-session"); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(store.value.credentials)
        assertNull(repo.ownerKey)
        assertTrue(repo.state.value.message.orEmpty().contains("官网登录验证"))
        assertTrue(repo.state.value.message.orEmpty().contains("13"))
        assertFalse(repo.state.value.message.orEmpty().contains("private-browser-session"))
        api.profileError = IOException("https://provider.invalid?sessionid=private-browser-session")
        repo.completeWebLogin("sessionid=private-browser-session"); runCurrent()
        assertFalse(repo.state.value.message.orEmpty().contains("provider.invalid"))
        assertFalse(repo.state.value.message.orEmpty().contains("private-browser-session"))
    }

    @Test fun smsAndQrUseTheSameSafePostLoginFailureDetails() = runTest {
        val login = Login().apply { confirmed = true }
        val api = Gateway().apply {
            profileError = AccountProtocolException("未返回有效账号身份", verificationStage = AccountVerificationStage.PROFILE)
        }
        val repo = repository(MemoryStore(), api, login); runCurrent()
        repo.sendSms("13800138000"); runCurrent()
        repo.verifySms("123456"); runCurrent()
        assertTrue(repo.state.value.message.orEmpty().contains("红果账号资料验证"))
        repo.startQrLogin(); runCurrent(); advanceTimeBy(2_001); runCurrent()
        assertTrue(repo.state.value.message.orEmpty().contains("红果账号资料验证"))
        assertNull(repo.ownerKey)
    }

    @Test fun verifiedWebsiteSessionIsRetainedForRetryWithoutGrantingCloudOwnership() = runTest {
        val store = MemoryStore()
        val login = Login()
        val api = Gateway().apply {
            profileError = AccountProtocolException("手机账号授权未确认", verificationStage = AccountVerificationStage.PROFILE,
                diagnostic = "classification=BUSINESS_ID_MISSING")
        }
        api.websiteValue = WebsiteProfile("果果", "https://p6.example/t.webp")
        val repo = repository(store, api, login); runCurrent()
        repo.completeWebLogin("sessionid=website-fixture"); runCurrent()
        assertEquals(AccountSessionStatus.WEBSITE_ONLY, repo.state.value.sessionStatus)
        assertEquals(api.websiteValue, repo.state.value.websiteProfile)
        assertEquals(api.websiteValue, store.value.websiteProfile)
        assertNull(repo.state.value.profile)
        assertNull(repo.ownerKey)
        assertNull(store.value.credentials)
        assertEquals("sessionid=website-fixture", store.value.websiteCredentials?.cookie)
        assertEquals("classification=BUSINESS_ID_MISSING", repo.state.value.loginDiagnostic)
        repo.setSyncEnabled(true); repo.reportProgress(entry, 60000, true, null)
        repo.setFavorite(card, true); runCurrent()
        assertEquals(0, api.historyCalls)
        assertTrue(api.uploaded.isEmpty())
        assertEquals(0, api.setFavoriteCalls)
        api.profileError = null
        repo.retryWebsiteAccount(); runCurrent()
        assertEquals(0, login.sends)
        assertEquals(0, login.polls)
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
        assertNull(store.value.websiteCredentials)
        assertNull(repo.state.value.loginDiagnostic)
        assertNotNull(repo.ownerKey)
        assertEquals(api.profileCredentials.first().deviceId, api.profileCredentials.last().deviceId)
    }

    @Test fun websiteOnlyRestartWaitsForExplicitRetryAndLogoutErasesSavedSession() = runTest {
        val store = MemoryStore(AccountDisk(websiteCredentials = credentials))
        val api = Gateway()
        val repo = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.WEBSITE_ONLY, repo.state.value.sessionStatus)
        assertTrue(api.profileCredentials.isEmpty())
        assertNull(repo.ownerKey)
        val session = repo.sessionKey
        repo.logout(); runCurrent()
        assertNotEquals(session, repo.sessionKey)
        assertNull(store.value.websiteCredentials)
        val restarted = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, restarted.state.value.sessionStatus)
    }

    @Test fun explicitWebsiteExpiryClearsPendingSessionButNetworkFailureRetainsIt() = runTest {
        val store = MemoryStore(AccountDisk(websiteCredentials = credentials))
        val api = Gateway().apply { profileError = AccountProtocolException("offline", verificationStage = AccountVerificationStage.WEBSITE) }
        val repo = repository(store, api); runCurrent()
        repo.retryWebsiteAccount(); runCurrent()
        assertEquals(AccountSessionStatus.WEBSITE_ONLY, repo.state.value.sessionStatus)
        assertNotNull(store.value.websiteCredentials)
        api.profileError = AccountProtocolException("expired", 13, true, AccountVerificationStage.WEBSITE)
        repo.retryWebsiteAccount(); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(store.value.websiteCredentials)
    }

    @Test fun rejectedNewWebsiteCookieCannotEraseThePreviouslyConfirmedWebsiteSession() = runTest {
        val store = MemoryStore(AccountDisk(websiteCredentials = credentials))
        val api = Gateway().apply { profileError = AccountProtocolException("expired", 13, true, AccountVerificationStage.WEBSITE) }
        val repo = repository(store, api); runCurrent()
        repo.importCookie("sessionid=different-expired-session"); runCurrent()
        assertEquals(credentials, store.value.websiteCredentials)
        assertEquals(AccountSessionStatus.WEBSITE_ONLY, repo.state.value.sessionStatus)
    }

    @Test fun lateWebsiteProfileFailureCannotSaveSessionAfterLogout() = runTest {
        val store = MemoryStore()
        val api = Gateway().apply { profileError = AccountProtocolException("unverified", verificationStage = AccountVerificationStage.PROFILE) }
        val repo = repository(store, api); runCurrent()
        api.onProfile = { repo.logout() }
        repo.completeWebLogin("sessionid=late-fixture"); runCurrent()
        assertNull(store.value.websiteCredentials)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
    }

    @Test fun explicitAppImportHasItsOwnSourceAndNeverClaimsWebsiteSessionWhenItFails() = runTest {
        val store = MemoryStore()
        val api = Gateway().apply { profileError = AccountProtocolException("unverified", verificationStage = AccountVerificationStage.PROFILE) }
        val repo = repository(store, api); runCurrent()
        repo.importAppCookie("sessionid=app-fixture"); runCurrent()
        assertEquals(AccountCredentialSource.APP, api.profileCredentials.single().source)
        assertNull(store.value.websiteCredentials)
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        api.profileError = null
        repo.importAppCookie("sessionid=app-fixture"); runCurrent()
        assertEquals(AccountCredentialSource.APP, store.value.credentials?.source)
        assertNotNull(repo.ownerKey)
    }

    @Test fun failedNewWebsiteLoginDoesNotReplacePreviouslyVerifiedCloudOwner() = runTest {
        val store = signedStore()
        val api = Gateway()
        val repo = repository(store, api); runCurrent()
        val owner = repo.ownerKey
        api.profileError = AccountProtocolException("unverified", verificationStage = AccountVerificationStage.PROFILE)
        repo.completeWebLogin("sessionid=new-website-fixture"); runCurrent()
        assertEquals(owner, repo.ownerKey)
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
        assertEquals(credentials, store.value.credentials)
        assertNull(store.value.websiteCredentials)
    }

    @Test fun lateDiskLoadCannotResurrectAUserLoggedOutSession() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api)
        store.onLoad = { repo.logout() }
        runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(repo.ownerKey)
        assertNull(store.value.credentials)
    }

    @Test fun switchingAccountsNeverUploadsTheOldPlayersObservation() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val previousOwner = repo.ownerKey
        repo.logout()
        api.profileValue = CloudProfile("7000000000000000002", "另一账号")
        repo.completeWebLogin("sessionid=other-fixture"); runCurrent(); repo.setSyncEnabled(true)
        repo.reportProgress(entry, 60000, true, previousOwner); runCurrent()
        assertTrue(api.uploaded.isEmpty())
        assertTrue(repo.state.value.history.isEmpty())
        assertNotEquals(previousOwner, repo.ownerKey)
    }

    @Test fun opaqueBusinessIdentityRestoresExactAccountAndRejectsOpaqueContentBeforeRequests() = runTest {
        val opaque = "00AbC_business-Id+/="
        val other = "00abc_business-id+/="
        val saved = AccountDisk(credentials, CloudProfile(opaque, "已验证账号"),
            mapOf(opaque to AccountCache(history = listOf(entry)), other to AccountCache()))
        val store = MemoryStore(AccountDiskCodec.decode(AccountDiskCodec.encode(saved)))
        val api = Gateway().apply {
            profileValue = CloudProfile(opaque, "已验证账号")
            historyError = IOException("offline")
        }
        val repo = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
        assertEquals(opaque, repo.state.value.profile?.id)
        assertEquals(entry, repo.state.value.history.single())
        assertNotNull(repo.ownerKey)
        repo.setSyncEnabled(true)
        val writes = store.writes
        val reads = api.favoritesCalls
        val owner = repo.ownerKey
        repo.setFavorite(card.copy(id = opaque), true, owner)
        repo.reportProgress(entry.copy(card = card.copy(id = opaque)), 60000, true, owner)
        repo.reportProgress(entry.copy(episodeId = opaque), 60000, true, owner)
        runCurrent()
        assertEquals(reads, api.favoritesCalls)
        assertEquals(0, api.setFavoriteCalls)
        assertTrue(api.uploaded.isEmpty())
        assertEquals(writes, store.writes)
        assertTrue(store.value.accounts.getValue(opaque).pending.isEmpty())
        assertTrue(store.value.accounts.getValue(other).history.isEmpty())
    }

    @Test fun opaqueLoginSurvivesCodecRestartAndSameIdentityReloginChangesOwnerGeneration() = runTest {
        val opaque = "00AbC_business:Id+/="
        val api = Gateway().apply { profileValue = CloudProfile(opaque, "已验证账号") }
        val store = MemoryStore()
        val repo = repository(store, api); runCurrent()
        repo.completeWebLogin("sessionid=opaque-fixture"); runCurrent()
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
        assertNull(repo.state.value.message)
        assertEquals(opaque, store.value.profile?.id)
        val restartedStore = MemoryStore(AccountDiskCodec.decode(AccountDiskCodec.encode(store.value)))
        val restarted = repository(restartedStore, api); runCurrent()
        assertEquals(AccountSessionStatus.LOGGED_IN, restarted.state.value.sessionStatus)
        assertEquals(opaque, restarted.state.value.profile?.id)
        val previousOwner = restarted.ownerKey
        restarted.completeWebLogin("sessionid=opaque-new-fixture"); runCurrent()
        assertEquals(opaque, restarted.state.value.profile?.id)
        assertNotEquals(previousOwner, restarted.ownerKey)
        restarted.setSyncEnabled(true)
        restarted.reportProgress(entry, 60000, true, previousOwner); runCurrent()
        assertTrue(api.uploaded.isEmpty())
        restarted.reportProgress(entry, 60000, true, restarted.ownerKey); runCurrent()
        assertEquals(1, api.uploaded.size)
    }

    @Test fun opaqueIdentityCaseChangeOnRestoreCannotClaimTheStoredAccountsCache() = runTest {
        val opaque = "00AbC_business-Id"
        val changed = "00abc_business-id"
        val saved = AccountDisk(credentials, CloudProfile(opaque, "原账号"),
            mapOf(opaque to AccountCache(history = listOf(entry)), changed to AccountCache()))
        val store = MemoryStore(AccountDiskCodec.decode(AccountDiskCodec.encode(saved)))
        val api = Gateway().apply { profileValue = CloudProfile(changed, "其他账号") }
        val repo = repository(store, api); runCurrent()
        assertEquals(AccountSessionStatus.SIGNED_OUT, repo.state.value.sessionStatus)
        assertNull(repo.ownerKey)
        assertNull(store.value.credentials)
        assertEquals(entry, store.value.accounts.getValue(opaque).history.single())
        assertTrue(store.value.accounts.getValue(changed).history.isEmpty())
        assertEquals(0, api.historyCalls)
    }

    @Test fun independentListFailurePreservesOnlyThatAccountsLastSuccessfulList() = runTest {
        val store = signedStore(AccountCache(history = listOf(entry), favorites = listOf(entry)))
        val api = Gateway().apply { historyError = IOException("offline") }
        val repo = repository(store, api); runCurrent()
        assertEquals(listOf(entry), repo.state.value.history)
        assertNotNull(repo.state.value.historyError)
        assertTrue(repo.state.value.favorites.isEmpty())
        assertNull(repo.state.value.favoritesError)
        assertEquals(AccountSessionStatus.LOGGED_IN, repo.state.value.sessionStatus)
    }

    @Test fun progressRequiresOptInAndMatchingOwnerAndConvertsOneBasedEpisodeIndex() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        val owner = repo.ownerKey
        repo.reportProgress(entry, 60000, true, owner); runCurrent()
        assertTrue(api.uploaded.isEmpty())
        repo.setSyncEnabled(true)
        repo.reportProgress(entry, 60000, true, "old-owner"); runCurrent()
        assertTrue(api.uploaded.isEmpty())
        repo.reportProgress(entry, 60000, true, owner); runCurrent()
        assertEquals(2, api.uploaded.single().episodeIndex)
        assertEquals(12000L, api.uploaded.single().position)
        assertEquals(60000L, api.uploaded.single().duration)
        val writes = store.writes
        repeat(3) { repo.reportProgress(entry.copy(updatedAt = it.toLong()), 60000, false, owner); runCurrent() }
        assertEquals(1, api.uploaded.size)
        assertEquals(writes, store.writes)
        repo.logout()
        repo.reportProgress(entry.copy(positionMs = 14000), 60000, true, owner); runCurrent()
        assertEquals(1, api.uploaded.size)
    }

    @Test fun progressIsCoalescedThrottledAndFailedAttemptRemainsDurable() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val owner = repo.ownerKey
        repo.reportProgress(entry, 60000, false, owner); runCurrent()
        assertEquals(1, api.uploaded.size)
        api.uploadError = IOException("offline")
        repo.reportProgress(entry.copy(positionMs = 14000), 60000, false, owner); runCurrent()
        repo.reportProgress(entry.copy(positionMs = 18000), 60000, false, owner); runCurrent()
        assertEquals(1, api.uploaded.size)
        advanceTimeBy(15000); runCurrent()
        assertEquals(2, api.uploaded.size)
        assertEquals(18000L, api.uploaded.last().position)
        assertEquals(1, store.value.accounts.getValue(uid).pending.size)
        repo.setSyncEnabled(false); advanceTimeBy(30000); runCurrent()
        assertEquals(2, api.uploaded.size)
        assertTrue(store.value.accounts.getValue(uid).pending.isEmpty())
    }

    @Test fun progressObservationNeverPersistsSynchronouslyOnTheCallingThread() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val writes = store.writes
        repo.reportProgress(entry, 60000, true, repo.ownerKey)
        assertEquals(writes, store.writes)
        assertTrue(api.uploaded.isEmpty())
        runCurrent()
        assertEquals(1, api.uploaded.size)
        assertTrue(store.writes > writes)
    }

    @Test fun backgroundUploadFailureKeepsActionFeedbackAndThrottlesRepeatedPlayerFlushes() = runTest {
        val store = signedStore(AccountCache(syncEnabled = true))
        val api = Gateway().apply { uploadError = IOException("private-url") }
        val repo = repository(store, api); runCurrent()
        val owner = repo.ownerKey
        repo.reportProgress(entry, 60000, false, owner); runCurrent()
        assertNull(repo.state.value.message)
        assertEquals("上报时网络连接失败", repo.state.value.progressUploadError)
        repo.setFavorite(card, true, owner); runCurrent()
        val feedback = repo.state.value.message
        assertNotNull(feedback)
        repeat(3) { index ->
            repo.reportProgress(entry.copy(positionMs = 14000L + index * 2000), 60000, true, owner)
            repo.flushProgress(owner)
            runCurrent()
        }
        advanceTimeBy(14_999); runCurrent()
        assertEquals(1, api.uploaded.size)
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(12000L, 18000L), api.uploaded.map { it.position })
        assertEquals(feedback, repo.state.value.message)
        assertEquals(1, repo.state.value.pendingProgressCount)
        advanceTimeBy(60_000); runCurrent()
        assertEquals(2, api.uploaded.size)
    }

    @Test fun manualRetryCanBypassFailureCooldownAndClearsOnlyTheProgressError() = runTest {
        val store = signedStore(AccountCache(syncEnabled = true))
        val api = Gateway().apply {
            uploadError = AccountProtocolException("private-response", errorCode = 101144, businessRefusal = true)
        }
        val repo = repository(store, api); runCurrent()
        repo.reportProgress(entry, 60000, false, repo.ownerKey); runCurrent()
        assertEquals("云端拒绝上报（错误码 101144）", repo.state.value.progressUploadError)
        assertNull(repo.state.value.message)
        repo.reportProgress(entry.copy(positionMs = 22000), 60000, true, repo.ownerKey); runCurrent()
        assertEquals(1, api.uploaded.size)
        api.uploadError = null
        repo.flushProgress(repo.ownerKey, manual = true); runCurrent()
        assertEquals(22000L, api.uploaded.last().position)
        assertEquals(0, repo.state.value.pendingProgressCount)
        assertNull(repo.state.value.progressUploadError)
        advanceTimeBy(30_000); runCurrent()
        assertEquals(2, api.uploaded.size)
    }

    @Test fun oldFailedSeriesCannotBlockNewPlaybackAndExpiredLoginStillStopsSync() = runTest {
        val old = PendingProgress(entry.copy(updatedAt = 1600000000000), 60000, 1)
        val store = signedStore(AccountCache(syncEnabled = true, pending = mapOf(card.id to old)))
        val api = Gateway().apply { uploadError = AccountProtocolException("rejected", 101144, businessRefusal = true) }
        val repo = repository(store, api); runCurrent()
        val other = entry.copy(card = card.copy(id = "7300000000000000002"), episodeId = "7400000000000000002")
        api.onUpload = { api.uploadError = if (api.uploaded.last().series.id == card.id) IOException("failed") else null }
        repo.reportProgress(other, 60000, false, repo.ownerKey)
        advanceTimeBy(15000); runCurrent()
        assertEquals(listOf(card.id, other.card.id, card.id), api.uploaded.map { it.series.id })
        assertEquals(mapOf(card.id to old), store.value.accounts.getValue(uid).pending)
        api.onUpload = null
        api.uploadError = AccountProtocolException("expired", 1003, requiresLogin = true)
        repo.flushProgress(repo.ownerKey, manual = true); runCurrent()
        assertTrue(repo.state.value.sessionExpired)
        assertTrue(repo.state.value.message.orEmpty().contains("重新登录"))
        assertNull(repo.state.value.progressUploadError)
    }

    @Test fun restoredAcknowledgementCannotEraseANewerObservationWithTheSameRevision() = runTest {
        val restored = PendingProgress(entry, 60000, 1)
        val store = signedStore(AccountCache(syncEnabled = true, pending = mapOf(card.id to restored)))
        val api = Gateway()
        val repo = repository(store, api)
        api.onUpload = {
            api.onUpload = null
            repo.reportProgress(entry.copy(positionMs = 20000), 60000, false, repo.ownerKey)
            // Persist the first observation of this process before the restored request returns.
            runCurrent()
            assertEquals(20000L, store.value.accounts.getValue(uid).pending.getValue(card.id).entry.positionMs)
        }
        runCurrent()
        assertEquals(20000L, store.value.accounts.getValue(uid).pending.getValue(card.id).entry.positionMs)
        advanceTimeBy(15000); runCurrent()
        assertEquals(listOf(12000L, 20000L), api.uploaded.map { it.position })
        assertTrue(store.value.accounts.getValue(uid).pending.isEmpty())
    }

    @Test fun finalPauseDuringAFailedUploadIsSentAfterCooldownWithoutAnotherPlaybackEvent() = runTest {
        val store = signedStore(AccountCache(syncEnabled = true))
        val api = Gateway().apply { uploadError = IOException("network") }
        val repo = repository(store, api); runCurrent()
        api.onUpload = {
            api.onUpload = null
            repo.reportProgress(entry.copy(positionMs = 34000), 60000, true, repo.ownerKey)
            runCurrent()
        }
        repo.reportProgress(entry, 60000, false, repo.ownerKey); runCurrent()
        assertNotNull(repo.state.value.progressUploadError)
        assertEquals(34000L, store.value.accounts.getValue(uid).pending.getValue(card.id).entry.positionMs)
        api.uploadError = null
        advanceTimeBy(14_999); runCurrent()
        assertEquals(1, api.uploaded.size)
        advanceTimeBy(1); runCurrent()
        assertEquals(listOf(12000L, 34000L), api.uploaded.map { it.position })
        assertNull(repo.state.value.progressUploadError)
        assertEquals(0, repo.state.value.pendingProgressCount)
    }

    @Test fun forceFlushExpeditesWaitingTimerWithoutReplayingAnInflightWrite() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val owner = repo.ownerKey
        repo.reportProgress(entry, 60000, false, owner); runCurrent()
        assertEquals(1, api.uploaded.size)
        repo.reportProgress(entry.copy(positionMs = 16000), 60000, false, owner); runCurrent()
        advanceTimeBy(5000); runCurrent()
        assertEquals(1, api.uploaded.size)
        api.onUpload = { repo.flushProgress(owner) }
        repo.flushProgress(owner); runCurrent()
        assertEquals(2, api.uploaded.size)
        assertEquals(16000L, api.uploaded.last().position)
        advanceTimeBy(20000); runCurrent()
        assertEquals(2, api.uploaded.size)
    }

    @Test fun explicitRefreshImmediatelyRetriesDurableFailedProgress() = runTest {
        val store = signedStore(); val api = Gateway().apply { uploadError = IOException("offline") }
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        repo.reportProgress(entry, 60000, true, repo.ownerKey); runCurrent()
        assertEquals(1, api.uploaded.size)
        assertEquals(1, repo.state.value.pendingProgressCount)
        api.uploadError = null
        repo.refresh(); runCurrent()
        assertEquals(2, api.uploaded.size)
        assertEquals(0, repo.state.value.pendingProgressCount)
    }

    @Test fun newerProgressQueuedDuringUploadSurvivesOlderAcknowledgement() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent(); repo.setSyncEnabled(true)
        val owner = repo.ownerKey
        api.onUpload = { api.onUpload = null; repo.reportProgress(entry.copy(positionMs = 20000), 60000, false, owner) }
        repo.reportProgress(entry, 60000, true, owner); runCurrent()
        assertEquals(20000L, store.value.accounts.getValue(uid).pending.getValue(card.id).entry.positionMs)
        advanceTimeBy(15000); runCurrent()
        assertEquals(2, api.uploaded.size)
        assertTrue(store.value.accounts.getValue(uid).pending.isEmpty())
    }

    @Test fun uncertainFavoriteIsPersistedBeforeWriteAndNeverAutomaticallyReplayed() = runTest {
        val store = signedStore(); val api = Gateway().apply { writeError = IOException("lost reply") }
        val repo = repository(store, api); runCurrent()
        api.beforeFavoriteWrite = { assertTrue(store.value.accounts.getValue(uid).favoriteAttempts.containsKey(card.id)) }
        repo.setFavorite(card, true, repo.ownerKey); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        assertTrue(repo.state.value.favoriteUncertainIds.contains(card.id))
        repo.setFavorite(card, true, repo.ownerKey); repo.refresh(); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        repo.resolveFavorite(card.id); runCurrent()
        assertFalse(repo.state.value.favoriteUncertainIds.contains(card.id))
        assertEquals(1, api.setFavoriteCalls)
    }

    @Test fun favoriteCodeZeroWithoutShelfChangeRemainsUnconfirmed() = runTest {
        val store = signedStore(); val api = Gateway().apply { applyFavorite = false }
        val repo = repository(store, api); runCurrent()
        repo.setFavorite(card, true, repo.ownerKey); advanceTimeBy(700); runCurrent()
        assertTrue(repo.state.value.favorites.isEmpty())
        assertTrue(card.id in repo.state.value.favoriteUncertainIds)
        assertNull(repo.state.value.favoriteRemovalIssue)
        assertEquals(1, api.setFavoriteCalls)
    }

    private fun TestScope.attemptRemoval(store: MemoryStore, api: Gateway): AccountRepository {
        api.favoritesValue = listOf(CloudFavorite(series, 1700000000000))
        val repo = repository(store, api); runCurrent()
        repo.setFavorite(card, false); advanceTimeBy(700); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        return repo
    }

    @Test fun confirmedRemovalNeedsNoLocalFallback() = runTest {
        val repo = attemptRemoval(signedStore(), Gateway())
        assertTrue(repo.state.value.favorites.isEmpty())
        assertNull(repo.state.value.favoriteRemovalIssue)
    }

    @Test fun removalUsesFreshShelfTypeBeyondTheLocalDisplayLimit() = runTest {
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1000, 2))
            applyFavorite = false
        }
        val repo = repository(signedStore(), api)
        runCurrent()
        val other = (1..200).map { CloudFavorite(Series(it.toString(), "其他剧 $it"), 2000L + it) }
        api.favoritesValue = other + CloudFavorite(series, 1000, 7)
        api.beforeFavoriteWrite = { api.favoritesValue = other }
        repo.setFavorite(card, false)
        runCurrent()
        assertEquals(listOf(Triple(card.id, false, 7)), api.favoriteWrites)
        assertEquals(200, repo.state.value.favorites.size)
        assertFalse(card.id in repo.state.value.favoriteUncertainIds)
        assertEquals("已取消收藏", repo.state.value.message)
    }

    @Test fun partialShelfCannotConfirmRemovalOrReplayTheRequest() = runTest {
        val folder = FavoriteFolder("32", "喜欢", setOf(card.id))
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1000))
            folderValue = listOf(folder)
        }
        val repo = repository(signedStore(), api)
        runCurrent()
        api.beforeFavoriteWrite = { api.incompleteShelf = true }
        repo.setFavorite(card, false)
        runCurrent()
        repo.refresh()
        runCurrent()
        repo.resolveFavorite(card.id)
        runCurrent()
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        assertTrue(card.id in repo.state.value.favoriteUncertainIds)
        assertNotNull(repo.state.value.favoriteRemovalIssue)
        api.incompleteShelf = false
        repo.resolveFavorite(card.id)
        runCurrent()
        assertTrue(repo.state.value.favorites.isEmpty())
        assertTrue(repo.state.value.favoriteUncertainIds.isEmpty())
        assertEquals(listOf(Triple(card.id, false, 2)), api.favoriteWrites)
    }

    @Test fun confirmedRemovalClearsEveryOldMembershipBeforeReaddingWithoutReadingFoldersAgain() = runTest {
        val store = signedStore()
        val other = CloudFavorite(Series("7300000000000000002", "另一部"), 1699999999999)
        val original = listOf(CloudFavorite(series, 1700000000000), other)
        val folders = listOf(
            FavoriteFolder("32", "喜欢", setOf(card.id, other.series.id)),
            FavoriteFolder("33", "周末", setOf(card.id), partial = true),
        )
        val api = Gateway().apply {
            favoritesValue = original
            folderValue = folders
            applyFavorite = false
        }
        val repo = repository(store, api)
        runCurrent()
        assertEquals(folders, repo.state.value.favoriteFolders)
        api.beforeFolderReturn = { fail("Write confirmation must not fetch folders") }
        api.beforeFavoriteWrite = { api.favoritesValue = listOf(other) }
        repo.setFavorite(card, false)
        runCurrent()
        val expected = listOf(folders[0].copy(seriesIds = setOf(other.series.id)), folders[1].copy(seriesIds = emptySet()))
        assertEquals(expected, repo.state.value.favoriteFolders)
        assertEquals(expected, store.value.accounts.getValue(uid).favoriteFolders)
        api.beforeFavoriteWrite = { api.favoritesValue = original }
        repo.setFavorite(card, true)
        runCurrent()
        assertEquals(2, api.setFavoriteCalls)
        assertTrue(repo.state.value.favorites.any { it.card.id == card.id })
        assertEquals(expected, repo.state.value.favoriteFolders)
    }

    @Test fun preflightNoticesAnExternalRemovalBeforeReaddingToTheShelf() = runTest {
        val folder = FavoriteFolder("32", "喜欢", setOf(card.id))
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1700000000000))
            folderValue = listOf(folder)
        }
        val repo = repository(signedStore(), api)
        runCurrent()
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        api.favoritesValue = emptyList()
        repo.setFavorite(card, true)
        runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        assertEquals(listOf(folder.copy(seriesIds = emptySet())), repo.state.value.favoriteFolders)
    }

    @Test fun hiddenRemovalSurvivesRefreshAndRestartUntilExplicitlyFavoritedAgain() = runTest {
        for (stillOnShelf in listOf(true, false)) {
            val store = signedStore(); val api = Gateway().apply { applyFavorite = false }
            val repo = attemptRemoval(store, api)
            val issue = requireNotNull(repo.state.value.favoriteRemovalIssue)
            assertEquals(card.id, issue.seriesId)
            assertEquals(card.title, issue.title)
            assertEquals(card.id, repo.state.value.favorites.single().card.id)
            assertTrue(card.id in repo.state.value.favoriteUncertainIds)
            repo.hideFavoriteLocally(issue); runCurrent()
            assertNull(repo.state.value.favoriteRemovalIssue)
            assertEquals(setOf(card.id), store.value.accounts.getValue(uid).hiddenFavoriteIds)
            repo.refresh(); runCurrent()
            assertTrue(repo.state.value.favorites.isEmpty())
            val restored = repository(store, api); runCurrent()
            assertTrue(restored.state.value.favorites.isEmpty())
            assertFalse(card.id in restored.state.value.favoriteUncertainIds)
            assertEquals(1, api.setFavoriteCalls)

            // The earlier removal may have propagated since the last refresh.
            if (!stillOnShelf) api.favoritesValue = emptyList()
            api.applyFavorite = true
            restored.setFavorite(card, true); runCurrent()
            assertEquals(if (stillOnShelf) 1 else 2, api.setFavoriteCalls)
            assertEquals(card.id, restored.state.value.favorites.single().card.id)
            assertTrue(store.value.accounts.getValue(uid).hiddenFavoriteIds.isEmpty())
        }
    }

    @Test fun pendingRemovalCheckOffersLocalHideWhenStillPresentOrUnreadableWithoutReplayingWrite() = runTest {
        for (offline in listOf(false, true)) {
            val api = Gateway().apply { applyFavorite = false }
            val repo = attemptRemoval(signedStore(), api)
            val first = requireNotNull(repo.state.value.favoriteRemovalIssue)
            repo.dismissFavoriteRemoval(first)
            assertNull(repo.state.value.favoriteRemovalIssue)
            if (offline) api.favoritesError = IOException("offline")
            repo.resolveFavorite(card.id); runCurrent()
            val current = requireNotNull(repo.state.value.favoriteRemovalIssue)
            repo.hideFavoriteLocally(first); runCurrent()
            assertEquals(card.id, repo.state.value.favorites.single().card.id)
            repo.hideFavoriteLocally(current); runCurrent()
            assertTrue(repo.state.value.favorites.isEmpty())
            assertEquals(1, api.setFavoriteCalls)
        }
    }

    @Test fun recheckingAnEventuallyRemovedFavoriteClosesThePromptWithoutAnotherWrite() = runTest {
        val folder = FavoriteFolder("32", "喜欢", setOf(card.id))
        val api = Gateway().apply { applyFavorite = false; folderValue = listOf(folder) }
        val repo = attemptRemoval(signedStore(), api)
        val issue = requireNotNull(repo.state.value.favoriteRemovalIssue)
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        api.favoritesValue = emptyList()
        repo.resolveFavorite(card.id, issue); runCurrent()
        assertNull(repo.state.value.favoriteRemovalIssue)
        assertTrue(repo.state.value.favorites.isEmpty())
        assertEquals(listOf(folder.copy(seriesIds = emptySet())), repo.state.value.favoriteFolders)
        assertTrue(repo.state.value.favoriteUncertainIds.isEmpty())
        assertTrue(repo.state.value.hiddenFavoriteIds.isEmpty())
        assertEquals(1, api.setFavoriteCalls)
    }

    @Test fun restoringAnOlderCloudFavoriteKeepsItWithinTheLocalShelfLimit() = runTest {
        val api = Gateway().apply { applyFavorite = false }
        val repo = attemptRemoval(signedStore(), api)
        repo.hideFavoriteLocally(requireNotNull(repo.state.value.favoriteRemovalIssue)); runCurrent()
        api.favoritesValue = (1..com.hongguo.android.LibraryCodec.MAX_ENTRIES).map {
            CloudFavorite(Series(it.toString(), "剧集 $it"), 1700000000000L + it)
        } + api.favoritesValue
        repo.refresh(); runCurrent()
        repo.setFavorite(card, true); runCurrent()
        repo.refresh(); runCurrent()
        assertEquals(card.id, repo.state.value.favorites.first().card.id)
        assertEquals(1, api.setFavoriteCalls)
    }

    @Test fun refusedRemovalCanBeHiddenButDiskFailureKeepsFavoriteVisible() = runTest {
        val store = signedStore()
        val api = Gateway().apply { writeError = AccountProtocolException("拒绝", errorCode = 101144, businessRefusal = true) }
        val repo = attemptRemoval(store, api)
        val issue = requireNotNull(repo.state.value.favoriteRemovalIssue)
        assertFalse(card.id in repo.state.value.favoriteUncertainIds)
        store.failSave = true
        repo.hideFavoriteLocally(issue); runCurrent()
        assertTrue(store.value.accounts.getValue(uid).hiddenFavoriteIds.isEmpty())
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        assertEquals(1, api.setFavoriteCalls)
    }

    @Test fun switchingAccountsInvalidatesLocalRemovalPromptForTheSameSeries() = runTest {
        val api = Gateway().apply { applyFavorite = false }
        val repo = attemptRemoval(signedStore(), api)
        val first = requireNotNull(repo.state.value.favoriteRemovalIssue)
        api.profileValue = CloudProfile("7000000000000000002", "另一账号")
        repo.completeWebLogin("sessionid=other-fixture"); runCurrent()
        assertEquals(api.profileValue.id, repo.state.value.profile?.id)
        assertNull(repo.state.value.favoriteRemovalIssue)
        repo.setFavorite(card, false); advanceTimeBy(700); runCurrent()
        val second = requireNotNull(repo.state.value.favoriteRemovalIssue)
        repo.hideFavoriteLocally(first); runCurrent()
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        repo.hideFavoriteLocally(second); runCurrent()
        assertTrue(repo.state.value.favorites.isEmpty())
        api.profileValue = CloudProfile(uid, "测试账号")
        repo.completeWebLogin("sessionid=original-fixture"); runCurrent()
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        assertEquals(2, api.setFavoriteCalls)
    }

    @Test fun favoriteBusinessRefusalClearsUncertainGuardAndReportsCode() = runTest {
        val store = signedStore()
        val api = Gateway().apply {
            writeError = AccountProtocolException("账号接口不可用（错误码 101144）", errorCode = 101144, businessRefusal = true)
        }
        val repo = repository(store, api); runCurrent()
        repo.setFavorite(card, true, repo.ownerKey); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        assertFalse(card.id in repo.state.value.favoriteUncertainIds)
        assertTrue(repo.state.value.message.orEmpty().contains("101144"))
    }

    @Test fun favoriteConfirmsAfterBriefPropagationDelayWithoutReplayingWrite() = runTest {
        val store = signedStore()
        var readsAfterWrite = 0
        val api = Gateway().apply { applyFavorite = false }
        val repo = repository(store, api); runCurrent()
        api.beforeFavoriteWrite = {
            api.beforeFavoriteReadReturn = {
                readsAfterWrite++
                if (readsAfterWrite == 1) {
                    // First read-back returns empty snapshot; propagate before the 600ms recheck read.
                    api.favoritesValue = listOf(CloudFavorite(Series(card.id, card.title, card.cover), 1700000000123))
                }
            }
        }
        repo.setFavorite(card, true, repo.ownerKey)
        advanceTimeBy(700); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        assertTrue(repo.state.value.favorites.any { it.card.id == card.id })
        assertFalse(card.id in repo.state.value.favoriteUncertainIds)
        assertEquals("已收藏", repo.state.value.message)
    }

    @Test fun confirmedFavoriteWithPartialMetadataKeepsItsTitleAndPosterAfterRefresh() = runTest {
        val api = Gateway().apply { applyFavorite = false }
        val repo = repository(signedStore(), api); runCurrent()
        api.beforeFavoriteWrite = {
            api.favoritesValue = listOf(CloudFavorite(Series(card.id, "剧集 ${card.id}"), 1700000000123))
        }
        repo.setFavorite(card, true, repo.ownerKey); runCurrent()
        repo.refresh(); runCurrent()
        val saved = repo.state.value.favorites.single()
        assertEquals(card, saved.card)
        assertEquals(1700000000123L, saved.updatedAt)
        assertEquals(1, api.setFavoriteCalls)
    }

    @Test fun favoriteRefreshCorrectsAnInflatedCachedCountAndKeepsItWhenDetailsAreMissing() = runTest {
        val cached = LibraryEntry(card.copy(episodeCount = 300), updatedAt = 1700000000123L)
        val store = signedStore(AccountCache(favorites = listOf(cached)))
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series.copy(badge = "全 167 集"), cached.updatedAt))
        }
        val repo = repository(store, api); runCurrent()
        val corrected = cached.copy(card = card.copy(episodeCount = 167))
        assertEquals(corrected, repo.state.value.favorites.single())
        api.favoritesValue = listOf(CloudFavorite(Series(card.id, "剧集 ${card.id}"), cached.updatedAt))
        repo.refresh(); runCurrent()
        assertEquals(corrected, store.value.accounts.getValue(uid).favorites.single())
        assertEquals(0, api.setFavoriteCalls)
    }

    @Test fun readsAnEmptyFolderEvenWithoutAnyFavoritesAndPreservesItOffline() = runTest {
        val folder = FavoriteFolder("32", "周末", emptySet())
        val api = Gateway().apply { folderValue = listOf(folder) }
        val repo = repository(signedStore(), api)
        runCurrent()
        assertTrue(repo.state.value.favorites.isEmpty())
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        api.folderValue = null
        repo.refresh(); runCurrent()
        assertTrue(repo.state.value.foldersUnavailable)
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        api.folderValue = emptyList()
        repo.refresh(); runCurrent()
        assertFalse(repo.state.value.foldersUnavailable)
        assertTrue(repo.state.value.favoriteFolders.isEmpty())
    }

    @Test fun aFailedDetailReadKeepsOnlyPriorMembersStillOnTheShelfAndAConfirmedEmptyClearsThem() = runTest {
        val folder = FavoriteFolder("32", "周末", setOf(card.id))
        val store = signedStore()
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1700000000000))
            folderValue = listOf(folder)
        }
        val repo = repository(store, api)
        runCurrent()
        val unavailable = folder.copy(seriesIds = emptySet(), partial = true, detailUnavailable = true)
        api.folderValue = listOf(unavailable)
        repo.refresh(); runCurrent()
        assertEquals(setOf(card.id), repo.state.value.favoriteFolders.single().seriesIds)
        assertTrue(repo.state.value.favoriteFolders.single().partial)
        val restored = AccountDiskCodec.decode(AccountDiskCodec.encode(store.value)).accounts.getValue(uid)
        assertEquals(repo.state.value.favoriteFolders, restored.favoriteFolders)
        api.folderValue = listOf(folder.copy(seriesIds = emptySet()))
        repo.refresh(); runCurrent()
        assertEquals(folder.copy(seriesIds = emptySet()), repo.state.value.favoriteFolders.single())
        assertEquals(1, repo.state.value.favorites.size)
    }

    @Test fun foldersSurviveOfflineRefreshAndAreNeverShownToGuestsOrWrittenToTheServer() = runTest {
        val folder = FavoriteFolder("32", "喜欢", setOf(card.id))
        val store = signedStore()
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1700000000000))
            folderValue = listOf(folder)
        }
        val repo = repository(store, api)
        runCurrent()
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        assertEquals(listOf(folder), AccountDiskCodec.decode(AccountDiskCodec.encode(store.value)).accounts.getValue(uid).favoriteFolders)
        api.folderValue = null
        repo.refresh(); runCurrent()
        assertEquals(listOf(folder), repo.state.value.favoriteFolders)
        assertTrue(repo.state.value.foldersUnavailable)
        assertNull(repo.state.value.favoritesError)
        assertEquals(card.id, repo.state.value.favorites.single().card.id)
        repo.logout(); runCurrent()
        assertTrue(repo.state.value.favoriteFolders.isEmpty())
        assertEquals(0, api.setFavoriteCalls)
    }

    @Test fun optionalFoldersNeverDelayTheShelfOrReturnAfterLogout() = runTest {
        val store = signedStore()
        val api = Gateway().apply {
            favoritesValue = listOf(CloudFavorite(series, 1700000000000))
            folderValue = listOf(FavoriteFolder("32", "喜欢", setOf(card.id)))
        }
        val repo = repository(store, api)
        var reached = false
        api.beforeFolderReturn = {
            assertEquals(card.id, repo.state.value.favorites.single().card.id)
            reached = true
            repo.logout()
        }
        runCurrent()
        assertTrue(reached)
        assertNull(repo.state.value.profile)
        assertTrue(repo.state.value.favoriteFolders.isEmpty())
        assertTrue(repo.state.value.favorites.isEmpty())
    }

    @Test fun oldFavoriteListReadCannotOverrideAConfirmedNewShelf() = runTest {
        val store = signedStore(); val api = Gateway()
        val repo = repository(store, api); runCurrent()
        api.beforeFavoriteReadReturn = {
            api.beforeFavoriteReadReturn = null
            repo.setFavorite(card, true, repo.ownerKey)
            // Finish the newer operation before allowing this captured old response to return.
            runCurrent()
            assertTrue(repo.state.value.favorites.any { it.card.id == card.id })
        }
        repo.refresh(); runCurrent()
        assertEquals(1, api.setFavoriteCalls)
        assertTrue(repo.state.value.favorites.any { it.card.id == card.id })
        assertFalse(card.id in repo.state.value.favoriteUncertainIds)
    }

    @Test fun wrongSmsCodeStaysOnTheCodeStepWhileAnEndedSessionDoesNot() = runTest {
        val login = Login().apply { verifyError = PhoneLogin.Failure("验证码有误", 1102, canRetryCode = true) }
        val repo = repository(MemoryStore(), Gateway(), login); runCurrent()
        repo.sendSms("13800138000"); runCurrent()
        repo.verifySms("123456"); runCurrent()
        assertEquals(PhoneStep.CODE_SENT, repo.state.value.phoneStep)
        assertFalse(repo.state.value.busy)
        assertEquals(1, login.verifies)
        login.verifyError = PhoneLogin.Failure("验证码已失效", 1103)
        repo.verifySms("654321"); runCurrent()
        assertEquals(PhoneStep.IDLE, repo.state.value.phoneStep)
        assertEquals(2, login.verifies)
        repo.verifySms("111111"); runCurrent()
        assertEquals(2, login.verifies)
    }

    @Test fun smsVerificationChallengeIsShownUntilAnotherLoginStarts() = runTest {
        val login = Login().apply { sendError = PhoneLogin.Failure("需要滑块验证", 1105, needsWebsite = true) }
        val repo = repository(MemoryStore(), Gateway(), login); runCurrent()
        repo.sendSms("13800138000"); runCurrent()
        assertEquals("需要滑块验证", repo.state.value.message)
        assertEquals(PhoneStep.IDLE, repo.state.value.phoneStep)
        repo.startQrLogin(); runCurrent()
        assertNull(repo.state.value.message)
        assertNotNull(repo.state.value.qrBytes)
    }

    @Test fun smsUncertainSendPersistsCooldownAndNeverAutomaticallyResends() = runTest {
        val store = MemoryStore(); val api = Gateway(); val login = Login().apply { sendError = IOException("timeout") }
        val repo = repository(store, api, login); runCurrent()
        repo.sendSms("13800000000"); runCurrent()
        assertEquals(1, login.sends)
        assertTrue(store.value.smsRetryAt > 1700000000000)
        repo.sendSms("13800000000"); runCurrent()
        assertEquals(1, login.sends)
        advanceTimeBy(61000); runCurrent()
        assertEquals(0, repo.state.value.phoneRemainingSeconds)
        assertEquals(1, login.sends)
    }

    @Test fun qrExpiryStopsPollingWithoutAutomaticRefresh() = runTest {
        val store = MemoryStore(); val api = Gateway(); val login = Login()
        val repo = repository(store, api, login); runCurrent()
        repo.startQrLogin(); runCurrent()
        assertNotNull(repo.state.value.qrBytes)
        advanceTimeBy(5000); runCurrent()
        assertNull(repo.state.value.qrBytes)
        assertEquals(1, login.polls)
        advanceTimeBy(30000); runCurrent()
        assertEquals(1, login.polls)
    }

    @Test fun internationalPhoneNumberCanSendSms() = runTest {
        val login = Login()
        val repo = repository(MemoryStore(), Gateway(), login); runCurrent()
        repo.sendSms("+852 91234567"); runCurrent()
        assertEquals(1, login.sends)
        assertEquals(PhoneStep.CODE_SENT, repo.state.value.phoneStep)
    }
}
