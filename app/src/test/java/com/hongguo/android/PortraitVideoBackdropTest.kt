// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PortraitVideoBackdropTest {
    private val page = IntSize(1080, 2400)

    @Test fun protectTheEntireFittedPictureIncludingOddPixelRounding() {
        assertEquals(IntRect(0, 240, 1080, 2160), portraitBackdropBounds(page, IntSize(1080, 1920)))
        assertEquals(IntRect(0, 239, 1080, 2160), portraitBackdropBounds(page, IntSize(1080, 1921)))
    }

    @Test fun neverDrawOverFullSizeCroppedOrPillarboxedPictures() {
        assertNull(portraitBackdropBounds(page, page))
        assertNull(portraitBackdropBounds(page, IntSize(1350, 2400)))
        assertNull(portraitBackdropBounds(page, IntSize(1080, 2560)))
        assertNull(portraitBackdropBounds(page, IntSize(960, 2400)))
    }

    @Test fun skipUnavailableLandscapeSquareAndResizingSurfaces() {
        assertNull(portraitBackdropBounds(IntSize.Zero, IntSize.Zero))
        assertNull(portraitBackdropBounds(page, IntSize.Zero))
        assertNull(portraitBackdropBounds(page, IntSize(1080, 608)))
        assertNull(portraitBackdropBounds(page, IntSize(1080, 1080)))
        assertNull(portraitBackdropBounds(page, IntSize(720, 1280)))
        assertNull(portraitBackdropBounds(IntSize(2400, 1080), IntSize(1080, 1920)))
    }
}
