package com.hongguo.android

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import com.hongguo.api.service.AppSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

internal val VideoSize.displayWidth: Int
    get() = (width * pixelWidthHeightRatio).roundToInt()

enum class FeedFraming(val key: String, val label: String) {
    AUTO("auto", "自动适配"), FIT("fit", "完整显示"), ZOOM("zoom", "等比铺满");

    companion object {
        fun fromKey(key: String?) = entries.firstOrNull { it.key == key } ?: AUTO
    }
}

/** In auto mode allow a centered crop of at most 12% total on portrait pages. */
internal fun feedAspectMode(
    videoWidth: Int, videoHeight: Int, viewportWidth: Int, viewportHeight: Int,
    framing: FeedFraming = FeedFraming.AUTO, allowAutoZoom: Boolean = true,
): PlayerAspectMode {
    if (framing == FeedFraming.FIT) return PlayerAspectMode.FIT
    if (framing == FeedFraming.ZOOM) return PlayerAspectMode.ZOOM
    if (!allowAutoZoom || videoWidth <= 0 || videoHeight <= videoWidth || viewportWidth <= 0 || viewportHeight <= viewportWidth) {
        return PlayerAspectMode.FIT
    }
    // Compare the two aspect ratios before rounding the rendered size to whole pixels.
    val byHeight = videoWidth.toLong() * viewportHeight
    val byWidth = viewportWidth.toLong() * videoHeight
    return if (minOf(byHeight, byWidth) * 100 >= maxOf(byHeight, byWidth) * 88) PlayerAspectMode.ZOOM
        else PlayerAspectMode.FIT
}

/** What the 沉浸暗场 page showing [cardId] needs from the feed preview. */
internal class FeedPreviewUi(
    val cardId: String?,
    val player: ExoPlayer?,
    val videoSize: VideoSize,
    val detail: DramaDetail?,
    val episode: Episode?,
    val rendered: Boolean,
    val failed: Boolean,
    val waitingForReturnedFrame: Boolean,
    val paused: Boolean,
    val ended: Boolean,
    val holding: Boolean,
    val progress: Float,
    val toggle: () -> Unit,
    /** Long-press anywhere on the picture: 2× while held; ignored while paused or ended. */
    val hold: (Boolean) -> Unit,
    val positionMs: () -> Long,
    val takeMedia: (String) -> ImmersivePlaybackMedia?,
)

private class FeedPreviewOwner {
    var media: ImmersivePlaybackMedia? = null
    var listener: Player.Listener? = null
    var watchTime: WatchTimeBinding? = null

    fun detach(): ImmersivePlaybackMedia? {
        val current = media ?: return null
        watchTime?.close()
        watchTime = null
        listener?.let(current.player::removeListener)
        listener = null
        media = null
        return current
    }
}

/** Plays the settled card from its saved position and shares its buffered media with the full player. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun rememberFeedPreview(
    card: DramaCard?, enabled: Boolean, ownerId: String?, quality: String, defaultMuted: Boolean,
    model: HongguoViewModel, feed: HomeFeed, feedKey: String,
    isPageSettled: () -> Boolean,
): FeedPreviewUi {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val surfaceHosted = LocalImmersiveSurfaceHosted.current
    var started by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) started = true
            if (event == Lifecycle.Event.ON_STOP) started = false
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val key = card?.id?.takeIf { enabled && started }
    val visibleKey by rememberUpdatedState(key)
    val visibleFeed by rememberUpdatedState(feedKey)
    val visibleOwner by rememberUpdatedState(ownerId)
    val visibleQuality by rememberUpdatedState(quality)
    val visibleDefaultMuted by rememberUpdatedState(defaultMuted)
    val pageSettled by rememberUpdatedState(isPageSettled)
    // A retained source can expire while the user watches another drama. Resolve it afresh once if that happens.
    var retryPosition by remember(key, ownerId, quality, feedKey) { mutableStateOf<Pair<String, Long>?>(null) }
    val owner = remember(key, ownerId, quality, feedKey, retryPosition) { FeedPreviewOwner() }
    var player by remember(owner) { mutableStateOf<ExoPlayer?>(null) }
    var pictureSize by remember(owner) { mutableStateOf(VideoSize.UNKNOWN) }
    var detail by remember(card?.id, ownerId) { mutableStateOf<DramaDetail?>(null) }
    var episodeId by remember(owner) { mutableStateOf<String?>(null) }
    var rendered by remember(owner) { mutableStateOf(false) }
    var failed by remember(owner) { mutableStateOf(false) }
    var waitingForReturnedFrame by remember(owner) {
        mutableStateOf(key != null && model.immersivePlayback.isReturningReadyMedia(key, ownerId, quality))
    }
    var paused by remember(owner) { mutableStateOf(false) }
    var ended by remember(owner) { mutableStateOf(false) }
    var holding by remember(owner) { mutableStateOf(false) }
    var progress by remember(owner) { mutableFloatStateOf(0f) }

    DisposableEffect(owner) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
        var historyAtStart = key?.let(model::immersiveHistoryFor)
        var recentStartMs: Long? = null
        var bytesBeforeReturn: Long? = null
        var detailJob: Job? = null
        fun canAdvance(media: ImmersivePlaybackMedia): Boolean {
            val state = model.state.value
            return owner.media === media && rendered && !failed && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
                state.historyOwnerId == ownerId && state.playbackQuality == quality &&
                state.autoPlayNext && !state.sleepTimer.blocksAutoAdvance && pageSettled()
        }
        fun attach(media: ImmersivePlaybackMedia) {
            val active = media.player
            if (surfaceHosted && key != null) {
                model.immersivePlayback.attachSurface(active, key)
                rendered = model.immersivePlayback.surfaceHasFrame
                if (rendered) waitingForReturnedFrame = false
            }
            owner.media = media
            active.volume = if (visibleDefaultMuted) 0f else 1f
            // A player coming back from full-screen may already have a size and never announce it again.
            pictureSize = active.videoSize
            var played = active.isPlaying
            val listener = object : Player.Listener {
                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    if (owner.media === media) pictureSize = videoSize
                }
                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    if (isPlaying) played = true
                }
                override fun onRenderedFirstFrame() {
                    if (owner.media === media) {
                        rendered = true
                        waitingForReturnedFrame = false
                        model.immersivePlayback.surfaceFrameRendered(active)
                        if (BuildConfig.DEBUG) {
                            val newBytes = bytesBeforeReturn?.let { (media.slot.video.session?.receivedBytes() ?: it) - it }
                            Log.d("FeedPreload", "preview_first_frame card=$key episode=${media.slot.video.episodeId} " +
                                "positionMs=${active.currentPosition}" + (newBytes?.let { " newMediaBytes=$it" } ?: ""))
                        }
                    }
                }
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (owner.media === media && playbackState == Player.STATE_ENDED && !ended) {
                        active.setPlaybackSpeed(1f)
                        holding = false; progress = 1f; ended = true; paused = true
                        // A finished player handed back by the full screen is not a new completion.
                        if (card == null || !played || !active.playWhenReady || !canAdvance(media)) return
                        scope.launch {
                            // The first episode can start before its catalogue arrives.
                            if (detail == null) detailJob?.join()
                            val series = detail?.takeIf { it.id == card.id } ?: return@launch
                            if (!canAdvance(media)) return@launch
                            val index = series.episodes.indexOfFirst { it.id == media.slot.video.episodeId }
                            if (index !in 0 until series.episodes.lastIndex) return@launch
                            val episode = series.episodes[index]
                            model.playFromPreview(card, LibraryEntry(card, episode.id, episode.index, completed = true), series)
                        }
                    }
                }
                override fun onPlayerError(error: PlaybackException) {
                    if (owner.media === media) {
                        val retryAt = recentStartMs?.let { if (rendered) active.currentPosition.coerceAtLeast(0L) else it }
                        rendered = false
                        failed = true
                        waitingForReturnedFrame = false
                        player = null
                        model.immersivePlayback.detachSurface(active)
                        if (retryAt != null && retryPosition == null) {
                            retryPosition = media.slot.video.episodeId to retryAt
                        }
                    }
                }
            }
            owner.listener = listener
            active.addListener(listener)
            owner.watchTime = WatchTimeBinding(model.watchTimeTracker, active, lifecycle)
            active.setPlaybackSpeed(1f)
            episodeId = media.slot.video.episodeId
            ended = active.playbackState == Player.STATE_ENDED
            paused = ended
            if (ended) progress = 1f
            else if (active.duration > 0L) {
                progress = (active.currentPosition.toFloat() / active.duration.toFloat()).coerceIn(0f, 1f)
            }
            player = active
            active.playWhenReady = !ended
        }
        fun playFromSlot(slot: ActiveMediaSlot, startAt: Long) {
            val created = try {
                val loadControl = DefaultLoadControl.Builder()
                    .setBufferDurationsMs(3_000, 15_000, 500, 1_000)
                    .setTargetBufferBytes(6 * 1024 * 1024)
                    .setPrioritizeTimeOverSizeThresholds(true).build()
                createVideoPlayer(context, loadControl)
            } catch (error: Exception) {
                releaseMediaSlot(slot)
                throw error
            }
            attach(ImmersivePlaybackMedia(created, slot, quality))
            created.setMediaSource(slot.handle.mediaSource, startAt.coerceAtLeast(0L))
            created.prepare()
        }
        if (card != null && key != null) {
            if (BuildConfig.DEBUG) Log.d("FeedPreload", "preview_settled card=$key")
            val returned = model.immersivePlayback.takeForFeed(key, ownerId, quality)
            fun loadDetailForControls() {
                detailJob = scope.launch {
                    val loaded = try { model.previewCommentsDetail(card) }
                        catch (cancelled: CancellationException) { throw cancelled }
                        catch (_: Exception) { null }
                    if (loaded?.id == key) detail = loaded
                }
            }
            if (returned != null) {
                if (detail == null) loadDetailForControls()
                attach(returned)
            } else {
                waitingForReturnedFrame = false
                scope.launch {
                    val recent = model.recentFeedPreviews.take(card, ownerId, quality, historyAtStart)
                    if (recent != null) {
                        val slot = try { acquireMediaSlot(context, recent.video) }
                            catch (_: Exception) { null }
                            finally { recent.release() }
                        if (slot != null) {
                            try {
                                detail = recent.detail
                                if (detail == null) loadDetailForControls()
                                recentStartMs = recent.positionMs
                                if (BuildConfig.DEBUG) bytesBeforeReturn = recent.video.session?.receivedBytes() ?: 0L
                                playFromSlot(slot, recent.positionMs)
                                return@launch
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) {
                                owner.detach()?.let(model.immersivePlayback::releaseMedia)
                                player = null
                                rendered = false
                                recentStartMs = null
                                bytesBeforeReturn = null
                            }
                        }
                    }
                    // Retry a transient failure once, using catalogue details on the second attempt.
                    var attempt = 0
                    while (attempt < 2) try {
                        if (attempt > 0) delay(2_000)
                        val resume = model.immersiveHistoryFor(key)
                        val canStartFirst = card.firstEpisodeVid.isNotBlank() &&
                            (resume == null || (!resume.completed && resume.episodeId == card.firstEpisodeVid))
                        val warmed = if (attempt == 0) model.takePreloadedPreview(card, resume, quality) else null
                        val prepared = when {
                            warmed != null -> {
                                detail = warmed.first
                                warmed.second
                            }
                            attempt == 0 && canStartFirst -> {
                                if (detail == null) loadDetailForControls()
                                model.prepareFastPreviewEpisode(card, quality)
                            }
                            else -> null
                        } ?: model.preparePreviewEpisode(card, resume, quality).also { detail = it.first }.second
                        val latest = model.immersiveHistoryFor(key)
                        val episodes = detail?.episodes
                        val checkpoint = if (latest != null && episodes != null) historyResume(episodes, latest) else null
                        val expectedEpisode = when {
                            episodes != null -> episodes.getOrNull(checkpoint?.episodePosition ?: 0)?.id
                            latest == null -> card.firstEpisodeVid
                            !latest.completed -> latest.episodeId
                            else -> null
                        }
                        // A cloud sync may have selected another episode while this source was being resolved.
                        if (latest != resume && expectedEpisode != prepared.episodeId) {
                            releaseSessionAsync(prepared.session)
                            continue
                        }
                        historyAtStart = latest
                        val savedPosition = checkpoint?.positionMs ?: latest?.takeIf {
                            !it.completed && it.episodeId == prepared.episodeId
                        }?.positionMs ?: 0L
                        val feedPosition = model.recentFeedPreviews.checkpointPosition(key, ownerId, prepared.episodeId, latest)
                        val startAt = retryPosition?.takeIf { it.first == prepared.episodeId }?.second ?: feedPosition ?: savedPosition
                        val slot = try { acquireMediaSlot(context, prepared) }
                            finally { releaseSessionAsync(prepared.session) }
                        if (slot == null) {
                            attempt++
                            continue
                        }
                        if (BuildConfig.DEBUG && feedPosition != null) {
                            Log.d("FeedPreload", "checkpoint-restore card=$key episode=${prepared.episodeId} positionMs=$startAt")
                        }
                        playFromSlot(slot, startAt)
                        break
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (_: AppSource.PlaybackRejectedException) { break }
                    catch (_: Exception) {
                        attempt++
                        owner.detach()?.let(model.immersivePlayback::releaseMedia)
                        player = null
                        rendered = false
                    }
                    if (player == null) failed = true
                }
            }
        }
        onDispose {
            scope.cancel()
            owner.detach()?.let { media ->
                try {
                    if (card != null && key != null && visibleFeed == feedKey &&
                        ownerId == visibleOwner && quality == visibleQuality && lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) &&
                        rendered && media.player.playerError == null && !media.slot.handle.failed) {
                        val positionMs = media.player.currentPosition.coerceAtLeast(0L)
                        model.rememberRecentFeedPreview(card, ownerId, quality, detail, media.slot.video, positionMs,
                            historyAtStart, feed, feedKey, switchedCard = visibleKey != null && visibleKey != key)
                    }
                } finally {
                    model.immersivePlayback.releaseMedia(media)
                }
            }
        }
    }

    val current = player
    LaunchedEffect(current, defaultMuted) {
        current?.volume = if (defaultMuted) 0f else 1f
    }
    LaunchedEffect(current, ended, paused) {
        if (ended) {
            progress = 1f
            return@LaunchedEffect
        }
        while (current != null && !ended) {
            val duration = current.duration
            val pos = current.currentPosition
            if (duration > 0L && pos >= 0L) {
                progress = (pos.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
            }
            delay(250L)
        }
    }
    val currentEpisode = episodeId?.let { id ->
        detail?.episodes?.firstOrNull { it.id == id } ?: Episode(id,
            key?.let(model::immersiveHistoryFor)?.takeIf { it.episodeId == id }?.episodeIndex ?: 1, "")
    }
    return FeedPreviewUi(
        cardId = key, player = current, videoSize = pictureSize, detail = detail, episode = currentEpisode,
        rendered = rendered, failed = failed, waitingForReturnedFrame = waitingForReturnedFrame,
        paused = paused, ended = ended, holding = holding,
        progress = progress,
        toggle = {
            if (holding) { current?.setPlaybackSpeed(1f); holding = false }
            if (current != null && !ended) {
                if (current.playWhenReady) current.pause() else current.play()
                paused = !current.playWhenReady
            }
        },
        hold = { wanted ->
            if (current != null) {
                if (wanted && current.isPlaying && !ended && !holding) { current.setPlaybackSpeed(2f); holding = true }
                else if (!wanted && holding) { current.setPlaybackSpeed(1f); holding = false }
            }
        },
        positionMs = { current?.currentPosition?.coerceAtLeast(0) ?: 0 },
        takeMedia = { requestedEpisode ->
            val ready = owner.media?.takeIf {
                it.slot.video.episodeId == requestedEpisode && it.player.playerError == null &&
                    (it.player.playbackState == Player.STATE_READY || it.player.playbackState == Player.STATE_ENDED)
            }
            if (ready != null) {
                owner.detach()
                ready.player.pause()
                player = null
                holding = false
            }
            ready
        },
    )
}
