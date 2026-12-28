// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import android.graphics.Bitmap
import android.graphics.Canvas
import android.widget.FrameLayout
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.android.PlaybackProbeActivity
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class DanmakuViewDeviceTest {
    @Test fun latePageAppearsAtOriginalTimeAfterPauseAndReattachWithoutPreSeekRows() {
        val page = """{"code":0,"data":{"data_list":[
            {"comment":{"comment_id":"1","common":{"content":{"text":"old"}},"expand":{"offset_time":0}}},
            {"comment":{"comment_id":"2","common":{"content":{"text":"new"}},"expand":{"offset_time":1100}}}
        ]}}"""
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(page.toResponseBody()).build()
        }.build()
        val loader = DanmakuLoader(DanmakuRepository(http), "123", "999", 15_000)
        ActivityScenario.launch(PlaybackProbeActivity::class.java).use { scenario ->
            lateinit var host: FrameLayout
            lateinit var view: DanmakuView
            val stepped = CountDownLatch(1)
            scenario.onActivity { activity ->
                host = FrameLayout(activity)
                activity.setContentView(host)
                view = DanmakuView(activity, crossMs = 3_000, emojiPack = DanmakuEmojiPackStore({ null }))
                host.addView(view, 720, 240)
                var position = 1_000L
                view.bind(loader, position = { position }, isPlaying = { false }, needMore = { stepped.countDown() })
                position = 1_850L
            }
            assertTrue(stepped.await(5, TimeUnit.SECONDS))
            // The playback clock has already passed both offsets when the first page arrives.
            loader.loadUpTo(1_850)
            repeat(2) { pass ->
                val drawn = CountDownLatch(1)
                scenario.onActivity {
                    if (pass == 1) {
                        host.removeView(view)
                        host.addView(view, 720, 240)
                    }
                    view.postOnAnimation { view.postOnAnimation { drawn.countDown() } }
                }
                assertTrue(drawn.await(5, TimeUnit.SECONDS))
                scenario.onActivity {
                    val image = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    view.draw(Canvas(image))
                    val firstInk = (0 until image.width).firstOrNull { x ->
                        (0 until image.height).any { y -> image.getPixel(x, y) != 0 }
                    }
                    image.recycle()
                    // 720 * (1 - (1850 - 1100) / 3000) = 540. The pre-seek row would be at 276.
                    assertTrue("First visible pixel at $firstInk, pass $pass", firstInk != null && firstInk in 520..560)
                }
            }
            scenario.onActivity { view.unbind() }
        }
    }
}
