package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.Series
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountPosterLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val titles = listOf("短剧", "这是一部剧名很长需要滚动才能看全的短剧", "另一部剧")

    @Test fun favoriteAndReservationActionsAlignWithMixedTitleLengths() {
        val account = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        val entries = titles.mapIndexed { i, title -> LibraryEntry(DramaCard("$i", title, "", 12, "")) }
        val section = mutableStateOf(AccountSection.FAVORITES)
        var removed: LibraryEntry? = null
        compose.setContent {
            val state = AccountState(selectedSection = section.value, favorites = entries, reservations = entries,
                reservationOnlineIds = setOf("2"), reservationReleaseTexts = mapOf("1" to "预计2027年12月25日上线"))
            val filter = rememberFavoriteFolderFilter(null, state)
            HongguoTheme(applyToWindow = false) {
                LazyColumn(Modifier.width(344.dp)) {
                    cloudLibraryItems(state, account, {}, { removed = it }, filter, showHeaderRefresh = false)
                }
            }
        }
        fun checkAligned(prefix: String) {
            val buttons = entries.map { compose.onNodeWithTag(prefix + it.card.id).assertIsDisplayed().fetchSemanticsNode().boundsInRoot }
            buttons.drop(1).forEach { assertEquals(buttons.first().top, it.top, 2f) }
            compose.onNodeWithTag("account_entry_1").assertTextContains(titles[1])
        }
        checkAligned("account_favorite_remove_")
        compose.onNodeWithTag("account_favorite_remove_1").performClick()
        compose.runOnIdle {
            assertEquals(entries[1], removed)
            section.value = AccountSection.RESERVATIONS
        }
        checkAligned("reservation_cancel_")
    }

    @Test fun relatedWorksAlignEpisodeCountsAndShowWholeCardsAtBothEnds() {
        val provider = ViewModelProvider(compose.activity)
        val account = compose.runOnIdle { provider[AccountViewModel::class.java] }
        val model = compose.runOnIdle { provider[HongguoViewModel::class.java] }
        val works = (titles + "最后一部").mapIndexed { i, title ->
            RelatedWork(Series("$i", title, badge = "全 ${i + 1} 集"), "", false)
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                Box(Modifier.width(376.dp)) {
                    RelatedWorksSection(HongguoUiState(related = works), model, account, horizontalPadding = 16)
                }
            }
        }
        val shelf = compose.onNodeWithTag("related_works")
        val area = shelf.fetchSemanticsNode().boundsInRoot
        val columns = with(compose.density) { ((area.width + 12.dp.toPx()) / 112.dp.toPx()).toInt() }
        fun card(i: Int) = compose.onNodeWithTag("related_$i").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        fun badge(i: Int) = compose.onNodeWithText("全 ${i + 1} 集", useUnmergedTree = true).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(badge(0).top, badge(1).top, 2f)
        val width = card(0).width
        assertEquals(width, card(columns - 1).width, 2f)
        assertEquals(area.right, card(columns - 1).right, 2f)
        shelf.performScrollToIndex(works.lastIndex)
        assertEquals(width, card(works.size - columns).width, 2f)
        assertEquals(area.right, card(works.lastIndex).right, 2f)
    }
}
