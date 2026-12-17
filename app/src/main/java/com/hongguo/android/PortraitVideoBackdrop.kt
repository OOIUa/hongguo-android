// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.graphics.Bitmap
import android.view.SurfaceView
import android.view.View
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.toIntSize
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/** Only the unused bands of a measured, width-fitted portrait picture may be painted. */
internal fun portraitBackdropBounds(page: IntSize, picture: IntSize): IntRect? {
    if (page.width <= 0 || picture.width != page.width || picture.height <= picture.width) return null
    val top = (page.height - picture.height) / 2
    if (top <= 0) return null
    return IntRect(0, top, page.width, top + picture.height)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun EpisodeVideoSurface(
    playback: VideoPlaybackUi, aspectMode: PlayerAspectMode, handoff: ImmersivePlaybackHandoff?,
    detailId: String, backdropRequestId: Long?,
) {
    val player = playback.player ?: return
    val view = if (handoff == null) {
        var local by remember { mutableStateOf<PlayerView?>(null) }
        VideoSurface(playback, Modifier.fillMaxSize(), keepContentOnReset = true, aspectMode = aspectMode,
            onView = { local = it })
        local
    } else handoff.renderedView(detailId, player)
    if (backdropRequestId == null || aspectMode != PlayerAspectMode.FIT || playback.videoWidth <= 0 ||
        playback.videoHeight <= playback.videoWidth || view == null) return
    val surface = view.videoSurfaceView as? SurfaceView ?: return
    key(player, surface, backdropRequestId) {
        PortraitVideoBackdrop(view, surface, playback, backdropRequestId)
    }
}

@Composable
private fun PortraitVideoBackdrop(view: PlayerView, surface: SurfaceView, playback: VideoPlaybackUi, requestId: Long) {
    var page by remember { mutableStateOf(IntSize.Zero) }
    var picture by remember { mutableStateOf(IntSize.Zero) }
    DisposableEffect(view, surface) {
        fun measure() {
            page = IntSize(view.width, view.height)
            picture = IntSize(surface.width, surface.height)
        }
        val listener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> measure() }
        view.addOnLayoutChangeListener(listener)
        surface.addOnLayoutChangeListener(listener)
        measure()
        onDispose {
            view.removeOnLayoutChangeListener(listener)
            surface.removeOnLayoutChangeListener(listener)
        }
    }
    val bounds = portraitBackdropBounds(page, picture) ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var previous by remember { mutableStateOf<ImageBitmap?>(null) }
    var current by remember { mutableStateOf<ImageBitmap?>(null) }
    val blend = remember { Animatable(1f) }
    val pausedAt = if (playback.isPlaying) null else playback.positionMs
    LaunchedEffect(lifecycle, bounds, pausedAt) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            if (pausedAt != null) delay(120) // Debounce scrubbing while paused.
            var failures = 0
            while (view.player === playback.player && playback.matchesRequest(requestId)) {
                val source = surface.holder.surface
                val sample = if (surface.isShown && source.isValid)
                    copyVideoFrame(source, surface.width, surface.height, maxEdge = 48) else null
                if (sample == null) {
                    if (++failures >= 3) break
                    delay(120)
                    continue
                }
                if (view.player !== playback.player || !playback.matchesRequest(requestId)) {
                    sample.recycle()
                    break
                }
                previous = current
                current = sample.softBackdrop()
                if (previous != null) {
                    blend.snapTo(0f)
                    blend.animateTo(1f, tween(280))
                    previous = null
                }
                if (pausedAt != null) break
                failures = 0
                delay(620)
            }
        }
    }
    Canvas(Modifier.fillMaxSize()) {
        val frame = current ?: return@Canvas
        if (size.toIntSize() != page || surface.width != picture.width || surface.height != picture.height) return@Canvas
        clipRect(top = bounds.top.toFloat(), bottom = bounds.bottom.toFloat(), clipOp = ClipOp.Difference) {
            previous?.let { drawImage(it, dstSize = page) }
            drawImage(frame, dstSize = page, alpha = blend.value)
            drawRect(Color.Black.copy(alpha = 0.55f))
        }
    }
}

/** Progressive filtered downsampling gives soft color fields even on pre-Android 12 devices. */
private fun Bitmap.softBackdrop(): ImageBitmap {
    var image = this
    while (image.height > 12) {
        val smaller = Bitmap.createScaledBitmap(image, (image.width / 2).coerceAtLeast(1), image.height / 2, true)
        image.recycle()
        image = smaller
    }
    return image.asImageBitmap()
}
