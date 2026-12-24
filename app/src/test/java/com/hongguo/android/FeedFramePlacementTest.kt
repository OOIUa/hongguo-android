package com.hongguo.android

import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedFramePlacementTest {
    private val source = IntSize(1080, 1920)
    private val page = IntSize(1080, 2146)
    private val cropped = IntRect(-63, 0, 1144, 2146)
    private val fitted = IntRect(0, 113, 1080, 2033)

    @Test fun framingPreferenceFallsBackToAutoAndRoundTripsKnownModes() {
        assertEquals(FeedFraming.AUTO, FeedFraming.fromKey(null))
        assertEquals(FeedFraming.AUTO, FeedFraming.fromKey("unknown"))
        for (mode in FeedFraming.entries) assertEquals(mode, FeedFraming.fromKey(mode.key))
    }

    @Test fun explicitFitAndZoomUpdateLiveAndCachedBoundsTogether() {
        val frame = FeedFramePlacement(page, cropped, source)
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(1080, 1920, 1080, 2146, FeedFraming.FIT))
        assertFalse(frame.matchesFeed(true, FeedFraming.FIT))
        assertEquals(fitted, frame.inPage(page, true, FeedFraming.FIT))

        val tall = IntSize(1080, 2340)
        val zoom = IntRect(-118, 0, 1198, 2340)
        assertEquals(PlayerAspectMode.ZOOM, feedAspectMode(1080, 1920, 1080, 2340, FeedFraming.ZOOM))
        assertTrue(FeedFramePlacement(tall, zoom, source).matchesFeed(true, FeedFraming.ZOOM))
        assertEquals(zoom, frame.inPage(tall, true, FeedFraming.ZOOM))
    }

    @Test fun landscapeAndCommentsOnlyDisableAutomaticZoom() {
        val frame = FeedFramePlacement(page, fitted, source)
        assertEquals(cropped, frame.inPage(page, false, FeedFraming.ZOOM))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(1080, 1920, 1080, 2146, allowAutoZoom = false))
        assertEquals(PlayerAspectMode.ZOOM, feedAspectMode(1080, 1920, 2240, 1080, FeedFraming.ZOOM, false))
        val wide = IntSize(2240, 1080)
        val bounds = frame.inPage(wide, false, FeedFraming.ZOOM)
        assertEquals(wide.width, bounds.width)
        assertTrue(bounds.top < 0 && bounds.bottom > wide.height)
        assertTrue(FeedFramePlacement(wide, bounds, source).matchesFeed(false, FeedFraming.ZOOM))
    }

    @Test fun portraitCropLimitAppliesToTheTotalLossOnEitherAxis() {
        // Scaling 9:16 to a height of 2000 gives 1125px. Exactly 990px (88%) must stay visible.
        assertEquals(PlayerAspectMode.ZOOM, feedAspectMode(720, 1280, 990, 2000))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(720, 1280, 989, 2000))
        assertEquals(PlayerAspectMode.ZOOM, feedAspectMode(720, 1280, 900, 1408))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(720, 1280, 900, 1407))
        assertEquals(PlayerAspectMode.ZOOM, feedAspectMode(540, 960, 1080, 2172))
    }

    @Test fun unknownSquareAndLandscapeSizesRemainFit() {
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(0, 0, 1080, 2172))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(720, 1280, 0, 0))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(1080, 1080, 1080, 1100))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(1920, 1080, 2172, 1080))
        assertEquals(PlayerAspectMode.FIT, feedAspectMode(1080, 1100, 1100, 1080))
    }

    @Test fun oppoReturningPictureMatchesTheLiveCropAboveTheBottomBar() {
        // The 2340px host includes the 194px bottom bar. Only the 2146px page participates in scaling.
        val frame = FeedFramePlacement(page, cropped, source)
        assertTrue(frame.matchesFeed(allowZoom = true))
        assertEquals(cropped, frame.inPage(page, allowZoom = true))
        assertFalse(FeedFramePlacement(page, fitted, source).matchesFeed(allowZoom = true))
        val offCenter = IntRect(0, 0, cropped.width, page.height)
        assertFalse(FeedFramePlacement(page, offCenter, source).matchesFeed(allowZoom = true))
    }

    @Test fun staleEpisodeZoomIsRejectedWhenThePageWouldCropTooMuch() {
        val tall = IntSize(1080, 2340)
        val stale = FeedFramePlacement(tall, IntRect(-118, 0, 1198, 2340), source)
        assertFalse(stale.matchesFeed(allowZoom = true))

        val fit = IntRect(0, 210, 1080, 2130)
        assertTrue(FeedFramePlacement(tall, fit, source).matchesFeed(allowZoom = true))
        assertEquals(fit, FeedFramePlacement(page, cropped, source).inPage(tall, allowZoom = true))
        assertEquals(cropped, FeedFramePlacement(tall, fit, source).inPage(page, allowZoom = true))
    }

    @Test fun commentsForceFitEvenIfThePageHasNotResizedYet() {
        val frame = FeedFramePlacement(page, cropped, source)
        assertFalse(frame.matchesFeed(allowZoom = false))
        assertEquals(fitted, frame.inPage(page, allowZoom = false))
        assertEquals(IntRect(259, 0, 821, 1000), frame.inPage(IntSize(1080, 1000), allowZoom = false))
    }

    @Test fun rotatedPictureFitsTheLandscapePageBesideTheNavigationRail() {
        // The 100px rail is outside the page. Media3 truncates the scaled width to 607px.
        val landscapePage = IntSize(2240, 1080)
        val frame = FeedFramePlacement(page, cropped, source)
        assertEquals(IntRect(816, 0, 1423, 1080), frame.inPage(landscapePage, allowZoom = false))
    }

    @Test fun rotatingBackUsesTheSourceRatioAtTheCropThreshold() {
        // Cropping 607x1080 would lose 11.98% here, but the original 9:16 video would lose 12.05%.
        val landscape = FeedFramePlacement(IntSize(2240, 1080), IntRect(816, 0, 1423, 1080), source)
        assertEquals(IntRect(0, 125, 1029, 1954), landscape.inPage(IntSize(1029, 2080), allowZoom = true))
    }

    @Test fun narrowerVideoCanOverflowTheTopAndBottomOfAPortraitPage() {
        val shorter = IntSize(1080, 1800)
        val bounds = IntRect(0, -60, 1080, 1860)
        val frame = FeedFramePlacement(shorter, bounds, source)
        assertTrue(frame.matchesFeed(allowZoom = true))
        assertEquals(bounds, frame.inPage(shorter, allowZoom = true))
        assertEquals(IntRect(34, 0, 1046, 1800), frame.inPage(shorter, allowZoom = false))
    }

    @Test fun nearIdenticalRatiosUseMedia3sUnmodifiedSurface() {
        val near = IntSize(1080, 1930)
        val bounds = IntRect(0, 0, 1080, 1930)
        assertTrue(FeedFramePlacement(near, bounds, source).matchesFeed(allowZoom = true))
        assertEquals(bounds, FeedFramePlacement(page, cropped, source).inPage(near, allowZoom = true))
    }
}
