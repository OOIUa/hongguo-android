package com.hongguo.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Resources
import android.media.AudioManager
import android.os.BatteryManager
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sign

/** Configurable action for a vertical swipe in a landscape full-screen region. */
enum class LandscapeVerticalGesture(val key: String, val label: String) {
    BRIGHTNESS("brightness", "调节亮度"),
    VOLUME("volume", "调节音量"),
    SWITCH_EPISODE("switch_episode", "切换剧集"),
    NONE("none", "关闭");

    companion object {
        fun fromKey(key: String?, default: LandscapeVerticalGesture): LandscapeVerticalGesture =
            entries.firstOrNull { it.key == key } ?: default
    }
}

/** Configurable action for direct horizontal swipe (without holding first) during landscape full-screen playback. */
enum class LandscapeHorizontalGesture(val key: String, val label: String) {
    SEEK("seek", "调节进度"),
    NONE("none", "关闭");

    companion object {
        fun fromKey(key: String?, default: LandscapeHorizontalGesture): LandscapeHorizontalGesture =
            entries.firstOrNull { it.key == key } ?: default
    }
}

/** Persisted landscape full-screen gesture assignments; portrait keeps vertical episode paging untouched. */
data class PlayerGestureSettings(
    val leftVertical: LandscapeVerticalGesture = LandscapeVerticalGesture.BRIGHTNESS,
    val rightVertical: LandscapeVerticalGesture = LandscapeVerticalGesture.VOLUME,
    val horizontal: LandscapeHorizontalGesture = LandscapeHorizontalGesture.SEEK,
    val middleVertical: LandscapeVerticalGesture = LandscapeVerticalGesture.SWITCH_EPISODE,
) {
    val hasAnyEnabled: Boolean
        get() = leftVertical != LandscapeVerticalGesture.NONE ||
            middleVertical != LandscapeVerticalGesture.NONE ||
            rightVertical != LandscapeVerticalGesture.NONE ||
            horizontal != LandscapeHorizontalGesture.NONE

    companion object {
        internal const val PREF_LEFT_VERTICAL = "player_gesture_left_vertical"
        internal const val PREF_MIDDLE_VERTICAL = "player_gesture_middle_vertical"
        internal const val PREF_RIGHT_VERTICAL = "player_gesture_right_vertical"
        internal const val PREF_HORIZONTAL = "player_gesture_horizontal"

        internal fun fromStored(left: String?, right: String?, horizontal: String?, middle: String?): PlayerGestureSettings {
            val defaults = PlayerGestureSettings()
            val disabled = LandscapeVerticalGesture.NONE
            val middleDefault = if (left == disabled.key && right == disabled.key) disabled else defaults.middleVertical
            return PlayerGestureSettings(
                leftVertical = LandscapeVerticalGesture.fromKey(left, defaults.leftVertical),
                rightVertical = LandscapeVerticalGesture.fromKey(right, defaults.rightVertical),
                horizontal = LandscapeHorizontalGesture.fromKey(horizontal, defaults.horizontal),
                middleVertical = LandscapeVerticalGesture.fromKey(middle, middleDefault),
            )
        }
    }
}

/** Active landscape drag gesture kind once direction is locked. */
internal enum class LandscapeGestureKind { BRIGHTNESS, VOLUME, SWITCH_EPISODE, HORIZONTAL_SEEK }

/** Lifecycle phases for a vertical landscape gesture (brightness or volume). */
internal enum class LandscapeDragPhase { START, MOVE, END, CANCEL }

/**
 * A landscape drag may start only away from all four system gesture bands so pulling the notification shade,
 * swiping the home indicator or triggering edge back never adjusts brightness, volume or seek progress.
 */
internal fun landscapeGestureMayStart(
    downX: Float,
    downY: Float,
    width: Float,
    height: Float,
    leftEdge: Float,
    rightEdge: Float,
    topEdge: Float,
    bottomEdge: Float,
): Boolean = width > 0f && height > 0f &&
    downX >= leftEdge && downX <= width - rightEdge &&
    downY >= topEdge && downY <= height - bottomEdge

/**
 * Chooses the action from the dominant axis and the third of the screen where the drag started.
 * Horizontal drags use their own setting across all three regions.
 */
internal fun resolveLandscapeGestureKind(
    downX: Float,
    width: Float,
    dx: Float,
    dy: Float,
    settings: PlayerGestureSettings,
): LandscapeGestureKind? {
    if (width <= 0f) return null
    return if (abs(dy) >= abs(dx)) {
        val third = width / 3f
        val action = when {
            downX < third -> settings.leftVertical
            downX < third * 2f -> settings.middleVertical
            else -> settings.rightVertical
        }
        when (action) {
            LandscapeVerticalGesture.BRIGHTNESS -> LandscapeGestureKind.BRIGHTNESS
            LandscapeVerticalGesture.VOLUME -> LandscapeGestureKind.VOLUME
            LandscapeVerticalGesture.SWITCH_EPISODE -> LandscapeGestureKind.SWITCH_EPISODE
            LandscapeVerticalGesture.NONE -> null
        }
    } else {
        when (settings.horizontal) {
            LandscapeHorizontalGesture.SEEK -> LandscapeGestureKind.HORIZONTAL_SEEK
            LandscapeHorizontalGesture.NONE -> null
        }
    }
}

/** Match iOS: project the swipe 180 ms ahead and require 30% of the screen height. */
internal fun landscapeEpisodeDirection(translation: Float, velocity: Float, height: Float): Int {
    if (height <= 0f) return 0
    val projected = translation + velocity * 0.18f
    val threshold = height * 3f / 10f
    return when {
        projected <= -threshold -> 1
        projected >= threshold -> -1
        else -> 0
    }
}

/**
 * Maps a vertical drag distance [totalDy] (negative = upward) from [startLevel] into [0, 1].
 * Full 0% -> 100% travel spans 65% of the container height, capped at [maxSpanPx] so tablets stay responsive.
 */
internal fun adjustedVerticalGestureLevel(
    startLevel: Float,
    totalDy: Float,
    containerHeight: Float,
    maxSpanPx: Float,
): Float {
    val span = minOf(containerHeight * 0.65f, maxSpanPx).coerceAtLeast(1f)
    return (startLevel.coerceIn(0f, 1f) - totalDy / span).coerceIn(0f, 1f)
}

/** Normalizes Android's system brightness integer against device-specific max ranges (255, 1023, 2047, 4095, etc.). */
internal fun normalizeSystemBrightness(raw: Int, maxSetting: Int): Float {
    val safeRaw = raw.coerceAtLeast(0)
    val max = when {
        maxSetting > 0 && safeRaw <= maxSetting -> maxSetting
        safeRaw <= 255 -> 255
        safeRaw <= 1023 -> 1023
        safeRaw <= 2047 -> 2047
        safeRaw <= 4095 -> 4095
        else -> safeRaw
    }.coerceAtLeast(1)
    return (safeRaw.toFloat() / max).coerceIn(0f, 1f)
}

/** Never sets WindowManager screenBrightness to 0.0f (some OEMs blank the panel); keeps minimum visible backlight. */
internal fun windowBrightnessFromLevel(level: Float): Float = level.coerceIn(0.01f, 1f)

/** Converts a normalized 0..1 level into a discrete AudioManager stream step. */
internal fun volumeStepFromLevel(level: Float, maxStep: Int): Int {
    if (maxStep <= 0) return 0
    return (level.coerceIn(0f, 1f) * maxStep).roundToInt().coerceIn(0, maxStep)
}

internal fun formatPlayerClock(timeMillis: Long, locale: Locale = Locale.getDefault()): String =
    SimpleDateFormat("HH:mm", locale).format(Date(timeMillis))

internal fun batteryPercentFromIntent(level: Int, scale: Int): Int? {
    if (level < 0 || scale <= 0) return null
    return ((level * 100f) / scale).roundToInt().coerceIn(0, 100)
}

internal fun isBatteryChargingStatus(status: Int): Boolean =
    status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL

@Stable
internal class PlayerBrightnessController(
    private val context: Context,
    private val windowProvider: () -> android.view.Window?,
) {
    private var currentLevel: Float? = null

    fun readLevel(): Float {
        currentLevel?.let { return it }
        val windowBrightness = windowProvider()?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        val initial = if (windowBrightness in 0f..1f) {
            windowBrightness
        } else {
            val raw = runCatching {
                Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
            }.getOrDefault(128)
            val maxSetting = runCatching {
                val res = Resources.getSystem()
                val id = res.getIdentifier("config_screenBrightnessSettingMaximum", "integer", "android")
                if (id != 0) res.getInteger(id) else 0
            }.getOrDefault(0)
            normalizeSystemBrightness(raw, maxSetting)
        }
        currentLevel = initial
        return initial
    }

    fun applyLevel(level: Float): Float {
        val clamped = level.coerceIn(0f, 1f)
        currentLevel = clamped
        val window = windowProvider() ?: return clamped
        val attrs = window.attributes
        val target = windowBrightnessFromLevel(clamped)
        if (attrs.screenBrightness != target) {
            attrs.screenBrightness = target
            window.attributes = attrs
        }
        return clamped
    }
}

@Composable
internal fun rememberPlayerBrightnessController(active: Boolean): PlayerBrightnessController {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val controller = remember(context, activity) { PlayerBrightnessController(context) { activity?.window } }
    // Restore the window's original brightness when leaving the player so browsing screens follow system brightness.
    DisposableEffect(activity, active) {
        if (!active || activity == null) return@DisposableEffect onDispose { }
        val original = activity.window.attributes.screenBrightness
        onDispose {
            val attrs = activity.window.attributes
            if (attrs.screenBrightness != original) {
                attrs.screenBrightness = original
                activity.window.attributes = attrs
            }
        }
    }
    return controller
}

@Stable
internal class PlayerVolumeController(context: Context) {
    private val audio = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var lastAppliedStep = -1

    fun readLevel(): Float {
        val manager = audio ?: return 0f
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0f
        val current = manager.getStreamVolume(AudioManager.STREAM_MUSIC)
        lastAppliedStep = current
        return (current.toFloat() / max).coerceIn(0f, 1f)
    }

    fun applyLevel(level: Float): Float {
        val clamped = level.coerceIn(0f, 1f)
        val manager = audio ?: return clamped
        val max = manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        if (max <= 0) return 0f
        val step = volumeStepFromLevel(clamped, max)
        if (step != lastAppliedStep) {
            lastAppliedStep = step
            runCatching { manager.setStreamVolume(AudioManager.STREAM_MUSIC, step, 0) }
        }
        return clamped
    }
}

@Composable
internal fun rememberPlayerVolumeController(): PlayerVolumeController {
    val context = LocalContext.current
    return remember(context) { PlayerVolumeController(context) }
}

/**
 * Maps an incremental vertical finger movement [deltaY] (negative = upward) while holding a level button
 * into the next clamped level in [0, 1], eliminating dead zones when reversing direction at 0% or 100%.
 */
internal fun adjustedButtonDragLevel(currentLevel: Float, deltaY: Float, spanPx: Float): Float {
    val safeSpan = spanPx.coerceAtLeast(1f)
    return (currentLevel.coerceIn(0f, 1f) - deltaY / safeSpan).coerceIn(0f, 1f)
}

/** Maps a touch Y coordinate inside an open vertical slider track (top = 100%, bottom = 0%) into [0, 1]. */
internal fun levelFromVerticalTrackPosition(touchY: Float, trackHeightPx: Float): Float {
    if (trackHeightPx <= 0f) return 0f
    return (1f - touchY / trackHeightPx).coerceIn(0f, 1f)
}

/** Soft asymptotic rubber-band offset when dragging past 0% or 100%. */
internal fun dampedOverdragOffsetPx(overdragPx: Float, maxVisualPx: Float): Float {
    if (overdragPx == 0f || maxVisualPx <= 0f) return 0f
    val magnitude = abs(overdragPx)
    return sign(overdragPx) * maxVisualPx * (1f - 1f / (1f + magnitude / (maxVisualPx * 4f)))
}

internal fun levelControlIcon(control: PlayerLevelControl, level: Float, active: Boolean): ImageVector =
    when (control) {
        PlayerLevelControl.BRIGHTNESS -> AppIcons.Brightness
        PlayerLevelControl.VOLUME -> if (!active) {
            AppIcons.VolumeUp
        } else {
            val percent = (level.coerceIn(0f, 1f) * 100f).roundToInt()
            when {
                percent == 0 -> AppIcons.VolumeOff
                percent < 50 -> AppIcons.VolumeDown
                else -> AppIcons.VolumeUp
            }
        }
    }

internal enum class PlayerLevelControl(val label: String, val tag: String) {
    BRIGHTNESS("亮度", "player_brightness"),
    VOLUME("音量", "player_volume"),
}

private const val LevelButtonHoldExpandDelayMillis = 180L
private val LevelButtonDragSpanDp = 140.dp
private val LevelControlsContainerHeightDp = 172.dp
private val LevelButtonTop = 6.dp
private val SideButtonSize = 48.dp
private val SideButtonDiameter = 38.dp
private val SideIconSize = 21.dp
private val SideButtonInset = 12.dp
private val LevelExpandedCapsuleWidthDp = 46.dp
private val LevelExpandedCapsuleHeightDp = 164.dp

private enum class LevelButtonPhase1 { TAP, DRAGGING, CANCELLED }

/** A circle at rest, stretching into a pill as the brightness or volume slider opens. */
private fun Modifier.sideControlBackground(expansion: Float = 0f, adjusting: Boolean = false): Modifier {
    val backgroundAlpha = 0.56f + (0.78f - 0.56f) * expansion
    val borderAlpha = 0.10f + ((if (adjusting) 0.28f else 0.16f) - 0.10f) * expansion
    return clip(CircleShape)
        .background(Color.Black.copy(alpha = backgroundAlpha))
        .border(1.dp, Color.White.copy(alpha = borderAlpha), CircleShape)
}

@Composable
internal fun PlayerLockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    IconButton(
        onClick = onClick,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))
            .padding(start = SideButtonInset)
            .size(width = SideButtonSize, height = 54.dp)
            .testTag(if (locked) "player_touch_unlock" else "player_touch_lock"),
    ) {
        Box(Modifier.size(SideButtonDiameter).sideControlBackground(), contentAlignment = Alignment.Center) {
            Icon(
                imageVector = if (locked) AppIcons.Lock else AppIcons.LockOpen,
                contentDescription = if (locked) "解锁" else "锁屏",
                modifier = Modifier.size(SideIconSize),
                tint = Color.White,
            )
        }
    }
}

/** Keep the bottom-end rail below the volume target, or beside it on short screens. */
internal fun Modifier.avoidVolumeButton(): Modifier = layout { measurable, constraints ->
    val rail = measurable.measure(constraints)
    val volumeBottom = (constraints.maxHeight - LevelControlsContainerHeightDp.roundToPx()) / 2 +
        LevelButtonTop.roundToPx() + SideButtonSize.roundToPx()
    val overlap = constraints.maxHeight - rail.height < volumeBottom
    // When moved inwards the rail also needs to clear the seek bar.
    val end = if (overlap) (SideButtonSize + 8.dp).roundToPx() else 0
    val bottom = if (overlap) 20.dp.roundToPx() else 0
    layout(minOf(rail.width + end, constraints.maxWidth), minOf(rail.height + bottom, constraints.maxHeight)) {
        rail.placeRelative(0, 0)
    }
}

@Composable
internal fun PlayerLevelControls(
    openControl: PlayerLevelControl?,
    level: Float,
    holdingControl: PlayerLevelControl?,
    onToggle: (PlayerLevelControl) -> Unit,
    onHoldStart: (PlayerLevelControl) -> Float,
    onLevelChange: (PlayerLevelControl, Float) -> Unit,
    onHoldEnd: (PlayerLevelControl, didDrag: Boolean, wasOpenAtDown: Boolean) -> Unit,
    onPressingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(LevelControlsContainerHeightDp)
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))
            .padding(horizontal = SideButtonInset),
    ) {
        PlayerLevelSideControl(
            control = PlayerLevelControl.BRIGHTNESS,
            isStart = true,
            expanded = openControl == PlayerLevelControl.BRIGHTNESS,
            holding = holdingControl == PlayerLevelControl.BRIGHTNESS,
            level = level,
            onToggle = onToggle,
            onHoldStart = onHoldStart,
            onLevelChange = onLevelChange,
            onHoldEnd = onHoldEnd,
            onPressingChange = onPressingChange,
            modifier = Modifier.align(Alignment.TopStart),
        )
        PlayerLevelSideControl(
            control = PlayerLevelControl.VOLUME,
            isStart = false,
            expanded = openControl == PlayerLevelControl.VOLUME,
            holding = holdingControl == PlayerLevelControl.VOLUME,
            level = level,
            onToggle = onToggle,
            onHoldStart = onHoldStart,
            onLevelChange = onLevelChange,
            onHoldEnd = onHoldEnd,
            onPressingChange = onPressingChange,
            modifier = Modifier.align(Alignment.TopEnd),
        )
    }
}

@Composable
private fun PlayerLevelSideControl(
    control: PlayerLevelControl,
    isStart: Boolean,
    expanded: Boolean,
    holding: Boolean,
    level: Float,
    onToggle: (PlayerLevelControl) -> Unit,
    onHoldStart: (PlayerLevelControl) -> Float,
    onLevelChange: (PlayerLevelControl, Float) -> Unit,
    onHoldEnd: (PlayerLevelControl, didDrag: Boolean, wasOpenAtDown: Boolean) -> Unit,
    onPressingChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    var buttonPressed by remember(control) { mutableStateOf(false) }
    var trackDragging by remember(control) { mutableStateOf(false) }
    var rawOverdragPx by remember(control) { mutableFloatStateOf(0f) }
    // Cache this side's own level so switching directly from Brightness to Volume never flashes the
    // other side's value while this capsule finishes its collapse animation.
    var cachedLevel by remember(control) { mutableFloatStateOf(level.coerceIn(0f, 1f)) }
    if (expanded) cachedLevel = level.coerceIn(0f, 1f)

    val latestExpanded by rememberUpdatedState(expanded)
    val latestLevel by rememberUpdatedState(cachedLevel)
    val latestOnToggle by rememberUpdatedState(onToggle)
    val latestOnHoldStart by rememberUpdatedState(onHoldStart)
    val latestOnLevelChange by rememberUpdatedState(onLevelChange)
    val latestOnHoldEnd by rememberUpdatedState(onHoldEnd)
    val latestOnPressingChange by rememberUpdatedState(onPressingChange)

    val activelyAdjusting = holding || trackDragging
    val expandProgress by animateFloatAsState(
        targetValue = if (expanded) 1f else 0f,
        animationSpec = if (expanded) {
            spring(dampingRatio = 0.80f, stiffness = 420f, visibilityThreshold = 0.002f)
        } else {
            spring(dampingRatio = 0.90f, stiffness = 520f, visibilityThreshold = 0.002f)
        },
        label = "${control.tag}_expand",
    )
    val clampedExpand = expandProgress.coerceIn(0f, 1f)
    val displayedLevel by animateFloatAsState(
        targetValue = cachedLevel.coerceIn(0f, 1f),
        animationSpec = if (activelyAdjusting) {
            snap()
        } else {
            spring(dampingRatio = 0.92f, stiffness = 750f, visibilityThreshold = 0.002f)
        },
        label = "${control.tag}_level",
    )
    val pressScale by animateFloatAsState(
        targetValue = when {
            holding -> 1.03f
            buttonPressed && !expanded -> 0.91f
            else -> 1f
        },
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 560f, visibilityThreshold = 0.002f),
        label = "${control.tag}_press_scale",
    )
    val animatedOverdragPx by animateFloatAsState(
        targetValue = rawOverdragPx,
        animationSpec = if (holding) snap() else spring(dampingRatio = 0.65f, stiffness = 480f),
        label = "${control.tag}_overdrag",
    )
    val maxOverdragVisualPx = remember(density) { with(density) { 4.dp.toPx() } }
    val overdragVisualPx = dampedOverdragOffsetPx(animatedOverdragPx, maxOverdragVisualPx)
    val trackWidthDp by animateDpAsState(
        targetValue = if (activelyAdjusting) 14.dp else 10.dp,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 480f),
        label = "${control.tag}_track_width",
    )
    val iconTint by animateColorAsState(
        targetValue = if (expanded || buttonPressed) Orange else Color.White,
        animationSpec = tween(160),
        label = "${control.tag}_icon_tint",
    )

    val capsuleWidth = lerp(SideButtonDiameter, LevelExpandedCapsuleWidthDp, clampedExpand)
    val capsuleHeight = lerp(SideButtonDiameter, LevelExpandedCapsuleHeightDp, clampedExpand)
    val capsuleTopPadding = lerp(11.dp, 4.dp, clampedExpand)
    val iconSlotHeight = lerp(SideButtonDiameter, 50.dp, clampedExpand)
    val trackAlpha = ((clampedExpand - 0.12f) / 0.88f).coerceIn(0f, 1f)
    val badgeProgress = ((clampedExpand - 0.16f) / 0.84f).coerceIn(0f, 1f)
    val showExpandedChildren = expanded || clampedExpand > 0.02f

    Box(modifier = modifier.height(LevelControlsContainerHeightDp)) {
        // Floating readout pill sits beside the vertical capsule so the thumb never occludes the percentage.
        if (showExpandedChildren) {
            val percent = (displayedLevel * 100f).roundToInt()
            val slideOffsetPx = remember(density, isStart) {
                with(density) { (if (isStart) -14.dp else 14.dp).toPx() }
            }
            Row(
                modifier = Modifier
                    .align(if (isStart) Alignment.TopStart else Alignment.TopEnd)
                    .padding(
                        top = 94.dp,
                        start = if (isStart) 56.dp else 0.dp,
                        end = if (isStart) 0.dp else 56.dp,
                    )
                    .graphicsLayer {
                        alpha = badgeProgress
                        translationX = slideOffsetPx * (1f - badgeProgress)
                        translationY = overdragVisualPx * 0.45f
                        val scale = 0.90f + 0.10f * badgeProgress
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xD9141418))
                    .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = control.label,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = "$percent%",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }

        Box(
            modifier = Modifier
                .align(if (isStart) Alignment.TopStart else Alignment.TopEnd)
                .width(SideButtonSize)
                .height(LevelControlsContainerHeightDp),
        ) {
            // Morphing visual capsule: blooms smoothly downward from the circular button into a vertical pill slider.
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = capsuleTopPadding)
                    .size(width = capsuleWidth, height = capsuleHeight)
                    .graphicsLayer {
                        scaleX = pressScale
                        scaleY = pressScale
                        translationY = overdragVisualPx
                        transformOrigin = TransformOrigin(0.5f, 0.16f)
                    }
                    .sideControlBackground(clampedExpand, activelyAdjusting),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth().height(iconSlotHeight),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = levelControlIcon(control, displayedLevel, active = showExpandedChildren),
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier
                            .size(SideIconSize)
                            .graphicsLayer {
                                val iconScale = if (activelyAdjusting) 1.06f else 1f
                                scaleX = iconScale
                                scaleY = iconScale
                            },
                    )
                }
                if (showExpandedChildren) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(bottom = 12.dp)
                            .testTag("${control.tag}_slider")
                            .semantics(mergeDescendants = true) {
                                contentDescription = control.label
                                progressBarRangeInfo = ProgressBarRangeInfo(displayedLevel, 0f..1f)
                                setProgress { target ->
                                    latestOnLevelChange(control, target.coerceIn(0f, 1f))
                                    true
                                }
                            }
                            .pointerInput(control, expanded) {
                                if (!expanded) return@pointerInput
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    down.consume()
                                    trackDragging = true
                                    latestOnPressingChange(true)
                                    try {
                                        val initial = levelFromVerticalTrackPosition(down.position.y, size.height.toFloat())
                                        latestOnLevelChange(control, initial)
                                        while (true) {
                                            val event = awaitPointerEvent()
                                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                            if (!change.pressed) {
                                                change.consume()
                                                break
                                            }
                                            change.consume()
                                            val next = levelFromVerticalTrackPosition(change.position.y, size.height.toFloat())
                                            latestOnLevelChange(control, next)
                                        }
                                    } finally {
                                        trackDragging = false
                                        latestOnPressingChange(false)
                                    }
                                }
                            },
                    ) {
                        val accent = Orange
                        val accentHighlight = Color(
                            red = (accent.red + (1f - accent.red) * 0.24f).coerceIn(0f, 1f),
                            green = (accent.green + (1f - accent.green) * 0.24f).coerceIn(0f, 1f),
                            blue = (accent.blue + (1f - accent.blue) * 0.24f).coerceIn(0f, 1f),
                            alpha = accent.alpha,
                        )
                        Canvas(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer { alpha = trackAlpha },
                        ) {
                            val barWidth = trackWidthDp.toPx().coerceAtMost(size.width * 0.56f)
                            val left = (size.width - barWidth) / 2f
                            val radius = CornerRadius(barWidth / 2f, barWidth / 2f)
                            val trackRect = RoundRect(
                                left = left,
                                top = 0f,
                                right = left + barWidth,
                                bottom = size.height,
                                cornerRadius = radius,
                            )
                            drawRoundRect(
                                color = Color.White.copy(alpha = 0.22f),
                                topLeft = Offset(left, 0f),
                                size = Size(barWidth, size.height),
                                cornerRadius = radius,
                            )
                            val clamped = displayedLevel.coerceIn(0f, 1f)
                            if (clamped > 0.002f) {
                                val fillHeight = size.height * clamped
                                val fillTop = size.height - fillHeight
                                val trackPath = Path().apply { addRoundRect(trackRect) }
                                clipPath(trackPath) {
                                    drawRect(
                                        brush = Brush.verticalGradient(
                                            colors = listOf(accentHighlight, accent),
                                            startY = fillTop,
                                            endY = size.height,
                                        ),
                                        topLeft = Offset(left, fillTop),
                                        size = Size(barWidth, fillHeight),
                                    )
                                    if (clamped in 0.04f..0.97f) {
                                        val capHeight = 2.5.dp.toPx()
                                        drawRoundRect(
                                            color = Color.White.copy(alpha = 0.92f),
                                            topLeft = Offset(left + 1.5.dp.toPx(), fillTop + 1.5.dp.toPx()),
                                            size = Size((barWidth - 3.dp.toPx()).coerceAtLeast(2f), capHeight),
                                            cornerRadius = CornerRadius(capHeight / 2f, capHeight / 2f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Stationary button hit & gesture target: stays locked at the resting icon spot (top = 6..54dp) so
            // local pointer coordinates never drift while the capsule animates open underneath it.
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = LevelButtonTop)
                    .size(SideButtonSize)
                    .testTag(control.tag)
                    .semantics {
                        role = Role.Button
                        contentDescription = "${if (expanded) "关闭" else "调节"}${control.label}"
                        onClick {
                            latestOnToggle(control)
                            true
                        }
                    }
                    .pointerInput(control) {
                        val touchSlop = viewConfiguration.touchSlop
                        val dragSpanPx = LevelButtonDragSpanDp.toPx()
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            down.consume()
                            buttonPressed = true
                            latestOnPressingChange(true)
                            val wasOpenAtDown = latestExpanded
                            val startPos = down.position
                            var lastY = startPos.y
                            var holdActive = false
                            var didDrag = false
                            var currentLevel = latestLevel
                            var overdrag = 0f
                            var hitBoundHaptic = false

                            fun beginHold(anchorY: Float) {
                                if (holdActive) return
                                holdActive = true
                                lastY = anchorY
                                currentLevel = latestOnHoldStart(control)
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }

                            try {
                                val phase1 = withTimeoutOrNull(LevelButtonHoldExpandDelayMillis) {
                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                            ?: return@withTimeoutOrNull LevelButtonPhase1.CANCELLED
                                        if (!change.pressed) {
                                            val cancelled = change.isConsumed
                                            change.consume()
                                            return@withTimeoutOrNull if (cancelled) {
                                                LevelButtonPhase1.CANCELLED
                                            } else {
                                                LevelButtonPhase1.TAP
                                            }
                                        }
                                        val moved = (change.position - startPos).getDistance()
                                        if (moved >= touchSlop) {
                                            change.consume()
                                            val totalDy = change.position.y - startPos.y
                                            val effectiveDy = when {
                                                totalDy < -touchSlop -> totalDy + touchSlop
                                                totalDy > touchSlop -> totalDy - touchSlop
                                                else -> 0f
                                            }
                                            beginHold(change.position.y)
                                            didDrag = true
                                            if (effectiveDy != 0f) {
                                                val next = adjustedButtonDragLevel(currentLevel, effectiveDy, dragSpanPx)
                                                if (next != currentLevel) {
                                                    currentLevel = next
                                                    latestOnLevelChange(control, next)
                                                }
                                            }
                                            return@withTimeoutOrNull LevelButtonPhase1.DRAGGING
                                        }
                                        lastY = change.position.y
                                        change.consume()
                                    }
                                }

                                when (phase1) {
                                    LevelButtonPhase1.TAP -> {
                                        latestOnToggle(control)
                                        return@awaitEachGesture
                                    }
                                    LevelButtonPhase1.CANCELLED -> return@awaitEachGesture
                                    null -> beginHold(lastY)
                                    LevelButtonPhase1.DRAGGING -> Unit
                                }

                                val holdAnchorY = lastY
                                val holdDragSlop = touchSlop * 0.5f
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) {
                                        change.consume()
                                        break
                                    }
                                    val deltaY = if (!didDrag) {
                                        val fromAnchor = change.position.y - holdAnchorY
                                        if (abs(fromAnchor) >= holdDragSlop) {
                                            didDrag = true
                                            when {
                                                fromAnchor < -holdDragSlop -> fromAnchor + holdDragSlop
                                                fromAnchor > holdDragSlop -> fromAnchor - holdDragSlop
                                                else -> 0f
                                            }
                                        } else {
                                            0f
                                        }
                                    } else {
                                        change.position.y - lastY
                                    }
                                    if (didDrag && deltaY != 0f) {
                                        lastY = change.position.y
                                        val next = adjustedButtonDragLevel(currentLevel, deltaY, dragSpanPx)
                                        val pushingTop = next >= 1f && deltaY < 0f
                                        val pushingBottom = next <= 0f && deltaY > 0f
                                        if (pushingTop || pushingBottom) {
                                            overdrag += deltaY
                                            rawOverdragPx = overdrag
                                            if (!hitBoundHaptic) {
                                                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                                hitBoundHaptic = true
                                            }
                                        } else {
                                            if (overdrag != 0f) {
                                                overdrag = 0f
                                                rawOverdragPx = 0f
                                            }
                                            hitBoundHaptic = false
                                        }
                                        if (next != currentLevel) {
                                            currentLevel = next
                                            latestOnLevelChange(control, next)
                                        }
                                    } else if (didDrag) {
                                        lastY = change.position.y
                                    }
                                    change.consume()
                                }
                            } finally {
                                buttonPressed = false
                                rawOverdragPx = 0f
                                latestOnPressingChange(false)
                                if (holdActive) {
                                    latestOnHoldEnd(control, didDrag, wasOpenAtDown)
                                }
                            }
                        }
                    },
            )
        }
    }
}

/** Center overlay shown while dragging brightness or volume in landscape playback. */
@Composable
internal fun PlayerGestureHud(
    kind: LandscapeGestureKind,
    level: Float,
    modifier: Modifier = Modifier,
) {
    val clamped = level.coerceIn(0f, 1f)
    val percent = (clamped * 100f).roundToInt()
    val icon = when (kind) {
        LandscapeGestureKind.BRIGHTNESS -> AppIcons.Brightness
        LandscapeGestureKind.VOLUME -> when {
            percent == 0 -> AppIcons.VolumeOff
            percent < 50 -> AppIcons.VolumeDown
            else -> AppIcons.VolumeUp
        }
        LandscapeGestureKind.HORIZONTAL_SEEK, LandscapeGestureKind.SWITCH_EPISODE -> return
    }
    val label = if (kind == LandscapeGestureKind.BRIGHTNESS) "亮度" else "音量"
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(horizontal = 18.dp, vertical = 12.dp)
            .testTag("player_gesture_hud")
            .semantics { contentDescription = "$label $percent%" },
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(
                text = label,
                color = Color.White.copy(alpha = 0.86f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = "$percent%",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum"),
            )
        }
        val accent = Orange
        Canvas(Modifier.width(126.dp).height(4.dp)) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(Color.White.copy(alpha = 0.24f), cornerRadius = radius)
            if (clamped > 0f) {
                drawRoundRect(
                    color = accent,
                    size = Size(size.width * clamped, size.height),
                    cornerRadius = radius,
                )
            }
        }
    }
}

/** Live system clock + battery badge for the landscape full-screen player top bar (where system bars are hidden). */
@Composable
internal fun PlayerSystemStatusIndicator(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var batteryPercent by remember { mutableIntStateOf(-1) }
    var charging by remember { mutableStateOf(false) }

    DisposableEffect(context) {
        fun updateBattery(intent: Intent?) {
            if (intent == null) return
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            batteryPercentFromIntent(level, scale)?.let { batteryPercent = it }
            val status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            charging = isBatteryChargingStatus(status)
        }

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                when (intent?.action) {
                    Intent.ACTION_TIME_TICK, Intent.ACTION_TIME_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                        nowMillis = System.currentTimeMillis()
                    }
                    Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        nowMillis = System.currentTimeMillis()
        val sticky = runCatching {
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }.getOrNull()
        updateBattery(sticky)
        if (batteryPercent < 0) {
            val fallback = runCatching {
                context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            }.getOrNull()
            updateBattery(fallback)
        }
        onDispose { runCatching { context.unregisterReceiver(receiver) } }
    }

    val clockText = remember(nowMillis) { formatPlayerClock(nowMillis) }
    val statusDescription = buildString {
        append("当前时间 ")
        append(clockText)
        if (batteryPercent >= 0) {
            append("，电量 ")
            append(batteryPercent)
            append('%')
            if (charging) append("，充电中")
        }
    }

    Row(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(Color.White.copy(alpha = 0.12f))
            .padding(horizontal = 9.dp, vertical = 4.dp)
            .testTag("player_system_status")
            .semantics(mergeDescendants = true) { contentDescription = statusDescription },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Text(
            text = clockText,
            color = Color.White.copy(alpha = 0.92f),
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            softWrap = false,
            style = TextStyle(fontFeatureSettings = "tnum"),
            modifier = Modifier.testTag("player_clock"),
        )
        if (batteryPercent >= 0) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.testTag("player_battery"),
            ) {
                PlayerBatteryGlyph(percent = batteryPercent, charging = charging)
                Text(
                    text = "$batteryPercent%",
                    color = Color.White.copy(alpha = 0.85f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    softWrap = false,
                    style = TextStyle(fontFeatureSettings = "tnum"),
                )
            }
        }
    }
}

@Composable
private fun PlayerBatteryGlyph(percent: Int, charging: Boolean) {
    val fillColor = when {
        charging -> Color(0xFF4ADE80)
        percent <= 20 -> Color(0xFFFF6B57)
        else -> Color.White.copy(alpha = 0.92f)
    }
    Box(contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(width = 20.dp, height = 11.dp)) {
            val stroke = 1.2.dp.toPx()
            val capW = 1.6.dp.toPx()
            val capGap = 1.dp.toPx()
            val bodyW = size.width - capW - capGap
            val bodyRadius = 2.4.dp.toPx()
            drawRoundRect(
                color = Color.White.copy(alpha = 0.78f),
                topLeft = Offset(stroke / 2f, stroke / 2f),
                size = Size(bodyW - stroke, size.height - stroke),
                cornerRadius = CornerRadius(bodyRadius),
                style = Stroke(width = stroke),
            )
            val capH = size.height * 0.42f
            drawRoundRect(
                color = Color.White.copy(alpha = 0.78f),
                topLeft = Offset(bodyW + capGap, (size.height - capH) / 2f),
                size = Size(capW, capH),
                cornerRadius = CornerRadius(capW / 2f),
            )
            val pad = stroke + 1.dp.toPx()
            val innerW = (bodyW - pad * 2f).coerceAtLeast(0f)
            val innerH = (size.height - pad * 2f).coerceAtLeast(0f)
            val fraction = (percent / 100f).coerceIn(0f, 1f)
            if (innerW > 0f && innerH > 0f && fraction > 0f) {
                drawRoundRect(
                    color = fillColor,
                    topLeft = Offset(pad, pad),
                    size = Size((innerW * fraction).coerceAtLeast(1.5.dp.toPx().coerceAtMost(innerW)), innerH),
                    cornerRadius = CornerRadius(1.2.dp.toPx()),
                )
            }
        }
        if (charging) {
            Icon(
                imageVector = AppIcons.Bolt,
                contentDescription = null,
                tint = Color.Black.copy(alpha = 0.85f),
                modifier = Modifier.padding(end = 2.dp).size(9.dp),
            )
        }
    }
}
