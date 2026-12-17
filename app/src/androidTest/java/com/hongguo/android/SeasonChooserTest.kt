// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasNoClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.Series
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SeasonChooserTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun season(number: Int, upcoming: Boolean = false) = RelatedWork(
        Series("98765432101029$number", "选集测试第${number}季"), "第${number}季", upcoming,
        seasonNumber = number, episodeCount = if (upcoming) 0 else 64,
    )

    private fun screen(number: Int, related: List<RelatedWork>): HongguoUiState {
        val card = season(number).toCard()
        val detail = DramaDetail(card.id, card.title, "", "", (1..64).map { Episode("ep$it", it, "第${it}集") })
        return HongguoUiState(selectedCard = card, detail = detail, related = related, episodePosition = 30)
    }

    @Test fun compactPickerKeepsEpisodeRangeAndExposesOnlyPlayableOtherSeasons() {
        val account = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        val available = (1..10).filterNot { it == 8 }.map { season(it) }
        var state by mutableStateOf(screen(8, available))
        var played: RelatedWork? = null
        var episode = -1
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                val detail = checkNotNull(state.detail)
                EpisodeChooser(detail, state.episodePosition, Modifier.width(280.dp).height(290.dp).background(PlayerPanelColor),
                    seasons = { SeasonSelector(detail, state, account) { played = it } }) { episode = it }
            }
        }
        compose.onNodeWithTag("season_count").assertTextContains("已知 10 季")
        compose.onNodeWithTag("season_8").assertIsDisplayed().assertIsSelected().assertHasNoClickAction()
        compose.onNodeWithTag("season_9").assertIsDisplayed().performClick()
        compose.runOnIdle { assertEquals(season(9), played); assertEquals(-1, episode) }
        compose.onNodeWithTag("player_episode_range_1").assertIsSelected()
        compose.onNodeWithTag("player_episode_30").assertIsDisplayed().assertIsSelected().performClick()
        compose.runOnIdle { assertEquals(30, episode) }
        compose.onNodeWithTag("season_selector").performScrollToIndex(0)
        compose.onNodeWithTag("season_1").performClick()
        compose.runOnIdle { assertEquals(season(1), played); state = screen(2, listOf(season(1))) }
        compose.onNodeWithTag("season_2").assertIsSelected()
        compose.onNodeWithTag("season_8").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(offlinePlayback = true) }
        compose.onNodeWithTag("season_selector").assertDoesNotExist()
        compose.runOnIdle { state = screen(2, listOf(season(1).copy(season = "同IP", seasonNumber = 0))) }
        compose.onNodeWithTag("season_selector").assertDoesNotExist()
        compose.onNodeWithTag("player_episode_30").assertIsDisplayed()
    }

    @Test fun upcomingSeasonUsesLateReleaseDateAndGuestConfirmationWithoutPlaying() {
        val activity = compose.activity
        val path = kotlin.io.path.createTempFile(activity.cacheDir.toPath(), "season", ".json").toFile()
        path.delete()
        val file = LocalReservationFile(path)
        val local = LocalReservationController(CoroutineScope(activity.lifecycleScope.coroutineContext + Dispatchers.IO),
            file, { it }, { _, _ -> error("Unexpected notification") }, {})
        val factory = viewModelFactory { initializer { AccountViewModel(activity.application, local) } }
        val account = compose.runOnIdle { ViewModelProvider(activity, factory)[AccountViewModel::class.java] }
        compose.waitUntil(5_000) { account.state.value.sessionStatus != AccountSessionStatus.RESTORING }
        assumeTrue(account.state.value.sessionStatus == AccountSessionStatus.SIGNED_OUT)
        account.checkLocalReservations()
        compose.waitUntil(5_000) { account.localState.value.ready }
        val future = season(2, upcoming = true)
        val scheduled = future.copy(releaseText = "预计12月30日上线")
        var state by mutableStateOf(screen(1, listOf(future)))
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                SeasonSelector(checkNotNull(state.detail), state, account) { error("Upcoming season must not play") }
            }
        }
        val button = compose.onNodeWithTag("season_2")
        try {
            button.assertTextContains("待上线")
            compose.runOnIdle { state = screen(1, listOf(scheduled)) }
            button.assertTextContains(scheduled.releaseText).assertTextContains("本机预约").performClick()
            compose.onNodeWithText("取消").performClick()
            assertTrue(account.localState.value.entries.isEmpty())
            button.performClick()
            compose.onNodeWithTag("season_reserve_confirm").performClick()
            compose.waitUntil(5_000) { account.reservationState.value.localReservationIds.values.contains(future.series.id) }
            assertEquals(scheduled.releaseText, file.read().entries.single().releaseText)
            button.assertTextContains("已预约").performClick()
            compose.onNodeWithTag("reservation_cancel_local_confirm").performClick()
            compose.waitUntil(5_000) { account.reservationState.value.reservations.isEmpty() }
            assertTrue(file.read().entries.isEmpty())
            button.assertTextContains("本机预约")
        } finally {
            if (account.localState.value.entries.isNotEmpty()) account.cancelLocalReservation(future.series.id, account.sessionKey)
            compose.waitUntil(5_000) { account.localState.value.entries.isEmpty() }
            path.delete()
        }
    }
}
