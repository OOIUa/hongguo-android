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
        assertEquals(LandscapeVerticalGesture.BRIGHTNESS, defaults.leftVertical)
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, defaults.middleVertical)
        assertEquals(LandscapeVerticalGesture.VOLUME, defaults.rightVertical)
        assertEquals(LandscapeHorizontalGesture.SEEK, defaults.horizontal)
        assertTrue(defaults.hasAnyEnabled)
        assertEquals(defaults, PlayerGestureSettings.fromStored(left = null, right = null, horizontal = null, middle = null))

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
                middleVertical = LandscapeVerticalGesture.NONE,
            ).hasAnyEnabled,
        )
    }

    @Test fun savedSideAssignmentsAndExplicitlyDisabledGesturesSurviveTheNewMiddleRegion() {
        val legacy = PlayerGestureSettings.fromStored(left = "volume", right = "switch_episode", horizontal = "none", middle = null)
        assertEquals(LandscapeVerticalGesture.VOLUME, legacy.leftVertical)
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, legacy.rightVertical)
        assertEquals(LandscapeHorizontalGesture.NONE, legacy.horizontal)
        assertEquals(LandscapeVerticalGesture.SWITCH_EPISODE, legacy.middleVertical)

        val disabled = PlayerGestureSettings.fromStored(left = "none", right = "none", horizontal = "none", middle = null)
        assertEquals(LandscapeVerticalGesture.NONE, disabled.middleVertical)
        assertFalse(disabled.hasAnyEnabled)
        val reenabled = PlayerGestureSettings.fromStored(left = "none", right = "none", horizontal = "none", middle = "brightness")
        assertEquals(LandscapeVerticalGesture.BRIGHTNESS, reenabled.middleVertical)
        assertTrue(reenabled.hasAnyEnabled)
        val changedSide = PlayerGestureSettings.fromStored(left = "volume", right = "none", horizontal = "none", middle = "none")
        assertEquals(LandscapeVerticalGesture.NONE, changedSide.middleVertical)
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

    @Test fun landscapeGestureResolutionRespectsThirdsAndCustomization() {
        val defaults = PlayerGestureSettings()
        assertEquals(
            LandscapeGestureKind.BRIGHTNESS,
            resolveLandscapeGestureKind(299f, 900f, 10f, -60f, defaults),
        )
        assertEquals(
            LandscapeGestureKind.SWITCH_EPISODE,
            resolveLandscapeGestureKind(300f, 900f, 10f, -60f, defaults),
        )
        assertEquals(
            LandscapeGestureKind.SWITCH_EPISODE,
            resolveLandscapeGestureKind(599f, 900f, 10f, -60f, defaults),
        )
        assertEquals(
            LandscapeGestureKind.VOLUME,
            resolveLandscapeGestureKind(600f, 900f, 10f, -60f, defaults),
        )
        for (start in listOf(100f, 450f, 800f)) {
            assertEquals(LandscapeGestureKind.HORIZONTAL_SEEK, resolveLandscapeGestureKind(start, 900f, 80f, 12f, defaults))
        }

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
            LandscapeGestureKind.VOLUME,
            resolveLandscapeGestureKind(800f, 1000f, 4f, -50f, leftDisabled),
        )
        val middleDisabled = defaults.copy(middleVertical = LandscapeVerticalGesture.NONE)
        assertNull(resolveLandscapeGestureKind(500f, 1000f, 4f, -50f, middleDisabled))
        assertEquals(LandscapeGestureKind.HORIZONTAL_SEEK, resolveLandscapeGestureKind(500f, 1000f, 80f, 12f, middleDisabled))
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

    @Test fun levelButtonDragTrackAndOverdragHelpersBehaveSmoothly() {
        // Incremental vertical drag from a held button: upward increases, downward decreases, zero dead-zone at bounds.
        assertEquals(0.75f, adjustedButtonDragLevel(0.5f, -50f, 200f), 0.001f)
        assertEquals(0.25f, adjustedButtonDragLevel(0.5f, 50f, 200f), 0.001f)
        assertEquals(1f, adjustedButtonDragLevel(0.9f, -100f, 200f), 0.001f)
        assertEquals(0.95f, adjustedButtonDragLevel(1f, 10f, 200f), 0.001f)
        assertEquals(0f, adjustedButtonDragLevel(0.1f, 100f, 200f), 0.001f)
        assertEquals(0.05f, adjustedButtonDragLevel(0f, -10f, 200f), 0.001f)

        // Direct touch mapping on the expanded vertical slider track (top = 100%, bottom = 0%).
        assertEquals(1f, levelFromVerticalTrackPosition(0f, 100f), 0.001f)
        assertEquals(0.5f, levelFromVerticalTrackPosition(50f, 100f), 0.001f)
        assertEquals(0f, levelFromVerticalTrackPosition(100f, 100f), 0.001f)
        assertEquals(1f, levelFromVerticalTrackPosition(-20f, 100f), 0.001f)
        assertEquals(0f, levelFromVerticalTrackPosition(150f, 100f), 0.001f)
        assertEquals(0f, levelFromVerticalTrackPosition(20f, 0f), 0.001f)

        // Rubber-band overdrag stays bounded and symmetric.
        assertEquals(0f, dampedOverdragOffsetPx(0f, 12f), 0.0001f)
        val pullUp = dampedOverdragOffsetPx(-120f, 12f)
        val pullDown = dampedOverdragOffsetPx(120f, 12f)
        assertTrue(pullUp < 0f && pullUp > -12f)
        assertEquals(-pullUp, pullDown, 0.0001f)

        // Adaptive icon selection for brightness and volume levels.
        assertEquals(AppIcons.Brightness, levelControlIcon(PlayerLevelControl.BRIGHTNESS, 0f, active = true))
        assertEquals(AppIcons.VolumeUp, levelControlIcon(PlayerLevelControl.VOLUME, 0f, active = false))
        assertEquals(AppIcons.VolumeOff, levelControlIcon(PlayerLevelControl.VOLUME, 0f, active = true))
        assertEquals(AppIcons.VolumeDown, levelControlIcon(PlayerLevelControl.VOLUME, 0.35f, active = true))
        assertEquals(AppIcons.VolumeUp, levelControlIcon(PlayerLevelControl.VOLUME, 0.75f, active = true))
    }
}
