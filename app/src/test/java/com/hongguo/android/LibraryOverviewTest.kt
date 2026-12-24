package com.hongguo.android

import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.protocol.CloudProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryOverviewTest {
    private fun card(id: Int, count: Int = 20) = DramaCard(id.toString(), "剧$id", "", count, "")
    private fun watch(id: Int, completed: Boolean = false, index: Int = 18) =
        LibraryEntry(card(id), episodeIndex = index, completed = completed)
    private fun follow(id: Int, baseline: Int = 18) = FollowingEntry(card(id), baseline, 1, true)
    private fun favorite(id: Int) = ChaseFavorite(LibraryEntry(card(id)), onDevice = true, inAccount = false)

    @Test fun previewPrefersPartialEpisodesThenUpdatesAndFillsRemainingSlotsWithDistinctFavorites() {
        val history = listOf(watch(1), watch(2, true), watch(3), watch(4, true), watch(5))
        val following = listOf(follow(1), follow(2), follow(6), follow(7))
        val saved = (1..10).map(::favorite)
        val result = overviewItems(history, following, saved)
        assertEquals(listOf("1", "3", "4"), result.watching.map { it.card.id })
        assertEquals(listOf("2", "6"), result.updates.map { it.card.id })
        assertEquals(listOf("5", "7", "8"), result.favorites.map { it.card.id })
        assertEquals(10, saved.size)
        assertEquals(4, following.size)
    }

    @Test fun completedAndCaughtUpShowsAreNotOfferedAsUnfinishedEpisodes() {
        val result = overviewItems(listOf(watch(1, true, 20), watch(2, true, 20)),
            listOf(follow(1, 20)), emptyList())
        assertTrue(result.watching.isEmpty())
        assertTrue(result.updates.isEmpty())
    }

    @Test fun anExistingBacklogIsNotAnUpdateAndTheNextEpisodeUsesTheFreshCatalogue() {
        val history = listOf(watch(1, true).copy(card = card(1, 18)))
        val before = overviewItems(history, listOf(follow(1, 20)), emptyList())
        assertEquals("1", before.watching.single().card.id)
        assertTrue(before.updates.isEmpty())
        val after = overviewItems(history, listOf(follow(1)), emptyList())
        assertTrue(after.watching.isEmpty())
        assertEquals("看第 19 集", after.updates.single().resumeLabel(history.single()))
    }

    @Test fun emptyListsDoNotProducePlaceholderCards() {
        assertEquals(OverviewItems(emptyList(), emptyList(), emptyList()), overviewItems(emptyList(), emptyList(), emptyList()))
    }

    @Test fun releasedReservationsUseAliasesAndNeverCarryCloudItemsAcrossAccounts() {
        val account = AccountState(
            profile = CloudProfile("A", "A"), sessionStatus = AccountSessionStatus.LOGGED_IN,
            reservations = listOf(watch(1), watch(2), watch(3)),
            reservationOnlineIds = setOf("1", "2"), reservationItemIds = mapOf("1" to "10"),
        )
        val device = listOf(
            LocalReservation("10", card(10)), LocalReservation("4", card(4), online = true), LocalReservation("5", card(5)),
        )
        fun released(owner: String?, source: AccountState = account) =
            releasedReservations(source, device, owner).map { it.card.id }
        assertEquals(listOf("1", "4", "2"), released("A"))
        assertEquals(listOf("4"), released("B"))
        assertEquals(listOf("4"), released(null))
        assertEquals(listOf("4"), released("A", account.copy(sessionStatus = AccountSessionStatus.SIGNED_OUT)))
        assertTrue(releasedReservations(account, emptyList(), "B").isEmpty())
        assertEquals(3, account.reservations.size)
    }

    @Test fun releasedPreviewsFollowUpdatesAndTakePrecedenceOverFavorites() {
        val released = (1..6).map { watch(it) }
        val items = overviewItems(listOf(watch(1)), listOf(follow(2)), (1..8).map(::favorite), released = released)
        assertEquals(listOf("3", "4", "5"), items.released.map { it.card.id })
        assertEquals(listOf("6", "7", "8"), items.favorites.map { it.card.id })
        val hidden = overviewItems(listOf(watch(1)), listOf(follow(2)), emptyList(), released = released.take(2))
        assertTrue(hidden.released.isEmpty())
    }
}
