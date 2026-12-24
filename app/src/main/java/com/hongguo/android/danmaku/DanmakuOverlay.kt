// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "Danmaku"

private data class DanmakuRenderPrefs(
    val opacity: Int,
    val font: Int,
    val speed: Int,
    val effect: Int,
    val density: Int,
    val mergeDuplicates: Boolean,
)

/**
 * Hosts one [DanmakuView] over the picture. The playback position is read straight from the
 * player inside the view's own VSync frame loop, so no Compose state ticks per frame; loading the
 * next windows happens on IO and never touches the UI thread.
 */
@Composable
internal fun DanmakuOverlay(
    seriesId: String,
    episodeId: String,
    durationMs: Long,
    player: ExoPlayer?,
    settings: DanmakuSettings,
    /** 用户设定的弹幕带高度（px）；视图本身会多留半行高度用于越界绘制。 */
    bandHeightPx: Float = 0f,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val loader = remember(seriesId, episodeId) {
        DanmakuLoader(DanmakuApi.repository, seriesId, episodeId, durationMs,
            onFailure = { Log.w(TAG, "window failed: ${it.javaClass.simpleName} ${it.message}") })
    }
    // Duration arrives with the first video format; the first window can only be requested after
    // that, so this also kicks off the load that the bind-time attempt had to skip.
    LaunchedEffect(loader, durationMs, player) {
        if (durationMs > 0) {
            loader.durationMs = durationMs
            val active = player
            if (active != null) {
                val start = active.currentPosition.coerceAtLeast(0)
                withContext(Dispatchers.IO) { runCatching { loader.loadUpTo(start) } }
                Log.d(TAG, "loaded up to ${start}ms, buffered=${loader.buffered}")
            }
        }
    }
    // Plain holders, not Compose state: re-binding and preference checks must not trigger recomposition.
    val boundPlayer = remember { arrayOfNulls<ExoPlayer>(1) }
    val boundLoader = remember { arrayOfNulls<DanmakuLoader>(1) }
    val boundBlocked = remember { arrayOfNulls<List<String>>(1) }
    val boundPrefs = remember { arrayOfNulls<DanmakuRenderPrefs>(1) }
    val renderPrefs = DanmakuRenderPrefs(
        opacity = settings.opacity,
        font = settings.font,
        speed = settings.speed,
        effect = settings.effect,
        density = settings.density,
        mergeDuplicates = settings.mergeDuplicates,
    )
    AndroidView(
        factory = { context ->
            DanmakuView(context).also {
                it.setBandHeight(bandHeightPx)
                boundPrefs[0] = renderPrefs
                it.applyPrefs(renderPrefs.opacity, renderPrefs.font, renderPrefs.speed,
                    renderPrefs.effect, renderPrefs.density, renderPrefs.mergeDuplicates)
                val words = settings.blockedWords
                boundBlocked[0] = words
                it.setBlockedFilter { text -> DanmakuPrefs.isBlocked(text, words) }
            }
        },
        update = { view ->
            view.setBandHeight(bandHeightPx)
            if (boundPrefs[0] != renderPrefs) {
                boundPrefs[0] = renderPrefs
                view.applyPrefs(renderPrefs.opacity, renderPrefs.font, renderPrefs.speed,
                    renderPrefs.effect, renderPrefs.density, renderPrefs.mergeDuplicates)
            }
            if (boundBlocked[0] != settings.blockedWords) {
                val words = settings.blockedWords
                boundBlocked[0] = words
                view.setBlockedFilter { text -> DanmakuPrefs.isBlocked(text, words) }
            }
            val active = player
            if (active == null) {
                if (boundPlayer[0] != null || boundLoader[0] != null) {
                    view.unbind()
                    boundPlayer[0] = null
                    boundLoader[0] = null
                }
            } else if (boundPlayer[0] !== active || boundLoader[0] !== loader) {
                boundPlayer[0] = active
                boundLoader[0] = loader
                view.bind(
                    loader = loader,
                    position = { active.currentPosition.coerceAtLeast(0) },
                    needMore = { position ->
                        scope.launch(Dispatchers.IO) { runCatching { loader.loadUpTo(position) } }
                    },
                    isPlaying = { active.isPlaying },
                    playbackSpeed = { active.playbackParameters.speed.coerceAtLeast(0.25f) },
                )
                val start = active.currentPosition.coerceAtLeast(0)
                scope.launch(Dispatchers.IO) {
                    runCatching { loader.loadUpTo(start) }
                    Log.d(TAG, "bind load at ${start}ms, buffered=${loader.buffered}")
                }
            }
        },
        onRelease = { view ->
            view.unbind()
            boundPlayer[0] = null
            boundLoader[0] = null
            boundPrefs[0] = null
        },
        modifier = modifier,
    )
}
