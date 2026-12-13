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
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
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
                    onToggleFollowing = { following = !following }, newAfter = 66,
                ) { chosen = it }
            }
        }
        compose.onNodeWithText("更新至 70 集 · 当前第 66 集 · 已缓存 1 集").assertIsDisplayed()
        compose.onNodeWithText("每日更新 1 集").assertIsDisplayed()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("追更").performClick()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("已追更")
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
                EpisodeChooser(
                    detail.copy(serializing = serializing), 0, Modifier.width(280.dp).height(284.dp),
                    following = following, onToggleFollowing = { following = !following },
                ) {}
            }
        }
        compose.onNodeWithTag("follow_toggle").assertDoesNotExist()
        compose.onNodeWithText("每日更新 1 集").assertDoesNotExist()
        compose.runOnIdle { serializing = false; following = true }
        compose.onNodeWithTag("follow_toggle").performClick()
        compose.onNodeWithText("保留追更").performClick()
        compose.onNodeWithTag("follow_toggle").assertTextEquals("已追更").performClick()
        compose.onNodeWithTag("unfollow_confirm").performClick()
        compose.onNodeWithTag("follow_toggle").assertDoesNotExist()
    }
}
