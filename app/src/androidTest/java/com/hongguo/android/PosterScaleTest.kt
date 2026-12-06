package com.hongguo.android

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PosterScaleTest {
    @get:Rule val compose = createComposeRule()

    @Test fun oldPosterFillsListCoverAndFitsStandalonePreview() {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("poster-scale-", ".png", cache)
        try {
            val bitmap = Bitmap.createBitmap(300, 400, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(android.graphics.Color.GREEN)
            file.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val url = Uri.fromFile(file).toString()
            compose.setContent {
                Row(Modifier.padding(24.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    val frame = Modifier.width(70.dp).aspectRatio(DramaPosterRatio)
                    Cover(url, "旧封面", frame.testTag("cover_crop"))
                    Box(frame.background(Color.Black).testTag("cover_fit")) {
                        PosterImage(url, Modifier.fillMaxSize())
                    }
                }
            }

            val cropped = compose.onNodeWithTag("cover_crop")
            val fitted = compose.onNodeWithTag("cover_fit")
            compose.waitUntil(5_000) {
                val cropImage = cropped.captureToImage().toPixelMap()
                val fitImage = fitted.captureToImage().toPixelMap()
                cropImage[cropImage.width / 2, cropImage.height / 2] == Color.Green &&
                    fitImage[fitImage.width / 2, fitImage.height / 2] == Color.Green
            }
            val cropImage = cropped.captureToImage().toPixelMap()
            val fitImage = fitted.captureToImage().toPixelMap()
            assertEquals(Color.Green, cropImage[cropImage.width / 2, cropImage.height / 100])
            assertEquals(Color.Black, fitImage[fitImage.width / 2, fitImage.height / 100])
        } finally {
            file.delete()
        }
    }
}
