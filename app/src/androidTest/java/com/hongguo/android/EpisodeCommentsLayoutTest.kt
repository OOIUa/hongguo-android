// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.matcher.ViewMatchers.isAssignableFrom
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.comments.EpisodeComment
import com.hongguo.android.comments.EpisodeCommentPage
import com.hongguo.android.danmaku.DanmakuSettings
import com.hongguo.api.util.Config
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class EpisodeCommentsLayoutTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private var localMedia: File? = null

    @After fun removeLocalMedia() { localMedia?.delete() }

    @Test fun portraitDrawerResizesTheSamePlayerAndClosesWithVideoTapButtonOrBack() {
        val model = portraitModel()
        val episode = Episode("offline-episode", 1, "第一集")
        val detail = DramaDetail("offline-drama", "评论布局回归", "", "", listOf(episode))
        val media = createSilentAudio()
        val state = HongguoUiState(
            detail = detail,
            playerOpen = true,
            playerAspectMode = PlayerAspectMode.ZOOM,
            firstFrameRendered = true,
            video = PreparedVideo(episode.id, media.absolutePath, 1),
            danmaku = DanmakuSettings(enabled = false),
        )
        compose.setContent { HongguoTheme(applyToWindow = false) { EpisodePlayerScreen(state, model) } }
        compose.onNodeWithTag("player_view").assertIsDisplayed()
        val player = attachedPlayer(AspectRatioFrameLayout.RESIZE_MODE_ZOOM)
        compose.waitUntil(8_000) { compose.runOnIdle { player.isPlaying } }
        val originalStage = bounds("player_video_stage")
        val originalSurface = bounds("player_view")
        assertTrue(bounds("player_favorite_options").bottom <= bounds("player_episode_comments").top)
        val positionBeforeOpen = compose.runOnIdle { player.currentPosition }

        // Synthetic IDs fail validation before the comment client can dispatch a network request.
        compose.onNodeWithTag("player_episode_comments").performClick()
        compose.onNodeWithTag("episodeComments.drawer").assertIsDisplayed()
        val smallerStage = bounds("player_video_stage")
        assertTrue("Comments must reduce the stage height", smallerStage.height < originalStage.height)
        assertTrue("The actual video surface must also shrink", bounds("player_view").height < originalSurface.height)
        assertEquals("The drawer begins below the picture", smallerStage.bottom, bounds("episodeComments.drawer").top, 2f)
        assertSame("Opening the drawer must not replace the player", player, attachedPlayer(AspectRatioFrameLayout.RESIZE_MODE_FIT))
        compose.waitUntil(8_000) { compose.runOnIdle { player.isPlaying && player.currentPosition > positionBeforeOpen + 200L } }

        compose.onNodeWithTag("episodeComments.done").performClick()
        compose.onNodeWithTag("episodeComments.drawer").assertDoesNotExist()
        assertEquals(originalStage.height, bounds("player_video_stage").height, 2f)
        assertSame(player, attachedPlayer(AspectRatioFrameLayout.RESIZE_MODE_ZOOM))

        compose.onNodeWithTag("player_episode_comments").performClick()
        compose.onNodeWithTag("episodeComments.drawer").assertIsDisplayed()
        compose.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        compose.onNodeWithTag("episodeComments.drawer").assertDoesNotExist()
        assertEquals(originalSurface.height, bounds("player_view").height, 2f)
        assertSame(player, attachedPlayer())

        compose.onNodeWithTag("player_episode_comments").performClick()
        compose.onNodeWithTag("episodeComments.drawer").assertIsDisplayed()
        compose.onNodeWithTag("player_video_stage").performTouchInput { click() }
        compose.onNodeWithTag("episodeComments.drawer").assertDoesNotExist()
        assertSame(player, attachedPlayer())
        assertTrue(compose.runOnIdle { player.isPlaying })

        compose.runOnIdle { player.pause() }
        compose.onNodeWithTag("player_episode_comments").performClick()
        compose.onNodeWithTag("episodeComments.drawer").assertIsDisplayed()
        compose.onNodeWithTag("player_video_stage").performTouchInput { click() }
        compose.onNodeWithTag("episodeComments.drawer").assertDoesNotExist()
        assertSame(player, attachedPlayer())
        assertFalse(compose.runOnIdle { player.playWhenReady })
    }

    @Test fun immersiveActionsPutCommentsBetweenFavoritesAndEpisodeSelection() {
        val model = portraitModel()
        val card = DramaCard("offline-preview", "评论布局回归", "", 2, "")
        val state = HongguoUiState(home = FeedState(items = listOf(card), hasMore = false, loaded = true))
        compose.setContent {
            // Keep the preview inactive: only the action placement is under test here.
            CompositionLocalProvider(LocalPageActive provides false) {
                HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) { ImmersiveHome(state, model) }
            }
        }
        val favorite = bounds("immersive_favorite_0")
        val comment = bounds("immersive_comments_0")
        val episodes = bounds("immersive_episodes_0")
        assertTrue(favorite.bottom < comment.top && comment.bottom < episodes.top)
        assertEquals(favorite.center.x, comment.center.x, 2f)
        assertEquals(comment.center.x, episodes.center.x, 2f)
    }

    @Test fun immersivePreviewTapClosesCommentsWithoutChangingPlayback() {
        val model = portraitModel()
        val episodeId = System.nanoTime().toULong().toString()
        // Load the local preview through the normal cache path. The synthetic series ID blocks catalog requests.
        val mediaCache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache")
        mediaCache.mkdirs()
        createSilentAudio(mediaCache.resolve("${episodeId}_best.resolution.play.mp4"))
        val card = DramaCard("offline-preview", "评论布局回归", "", 1, "", firstEpisodeVid = episodeId)
        val state = HongguoUiState(home = FeedState(items = listOf(card), loaded = true))
        compose.setContent {
            HongguoTheme(style = AppThemeStyle.IMMERSIVE, applyToWindow = false) { ImmersiveHome(state, model) }
        }
        val preview = compose.onNodeWithTag("immersive_preview_0")
        compose.waitUntil(8_000) { preview.isDisplayed() }
        val player = attachedPlayer()
        compose.waitUntil(8_000) { compose.runOnIdle { player.isPlaying } }

        val comments = compose.onNodeWithTag("immersive_comments_0")
        val drawer = compose.onNodeWithTag("episodeComments.drawer")
        val closeFromPreview = compose.onNodeWithTag("immersive_comment_video")
        for (playing in listOf(true, false)) {
            if (!playing) preview.performTouchInput { click() }
            compose.runOnIdle { assertEquals(playing, player.playWhenReady) }
            comments.performClick()
            drawer.assertIsDisplayed()
            closeFromPreview.performTouchInput { click() }
            drawer.assertDoesNotExist()
            assertSame(player, attachedPlayer())
            compose.runOnIdle { assertEquals(playing, player.playWhenReady) }
        }
    }

    @Test fun firstPageStartsAtItsFirstCommentAfterLoading() {
        val response = CompletableDeferred<EpisodeCommentPage>()
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                EpisodeCommentsDrawer(
                    seriesId = "1", episodeId = "2", episodeNumber = 1, accountKey = null,
                    onLogin = {}, onDismiss = {}, modifier = Modifier.fillMaxSize(),
                    loadPage = { response.await() }, sendComment = { error("Guest must never send") },
                )
            }
        }
        compose.onNodeWithText("正在读取评论").assertIsDisplayed()
        compose.runOnIdle {
            response.complete(EpisodeCommentPage((1..20).map {
                EpisodeComment(it.toString(), "测试用户 $it", null, "测试评论 $it", null, 0)
            }, nextCursor = "page-2"))
        }
        compose.onNodeWithTag("episodeComments.row.1").assertIsDisplayed()
    }

    @Test fun scrollingPrefetchesOnceNearTheThresholdAndRetriesTheSameCursor() {
        val cursors = CopyOnWriteArrayList<String?>()
        val finishFirstAttempt = CompletableDeferred<Unit>()
        setComments { cursor ->
            cursors += cursor
            when (cursor) {
                null -> fixtureComments(1..20, "page-2")
                "page-2" -> {
                    if (cursors.count { it == "page-2" } == 1) {
                        finishFirstAttempt.await()
                        error("测试加载失败")
                    }
                    fixtureComments(21..40, "page-3")
                }
                "page-3" -> fixtureComments(41..44, null)
                else -> error("意外的分页游标 $cursor")
            }
        }

        compose.onNodeWithTag("episodeComments.row.1").assertIsDisplayed()
        compose.onNodeWithText("加载更多评论").assertDoesNotExist()
        val list = compose.onNodeWithTag("episodeComments.list")
        list.performScrollToIndex(7)
        compose.runOnIdle { assertEquals(listOf<String?>(null), cursors.toList()) }

        list.performScrollToIndex(15)
        compose.waitUntil(5_000) { cursors.size >= 2 }
        list.performScrollToIndex(17)
        compose.runOnIdle { assertEquals(listOf(null, "page-2"), cursors.toList()) }

        finishFirstAttempt.complete(Unit)
        val retry = compose.onNodeWithText("重新加载")
        list.performScrollToIndex(20)
        retry.assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(null, "page-2"), cursors.toList()) }

        retry.performClick()
        compose.waitUntil(5_000) { cursors.size >= 3 }
        list.performScrollToIndex(20)
        compose.onNodeWithTag("episodeComments.row.21").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(null, "page-2", "page-2"), cursors.toList()) }

        list.performScrollToIndex(31)
        compose.waitUntil(5_000) { cursors.size >= 4 }
        list.performScrollToIndex(40)
        compose.onNodeWithTag("episodeComments.row.41").assertIsDisplayed()
        compose.runOnIdle { assertEquals(listOf(null, "page-2", "page-2", "page-3"), cursors.toList()) }
    }

    @Test fun shortAndEmptyPagesCanAdvanceWithoutLoopingOverDuplicateRows() {
        val cursors = CopyOnWriteArrayList<String?>()
        setComments { cursor ->
            cursors += cursor
            when (cursor) {
                null -> EpisodeCommentPage(emptyList(), "page-2")
                "page-2" -> fixtureComments(1..1, "page-3")
                "page-3" -> fixtureComments(1..1, "page-4")
                "page-4" -> fixtureComments(1..1, "page-5")
                else -> error("已到达自动分页上限 $cursor")
            }
        }

        compose.waitUntil(5_000) { cursors.size >= 4 }
        compose.onNodeWithTag("episodeComments.row.1").assertIsDisplayed()
        compose.onNodeWithText("加载更多评论").assertDoesNotExist()
        compose.onNodeWithText("重新加载").assertDoesNotExist()
        compose.runOnIdle { assertEquals(listOf(null, "page-2", "page-3", "page-4"), cursors.toList()) }
    }

    private fun setComments(loadPage: suspend (String?) -> EpisodeCommentPage) {
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                EpisodeCommentsDrawer(
                    seriesId = "1", episodeId = "2", episodeNumber = 1, accountKey = null,
                    onLogin = {}, onDismiss = {}, modifier = Modifier.fillMaxWidth().height(340.dp),
                    loadPage = loadPage, sendComment = { error("Guest must never send") },
                )
            }
        }
    }

    private fun fixtureComments(numbers: IntRange, nextCursor: String?) = EpisodeCommentPage(numbers.map {
        EpisodeComment(it.toString(), "测试用户 $it", null, "测试评论 $it", null, 0)
    }, nextCursor)

    private fun portraitModel(): HongguoViewModel {
        compose.activityRule.scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT }
        compose.waitUntil(8_000) { compose.activity.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT }
        return compose.runOnIdle { ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    private fun attachedPlayer(expectedResizeMode: Int? = null): Player {
        var result: Player? = null
        onView(isAssignableFrom(PlayerView::class.java)).check { view, error ->
            if (error != null) throw error
            val playerView = view as PlayerView
            if (expectedResizeMode != null) assertEquals(expectedResizeMode, playerView.resizeMode)
            result = playerView.player
        }
        return requireNotNull(result)
    }

    private fun createSilentAudio(file: File = File.createTempFile("comments-layout-", ".wav", compose.activity.cacheDir)): File {
        localMedia = file
        val dataBytes = 8_000 * 2 * 30
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + dataBytes); put("WAVEfmt ".toByteArray()); putInt(16)
            putShort(1); putShort(1); putInt(8_000); putInt(16_000); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(dataBytes)
        }
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataBytes)
        }
        return file
    }
}
