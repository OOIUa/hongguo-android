package com.hongguo.android

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Test

class FeedFramePlacementTest {
    @Test fun oppoBottomBarDoesNotShiftReturningPictureUpBy97Pixels() {
        // A 1080x1920 video is centered in the 2340px shared host. The visible pager ends at y=2146.
        val livePicture = IntRect(0, 210, 1080, 2130)
        val frame = FeedFramePlacement(IntSize(1080, 2340), livePicture)
        val target = frame.inPage(Rect(0f, 0f, 1080f, 2340f), Offset.Zero)

        assertEquals(livePicture, target)
        assertEquals(97, target.top - (2146 - 1920) / 2)
    }

    @Test fun rotatedWindowFitsVideoAndOffsetsItByTheLeftRailAndTopInset() {
        val portrait = FeedFramePlacement(IntSize(1080, 2340), IntRect(0, 210, 1080, 2130))
        val target = portrait.inPage(Rect(12f, 20f, 2352f, 1100f), Offset(112f, 44f))

        // Rotated PlayerView has a 608x1080 centered picture; the pager starts 100px right and 24px down.
        assertEquals(IntRect(766, -24, 1374, 1056), target)
    }

    @Test fun rotatedPictureFitsTheLandscapePageBesideTheNavigationRail() {
        val portrait = FeedFramePlacement(IntSize(1080, 2340), IntRect(0, 210, 1080, 2130))

        // The 100px rail is outside the page. The 608px picture is centered in the remaining 2240px.
        val landscapePage = Rect(0f, 0f, 2240f, 1080f)
        assertEquals(IntRect(816, 0, 1424, 1080), portrait.inPage(landscapePage, Offset.Zero))
    }
}
