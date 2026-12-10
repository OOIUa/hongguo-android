package com.hongguo.android

import android.content.Context
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.hongguo.api.service.Stream
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/** Keep the selected track when the device's first advertised decoder fails to initialize. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createVideoPlayer(context: Context, loadControl: DefaultLoadControl): ExoPlayer {
    val app = context.applicationContext
    // Media3's default PCM output lets Sonic adjust playback speed while preserving pitch.
    val renderers = DefaultRenderersFactory(app).setEnableDecoderFallback(true)
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
        .build()
    return ExoPlayer.Builder(app, renderers)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, true)
        .setHandleAudioBecomingNoisy(true)
        .build()
}

/**
 * Soft peak limiter attached to the player's audio session on API 28+.
 * Prevents digital peak clipping ("微破损") on phone speakers without applying aggressive
 * compression that would pump dialogue volume up and down.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private class PlaybackAudioStabilizer {
    private var effect: DynamicsProcessing? = null
    private var boundSessionId: Int = C.AUDIO_SESSION_ID_UNSET

    fun attach(audioSessionId: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        if (audioSessionId == C.AUDIO_SESSION_ID_UNSET || audioSessionId == 0) return
        if (audioSessionId == boundSessionId && effect != null) return
        release()
        boundSessionId = audioSessionId
        effect = runCatching {
            val config = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                /* channelCount = */ 2,
                /* preEqInUse = */ false, 0,
                /* mbcInUse = */ false, 0,
                /* postEqInUse = */ false, 0,
                /* limiterInUse = */ true,
            ).build()
            DynamicsProcessing(0, audioSessionId, config).apply {
                val limiter = DynamicsProcessing.Limiter(
                    /* inUse = */ true,
                    /* enabled = */ true,
                    /* linkGroup = */ 0,
                    /* attackTime = */ 3f,
                    /* releaseTime = */ 60f,
                    /* ratio = */ 10f,
                    /* threshold = */ -1.5f,
                    /* postGain = */ 0f,
                )
                setLimiterAllChannelsTo(limiter)
                enabled = true
            }
        }.getOrNull()
    }

    fun release() {
        runCatching { effect?.release() }
        effect = null
        boundSessionId = C.AUDIO_SESSION_ID_UNSET
    }
}

internal data class VideoPlaybackUi(
    val player: ExoPlayer? = null,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val bufferedPositionMs: Long = 0,
    val playWhenReady: Boolean = true,
    /** Pauses for a gesture (a page swipe) without touching the user's play/pause intent, status or forced saves. */
    val holdForGesture: (Boolean) -> Unit = {},
    /** Displayed picture size (pixel aspect applied); 0 until the first video format is known. */
    val videoWidth: Int = 0,
    val videoHeight: Int = 0,
)

internal fun hasBufferForNextEpisode(bufferedAheadMs: Long, remainingMs: Long): Boolean =
    bufferedAheadMs >= 5_000 || (remainingMs > 0 && bufferedAheadMs >= remainingMs)

private class ActiveMediaSlot(
    val video: PreparedVideo,
    val handle: VideoSourceHandle,
    val pinnedPath: String?,
)

private class PlaybackSlots {
    var current: ActiveMediaSlot? = null
    var queued: ActiveMediaSlot? = null
    var currentDurationMs: Long = 0L
    var gestureHold: Boolean = false
    var boundInBackground: Boolean = false
    val frameArmed = AtomicBoolean(false)
    val frameTargetRequestId = AtomicLong(-1L)
}

private data class BackgroundMediaSelection(
    val video: PreparedVideo?,
    val queued: PreparedVideo?,
    val positionMs: Long,
    val playWhenReady: Boolean,
    val autoPlayNext: Boolean,
    val preparing: Boolean,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun acquireMediaSlot(context: android.content.Context, video: PreparedVideo): ActiveMediaSlot? {
    val session = video.session
    var pinnedPath: String? = null
    if (session != null) {
        if (!session.retain()) return null
    } else if (video.path.isNotBlank() && !video.path.startsWith("content://")) {
        Stream.pin(video.path)
        pinnedPath = video.path
    }
    return try {
        ActiveMediaSlot(video, videoSourceHandleFor(video, context), pinnedPath)
    } catch (error: Throwable) {
        if (session != null) releaseSessionAsync(session)
        if (pinnedPath != null) Stream.unpin(pinnedPath)
        throw error
    }
}

private fun releaseMediaSlot(slot: ActiveMediaSlot?) {
    if (slot == null) return
    runCatching { slot.handle.cancelActiveReads() }
    slot.video.session?.let { releaseSessionAsync(it) }
    slot.pinnedPath?.let { Stream.unpin(it) }
}

/** Snapshot of one player, shared by its listener and the progress loop. */
private fun videoSnapshot(active: ExoPlayer, playWhenReady: Boolean, holdForGesture: (Boolean) -> Unit): VideoPlaybackUi {
    val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val size = active.videoSize
    return VideoPlaybackUi(active, active.isPlaying, active.playbackState == Player.STATE_BUFFERING,
        active.playbackState == Player.STATE_ENDED, active.currentPosition.coerceAtLeast(0), duration,
        active.bufferedPosition.coerceAtLeast(0), playWhenReady, holdForGesture,
        (size.width * size.pixelWidthHeightRatio).toInt().coerceAtLeast(0), size.height.coerceAtLeast(0))
}

/**
 * One persistent player owner for the active drama. Sequential next episodes are appended to its playlist so
 * Media3 transitions gaplessly on the same decoder and surface without black frames or placeholder slides.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberVideoPlayback(
    video: PreparedVideo?,
    initialPositionMs: Long,
    model: HongguoViewModel,
    enabled: Boolean = true,
    playbackSpeed: Float = 1f,
    initialPlayWhenReady: Boolean = true,
    queuedNextVideo: PreparedVideo? = null,
    autoPlayNext: Boolean = true,
    keepAliveInBackground: Boolean = false,
): VideoPlaybackUi {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var ui by remember { mutableStateOf(VideoPlaybackUi(positionMs = initialPositionMs.coerceAtLeast(0))) }
    var savedRequestId by remember { mutableStateOf<Long?>(null) }
    var lastPosition by remember { mutableStateOf(initialPositionMs.coerceAtLeast(0)) }
    var handledSleepPauseToken by remember(model) { mutableIntStateOf(model.state.value.sleepTimerPauseToken) }
    var wantedPlaying by rememberSaveable(video?.requestId) { mutableStateOf(initialPlayWhenReady) }
    val latestWantedPlaying = rememberUpdatedState(wantedPlaying)
    val updateWantedPlaying = rememberUpdatedState<(Boolean) -> Unit> { wantedPlaying = it }
    val latestSpeed = rememberUpdatedState(playbackSpeed)
    val latestEnabled = rememberUpdatedState(enabled)
    val latestKeepAlive = rememberUpdatedState(keepAliveInBackground)
    val slots = remember { PlaybackSlots() }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    val holdForGesture: (Boolean) -> Unit = remember { { hold ->
        val active = player
        if (active != null && slots.current != null) {
            if (hold) {
                if (!slots.gestureHold && active.playWhenReady && active.playbackState != Player.STATE_ENDED) {
                    slots.gestureHold = true
                    active.pause()
                }
            } else if (slots.gestureHold) {
                active.play()
                slots.gestureHold = false
            }
        } else slots.gestureHold = false
    } }

    fun isCurrent(active: ExoPlayer): Boolean =
        latestEnabled.value && player === active &&
            (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || latestKeepAlive.value)

    fun updateSnapshot(active: ExoPlayer) {
        if (!isCurrent(active)) return
        if (slots.current == null) {
            ui = VideoPlaybackUi(player = active, playWhenReady = latestWantedPlaying.value, holdForGesture = holdForGesture)
            return
        }
        val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        if (duration > 0) slots.currentDurationMs = duration
        ui = videoSnapshot(active, active.playWhenReady || slots.gestureHold, holdForGesture)
    }

    fun armFirstFrame(active: ExoPlayer, requestId: Long) {
        slots.frameArmed.set(false)
        slots.frameTargetRequestId.set(requestId)
        active.createMessage { _, _ ->
            if (slots.frameTargetRequestId.get() == requestId) {
                slots.frameArmed.set(true)
            }
        }.setLooper(active.playbackLooper).send()
    }

    fun saveCurrentSlotPosition(active: ExoPlayer) {
        val current = slots.current ?: return
        val ended = active.playbackState == Player.STATE_ENDED
        val pos = if (ended) 0 else active.currentPosition.coerceAtLeast(0)
        val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: slots.currentDurationMs
        model.savePosition(current.video.episodeId, pos, current.video.requestId, duration, force = true, completed = ended)
    }

    fun syncQueuedSlot(active: ExoPlayer, nextVideo: PreparedVideo?, allowAutoNext: Boolean) {
        val current = slots.current
        val desired = nextVideo?.takeIf { allowAutoNext && current != null && it.requestId != current.video.requestId }
        val existing = slots.queued
        if (desired == null) {
            if (existing != null) {
                if (active.mediaItemCount > 1) active.removeMediaItem(1)
                slots.queued = null
                releaseMediaSlot(existing)
            }
            return
        }
        if (existing?.video?.requestId == desired.requestId) return
        if (existing != null) {
            if (active.mediaItemCount > 1) active.removeMediaItem(1)
            slots.queued = null
            releaseMediaSlot(existing)
        }
        val acquired = runCatching { acquireMediaSlot(context, desired) }.getOrNull() ?: return
        slots.queued = acquired
        active.addMediaSource(acquired.handle.mediaSource)
    }

    DisposableEffect(lifecycle, enabled) {
        var frameListener: VideoFrameMetadataListener? = null
        val audioStabilizer = PlaybackAudioStabilizer()

        fun releasePlayer() {
            val active = player
            player = null // Invalidate callbacks before cancellation/release, including queued callbacks.
            slots.frameArmed.set(false)
            slots.frameTargetRequestId.set(-1L)
            val oldCurrent = slots.current
            val oldQueued = slots.queued
            slots.current = null
            slots.queued = null
            slots.boundInBackground = false
            if (active != null && oldCurrent != null) {
                val playIntent = active.playWhenReady || slots.gestureHold
                updateWantedPlaying.value(playIntent)
                slots.gestureHold = false
                val ended = active.playbackState == Player.STATE_ENDED
                savedRequestId = oldCurrent.video.requestId
                lastPosition = if (ended) 0 else active.currentPosition.coerceAtLeast(0)
                val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: slots.currentDurationMs
                model.savePosition(oldCurrent.video.episodeId, lastPosition, oldCurrent.video.requestId, duration,
                    force = true, completed = ended)
            } else {
                slots.gestureHold = false
            }
            slots.currentDurationMs = 0L
            // Wake blocked readers before ExoPlayer waits for its playback thread.
            runCatching { oldCurrent?.handle?.cancelActiveReads() }
            runCatching { oldQueued?.handle?.cancelActiveReads() }
            try {
                if (active != null) {
                    model.reportPlayerPlaying(false)
                    frameListener?.let { runCatching { active.clearVideoFrameMetadataListener(it) } }
                    frameListener = null
                    active.pause()
                    active.release()
                    ui = ui.copy(player = null, isPlaying = false, isBuffering = false, positionMs = lastPosition)
                }
            } finally {
                // Keep the limiter attached while ExoPlayer stops the audio track.
                audioStabilizer.release()
                releaseMediaSlot(oldCurrent)
                releaseMediaSlot(oldQueued)
            }
        }

        fun createPlayer() {
            if (!enabled || player != null) return
            var created: ExoPlayer? = null
            try {
                val loadControl = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(5_000, 20_000, 500, 1_000)
                    .setTargetBufferBytes(16 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(true).build()
                val active = createVideoPlayer(context, loadControl)
                created = active
                active.setPreloadConfiguration(ExoPlayer.PreloadConfiguration(3_000_000L))
                val listener = VideoFrameMetadataListener { _, _, _, _ ->
                    if (slots.frameArmed.compareAndSet(true, false)) {
                        val targetRequestId = slots.frameTargetRequestId.get()
                        mainHandler.post {
                            if (!isCurrent(active)) return@post
                            val slot = slots.current ?: return@post
                            if (slot.video.requestId == targetRequestId) {
                                model.onFirstFrame(slot.video.episodeId, slot.video.requestId)
                            }
                        }
                    }
                }
                frameListener = listener
                active.setVideoFrameMetadataListener(listener)
                active.addListener(object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (!isCurrent(active)) return
                        val mediaId = mediaItem?.mediaId ?: return
                        val queued = slots.queued
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            queued != null && mediaId == queued.video.requestId.toString()) {
                            val oldSlot = slots.current
                            val oldDuration = slots.currentDurationMs
                            slots.current = queued
                            slots.queued = null
                            slots.currentDurationMs = 0L
                            savedRequestId = queued.video.requestId
                            lastPosition = 0L
                            if (active.currentMediaItemIndex > 0) active.removeMediaItem(0)
                            releaseMediaSlot(oldSlot)
                            if (oldSlot != null) {
                                model.onSeamlessNextEpisode(
                                    oldEpisodeId = oldSlot.video.episodeId,
                                    oldRequestId = oldSlot.video.requestId,
                                    oldDurationMs = oldDuration,
                                    nextEpisodeId = queued.video.episodeId,
                                    nextRequestId = queued.video.requestId,
                                )
                            }
                            updateSnapshot(active)
                        }
                    }

                    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                        // Publish seeks immediately so releasing the thumb never restores an old snapshot.
                        if (isCurrent(active)) updateSnapshot(active)
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (!isCurrent(active)) return
                        val slot = slots.current ?: return
                        val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
                        if (duration > 0) slots.currentDurationMs = duration
                        updateSnapshot(active)
                        when (playbackState) {
                            Player.STATE_BUFFERING -> model.onPlaybackStatus(slot.video.episodeId, slot.video.requestId, "正在缓冲")
                            Player.STATE_READY -> model.onPlaybackStatus(slot.video.episodeId, slot.video.requestId, if (active.isPlaying) "正在播放" else "已暂停")
                            Player.STATE_ENDED -> model.onPlaybackEnded(slot.video.episodeId, slot.video.requestId,
                                if (duration > 0) duration else slots.currentDurationMs)
                        }
                    }

                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (!isCurrent(active)) return
                        model.reportPlayerPlaying(isPlaying)
                        val slot = slots.current ?: return
                        updateSnapshot(active)
                        if (slots.gestureHold) return
                        if (!isPlaying && active.playbackState != Player.STATE_ENDED)
                            model.savePosition(slot.video.episodeId, active.currentPosition, slot.video.requestId,
                                active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: slots.currentDurationMs, force = true)
                        if (active.playbackState == Player.STATE_READY) model.onPlaybackStatus(slot.video.episodeId, slot.video.requestId,
                            if (isPlaying) "正在播放" else "已暂停")
                    }

                    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                        if (!isCurrent(active)) return
                        val slot = slots.current ?: return
                        if (slots.gestureHold) { updateSnapshot(active); return }
                        updateWantedPlaying.value(playWhenReady)
                        updateSnapshot(active)
                        model.onPlaybackStatus(slot.video.episodeId, slot.video.requestId,
                            if (!playWhenReady) "已暂停" else if (active.playbackState == Player.STATE_READY) "正在播放" else "正在缓冲")
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        if (!isCurrent(active)) return
                        val current = slots.current ?: return
                        val queued = slots.queued
                        // Isolate background preload failures on item 1 so the playing episode never aborts early.
                        if (queued != null && active.currentMediaItemIndex == 0 &&
                            active.currentMediaItem?.mediaId == current.video.requestId.toString() &&
                            queued.handle.failed && !current.handle.failed) {
                            val resumeAt = active.currentPosition.coerceAtLeast(0)
                            val keepPlaying = active.playWhenReady
                            if (active.mediaItemCount > 1) active.removeMediaItem(1)
                            slots.queued = null
                            releaseMediaSlot(queued)
                            model.onQueuedNextFailed(queued.video.requestId)
                            active.seekTo(0, resumeAt)
                            active.prepare()
                            active.playWhenReady = keepPlaying
                            updateSnapshot(active)
                            return
                        }
                        updateSnapshot(active)
                        model.onPlaybackError(current.video.episodeId, current.video.requestId, error.errorCode in 4000..4999)
                    }

                    override fun onVideoSizeChanged(videoSize: VideoSize) {
                        if (isCurrent(active)) updateSnapshot(active)
                    }

                    override fun onAudioSessionIdChanged(audioSessionId: Int) {
                        if (isCurrent(active)) audioStabilizer.attach(audioSessionId)
                    }

                    override fun onRenderedFirstFrame() {
                        if (!isCurrent(active)) return
                        val slot = slots.current ?: return
                        slots.frameArmed.set(false)
                        model.onFirstFrame(slot.video.episodeId, slot.video.requestId)
                    }
                })
                audioStabilizer.attach(active.audioSessionId)
                active.setPlaybackSpeed(latestSpeed.value)
                player = active
                updateSnapshot(active)
            } catch (_: Exception) {
                player = null
                frameListener = null
                try {
                    created?.release()
                } finally {
                    audioStabilizer.release()
                }
                ui = ui.copy(player = null, isPlaying = false, isBuffering = false)
                video?.let { model.onPlaybackError(it.episodeId, it.requestId, false) }
            }
        }

        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    createPlayer()
                    player?.let { updateSnapshot(it) }
                }
                Lifecycle.Event.ON_STOP -> {
                    val active = player
                    val current = model.state.value
                    val changingEpisode = current.playerOpen && current.resumePlayWhenReady &&
                        (current.preparing || current.video?.let { it.requestId != slots.current?.video?.requestId } == true)
                    val keepPlaying = latestKeepAlive.value && active != null &&
                        ((active.playWhenReady || slots.gestureHold) && active.playbackState != Player.STATE_ENDED || changingEpisode)
                    if (!keepPlaying) releasePlayer()
                }
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) createPlayer()
        onDispose { lifecycle.removeObserver(observer); releasePlayer() }
    }

    fun bindMedia(
        active: ExoPlayer,
        video: PreparedVideo?,
        queuedNextVideo: PreparedVideo?,
        positionMs: Long,
        playWhenReady: Boolean,
        autoPlayNext: Boolean,
    ) {
        if (video == null) {
            if (slots.current == null) return
            slots.frameArmed.set(false)
            slots.frameTargetRequestId.set(-1L)
            val oldCurrent = slots.current
            val oldQueued = slots.queued
            if (oldCurrent != null) saveCurrentSlotPosition(active)
            slots.current = null
            slots.queued = null
            slots.currentDurationMs = 0L
            slots.gestureHold = false
            active.stop()
            active.clearMediaItems()
            releaseMediaSlot(oldCurrent)
            releaseMediaSlot(oldQueued)
            updateSnapshot(active)
            return
        }
        val currentSlot = slots.current
        val queuedSlot = slots.queued
        when {
            currentSlot?.video?.requestId == video.requestId -> {
                syncQueuedSlot(active, queuedNextVideo, autoPlayNext)
                updateSnapshot(active)
            }
            queuedSlot?.video?.requestId == video.requestId -> {
                // Manual swipe or picker chose the already-queued next episode: jump directly inside the playlist.
                if (currentSlot != null) saveCurrentSlotPosition(active)
                val startPosition = if (savedRequestId == video.requestId) lastPosition else positionMs.coerceAtLeast(0)
                savedRequestId = video.requestId
                lastPosition = startPosition
                slots.current = queuedSlot
                slots.queued = null
                slots.currentDurationMs = 0L
                slots.gestureHold = false
                slots.frameArmed.set(false)
                if (active.mediaItemCount > 1) {
                    active.seekTo(1, startPosition)
                    active.removeMediaItem(0)
                } else {
                    active.seekTo(0, startPosition)
                }
                active.setPlaybackSpeed(latestSpeed.value)
                active.playWhenReady = playWhenReady
                armFirstFrame(active, video.requestId)
                releaseMediaSlot(currentSlot)
                syncQueuedSlot(active, queuedNextVideo, autoPlayNext)
                updateSnapshot(active)
            }
            else -> {
                if (currentSlot != null) saveCurrentSlotPosition(active)
                val newSlot = try {
                    acquireMediaSlot(context, video) ?: return
                } catch (_: Exception) {
                    model.onPlaybackError(video.episodeId, video.requestId, false)
                    return
                }
                val startPosition = if (savedRequestId == video.requestId) lastPosition else positionMs.coerceAtLeast(0)
                savedRequestId = video.requestId
                lastPosition = startPosition
                slots.current = newSlot
                slots.queued = null
                slots.currentDurationMs = 0L
                slots.gestureHold = false
                slots.frameArmed.set(false)
                active.setMediaSource(newSlot.handle.mediaSource, startPosition)
                active.setPlaybackSpeed(latestSpeed.value)
                active.prepare()
                active.playWhenReady = playWhenReady
                armFirstFrame(active, video.requestId)
                releaseMediaSlot(currentSlot)
                releaseMediaSlot(queuedSlot)
                syncQueuedSlot(active, queuedNextVideo, autoPlayNext)
                updateSnapshot(active)
            }
        }
    }

    LaunchedEffect(player, video?.requestId, queuedNextVideo?.requestId, autoPlayNext, lifecycle) {
        val active = player ?: return@LaunchedEffect
        if (!isCurrent(active) || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@LaunchedEffect
        if (slots.boundInBackground) {
            // After ON_START, wait for the visible pager to catch up with the source already playing.
            val current = model.state.value
            if (video?.requestId != current.video?.requestId ||
                queuedNextVideo?.requestId != current.queuedNextVideo?.requestId ||
                autoPlayNext != (current.autoPlayNext && !current.sleepTimer.blocksAutoAdvance)) return@LaunchedEffect
            slots.boundInBackground = false
        }
        bindMedia(active, video, queuedNextVideo, initialPositionMs, latestWantedPlaying.value, autoPlayNext)
    }

    LaunchedEffect(player, model) {
        val active = player ?: return@LaunchedEffect
        model.state.map { it.sleepTimerPauseToken }.distinctUntilChanged().collect { token ->
            if (token != handledSleepPauseToken && isCurrent(active)) {
                handledSleepPauseToken = token
                slots.gestureHold = false
                active.pause()
            }
        }
    }

    LaunchedEffect(player, lifecycle, model, keepAliveInBackground) {
        val active = player ?: return@LaunchedEffect
        if (!keepAliveInBackground) return@LaunchedEffect
        var handoffLock: PowerManager.WakeLock? = null

        fun releaseHandoffLock() {
            handoffLock?.let { if (it.isHeld) it.release() }
            handoffLock = null
        }

        try {
            // The stopped window no longer collects UI state. Feed the same player directly from the model.
            combine(lifecycle.currentStateFlow, model.state) { lifecycleState, state ->
                if (lifecycleState == Lifecycle.State.CREATED && state.playerOpen && state.backgroundPlayback) {
                    BackgroundMediaSelection(state.video, state.queuedNextVideo, state.resumePositionMs,
                        state.resumePlayWhenReady, state.autoPlayNext && !state.sleepTimer.blocksAutoAdvance, state.preparing)
                } else null
            }.distinctUntilChanged().collect { selection ->
                if (!isCurrent(active) || lifecycle.currentState != Lifecycle.State.CREATED || selection == null) {
                    releaseHandoffLock()
                    return@collect
                }
                if (selection.preparing && selection.playWhenReady && handoffLock == null) {
                    // ExoPlayer's wake lock is released between the old item ending and the new source buffering.
                    handoffLock = context.getSystemService(PowerManager::class.java)
                        ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "hongguo:episode-handoff")
                        ?.apply {
                            setReferenceCounted(false)
                            acquire(60_000L)
                        }
                }
                slots.boundInBackground = true
                bindMedia(active, selection.video, selection.queued, selection.positionMs, selection.playWhenReady,
                    selection.autoPlayNext)
                if (!selection.preparing || !selection.playWhenReady) releaseHandoffLock()
            }
        } finally {
            releaseHandoffLock()
        }
    }

    // Updating speed must preserve the current source, position and pause intent.
    LaunchedEffect(player, playbackSpeed) {
        player?.setPlaybackSpeed(playbackSpeed)
    }

    LaunchedEffect(player, keepAliveInBackground) {
        player?.setWakeMode(if (keepAliveInBackground) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
    }

    LaunchedEffect(player, enabled, keepAliveInBackground) {
        val active = player ?: return@LaunchedEffect
        var lastSavedAt = 0L
        while (enabled && player === active &&
            (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || keepAliveInBackground)) {
            val currentVideo = slots.current?.video
            if (currentVideo != null) {
                val snapshot = videoSnapshot(active, active.playWhenReady || slots.gestureHold, holdForGesture)
                if (snapshot.durationMs > 0) slots.currentDurationMs = snapshot.durationMs
                ui = snapshot
                val now = android.os.SystemClock.elapsedRealtime()
                if (snapshot.isPlaying) model.onPlaybackBuffered(currentVideo.episodeId, currentVideo.requestId,
                    snapshot.bufferedPositionMs - snapshot.positionMs, snapshot.durationMs - snapshot.positionMs)
                if (now - lastSavedAt >= 2_000 && !snapshot.ended) {
                    model.savePosition(currentVideo.episodeId, snapshot.positionMs, currentVideo.requestId, snapshot.durationMs)
                    lastSavedAt = now
                }
            }
            delay(350)
        }
    }
    return ui
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoSurface(playback: VideoPlaybackUi, modifier: Modifier = Modifier, keepContentOnReset: Boolean = false) {
    AndroidView(factory = { context ->
        PlayerView(context).apply {
            useController = false
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setKeepContentOnPlayerReset(keepContentOnReset)
            player = playback.player
        }
    }, update = { view ->
        view.setKeepContentOnPlayerReset(keepContentOnReset)
        view.player = playback.player
        view.keepScreenOn = playback.isPlaying
    }, onRelease = { it.player = null; it.keepScreenOn = false }, modifier = modifier.testTag("player_view"))
}
