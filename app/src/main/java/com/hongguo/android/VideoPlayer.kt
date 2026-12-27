package com.hongguo.android

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.toSize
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
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.hongguo.api.service.Stream
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Keep the selected track when the device's first advertised decoder fails to initialize.
 * Both feed preview and full-screen playback share this audio pipeline without session-level
 * DynamicsProcessing (which declares EFFECT_FLAG_VOLUME_CTRL and overrides mixer volume scaling
 * inconsistently on Android 15+/ColorOS AIDL audio HALs).
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun createVideoPlayer(
    context: Context,
    loadControl: DefaultLoadControl,
    audioTrackProvider: DefaultAudioSink.AudioTrackProvider = DefaultAudioSink.AudioTrackProvider.DEFAULT,
    options: PlaybackOptions = PlaybackOptions.read(context.getSharedPreferences(ThemePreferences.FILE, Context.MODE_PRIVATE)),
): ExoPlayer {
    val app = context.applicationContext
    // Both speed engines keep Media3's PCM conversion. Each sink owns its gain history,
    // including when the same player moves from a preview to the episode screen.
    val renderers = object : DefaultRenderersFactory(app) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean,
        ): AudioSink = episodeAudioSink(
            DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(PlaybackLoudnessProcessor())),
            audioTrackProvider,
        )
    }.setEnableDecoderFallback(true)
        .setMediaCodecSelector(options.decoder.selector())
        .setEnableAudioTrackPlaybackParams(options.speedEngine == SpeedEngine.SYSTEM)
    val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
        .setSpatializationBehavior(C.SPATIALIZATION_BEHAVIOR_NEVER)
        .build()
    return ExoPlayer.Builder(app, renderers)
        .setLoadControl(loadControl)
        .setAudioAttributes(audioAttributes, !options.alongsideApps)
        .setHandleAudioBecomingNoisy(true)
        .build()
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
    /** Checks the live media while Compose is stopped and its snapshots cannot follow background auto-next. */
    val matchesRequest: (Long) -> Boolean = { false },
)

internal fun hasBufferForNextEpisode(bufferedAheadMs: Long, remainingMs: Long): Boolean =
    bufferedAheadMs >= 5_000 || (remainingMs > 0 && bufferedAheadMs >= remainingMs)

internal class ActiveMediaSlot(
    val video: PreparedVideo,
    val handle: VideoSourceHandle,
    val pinnedPath: String?,
    val sourceMediaId: String,
)

/** Owns the player and its retained media slot until either screen claims them. */
internal class ImmersivePlaybackMedia(
    val player: ExoPlayer,
    val slot: ActiveMediaSlot,
    val quality: String,
) {
    private var released = false

    fun release() {
        if (released) return
        released = true
        runCatching { slot.handle.cancelActiveReads() }
        try {
            player.release()
        } finally {
            releaseMediaSlot(slot)
        }
    }
}

/** Moves the current player between the visible feed and a player opened from that card. */
internal class ImmersivePlaybackHandoff {
    private data class Route(val cardId: String, val ownerId: String?)

    private var route: Route? = null
    private var offer: ImmersivePlaybackMedia? = null
    private var returned: ImmersivePlaybackMedia? = null
    private var closeActivePlayer: ((Boolean) -> ImmersivePlaybackMedia?)? = null
    var surfacePlayer: ExoPlayer? by mutableStateOf(null)
        private set
    var surfaceHasFrame: Boolean by mutableStateOf(false)
        private set
    private var surfaceCardId: String? by mutableStateOf(null)
    private var hostedView: WeakReference<PlayerView>? = null
    var hostBoundsInRoot by mutableStateOf(Rect.Zero)
        internal set
    var surfaceViewport: Rect? by mutableStateOf(null)
        private set
    var surfaceAspectMode by mutableStateOf(PlayerAspectMode.FIT)
        private set
    var feedOffsetY by mutableStateOf<(() -> Int)?>(null)
        private set

    fun isSurfaceRoute(cardId: String): Boolean = route?.cardId == cardId
    fun hasSurfaceFor(cardId: String): Boolean = surfaceCardId == cardId

    fun bindSurfaceView(view: PlayerView) {
        if (hostedView?.get() !== view) hostedView = WeakReference(view)
    }

    fun unbindSurfaceView(view: PlayerView) {
        if (hostedView?.get() === view) hostedView = null
    }

    fun renderedView(cardId: String, player: ExoPlayer): PlayerView? {
        if (!surfaceHasFrame || surfaceCardId != cardId || surfacePlayer !== player) return null
        return hostedView?.get()?.takeIf { it.player === player && it.isAttachedToWindow }
    }

    fun attachSurface(player: ExoPlayer, cardId: String) {
        if (surfacePlayer === player) return
        feedOffsetY = null
        surfaceViewport = null
        surfaceAspectMode = PlayerAspectMode.FIT
        surfaceHasFrame = false
        surfacePlayer = player
        surfaceCardId = cardId
    }

    fun surfaceFrameRendered(player: ExoPlayer) {
        if (surfacePlayer === player) surfaceHasFrame = true
    }

    /** Read the scroll position during placement, without resizing the video or recomposing on each frame. */
    fun followFeedPage(player: ExoPlayer, viewport: Rect, aspectMode: PlayerAspectMode, offsetY: () -> Int): () -> Unit {
        if (surfacePlayer !== player) return {}
        updateSurfaceViewport(player, viewport, aspectMode)
        feedOffsetY = offsetY
        return { if (feedOffsetY === offsetY) feedOffsetY = null }
    }

    // The feed, comments and episode screen each supply their own framing for the same PlayerView.
    fun updateSurfaceViewport(player: ExoPlayer, bounds: Rect?, aspectMode: PlayerAspectMode = PlayerAspectMode.FIT) {
        if (surfacePlayer !== player) return
        feedOffsetY = null
        surfaceViewport = bounds
        surfaceAspectMode = aspectMode
    }

    fun detachSurface(player: ExoPlayer) {
        if (surfacePlayer !== player) return
        surfacePlayer = null
        surfaceCardId = null
        feedOffsetY = null
        surfaceViewport = null
        surfaceAspectMode = PlayerAspectMode.FIT
        surfaceHasFrame = false
    }

    fun releaseMedia(media: ImmersivePlaybackMedia) {
        detachSurface(media.player)
        media.release()
    }

    fun begin(cardId: String, ownerId: String?, media: ImmersivePlaybackMedia?) {
        clear()
        route = Route(cardId, ownerId)
        offer = media
        media?.let { updateSurfaceViewport(it.player, null) }
    }

    /** Gives the ViewModel an independent reference to the offered source. */
    fun offeredVideo(episodeId: String, quality: String): PreparedVideo? {
        val media = offer ?: return null
        val video = media.slot.video
        if (video.episodeId != episodeId || media.quality != quality || video.session?.retain() == false) {
            discardOffer()
            return null
        }
        return video
    }

    fun takeForPlayer(video: PreparedVideo, quality: String): ImmersivePlaybackMedia? {
        val media = offer ?: return null
        offer = null
        val offered = media.slot.video
        if (quality == media.quality && video.episodeId == offered.episodeId && video.path == offered.path &&
            video.session === offered.session && media.player.playerError == null &&
            media.player.currentMediaItem?.mediaId == media.slot.sourceMediaId) return media
        releaseMedia(media)
        return null
    }

    fun isReturningReadyMedia(cardId: String, ownerId: String?, quality: String): Boolean =
        route == Route(cardId, ownerId) && returned?.let {
            it.quality == quality && it.player.playerError == null && it.player.playbackState == Player.STATE_READY
        } == true

    fun takeForFeed(cardId: String, ownerId: String?, quality: String): ImmersivePlaybackMedia? {
        val media = returned ?: return null
        returned = null
        val matches = route == Route(cardId, ownerId) && media.quality == quality
        clear()
        if (matches && media.player.playerError == null) return media
        releaseMedia(media)
        return null
    }

    fun registerPlayerClose(close: (Boolean) -> ImmersivePlaybackMedia?): () -> Unit {
        closeActivePlayer = close
        return { if (closeActivePlayer === close) closeActivePlayer = null }
    }

    fun closePlayer(cardId: String?, ownerId: String?, returningToFeed: Boolean) {
        val restore = returningToFeed && cardId != null && route == Route(cardId, ownerId)
        val media = closeActivePlayer?.invoke(restore)
        if (restore) {
            if (media != null || offer != null) {
                returned?.let(::releaseMedia)
                returned = media ?: offer
                if (media != null) offer?.let(::releaseMedia)
                returned?.let { updateSurfaceViewport(it.player, null) }
            }
            offer = null
            if (returned == null) route = null
        } else {
            media?.let(::releaseMedia)
            clear()
        }
    }

    fun discardOffer() {
        val media = offer
        offer = null
        media?.let(::releaseMedia)
    }

    fun clear() {
        discardOffer()
        val media = returned
        returned = null
        route = null
        media?.let(::releaseMedia)
    }
}

private class PlaybackSlots {
    var watchTime: WatchTimeBinding? = null
    var current: ActiveMediaSlot? = null
    var queued: ActiveMediaSlot? = null
    var currentDurationMs: Long = 0L
    var currentQuality: String = ""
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
    val speed: Float,
)

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun acquireMediaSlot(context: Context, video: PreparedVideo): ActiveMediaSlot? {
    val session = video.session
    var pinnedPath: String? = null
    if (session != null) {
        if (!session.retain()) return null
    } else if (video.path.isNotBlank() && !video.path.startsWith("content://")) {
        Stream.pin(video.path)
        pinnedPath = video.path
    }
    return try {
        val handle = videoSourceHandleFor(video, context)
        ActiveMediaSlot(video, handle, pinnedPath, handle.mediaSource.mediaItem.mediaId)
    } catch (error: Throwable) {
        if (session != null) releaseSessionAsync(session)
        if (pinnedPath != null) Stream.unpin(pinnedPath)
        throw error
    }
}

internal fun releaseMediaSlot(slot: ActiveMediaSlot?) {
    if (slot == null) return
    runCatching { slot.handle.cancelActiveReads() }
    slot.video.session?.let { releaseSessionAsync(it) }
    slot.pinnedPath?.let { Stream.unpin(it) }
}

/** Snapshot of one player, shared by its listener and the progress loop. */
private fun videoSnapshot(
    active: ExoPlayer,
    playWhenReady: Boolean,
    holdForGesture: (Boolean) -> Unit,
    matchesRequest: (Long) -> Boolean,
): VideoPlaybackUi {
    val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
    val size = active.videoSize
    return VideoPlaybackUi(active, active.isPlaying, active.playbackState == Player.STATE_BUFFERING,
        active.playbackState == Player.STATE_ENDED, active.currentPosition.coerceAtLeast(0), duration,
        active.bufferedPosition.coerceAtLeast(0), playWhenReady, holdForGesture,
        (size.width * size.pixelWidthHeightRatio).toInt().coerceAtLeast(0), size.height.coerceAtLeast(0), matchesRequest)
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
    defaultMuted: Boolean = false,
    initialPlayWhenReady: Boolean = true,
    queuedNextVideo: PreparedVideo? = null,
    autoPlayNext: Boolean = true,
    keepAliveInBackground: Boolean = false,
    seeking: Boolean = false,
): VideoPlaybackUi {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val surfaceHosted = LocalImmersiveSurfaceHosted.current
    var player by remember { mutableStateOf<ExoPlayer?>(null) }
    var ui by remember { mutableStateOf(VideoPlaybackUi(positionMs = initialPositionMs.coerceAtLeast(0))) }
    var savedRequestId by remember { mutableStateOf<Long?>(null) }
    var lastPosition by remember { mutableStateOf(initialPositionMs.coerceAtLeast(0)) }
    var handledSleepPauseToken by remember(model) { mutableIntStateOf(model.state.value.sleepTimerPauseToken) }
    var wantedPlaying by rememberSaveable(video?.requestId) { mutableStateOf(initialPlayWhenReady) }
    val latestWantedPlaying = rememberUpdatedState(wantedPlaying)
    val updateWantedPlaying = rememberUpdatedState<(Boolean) -> Unit> { wantedPlaying = it }
    val latestSpeed = rememberUpdatedState(playbackSpeed)
    val latestMuted = rememberUpdatedState(defaultMuted)
    val latestEnabled = rememberUpdatedState(enabled)
    val latestKeepAlive = rememberUpdatedState(keepAliveInBackground)
    val latestSeeking = rememberUpdatedState(seeking)
    val slots = remember { PlaybackSlots() }
    SideEffect { slots.watchTime?.seeking = seeking }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val matchesRequest: (Long) -> Boolean = remember { { requestId ->
        val slot = slots.current
        slot != null && slot.video.requestId == requestId && player?.currentMediaItem?.mediaId == slot.sourceMediaId
    } }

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
        val slot = slots.current
        if (slot == null) {
            ui = VideoPlaybackUi(player = active, playWhenReady = latestWantedPlaying.value,
                holdForGesture = holdForGesture, matchesRequest = matchesRequest)
            return
        }
        val duration = active.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0
        if (duration > 0) slots.currentDurationMs = duration
        ui = videoSnapshot(active, active.playWhenReady || slots.gestureHold, holdForGesture, matchesRequest)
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
        var playerListener: Player.Listener? = null

        fun releasePlayer(returnToFeed: Boolean = false): ImmersivePlaybackMedia? {
            slots.watchTime?.close()
            slots.watchTime = null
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
                active.pause()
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
            if (active != null) {
                model.reportPlayerPlaying(false)
                frameListener?.let { active.clearVideoFrameMetadataListener(it) }
                playerListener?.let { active.removeListener(it) }
                frameListener = null
                playerListener = null
                ui = ui.copy(player = null, isPlaying = false, isBuffering = false, positionMs = lastPosition)
            }
            if (returnToFeed && active != null && oldCurrent != null && active.playerError == null &&
                lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                active.currentMediaItem?.mediaId == oldCurrent.sourceMediaId &&
                (active.playbackState == Player.STATE_READY || active.playbackState == Player.STATE_ENDED)) {
                if (oldQueued != null && active.mediaItemCount > 1) active.removeMediaItem(1)
                releaseMediaSlot(oldQueued)
                active.setWakeMode(C.WAKE_MODE_NONE)
                return ImmersivePlaybackMedia(active, oldCurrent, slots.currentQuality)
            }
            if (active != null) model.immersivePlayback.detachSurface(active)
            // Wake blocked readers before ExoPlayer waits for its playback thread.
            runCatching { oldCurrent?.handle?.cancelActiveReads() }
            runCatching { oldQueued?.handle?.cancelActiveReads() }
            try {
                active?.release()
            } finally {
                releaseMediaSlot(oldCurrent)
                releaseMediaSlot(oldQueued)
            }
            return null
        }

        fun createPlayer() {
            if (!enabled || player != null) return
            var created: ExoPlayer? = null
            try {
                val quality = model.state.value.playbackQuality
                val transferred = video?.let { model.immersivePlayback.takeForPlayer(it, quality) }
                val active = transferred?.player ?: createVideoPlayer(context, DefaultLoadControl.Builder()
                    .setBufferDurationsMs(5_000, 20_000, 500, 1_000)
                    .setTargetBufferBytes(16 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(true).build())
                created = active
                active.volume = if (latestMuted.value) 0f else 1f
                if (transferred != null) {
                    val slot = transferred.slot
                    slots.current = ActiveMediaSlot(video, slot.handle, slot.pinnedPath, slot.sourceMediaId)
                    slots.currentQuality = quality
                }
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
                val events = object : Player.Listener {
                    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                        if (!isCurrent(active)) return
                        val mediaId = mediaItem?.mediaId ?: return
                        val queued = slots.queued
                        if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO &&
                            queued != null && mediaId == queued.sourceMediaId) {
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
                            active.currentMediaItem?.mediaId == current.sourceMediaId &&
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

                    override fun onRenderedFirstFrame() {
                        if (!isCurrent(active)) return
                        val slot = slots.current ?: return
                        slots.frameArmed.set(false)
                        model.immersivePlayback.surfaceFrameRendered(active)
                        model.onFirstFrame(slot.video.episodeId, slot.video.requestId)
                    }
                }
                playerListener = events
                active.addListener(events)
                active.setPlaybackSpeed(latestSpeed.value)
                player = active
                slots.watchTime = WatchTimeBinding(model.watchTimeTracker, active, lifecycle, seeking = latestSeeking.value)
                val detailId = model.state.value.detail?.id
                if (surfaceHosted && detailId != null && model.immersivePlayback.isSurfaceRoute(detailId)) {
                    model.immersivePlayback.attachSurface(active, detailId)
                }
                if (transferred != null) {
                    val start = initialPositionMs.coerceAtLeast(0)
                    if (abs(active.currentPosition - start) > 250L || active.playbackState == Player.STATE_ENDED) {
                        active.seekTo(start)
                    }
                    savedRequestId = video.requestId
                    lastPosition = active.currentPosition
                    armFirstFrame(active, video.requestId)
                    active.playWhenReady = latestWantedPlaying.value
                }
                updateSnapshot(active)
            } catch (_: Exception) {
                slots.watchTime?.close()
                slots.watchTime = null
                player = null
                frameListener = null
                playerListener = null
                runCatching { slots.current?.handle?.cancelActiveReads() }
                created?.let(model.immersivePlayback::detachSurface)
                created?.release()
                releaseMediaSlot(slots.current)
                slots.current = null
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
        val unregisterClose = if (enabled) model.immersivePlayback.registerPlayerClose(::releasePlayer) else null
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) createPlayer()
        onDispose {
            unregisterClose?.invoke()
            lifecycle.removeObserver(observer)
            releasePlayer()
        }
    }

    fun bindMedia(
        active: ExoPlayer,
        video: PreparedVideo?,
        queuedNextVideo: PreparedVideo?,
        positionMs: Long,
        playWhenReady: Boolean,
        autoPlayNext: Boolean,
        speed: Float = latestSpeed.value,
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
                active.setPlaybackSpeed(speed)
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
                slots.currentQuality = model.state.value.playbackQuality
                slots.queued = null
                slots.currentDurationMs = 0L
                slots.gestureHold = false
                slots.frameArmed.set(false)
                active.setMediaSource(newSlot.handle.mediaSource, startPosition)
                active.setPlaybackSpeed(speed)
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
                        state.resumePlayWhenReady, state.autoPlayNext && !state.sleepTimer.blocksAutoAdvance,
                        state.preparing, state.effectivePlaybackSpeed)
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
                    selection.autoPlayNext, selection.speed)
                if (selection.video != null && active.playbackParameters.speed != selection.speed) {
                    active.setPlaybackSpeed(selection.speed)
                }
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

    LaunchedEffect(player, defaultMuted) {
        player?.volume = if (defaultMuted) 0f else 1f
    }

    LaunchedEffect(player, keepAliveInBackground) {
        player?.setWakeMode(if (keepAliveInBackground) C.WAKE_MODE_NETWORK else C.WAKE_MODE_NONE)
    }

    LaunchedEffect(player, enabled, keepAliveInBackground) {
        val active = player ?: return@LaunchedEffect
        var lastSavedAt = 0L
        while (enabled && player === active &&
            (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) || keepAliveInBackground)) {
            val slot = slots.current
            if (slot != null) {
                val currentVideo = slot.video
                val snapshot = videoSnapshot(active, active.playWhenReady || slots.gestureHold, holdForGesture, matchesRequest)
                if (snapshot.durationMs > 0) slots.currentDurationMs = snapshot.durationMs
                ui = snapshot
                val now = android.os.SystemClock.elapsedRealtime()
                if (snapshot.isPlaying) model.onPlaybackBuffered(currentVideo.episodeId, currentVideo.requestId,
                    snapshot.bufferedPositionMs - snapshot.positionMs, snapshot.durationMs - snapshot.positionMs)
                if (snapshot.isPlaying && now - lastSavedAt >= 2_000 && !snapshot.ended) {
                    model.savePosition(currentVideo.episodeId, snapshot.positionMs, currentVideo.requestId, snapshot.durationMs,
                        periodic = true)
                    lastSavedAt = now
                }
            }
            delay(350)
        }
    }
    return ui
}

internal val LocalImmersiveSurfaceHosted = staticCompositionLocalOf { false }

/** Mounts one PlayerView below both scenes so changing their chrome never rebinds its video Surface. */
@Composable
internal fun ImmersiveVideoHost(handoff: ImmersivePlaybackHandoff, content: @Composable () -> Unit) {
    val player = handoff.surfacePlayer
    var playing by remember(player) { mutableStateOf(player?.isPlaying == true) }
    val density = LocalDensity.current
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
        }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    Box(Modifier.fillMaxSize().clipToBounds().onGloballyPositioned {
        handoff.hostBoundsInRoot = Rect(it.positionInRoot(), it.size.toSize())
    },
        contentAlignment = Alignment.TopStart) {
        val viewport = handoff.surfaceViewport
        val size = if (viewport == null) Modifier.fillMaxSize() else with(density) {
            Modifier.requiredSize(viewport.width.toDp(), viewport.height.toDp())
        }
        val placement = Modifier.offset {
            val dy = handoff.feedOffsetY?.invoke() ?: 0
            if (viewport == null) IntOffset(0, dy) else {
                val origin = viewport.topLeft - handoff.hostBoundsInRoot.topLeft
                IntOffset(origin.x.roundToInt(), origin.y.roundToInt() + dy)
            }
        }.then(size)
        Box(Modifier.fillMaxSize().background(Color.Black))
        if (player != null) {
            VideoSurface(VideoPlaybackUi(player = player, isPlaying = playing), placement, keepContentOnReset = true,
                handoff = handoff, aspectMode = handoff.surfaceAspectMode)
        }
        CompositionLocalProvider(LocalImmersiveSurfaceHosted provides true, content = content)
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun VideoSurface(playback: VideoPlaybackUi, modifier: Modifier = Modifier, keepContentOnReset: Boolean = false,
                          handoff: ImmersivePlaybackHandoff? = null, aspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
                          onView: ((PlayerView?) -> Unit)? = null) {
    AndroidView(factory = { context ->
        PlayerView(context).apply {
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
            setKeepContentOnPlayerReset(keepContentOnReset)
            player = playback.player
        }
    }, update = { view ->
        view.resizeMode = when (aspectMode) {
            PlayerAspectMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
            PlayerAspectMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            PlayerAspectMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
        }
        view.setKeepContentOnPlayerReset(keepContentOnReset)
        if (view.player !== playback.player) view.player = playback.player
        handoff?.bindSurfaceView(view)
        onView?.invoke(view)
        view.keepScreenOn = playback.isPlaying
    }, onRelease = {
        handoff?.unbindSurfaceView(it)
        onView?.invoke(null)
        it.player = null
        it.keepScreenOn = false
    }, modifier = modifier.testTag("player_view"))
}
