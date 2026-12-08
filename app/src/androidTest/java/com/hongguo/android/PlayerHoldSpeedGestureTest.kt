package com.hongguo.android

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Real Compose pointer dispatch, pager arbitration and lifecycle cleanup, without a media URL. */
@RunWith(AndroidJUnit4::class)
class PlayerHoldSpeedGestureTest {
    @get:Rule val compose = createComposeRule()
    private val longPressMillis get() = android.view.ViewConfiguration.getLongPressTimeout().toLong()
    private val holdMillis get() = longPressMillis + 150L

    private class Owner : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this)
    }

    private fun owner() = compose.runOnUiThread { Owner().apply { lifecycle.currentState = Lifecycle.State.RESUMED } }

    private fun beginHold(tag: String = "gesture_layer", left: Boolean = true) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(Offset(width * if (left) .25f else .75f, center.y))
        }
        compose.mainClock.advanceTimeBy(holdMillis)
    }

    @Test fun leftHoldStartsOnlyAfterTimeoutAndReleaseDoesNotAlsoTap() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().padding(32.dp)) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add)
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("gesture_layer").performTouchInput { down(Offset(width * .25f, center.y)) }
        compose.mainClock.advanceTimeBy((longPressMillis / 3).coerceAtLeast(1))
        compose.runOnIdle { assertTrue(changes.isEmpty()) }
        compose.mainClock.advanceTimeBy(holdMillis)
        compose.runOnIdle { assertEquals(listOf(true), changes) }
        compose.onNodeWithTag("gesture_layer").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(true, false), changes)
            assertEquals(0, taps)
        }
    }

    @Test fun rightHoldAlsoPlaysAtDoubleSpeedWithoutATap() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        compose.setContent { PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add) }
        compose.mainClock.autoAdvance = false
        beginHold(left = false)
        compose.runOnIdle { assertEquals(listOf(true), changes) }
        compose.onNodeWithTag("gesture_layer").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(true, false), changes)
            assertEquals(0, taps)
        }
    }

    /** Small drift and deliberate movement must stay at 2× until release, without seeking or paging. */
    @Test fun movementAfterLongPressKeepsDoubleSpeedUntilRelease() {
        val seeks = mutableListOf<Pair<SeekDragPhase, Float>>()
        var taps = 0
        val holds = mutableListOf<Boolean>()
        lateinit var pager: PagerState
        compose.setContent {
            MaterialTheme {
                pager = rememberPagerState(pageCount = { 3 })
                VerticalPager(pager, Modifier.fillMaxSize()) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = holds::add,
                        onSeekDrag = { phase, fraction -> seeks += phase to fraction; true })
                }
            }
        }
        compose.mainClock.autoAdvance = false
        compose.onNodeWithTag("gesture_layer").performTouchInput { down(Offset(width * .2f, center.y)) }
        compose.mainClock.advanceTimeBy(holdMillis)
        compose.runOnIdle { assertEquals(listOf(true), holds) }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            val start = Offset(width * .2f, center.y)
            // Include an initial event to cover the old seek anchor, then drift past the old threshold both ways.
            moveTo(start + Offset(1f, 0f))
            moveTo(start + Offset(viewConfiguration.touchSlop * 2f, 0f))
            moveTo(start - Offset(viewConfiguration.touchSlop * 2f, 0f))
        }
        compose.runOnIdle {
            assertEquals("small sideways drift keeps 2×", listOf(true), holds)
            assertEquals(0, pager.currentPage)
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            for (step in 1..10) moveTo(Offset(width * (.2f + .05f * step), center.y - height * .025f * step))
        }
        compose.runOnIdle {
            assertEquals("moving while held keeps 2×", listOf(true), holds)
            assertEquals(0, taps)
            assertTrue("The gesture must not seek", seeks.isEmpty())
            assertEquals(0, pager.currentPage)
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput { up() }
        compose.mainClock.advanceTimeBy(100)
        compose.runOnIdle {
            assertEquals(listOf(true, false), holds)
            assertEquals(0, taps)
            assertTrue("The gesture must not seek", seeks.isEmpty())
            assertEquals(0, pager.currentPage)
        }
    }

    /** Horizontal swipes seek directly; vertical swipes still change episodes without seeking. */
    @Test fun sidewaysSwipeSeeksWithoutHoldingAndVerticalSwipeStillPages() {
        val seeks = mutableListOf<Pair<SeekDragPhase, Float>>()
        val episodeChanges = mutableListOf<Int>()
        var taps = 0
        val holds = mutableListOf<Boolean>()
        lateinit var pager: PagerState
        compose.setContent {
            MaterialTheme {
                pager = rememberPagerState(pageCount = { 3 })
                VerticalPager(pager, Modifier.fillMaxSize()) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = holds::add,
                        onSeekDrag = { phase, fraction -> seeks += phase to fraction; true },
                        onEpisodeChange = episodeChanges::add)
                }
            }
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            swipe(Offset(width * .2f, center.y), Offset(width * .7f, center.y + 8.dp.toPx()), 400)
        }
        compose.runOnIdle {
            assertEquals(0, taps)
            assertFalse(holds.any { it })
            assertEquals(0, pager.currentPage)
            assertEquals(SeekDragPhase.START, seeks.first().first)
            assertEquals(SeekDragPhase.END, seeks.last().first)
            assertTrue(seeks.last().second > .2f)
            seeks.clear()
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            swipe(Offset(center.x, height * .8f), Offset(center.x, height * .2f), 300)
        }
        compose.runOnIdle {
            assertEquals(1, pager.currentPage)
            assertTrue(seeks.isEmpty())
            assertTrue(episodeChanges.isEmpty())
        }
    }

    /**
     * A thumb swipe often starts with a short sideways arc before going up. That opening must not cost the pager the
     * swipe: the page still changes, and the gesture neither taps, holds nor seeks.
     */
    @Test fun swipeThatStartsSidewaysStillChangesThePage() {
        val seeks = mutableListOf<Pair<SeekDragPhase, Float>>()
        var taps = 0
        val holds = mutableListOf<Boolean>()
        lateinit var pager: PagerState
        compose.setContent {
            MaterialTheme {
                pager = rememberPagerState(pageCount = { 3 })
                VerticalPager(pager, Modifier.fillMaxSize()) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = holds::add,
                        onSeekDrag = { phase, fraction -> seeks += phase to fraction; true })
                }
            }
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            val slop = viewConfiguration.touchSlop
            val start = Offset(width * .4f, height * .8f)
            down(start)
            // Sideways first: well past the touch slop with almost no vertical movement.
            for (step in 1..4) moveTo(start + Offset(slop * .8f * step, -slop * .1f * step))
            // Then a long upward swipe.
            for (step in 1..12) moveTo(start + Offset(slop * 3.5f, -height * .05f * step))
            up()
        }
        compose.runOnIdle {
            assertEquals("the swipe changes the episode", 1, pager.currentPage)
            assertEquals(0, taps)
            assertTrue("The gesture must not seek", seeks.isEmpty())
            assertFalse(holds.any { it })
        }
    }

    @Test fun portraitArcsCancelSeekAndSwitchOnlyOnRelease() {
        val seeks = mutableListOf<SeekDragPhase>()
        val episodeChanges = mutableListOf<Int>()
        val holds = mutableListOf<Boolean>()
        var taps = 0
        var seeking by mutableStateOf(false)
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState(initialPage = 1, pageCount = { 3 })
            VerticalPager(pager, Modifier.fillMaxSize(), userScrollEnabled = !seeking) { page ->
                PlayerInteractionLayer(
                    Modifier.testTag("gesture_layer_$page"),
                    onTap = { taps++ },
                    onHoldSpeedChange = holds::add,
                    onSeekDrag = { phase, _ ->
                        seeks += phase
                        seeking = phase == SeekDragPhase.START || phase == SeekDragPhase.MOVE
                        true
                    },
                    onEpisodeChange = { direction ->
                        assertFalse("The seek preview must be cleared before switching episodes", seeking)
                        episodeChanges += direction
                    },
                )
            }
        }
        val surface = compose.onNodeWithTag("gesture_layer_1")
        for ((direction, cancelled) in listOf(1 to false, -1 to false, 1 to true)) {
            surface.performTouchInput {
                val seekSlop = maxOf(32.dp.toPx(), viewConfiguration.touchSlop * 4f)
                val sideways = seekSlop * 1.75f * direction
                down(center)
                moveTo(center + Offset(sideways, 0f))
                moveTo(center + Offset(sideways, -height * .30f * direction))
            }
            compose.runOnIdle {
                assertEquals(SeekDragPhase.START, seeks.first())
                assertEquals(SeekDragPhase.MOVE, seeks.last())
                assertTrue(episodeChanges.isEmpty())
            }
            surface.performTouchInput { if (cancelled) cancel() else up() }
            compose.runOnIdle {
                assertEquals(SeekDragPhase.CANCEL, seeks.last())
                assertFalse(SeekDragPhase.END in seeks)
                assertEquals(if (cancelled) emptyList<Int>() else listOf(direction), episodeChanges)
                assertEquals(1, pager.settledPage)
                assertEquals(0, taps)
                assertTrue(holds.isEmpty())
                seeks.clear()
                episodeChanges.clear()
            }
        }
    }

    @Test fun singleMovePortraitSwipeSeeksForward() = checkSingleMoveSeek(landscape = false)

    @Test fun singleMoveLandscapeSwipeSeeksBackward() = checkSingleMoveSeek(landscape = true)

    private fun checkSingleMoveSeek(landscape: Boolean) {
        val seeks = mutableListOf<Pair<SeekDragPhase, Float>>()
        var taps = 0
        compose.setContent {
            PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = {},
                landscapeGestures = if (landscape) PlayerGestureSettings(horizontal = LandscapeHorizontalGesture.SEEK) else null,
                onSeekDrag = { phase, fraction -> seeks += phase to fraction; true })
        }
        var expected = 0f
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            val slop = if (landscape) viewConfiguration.touchSlop else maxOf(32.dp.toPx(), viewConfiguration.touchSlop * 4f)
            expected = (.5f - slop / width) * (if (landscape) -1f else 1f)
            down(Offset(width * (if (landscape) .75f else .25f), center.y))
            moveTo(Offset(width * (if (landscape) .25f else .75f), center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(SeekDragPhase.START, SeekDragPhase.MOVE, SeekDragPhase.END), seeks.map { it.first })
            assertEquals(expected, seeks[1].second, .001f)
            assertEquals(expected, seeks.last().second, .001f)
            assertEquals(0, taps)
        }
    }

    @Test fun refusedSingleMoveSwipeDoesNotTap() {
        val phases = mutableListOf<SeekDragPhase>()
        var taps = 0
        compose.setContent {
            PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = {},
                onSeekDrag = { phase, _ -> phases += phase; false })
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            down(Offset(width * .25f, center.y))
            moveTo(Offset(width * .75f, center.y))
            up()
        }
        compose.runOnIdle {
            assertEquals(listOf(SeekDragPhase.START), phases)
            assertEquals(0, taps)
        }
    }

    @Test fun refusedDirectDragNeitherSeeksNorTaps() {
        val phases = mutableListOf<SeekDragPhase>()
        var taps = 0
        val holds = mutableListOf<Boolean>()
        compose.setContent {
            PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = holds::add,
                onSeekDrag = { phase, _ -> phases += phase; false })
        }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            swipe(Offset(width * .2f, center.y), Offset(width * .8f, center.y), 300)
        }
        compose.runOnIdle {
            assertEquals(listOf(SeekDragPhase.START), phases)
            assertEquals(0, taps)
            assertTrue(holds.isEmpty())
        }
    }

    @Test fun ordinaryTouchAndAccessibilityClicksStillTogglePlayback() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        compose.setContent { PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add) }
        compose.onNodeWithTag("gesture_layer").performTouchInput {
            click(Offset(width * .25f, center.y))
            click(Offset(width * .75f, center.y))
        }
        compose.onNodeWithTag("gesture_layer").performSemanticsAction(SemanticsActions.OnClick) { assertTrue(it()) }
        compose.runOnIdle {
            assertEquals(3, taps)
            assertFalse(changes.any { it })
        }
    }

    @Test fun touchCancellationReleasesHoldAndNextGestureStillWorks() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        compose.setContent { PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add) }
        compose.mainClock.autoAdvance = false
        beginHold()
        compose.runOnIdle { assertEquals(listOf(true), changes) }
        compose.onNodeWithTag("gesture_layer").performTouchInput { cancel() }
        compose.onNodeWithTag("gesture_layer").performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(listOf(true, false), changes)
            assertEquals(1, taps)
        }
    }

    @Test fun disablingTheLayerReleasesCurrentHoldAndBlocksFurtherClicks() {
        val changes = mutableListOf<Boolean>()
        var enabled by mutableStateOf(true)
        var taps = 0
        compose.setContent { PlayerInteractionLayer(Modifier.testTag("gesture_layer"), enabled, { taps++ }, changes::add) }
        compose.mainClock.autoAdvance = false
        beginHold()
        compose.runOnIdle { assertEquals(listOf(true), changes); enabled = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("gesture_layer").assertIsNotEnabled().performTouchInput { up(); click(center) }
        compose.runOnIdle {
            assertEquals(listOf(true, false), changes)
            assertEquals(0, taps)
        }
    }

    @Test fun removingTheLayerCannotLeaveTemporarySpeedEnabled() {
        val changes = mutableListOf<Boolean>()
        var visible by mutableStateOf(true)
        compose.setContent {
            Box(Modifier.fillMaxSize().testTag("fixture")) {
                if (visible) PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = {}, onHoldSpeedChange = changes::add)
            }
        }
        compose.mainClock.autoAdvance = false
        beginHold()
        compose.runOnIdle { assertEquals(listOf(true), changes); visible = false }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("fixture").performTouchInput { up() }
        compose.runOnIdle { assertEquals(listOf(true, false), changes) }
    }

    @Test fun leavingForegroundReleasesHoldAndResumeRequiresANewPress() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        val owner = owner()
        compose.setContent {
            CompositionLocalProvider(LocalLifecycleOwner provides owner) {
                PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add)
            }
        }
        compose.mainClock.autoAdvance = false
        beginHold()
        compose.runOnIdle {
            assertEquals(listOf(true), changes)
            owner.lifecycle.currentState = Lifecycle.State.STARTED
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(listOf(true, false), changes); owner.lifecycle.currentState = Lifecycle.State.RESUMED }
        compose.mainClock.advanceTimeBy(holdMillis)
        compose.runOnIdle { assertEquals(listOf(true, false), changes) }
        compose.onNodeWithTag("gesture_layer").performTouchInput { up() }
        beginHold()
        compose.onNodeWithTag("gesture_layer").performTouchInput { up() }
        compose.runOnIdle {
            assertEquals(listOf(true, false, true, false), changes)
            assertEquals(0, taps)
        }
    }

    @Test fun callbacksCanChangeDuringAnActiveHoldWithoutRestartingIt() {
        val changes = mutableListOf<Pair<Int, Boolean>>()
        val taps = mutableListOf<Int>()
        var generation by mutableIntStateOf(1)
        compose.setContent {
            val capturedGeneration = generation
            PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps += capturedGeneration },
                onHoldSpeedChange = { changes += capturedGeneration to it })
        }
        compose.mainClock.autoAdvance = false
        beginHold()
        compose.runOnIdle { assertEquals(listOf(1 to true), changes); generation = 2 }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { assertEquals(listOf(1 to true), changes) }
        compose.onNodeWithTag("gesture_layer").performTouchInput { up(); click(center) }
        compose.runOnIdle {
            assertEquals(listOf(1 to true, 2 to false), changes)
            assertEquals(listOf(2), taps)
        }
    }

    @Test fun verticalSwipeBeforeLongPressTimeoutStillChangesPagerPage() {
        val changes = mutableListOf<Boolean>()
        var taps = 0
        lateinit var pager: PagerState
        compose.setContent {
            pager = rememberPagerState { 2 }
            Box(Modifier.fillMaxSize().padding(32.dp)) {
                VerticalPager(pager, Modifier.fillMaxSize().testTag("gesture_pager")) { page ->
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer_$page"), onTap = { taps++ }, onHoldSpeedChange = changes::add)
                }
            }
        }
        compose.onNodeWithTag("gesture_pager").performTouchInput {
            swipe(Offset(width * .25f, height * .8f), Offset(width * .25f, height * .2f), durationMillis = 200)
        }
        compose.runOnIdle {
            assertEquals(1, pager.currentPage)
            assertEquals(0, taps)
            assertFalse(changes.any { it })
        }
    }

    @Test fun overlaidButtonReceivesItsOwnTapWithoutVideoOrHoldCallbacks() {
        var videoTaps = 0
        var buttonTaps = 0
        val changes = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().padding(32.dp)) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { videoTaps++ }, onHoldSpeedChange = changes::add)
                    Button(onClick = { buttonTaps++ }, modifier = Modifier.align(Alignment.TopStart).size(120.dp, 64.dp).testTag("overlay_button")) {
                        Text("顶部按钮")
                    }
                }
            }
        }
        compose.onNodeWithTag("overlay_button").performTouchInput { click(center) }
        compose.runOnIdle {
            assertEquals(1, buttonTaps)
            assertEquals(0, videoTaps)
            assertTrue(changes.isEmpty())
        }
    }

    @Test fun overlaidSeekBarReceivesDragWithoutTappingOrHoldingTheVideo() {
        var value by mutableFloatStateOf(.2f)
        var finished = 0
        var taps = 0
        val changes = mutableListOf<Boolean>()
        compose.setContent {
            MaterialTheme {
                Box(Modifier.fillMaxSize().padding(32.dp)) {
                    PlayerInteractionLayer(Modifier.testTag("gesture_layer"), onTap = { taps++ }, onHoldSpeedChange = changes::add)
                    PlayerSeekBar(value, .9f, { value = it }, { finished++ }, true,
                        Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp).testTag("overlay_seek"))
                }
            }
        }
        compose.onNodeWithTag("overlay_seek").performTouchInput {
            swipe(Offset(width * .2f, center.y), Offset(width * .8f, center.y), durationMillis = 200)
        }
        compose.runOnIdle {
            assertTrue(value > .7f)
            assertEquals(1, finished)
            assertEquals(0, taps)
            assertTrue(changes.isEmpty())
        }
    }
}

/** A pinch decides once per gesture and takes the touch from the pager and the tap below it. */
@RunWith(AndroidJUnit4::class)
class PlayerPinchGestureTest {
    @get:Rule val compose = createComposeRule()

    @Test fun spreadThenSqueezeReportOnceEachWithoutTappingOrPaging() {
        val decided = mutableListOf<Boolean>()
        var taps = 0
        lateinit var pager: PagerState
        compose.setContent {
            MaterialTheme {
                pager = rememberPagerState(pageCount = { 3 })
                Box(Modifier.fillMaxSize().testTag("pinch_root").playerPinch(true, decided::add)) {
                    VerticalPager(pager, Modifier.fillMaxSize()) {
                        PlayerInteractionLayer(onTap = { taps++ }, onHoldSpeedChange = {})
                    }
                }
            }
        }
        compose.onNodeWithTag("pinch_root").performTouchInput {
            pinch(center - Offset(30f, 60f), center - Offset(150f, 300f), center + Offset(30f, 60f), center + Offset(150f, 300f), 300)
        }
        compose.runOnIdle { assertEquals(listOf(true), decided) }
        compose.onNodeWithTag("pinch_root").performTouchInput {
            pinch(center - Offset(150f, 300f), center - Offset(30f, 60f), center + Offset(150f, 300f), center + Offset(30f, 60f), 300)
        }
        compose.runOnIdle {
            assertEquals(listOf(true, false), decided)
            assertEquals(0, taps)
            assertEquals(0, pager.currentPage)
        }
    }
}
