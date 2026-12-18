// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import com.hongguo.account.AccountState
import com.hongguo.account.FavoriteRemovalIssue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.Parameterized

@RunWith(Parameterized::class)
class FavoriteRemovalDialogTest(private val style: AppThemeStyle) {
    @get:Rule val compose = createComposeRule()

    @Test fun pendingRemovalShowsCheckInsteadOfDeleteAndBlocksRepeatedTapsWhileReading() {
        val card = DramaCard("1234", "收藏状态测试", "", 0, "")
        val account = mutableStateOf(AccountState())
        compose.setContent {
            HongguoTheme(style, applyToWindow = false) {
                LibraryRemoveBadge(card, false, account.value, Modifier.testTag("remove")) {
                    account.value = account.value.copy(favoriteBusyIds = setOf(card.id))
                }
            }
        }
        compose.onNodeWithContentDescription("取消收藏《收藏状态测试》").assertIsDisplayed()
        compose.runOnIdle { account.value = AccountState(favoriteUncertainIds = setOf(card.id)) }
        compose.onNodeWithContentDescription("核对《收藏状态测试》的收藏状态").assertTextEquals("核对").performClick()
        compose.onNodeWithTag("remove").assertIsNotEnabled()
    }

    @Test fun onlyExplicitLocalRemovalHidesTheFavorite() {
        val current = mutableStateOf<FavoriteRemovalIssue?>(null)
        val actions = mutableListOf<Pair<String, FavoriteRemovalIssue>>()
        fun record(action: String, issue: FavoriteRemovalIssue) {
            actions.add(action to issue)
            current.value = null
        }
        compose.setContent {
            HongguoTheme(style, applyToWindow = false) {
                FavoriteRemovalDialog(
                    issue = current.value,
                    onHide = { record("hide", it) },
                    onRecheck = { record("recheck", it) },
                    onDismiss = { record("dismiss", it) },
                )
            }
        }
        val dialog = compose.onNodeWithTag("favorite_removal_dialog")
        dialog.assertDoesNotExist()
        val buttons = listOf("dismiss" to "取消", "recheck" to "核对云端", "hide" to "仅从本机移除")
        buttons.forEachIndexed { index, (action, label) ->
            val issue = FavoriteRemovalIssue("730000000000000000$index", "待核对剧集", "云端未确认")
            compose.runOnIdle { current.value = issue }
            dialog.assertIsDisplayed()
            compose.runOnIdle { assertTrue(actions.isEmpty()) }
            compose.onNodeWithTag("favorite_removal_$action").assertIsDisplayed().assertTextEquals(label).performClick()
            dialog.assertDoesNotExist()
            compose.runOnIdle {
                assertEquals(listOf(action to issue), actions)
                actions.clear()
            }
        }
    }

    companion object {
        @JvmStatic @Parameterized.Parameters(name = "{0}")
        fun themes() = AppThemeStyle.entries.toList()
    }
}
