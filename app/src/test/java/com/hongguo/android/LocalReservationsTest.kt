// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class LocalReservationsTest {
    private val id = "9134567890123456789"
    private val record = LocalReservation(id, DramaCard(id, "预约测试", "cover", 0, "summary"), "预计明日上线")
    private val onlineCard = record.card.copy(id = "123", episodeCount = 4, firstEpisodeVid = "888")

    private class Memory : LocalReservationStorage {
        var disk = LocalReservationState(ready = true)
        var invalid = false
        var full = false
        override fun read(): LocalReservationState {
            if (invalid) throw IOException()
            return disk
        }
        override fun write(state: LocalReservationState) {
            if (full) throw IOException()
            disk = LocalReservationFile.decode(LocalReservationFile.encode(state))
        }
    }

    private val storage = Memory()
    private val sent = mutableListOf<String>()
    private val dismissed = mutableListOf<String>()
    private var now = 1_800_000_000_000L
    private fun CoroutineScope.controller(check: suspend (LocalReservation) -> LocalReservation = { it }) =
        LocalReservationController(this, storage, check,
            { key, _ -> sent.add(key) }, { dismissed.add(it) }, { now })

    @Test fun persistencePreservesExactIdentifiersAndDropsTransientState() {
        val data = LocalReservationState(
            entries = listOf(record.copy(card = onlineCard, online = true, checkedAt = now, publishAt = now - 2000)),
            remindersEnabled = true, ready = true, refreshing = true, error = "temporary",
        )
        assertEquals(data.copy(refreshing = false, error = null), LocalReservationFile.decode(LocalReservationFile.encode(data)))
        assertThrows(Exception::class.java) { LocalReservationFile.decode("""{"entries":[{}]}""") }
    }

    @Test fun backupRestoreSkipsNetworkAndNotificationsAndPreservesReminderChoice() = runTest {
        val controller = controller { error("Restoring a file must not trigger a lookup") }
        storage.disk = storage.disk.copy(remindersEnabled = true)
        val addition = record.copy(card = onlineCard, online = true)
        assertTrue(controller.entriesForBackup().isEmpty())
        storage.full = true
        assertTrue(runCatching { controller.restoreMissing(listOf(addition)) }.isFailure)
        assertTrue(controller.entriesForBackup().isEmpty())
        storage.full = false
        assertEquals(1, controller.restoreMissing(listOf(addition)))
        assertEquals(0, controller.restoreMissing(listOf(record)))
        assertEquals(listOf(addition), controller.entriesForBackup())
        assertTrue(storage.disk.remindersEnabled)
        assertTrue(sent.isEmpty())
        assertTrue(dismissed.isEmpty())
    }

    @Test fun guestListSurvivesLogoutAndHidesAnyCachedAccountRecords() {
        val state = AccountState(reservations = listOf(LibraryEntry(onlineCard)), reservationOnlineIds = setOf("123"),
            reservationItemIds = mapOf("123" to id), reservationsError = "账号错误")
        for (status in AccountSessionStatus.entries.filterNot { it == AccountSessionStatus.LOGGED_IN }) {
            val guest = state.copy(sessionStatus = status).withDeviceReservations(listOf(record))
            val key = guest.reservations.single().card.id
            assertEquals("reservation:$id", key)
            assertEquals(id, guest.localReservationIds[key])
            assertEquals(record.releaseText, guest.reservationReleaseTexts[key])
            assertTrue(guest.cloudReservationCards.isEmpty())
            assertTrue(guest.reservationOnlineIds.isEmpty())
            assertNull(guest.reservationsError)
        }
    }

    @Test fun mergeUsesAliasesRatherThanTitlesAndKeepsSeparateCancelTargets() {
        val other = onlineCard.copy(id = "456")
        val account = AccountState(sessionStatus = AccountSessionStatus.LOGGED_IN,
            reservations = listOf(LibraryEntry(onlineCard), LibraryEntry(other)),
            reservationOnlineIds = setOf("123", "456"), reservationItemIds = mapOf("123" to id))
        val display = account.withDeviceReservations(listOf(record))
        assertEquals(2, display.reservations.size)
        assertEquals(id, display.localReservationIds["123"])
        assertEquals(onlineCard, display.cloudReservationCards["123"])
        assertEquals(onlineCard, display.reservationCard(id))
        assertEquals(onlineCard, display.reservationCard("123"))
        assertEquals(other, display.reservationCard("456"))
        assertEquals(account.reservationOnlineIds, display.reservationOnlineIds)
        assertTrue(account.localReservationIds.isEmpty())
        assertEquals(account.reservations, account.withDeviceReservations(emptyList()).reservations)
    }

    @Test fun onlineLocalCardKeepsOriginalPendingCloudCardForCancellation() {
        val original = record.card.copy(id = "reservation:$id")
        val account = AccountState(sessionStatus = AccountSessionStatus.LOGGED_IN,
            reservations = listOf(LibraryEntry(original)), reservationItemIds = mapOf(original.id to id))
        val display = account.withDeviceReservations(listOf(record.copy(online = true, card = onlineCard)))
        assertEquals(onlineCard, display.reservations.single().card)
        assertEquals(setOf("123"), display.reservationOnlineIds)
        assertEquals(original, display.cloudReservationCards["123"])
        assertEquals(id, display.reservationItemIds["123"])
    }

    @Test fun duplicateRequestsAndStaleConfirmationsCannotModifyOtherRecords() = runTest {
        val controller = controller()
        controller.reserve(record) { false }.join()
        assertTrue(storage.disk.entries.isEmpty())
        repeat(2) { controller.reserve(record) { true }.join() }
        controller.cancel(id) { false }.join()
        assertEquals(listOf(record.id), storage.disk.entries.map { it.id })
        controller.cancel(id) { true }.join()
        assertTrue(storage.disk.entries.isEmpty())
        assertEquals(listOf(id), dismissed)
    }

    @Test fun releaseNotificationRequiresOptInAndSuccessfulDurableTransition() = runTest {
        var checks = 0
        val controller = controller { checks++; it.copy(online = true, card = onlineCard) }
        storage.disk = storage.disk.copy(entries = listOf(record))
        controller.setReminders(true).join()
        storage.full = true
        controller.refresh().join()
        assertTrue(sent.isEmpty())
        assertFalse(storage.disk.entries.single().online)
        assertNotNull(controller.state.value.error)
        storage.full = false
        controller.refresh().join()
        assertEquals(listOf(onlineCard.id), sent)
        assertEquals(onlineCard, storage.disk.entries.single().card)
        val restarted = controller { error("already released") }
        restarted.refresh(manual = true).join()
        assertEquals(2, checks)
        assertTrue(restarted.state.value.remindersEnabled)
        assertEquals(listOf(onlineCard.id), sent)
        restarted.setReminders(false).join()
        assertEquals(listOf(onlineCard.id), dismissed)
    }

    @Test fun enablingRemindersDoesNotReplayPreviouslyReleasedTitles() = runTest {
        val controller = controller { it.copy(online = true, card = onlineCard) }
        controller.reserve(record) { true }.join()
        controller.refresh().join()
        controller.setReminders(true).join()
        controller.refresh(true).join()
        assertTrue(sent.isEmpty())
    }

    @Test fun cancellingDuringLookupAndReAddingDoesNotResurrectTheOldResult() = runTest {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        var calls = 0
        val controller = controller {
            if (++calls > 1) return@controller it
            started.complete(Unit)
            release.await()
            it.copy(online = true, card = onlineCard)
        }
        storage.disk = storage.disk.copy(entries = listOf(record))
        controller.setReminders(true).join()
        val refresh = controller.refresh()
        started.await()
        controller.cancel(id) { true }.join()
        controller.reserve(record.copy()) { true }.join()
        release.complete(Unit)
        refresh.join()
        runCurrent()
        assertFalse(storage.disk.entries.single().online)
        assertEquals(listOf(record.id), storage.disk.entries.map { it.id })
        assertTrue(sent.isEmpty())
        assertFalse(controller.state.value.refreshing)
    }

    @Test fun checksThrottleUnlessManuallyRequestedOrPublishTimeHasArrived() = runTest {
        var calls = 0
        val controller = controller { calls++; it }
        controller.reserve(record.copy(publishAt = now + 500)) { true }.join()
        controller.refresh().join()
        controller.refresh().join()
        assertEquals(1, calls)
        controller.refresh(true).join()
        assertEquals(2, calls)
        now += 500
        controller.refresh().join()
        assertEquals(3, calls)
        assertFalse(storage.disk.entries.single().online)
    }

    @Test fun failedReadPreventsOverwriteAndNetworkErrorsLeaveRecordsIntact() = runTest {
        storage.disk = storage.disk.copy(entries = listOf(record))
        storage.invalid = true
        val controller = controller { throw IOException() }
        controller.reserve(record.copy(id = "223")) { true }.join()
        assertFalse(controller.state.value.ready)
        storage.invalid = false
        controller.refresh(true).join()
        assertTrue(controller.state.value.ready)
        assertNotNull(controller.state.value.error)
        assertEquals(listOf(record.id), storage.disk.entries.map { it.id })
        assertTrue(sent.isEmpty())
    }

    @Test fun newReservationCapturesSeriesLinkBeforePreviewDisappears() = runTest {
        val added = controller { it.copy(card = it.card.copy(id = onlineCard.id)) }
        added.reserve(record) { true }.join()
        runCurrent()
        assertEquals(onlineCard.id, storage.disk.entries.single().card.id)
        val restarted = controller {
            assertEquals(onlineCard.id, it.card.id)
            it.copy(card = onlineCard, online = true)
        }
        restarted.refresh(manual = true).join()
        assertTrue(storage.disk.entries.single().online)
    }

    @Test fun failedFirstBatchLeavesRoomForOtherTitlesAndRetriesSoon() = runTest {
        val requests = mutableListOf<String>()
        storage.disk = storage.disk.copy(entries = (1..13).map {
            record.copy(id = "$it", card = record.card.copy(id = "$it"))
        })
        val local = controller { requests.add(it.id); throw IOException() }
        local.refresh().join()
        assertEquals(12, requests.size)
        controller { requests.add(it.id); it }.refresh().join()
        assertEquals((1..13).map { it.toString() }, requests)
        now += 5 * 60_000
        controller { requests.add(it.id); it }.refresh().join()
        assertEquals(25, requests.size)
    }

    @Test fun twoPendingItemsMappingToTheSameSeriesNotifyOnceAndCancelTogether() = runTest {
        val other = record.copy(id = "77", card = record.card.copy(id = "77"))
        storage.disk = storage.disk.copy(entries = listOf(record, other), remindersEnabled = true)
        val local = controller { it.copy(card = onlineCard, online = true) }
        local.refresh().join()
        val merged = storage.disk.entries.single()
        assertEquals(listOf(onlineCard.id), sent)
        val shelf = AccountState().withDeviceReservations(storage.disk.entries)
        for (key in listOf(id, "77", onlineCard.id)) assertEquals(onlineCard, shelf.reservationCard(key))
        local.cancel(merged.id) { true }.join()
        assertTrue(storage.disk.entries.isEmpty())
        assertEquals(listOf(onlineCard.id), dismissed)
    }
}
