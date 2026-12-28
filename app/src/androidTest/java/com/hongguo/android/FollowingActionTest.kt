// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.FollowingStatus
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FollowingActionTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val detail = DramaDetail(
        "series", "连载选集测试", "", "",
        episodes = (66..70).map { Episode("ep$it", it, "第 $it 集") },
        serializing = true, updateFrequency = "每日更新 1 集",
    )

    @Test fun pickerShowsLatestIndexAndPreservesCachedAndNewEpisodeStatus() {
        var following by mutableStateOf(false)
        var chosen = -1
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                EpisodeChooser(
                    detail, selected = 0, modifier = Modifier.width(280.dp).height(284.dp),
                    downloadedEpisodeIds = setOf("ep70"), following = following,
                    followAction = { FollowSeriesButton(detail, following) { following = it } }, newAfter = 66,
                ) { chosen = it }
            }
        }
        compose.onNodeWithText("更新至 70 集 · 当前第 66 集 · 已缓存 1 集").assertIsDisplayed()
        compose.onNodeWithText("每日更新 1 集").assertIsDisplayed()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("本机追更").performClick()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("本机已追更")
        assertEquals("新集", compose.onNodeWithTag("player_episode_1").fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        val last = compose.onNodeWithTag("player_episode_4").assertIsDisplayed()
        assertEquals("新集，已缓存", last.fetchSemanticsNode().config[SemanticsProperties.StateDescription])
        compose.runOnIdle { assertEquals(-1, chosen) }
        last.performClick()
        compose.runOnIdle { assertEquals(4, chosen) }
    }

    @Test fun existingFollowCanBeRemovedAfterCompletionButUnknownShowsCannotBeAdded() {
        var serializing by mutableStateOf<Boolean?>(null)
        var following by mutableStateOf(false)
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                val current = detail.copy(serializing = serializing)
                EpisodeChooser(
                    current, 0, Modifier.width(280.dp).height(284.dp),
                    following = following, followAction = { FollowSeriesButton(current, following) { following = it } },
                ) {}
            }
        }
        compose.onNodeWithTag("follow_toggle").assertDoesNotExist()
        compose.onNodeWithText("每日更新 1 集").assertDoesNotExist()
        compose.runOnIdle { serializing = false; following = true }
        compose.onNodeWithTag("follow_toggle").performClick()
        compose.onNodeWithText("保留追更").performClick()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("本机已追更").performClick()
        compose.onNodeWithTag("unfollow_confirm").performClick()
        compose.onNodeWithTag("follow_toggle").assertDoesNotExist()
    }

    @Test fun explicitAccountChangesAndLocalChoicesUseSeparateActions() {
        var local by mutableStateOf(false)
        var status by mutableStateOf(FollowingStatus(false))
        val requests = mutableListOf<Boolean?>()
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                EpisodeChooser(detail, 0, Modifier.width(280.dp).height(284.dp), following = local,
                    followAction = {
                        FollowSeriesButton(detail, local, FollowAccountAction(status, null, { requests.add(it) }, {})) {
                            local = it
                        }
                    }) {}
            }
        }
        val button = compose.onNodeWithTag("follow_toggle")
        button.assertTextEquals("追更").performClick()
        compose.runOnIdle {
            assertEquals(listOf(true), requests)
            assertEquals(false, local)
            status = FollowingStatus(busy = true)
        }
        button.assertIsNotEnabled()
        compose.runOnIdle { status = FollowingStatus(true) }
        button.assertTextEquals("账号已追更").performClick()
        compose.onNodeWithText("在本机也追更").performClick()
        button.assertTextEquals("已追更").performClick()
        compose.onNodeWithTag("unfollow_confirm").performClick()
        compose.runOnIdle {
            assertEquals(listOf(true, false), requests)
            status = FollowingStatus(false)
        }
        button.assertTextEquals("本机已追更").performClick()
        compose.onNodeWithText("同步到红果账号").performClick()
        compose.runOnIdle { assertEquals(listOf(true, false, true), requests) }
    }

    @Test fun pendingCancellationCanOnlyBeCheckedOrDismissedWithoutRepeatingTheWrite() {
        val requests = mutableListOf<Boolean?>()
        var discarded = false
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                val action = FollowAccountAction(FollowingStatus(true, message = "账号仍未确认取消追更"), false,
                    { requests.add(it) }, { discarded = true })
                FollowSeriesButton(detail, true, action) { error("Local status must not change") }
            }
        }
        val button = compose.onNodeWithTag("follow_toggle")
        button.assertTextEquals("核对追更").performClick()
        compose.onNodeWithTag("unfollow_confirm").assertDoesNotExist()
        compose.onNodeWithText("核对账号追更").performClick()
        button.performClick()
        compose.onNodeWithText("停止核对").performClick()
        compose.runOnIdle {
            assertEquals(listOf(null), requests)
            assertEquals(true, discarded)
        }
    }
}
