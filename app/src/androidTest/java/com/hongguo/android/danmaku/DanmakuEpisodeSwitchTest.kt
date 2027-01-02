// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.test.ext.junit.runners.AndroidJUnit4
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DanmakuEpisodeSwitchTest {
    @get:Rule val compose = createComposeRule()

    @Test fun reusingViewClearsLastCommentBeforeNextEpisodeHasAnyRows() {
        val page = """{"code":0,"data":{"data_list":[
            {"comment":{"comment_id":"1","common":{"content":{"text":"上一集"}},"expand":{"offset_time":28100}}}
        ]}}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(page.toResponseBody()).build()
        }.build()
        val repository = DanmakuRepository(http)
        val first = DanmakuLoader(repository, "123", "101", 30_000).also { it.loadUpTo(28_000) }
        val next = DanmakuLoader(repository, "123", "102", 30_000)
        val episode = mutableStateOf(first)
        var firstPosition = 28_000L
        var playing = false
        lateinit var view: DanmakuView
        compose.setContent {
            Box(Modifier.size(280.dp, 100.dp).background(Color.Black).testTag("picture")) {
                AndroidView(
                    factory = { context ->
                        DanmakuView(context, crossMs = 3_000, emojiPack = DanmakuEmojiPackStore({ null }))
                            .also { view = it }
                    },
                    update = {
                        val loader = episode.value
                        if (it.loader !== loader) {
                            it.bind(loader, position = { if (loader === first) firstPosition else 0L }, isPlaying = { playing })
                        }
                    },
                    onRelease = { it.unbind() },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        // Sample the composed window. Calling view.draw() would force a fresh frame and hide stale pixels.
        fun hasComment(): Boolean {
            val pixels = compose.onNodeWithTag("picture").captureToImage().toPixelMap()
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                if (pixels[x, y].red > 0.25f) return true
            }
            return false
        }
        val original = compose.runOnIdle {
            firstPosition = 28_850L
            view
        }
        compose.waitUntil(5_000) { hasComment() }
        compose.runOnIdle { episode.value = next }
        compose.runOnIdle {
            assertSame(original, view)
            assertSame(next, view.loader)
        }
        assertFalse("Old comment remained while the next episode was buffering", hasComment())
        val frames = CountDownLatch(1)
        compose.runOnIdle {
            playing = true
            view.postOnAnimation { view.postOnAnimation { frames.countDown() } }
        }
        assertTrue(frames.await(5, TimeUnit.SECONDS))
        assertFalse("Old comment returned when playback resumed without new rows", hasComment())
    }
}
