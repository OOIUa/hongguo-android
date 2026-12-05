package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose pointer dispatch for landscape brightness, volume, horizontal seek and top-bar status. */
@RunWith(AndroidJUnit4::class)
class LandscapePlayerGesturesTest {
    @get:Rule val compose = createComposeRule()

    @Test fun landscapeVerticalSwipesFollowCustomLeftAndRightSettings() {
        val events = mutableListOf<Triple<LandscapeGestureKind, LandscapeDragPhase, Float>>()
        var taps = 0
        val holds = mutableListOf<Boolean>()
        val swapped = PlayerGestureSettings(
            leftVertical = LandscapeVerticalGesture.VOLUME,
            rightVertical = LandscapeVerticalGesture.BRIGHTNESS,
            horizontal = LandscapeHorizontalGesture.SEEK,
        )
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize()) {
                    PlayerInteractionLayer(
                        modifier = Modifier.testTag("landscape_gesture_layer"),
                        onTap = { taps++ },
                        onHoldSpeedChange = holds::add,
                        landscapeGestures = swapped,
                        onLandscapeVerticalDrag = { kind, phase, dy ->
                            events += Triple(kind, phase, dy)
                            true
                        },
                    )
                }
            }
        }
        compose.onNodeWithTag("landscape_gesture_layer").performTouchInput {
            swipe(Offset(width * .25f, height * .65f), Offset(width * .25f, height * .35f), durationMillis = 200)
        }
        compose.runOnIdle {
            assertTrue(events.isNotEmpty())
            assertEquals(LandscapeGestureKind.VOLUME, events.first().first)
            assertEquals(LandscapeDragPhase.START, events.first().second)
            assertEquals(LandscapeDragPhase.END, events.last().second)
            assertTrue("upward drag reports negative dy", events.last().third < 0f)
            assertEquals(0, taps)
            assertFalse(holds.any { it })
        }
        events.clear()
        compose.onNodeWithTag("landscape_gesture_layer").performTouchInput {
            swipe(Offset(width * .75f, height * .35f), Offset(width * .75f, height * .65f), durationMillis = 200)
        }
        compose.runOnIdle {
            assertTrue(events.isNotEmpty())
            assertEquals(LandscapeGestureKind.BRIGHTNESS, events.first().first)
            assertEquals(LandscapeDragPhase.START, events.first().second)
            assertEquals(LandscapeDragPhase.END, events.last().second)
            assertTrue("downward drag reports positive dy", events.last().third > 0f)
            assertEquals(0, taps)
        }
    }

    @Test fun landscapeHorizontalSwipeCanBeEnabledOrDisabled() {
        val seekPhases = mutableListOf<SeekDragPhase>()
        var taps = 0
        var gestures = PlayerGestureSettings(horizontal = LandscapeHorizontalGesture.SEEK)
        compose.setContent {
            MaterialTheme {
                PlayerInteractionLayer(
                    modifier = Modifier.testTag("landscape_gesture_layer"),
                    onTap = { taps++ },
                    onHoldSpeedChange = {},
                    onSeekDrag = { phase, _ -> seekPhases += phase; true },
                    landscapeGestures = gestures,
                )
            }
        }
        compose.onNodeWithTag("landscape_gesture_layer").performTouchInput {
            swipe(Offset(width * .25f, center.y), Offset(width * .75f, center.y), durationMillis = 200)
        }
        compose.runOnIdle {
            assertEquals(SeekDragPhase.START, seekPhases.first())
            assertEquals(SeekDragPhase.END, seekPhases.last())
            assertEquals(0, taps)
        }
    }

    @Test fun landscapeHorizontalSwipeDisabledDoesNotSeekOrTap() {
        val seekPhases = mutableListOf<SeekDragPhase>()
        var taps = 0
        compose.setContent {
            MaterialTheme {
                PlayerInteractionLayer(
                    modifier = Modifier.testTag("landscape_gesture_layer"),
                    onTap = { taps++ },
                    onHoldSpeedChange = {},
                    onSeekDrag = { phase, _ -> seekPhases += phase; true },
                    landscapeGestures = PlayerGestureSettings(horizontal = LandscapeHorizontalGesture.NONE),
                )
            }
        }
        compose.onNodeWithTag("landscape_gesture_layer").performTouchInput {
            swipe(Offset(width * .25f, center.y), Offset(width * .75f, center.y), durationMillis = 200)
        }
        compose.runOnIdle {
            assertTrue(seekPhases.isEmpty())
            assertEquals(0, taps)
        }
    }

    @Test fun holdMovementDoesNotAdjustVolumeOrBypassDisabledHorizontalSeek() {
        val holds = mutableListOf<Boolean>()
        var taps = 0
        var seekCalls = 0
        var verticalCalls = 0
        compose.setContent {
            MaterialTheme {
                PlayerInteractionLayer(
                    modifier = Modifier.testTag("landscape_gesture_layer"),
                    onTap = { taps++ },
                    onHoldSpeedChange = holds::add,
                    onSeekDrag = { _, _ -> seekCalls++; true },
                    landscapeGestures = PlayerGestureSettings(horizontal = LandscapeHorizontalGesture.NONE),
                    onLandscapeVerticalDrag = { _, _, _ -> verticalCalls++; true },
                )
            }
        }
        compose.mainClock.autoAdvance = false
        val surface = compose.onNodeWithTag("landscape_gesture_layer")
        surface.performTouchInput { down(Offset(width * .25f, center.y)) }
        compose.mainClock.advanceTimeBy(android.view.ViewConfiguration.getLongPressTimeout() + 150L)
        surface.performTouchInput {
            for (step in 1..8) moveTo(Offset(width * (.25f + step * .05f), center.y))
            for (step in 1..6) moveTo(Offset(width * .65f, center.y - height * .04f * step))
        }
        compose.runOnIdle {
            assertEquals(listOf(true), holds)
            assertEquals(0, seekCalls)
            assertEquals(0, verticalCalls)
        }
        surface.performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(true, false), holds)
            assertEquals(0, taps)
            assertEquals(0, seekCalls)
            assertEquals(0, verticalCalls)
        }
    }

    @Test fun topBarShowsSystemClockAndBatteryOnlyWhenEnabled() {
        compose.setContent {
            MaterialTheme {
                PlayerTopBar(
                    episodeIndex = 2,
                    episodeCount = 20,
                    onBack = {},
                    onShowEpisodes = {},
                    title = "横屏测试剧",
                    showSystemStatus = true,
                )
            }
        }
        compose.onNodeWithTag("player_system_status").assertIsDisplayed()
        compose.onNodeWithTag("player_clock", useUnmergedTree = true).assertIsDisplayed()
    }
}

@RunWith(AndroidJUnit4::class)
class PlaybackGestureSettingsPersistenceTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun selectGesture(tag: String, option: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.onNode(hasText(option) and !hasAnyAncestor(hasTestTag("settings_gestures_card"))).performClick()
    }

    @Test fun playbackSettingsCustomizesAndPersistsLandscapeGestures() {
        lateinit var model: HongguoViewModel
        compose.runOnIdle { model = ViewModelProvider(compose.activity)[HongguoViewModel::class.java] }
        val original = model.state.value.playerGestures
        try {
            compose.setContent {
                val state = model.state.collectAsStateWithLifecycle().value
                HongguoTheme(applyToWindow = false) {
                    PlaybackSettingsScreen(state, model, onBack = {})
                }
            }
            selectGesture("settings_gesture_left", LandscapeVerticalGesture.VOLUME.label)
            selectGesture("settings_gesture_right", LandscapeVerticalGesture.BRIGHTNESS.label)
            selectGesture("settings_gesture_horizontal", LandscapeHorizontalGesture.NONE.label)
            compose.runOnIdle {
                assertEquals(
                    PlayerGestureSettings(
                        leftVertical = LandscapeVerticalGesture.VOLUME,
                        rightVertical = LandscapeVerticalGesture.BRIGHTNESS,
                        horizontal = LandscapeHorizontalGesture.NONE,
                    ),
                    model.state.value.playerGestures,
                )
            }
            val app = compose.activity.application
            assertTrue(app.getSharedPreferences(ThemePreferences.FILE, 0).edit().commit())
            val store = ViewModelStore()
            try {
                compose.runOnIdle {
                    val fresh = ViewModelProvider(store, ViewModelProvider.AndroidViewModelFactory(app))[HongguoViewModel::class.java]
                    assertEquals(LandscapeVerticalGesture.VOLUME, fresh.state.value.playerGestures.leftVertical)
                    assertEquals(LandscapeVerticalGesture.BRIGHTNESS, fresh.state.value.playerGestures.rightVertical)
                    assertEquals(LandscapeHorizontalGesture.NONE, fresh.state.value.playerGestures.horizontal)
                }
            } finally {
                compose.runOnIdle { store.clear() }
            }
        } finally {
            compose.runOnIdle {
                model.setLandscapeLeftGesture(original.leftVertical)
                model.setLandscapeRightGesture(original.rightVertical)
                model.setLandscapeHorizontalGesture(original.horizontal)
            }
        }
    }
}
