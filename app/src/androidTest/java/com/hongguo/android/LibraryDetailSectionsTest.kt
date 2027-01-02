// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryDetailSectionsTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val card = DramaCard("1", "剧一", "", 10, "", studio = "千乘")

    @Test fun releasedShelfHidesWhenEmptyAndOpensTheReleasedDrama() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val released = mutableStateOf(emptyList<LibraryEntry>())
        var opened: DramaCard? = null
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                LibraryOverview(HongguoUiState(), model, released.value, onReleased = { opened = it }, onEpisodes = {})
            }
        }
        compose.onNodeWithTag("overview_all_reservations").assertDoesNotExist()
        compose.runOnIdle { released.value = listOf(LibraryEntry(card)) }
        compose.onNodeWithTag("overview_all_reservations").assertIsDisplayed()
        compose.onNodeWithTag("overview_reservation_1").performClick()
        compose.runOnIdle { assertEquals(card, opened) }
    }

    @Test fun tagsPrecedeStudioAndOnlyExpandingFetchesWorks() {
        val detail = DramaDetail(card.id, card.title, "", "", emptyList(), tags = listOf("都市", "职场"))
        val other = card.copy(id = "2", title = "剧二")
        var queries = 0
        var opened: DramaCard? = null
        val catalog = StudioCatalog(detail, card, 1, { _, _ -> throw AssertionError() }) { _, _ ->
            queries++
            StudioPage(listOf(card, other))
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) { DetailStudioSection(detail.tags, catalog) { opened = it } }
        }
        compose.onNodeWithText("都市").assertIsDisplayed()
        compose.onNodeWithText("制作方 · 千乘").assertIsDisplayed()
        compose.runOnIdle { assertEquals(0, queries) }
        val studio = compose.onNodeWithTag("detail_studio")
        studio.performClick()
        compose.onNodeWithTag("detail_studio_work_1").assertDoesNotExist()
        compose.onNodeWithTag("detail_studio_work_2").performClick()
        compose.runOnIdle { assertEquals(other, opened) }
        studio.performClick()
        compose.onNodeWithTag("detail_studio_works").assertDoesNotExist()
        studio.performClick()
        compose.onNodeWithTag("detail_studio_work_2").assertIsDisplayed()
        compose.runOnIdle { assertEquals(1, queries) }
    }

    @Test fun studioContinuesPastSparseResultsAndRetriesWithoutDroppingPreviousCards() {
        val detail = DramaDetail(card.id, card.title, "", "", emptyList())
        val offsets = mutableListOf<Int>()
        val catalog = StudioCatalog(detail, card, 1, { _, _ -> throw AssertionError() }) { _, cursor ->
            offsets.add(cursor.offset)
            when (offsets.size) {
                1 -> StudioPage(listOf(card.copy(id = "2")), StudioCursor(10))
                5 -> throw java.io.IOException("offline")
                6 -> StudioPage(listOf(card.copy(id = "3")))
                else -> StudioPage(listOf(card.copy(studio = "其他")), StudioCursor(cursor.offset + 10))
            }
        }
        compose.setContent {
            HongguoTheme(applyToWindow = false) { DetailStudioSection(emptyList(), catalog) {} }
        }
        compose.onNodeWithTag("detail_studio").performClick()
        compose.onNodeWithText("加载更多作品").performScrollTo().performClick()
        compose.onNodeWithText("暂未找到新作品，继续查找").performScrollTo().performClick()
        compose.onNodeWithText("加载失败，点此重试").performScrollTo().performClick()
        compose.onNodeWithTag("detail_studio_work_2").assertIsDisplayed()
        compose.onNodeWithTag("detail_studio_work_3").assertIsDisplayed()
        compose.onNodeWithTag("detail_studio_more").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(0, 10, 20, 30, 40, 40), offsets) }
    }
}
