// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.os.SystemClock
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterExitState
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.round
import androidx.core.view.allViews
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
internal fun PlaybackSpeedPopup(
    visible: Boolean, anchor: Rect, origin: Offset, landscape: Boolean,
    player: Player?, playing: Boolean, style: PlaybackSpeedStyle, speed: Float,
    onSelect: (Float) -> Unit, onPreview: (Float?) -> Unit, onDismiss: () -> Unit,
) {
    AnimatedVisibility(visible, enter = EnterTransition.None, exit = ExitTransition.None) {
        val sheet = style == PlaybackSpeedStyle.RULER
        val side = style == PlaybackSpeedStyle.SIDE
        val reveal = transition.animateFloat(
            transitionSpec = {
                if (targetState == EnterExitState.Visible) tween(if (sheet) 270 else 230, easing = LinearOutSlowInEasing)
                else tween(155, easing = FastOutLinearInEasing)
            },
            label = "speed_popup",
        ) { if (it == EnterExitState.Visible) 1f else 0f }
        BackHandler(onBack = onDismiss)
        key(landscape, style) { SpeedBackdrop(player, playing, style, reveal) }
        Box(Modifier.fillMaxSize().testTag("player_speed_scrim")
            .pointerInput(onDismiss) { detectTapGestures { onDismiss() } })
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val safe = WindowInsets.displayCutout.union(WindowInsets.navigationBars)
            val aboveButton = maxHeight - with(LocalDensity.current) { (anchor.top - origin.y).toDp() } + 8.dp
            val centerSide = side && (landscape || maxHeight - aboveButton < 320.dp)
            val position = when {
                sheet -> Modifier.align(Alignment.BottomCenter)
                    .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top)).width(460.dp)
                centerSide -> Modifier.align(Alignment.CenterEnd).windowInsetsPadding(safe)
                    .padding(horizontal = 12.dp, vertical = 6.dp).width(164.dp)
                else -> Modifier.align(Alignment.BottomEnd)
                    .windowInsetsPadding(safe.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Top))
                    .padding(start = 12.dp, end = 12.dp, top = 8.dp,
                        bottom = aboveButton.coerceIn(8.dp, maxOf(8.dp, maxHeight - 222.dp)))
                    .width(if (side) 164.dp else if (landscape) 342.dp else 372.dp)
            }
            val shape = if (sheet) RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp) else RoundedCornerShape(25.dp)
            val colors = when (style) {
                PlaybackSpeedStyle.GLASS -> listOf(Color(0xD647332F), Color(0xDE1D181B), Color(0xEB28181A))
                PlaybackSpeedStyle.RULER -> listOf(Color(0xFFFFF8EF), Color(0xFFFFFDFB), Color(0xFFFAF6F1))
                PlaybackSpeedStyle.SIDE -> listOf(Color(0xEB292730), Color(0xEB161619))
            }
            Box(position.graphicsLayer {
                val progress = reveal.value
                if (sheet) {
                    translationY = size.height * (1f - progress)
                } else {
                    transformOrigin = TransformOrigin(if (side) .80f else .89f, 1f)
                    scaleX = .82f + .18f * progress
                    scaleY = scaleX
                    translationY = 13.dp.toPx() * (1f - progress)
                    alpha = (progress * 1.5f).coerceAtMost(1f)
                }
            }.clip(shape).background(Brush.linearGradient(colors))
                .then(if (sheet) Modifier.windowInsetsPadding(safe.only(WindowInsetsSides.Bottom))
                    else Modifier.border(1.dp, Color.White.copy(alpha = .12f), shape))
                .pointerInput(Unit) { detectTapGestures { } }
                .testTag("player_speed_list")) {
                key(style) {
                    val selection = rememberSpeedSelection(speed, onSelect, onPreview)
                    val content = Modifier.testTag("player_speed_${style.key}")
                    when (style) {
                        PlaybackSpeedStyle.GLASS -> GlassSpeedCard(selection, onDismiss, content.verticalScroll(rememberScrollState()))
                        PlaybackSpeedStyle.RULER -> RulerSpeedSheet(selection, onDismiss, content.verticalScroll(rememberScrollState()))
                        PlaybackSpeedStyle.SIDE -> SideSpeedCard(selection, onDismiss, content)
                    }
                }
            }
        }
    }
}

private class SpeedFrame(val image: ImageBitmap, val position: IntOffset, val size: IntSize)

/** The video is a separate SurfaceView, including when it is shared with the home feed. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun SpeedBackdrop(player: Player?, playing: Boolean, style: PlaybackSpeedStyle, reveal: State<Float>) {
    val root = LocalView.current.rootView
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var origin by remember { mutableStateOf(IntOffset.Zero) }
    var frame by remember(player) { mutableStateOf<SpeedFrame?>(null) }
    LaunchedEffect(root, lifecycle, player, playing) {
        if (player == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            val view = root.allViews.filterIsInstance<PlayerView>().firstOrNull { it.player === player }
                ?: return@repeatOnLifecycle
            val surface = view.videoSurfaceView as? SurfaceView ?: return@repeatOnLifecycle
            val location = IntArray(2)
            var failures = 0
            while (isActive && surface.isAttachedToWindow && view.player === player) {
                val start = SystemClock.uptimeMillis()
                surface.getLocationInWindow(location)
                val size = IntSize(surface.width, surface.height)
                val source = surface.holder.surface
                // One small copy in flight. On older Android versions the copy itself can block.
                val image = withContext(Dispatchers.Default) {
                    val bitmap = copyVideoFrame(source, size.width, size.height,
                        maxEdge = if (style == PlaybackSpeedStyle.RULER) 144 else 192)
                        ?: return@withContext null
                    val w = bitmap.width
                    val h = bitmap.height
                    val pixels = IntArray(w * h)
                    bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
                    blurSpeedFrame(pixels, w, h)
                    bitmap.setPixels(pixels, 0, w, 0, 0, w, h)
                    bitmap.asImageBitmap()
                }
                if (image != null) {
                    frame = SpeedFrame(image, IntOffset(location[0], location[1]), size)
                    if (!playing) break
                    failures = 0
                } else if (++failures >= 3) {
                    frame = null
                    break
                }
                delay((50L - (SystemClock.uptimeMillis() - start)).coerceAtLeast(1L))
            }
        }
    }
    // Fade in a late first frame, or keep only the dim layer if the surface cannot be read.
    val ready = animateFloatAsState(if (frame == null) 0f else 1f, tween(130), label = "speed_blur")
    Canvas(Modifier.fillMaxSize().onGloballyPositioned { origin = it.positionInWindow().round() }
        .graphicsLayer {
            alpha = reveal.value
            if (style == PlaybackSpeedStyle.SIDE) compositingStrategy = CompositingStrategy.Offscreen
        }) {
        frame?.let {
            drawRect(Color.Black, alpha = ready.value)
            drawImage(it.image, dstOffset = it.position - origin, dstSize = it.size, alpha = ready.value)
        }
        drawRect(Color.Black, alpha = .32f - .12f * ready.value)
        if (style == PlaybackSpeedStyle.SIDE) {
            // Leave the left of the picture visible when adjusting with one hand.
            drawRect(Brush.horizontalGradient(.12f to Color.Transparent, .72f to Color.Black), blendMode = BlendMode.DstIn)
        }
    }
}

// Separable Gaussian (sigma 2 px), normalized to 256 for integer RGB arithmetic.
private val gaussianWeights = intArrayOf(2, 7, 17, 31, 45, 52, 45, 31, 17, 7, 2)

internal fun blurSpeedFrame(pixels: IntArray, width: Int, height: Int) {
    fun pass(source: IntArray, target: IntArray, w: Int, h: Int) {
        for (y in 0 until h) for (x in 0 until w) {
            var r = 128
            var g = 128
            var b = 128
            for (i in gaussianWeights.indices) {
                val pixel = source[y * w + (x + i - gaussianWeights.size / 2).coerceIn(0, w - 1)]
                val weight = gaussianWeights[i]
                r += (pixel ushr 16 and 255) * weight
                g += (pixel ushr 8 and 255) * weight
                b += (pixel and 255) * weight
            }
            // Transpose for the next pass. Video frames are opaque.
            target[x * h + y] = (255 shl 24) or ((r shr 8) shl 16) or ((g shr 8) shl 8) or (b shr 8)
        }
    }
    val temporary = IntArray(pixels.size)
    pass(pixels, temporary, width, height)
    pass(temporary, pixels, height, width)
}
