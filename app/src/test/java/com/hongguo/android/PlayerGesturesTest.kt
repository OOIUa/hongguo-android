package com.hongguo.android

import android.os.BatteryManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale
import java.util.TimeZone

class PlayerGesturesTest {
    @Test fun defaultsAndKeyParsingFallBackSafely() {
        val defaults = PlayerGestureSettings()
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, defaults.leftVertical)
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, defaults.rightVertical)
        assertEquals(LandscapeHorizontalGesture.SEEK, defaults.horizontal)
        assertTrue(defaults.hasAnyEnabled)

        assertEquals(
            LandscapeVerticalGesture.VOLUME,
            LandscapeVerticalGesture.fromKey("volume", LandscapeVerticalGesture.BRIGHTNESS),
        )
        assertEquals(
            LandscapeVerticalGesture.BRIGHTNESS,
            LandscapeVerticalGesture.fromKey("unknown", LandscapeVerticalGesture.BRIGHTNESS),
        )
        assertEquals(
            LandscapeHorizontalGesture.NONE,
            LandscapeHorizontalGesture.fromKey("none", LandscapeHorizontalGesture.SEEK),
        )
        assertEquals(
            LandscapeHorizontalGesture.SEEK,
            LandscapeHorizontalGesture.fromKey(null, LandscapeHorizontalGesture.SEEK),
        )
        assertFalse(
            PlayerGestureSettings(
                leftVertical = LandscapeVerticalGesture.NONE,
                rightVertical = LandscapeVerticalGesture.NONE,
                horizontal = LandscapeHorizontalGesture.NONE,
            ).hasAnyEnabled,
        )
    }

    @Test fun landscapeDragExcludesAllFourSystemEdges() {
        assertTrue(landscapeGestureMayStart(500f, 200f, 1000f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(20f, 200f, 1000f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(980f, 200f, 1000f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(500f, 30f, 1000f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(500f, 380f, 1000f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(500f, 200f, 0f, 400f, 40f, 40f, 60f, 40f))
        assertFalse(landscapeGestureMayStart(500f, 200f, 1000f, 0f, 40f, 40f, 60f, 40f))
    }

    @Test fun landscapeGestureResolutionRespectsSideAndCustomization() {
        val defaults = PlayerGestureSettings()
        assertEquals(
            LandscapeGestureKind.SWITCH_EPISODE,
            resolveLandscapeGestureKind(200f, 1000f, 10f, -60f, defaults),
        )
        assertEquals(
            LandscapeGestureKind.SWITCH_EPISODE,
            resolveLandscapeGestureKind(800f, 1000f, 10f, -60f, defaults),
        )
        assertEquals(
            LandscapeGestureKind.HORIZONTAL_SEEK,
            resolveLandscapeGestureKind(200f, 1000f, 80f, 12f, defaults),
        )

        val swapped = PlayerGestureSettings(
            leftVertical = LandscapeVerticalGesture.VOLUME,
            rightVertical = LandscapeVerticalGesture.BRIGHTNESS,
            horizontal = LandscapeHorizontalGesture.NONE,
        )
        assertEquals(
            LandscapeGestureKind.VOLUME,
            resolveLandscapeGestureKind(250f, 1000f, 0f, 50f, swapped),
        )
        assertEquals(
            LandscapeGestureKind.BRIGHTNESS,
            resolveLandscapeGestureKind(750f, 1000f, 0f, -50f, swapped),
        )
        assertNull(resolveLandscapeGestureKind(500f, 1000f, 90f, 10f, swapped))

        val leftDisabled = defaults.copy(leftVertical = LandscapeVerticalGesture.NONE)
        assertNull(resolveLandscapeGestureKind(200f, 1000f, 4f, -50f, leftDisabled))
        assertEquals(
            LandscapeGestureKind.SWITCH_EPISODE,
            resolveLandscapeGestureKind(800f, 1000f, 4f, -50f, leftDisabled),
        )
    }

    @Test fun episodeSwipeIsConfigurablePerSideAndLeavesHorizontalSeekAlone() {
        val action = LandscapeVerticalGesture.fromKey("switch_episode", LandscapeVerticalGesture.NONE)
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, action)
        val left = PlayerGestureSettings(leftVertical = action, rightVertical = LandscapeVerticalGesture.VOLUME)
        val right = PlayerGestureSettings(leftVertical = LandscapeVerticalGesture.BRIGHTNESS, rightVertical = action)
        assertEquals(LandscapeGestureKind.SWITCH_EPISODE, resolveLandscapeGestureKind(250f, 1000f, 5f, -60f, left))
        assertEquals(LandscapeGestureKind.VOLUME, resolveLandscapeGestureKind(750f, 1000f, 5f, -60f, left))
        assertEquals(LandscapeGestureKind.SWITCH_EPISODE, resolveLandscapeGestureKind(750f, 1000f, 5f, 60f, right))
        assertEquals(LandscapeGestureKind.BRIGHTNESS, resolveLandscapeGestureKind(250f, 1000f, 5f, 60f, right))
        assertEquals(LandscapeGestureKind.HORIZONTAL_SEEK, resolveLandscapeGestureKind(750f, 1000f, 60f, 5f, right))
    }

    @Test fun episodeSwipeUsesProjectedDistanceAndChangesAtMostOneEpisode() {
        assertEquals(1, landscapeEpisodeDirection(-150f, 0f, 500f))
        assertEquals(-1, landscapeEpisodeDirection(150f, 0f, 500f))
        assertEquals(0, landscapeEpisodeDirection(-149f, 0f, 500f))
        assertEquals(0, landscapeEpisodeDirection(149f, 0f, 500f))
        assertEquals(0, landscapeEpisodeDirection(150f, 0f, 1000f))
        assertEquals(1, landscapeEpisodeDirection(-70f, -500f, 500f))
        assertEquals(-1, landscapeEpisodeDirection(70f, 500f, 500f))
        assertEquals(0, landscapeEpisodeDirection(160f, -500f, 500f))
        assertEquals(1, landscapeEpisodeDirection(-400f, -5000f, 500f))
    }

    @Test fun verticalAdjustmentScalesAndClampsCleanly() {
        // 400px tall container -> effective span 260px (0.65 * 400), upward drag increases level.
        assertEquals(0.75f, adjustedVerticalGestureLevel(0.5f, -65f, 400f, 360f), 0.001f)
        assertEquals(0.25f, adjustedVerticalGestureLevel(0.5f, 65f, 400f, 360f), 0.001f)
        assertEquals(1f, adjustedVerticalGestureLevel(0.8f, -500f, 400f, 360f), 0.001f)
        assertEquals(0f, adjustedVerticalGestureLevel(0.2f, 500f, 400f, 360f), 0.001f)
        // Large screen caps span at maxSpanPx.
        assertEquals(1f, adjustedVerticalGestureLevel(0.5f, -180f, 1200f, 360f), 0.001f)
    }

    @Test fun brightnessVolumeAndSystemStatusHelpersHandleDeviceRanges() {
        assertEquals(0.5f, normalizeSystemBrightness(128, 255), 0.01f)
        assertEquals(0.5f, normalizeSystemBrightness(2048, 4095), 0.01f)
        assertEquals(0.5f, normalizeSystemBrightness(512, 0), 0.01f)
        assertEquals(0.01f, windowBrightnessFromLevel(0f), 0.0001f)
        assertEquals(1f, windowBrightnessFromLevel(1.5f), 0.0001f)

        assertEquals(0, volumeStepFromLevel(0f, 15))
        assertEquals(8, volumeStepFromLevel(0.5f, 15))
        assertEquals(15, volumeStepFromLevel(1f, 15))
        assertEquals(0, volumeStepFromLevel(0.5f, 0))

        assertEquals(75, batteryPercentFromIntent(75, 100))
        assertEquals(50, batteryPercentFromIntent(1, 2))
        assertNull(batteryPercentFromIntent(-1, 100))
        assertNull(batteryPercentFromIntent(50, 0))
        assertTrue(isBatteryChargingStatus(BatteryManager.BATTERY_STATUS_CHARGING))
        assertTrue(isBatteryChargingStatus(BatteryManager.BATTERY_STATUS_FULL))
        assertFalse(isBatteryChargingStatus(BatteryManager.BATTERY_STATUS_DISCHARGING))

        val originalZone = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            assertEquals("09:05", formatPlayerClock(9 * 3600_000L + 5 * 60_000L, Locale.US))
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }
}
