// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** Keep serving the selected episode when the phone locks, without enabling local background audio. */
@Composable
internal fun SyncCastNotification(model: HongguoViewModel) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val controller = model.cast
    DisposableEffect(model) {
        BackgroundPlaybackBridge.attach(object : BackgroundPlaybackBridge.Listener {
            override fun onTogglePlay() = controller.toggle()
            override fun onNextEpisode() { if (controller.active) model.nextEpisode() }
            override fun onPreviousEpisode() { if (controller.active) model.previousEpisode() }
            override fun onStopBackground() = controller.disconnect(resume = false)
        })
        onDispose {
            BackgroundPlaybackBridge.attach(null)
            BackgroundPlaybackService.stop()
        }
    }
    LaunchedEffect(model, lifecycle, context) {
        combine(model.state, controller.state, lifecycle.currentStateFlow, model.downloadManager.downloads) { player, cast, foreground, downloads ->
            val television = cast.device ?: return@combine null
            val detail = player.detail ?: return@combine null
            val episode = detail.episodes.getOrNull(player.episodePosition) ?: return@combine null
            if (!player.playerOpen) return@combine null
            fun playable(index: Int) = !player.offlinePlayback || downloads.any {
                it.series.id == detail.id && it.episode.id == detail.episodes[index].id && it.state == DownloadState.COMPLETED
            }
            CastNotification(detail.title, "第 ${episode.index} 集 · 投屏至 ${television.name}", detail.cover, cast.playing,
                (0 until player.episodePosition).any(::playable),
                (player.episodePosition + 1..detail.episodes.lastIndex).any(::playable),
                foreground.isAtLeast(Lifecycle.State.STARTED), cast.positionMs, cast.durationMs)
        }.distinctUntilChanged().collect { notice ->
            if (notice == null) BackgroundPlaybackService.stop()
            else BackgroundPlaybackService.sync(context, notice.title, notice.subtitle,
                notice.playing, notice.previous, notice.next, coverUrl = notice.coverUrl,
                positionMs = notice.positionMs, durationMs = notice.durationMs,
                playbackSpeed = 1f, canStart = notice.foreground)
        }
    }
}

private data class CastNotification(
    val title: String, val subtitle: String, val coverUrl: String, val playing: Boolean,
    val previous: Boolean, val next: Boolean, val foreground: Boolean,
    val positionMs: Long, val durationMs: Long,
)
