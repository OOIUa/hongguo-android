package com.hongguo.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RecentFeedFramesTest {
    private val width = 200
    private val height = 112
    private val placement = FeedFramePlacement(IntSize(width, height), IntRect(0, 0, width, height))
    private fun card(i: Int) = DramaCard("frame-$i", "", "", 1, "", firstEpisodeVid = "episode-$i")
    private fun store(cache: RecentFeedFrames, i: Int, history: LibraryEntry? = null) {
        val card = card(i)
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.rgb(25 + i, 80 + i, 120 + i))
        cache.rememberFrame(card.id, RecentFeedFrames.Frame(bitmap, placement, card.firstEpisodeVid), null, history)
    }

    @Test fun twentyFourVisitedCardsKeepTheirOwnFrameAndRestoreTheSharpCopyFromThisSession() = runBlocking {
        val base = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "frame-test-${System.nanoTime()}")
        val root = File(base, "feed-return-frames")
        val orphan = File(root, "old-process/1.jpg").also { it.parentFile!!.mkdirs(); it.writeBytes(byteArrayOf(1)) }
        val cache = RecentFeedFrames({ base }, hotLimit = 2 * width * height * 4)
        try {
            for (i in 1..24) withContext(Dispatchers.Main) { store(cache, i) }
            withContext(Dispatchers.Main) {
                for (i in 1..24) {
                    val frame = requireNotNull(cache.find(card(i), null, null))
                    assertEquals("episode-$i", frame.episodeId)
                    assertEquals(Color.rgb(25 + i, 80 + i, 120 + i), frame.bitmap.getPixel(0, 0))
                }
                assertEquals(80, requireNotNull(cache.find(card(1), null, null)).bitmap.width)
                assertNull(cache.find(card(1), null, "another-episode"))
                withTimeout(5000L) {
                    while (cache.find(card(1), null, null)?.bitmap?.width != width) {
                        cache.warm(listOf(card(1).id))
                        delay(10)
                    }
                }
                val restored = requireNotNull(cache.find(card(1), null, null))
                assertTrue(kotlin.math.abs(Color.blue(restored.bitmap.getPixel(0, 0)) - 121) <= 3)
                cache.clear()
                assertNull(cache.find(card(1), null, null))
            }
            withTimeout(5000L) { while (root.listFiles().orEmpty().isNotEmpty()) delay(10) }
            assertTrue(!orphan.exists())
        } finally {
            withContext(Dispatchers.Main) { cache.close() }
            base.deleteRecursively()
        }
        Unit
    }

    @Test fun thumbnailAndFileByteBudgetsEvictOldEntries() = runBlocking {
        val base = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "frame-budget-${System.nanoTime()}")
        val thumbnails = RecentFeedFrames({ base }, thumbnailLimit = 2 * 80 * 45 * 4)
        val files = RecentFeedFrames({ base }, fileLimit = 1)
        try {
            withContext(Dispatchers.Main) {
                for (i in 1..3) store(thumbnails, i)
                assertNull(thumbnails.find(card(1), null, null))
                assertNotNull(thumbnails.find(card(2), null, null))
                val cloud = LibraryEntry(card(4), episodeId = "another-episode", episodeIndex = 2)
                store(thumbnails, 4, history = cloud)
                assertNull("The cloud selected another episode while the first frame was being captured",
                    thumbnails.find(card(4), cloud, null))
                store(files, 1)
                withTimeout(5000L) { while (files.find(card(1), null, null) != null) delay(10) }
            }
        } finally {
            withContext(Dispatchers.Main) { thumbnails.close(); files.close() }
            base.deleteRecursively()
        }
        Unit
    }
}
