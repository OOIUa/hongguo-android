// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSpeedTest {
    @Test fun verticalSpeedTrackIncreasesUpwardsAndClampsOutsideTouches() {
        assertEquals(3f, speedAtVerticalPosition(-20f, 250f), 0f)
        assertEquals(3f, speedAtVerticalPosition(0f, 250f), 0f)
        assertEquals(1.75f, speedAtVerticalPosition(125f, 250f), 0f)
        assertEquals(.93f, speedAtVerticalPosition(207f, 250f), 0f)
        assertEquals(.5f, speedAtVerticalPosition(290f, 250f), 0f)
    }

    @Test fun newInstallsAndUnknownStylesUseGlass() {
        assertEquals(PlaybackSpeedStyle.GLASS, HongguoUiState().playbackSpeedStyle)
        assertEquals(PlaybackSpeedStyle.GLASS, PlaybackSpeedStyle.fromKey(null))
        assertEquals(PlaybackSpeedStyle.GLASS, PlaybackSpeedStyle.fromKey("unsupported"))
        for (style in PlaybackSpeedStyle.entries) {
            assertEquals(style, PlaybackSpeedStyle.fromKey(style.key))
        }
    }

    @Test fun backdropKeepsSolidColorsEvenAtSmallFrameEdges() {
        val solid = 0xffc73911.toInt()
        val pixels = IntArray(5 * 2) { solid }
        blurSpeedFrame(pixels, 5, 2)
        assertTrue(pixels.all { it == solid })
    }

    @Test fun backdropSoftensBothAxesWithoutShiftingThePicture() {
        val width = 17
        val center = 5 * width + 10
        val pixels = IntArray(width * 13) { 0xff000000.toInt() }
        pixels[center] = 0xffff0000.toInt()
        blurSpeedFrame(pixels, width, 13)
        fun red(index: Int) = pixels[index] ushr 16 and 255
        assertTrue(red(center) in 1..254)
        assertTrue(red(center + 2) in 1 until red(center))
        assertEquals(red(center + 2), red(center - 2))
        assertEquals(red(center + 2), red(center + 2 * width))
        assertEquals(0, pixels[center] and 0xffff)
    }

    @Test fun oldSavedSpeedsAndQuickChoicesStayExact() {
        assertEquals(listOf(.75f, 1f, 1.25f, 1.5f, 2f), PlaybackSpeedPresets)
        for (speed in PlaybackSpeeds + PlaybackSpeedPresets) {
            assertEquals(speed, normalizedPlaybackSpeed(speed))
        }
    }

    @Test fun everyHundredthSurvivesStorageAndFineTuningInBothDirections() {
        for (i in 50..300) {
            val speed = i / 100f
            assertEquals(speed, normalizedPlaybackSpeed(speed))
            if (i < 300) assertEquals((i + 1) / 100f, normalizedPlaybackSpeed(speed + PlaybackSpeedStep))
            if (i > 50) assertEquals((i - 1) / 100f, normalizedPlaybackSpeed(speed - PlaybackSpeedStep))
        }
    }

    @Test fun sliderRoundsToTheNearestHundredthWithoutExtraDigits() {
        assertEquals(.93f, normalizedPlaybackSpeed(.934f))
        assertEquals(.94f, normalizedPlaybackSpeed(.935f))
        assertEquals("0.93×", playbackSpeedLabel(.92999995f))
        assertEquals("0.9×", playbackSpeedLabel(.90f))
        assertEquals("1×", playbackSpeedLabel(.999f))
        assertEquals("1.13×", playbackSpeedLabel(1.126f))
    }

    @Test fun invalidSpeedsAreRejectedBeforeRounding() {
        for (speed in listOf(.499f, 3.001f, Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            assertNull(normalizedPlaybackSpeed(speed))
            assertEquals("1×", playbackSpeedLabel(speed))
        }
    }

    @Test fun holdAndSessionLockPreserveThePreferredSpeed() {
        val normal = HongguoUiState(playbackSpeed = .93f)
        val locked = normal.copy(sessionPlaybackSpeed = normal.holdPlaybackSpeed)
        assertEquals(2f, locked.effectivePlaybackSpeed, 0f)
        assertEquals(.93f, locked.playbackSpeed, 0f)
        assertEquals(.93f, locked.copy(sessionPlaybackSpeed = null).effectivePlaybackSpeed, 0f)
        assertEquals(2.37f, normal.copy(playbackSpeed = 2.37f).holdPlaybackSpeed, 0f)
    }
}
