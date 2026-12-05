package com.hongguo.android

import android.annotation.SuppressLint
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect as PlatformRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Detects Xiaomi HyperOS (澎湃OS) on Xiaomi / Redmi / POCO devices; used for the default 底栏样式. MIUI and other vendors return false. */
internal object SystemRom {
    /** Present only on HyperOS builds (e.g. "1", "2", "4"); MIUI uses ro.miui.ui.version.* instead. */
    private const val HYPER_OS_VERSION_CODE = "ro.mi.os.version.code"

    val isHyperOs: Boolean by lazy { isHyperOs(::systemProperty) }

    internal fun isHyperOs(read: (String) -> String?): Boolean = !read(HYPER_OS_VERSION_CODE).isNullOrBlank()

    @SuppressLint("PrivateApi")
    private fun systemProperty(key: String): String? = try {
        Class.forName("android.os.SystemProperties").getMethod("get", String::class.java).invoke(null, key) as? String
    } catch (_: Throwable) {
        runCatching {
            ProcessBuilder("getprop", key).redirectErrorStream(true).start()
                .inputStream.bufferedReader().use { it.readLine() }
        }.getOrNull()
    }
}

/**
 * Extra bottom space a page must leave so its last item can scroll clear of the floating capsule.
 * Zero wherever the classic bar is used, because there the page already ends above the bar.
 */
internal val LocalNavClearance = compositionLocalOf { 0.dp }

/** [PaddingValues] with [LocalNavClearance] added to the bottom. */
@Composable
internal fun PaddingValues.plusNavClearance(): PaddingValues {
    val clearance = LocalNavClearance.current
    if (clearance == 0.dp) return this
    val direction = LocalLayoutDirection.current
    return PaddingValues(start = calculateStartPadding(direction), top = calculateTopPadding(),
        end = calculateEndPadding(direction), bottom = calculateBottomPadding() + clearance)
}

// iOS 26 compact floating tab capsule proportions.
private val CapsuleHeight = 58.dp
private val CapsuleGap = 6.dp
private val CapsuleSideMargin = 22.dp
private val CapsuleMaxWidth = 388.dp
private val CapsuleShape = RoundedCornerShape(50)
private val GlassBlurDp = 6.5.dp
private val GlassBevelDp = 9.5.dp
private val GlassRefractionDp = 15.dp

/** Space the capsule occupies above the bottom edge, including the system navigation bar. */
@Composable
internal fun floatingNavClearance(): Dp =
    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + CapsuleGap + CapsuleHeight + 12.dp

/**
 * Offscreen sampling scale for the backdrop buffer (~240 dpi effective), keeping blur + AGSL
 * cost flat across 1080p/1.5K/2K screens while staying crisp under optical blur.
 */
internal fun glassBackdropScale(density: Float): Float =
    if (density <= 0f) 0.5f else (1.5f / density).coerceIn(0.45f, 0.75f)

/**
 * Shared zero-allocation bounds holder for the active selection pill / swelling crystal droplet.
 * Used identically by the optical droplet shader AND the per-pixel tab color clip mask so active tinting
 * stays locked pixel-for-pixel to the droplet's exact physical position (matching native iOS 26 Liquid Glass).
 */
internal class DropletBounds {
    var left: Float = 0f; private set
    var top: Float = 0f; private set
    var width: Float = 0f; private set
    var height: Float = 0f; private set
    var radius: Float = 0f; private set
    var liquid: Float = 0f; private set

    fun update(
        barWidth: Float,
        barHeight: Float,
        tabCount: Int,
        position: Float,
        velocity: Float,
        press: Float,
        density: Float,
        vertical: Boolean,
    ) {
        val rawPress = press.coerceIn(0f, 1f)
        val speed = abs(velocity)
        liquid = maxOf(rawPress, (speed * 0.085f).coerceIn(0f, 0.88f))

        val trackLength = if (vertical) barHeight else barWidth
        val trackWidth = if (vertical) barWidth else barHeight
        val itemLength = trackLength / tabCount.coerceAtLeast(1)
        val stretch = (speed * 0.018f).coerceIn(0f, 0.26f)
        val inset = 4f * density
        val baseLength = (itemLength - inset * 2f).coerceAtLeast(24f)
        val baseBreadth = (trackWidth - inset * 2f).coerceAtLeast(24f)

        // Continuously grows from the exact resting platter at liquid=0 to a ~4.5dp overhanging water drop at liquid=1.
        val alongGrow = 6f * density * liquid + itemLength * 0.22f * stretch
        val crossGrow = 5.0f * density * liquid - 3.2f * density * stretch
        val length = (baseLength + alongGrow).coerceAtMost(trackLength + 8f * density)
        val breadth = (baseBreadth + crossGrow * 2f).coerceIn(baseBreadth * 0.88f, trackWidth + 10f * density)

        val centerAlong = (position + 0.5f) * itemLength
        val endMargin = inset * (1f - liquid) - 3f * density * liquid
        val minAlong = endMargin
        val maxAlong = trackLength - length - endMargin
        val along = (centerAlong - length * 0.5f).coerceIn(minAlong, maxAlong.coerceAtLeast(minAlong))
        val across = (trackWidth - breadth) * 0.5f

        left = if (vertical) across else along
        top = if (vertical) along else across
        width = if (vertical) breadth else length
        height = if (vertical) length else breadth
        radius = minOf(width, height) * 0.5f
    }

    fun writeTo(path: Path) {
        path.rewind()
        if (width > 0f && height > 0f) {
            path.addRoundRect(
                RoundRect(
                    left = left,
                    top = top,
                    right = left + width,
                    bottom = top + height,
                    cornerRadius = CornerRadius(radius, radius),
                ),
            )
        }
    }
}

/** Reusable mutable holder for the moving selection droplet so drawing allocates zero objects per frame. */
internal class LensScratch {
    var left: Float = 0f; private set
    var top: Float = 0f; private set
    var width: Float = 0f; private set
    var height: Float = 0f; private set
    var liquid: Float = 0f; private set

    fun update(
        barWidth: Float,
        barHeight: Float,
        tabCount: Int,
        position: Float,
        velocity: Float,
        press: Float,
        insetX: Float,
        insetY: Float,
        crossGrowth: Float,
        vertical: Boolean = false,
    ) {
        val trackLength = if (vertical) barHeight else barWidth
        val trackWidth = if (vertical) barWidth else barHeight
        val alongInset = if (vertical) insetY else insetX
        val crossInset = if (vertical) insetX else insetY
        val itemLength = trackLength / tabCount.coerceAtLeast(1)
        val clampedPress = press.coerceIn(0f, 1f)
        val speed = abs(velocity)
        // Stretch along the gesture and compress across it, preserving fluid volume.
        val stretch = (speed * 0.015f).coerceIn(0f, 0.26f)
        val glideGlow = (speed * 0.095f).coerceIn(0f, 0.90f)
        liquid = maxOf(clampedPress, glideGlow)
        val endMargin = minOf(alongInset * (1f - 0.55f * clampedPress), trackLength * 0.5f)
        val baseLength = (itemLength - alongInset * 2f).coerceAtLeast(0f)
        val length = (baseLength + itemLength * (0.15f * clampedPress + 0.34f * stretch))
            .coerceAtMost(trackLength - endMargin * 2f)
        val baseWidth = (trackWidth - crossInset * 2f).coerceAtLeast(0f)
        val crossExpand = crossGrowth * (clampedPress - 0.45f * stretch)
        val breadth = (baseWidth + crossExpand * 2f)
            .coerceIn(baseWidth * 0.86f, (trackWidth - 2f).coerceAtLeast(baseWidth))
        val center = (position + 0.5f) * itemLength
        val along = (center - length * 0.5f).coerceIn(endMargin, (trackLength - length - endMargin).coerceAtLeast(endMargin))
        val across = (trackWidth - breadth) * 0.5f
        if (vertical) {
            top = along
            left = across
            height = length
            width = breadth
        } else {
            left = along
            top = across
            width = length
            height = breadth
        }
    }
}

/**
 * What sits behind the glass. The page records itself into [layer] once per frame and the capsule re-draws that
 * same layer downsampled, blurred, and refracted, so no second composition of the page is needed.
 */
@Stable
internal class GlassBackdrop(val layer: GraphicsLayer) {
    internal var origin by mutableStateOf(Offset.Zero)
    /** Bumped whenever the page re-records, so the capsule redraws even when only content behind it moved. */
    internal var version by mutableIntStateOf(0)
        private set

    fun markRecorded() {
        Snapshot.withoutReadObservation { version++ }
    }
}

@Composable
internal fun rememberGlassBackdrop(): GlassBackdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { GlassBackdrop(layer) }
}

/**
 * Marks the page content as the glass backdrop. Put it before the page's own background in the modifier chain.
 * On Android 8–11 (API < 31) backdrop blur is unavailable, so this is a no-op with zero recording overhead.
 */
internal fun Modifier.glassBackdropSource(backdrop: GlassBackdrop): Modifier =
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) this
    else this
        .trackGlassBackdropPosition(backdrop)
        .drawWithContent {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
            // Only the glass surface should observe this counter when the page records a new frame.
            backdrop.markRecorded()
        }

internal fun Modifier.trackGlassBackdropPosition(backdrop: GlassBackdrop): Modifier =
    onGloballyPositioned { backdrop.origin = it.positionInRoot() }

private val liquidGlassShaderAvailable by lazy {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) true
    else runCatching {
        RuntimeShader(IOS_SHELL_AGSL)
        RuntimeShader(IOS_DROPLET_LENS_AGSL)
    }.isSuccess
}

internal fun isLiquidGlassShaderAvailable(): Boolean = liquidGlassShaderAvailable

/**
 * iOS 26 Liquid Glass floating tab bar with authentic Z-ordering:
 * 1. Outer crystal glass shell: soft 6.5dp blurred backdrop with narrow 9.5dp curved-bezel refraction and
 *    a razor-thin 0.8dp diagonal specular rim (plus a clean nested platter at rest).
 * 2. Floating crystal droplet lens (BELOW the icons & labels, ABOVE the outer shell): swells ~4.5dp beyond
 *    the capsule edges on long-press, drag, or tap-glide, refracting the sharp unblurred background and outer
 *    capsule rim with subtle prismatic dispersion and crisp Fresnel rim highlights—never obscuring or ghosting tabs.
 * 3. Topmost crisp tab icons & labels: always razor sharp, gently lifted & tinted as the droplet glides beneath.
 */
@Composable
internal fun LiquidGlassNavigationBar(
    selected: AppTab,
    onSelect: (AppTab) -> Unit,
    tabs: List<AppNavTab>,
    style: AppThemeStyle,
    backdrop: GlassBackdrop,
    modifier: Modifier = Modifier,
    vertical: Boolean = false,
    overVideo: Boolean = false,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val haptics = LocalHapticFeedback.current
    val palette = LocalHongguoPalette.current
    val scope = rememberCoroutineScope()
    val selectedIndex = tabs.indexOfFirst { it.tab == selected }.coerceAtLeast(0)
    val isDark = palette.isDark

    val activeColor = AccentInk
    val idleColor = if (isDark) Color.White.copy(alpha = 0.86f) else Color(0xFF1C1C1E).copy(alpha = 0.82f)

    var longPressHeld by remember(vertical) { mutableStateOf(false) }
    var dragging by remember(vertical) { mutableStateOf(false) }
    var dragPos by remember(vertical) { mutableFloatStateOf(selectedIndex.toFloat()) }
    var hovered by remember(vertical) { mutableIntStateOf(selectedIndex) }
    val follow = remember(vertical) { Animatable(selectedIndex.toFloat()) }
    val followSpring = spring<Float>(dampingRatio = .78f, stiffness = 1350f)
    val settle = remember(vertical) { Animatable(selectedIndex.toFloat()) }
    val tapPulse = remember(vertical) { Animatable(0f) }

    val lensActive = dragging || longPressHeld
    val heldLevel = animateFloatAsState(
        targetValue = if (lensActive) 1f else 0f,
        animationSpec = spring(dampingRatio = .58f, stiffness = 420f),
        label = "ios_lens_swell",
    )

    val targetOverdrag = if (dragging) {
        when {
            dragPos < 0f -> dragPos
            dragPos > tabs.lastIndex.toFloat() -> dragPos - tabs.lastIndex.toFloat()
            else -> 0f
        }
    } else 0f
    val overdrag = animateFloatAsState(
        targetValue = targetOverdrag,
        animationSpec = spring(dampingRatio = .52f, stiffness = 480f),
        label = "ios_capsule_rubberband",
    )

    var lastAnimatedIndex by remember(vertical) { mutableIntStateOf(selectedIndex) }
    LaunchedEffect(selectedIndex, vertical) {
        if (!dragging && !longPressHeld) {
            val moved = lastAnimatedIndex != selectedIndex
            lastAnimatedIndex = selectedIndex
            hovered = selectedIndex
            if (moved) {
                launch {
                    tapPulse.snapTo(0.86f)
                    tapPulse.animateTo(0f, spring(dampingRatio = .70f, stiffness = 260f))
                }
            }
            settle.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = spring(dampingRatio = .62f, stiffness = 360f),
            )
        } else {
            lastAnimatedIndex = selectedIndex
        }
    }

    val lensPosition = remember(follow, settle) { { if (dragging || longPressHeld) follow.value else settle.value } }
    val lensVelocity = remember(follow, settle) { { if (dragging || longPressHeld) follow.velocity else settle.velocity } }
    val lensPress = remember(heldLevel, tapPulse) { { maxOf(heldLevel.value, tapPulse.value) } }

    val currentSelectedIndex by rememberUpdatedState(selectedIndex)
    val currentTabs by rememberUpdatedState(tabs)
    val currentOnSelect by rememberUpdatedState(onSelect)
    val selectTab = remember {
        { index: Int ->
            keyboard?.hide()
            focus.clearFocus()
            currentOnSelect(currentTabs[index].tab)
        }
    }

    var capsuleOrigin by remember { mutableStateOf(Offset.Zero) }
    val base = Canvas

    val container = if (vertical) modifier else modifier.fillMaxWidth()
        .padding(WindowInsets.navigationBars.asPaddingValues())
        .padding(start = CapsuleSideMargin, end = CapsuleSideMargin, bottom = CapsuleGap)
    val capsule = if (vertical) Modifier.fillMaxSize()
        else Modifier.widthIn(max = CapsuleMaxWidth).fillMaxWidth().height(CapsuleHeight)

    Box(container.semantics { testTagsAsResourceId = true }, contentAlignment = Alignment.BottomCenter) {
        Box(
            capsule
                .graphicsLayer {
                    val p = heldLevel.value
                    val pull = overdrag.value
                    val absPull = abs(pull).coerceIn(0f, 0.45f)
                    val pullShift = sign(pull) * (absPull * 18.dp.toPx())
                    val alongScale = 1f + 0.015f * p + 0.045f * absPull
                    val crossScale = 1f + 0.020f * p - 0.030f * absPull
                    scaleX = if (vertical) crossScale else alongScale
                    scaleY = if (vertical) alongScale else crossScale
                    translationX = if (vertical) 0f else pullShift
                    translationY = if (vertical) pullShift else 0f
                }
                .onGloballyPositioned { capsuleOrigin = it.positionInRoot() }
                // Non-consuming long-press observer: holding >130ms lifts the crystal droplet immediately.
                .pointerInput(tabs.size, vertical) {
                    val count = tabs.size
                    fun posFor(offset: Offset): Float {
                        val extent = (if (vertical) size.height else size.width) / count.toFloat()
                        val along = if (vertical) offset.y else offset.x
                        return (along / extent - 0.5f).coerceIn(0f, count - 1f)
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                        val holdJob: Job = scope.launch {
                            delay(130L)
                            if (!dragging) {
                                val targetPos = posFor(down.position)
                                val from = settle.value
                                dragPos = targetPos
                                hovered = targetPos.roundToInt().coerceIn(0, count - 1)
                                longPressHeld = true
                                follow.snapTo(from)
                                follow.animateTo(targetPos, followSpring)
                                haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                            }
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                if (event.changes.none { it.pressed }) break
                            }
                        } finally {
                            holdJob.cancel()
                            if (longPressHeld && !dragging) {
                                val target = hovered.coerceIn(0, count - 1)
                                scope.launch {
                                    settle.snapTo(follow.value)
                                    longPressHeld = false
                                    settle.animateTo(
                                        targetValue = target.toFloat(),
                                        animationSpec = spring(dampingRatio = .56f, stiffness = 360f),
                                    )
                                }
                                if (target != currentSelectedIndex) selectTab(target)
                            } else {
                                longPressHeld = false
                            }
                        }
                    }
                }
                .pointerInput(tabs.size, vertical) {
                    val velocity = VelocityTracker()
                    val count = tabs.size
                    fun itemExtent() = (if (vertical) size.height else size.width) / count.toFloat()
                    fun finish() {
                        val speed = velocity.calculateVelocity()
                        val tabsPerSecond = (if (vertical) speed.y else speed.x) / itemExtent()
                        val projected = dragPos + (tabsPerSecond * .10f).coerceIn(-.55f, .55f)
                        val target = projected.roundToInt().coerceIn(0, count - 1)
                        scope.launch {
                            settle.snapTo(follow.value)
                            dragging = false
                            longPressHeld = false
                            hovered = target
                            settle.animateTo(
                                targetValue = target.toFloat(),
                                animationSpec = spring(dampingRatio = .54f, stiffness = 340f),
                                initialVelocity = tabsPerSecond.coerceIn(-12f, 12f),
                            )
                        }
                        if (target != currentSelectedIndex) selectTab(target)
                        haptics.performHapticFeedback(HapticFeedbackType.Confirm)
                    }
                    fun start(position: Offset) {
                        velocity.resetTracking()
                        val along = if (vertical) position.y else position.x
                        val alreadyHeld = longPressHeld
                        dragPos = (along / itemExtent() - .5f).coerceIn(0f, count - 1f)
                        hovered = dragPos.roundToInt()
                        val from = if (alreadyHeld) follow.value else settle.value
                        dragging = true
                        scope.launch { follow.snapTo(from); follow.animateTo(dragPos, followSpring) }
                        if (!alreadyHeld) {
                            haptics.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate)
                        }
                    }
                    fun drag(change: PointerInputChange, amount: Float) {
                        change.consume()
                        velocity.addPosition(change.uptimeMillis, change.position)
                        val raw = dragPos + amount / itemExtent()
                        val damped = when {
                            raw < 0f && amount < 0f -> dragPos + (amount / itemExtent()) * 0.36f
                            raw > count - 1f && amount > 0f -> dragPos + (amount / itemExtent()) * 0.36f
                            else -> raw
                        }
                        dragPos = damped.coerceIn(-.32f, count - 1 + .32f)
                        scope.launch { follow.animateTo(dragPos, followSpring) }
                        val now = dragPos.roundToInt().coerceIn(0, count - 1)
                        val clamped = dragPos.coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
                        if (now != hovered && abs(clamped - now) <= 0.36f) {
                            hovered = now
                            haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                        }
                    }
                    fun cancel() {
                        dragging = false
                        longPressHeld = false
                        hovered = currentSelectedIndex
                    }
                    if (vertical) detectVerticalDragGestures(::start, ::finish, ::cancel, ::drag)
                    else detectHorizontalDragGestures(::start, ::finish, ::cancel, ::drag)
                },
        ) {
            // Layer 1 (Bottom): Outer frosted liquid glass shell + clean resting selection platter.
            IosGlassShell(
                backdrop = backdrop,
                capsuleOrigin = { capsuleOrigin },
                tabCount = tabs.size,
                lensPosition = lensPosition,
                lensVelocity = lensVelocity,
                press = lensPress,
                isDark = isDark,
                baseColor = base,
                vertical = vertical,
                overVideo = overVideo,
            )

            // Layer 2 (Middle — UNDER tabs, OVER outer shell): Unclipped, single-pass crystal droplet lens.
            // Zero-cost at rest; when held/dragged, refracts the crisp unblurred page backdrop + outer capsule
            // rim hairline with clear water-drop magnification & chromatic dispersion.
            IosCrystalDropletLayer(
                backdrop = backdrop,
                capsuleOrigin = { capsuleOrigin },
                tabCount = tabs.size,
                lensPosition = lensPosition,
                lensVelocity = lensVelocity,
                press = lensPress,
                isDark = isDark,
                baseColor = base,
                vertical = vertical,
                overVideo = overVideo,
            )

            // Layer 3 (Top): Always razor-sharp tab icons & labels, with per-pixel active tint masked to the droplet.
            IosGlassTabRow(
                tabs = tabs,
                selectedIndex = selectedIndex,
                activeColor = activeColor,
                idleColor = idleColor,
                lensPosition = lensPosition,
                lensVelocity = lensVelocity,
                press = lensPress,
                onSelectIndex = selectTab,
                vertical = vertical,
            )
        }
    }
}

@Composable
private fun IosGlassShell(
    backdrop: GlassBackdrop,
    capsuleOrigin: () -> Offset,
    tabCount: Int,
    lensPosition: () -> Float,
    lensVelocity: () -> Float,
    press: () -> Float,
    isDark: Boolean,
    baseColor: Color,
    vertical: Boolean,
    overVideo: Boolean,
) {
    val glass = rememberGraphicsLayer()
    val effects = remember { GlassEffectCache() }
    val recordCache = remember(backdrop) { GlassRecordCache() }
    val brushes = remember { IosGlassBrushCache() }
    val lens = remember { LensScratch() }

    Spacer(
        Modifier
            .fillMaxSize()
            .shadow(
                elevation = if (isDark) 18.dp else 14.dp,
                shape = CapsuleShape,
                clip = true,
                ambientColor = Color.Black.copy(alpha = if (isDark) .44f else .09f),
                spotColor = Color.Black.copy(alpha = if (isDark) .52f else .14f),
            )
            .drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                val radius = size.minDimension * 0.5f
                val p = press()
                lens.update(
                    barWidth = size.width,
                    barHeight = size.height,
                    tabCount = tabCount,
                    position = lensPosition(),
                    velocity = lensVelocity(),
                    press = p,
                    insetX = 4.dp.toPx(),
                    insetY = 4.dp.toPx(),
                    crossGrowth = 3.dp.toPx(),
                    vertical = vertical,
                )

                // 1. Outer glass substrate
                if (overVideo) {
                    drawRect(brushes.overVideoFill(size.height, isDark))
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    val version = backdrop.version
                    val offset = capsuleOrigin() - backdrop.origin
                    val scale = glassBackdropScale(density)
                    val blurPx = GlassBlurDp.toPx()
                    val pad = ceil(blurPx * 2.2f + 2.dp.toPx())
                    val baseArgb = baseColor.toArgb()

                    if (recordCache.needsRecord(version, size.width, size.height, offset.x, offset.y, baseArgb, scale)) {
                        val recW = ceil((size.width + pad * 2f) * scale).toInt().coerceAtLeast(1)
                        val recH = ceil((size.height + pad * 2f) * scale).toInt().coerceAtLeast(1)
                        glass.record(IntSize(recW, recH)) {
                            drawRect(baseColor)
                            scale(scaleX = scale, scaleY = scale, pivot = Offset.Zero) {
                                translate(pad - offset.x, pad - offset.y) { drawLayer(backdrop.layer) }
                            }
                        }
                        recordCache.markRecorded(version, size.width, size.height, offset.x, offset.y, baseArgb, scale)
                    }

                    glass.renderEffect = effects.getShell(
                        width = size.width * scale,
                        height = size.height * scale,
                        pad = pad * scale,
                        radius = radius * scale,
                        blur = blurPx * scale,
                        bevel = GlassBevelDp.toPx() * scale,
                        refraction = GlassRefractionDp.toPx() * scale,
                        isDark = isDark,
                    )
                    drawRect(baseColor)
                    scale(scaleX = 1f / scale, scaleY = 1f / scale, pivot = Offset.Zero) {
                        translate(-pad * scale, -pad * scale) { drawLayer(glass) }
                    }
                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                        drawRect(brushes.api31Tint(size.height, isDark))
                    }
                } else {
                    drawRect(brushes.legacyFill(size.height, isDark))
                }

                // 2. Clean resting selection platter (dissolves cleanly as the crystal droplet lifts).
                val restAlpha = (1f - 1.35f * lens.liquid).coerceIn(0f, 1f)
                if (restAlpha > 0.01f) {
                    val lensRadius = minOf(lens.width, lens.height) * 0.5f
                    val pillSize = Size(lens.width, lens.height)
                    val pillCorner = CornerRadius(lensRadius)
                    translate(lens.left, lens.top) {
                        val fill = if (isDark) Color.White.copy(alpha = 0.145f * restAlpha)
                        else Color.Black.copy(alpha = 0.066f * restAlpha)
                        drawRoundRect(color = fill, size = pillSize, cornerRadius = pillCorner)

                        val hairline = 0.55.dp.toPx()
                        drawRoundRect(
                            brush = brushes.restingPlatterSheen(lens.height, isDark),
                            topLeft = Offset(hairline * 0.5f, hairline * 0.5f),
                            size = Size(lens.width - hairline, lens.height - hairline),
                            cornerRadius = CornerRadius((lensRadius - hairline * 0.5f).coerceAtLeast(0f)),
                            alpha = restAlpha,
                            style = Stroke(hairline),
                        )
                    }
                }

                // 3. Razor-thin diagonal specular hairline around the outer capsule.
                val rim = 0.80.dp.toPx()
                drawRoundRect(
                    brush = brushes.capsuleRim(size.width, size.height, isDark),
                    topLeft = Offset(rim * 0.5f, rim * 0.5f),
                    size = Size(size.width - rim, size.height - rim),
                    cornerRadius = CornerRadius(radius - rim * 0.5f),
                    style = Stroke(rim),
                )
                if (!isDark) {
                    val edge = 0.5.dp.toPx()
                    drawRoundRect(
                        color = Color.Black.copy(alpha = 0.06f),
                        topLeft = Offset(edge * 0.5f, edge * 0.5f),
                        size = Size(size.width - edge, size.height - edge),
                        cornerRadius = CornerRadius(radius - edge * 0.5f),
                        style = Stroke(edge),
                    )
                }
            },
    )
}

/**
 * Unclipped crystal liquid droplet positioned strictly UNDER the tabs and OVER the outer frosted shell.
 * Samples the crisp unblurred page backdrop directly (no double blur, no extra shell GraphicsLayer) plus a
 * vector outer-capsule hairline so dragging turns the active indicator into a crystal-clear, refractive
 * water-drop lens that swells ~4.5dp beyond the capsule edge and visibly bends the capsule rim along its bevel.
 */
@Composable
private fun IosCrystalDropletLayer(
    backdrop: GlassBackdrop,
    capsuleOrigin: () -> Offset,
    tabCount: Int,
    lensPosition: () -> Float,
    lensVelocity: () -> Float,
    press: () -> Float,
    isDark: Boolean,
    baseColor: Color,
    vertical: Boolean,
    overVideo: Boolean,
) {
    val dropletLayer = rememberGraphicsLayer()
    val dropletEffects = remember { DropletEffectCache() }
    val brushes = remember { IosGlassBrushCache() }
    val bounds = remember { DropletBounds() }

    Spacer(
        Modifier
            .fillMaxSize()
            .drawBehind {
                if (size.width <= 0f || size.height <= 0f) return@drawBehind
                bounds.update(
                    barWidth = size.width,
                    barHeight = size.height,
                    tabCount = tabCount,
                    position = lensPosition(),
                    velocity = lensVelocity(),
                    press = press(),
                    density = density,
                    vertical = vertical,
                )
                val liquid = bounds.liquid
                if (liquid <= 0.01f) return@drawBehind

                val lLeft = bounds.left
                val lTop = bounds.top
                val lWidth = bounds.width
                val lHeight = bounds.height
                val lRadius = bounds.radius

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    // Mild downsampling (~0.70–0.85x) keeps refraction crisp while cutting GPU fragment cost ~40%.
                    val recScale = (glassBackdropScale(density) * 1.35f).coerceIn(0.68f, 0.85f)
                    val margin = ceil(14.dp.toPx())
                    val recW = ceil((lWidth + margin * 2f) * recScale).toInt().coerceAtLeast(1)
                    val recH = ceil((lHeight + margin * 2f) * recScale).toInt().coerceAtLeast(1)
                    val offset = capsuleOrigin() - backdrop.origin
                    val barSize = size
                    val capsuleRadius = barSize.minDimension * 0.5f
                    val capsuleStroke = 1.05.dp.toPx()
                    if (!overVideo) backdrop.version

                    // Record crisp UNBLURRED page content + thin outer-capsule rim hairline (zero double-blur,
                    // zero tab icons/labels) so the droplet refracts like real clear liquid glass.
                    dropletLayer.record(IntSize(recW, recH)) {
                        if (!overVideo) drawRect(baseColor)
                        scale(scaleX = recScale, scaleY = recScale, pivot = Offset.Zero) {
                            if (!overVideo) {
                                translate(margin - lLeft - offset.x, margin - lTop - offset.y) {
                                    drawLayer(backdrop.layer)
                                }
                            }
                            // Faint outer-capsule substrate & crisp rim hairline so the capsule edge visibly bends
                            // inside the droplet's curved bevel as it swells over the bar boundary.
                            translate(margin - lLeft, margin - lTop) {
                                val veil = if (overVideo) {
                                    if (isDark) Color(0x52151820) else Color(0x66FFFFFF)
                                } else {
                                    if (isDark) Color(0x28101218) else Color(0x24FFFFFF)
                                }
                                drawRoundRect(
                                    color = veil,
                                    size = barSize,
                                    cornerRadius = CornerRadius(capsuleRadius),
                                )
                                drawRoundRect(
                                    brush = brushes.capsuleRim(barSize.width, barSize.height, isDark),
                                    topLeft = Offset(capsuleStroke * 0.5f, capsuleStroke * 0.5f),
                                    size = Size(barSize.width - capsuleStroke, barSize.height - capsuleStroke),
                                    cornerRadius = CornerRadius((capsuleRadius - capsuleStroke * 0.5f).coerceAtLeast(0f)),
                                    style = Stroke(capsuleStroke),
                                )
                            }
                        }
                    }

                    dropletLayer.renderEffect = dropletEffects.get(
                        originX = margin * recScale,
                        originY = margin * recScale,
                        width = lWidth * recScale,
                        height = lHeight * recScale,
                        radius = lRadius * recScale,
                        rimWidth = minOf(lRadius * 0.50f, 13.5.dp.toPx()) * recScale,
                        refraction = 16.5.dp.toPx() * recScale,
                        hairlinePx = 1.05.dp.toPx() * recScale,
                        amount = liquid,
                        isDark = isDark,
                        overVideo = overVideo,
                    )

                    translate(lLeft - margin, lTop - margin) {
                        scale(scaleX = 1f / recScale, scaleY = 1f / recScale, pivot = Offset.Zero) {
                            drawLayer(dropletLayer)
                        }
                    }
                } else {
                    val stroke = 0.95.dp.toPx()
                    translate(lLeft, lTop) {
                        drawRoundRect(
                            color = Color.White.copy(alpha = (if (isDark) 0.10f else 0.16f) * liquid),
                            size = Size(lWidth, lHeight),
                            cornerRadius = CornerRadius(lRadius),
                        )
                        drawRoundRect(
                            brush = brushes.bubbleRim(lWidth, lHeight, isDark),
                            topLeft = Offset(stroke * 0.5f, stroke * 0.5f),
                            size = Size(lWidth - stroke, lHeight - stroke),
                            cornerRadius = CornerRadius((lRadius - stroke * 0.5f).coerceAtLeast(0f)),
                            alpha = liquid,
                            style = Stroke(stroke),
                        )
                    }
                }
            },
    )
}

@Composable
private fun IosGlassTabRow(
    tabs: List<AppNavTab>,
    selectedIndex: Int,
    activeColor: Color,
    idleColor: Color,
    lensPosition: () -> Float,
    lensVelocity: () -> Float,
    press: () -> Float,
    onSelectIndex: (Int) -> Unit,
    vertical: Boolean,
) {
    val pops = remember(tabs.size) { List(tabs.size) { Animatable(1f) } }
    LaunchedEffect(selectedIndex, tabs.size) {
        val anim = pops.getOrNull(selectedIndex) ?: return@LaunchedEffect
        anim.snapTo(.90f)
        anim.animateTo(1f, spring(dampingRatio = .48f, stiffness = 460f))
    }

    val idleBounds = remember { DropletBounds() }
    val idleClipPath = remember { Path() }
    val activeBounds = remember { DropletBounds() }
    val activeClipPath = remember { Path() }

    Box(Modifier.fillMaxSize()) {
        // Pass 1 (Outside the droplet / resting platter): owns semantics, tags & tap hit targets; clipped OUT of the lens.
        IosGlassTabPass(
            tabs = tabs,
            selectedIndex = selectedIndex,
            pops = pops,
            tintColor = idleColor,
            useFilledIcon = false,
            interactive = true,
            lensPosition = lensPosition,
            press = press,
            onSelectIndex = onSelectIndex,
            vertical = vertical,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    idleBounds.update(
                        barWidth = size.width,
                        barHeight = size.height,
                        tabCount = tabs.size,
                        position = lensPosition(),
                        velocity = lensVelocity(),
                        press = press(),
                        density = density,
                        vertical = vertical,
                    )
                    idleBounds.writeTo(idleClipPath)
                    clipPath(idleClipPath, clipOp = ClipOp.Difference) {
                        this@drawWithContent.drawContent()
                    }
                },
        )

        // Pass 2 (Inside the droplet / resting platter): pure visual active tint masked pixel-for-pixel to the lens.
        IosGlassTabPass(
            tabs = tabs,
            selectedIndex = selectedIndex,
            pops = pops,
            tintColor = activeColor,
            useFilledIcon = true,
            interactive = false,
            lensPosition = lensPosition,
            press = press,
            onSelectIndex = onSelectIndex,
            vertical = vertical,
            modifier = Modifier
                .fillMaxSize()
                .clearAndSetSemantics {}
                .drawWithContent {
                    activeBounds.update(
                        barWidth = size.width,
                        barHeight = size.height,
                        tabCount = tabs.size,
                        position = lensPosition(),
                        velocity = lensVelocity(),
                        press = press(),
                        density = density,
                        vertical = vertical,
                    )
                    activeBounds.writeTo(activeClipPath)
                    clipPath(activeClipPath, clipOp = ClipOp.Intersect) {
                        this@drawWithContent.drawContent()
                    }
                },
        )
    }
}

@Composable
private fun IosGlassTabPass(
    tabs: List<AppNavTab>,
    selectedIndex: Int,
    pops: List<Animatable<Float, *>>,
    tintColor: Color,
    useFilledIcon: Boolean,
    interactive: Boolean,
    lensPosition: () -> Float,
    press: () -> Float,
    onSelectIndex: (Int) -> Unit,
    vertical: Boolean,
    modifier: Modifier = Modifier,
) {
    val tabCount = tabs.size
    val items: @Composable (Modifier) -> Unit = { itemModifier ->
        tabs.forEachIndexed { index, item ->
            val isSelected = index == selectedIndex
            val pop = pops[index]
            val slotModifier = if (interactive) {
                itemModifier
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                    ) { onSelectIndex(index) }
                    .testTag("nav_${item.tab.name.lowercase(Locale.ROOT)}")
            } else {
                itemModifier
            }
            Column(
                slotModifier,
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                // Identical transform across both passes so clipped outside/inside pixels align with zero seam.
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                    modifier = Modifier.graphicsLayer {
                        val p = press()
                        val clampedPos = lensPosition().coerceIn(0f, (tabCount - 1).coerceAtLeast(0).toFloat())
                        val delta = index - clampedPos
                        val near = (1f - abs(delta) / 0.55f).coerceIn(0f, 1f)
                        val smoothNear = near * near * (3f - 2f * near)
                        val s = pop.value * (1f + 0.10f * smoothNear * p)
                        scaleX = s
                        scaleY = s
                        val parallax = -1.6.dp.toPx() * delta * smoothNear * p
                        translationX = if (vertical) 0f else parallax
                        translationY = if (vertical) parallax else -1.0.dp.toPx() * smoothNear * p
                    },
                ) {
                    Icon(
                        imageVector = if (useFilledIcon) item.selectedIcon else item.icon,
                        contentDescription = null,
                        tint = tintColor,
                        modifier = Modifier.size(21.dp),
                    )
                    Text(
                        text = item.label,
                        color = tintColor,
                        fontSize = 10.sp,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
    if (vertical) {
        Column(if (interactive) modifier.selectableGroup() else modifier) {
            items(Modifier.weight(1f).fillMaxWidth())
        }
    } else {
        Row(if (interactive) modifier.selectableGroup() else modifier, verticalAlignment = Alignment.CenterVertically) {
            items(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

/** Tracks whether the offscreen backdrop layer needs re-recording (skipped during static-page lens motion). */
private class GlassRecordCache {
    private var version = Int.MIN_VALUE
    private var width = Float.NaN
    private var height = Float.NaN
    private var offsetX = Float.NaN
    private var offsetY = Float.NaN
    private var baseArgb = 0
    private var scale = Float.NaN

    fun needsRecord(
        version: Int,
        width: Float,
        height: Float,
        offsetX: Float,
        offsetY: Float,
        baseArgb: Int,
        scale: Float,
    ): Boolean = this.version != version ||
        this.width != width ||
        this.height != height ||
        this.offsetX != offsetX ||
        this.offsetY != offsetY ||
        this.baseArgb != baseArgb ||
        this.scale != scale

    fun markRecorded(
        version: Int,
        width: Float,
        height: Float,
        offsetX: Float,
        offsetY: Float,
        baseArgb: Int,
        scale: Float,
    ) {
        this.version = version
        this.width = width
        this.height = height
        this.offsetX = offsetX
        this.offsetY = offsetY
        this.baseArgb = baseArgb
        this.scale = scale
    }
}

/** Caches gradient brushes by dimension & theme so scrolling and steady drags allocate zero objects. */
private class IosGlassBrushCache {
    private var rimW = Float.NaN; private var rimH = Float.NaN; private var rimDark = -1
    private var rimBrush: Brush? = null

    private var videoH = Float.NaN; private var videoDark = -1
    private var videoBrush: Brush? = null

    private var api31H = Float.NaN; private var api31Dark = -1
    private var api31Brush: Brush? = null

    private var legacyH = Float.NaN; private var legacyDark = -1
    private var legacyBrush: Brush? = null

    private var platterH = Float.NaN; private var platterDark = -1
    private var platterBrush: Brush? = null

    private var bubbleW = Float.NaN; private var bubbleH = Float.NaN; private var bubbleDark = -1
    private var bubbleRimBrush: Brush? = null

    fun capsuleRim(width: Float, height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (rimBrush == null || rimW != width || rimH != height || rimDark != d) {
            rimW = width; rimH = height; rimDark = d
            rimBrush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = if (isDark) 0.42f else 0.92f),
                0.20f to Color.White.copy(alpha = if (isDark) 0.12f else 0.30f),
                0.50f to Color.White.copy(alpha = if (isDark) 0.03f else 0.05f),
                0.82f to Color.White.copy(alpha = if (isDark) 0.10f else 0.28f),
                1.00f to Color.White.copy(alpha = if (isDark) 0.28f else 0.72f),
                start = Offset.Zero,
                end = Offset(width * 0.32f, height * 2.1f),
            )
        }
        return rimBrush!!
    }

    fun overVideoFill(height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (videoBrush == null || videoH != height || videoDark != d) {
            videoH = height; videoDark = d
            videoBrush = if (isDark) {
                Brush.verticalGradient(
                    0.0f to Color(0x8A20222A),
                    0.45f to Color(0x9616181E),
                    1.0f to Color(0xA0121419),
                    startY = 0f, endY = height,
                )
            } else {
                Brush.verticalGradient(
                    0.0f to Color(0xB8FFFFFF),
                    1.0f to Color(0xA6F4F5F8),
                    startY = 0f, endY = height,
                )
            }
        }
        return videoBrush!!
    }

    fun api31Tint(height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (api31Brush == null || api31H != height || api31Dark != d) {
            api31H = height; api31Dark = d
            api31Brush = if (isDark) {
                Brush.verticalGradient(
                    0f to Color(0xFF1F2128).copy(alpha = 0.56f),
                    1f to Color(0xFF13151A).copy(alpha = 0.62f),
                    startY = 0f, endY = height,
                )
            } else {
                Brush.verticalGradient(
                    0f to Color.White.copy(alpha = 0.58f),
                    1f to Color(0xFFF6F7FA).copy(alpha = 0.46f),
                    startY = 0f, endY = height,
                )
            }
        }
        return api31Brush!!
    }

    fun legacyFill(height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (legacyBrush == null || legacyH != height || legacyDark != d) {
            legacyH = height; legacyDark = d
            legacyBrush = if (isDark) {
                Brush.verticalGradient(
                    0f to Color(0xE621232A),
                    1f to Color(0xEB15171C),
                    startY = 0f, endY = height,
                )
            } else {
                Brush.verticalGradient(
                    0f to Color(0xF0FFFFFF),
                    1f to Color(0xE8F5F6FA),
                    startY = 0f, endY = height,
                )
            }
        }
        return legacyBrush!!
    }

    fun restingPlatterSheen(height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (platterBrush == null || platterH != height || platterDark != d) {
            platterH = height; platterDark = d
            platterBrush = Brush.verticalGradient(
                0.0f to Color.White.copy(alpha = if (isDark) 0.14f else 0.48f),
                0.45f to Color.Transparent,
                1.0f to Color.White.copy(alpha = if (isDark) 0.04f else 0.12f),
                startY = 0f, endY = height,
            )
        }
        return platterBrush!!
    }

    fun bubbleRim(width: Float, height: Float, isDark: Boolean): Brush {
        val d = if (isDark) 1 else 0
        if (bubbleRimBrush == null || bubbleW != width || bubbleH != height || bubbleDark != d) {
            bubbleW = width; bubbleH = height; bubbleDark = d
            bubbleRimBrush = Brush.linearGradient(
                0.00f to Color.White.copy(alpha = if (isDark) 0.72f else 0.96f),
                0.28f to Color.White.copy(alpha = if (isDark) 0.16f else 0.24f),
                0.68f to Color.White.copy(alpha = if (isDark) 0.08f else 0.12f),
                1.00f to Color.White.copy(alpha = if (isDark) 0.44f else 0.74f),
                start = Offset.Zero,
                end = Offset(width * 0.52f, height * 1.35f),
            )
        }
        return bubbleRimBrush!!
    }
}

/** Caches the outer glass shell blur + AGSL RenderEffect (reused verbatim across scroll frames). */
private class GlassEffectCache {
    private var cachedBlur = Float.NaN
    private var blurEffect: PlatformRenderEffect? = null
    private var api31Effect: androidx.compose.ui.graphics.RenderEffect? = null

    private var shader: RuntimeShader? = null
    private var cachedW = Float.NaN
    private var cachedH = Float.NaN
    private var cachedPad = Float.NaN
    private var cachedRadius = Float.NaN
    private var cachedBevel = Float.NaN
    private var cachedRefraction = Float.NaN
    private var cachedDark = -1
    private var shellEffect: androidx.compose.ui.graphics.RenderEffect? = null

    @RequiresApi(Build.VERSION_CODES.S)
    fun getShell(
        width: Float,
        height: Float,
        pad: Float,
        radius: Float,
        blur: Float,
        bevel: Float,
        refraction: Float,
        isDark: Boolean,
    ): androidx.compose.ui.graphics.RenderEffect {
        if (blurEffect == null || cachedBlur != blur) {
            cachedBlur = blur
            blurEffect = PlatformRenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
            api31Effect = null
            shellEffect = null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            if (api31Effect == null) {
                val vibrancy = ColorMatrix().apply { setSaturation(1.30f) }
                api31Effect = PlatformRenderEffect.createChainEffect(
                    PlatformRenderEffect.createColorFilterEffect(ColorMatrixColorFilter(vibrancy)),
                    blurEffect!!,
                ).asComposeRenderEffect()
            }
            return api31Effect!!
        }
        return getShellApi33(width, height, pad, radius, bevel, refraction, isDark)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getShellApi33(
        width: Float,
        height: Float,
        pad: Float,
        radius: Float,
        bevel: Float,
        refraction: Float,
        isDark: Boolean,
    ): androidx.compose.ui.graphics.RenderEffect {
        val s = shader ?: RuntimeShader(IOS_SHELL_AGSL).also { shader = it }
        val darkInt = if (isDark) 1 else 0
        if (shellEffect == null || cachedW != width || cachedH != height || cachedPad != pad ||
            cachedRadius != radius || cachedBevel != bevel || cachedRefraction != refraction || cachedDark != darkInt
        ) {
            cachedW = width; cachedH = height; cachedPad = pad
            cachedRadius = radius; cachedBevel = bevel; cachedRefraction = refraction
            cachedDark = darkInt
            s.setFloatUniform("origin", pad, pad)
            s.setFloatUniform("size", width, height)
            s.setFloatUniform("radius", radius)
            s.setFloatUniform("bevel", bevel)
            s.setFloatUniform("refraction", refraction)
            s.setFloatUniform("dark", darkInt.toFloat())
            shellEffect = PlatformRenderEffect.createChainEffect(
                PlatformRenderEffect.createRuntimeShaderEffect(s, "content"),
                blurEffect!!,
            ).asComposeRenderEffect()
        }
        return shellEffect!!
    }
}

/** Caches the middle-layer single-pass refractive crystal droplet RenderEffect. */
private class DropletEffectCache {
    private var shader: RuntimeShader? = null
    private var effect: androidx.compose.ui.graphics.RenderEffect? = null
    private var lastOx = Float.NaN
    private var lastOy = Float.NaN
    private var lastW = Float.NaN
    private var lastH = Float.NaN
    private var lastR = Float.NaN
    private var lastRim = Float.NaN
    private var lastRef = Float.NaN
    private var lastHairline = Float.NaN
    private var lastAmt = Float.NaN
    private var lastDark = -1
    private var lastOverVideo = -1

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun get(
        originX: Float,
        originY: Float,
        width: Float,
        height: Float,
        radius: Float,
        rimWidth: Float,
        refraction: Float,
        hairlinePx: Float,
        amount: Float,
        isDark: Boolean,
        overVideo: Boolean,
    ): androidx.compose.ui.graphics.RenderEffect {
        val s = shader ?: RuntimeShader(IOS_DROPLET_LENS_AGSL).also { shader = it }
        val d = if (isDark) 1 else 0
        val ov = if (overVideo) 1 else 0
        if (effect == null || lastOx != originX || lastOy != originY || lastW != width || lastH != height ||
            lastR != radius || lastRim != rimWidth || lastRef != refraction || lastHairline != hairlinePx ||
            lastAmt != amount || lastDark != d || lastOverVideo != ov
        ) {
            lastOx = originX; lastOy = originY; lastW = width; lastH = height
            lastR = radius; lastRim = rimWidth; lastRef = refraction; lastHairline = hairlinePx
            lastAmt = amount; lastDark = d; lastOverVideo = ov
            s.setFloatUniform("origin", originX, originY)
            s.setFloatUniform("size", width, height)
            s.setFloatUniform("radius", radius)
            s.setFloatUniform("rimWidth", rimWidth)
            s.setFloatUniform("refraction", refraction)
            s.setFloatUniform("hairlinePx", hairlinePx)
            s.setFloatUniform("amount", amount)
            s.setFloatUniform("dark", d.toFloat())
            s.setFloatUniform("overVideo", ov.toFloat())
            effect = PlatformRenderEffect.createRuntimeShaderEffect(s, "content").asComposeRenderEffect()
        }
        return effect!!
    }
}

/**
 * Layer 1 AGSL shader: outer iOS 26 crystal glass capsule.
 * Clean optical interior, narrow curved-bezel Snell refraction + subtle RGB dispersion, obsidian/ice adaptive
 * translucency, and tight high-order diagonal rim specular.
 */
private const val IOS_SHELL_AGSL = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float bevel;
uniform float refraction;
uniform float dark;

float3 sdRoundRectGrad(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + r;
    float2 qMax = max(q, 0.0);
    float len = length(qMax);
    float sd = len + min(max(q.x, q.y), 0.0) - r;
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 n = len > 0.0001
        ? s * (qMax / len)
        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));
    return float3(sd, n.x, n.y);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - origin - halfSize;

    float3 g = sdRoundRectGrad(p, halfSize, radius);
    float inside = -g.x;
    if (inside < -2.5) return content.eval(coord);

    float2 n = g.yz;
    float d = max(inside, 0.0);

    float2 bodyMag = size.x >= size.y ? float2(0.008, 0.028) : float2(0.028, 0.008);
    float2 shift = -p * bodyMag;
    float rimU = clamp(1.0 - d / max(bevel, 1.0), 0.0, 1.0);
    float rimSlope = rimU * rimU * sqrt(rimU);
    if (rimU > 0.0) {
        shift += -n * rimSlope * refraction;
    }

    float3 col;
    if (rimSlope > 0.12) {
        float disp = 0.085 * clamp(rimSlope, 0.0, 1.0);
        float3 baseCol = float3(content.eval(coord + shift).rgb);
        float rCh = float(content.eval(coord + shift * (1.0 + disp)).r);
        float bCh = float(content.eval(coord + shift * (1.0 - disp)).b);
        col = float3(rCh, baseCol.g, bCh);
    } else {
        col = float3(content.eval(coord + shift).rgb);
    }

    float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
    float sat = dark > 0.5 ? 1.24 : 1.36;
    col = clamp(mix(float3(luma), col, sat), 0.0, 1.0);

    float topFactor = clamp(0.5 - p.y / max(size.y, 1.0), 0.0, 1.0);
    float topSheen = topFactor * topFactor * topFactor;
    if (dark > 0.5) {
        float tintAlpha = mix(0.42, 0.56, luma);
        col = mix(col, float3(0.095, 0.100, 0.116), tintAlpha);
        col += float3(0.028 * topSheen);
    } else {
        float tintAlpha = mix(0.54, 0.34, luma);
        col = mix(col, float3(0.988, 0.990, 0.996), tintAlpha);
        col += float3(0.035 * topSheen);
    }

    float rimTight = rimU * rimU * rimU;
    rimTight = rimTight * rimTight;
    float2 lightDir = float2(-0.55, -0.83);
    float s1 = max(dot(n, lightDir), 0.0);
    float s2 = max(dot(n, -lightDir), 0.0);
    float edgeGlow = rimTight * (s1 * s1 * 0.74 + s2 * s2 * 0.32 + 0.05);
    col += float3(edgeGlow * (dark > 0.5 ? 0.22 : 0.30));

    return half4(clamp(col, 0.0, 1.0), 1.0);
}
"""

/**
 * Layer 2 AGSL shader: crystal-clear iOS 26 liquid droplet beneath the tab icons.
 * Produces authentic water-drop clarity (minimal 1.8dp softening vs 6.5dp outer frosted shell), gentle optical
 * magnification, curved-bezel bending of the outer capsule rim and background posters, subtle prismatic RGB
 * dispersion at the rim, and a sharp diagonal Fresnel specular edge with soft contact shadow.
 */
private const val IOS_DROPLET_LENS_AGSL = """
uniform shader content;
uniform float2 origin;
uniform float2 size;
uniform float radius;
uniform float rimWidth;
uniform float refraction;
uniform float hairlinePx;
uniform float amount;
uniform float dark;
uniform float overVideo;

float3 sdRoundRectGrad(float2 p, float2 halfSize, float r) {
    float2 q = abs(p) - halfSize + r;
    float2 qMax = max(q, 0.0);
    float len = length(qMax);
    float sd = len + min(max(q.x, q.y), 0.0) - r;
    float2 s = float2(p.x >= 0.0 ? 1.0 : -1.0, p.y >= 0.0 ? 1.0 : -1.0);
    float2 n = len > 0.0001
        ? s * (qMax / len)
        : (q.x > q.y ? float2(s.x, 0.0) : float2(0.0, s.y));
    return float3(sd, n.x, n.y);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - origin - halfSize;

    float3 g = sdRoundRectGrad(p, halfSize, radius);
    float sd = g.x;

    float3 gs = sdRoundRectGrad(p - float2(0.0, hairlinePx * 2.0), halfSize, radius);
    float shadowSpan = max(rimWidth * 0.85, 8.0);
    float shadowT = clamp(1.0 - max(gs.x, 0.0) / shadowSpan, 0.0, 1.0);
    float shadowAlpha = shadowT * shadowT * shadowT * amount * (dark > 0.5 ? 0.36 : 0.12);
    if (sd > 1.0) {
        return half4(0.0, 0.0, 0.0, shadowAlpha);
    }

    float2 n = g.yz;
    float d = max(-sd, 0.0);
    float u = clamp(1.0 - d / max(rimWidth, 1.0), 0.0, 1.0);

    // Smooth crystal dome refraction: gentle center magnification + steep cubic bending along the outer rim.
    float rimCurve = u * u * u;
    float2 magShift = -p * (0.085 * amount);
    float2 bendShift = -n * (rimCurve * refraction * amount);
    float2 shift = magShift + bendShift;

    float disp = 0.20 * rimCurve * amount;
    half4 baseSample = content.eval(coord + shift);
    float3 col;
    float srcAlpha = float(baseSample.a);
    if (disp > 0.008) {
        half4 rSample = content.eval(coord + shift * (1.0 + disp));
        half4 bSample = content.eval(coord + shift * (1.0 - disp));
        col = float3(float(rSample.r), float(baseSample.g), float(bSample.b));
        srcAlpha = max(srcAlpha, max(float(rSample.a), float(bSample.a)));
    } else {
        col = float3(baseSample.rgb);
    }

    float outAlpha = 1.0;
    if (overVideo > 0.5) {
        if (srcAlpha > 0.02) {
            float3 straight = col / srcAlpha;
            float3 glassBase = dark > 0.5 ? float3(0.09, 0.10, 0.12) : float3(0.95, 0.96, 0.98);
            col = mix(glassBase, straight, clamp(srcAlpha * 1.35, 0.0, 1.0));
            outAlpha = mix(0.20, 0.72, clamp(srcAlpha * 1.4, 0.0, 1.0));
        } else {
            col = dark > 0.5 ? float3(0.14, 0.15, 0.18) : float3(0.96, 0.97, 0.99);
            outAlpha = 0.18;
        }
    }

    // Crystal-clear water-drop optics: vibrant magnified interior with minimal tint (never milky or opaque gray).
    float luma = dot(col, float3(0.2126, 0.7152, 0.0722));
    col = clamp(mix(float3(luma), col, 1.22), 0.0, 1.0);
    if (dark > 0.5) {
        col = mix(col, float3(0.09, 0.095, 0.112), 0.08 * amount);
        col += float3(0.018) * amount;
    } else {
        col = mix(col, float3(0.99, 0.99, 1.0), 0.10 * amount);
        col += float3(0.022) * amount;
    }

    // Sharp diagonal Fresnel crystal edge + subtle inner caustic bounce + bottom thickness shadow.
    float rimTight = u * u * u;
    rimTight = rimTight * rimTight;
    float innerCaustic = rimCurve * (1.0 - u) * 3.2;
    float hairline = smoothstep(hairlinePx, 0.0, d);
    float2 lightDir = float2(-0.50, -0.86);
    float s1 = max(dot(n, lightDir), 0.0);
    float s2 = max(dot(n, -lightDir), 0.0);
    float directional = s1 * s1 * 0.90 + s2 * s2 * 0.48 + 0.12;
    float rimLight = (rimTight * 0.28 + hairline * 0.58 + innerCaustic * 0.09) * directional * amount;
    col += float3(rimLight * (dark > 0.5 ? 0.98 : 1.0));
    col -= float3(rimTight * max(n.y, 0.0) * (dark > 0.5 ? 0.11 : 0.07) * amount);

    float bodyAlpha = smoothstep(0.85, -0.85, sd) * outAlpha * smoothstep(0.0, 0.18, amount);
    float3 bodyPremul = clamp(col, 0.0, 1.0) * bodyAlpha;
    float finalAlpha = bodyAlpha + shadowAlpha * (1.0 - bodyAlpha);
    return half4(bodyPremul, finalAlpha);
}
"""
