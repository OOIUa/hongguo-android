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
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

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

internal enum class PlayerLevelControl(val label: String, val tag: String) {
    BRIGHTNESS("亮度", "player_brightness"),
    VOLUME("音量", "player_volume"),
}

@Composable
internal fun PlayerLevelControls(
    openControl: PlayerLevelControl?,
    level: Float,
    onToggle: (PlayerLevelControl) -> Unit,
    onLevelChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth()
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerLevelButton(PlayerLevelControl.BRIGHTNESS, openControl == PlayerLevelControl.BRIGHTNESS, onToggle)
        if (openControl != null) {
            Box(Modifier.weight(1f).padding(horizontal = 8.dp),
                contentAlignment = if (openControl == PlayerLevelControl.BRIGHTNESS) Alignment.CenterStart else Alignment.CenterEnd) {
                PlayerLevelSlider(openControl, level, onLevelChange)
            }
        }
        PlayerLevelButton(PlayerLevelControl.VOLUME, openControl == PlayerLevelControl.VOLUME, onToggle)
    }
}

@Composable
private fun PlayerLevelButton(control: PlayerLevelControl, open: Boolean, onToggle: (PlayerLevelControl) -> Unit) {
    IconButton(onClick = { onToggle(control) }, modifier = Modifier.testTag(control.tag)) {
        Box(
            modifier = Modifier.size(36.dp).background(Color.Black.copy(alpha = if (open) .8f else .56f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = if (control == PlayerLevelControl.BRIGHTNESS) AppIcons.Brightness else AppIcons.VolumeUp,
                contentDescription = "${if (open) "关闭" else "调节"}${control.label}",
                tint = if (open) Orange else Color.White,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun PlayerLevelSlider(control: PlayerLevelControl, level: Float, onLevelChange: (Float) -> Unit) {
    val percent = (level * 100f).roundToInt()
    Column(
        Modifier.width(154.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xEB17171B))
            .pointerInput(Unit) { detectTapGestures {} }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(control.label, color = Color.White, fontSize = 13.sp)
            Text("$percent%", color = Color.White, fontSize = 13.sp)
        }
        Slider(
            value = level,
            onValueChange = onLevelChange,
            modifier = Modifier.fillMaxWidth().testTag("${control.tag}_slider")
                .semantics { contentDescription = control.label },
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Orange,
                inactiveTrackColor = Color.White.copy(alpha = .24f)),
        )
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
