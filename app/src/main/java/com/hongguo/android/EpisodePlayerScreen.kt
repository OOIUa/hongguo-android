package com.hongguo.android

import com.hongguo.account.AccountViewModel

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.windowInsetsBottomHeight
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSessionStatus
import com.hongguo.android.danmaku.DanmakuOverlay
import com.hongguo.android.danmaku.DanmakuPrefs
import androidx.media3.common.Player
import android.widget.Toast
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
internal fun EpisodePlayerScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel? = null,
                                 active: Boolean = true, onCommentsLogin: () -> Unit = {}) {
    val detail = state.detail ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val activity = LocalActivity.current
    // Landscape hides all system bars; portrait hides ONLY the top status bar when portrait immersive is active
    // (keeping the bottom navigation bar untouched so swipe-to-next never fights system home gestures).
    val fullScreen = playerHidesSystemBars(LocalConfiguration.current.orientation)
    var portraitImmersive by rememberSaveable(state.portraitHideStatusBar) { mutableStateOf(state.portraitHideStatusBar) }
    val hideStatusBarOnly = !fullScreen && portraitImmersive
    val currentFullScreen by rememberUpdatedState(fullScreen)
    val currentHideStatusBarOnly by rememberUpdatedState(hideStatusBarOnly)
    // [active] is false while the closing player fades out: the bars and foreground state are handed back at once,
    // and taken again if the player is reopened before the fade ends.
    DisposableEffect(lifecycle, model, activity, view, active) {
        if (!active) return@DisposableEffect onDispose { }
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = controller?.isAppearanceLightStatusBars
        val lightNavigation = controller?.isAppearanceLightNavigationBars
        val barBehavior = controller?.systemBarsBehavior
        (activity as? ComponentActivity)?.applyPlayerBarStyle()
        controller?.let { applyPlayerSystemBars(it, currentFullScreen, currentHideStatusBarOnly) }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.onPlayerForeground(true)
                Lifecycle.Event.ON_RESUME -> controller?.let { applyPlayerSystemBars(it, currentFullScreen, currentHideStatusBarOnly) }
                Lifecycle.Event.ON_STOP -> model.onPlayerForeground(false)
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.onPlayerForeground(true)
        onDispose {
            lifecycle.removeObserver(observer)
            model.onPlayerForeground(false)
            controller?.let {
                it.show(WindowInsetsCompat.Type.systemBars())
                if (lightStatus != null) it.isAppearanceLightStatusBars = lightStatus
                if (lightNavigation != null) it.isAppearanceLightNavigationBars = lightNavigation
                if (barBehavior != null) it.systemBarsBehavior = barBehavior
            }
        }
    }
    LaunchedEffect(activity, view, fullScreen, hideStatusBarOnly, active) {
        if (active) activity?.window?.let {
            applyPlayerSystemBars(WindowCompat.getInsetsController(it, view), fullScreen, hideStatusBarOnly)
        }
    }
    // 全屏观看 locks the orientation; closing the player hands back whatever the app had before.
    DisposableEffect(activity, active) {
        if (!active || activity == null) return@DisposableEffect onDispose { }
        val original = activity.requestedOrientation
        onDispose { activity.requestedOrientation = original }
    }
    val cast by model.cast.state.collectAsState()
    if (cast.device != null && active) {
        val downloads by model.downloadManager.downloads.collectAsStateWithLifecycle()
        val downloaded = remember(detail.id, downloads) {
            downloads.filter { it.series.id == detail.id && it.state == DownloadState.COMPLETED }
                .mapTo(HashSet()) { it.episode.id }
        }
        SyncCastNotification(model)
        CastRemote(cast.copy(message = cast.message ?: state.playerNotice), detail, state.episodePosition, downloaded, state.offlinePlayback,
            onToggle = model.cast::toggle, onSeek = model.cast::seek,
            onEpisode = { model.playEpisode(it) }, onDisconnect = { model.cast.disconnect() })
        return
    }
    key(detail.id, state.offlinePlayback) {
        EpisodePager(
            state = state,
            model = model,
            detail = detail,
            accountModel = accountModel,
            pickingTv = cast.picker,
            active = active,
            portraitImmersive = portraitImmersive,
            onPortraitImmersiveChange = { portraitImmersive = it },
            onCommentsLogin = onCommentsLogin,
        )
    }
}

/** Landscape full screen hides both the status bar and the navigation bar. */
internal fun playerHidesSystemBars(orientation: Int): Boolean = orientation == Configuration.ORIENTATION_LANDSCAPE

private data class PagerMovement(val scrolling: Boolean, val settled: Int, val synchronizing: Int?)

private suspend fun PagerState.followLandscapeEpisodeDrag(
    startPage: Int,
    initialTranslation: Float,
    updates: ReceiveChannel<LandscapeEpisodeDrag>,
    canSelect: (Int) -> Boolean,
): Int {
    val pageSize = layoutInfo.pageSize.toFloat()
    if (pageSize <= 0f) return 0
    val minimum = if (startPage > 0) -pageSize else 0f
    val maximum = if (startPage + 1 < pageCount) pageSize else 0f
    var deferredDirection = 0
    scroll(MutatePriority.UserInput) {
        fun distance() = (currentPage - startPage + currentPageOffsetFraction) * pageSize
        fun follow(translation: Float) {
            scrollBy((-translation).coerceIn(minimum, maximum) - distance())
        }

        follow(initialTranslation)
        var target = startPage
        for (update in updates) {
            when (update) {
                is LandscapeEpisodeDrag.Move -> follow(update.translation)
                is LandscapeEpisodeDrag.Release -> {
                    follow(update.translation)
                    val candidate = startPage + update.direction
                    if (candidate in 0 until pageCount && canSelect(candidate)) target = candidate
                    else deferredDirection = update.direction
                    break
                }
                LandscapeEpisodeDrag.Cancel -> break
                is LandscapeEpisodeDrag.Start -> Unit
            }
        }
        val destination = (target - startPage) * pageSize
        val releaseDistance = distance()
        updateTargetPage(target)
        if (releaseDistance != destination) {
            animate(releaseDistance, destination, animationSpec = tween(EpisodeSlideMillis, easing = FastOutSlowInEasing)) { value, _ ->
                scrollBy(value - distance())
            }
        }
        if (currentPage != target || currentPageOffsetFraction != 0f) updateCurrentPage(target)
    }
    return deferredDirection
}

/** Scoped to one drama by EpisodePager's key. The player attaches after the slide settles. */
@Composable
internal fun rememberEpisodeLoadingAllowed(
    episodeId: String, firstFrameRendered: Boolean, playbackFailed: Boolean, pageSettled: Boolean,
): Boolean {
    var lastRenderedEpisodeId by remember { mutableStateOf<String?>(null) }
    var switchFinished by remember(episodeId) {
        mutableStateOf(lastRenderedEpisodeId == null || lastRenderedEpisodeId == episodeId)
    }
    if (firstFrameRendered && lastRenderedEpisodeId != episodeId) {
        SideEffect { lastRenderedEpisodeId = episodeId }
    }
    if (switchFinished) return true
    if (playbackFailed || (!firstFrameRendered && lastRenderedEpisodeId == episodeId)) {
        SideEffect { switchFinished = true }
        return true
    }

    // The target page must settle before its decoder attaches. After it paints its first frame,
    // Media3 can still briefly go READY -> BUFFERING as it starts playing.
    var waitingForFrameTooLong by remember(episodeId, firstFrameRendered) { mutableStateOf(false) }
    val settled by rememberUpdatedState(pageSettled)
    LaunchedEffect(episodeId, firstFrameRendered) {
        if (!firstFrameRendered) snapshotFlow { settled }.first { it }
        delay(EpisodeSwitchLoadingDelayMillis)
        if (firstFrameRendered) switchFinished = true else waitingForFrameTooLong = true
    }
    return waitingForFrameTooLong
}

private enum class PlayerPopup { SPEED, QUALITY, DANMAKU }

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EpisodePager(state: HongguoUiState, model: HongguoViewModel, detail: DramaDetail, accountModel: AccountViewModel?,
                         pickingTv: Boolean,
                         active: Boolean, portraitImmersive: Boolean, onPortraitImmersiveChange: (Boolean) -> Unit,
                         onCommentsLogin: () -> Unit) {
    if (detail.episodes.isEmpty()) return
    val selected = state.episodePosition.coerceIn(detail.episodes.indices)
    val pager = rememberPagerState(initialPage = selected, pageCount = { detail.episodes.size })
    val latestSelected = rememberUpdatedState(selected)
    val landscapeDragScope = rememberCoroutineScope()
    var landscapeDragJob by remember { mutableStateOf<Job?>(null) }
    var landscapeDragUpdates by remember { mutableStateOf<Channel<LandscapeEpisodeDrag>?>(null) }
    var scrollSyncing by remember { mutableStateOf<Int?>(null) }
    var showEpisodes by rememberSaveable(detail.id) { mutableStateOf(false) }
    var popup by rememberSaveable(detail.id) { mutableStateOf<PlayerPopup?>(null) }
    val showSpeed = popup == PlayerPopup.SPEED
    val showQuality = popup == PlayerPopup.QUALITY
    val showDanmaku = popup == PlayerPopup.DANMAKU
    var showComments by rememberSaveable(detail.id) { mutableStateOf(false) }
    val dismissComments = { showComments = false }
    var showMore by rememberSaveable(detail.id) { mutableStateOf(false) }
    var showDownloadPicker by rememberSaveable(detail.id) { mutableStateOf(false) }
    var moreSubview by rememberSaveable(detail.id) { mutableStateOf(PlayerMoreSubview.MAIN) }
    val allDownloads by model.downloadManager.downloads.collectAsStateWithLifecycle()
    val downloadedEpisodeIds = remember(detail.id, allDownloads) {
        allDownloads.filter { it.series.id == detail.id && it.state == DownloadState.COMPLETED }
            .mapTo(HashSet()) { it.episode.id }
    }
    val latestDownloadedEpisodeIds = rememberUpdatedState(downloadedEpisodeIds)
    var doubleSpeedHeld by remember(state.video?.requestId) { mutableStateOf(false) }
    var seeking by remember(state.video?.requestId) { mutableStateOf(false) }
    var seekFraction by remember(state.video?.requestId) { mutableStateOf<Float?>(null) }
    // 清屏: only the picture remains until a tap, an inward pinch or back brings the controls back.
    var cleanScreen by rememberSaveable(detail.id) { mutableStateOf(false) }
    // Where a sideways drag across the picture began; non-null while that drag moves the progress.
    var dragSeekFrom by remember(state.video?.requestId) { mutableStateOf<Long?>(null) }
    val brightnessController = rememberPlayerBrightnessController(active)
    val volumeController = rememberPlayerVolumeController()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    // Full screen: the drama's details beside the title instead of leaving the player for its page.
    var showInfo by rememberSaveable(detail.id, landscape) { mutableStateOf(false) }
    var levelControl by remember(detail.id, landscape) { mutableStateOf<PlayerLevelControl?>(null) }
    var holdingLevelControl by remember(detail.id, landscape) { mutableStateOf<PlayerLevelControl?>(null) }
    var levelPressCount by remember(detail.id, landscape) { mutableIntStateOf(0) }
    var controlLevel by remember { mutableFloatStateOf(0f) }
    val gestureDensity = LocalDensity.current
    val maxVerticalGestureSpanPx = remember(gestureDensity) { with(gestureDensity) { 360.dp.toPx() } }
    var gestureHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var renderedGestureHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var verticalGestureActive by remember { mutableStateOf(false) }
    var verticalGestureStart by remember { mutableStateOf(0f) }
    var gestureHudToken by remember { mutableIntStateOf(0) }
    if (gestureHud != null) renderedGestureHud = gestureHud

    // Only finger drags move the surface. A picker jump must not slide the last frame
    // off screen or show intermediate pages while the new episode prepares.
    LaunchedEffect(selected, detail.id, state.episodeTransitionToken) {
        if (landscapeDragJob != null || pager.currentPage != selected || pager.settledPage != selected) {
            scrollSyncing = selected
            try {
                landscapeDragJob?.cancelAndJoin()
                pager.scrollToPage(selected)
            } finally {
                scrollSyncing = null
            }
        }
    }
    LaunchedEffect(pager, detail.id, landscape) {
        if (landscape) return@LaunchedEffect
        var userScrollArmed = false
        snapshotFlow { PagerMovement(pager.isScrollInProgress, pager.settledPage, scrollSyncing) }.collect { movement ->
            if (movement.scrolling && movement.synchronizing == null) userScrollArmed = true
            if (!movement.scrolling && userScrollArmed) {
                userScrollArmed = false
                if (movement.synchronizing == null && movement.settled != latestSelected.value)
                    model.playEpisode(movement.settled)
            }
        }
    }

    // The current episode stays attached while the user drags, so its picture slides away with the page instead of
    // vanishing at drag start. Automatic sequential transitions stay attached continuously without waiting on a slide.
    val selectedEpisodeId = detail.episodes[selected].id
    val surfaceHosted = LocalImmersiveSurfaceHosted.current
    val surfaceHandoff = model.immersivePlayback
    val sharedSurface = remember(surfaceHosted, surfaceHandoff, detail.id) {
        surfaceHosted && surfaceHandoff.isSurfaceRoute(detail.id)
    }
    val selectedPageSettled = state.lastTransitionAutomatic || pager.settledPage == selected
    val activeVideo = state.video?.takeIf { selectedPageSettled && it.episodeId == selectedEpisodeId }
    // A temporary drag disables the owner without discarding this request's pause/resume intent.
    val playerPanelOpen = showEpisodes || popup != null || (landscape && showInfo) || showComments || showMore || showDownloadPicker || pickingTv
    val sheetOpen = playerPanelOpen || levelControl != null
    val holdActive = doubleSpeedHeld && activeVideo != null && !sheetOpen
    // 长按下滑锁定会话倍速，再次下滑解除。
    val speedLocked = state.sessionPlaybackSpeed != null
    val holdSpeed = state.holdPlaybackSpeed
    var speedPreview by remember(detail.id) { mutableStateOf<Float?>(null) }
    val onPreviewSpeed: (Float?) -> Unit = { speedPreview = it }
    val currentSpeed = speedPreview ?: state.effectivePlaybackSpeed
    val speedLabel = playbackSpeedLabel(currentSpeed)
    var lockHint by remember(detail.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(lockHint) {
        if (lockHint != null) {
            delay(1_600L)
            lockHint = null
        }
    }
    val playback = rememberVideoPlayback(
        video = activeVideo,
        initialPositionMs = state.resumePositionMs,
        initialPlayWhenReady = state.resumePlayWhenReady,
        model = model,
        enabled = active,
        playbackSpeed = if (holdActive) holdSpeed else currentSpeed,
        queuedNextVideo = if (activeVideo != null) state.queuedNextVideo else null,
        autoPlayNext = state.autoPlayNext && !state.sleepTimer.blocksAutoAdvance,
        keepAliveInBackground = state.backgroundPlayback,
        seeking = seeking,
    )
    val toggleSpeedLock: () -> Boolean = {
        if (active && doubleSpeedHeld && !sheetOpen && activeVideo != null &&
            playback.player?.isPlaying == true && model.state.value.video?.requestId == activeVideo.requestId
        ) {
            model.togglePlaybackSpeedLock(activeVideo.requestId)
            doubleSpeedHeld = false
            lockHint = if (speedLocked) "已取消倍速锁定" else "已锁定 ${playbackSpeedLabel(holdSpeed)}"
            true
        } else false
    }
    val onCast = {
        if (activeVideo != null && state.playbackError == null) model.cast.search()
        else model.showPlayerNotice("请等待剧集准备好再投屏")
    }
    if (active && pickingTv) {
        val picker by model.cast.state.collectAsState()
        CastPicker(picker, onSelect = { device ->
            if (activeVideo != null && playback.matchesRequest(activeVideo.requestId)) {
                val start = if (playback.ended) 0L else playback.player?.currentPosition ?: playback.positionMs
                model.castTo(device, activeVideo.requestId, start, playback.durationMs)
            } else {
                model.cast.dismissPicker()
                model.showPlayerNotice("请等待剧集准备好再投屏")
            }
        }, onRefresh = model.cast::search, onDismiss = model.cast::dismissPicker)
    }
    val loadingAllowed = rememberEpisodeLoadingAllowed(
        episodeId = selectedEpisodeId,
        firstFrameRendered = state.firstFrameRendered && state.video?.episodeId == selectedEpisodeId,
        playbackFailed = state.playbackError != null,
        pageSettled = selectedPageSettled && !pager.isScrollInProgress,
    )
    var keepCleanOnPause by remember(activeVideo?.requestId, landscape) { mutableStateOf(false) }
    val togglePlayback = {
        playback.player?.let {
            if (it.playbackState == Player.STATE_ENDED) { it.seekTo(0); it.play() }
            else if (it.playWhenReady) it.pause() else it.play()
        }
        Unit
    }
    val togglePlaybackFromVideo = {
        keepCleanOnPause = landscape && cleanScreen &&
            playback.player?.let { it.playWhenReady && it.playbackState != Player.STATE_ENDED } == true
        togglePlayback()
    }
    // As in the official app: drag sideways across the picture to move the progress, the time shows in the middle,
    // and the jump happens on release. It shares the seek bar's state, so the bar follows and the pager stays still.
    val seekDrag: (SeekDragPhase, Float) -> Boolean = drag@{ phase, fraction ->
        val duration = playback.durationMs
        when (phase) {
            SeekDragPhase.START -> {
                val player = playback.player ?: return@drag false
                if (activeVideo == null || seeking || !state.firstFrameRendered || duration <= 0 || state.playbackError != null)
                    return@drag false
                dragSeekFrom = player.currentPosition
                seeking = true
                seekFraction = (player.currentPosition.toFloat() / duration).coerceIn(0f, 1f)
                true
            }
            SeekDragPhase.MOVE -> {
                val from = dragSeekFrom ?: return@drag false
                dragSeekTarget(from, duration, fraction)?.let { seekFraction = it.toFloat() / duration }
                true
            }
            SeekDragPhase.END, SeekDragPhase.CANCEL -> {
                val from = dragSeekFrom
                val video = activeVideo
                val target = if (phase == SeekDragPhase.END && from != null) dragSeekTarget(from, duration, fraction) else null
                if (target != null && video != null && kotlin.math.abs(target - from!!) > 200) {
                    playback.player?.seekTo(target)
                    model.savePosition(video.episodeId, target, video.requestId, duration)
                }
                dragSeekFrom = null
                seeking = false
                seekFraction = null
                true
            }
        }
    }
    val activity = LocalActivity.current
    val context = LocalContext.current
    var lockRequested by rememberSaveable(detail.id, landscape) { mutableStateOf(false) }
    val touchLocked = landscape && lockRequested
    val pip = rememberPlayerPictureInPicture(
        autoEnterEnabled = state.autoPictureInPicture && !state.backgroundPlayback && active && activeVideo != null && !sheetOpen,
        playing = playback.isPlaying, videoWidth = playback.videoWidth, videoHeight = playback.videoHeight,
        onTogglePlay = togglePlayback)
    // The small window shows only the picture.
    val inPip = pip.active
    SyncEpisodeBackgroundPlayback(model, active, playback, pager.isScrollInProgress && scrollSyncing == null, togglePlayback)
    val controlsTimeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        FullScreenControlsMillis, containsIcons = true, containsText = true, containsControls = true,
    ) ?: FullScreenControlsMillis
    val chromeHidden = cleanScreen || holdActive || inPip || touchLocked || showComments
    val levelControlsVisible = landscape && active && !chromeHidden && !playerPanelOpen && !seeking && !verticalGestureActive
    LaunchedEffect(levelControlsVisible) {
        if (!levelControlsVisible) {
            levelControl = null
            holdingLevelControl = null
            levelPressCount = 0
        }
    }
    BackHandler(enabled = cleanScreen || (!landscape && portraitImmersive && !state.portraitHideStatusBar)) {
        if (cleanScreen) {
            cleanScreen = false
            if (!landscape && portraitImmersive && !state.portraitHideStatusBar) {
                onPortraitImmersiveChange(false)
                model.showPlayerNotice("已退出竖屏沉浸")
            }
        } else {
            onPortraitImmersiveChange(false)
            model.showPlayerNotice("已退出竖屏沉浸")
        }
    }
    val onPlayerBack: () -> Unit = {
        if (landscape && backReturnsToPortrait(activity?.requestedOrientation)) {
            activity?.requestPlayerFullScreen(false)
        } else {
            model.closePlayer()
        }
    }
    BackHandler(enabled = active && landscape && !touchLocked, onBack = onPlayerBack)
    BackHandler(enabled = active && showComments && !inPip, onBack = dismissComments)
    BackHandler(enabled = active && levelControl != null) { levelControl = null }
    LaunchedEffect(landscape) { cleanScreen = false }
    LaunchedEffect(landscape, touchLocked, sheetOpen, inPip) {
        if (!landscape || touchLocked || sheetOpen || inPip) {
            verticalGestureActive = false
            gestureHud = null
        }
    }
    LaunchedEffect(verticalGestureActive, gestureHudToken) {
        if (!verticalGestureActive && gestureHud != null) {
            delay(750)
            gestureHud = null
        }
    }
    // In full screen the controls step aside after a few seconds of playback.
    val levelButtonPressing = levelPressCount > 0
    LaunchedEffect(landscape, cleanScreen, playback.isPlaying, seeking, verticalGestureActive, sheetOpen, levelButtonPressing, touchLocked, controlsTimeout) {
        if (landscape && !touchLocked && !cleanScreen && playback.isPlaying && !seeking && !verticalGestureActive && !sheetOpen && !levelButtonPressing) {
            delay(controlsTimeout)
            cleanScreen = true
        }
    }
    // Anything the viewer has to act on brings the controls back: an error, a pause they did not ask for, or an
    // ending with nothing playing next. Pinching while already paused stays clean, since this only runs on a change.
    val endedForGood = playback.ended && !(state.autoPlayNext && selected + 1 < detail.episodes.size)
    LaunchedEffect(playback.playWhenReady, endedForGood, state.playbackError) {
        if ((!playback.playWhenReady && !keepCleanOnPause) || endedForGood || state.playbackError != null) cleanScreen = false
        keepCleanOnPause = false
    }
    // 暂停与切集保留锁定，退出播放器时由 ViewModel 清理。
    LaunchedEffect(activeVideo?.requestId, playback.playWhenReady, playback.ended, sheetOpen) {
        if (activeVideo == null || !playback.playWhenReady || playback.ended || sheetOpen) doubleSpeedHeld = false
    }
    // Pause while a swipe is in progress (the episode must not end and autoplay mid-drag); a swipe that comes back to
    // the same episode resumes it, a swipe to another episode leaves the release to the settled page change.
    // The hold starts on the drag's first event (not a frame later) and never changes the user's pause intent.
    val hold = rememberUpdatedState(playback.holdForGesture)
    val landscapeEpisodeDrag: (LandscapeEpisodeDrag) -> Boolean = drag@{ event ->
        if (event !is LandscapeEpisodeDrag.Start) {
            return@drag landscapeDragUpdates?.trySend(event)?.isSuccess == true
        }
        if (!active || !landscape || touchLocked || sheetOpen || inPip || seeking || doubleSpeedHeld ||
            scrollSyncing != null || pager.isScrollInProgress || landscapeDragUpdates != null || pager.currentPage != selected
        ) return@drag false

        val updates = Channel<LandscapeEpisodeDrag>(Channel.CONFLATED)
        landscapeDragUpdates = updates
        hold.value(true)
        landscapeDragJob = landscapeDragScope.launch {
            try {
                val deferredDirection = pager.followLandscapeEpisodeDrag(selected, event.translation, updates) { page ->
                    !state.offlinePlayback || detail.episodes[page].id in latestDownloadedEpisodeIds.value
                }
                if (pager.settledPage != selected) model.playEpisode(pager.settledPage)
                else if (state.offlinePlayback) {
                    // Keep offline skipping and end-of-list notices when the adjacent episode is unavailable.
                    if (deferredDirection > 0) model.nextEpisode()
                    else if (deferredDirection < 0) model.previousEpisode()
                }
            } finally {
                updates.close()
                landscapeDragUpdates = null
                landscapeDragJob = null
                if (pager.settledPage == latestSelected.value) hold.value(false)
            }
        }
        true
    }
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) hold.value(true) }
    }
    val dragging = pager.isScrollInProgress && scrollSyncing == null
    LaunchedEffect(dragging, playback.player) {
        if (playback.player == null) return@LaunchedEffect
        if (dragging) hold.value(true)
        else if (pager.settledPage == latestSelected.value) hold.value(false)
    }
    // The shared preview may already have painted a frame before we receive the first request.
    val adoptedPicture = remember(detail.id) { sharedSurface && surfaceHandoff.surfaceHasFrame }
    var openingRequestId by remember(detail.id) { mutableStateOf(state.video?.requestId) }
    if (openingRequestId == null && state.video != null) openingRequestId = state.video.requestId
    val showingAdoptedPicture = adoptedPicture && openingRequestId == state.video?.requestId
    var previousEpisodeId by remember { mutableStateOf(selectedEpisodeId) }
    val changedEpisode = remember(selectedEpisodeId, state.episodeTransitionToken) { previousEpisodeId != selectedEpisodeId }
    var hasPicture by remember { mutableStateOf(adoptedPicture) }
    val frameReady = state.firstFrameRendered && state.video?.episodeId == selectedEpisodeId
    val failed = state.playbackError != null
    SideEffect {
        previousEpisodeId = selectedEpisodeId
        if (failed) hasPicture = false else if (frameReady) hasPicture = true
    }
    val waitingForEpisode = changedEpisode && !frameReady && !failed
    val switching = dragging || waitingForEpisode
    val keepPicture = showingAdoptedPicture || (hasPicture && (changedEpisode || state.lastTransitionAutomatic))
    val showBlackCover = failed || (!frameReady && !keepPicture)
    val pictureCover = animateFloatAsState(
        targetValue = if (showBlackCover) 1f else 0f,
        animationSpec = tween(if (showBlackCover || state.lastTransitionAutomatic) 0 else 240),
        label = "first_frame_fade",
    )
    // Pin the picture to the visible page for the frame before scrollToPage catches up.
    val videoPage = if (dragging) selected else pager.currentPage
    val view = LocalView.current
    // A sheet owns another window and can reveal system bars or change their icons without resuming the Activity.
    // Orientation and portrait immersive changes are applied by EpisodePlayerScreen.
    var wasSheetOpen by remember(activity, view, active) { mutableStateOf(false) }
    LaunchedEffect(sheetOpen, activity, view, active) {
        val sheetClosed = wasSheetOpen && !sheetOpen
        wasSheetOpen = sheetOpen
        if (active && sheetClosed) activity?.window?.let {
            applyPlayerSystemBars(WindowCompat.getInsetsController(it, view), landscape, !landscape && portraitImmersive)
        }
    }
    val visibleIndex = (if (state.lastTransitionAutomatic && !pager.isScrollInProgress) selected else pager.currentPage)
        .coerceIn(detail.episodes.indices)
    val visibleEpisode = detail.episodes[visibleIndex]
    val favorite = state.chaseFavorites.any { it.entry.card.id == detail.id }
    val following = state.following.firstOrNull { it.card.id == detail.id }
    val toggleFollowing: (() -> Unit)? = if (active && state.followingReady) {
        { model.toggleFollowing(detail) }
    } else null
    val seasons: @Composable () -> Unit = {
        if (accountModel != null) {
            SeasonSelector(detail, state, accountModel) { work ->
                showEpisodes = false
                model.playSeason(detail.id, work)
            }
        }
    }
    val cloudState = accountModel?.state?.collectAsStateWithLifecycle()?.value
    LaunchedEffect(active, cloudState?.message) {
        val msg = cloudState?.message ?: return@LaunchedEffect
        if (active) {
            accountModel.consumeMessage()
            model.showPlayerNotice(msg)
        }
    }
    val favoriteBusy = cloudState?.favoriteBusyIds?.contains(detail.id) == true
    val anyFavorite = favorite || (cloudState?.let { account ->
        account.sessionStatus == AccountSessionStatus.LOGGED_IN && account.favorites.any { it.card.id == detail.id }
    } == true)
    val card = state.selectedCard ?: DramaCard(detail.id, detail.title, detail.cover, detail.episodes.size, detail.summary)
    var playerOrigin by remember { mutableStateOf(Offset.Zero) }
    var pagerHeightPx by remember { mutableIntStateOf(0) }
    val landscapeVerticalDrag: (LandscapeGestureKind, LandscapeDragPhase, Float) -> Boolean = vertical@{ kind, phase, totalDy ->
        if (!landscape || touchLocked || sheetOpen || inPip) return@vertical false
        when (phase) {
            LandscapeDragPhase.START -> {
                if (seeking || doubleSpeedHeld) return@vertical false
                val start = when (kind) {
                    LandscapeGestureKind.BRIGHTNESS -> brightnessController.readLevel()
                    LandscapeGestureKind.VOLUME -> volumeController.readLevel()
                    LandscapeGestureKind.HORIZONTAL_SEEK, LandscapeGestureKind.SWITCH_EPISODE -> return@vertical false
                }
                verticalGestureStart = start
                verticalGestureActive = true
                gestureHud = kind to start
                true
            }
            LandscapeDragPhase.MOVE -> {
                if (!verticalGestureActive) return@vertical false
                val next = adjustedVerticalGestureLevel(
                    startLevel = verticalGestureStart,
                    totalDy = totalDy,
                    containerHeight = pagerHeightPx.coerceAtLeast(1).toFloat(),
                    maxSpanPx = maxVerticalGestureSpanPx,
                )
                val applied = when (kind) {
                    LandscapeGestureKind.BRIGHTNESS -> brightnessController.applyLevel(next)
                    LandscapeGestureKind.VOLUME -> volumeController.applyLevel(next)
                    LandscapeGestureKind.HORIZONTAL_SEEK, LandscapeGestureKind.SWITCH_EPISODE -> return@vertical false
                }
                gestureHud = kind to applied
                true
            }
            LandscapeDragPhase.END, LandscapeDragPhase.CANCEL -> {
                verticalGestureActive = false
                gestureHudToken++
                true
            }
        }
    }
    // All three popups share the top edge of the seek bar, leaving the timeline visible.
    var controlsAnchor by remember(landscape) { mutableStateOf<Rect?>(null) }
    var qualityAnchor by remember(landscape) { mutableStateOf<Rect?>(null) }
    val seekAnchor = Modifier.onGloballyPositioned { controlsAnchor = it.boundsInRoot() }
    var pendingQualityNotice by remember(detail.id) { mutableStateOf<Pair<Long, String>?>(null) }
    LaunchedEffect(activeVideo?.requestId) {
        val pending = pendingQualityNotice ?: return@LaunchedEffect
        val video = activeVideo ?: return@LaunchedEffect
        if (video.requestId != pending.first) {
            pendingQualityNotice = null
            qualityFallbackNotice(pending.second, video.qualityLabel)?.let {
                Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val applyQualitySelection: (String) -> Unit = { quality ->
        if (quality != state.playbackQuality) {
            val player = playback.player.takeIf { activeVideo != null }
            val ended = player?.playbackState == Player.STATE_ENDED
            val positionMs = when {
                player == null -> -1L
                ended -> 0L
                else -> player.currentPosition
            }
            val playWhenReady = when {
                player == null -> state.resumePlayWhenReady
                ended -> true
                else -> player.playWhenReady
            }
            pendingQualityNotice = if (quality.isNotEmpty()) (activeVideo?.requestId ?: -1L) to quality else null
            model.setPlaybackQuality(quality, positionMs, playWhenReady)
        }
    }
    val quickControls: @Composable (Boolean) -> Unit = { compact ->
        if (!state.offlinePlayback) {
            DanmakuControl(
                enabled = state.danmaku.enabled, settingsOpen = showDanmaku,
                onToggle = { model.setDanmakuEnabled(!state.danmaku.enabled) },
                onSettings = { popup = if (showDanmaku) null else PlayerPopup.DANMAKU },
            )
            Spacer(Modifier.width(1.dp).height(17.dp).background(Color.White.copy(alpha = .21f)))
            val currentQuality = playbackQualityLabel(state.playbackQuality)
            val tint = if (showQuality) PlayerOverlayAccent else Color.White
            Row(
                Modifier.height(44.dp).widthIn(min = if (compact) 64.dp else 78.dp)
                    .playerControlBackground(showQuality)
                    .testTag("player_quality")
                    .onGloballyPositioned { qualityAnchor = it.boundsInRoot() }
                    .clickable { popup = if (showQuality) null else PlayerPopup.QUALITY }
                    .semantics { contentDescription = "清晰度，当前$currentQuality" }
                    .padding(horizontal = if (compact) 3.dp else 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(if (state.playbackQuality.isEmpty()) "清晰度" else currentQuality.uppercase(),
                    color = tint, fontSize = if (compact) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Icon(AppIcons.ExpandLess, null, tint = tint, modifier = Modifier.size(16.dp))
            }
        }
        Box(
            Modifier.height(44.dp).widthIn(min = if (compact) 52.dp else 94.dp)
                .playerControlBackground(showSpeed)
                .testTag("player_speed")
                .clickable(onClickLabel = "播放速度") { popup = if (showSpeed) null else PlayerPopup.SPEED }
                .semantics { contentDescription = "播放速度，当前$speedLabel" }
                .padding(horizontal = if (compact) 5.dp else 7.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(if (compact) speedLabel else "倍速 $speedLabel", color = if (showSpeed) PlayerOverlayAccent else Color.White,
                fontSize = if (compact) 13.sp else 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }

    EpisodePlayerLayout(
        commentsVisible = showComments && active && !inPip,
        landscape = landscape,
        transparentVideoStage = sharedSurface,
        onDismissComments = dismissComments,
        modifier = Modifier.clipToBounds().testTag("player_video_stage")
            .onGloballyPositioned {
                playerOrigin = it.positionInRoot()
                pagerHeightPx = it.size.height
            }
            .playerPinch(active && !sheetOpen && !landscape && !inPip) { expand ->
                if (expand) {
                    val entering = !portraitImmersive || !cleanScreen
                    onPortraitImmersiveChange(true)
                    cleanScreen = true
                    if (entering) model.showPlayerNotice("已进入竖屏沉浸，双指捏合退出")
                } else {
                    val wasImmersive = portraitImmersive
                    onPortraitImmersiveChange(false)
                    cleanScreen = false
                    if (wasImmersive) model.showPlayerNotice("已退出竖屏沉浸")
                }
            },
        drawer = { drawerModifier ->
            val episode = detail.episodes[selected]
            val commentAccount by model.episodeCommentAccount.collectAsStateWithLifecycle()
            val owner = model.episodeCommentOwner.takeIf { commentAccount.sessionStatus == AccountSessionStatus.LOGGED_IN }
            EpisodeCommentsDrawer(
                seriesId = detail.id,
                episodeId = episode.id,
                episodeNumber = episode.index,
                accountKey = owner,
                onLogin = onCommentsLogin,
                onDismiss = dismissComments,
                side = landscape,
                modifier = drawerModifier,
                loadPage = { cursor -> model.loadEpisodeComments(detail.id, episode.id, cursor, expectedOwner = owner) },
                sendComment = { text -> model.sendEpisodeComment(detail.id, episode.id, text, expectedOwner = owner) },
            )
        },
    ) { resizingForComments ->
        // Keep the whole frame visible in the reduced comment and picture-in-picture windows.
        val aspectMode = if (inPip || resizingForComments) PlayerAspectMode.FIT else state.playerAspectMode
        // One persistent surface across the drama; moves with the active page during manual drags and stays
        // completely untouched during automatic sequential连播.
        if (playback.player != null) {
            val shouldTrackViewport = sharedSurface && active &&
                (resizingForComments || pager.isScrollInProgress || pager.currentPage != videoPage)
            if (sharedSurface && active && !shouldTrackViewport) {
                SideEffect { surfaceHandoff.updateSurfaceViewport(playback.player, null, aspectMode) }
            }
            val placement = Modifier.fillMaxSize().offset {
                val offsetPages = if (dragging) (videoPage - pager.currentPage) - pager.currentPageOffsetFraction else 0f
                val y = if (pagerHeightPx > 0) (offsetPages * pagerHeightPx).roundToInt() else 0
                IntOffset(0, y)
            }.then(if (shouldTrackViewport) Modifier.onGloballyPositioned { coordinates ->
                val topLeft = coordinates.positionInRoot()
                val bottomRight = coordinates.localToRoot(Offset(coordinates.size.width.toFloat(), coordinates.size.height.toFloat()))
                surfaceHandoff.updateSurfaceViewport(playback.player, Rect(topLeft, bottomRight), aspectMode)
            } else Modifier)
            Box(placement) {
                if (!sharedSurface) VideoSurface(playback, Modifier.fillMaxSize(), keepContentOnReset = true, aspectMode = aspectMode)
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pictureCover.value }.background(Color.Black))
            }
        }
        // Keep landscape touch coordinates fixed while the pager carries the active picture away.
        val landscapeInteraction = landscape && !showComments && !touchLocked && activeVideo != null && playback.player != null
        PlayerInteractionLayer(
            modifier = if (landscapeInteraction) Modifier.testTag("player_toggle") else Modifier,
            available = landscapeInteraction,
            enabled = active && !sheetOpen && !inPip,
            onTap = { cleanScreen = !cleanScreen },
            onDoubleTap = { togglePlaybackFromVideo() },
            onHoldSpeedChange = { holding -> doubleSpeedHeld = holding && playback.isPlaying && !sheetOpen },
            onHoldSwipeDown = toggleSpeedLock,
            tapLabel = if (playback.playWhenReady && !playback.ended) "暂停" else "播放",
            onAccessibilityClick = togglePlaybackFromVideo,
            accessibilityActions = listOf(
                (if (cleanScreen) "显示控制栏" else "隐藏控制栏") to { cleanScreen = !cleanScreen },
            ),
            onSeekDrag = seekDrag,
            landscapeGestures = state.playerGestures,
            onLandscapeVerticalDrag = landscapeVerticalDrag,
            onLandscapeEpisodeDrag = landscapeEpisodeDrag,
        ) {
            VerticalPager(state = pager, modifier = Modifier.fillMaxSize().testTag("episode_pager"),
                key = { detail.episodes[it].id }, beyondViewportPageCount = 1,
                userScrollEnabled = active && scrollSyncing == null && !sheetOpen && !seeking &&
                    !landscape && !inPip) { page ->
                val isVideoPage = page == videoPage
                Box(Modifier.fillMaxSize().then(if (isVideoPage) Modifier else Modifier.background(Color.Black))
                    .testTag("episode_page_$page"), Alignment.Center) {
                    if (isVideoPage && activeVideo != null && playback.player != null) {
                        // 弹幕在画面之上、透明交互层之下：开关和设置都不影响单击、双击与横滑手势。
                        // 位置只跟顶栏和状态栏有关，竖屏从标题下方开始，横屏贴顶部，底部信息区不受影响。
                        if (!state.offlinePlayback && state.danmaku.enabled && !inPip) {
                            // 弹幕带按页面高度取占比，从顶栏下方开始铺：竖屏放横向视频时上方是黑边，
                            // 弹幕就落在这块空区里，不会被框进画面里一条窄带；横屏无顶栏，直接贴顶。
                            BoxWithConstraints(Modifier.fillMaxSize()) {
                                // 播放页是满屏绘制（含状态栏区域），顶栏「第 N 集 / 共 M 集」大约占到 88dp，
                                // 弹幕带从它下方起步：竖屏横向视频时正好落进上方黑边里，竖屏竖视频则贴着标题下方。
                                val headerPad = when {
                                    landscape -> 5.dp
                                    showComments -> WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding() + 5.dp
                                    else -> 80.dp
                                }
                                // 竖屏底部改为红果极简选集条 + 细进度条 + 剧名，留白收紧至 112dp。
                                val footerPad = if (landscape || showComments) 0.dp else 112.dp
                                val bandHeight = ((maxHeight - headerPad - footerPad) *
                                    DanmakuPrefs.coverageFraction(state.danmaku.coverage)).coerceAtLeast(0.dp)
                                if (bandHeight > 0.dp) {
                                    // 行距固定，最后一行可能多顶出半行，所以视图要比带子再高 0.6 行，
                                    // 否则多出来的那一行会被自身边界裁掉；多出的部分透明、不挡操作。
                                    val density = LocalDensity.current
                                    val bandPx = with(density) { bandHeight.toPx() }
                                    val slackPx = with(density) {
                                        (18.dp * DanmakuPrefs.fontScale(state.danmaku.font)).toPx() * 0.8f
                                    }
                                    DanmakuOverlay(seriesId = detail.id, episodeId = detail.episodes[selected].id,
                                        durationMs = playback.durationMs, player = playback.player, settings = state.danmaku,
                                        bandHeightPx = bandPx,
                                        modifier = Modifier.fillMaxWidth()
                                            .height(with(density) { (bandPx + slackPx).toDp() })
                                            .align(Alignment.TopCenter).offset(y = headerPad))
                                }
                            }
                        }
                        // Normal portrait swipes belong to the pager. Hold first to scrub the picture.
                        if (!landscape && !showComments && !touchLocked) PlayerInteractionLayer(modifier = Modifier.fillMaxSize().testTag("player_toggle"),
                            enabled = !sheetOpen && !inPip, onTap = { cleanScreen = !cleanScreen },
                            onDoubleTap = { togglePlaybackFromVideo() },
                            onHoldSpeedChange = { holding ->
                                // Holding a paused video must not resume it or change the saved speed.
                                doubleSpeedHeld = holding && playback.isPlaying && !sheetOpen
                            },
                            onHoldSwipeDown = toggleSpeedLock,
                            tapLabel = if (playback.playWhenReady && !playback.ended) "暂停" else "播放",
                            onAccessibilityClick = togglePlaybackFromVideo,
                            accessibilityActions = listOf(
                                (if (cleanScreen) "显示控制栏" else "隐藏控制栏") to { cleanScreen = !cleanScreen },
                            ), onSeekDrag = seekDrag)
                        // A drag starting on this button must still reach the parent episode pager.
                        if (!landscape && !chromeHidden && popup == null && state.firstFrameRendered && state.playbackError == null &&
                            !pager.isScrollInProgress && isLandscapeVideo(playback.videoWidth, playback.videoHeight)
                        ) BoxWithConstraints(Modifier.fillMaxSize()) {
                            val top = fullScreenButtonTop(maxWidth.value, maxHeight.value, playback.videoWidth, playback.videoHeight, 14f)
                            FullScreenWatchButton(onClick = { activity?.requestPlayerFullScreen(true) },
                                overPicture = aspectMode == PlayerAspectMode.ZOOM,
                                modifier = Modifier.align(Alignment.TopCenter).padding(top = top.dp))
                        }
                    }
                    when {
                        // The small window shows only the picture, or a small spinner while the next one loads.
                        inPip -> if (isVideoPage && loadingAllowed && (state.preparing || playback.player == null || (playback.isBuffering && playback.playWhenReady)))
                            CircularProgressIndicator(Modifier.size(24.dp), color = Color.White, strokeWidth = 2.dp)
                        // While dragging, the incoming page has no decoder yet. Once settled, keep
                        // the previous frame and delay the spinner for fast switches.
                        !isVideoPage -> if (dragging) EpisodePlaceholder(detail.episodes[page].index)
                        waitingForEpisode -> if (loadingAllowed) EpisodePlaceholder(detail.episodes[page].index)
                        dragging || seeking -> Unit
                        // Only the picture while it can show; loading with no picture and errors still appear.
                        chromeHidden && !state.preparing && activeVideo != null && playback.player != null && state.playbackError == null -> Unit
                        state.playbackError != null -> Column(Modifier.padding(horizontal = 34.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            Text(state.playbackError, color = Color.White, fontSize = 14.sp, lineHeight = 23.sp,
                                modifier = Modifier.testTag("media_status"))
                            if (!touchLocked) Button(onClick = model::retryPlayback, modifier = Modifier.testTag("retry_playback"), shape = RoundedCornerShape(13.dp)) { Text("重新播放") }
                        }
                        state.preparing || (activeVideo != null && playback.player == null) || (playback.isBuffering && playback.playWhenReady) -> if (loadingAllowed) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                                CircularProgressIndicator(Modifier.size(32.dp), color = Color.White, strokeWidth = 2.dp)
                                val loadingText = when {
                                    state.preparing && state.offlinePlayback -> "正在读取下载文件"
                                    state.preparing -> preparationLabel(state.preparationStage)
                                    else -> "正在缓冲"
                                }
                                Text(loadingText, color = Color.White.copy(alpha = .85f), fontSize = 12.sp,
                                    modifier = Modifier.testTag("media_status"))
                                if (state.preparing && !touchLocked) TextButton(onClick = model::closePlayer) { Text(if (state.playerReturnsToDetail) "返回详情" else "返回", color = Color.White.copy(alpha = .75f)) }
                            }
                        }
                        popup == null && activeVideo != null && playback.player != null && (!playback.playWhenReady || playback.ended) -> {
                            IconButton(onClick = togglePlayback, modifier = Modifier.size(84.dp).testTag("player_resume")
                                .semantics { contentDescription = if (playback.ended) "重新播放" else "继续播放" }) {
                                RoundedPlayIcon(size = 64.dp)
                            }
                        }
                    }
                }
            }
        }

        val dragFrom = dragSeekFrom
        val dragFraction = seekFraction
        if (dragFrom != null && dragFraction != null && playback.durationMs > 0) {
            val target = (playback.durationMs * dragFraction).toLong()
            SeekDragBadge(target, playback.durationMs, target - dragFrom, Modifier.align(Alignment.Center))
        }
        AnimatedVisibility(
            visible = gestureHud != null && landscape && !touchLocked && !inPip && dragFrom == null,
            modifier = Modifier.align(Alignment.Center),
            enter = fadeIn(tween(120)),
            exit = fadeOut(tween(180)),
        ) {
            renderedGestureHud?.let { (kind, level) -> PlayerGestureHud(kind, level) }
        }
        // 长按期间常驻气泡，锁定切换时短暂提示。
        AnimatedVisibility(
            (doubleSpeedHeld || lockHint != null) && activeVideo != null && !sheetOpen,
            Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
            enter = fadeIn(tween(180)), exit = fadeOut(tween(180)),
        ) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .5f))
                .padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.FastForward, null, Modifier.size(16.dp), tint = Color.White)
                val label = when {
                    doubleSpeedHeld && speedLocked -> "已锁定 ${playbackSpeedLabel(holdSpeed)}，下滑解除"
                    doubleSpeedHeld -> "${playbackSpeedLabel(holdSpeed)} 临时加速中 · 下滑锁定"
                    else -> lockHint.orEmpty()
                }
                val seekHint = if (doubleSpeedHeld && !landscape) " · 横滑调进度" else ""
                Text(" $label$seekHint", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        val noticeText = state.playerNotice
        AnimatedVisibility(
            visible = !holdActive && !inPip && noticeText != null,
            modifier = Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 54.dp),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(180)),
        ) {
            if (noticeText != null) {
                Text(
                    noticeText,
                    color = Color.White,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = .70f))
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                        .testTag("player_notice"),
                )
            }
        }

        if (!touchLocked) AnimatedVisibility(!chromeHidden && (!landscape || popup == null),
            Modifier.align(Alignment.TopCenter), enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            if (landscape) {
                PlayerTopBar(episodeIndex = visibleEpisode.index.takeUnless { switching }, episodeCount = detail.episodes.size,
                    episodeCountLabel = detail.episodeCountLabel(),
                    statusBarInsets = WindowInsets(0, 0, 0, 0),
                    onBack = onPlayerBack,
                    onShowEpisodes = { showEpisodes = true },
                    title = detail.title,
                    onTitle = { showInfo = true },
                    onPictureInPicture = if (pip.supported && activeVideo != null) {
                        { if (!pip.enter()) Toast.makeText(context, "系统未允许小窗播放，可在系统设置中为本应用开启画中画", Toast.LENGTH_LONG).show() }
                    } else null,
                    showSystemStatus = true,
                    onCast = onCast,
                    onMore = { moreSubview = PlayerMoreSubview.MAIN; showMore = true })
            } else {
                PortraitPlayerTopBar(
                    episodeIndex = visibleEpisode.index.takeUnless { switching },
                    sleepBadge = state.sleepTimer.badgeText,
                    backgroundPlayback = state.backgroundPlayback,
                    onBack = onPlayerBack,
                    onSleepBadge = { moreSubview = PlayerMoreSubview.TIMER; showMore = true },
                    onCast = onCast,
                    onMore = { moreSubview = PlayerMoreSubview.MAIN; showMore = true },
                )
            }
        }

        AnimatedVisibility(!chromeHidden && popup == null, Modifier.align(Alignment.BottomEnd), enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            val initialFavorite = remember(detail.id) { anyFavorite }
            val favoriteDelta = when {
                anyFavorite && !initialFavorite -> 1L
                !anyFavorite && initialFavorite -> -1L
                else -> 0L
            }
            val displayFavorites = if (detail.favorites > 0L) (detail.favorites + favoriteDelta).coerceAtLeast(0L) else 0L
            val currentEpisodeCommentCount = detail.episodes.getOrNull(selected)?.commentCount ?: 0L
            Column(Modifier.windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                .only(WindowInsetsSides.End + WindowInsetsSides.Bottom))
                .padding(end = 12.dp, bottom = if (landscape) 84.dp else 118.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                PlayerRailAction(
                    text = formatRailCount(displayFavorites, if (anyFavorite) "已收藏" else "收藏"),
                    icon = if (anyFavorite) AppIcons.StarFilled else AppIcons.Star,
                    tint = if (anyFavorite) Orange else Color.White,
                    label = if (anyFavorite) "取消收藏" else "收藏",
                    tag = "player_favorite_options",
                    enabled = !favoriteBusy && active,
                    onClick = { model.toggleFavorite(card) },
                )
                if (!state.offlinePlayback) PlayerRailAction(
                    text = formatRailCount(currentEpisodeCommentCount, "评论"),
                    icon = AppIcons.Comment,
                    label = "本集评论",
                    tag = "player_episode_comments",
                    enabled = active && !sheetOpen && !pager.isScrollInProgress && visibleIndex == selected,
                    onClick = { showComments = true },
                )
            }
        }

        // Portrait floating time preview while scrubbing the ultra-thin seek bar.
        if (!landscape && seeking && dragFrom == null && playback.durationMs > 0) {
            val previewPos = seekFraction?.let { (playback.durationMs * it).toLong() } ?: playback.positionMs
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 128.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black.copy(alpha = 0.70f))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(playerTime(previewPos), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(" / ${playerTime(playback.durationMs)}", color = Color.White.copy(alpha = 0.55f), fontSize = 13.sp)
            }
        }

        // Keep the middle and subtitle area clear. Controls occupy only the lower edge of the frame.
        if (!touchLocked) AnimatedVisibility(!chromeHidden, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        val duration = playback.durationMs
        val fraction = seekFraction ?: if (duration > 0) (playback.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
        val displayedPosition = seekFraction?.let { (duration * it).toLong() } ?: playback.positionMs
        val bufferedFraction = if (duration > 0) playback.bufferedPositionMs.toFloat() / duration else 0f
        val player = playback.player
        val seekEnabled = duration > 0 && activeVideo != null && player != null && state.playbackError == null
        // Media3 coalesces rapid seeks and suppresses audio during scrubbing without changing
        // playWhenReady. Losing the slider (rotation, PiP, new episode) must release that suppression.
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(player, activeVideo?.requestId, landscape, lifecycle) {
            fun cancelScrub() {
                if (player != null && !player.isReleased && player.isScrubbingModeEnabled) {
                    player.setScrubbingModeEnabled(false)
                    seeking = false
                    seekFraction = null
                }
            }
            val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_PAUSE) cancelScrub() }
            lifecycle.addObserver(observer)
            onDispose {
                lifecycle.removeObserver(observer)
                cancelScrub()
            }
        }
        val onSeekChanged: (Float) -> Unit = { value ->
            if (player != null && activeVideo != null && playback.matchesRequest(activeVideo.requestId)) {
                seeking = true
                seekFraction = value
                if (!player.isScrubbingModeEnabled) player.setScrubbingModeEnabled(true)
                // Let the end-of-episode action run only on release, never during a drag past the end.
                player.seekTo((value * duration).toLong().coerceIn(0L, (duration - 1).coerceAtLeast(0)))
            }
        }
        val onSeekFinished: () -> Unit = {
            val value = seekFraction
            if (player != null && !player.isReleased && player.isScrubbingModeEnabled) {
                player.setScrubbingModeEnabled(false)
                if (activeVideo != null && value != null && duration > 0 && playback.matchesRequest(activeVideo.requestId)) {
                    val target = (value * duration).toLong().coerceIn(0, duration)
                    player.seekTo(target)
                    model.savePosition(activeVideo.episodeId, target, activeVideo.requestId, duration)
                }
            }
            seeking = false
            seekFraction = null
        }
        val durationLabel = if (duration > 0) playerTime(duration) else "--:--"
        val width = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }

        if (landscape) {
            val sideOpen = showSpeed && state.playbackSpeedStyle == PlaybackSpeedStyle.SIDE
            val reserveSide = sideOpen && width >= 600.dp
            Column(Modifier.fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .74f))))
                .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                .padding(start = 9.dp, end = if (reserveSide) 176.dp else 14.dp, top = 24.dp, bottom = 4.dp)) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(playerTime(displayedPosition), modifier = Modifier.widthIn(min = 40.dp).testTag("player_time"),
                        color = Color.White.copy(alpha = .9f), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
                    PlayerSeekBar(
                        value = fraction,
                        bufferedFraction = bufferedFraction,
                        onValueChange = onSeekChanged,
                        onValueChangeFinished = onSeekFinished,
                        enabled = seekEnabled,
                        modifier = Modifier.weight(1f).padding(horizontal = 10.dp).testTag("player_seek").then(seekAnchor)
                            .semantics { contentDescription = "播放进度" },
                    )
                    Text(durationLabel, modifier = Modifier.widthIn(min = 40.dp), color = Color.White.copy(alpha = .62f),
                        fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 1)
                }
                Row(Modifier.fillMaxWidth().offset(y = (-4).dp), verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = togglePlayback, enabled = activeVideo != null && playback.player != null, modifier = Modifier.testTag("player_play_pause")
                        .semantics { contentDescription = if (playback.playWhenReady && !playback.ended) "暂停" else "播放" }) {
                        Icon(if (playback.playWhenReady && !playback.ended) AppIcons.Pause else AppIcons.PlayFilled, null,
                            tint = Color.White, modifier = Modifier.size(28.dp))
                    }
                    IconButton(onClick = { popup = null; model.playEpisode(selected + 1) }, enabled = selected + 1 < detail.episodes.size,
                        modifier = Modifier.testTag("player_next").semantics { contentDescription = "下一集" }) {
                        Icon(AppIcons.SkipNext, null, tint = Color.White.copy(alpha = if (selected + 1 < detail.episodes.size) 1f else .35f),
                            modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.weight(1f))
                    val compact = width < (if (reserveSide) 680.dp else 510.dp)
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp)) {
                        quickControls(compact)
                    }
                    IconButton(onClick = { activity?.requestPlayerFullScreen(false) },
                        modifier = Modifier.testTag("player_exit_full_screen").semantics { contentDescription = "退出全屏" }) {
                        Icon(AppIcons.FullscreenExit, null, tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                }
            }
        } else {
            // Portrait Hongguo Plan B bottom: left-aligned drama title -> ultra-thin seek bar -> dark episode/danmaku/speed strip.
            Column(Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .72f))))
                    .padding(top = 18.dp)) {
                    if (popup == null) Row(
                        Modifier
                            .padding(start = 16.dp, end = 72.dp)
                            .heightIn(min = 36.dp)
                            .testTag("player_drama_title")
                            .clickable(onClickLabel = "打开短剧详情") { model.showDetailFromPlayer() },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            detail.title,
                            modifier = Modifier.weight(1f, fill = false),
                            color = Color.White,
                            fontSize = if (width < 380.dp) 15.sp else 16.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(AppIcons.ChevronRight, null, tint = Color.White.copy(alpha = .82f), modifier = Modifier.size(20.dp))
                    }
                    ThinPortraitSeekBar(
                        value = fraction,
                        bufferedFraction = bufferedFraction,
                        onValueChange = onSeekChanged,
                        onValueChangeFinished = onSeekFinished,
                        enabled = seekEnabled,
                        modifier = Modifier.padding(horizontal = 16.dp).testTag("player_seek").then(seekAnchor)
                            .semantics { contentDescription = "播放进度" },
                    )
                }
                val compact = width < 416.dp
                Row(
                    Modifier.fillMaxWidth().background(Color(0xF20E0E11))
                        .navigationBarsPadding().padding(horizontal = if (compact) 9.dp else 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(if (compact) 2.dp else 5.dp),
                ) {
                    BoxWithConstraints(Modifier.weight(1f).testTag("player_chapters")) {
                        val chapterWidth = maxWidth
                        val shortLabel = chapterWidth < 136.dp
                        Row(
                            Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color.White.copy(alpha = 0.10f))
                                .testTag("player_episode_picker")
                                .clickable(onClickLabel = "打开选集") { popup = null; showEpisodes = true }
                                .padding(horizontal = if (shortLabel) 6.dp else 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(if (shortLabel) 4.dp else 7.dp),
                        ) {
                            if (chapterWidth >= 72.dp) Icon(AppIcons.FormatListBulleted, null, tint = Orange, modifier = Modifier.size(16.dp))
                            Text(if (shortLabel) "选集" else "选集 · ${detail.episodeCountLabel()}",
                                modifier = Modifier.weight(1f), color = Color.White, fontSize = 12.sp,
                                fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (chapterWidth >= 84.dp) Icon(AppIcons.ExpandLess, null, tint = Color.White.copy(alpha = .62f), modifier = Modifier.size(18.dp))
                        }
                    }
                    quickControls(compact)
                }
            }
        }
        }

        if (active && !chromeHidden) controlsAnchor?.let { anchor ->
            PlaybackSpeedPopup(
                visible = showSpeed, anchor = anchor, origin = playerOrigin, landscape = landscape,
                style = state.playbackSpeedStyle,
                speed = state.effectivePlaybackSpeed, onSelect = model::setPlaybackSpeed, onPreview = onPreviewSpeed,
                onDismiss = { popup = null },
            )
            qualityAnchor?.let { button ->
                PlayerControlPopup(showQuality, button.copy(top = anchor.top, bottom = anchor.bottom), playerOrigin, landscape, "player_quality",
                    onDismiss = { popup = null }, centerOnAnchor = true, pivotX = .5f) {
                    PlaybackQualityOptions(state.playbackQuality) { quality ->
                        applyQualitySelection(quality)
                        popup = null
                    }
                }
            }
            PlayerControlPopup(showDanmaku, anchor, playerOrigin, landscape, "player_danmaku_side",
                onDismiss = { popup = null }, pivotX = .12f) {
                Box(Modifier.testTag("player_danmaku_side").padding(horizontal = 12.dp, vertical = 8.dp)) {
                    DanmakuSettingsPanel(state.danmaku, model::setDanmaku, compact = true)
                }
            }
        }

        PlayerSidePanel(visible = landscape && showEpisodes, onDismiss = { showEpisodes = false }, tag = "player_episode_panel") {
            EpisodeChooser(detail, selected, Modifier.weight(1f), downloadedEpisodeIds = downloadedEpisodeIds,
                following = following != null, onToggleFollowing = toggleFollowing,
                newAfter = following?.baseline, seasons = seasons) { index ->
                showEpisodes = false
                model.playEpisode(index)
            }
        }
        PlayerSidePanel(visible = landscape && showInfo, onDismiss = { showInfo = false }, tag = "player_info_panel", fromStart = true) {
            DramaInfo(detail, selected, Modifier.weight(1f)) {
                showInfo = false
                model.showDetailFromPlayer()
            }
        }
        PlayerSidePanel(visible = landscape && showMore, onDismiss = { showMore = false; moreSubview = PlayerMoreSubview.MAIN },
            tag = "player_more_side", dim = moreSubview != PlayerMoreSubview.DANMAKU,
            containerColor = if (moreSubview == PlayerMoreSubview.DANMAKU) PlayerOverlayColor else PlayerPanelColor.copy(alpha = .97f)) {
            PlayerMoreContent(
                state = state,
                onPreviewSpeed = onPreviewSpeed,
                pipSupported = pip.supported && activeVideo != null,
                portraitImmersive = false,
                isPortrait = false,
                subview = moreSubview,
                onSubviewChange = { moreSubview = it },
                onSelectAspectMode = model::setPlayerAspectMode,
                onSelectQuality = applyQualitySelection,
                onSelectSpeed = model::setPlaybackSpeed,
                onToggleBackgroundPlayback = { model.setBackgroundPlayback(!state.backgroundPlayback) },
                onToggleAutoPlayNext = { model.setAutoPlayNext(!state.autoPlayNext) },
                onEnterPiP = {
                    if (!pip.enter()) Toast.makeText(context, "系统未允许小窗播放，可在系统设置中为本应用开启画中画", Toast.LENGTH_LONG).show()
                },
                onCleanScreen = { cleanScreen = true },
                onSleepTimerOff = { model.setSleepTimerOff() },
                onSleepTimerEndOfEpisode = { model.setSleepTimerEndOfEpisode() },
                onSleepTimerPreset = { model.setSleepTimerPresetMinutes(it) },
                onSleepTimerCustomDuration = { h, m -> model.setSleepTimerCustomDuration(h, m) },
                onSleepTimerCustomClock = { h, m -> model.setSleepTimerCustomClock(h, m) },
                onSleepTimerFinishEpisodeChange = { model.setSleepTimerFinishCurrentEpisode(it) },
                onChangeDanmaku = model::setDanmaku,
                downloadedCount = downloadedEpisodeIds.size,
                onOpenDownload = { showDownloadPicker = true },
                onDismiss = { showMore = false; moreSubview = PlayerMoreSubview.MAIN },
            )
        }

        if (active && landscape && !inPip && touchLocked && !sheetOpen) {
            LockedPlayerOverlay(controlsTimeout, onUnlock = {
                lockRequested = false
                cleanScreen = false
            })
        }
        if (active && landscape && !inPip && !touchLocked) {
            AnimatedVisibility(
                visible = !chromeHidden && !seeking && !sheetOpen,
                modifier = Modifier.align(Alignment.CenterStart),
                enter = fadeIn(tween(180)) + scaleIn(tween(180), initialScale = 0.88f),
                exit = fadeOut(tween(140)) + scaleOut(tween(140), targetScale = 0.88f),
            ) {
                PlayerLockButton(locked = false, modifier = Modifier, onClick = { lockRequested = true })
            }
        }
        if (active && landscape) {
            if (levelControlsVisible && levelControl != null) {
                Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { levelControl = null } })
            }
            AnimatedVisibility(
                visible = levelControlsVisible,
                modifier = Modifier.align(Alignment.Center),
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(180)),
            ) {
                PlayerLevelControls(
                    openControl = levelControl,
                    level = controlLevel,
                    holdingControl = holdingLevelControl,
                    onToggle = { control ->
                        holdingLevelControl = null
                        if (levelControl == control) {
                            levelControl = null
                        } else {
                            controlLevel = when (control) {
                                PlayerLevelControl.BRIGHTNESS -> brightnessController.readLevel()
                                PlayerLevelControl.VOLUME -> volumeController.readLevel()
                            }
                            levelControl = control
                        }
                    },
                    onHoldStart = { control ->
                        val initial = when (control) {
                            PlayerLevelControl.BRIGHTNESS -> brightnessController.readLevel()
                            PlayerLevelControl.VOLUME -> volumeController.readLevel()
                        }
                        controlLevel = initial
                        levelControl = control
                        holdingLevelControl = control
                        initial
                    },
                    onLevelChange = { control, level ->
                        controlLevel = when (control) {
                            PlayerLevelControl.BRIGHTNESS -> brightnessController.applyLevel(level)
                            PlayerLevelControl.VOLUME -> volumeController.applyLevel(level)
                        }
                    },
                    onHoldEnd = { control, didDrag, wasOpenAtDown ->
                        if (holdingLevelControl == control) holdingLevelControl = null
                        if (didDrag) {
                            if (levelControl == control) levelControl = null
                        } else if (wasOpenAtDown && levelControl == control) {
                            levelControl = null
                        }
                    },
                    onPressingChange = { pressed ->
                        levelPressCount = (levelPressCount + if (pressed) 1 else -1).coerceAtLeast(0)
                    },
                )
            }
        }
    }

    // Portrait keeps bottom sheets; full screen uses the side panels above.
    if (showEpisodes && !landscape) {
        ModalBottomSheet(onDismissRequest = { showEpisodes = false }, containerColor = PlayerPanelColor, contentColor = Color.White) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
                EpisodeChooser(detail, selected, maxGridHeight = (LocalConfiguration.current.screenHeightDp * .52f).dp,
                    downloadedEpisodeIds = downloadedEpisodeIds, following = following != null,
                    onToggleFollowing = toggleFollowing, newAfter = following?.baseline, seasons = seasons) { index ->
                    showEpisodes = false
                    model.playEpisode(index)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    if (showMore && !landscape) {
        ModalBottomSheet(
            onDismissRequest = { showMore = false; moreSubview = PlayerMoreSubview.MAIN },
            containerColor = if (moreSubview == PlayerMoreSubview.DANMAKU) PlayerOverlayColor else Color(0xFF18181C),
            contentColor = Color.White,
            scrimColor = if (moreSubview == PlayerMoreSubview.DANMAKU) Color.Transparent else Color.Black.copy(alpha = 0.48f),
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).navigationBarsPadding()) {
                PlayerMoreContent(
                    state = state,
                    onPreviewSpeed = onPreviewSpeed,
                    pipSupported = pip.supported && activeVideo != null,
                    portraitImmersive = portraitImmersive,
                    isPortrait = true,
                    subview = moreSubview,
                    onSubviewChange = { moreSubview = it },
                    onSelectAspectMode = model::setPlayerAspectMode,
                    onSelectQuality = applyQualitySelection,
                    onSelectSpeed = model::setPlaybackSpeed,
                    onToggleBackgroundPlayback = { model.setBackgroundPlayback(!state.backgroundPlayback) },
                    onToggleAutoPlayNext = { model.setAutoPlayNext(!state.autoPlayNext) },
                    onEnterPiP = {
                        if (!pip.enter()) Toast.makeText(context, "系统未允许小窗播放，可在系统设置中为本应用开启画中画", Toast.LENGTH_LONG).show()
                    },
                    onCleanScreen = {
                        if (portraitImmersive) {
                            onPortraitImmersiveChange(false)
                            cleanScreen = false
                            model.showPlayerNotice("已退出竖屏沉浸")
                        } else {
                            onPortraitImmersiveChange(true)
                            cleanScreen = true
                            model.showPlayerNotice("已进入竖屏沉浸，双指捏合退出")
                        }
                    },
                    onSleepTimerOff = { model.setSleepTimerOff() },
                    onSleepTimerEndOfEpisode = { model.setSleepTimerEndOfEpisode() },
                    onSleepTimerPreset = { model.setSleepTimerPresetMinutes(it) },
                    onSleepTimerCustomDuration = { h, m -> model.setSleepTimerCustomDuration(h, m) },
                    onSleepTimerCustomClock = { h, m -> model.setSleepTimerCustomClock(h, m) },
                    onSleepTimerFinishEpisodeChange = { model.setSleepTimerFinishCurrentEpisode(it) },
                    onChangeDanmaku = model::setDanmaku,
                    downloadedCount = downloadedEpisodeIds.size,
                    onOpenDownload = { showDownloadPicker = true },
                    onDismiss = { showMore = false; moreSubview = PlayerMoreSubview.MAIN },
                )
                Spacer(Modifier.height(16.dp))
            }
        }
    }

    if (showDownloadPicker && active) {
        DownloadEpisodePicker(
            detail = detail,
            quality = state.playbackQuality,
            manager = model.downloadManager,
            currentEpisodeIndex = selected,
            onOpenManager = {
                showDownloadPicker = false
                model.closePlayer()
                model.openDownloadManager()
            },
            onDismiss = { showDownloadPicker = false },
        )
    }
}

@Composable
private fun SyncEpisodeBackgroundPlayback(
    model: HongguoViewModel,
    active: Boolean,
    playback: VideoPlaybackUi,
    holdingForSwipe: Boolean,
    onTogglePlayback: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val latestPlayback by rememberUpdatedState(playback)
    val latestHoldingForSwipe by rememberUpdatedState(holdingForSwipe)
    val latestTogglePlayback by rememberUpdatedState(onTogglePlayback)
    val playbackEvents = remember { MutableStateFlow(0L) }

    DisposableEffect(active, model) {
        if (!active) return@DisposableEffect onDispose {}
        BackgroundPlaybackBridge.attach(object : BackgroundPlaybackBridge.Listener {
            override fun onTogglePlay() {
                if (model.state.value.preparing) model.cancelPreparation() else latestTogglePlayback()
            }
            override fun onNextEpisode() = model.nextEpisode()
            override fun onPreviousEpisode() = model.previousEpisode()
            override fun onStopBackground() {
                if (model.state.value.preparing) model.cancelPreparation()
                latestPlayback.player?.pause()
                BackgroundPlaybackService.stop()
            }
        })
        onDispose {
            BackgroundPlaybackBridge.attach(null)
            BackgroundPlaybackService.stop()
        }
    }

    DisposableEffect(active, playback.player) {
        val player = playback.player
        if (!active || player == null) return@DisposableEffect onDispose {}
        val listener = object : Player.Listener {
            override fun onEvents(player: Player, events: Player.Events) { playbackEvents.update { it + 1L } }
        }
        player.addListener(listener)
        playbackEvents.update { it + 1L }
        onDispose {
            player.removeListener(listener)
            playbackEvents.update { it + 1L }
        }
    }

    LaunchedEffect(active, model, lifecycle, context) {
        if (!active) return@LaunchedEffect
        var notifiedSeriesId: String? = null
        var sleepTimerPauseToken = model.state.value.sleepTimerPauseToken
        var stoppingForTimer = false
        fun syncPlayback() {
            val current = model.state.value
            val detail = current.detail
            val episode = detail?.episodes?.getOrNull(current.episodePosition)
            val player = latestPlayback.player
            if (current.sleepTimerPauseToken != sleepTimerPauseToken) {
                sleepTimerPauseToken = current.sleepTimerPauseToken
                stoppingForTimer = true
            }
            if (stoppingForTimer || !current.backgroundPlayback || !current.playerOpen || detail == null ||
                episode == null || current.playbackError != null) {
                notifiedSeriesId = null
                BackgroundPlaybackService.stop()
                if (player?.playWhenReady != true) stoppingForTimer = false
                return
            }

            val foreground = lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
            val requestId = current.video?.requestId
            val currentMedia = requestId != null && latestPlayback.matchesRequest(requestId)
            val requestedPlaying = player?.playWhenReady == true ||
                (foreground && latestHoldingForSwipe && latestPlayback.playWhenReady)
            val playing = currentMedia && requestedPlaying && player != null && player.playerError == null &&
                (player.playbackState == Player.STATE_READY || player.playbackState == Player.STATE_BUFFERING)
            val pausedInBackground = !foreground && currentMedia && !requestedPlaying &&
                notifiedSeriesId == detail.id && player?.playbackState == Player.STATE_READY
            if (playing || pausedInBackground) {
                notifiedSeriesId = detail.id
                val sleepLabel = current.sleepTimer.badgeText?.let { " · 定时 $it" }.orEmpty()
                BackgroundPlaybackService.sync(
                    context = context,
                    title = detail.title,
                    subtitle = "第 ${episode.index} 集 / 共 ${detail.episodes.size} 集$sleepLabel",
                    playing = playing,
                    hasPrev = current.episodePosition > 0,
                    hasNext = current.episodePosition < detail.episodes.lastIndex,
                    canStart = foreground,
                )
            } else {
                // Keep the existing notification through the media handoff and change it when the next source is attached.
                val awaitingMedia = current.resumePlayWhenReady && (current.preparing || (requestId != null && !currentMedia))
                if (notifiedSeriesId != detail.id || !awaitingMedia) {
                    notifiedSeriesId = null
                    BackgroundPlaybackService.stop()
                }
            }
        }

        // Media progress can arrive from IO even after ON_STOP. Always read ExoPlayer on its main looper.
        withContext(Dispatchers.Main.immediate) {
            combine(model.state, playbackEvents, lifecycle.currentStateFlow) { _, _, _ -> Unit }
                .collect { syncPlayback() }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PortraitPlayerTopBar(
    episodeIndex: Int?,
    sleepBadge: String?,
    backgroundPlayback: Boolean,
    onBack: () -> Unit,
    onSleepBadge: () -> Unit,
    onCast: () -> Unit,
    onMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeInsets = WindowInsets.statusBarsIgnoringVisibility
        .union(WindowInsets.displayCutout)
        .only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Row(
        modifier
            .fillMaxWidth()
            .testTag("player_top_bar")
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .50f), Color.Transparent)))
            .windowInsetsPadding(safeInsets)
            .padding(start = 8.dp, end = 10.dp, top = 6.dp, bottom = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(
            onClick = onBack,
            modifier = Modifier.testTag("player_back").semantics { contentDescription = "返回详情" },
        ) {
            Icon(AppIcons.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(32.dp))
        }
        if (episodeIndex != null) Text(
            "第 $episodeIndex 集",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.testTag("player_episode_label"),
        )
        if (sleepBadge != null) {
            Spacer(Modifier.width(8.dp))
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = 0.45f))
                    .border(1.dp, Orange.copy(alpha = 0.42f), RoundedCornerShape(50))
                    .testTag("player_sleep_timer_badge")
                    .clickable(onClickLabel = "定时关闭：$sleepBadge", onClick = onSleepBadge)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(AppIcons.Bedtime, null, tint = Orange, modifier = Modifier.size(12.dp))
                Text(sleepBadge, color = Orange, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        if (backgroundPlayback) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Orange.copy(alpha = 0.20f))
                    .border(1.dp, Orange.copy(alpha = 0.42f), CircleShape)
                    .testTag("player_background_badge")
                    .clickable(onClickLabel = "后台播放已开启", onClick = onMore),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Headphones, null, tint = Orange, modifier = Modifier.size(16.dp))
            }
            Spacer(Modifier.width(4.dp))
        }
        CastButton(onCast)
        IconButton(
            onClick = onMore,
            modifier = Modifier.testTag("player_more").semantics { contentDescription = "更多设置" },
        ) {
            Icon(AppIcons.MoreHoriz, null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun EpisodePlayerLayout(
    commentsVisible: Boolean,
    landscape: Boolean,
    transparentVideoStage: Boolean,
    onDismissComments: () -> Unit,
    modifier: Modifier,
    drawer: @Composable (Modifier) -> Unit,
    playback: @Composable BoxScope.(resizingForComments: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize().then(if (transparentVideoStage) Modifier else Modifier.background(Color.Black)).imePadding()
        .clipToBounds().semantics { testTagsAsResourceId = true }) {
        // A fraction stays valid when rotation or the keyboard changes the available space.
        val drawerFraction by animateFloatAsState(
            targetValue = if (commentsVisible) 1f else 0f,
            animationSpec = tween(if (commentsVisible) 260 else 220),
            label = "episode_comments_reveal",
        )
        val resizingForComments = commentsVisible || drawerFraction > 0f
        val layout = episodeCommentsLayout(landscape, drawerFraction)
        // Change only the modifiers on rotation so both the PlayerView and the draft survive.
        Box(layout.video.then(modifier)) {
            playback(resizingForComments)
            if (resizingForComments) {
                Box(Modifier.matchParentSize().testTag("player_comment_video")
                    .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onDismissComments)
                    .semantics { contentDescription = "关闭评论" })
            }
        }
        if (resizingForComments) {
            Column(layout.drawer) {
                drawer(Modifier.weight(1f).fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal)))
                Spacer(Modifier.fillMaxWidth().background(EpisodeCommentsFooterColor)
                    .windowInsetsBottomHeight(WindowInsets.navigationBars))
            }
        }
    }
}

@Composable
private fun PlayerRailAction(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, tag: String,
                             enabled: Boolean, onClick: () -> Unit, tint: Color = Color.White) {
    Column(Modifier.widthIn(min = 48.dp).heightIn(min = 50.dp).clip(RoundedCornerShape(12.dp)).testTag(tag)
        .clickable(enabled = enabled, role = Role.Button, onClick = onClick).semantics { contentDescription = label },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(text, fontSize = 11.sp, color = Color.White, maxLines = 1)
    }
}

/** Landscape player overview with a link to the full drama details. */
@Composable
private fun DramaInfo(detail: DramaDetail, selected: Int, modifier: Modifier = Modifier, onViewDetail: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Cover(detail.cover, detail.title, Modifier.width(84.dp).aspectRatio(DramaPosterRatio))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail.title, modifier = Modifier.testTag("player_info_title"), fontSize = 19.sp, lineHeight = 26.sp,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text("${detail.episodeCountLabel()} · 正在看第 ${detail.episodes[selected].index} 集",
                color = Color.White.copy(alpha = .62f), fontSize = 13.sp)
        }
    }
    Spacer(Modifier.height(18.dp))
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("故事简介", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(detail.summary.ifBlank { "暂无简介" }, modifier = Modifier.testTag("player_info_summary"),
            color = Color.White.copy(alpha = .72f), fontSize = 14.sp, lineHeight = 23.sp)
    }
    TextButton(onClick = onViewDetail, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("player_info_detail")) {
        Text("查看详情", color = Color.White, fontSize = 14.sp)
        Icon(AppIcons.ChevronRight, null, tint = Color.White.copy(alpha = .8f), modifier = Modifier.size(20.dp))
    }
}

private const val PlayerEpisodeRangeSize = 30

/** Jump within the continuous grid without changing the playing episode. */
@Composable
private fun PlayerEpisodeRanges(episodes: List<Episode>, selected: Int, grid: LazyGridState) {
    val scope = rememberCoroutineScope()
    val tabs = rememberLazyListState(initialFirstVisibleItemIndex = selected / PlayerEpisodeRangeSize)
    var target by remember(grid) { mutableIntStateOf(selected) }
    val activeRange by remember(grid, episodes.size) {
        derivedStateOf {
            val first = grid.firstVisibleItemIndex
            // A short final range cannot always scroll to the top. Keep an explicit jump highlighted there.
            val anchor = when {
                grid.canScrollForward -> first
                target >= first -> target
                else -> episodes.lastIndex
            }
            anchor / PlayerEpisodeRangeSize
        }
    }
    LaunchedEffect(activeRange) {
        val layout = tabs.layoutInfo
        if (layout.visibleItemsInfo.none {
                it.index == activeRange && it.offset >= layout.viewportStartOffset && it.offset + it.size <= layout.viewportEndOffset
            }) tabs.scrollToItem(activeRange)
    }
    LazyRow(Modifier.fillMaxWidth().testTag("player_episode_ranges"), state = tabs,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        items(episodes.lastIndex / PlayerEpisodeRangeSize + 1) { range ->
            val start = range * PlayerEpisodeRangeSize
            val end = minOf(start + PlayerEpisodeRangeSize - 1, episodes.lastIndex)
            val active = range == activeRange
            Box(
                Modifier.testTag("player_episode_range_$range")
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (active) Orange else Color.Transparent)
                    .quietSelectable(active) {
                        target = start
                        scope.launch { grid.scrollToItem(start) }
                    }
                    .heightIn(min = 36.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("${episodes[start].index}-${episodes[end].index}", color = Color.White.copy(alpha = if (active) 1f else .75f),
                    fontSize = 13.sp, fontWeight = if (active) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
}

/**
 * The episode grid, current episode highlighted and scrolled into view. The grid stops at [maxGridHeight], or without
 * one fills whatever height [modifier] gives the chooser.
 */
@Composable
internal fun EpisodeChooser(detail: DramaDetail, selected: Int, modifier: Modifier = Modifier, maxGridHeight: Dp? = null,
                           downloadedEpisodeIds: Set<String> = emptySet(),
                           following: Boolean = false,
                           onToggleFollowing: (() -> Unit)? = null,
                           newAfter: Int? = null,
                           seasons: @Composable () -> Unit = {},
                           onChoose: (Int) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail.title, modifier = Modifier.weight(1f), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (onToggleFollowing != null && (detail.serializing == true || following)) {
                FollowSeriesButton(detail, following, onToggleFollowing)
            }
        }
        val cachedNote = if (downloadedEpisodeIds.isNotEmpty()) " · 已缓存 ${downloadedEpisodeIds.size} 集" else ""
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("${detail.episodeCountLabel()} · 当前第 ${detail.episodes[selected].index} 集$cachedNote",
                color = Color.White.copy(alpha = .65f), fontSize = 12.sp)
            if (detail.serializing == true && detail.updateFrequency.isNotBlank()) {
                Text(detail.updateFrequency, color = Color.White.copy(alpha = .8f), fontSize = 12.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        seasons()
        val grid = key(detail.id, selected) { rememberLazyGridState(initialFirstVisibleItemIndex = (selected / 5) * 5) }
        if (detail.episodes.size > PlayerEpisodeRangeSize) PlayerEpisodeRanges(detail.episodes, selected, grid)
        LazyVerticalGrid(columns = GridCells.Fixed(5), state = grid,
            modifier = (if (maxGridHeight != null) Modifier.heightIn(max = maxGridHeight) else Modifier.weight(1f, fill = false))
                .fillMaxWidth().testTag("player_episode_list"),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            itemsIndexed(detail.episodes, key = { _, episode -> episode.id }) { index, episode ->
                val isCached = episode.id in downloadedEpisodeIds
                val newEpisode = following && newAfter != null && episode.index > newAfter
                val playing = index == selected
                Surface(color = if (playing) Orange else Color.White.copy(alpha = .08f), shape = RoundedCornerShape(11.dp),
                    modifier = Modifier.height(44.dp).testTag("player_episode_$index")
                        .semantics {
                            this.selected = playing
                            when {
                                newEpisode && isCached -> stateDescription = "新集，已缓存"
                                newEpisode -> stateDescription = "新集"
                                isCached -> stateDescription = "已缓存"
                            }
                        }
                        .clip(RoundedCornerShape(11.dp)).clickable { onChoose(index) }) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("${episode.index}", color = Color.White, fontSize = 14.sp)
                        if (newEpisode) {
                            Box(Modifier.align(Alignment.TopStart).padding(4.dp).size(6.dp)
                                .clip(CircleShape).background(if (playing) Color.White else Orange))
                        }
                        if (isCached) {
                            Box(
                                Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(if (playing) Color.White else StatusOk)
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Stable safe area: transient system bars must never move these controls into the status bar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerTopBar(
    episodeIndex: Int?,
    episodeCount: Int,
    onBack: () -> Unit,
    onShowEpisodes: () -> Unit,
    modifier: Modifier = Modifier,
    statusBarInsets: WindowInsets = WindowInsets.statusBarsIgnoringVisibility,
    cutoutInsets: WindowInsets = WindowInsets.displayCutout,
    /** Shown in full screen, where the drama title is otherwise out of sight. */
    title: String? = null,
    /** 小窗播放; null where the device has no picture-in-picture. */
    onPictureInPicture: (() -> Unit)? = null,
    /** Whether the drama is in either favorites list; drives the star shown with [onFavorites]. */
    favorite: Boolean = false,
    /** 收藏选项; only full screen passes it, portrait keeps 收藏 beside the title above the seek bar. */
    onFavorites: (() -> Unit)? = null,
    /** Opens the drama's detail page from [title]; only the title's words and chevron respond. */
    onTitle: (() -> Unit)? = null,
    /** Shows live system clock and battery in landscape full screen while the system status bar is hidden. */
    showSystemStatus: Boolean = false,
    /** Opens the More settings side panel in landscape full screen. */
    onMore: (() -> Unit)? = null,
    episodeCountLabel: String = "共 $episodeCount 集",
    onCast: (() -> Unit)? = null,
) {
    val safeInsets = statusBarInsets.union(cutoutInsets).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Column(modifier.fillMaxWidth().testTag("player_top_bar")
        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .48f), Color.Transparent)))
        .windowInsetsPadding(safeInsets).padding(start = 9.dp, end = 14.dp, top = if (title != null) 6.dp else 9.dp, bottom = 24.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("player_back")
                .semantics { contentDescription = if (title != null) "退出全屏" else "返回详情" }) {
                Icon(AppIcons.ChevronLeft, null, tint = Color.White, modifier = Modifier.size(34.dp))
            }
            val labelSize = if (LocalConfiguration.current.screenWidthDp < 360) 14.sp else 16.sp
            Row(Modifier.weight(1f).testTag("player_episode_label"), verticalAlignment = Alignment.CenterVertically) {
                if (title != null) {
                    // The episode count keeps its width; a long title gives way with an ellipsis.
                    Row(Modifier.weight(1f, fill = false).heightIn(min = 44.dp).testTag("player_top_title")
                        .then(if (onTitle != null) Modifier.clickable(onClickLabel = "查看短剧简介", onClick = onTitle) else Modifier),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(title, modifier = Modifier.weight(1f, fill = false), color = Color.White, fontSize = labelSize,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (onTitle != null) Icon(AppIcons.ChevronRight, null, tint = Color.White.copy(alpha = .8f),
                            modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
                if (episodeIndex != null) Text("第 $episodeIndex 集 / $episodeCountLabel", color = Color.White, fontSize = labelSize,
                    fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }
            if (showSystemStatus) {
                Spacer(Modifier.width(8.dp))
                PlayerSystemStatusIndicator()
            }
            if (onCast != null) CastButton(onCast)
            if (onPictureInPicture != null) IconButton(onClick = onPictureInPicture,
                modifier = Modifier.testTag("player_pip").semantics { contentDescription = "小窗播放" }) {
                Icon(AppIcons.PictureInPicture, null, tint = Color.White, modifier = Modifier.size(23.dp))
            }
            if (onFavorites != null) IconButton(onClick = onFavorites,
                modifier = Modifier.testTag("player_favorite_options").semantics { contentDescription = if (favorite) "取消收藏" else "收藏" }) {
                Icon(if (favorite) AppIcons.StarFilled else AppIcons.Star, null,
                    tint = if (favorite) Orange else Color.White, modifier = Modifier.size(24.dp))
            }
            Box(Modifier.testTag("player_chapters")) {
                TextButton(onClick = onShowEpisodes, modifier = Modifier.testTag("player_episode_picker")) {
                    Text("选集", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Icon(AppIcons.ChevronRight, null, tint = Color.White, modifier = Modifier.size(21.dp))
                }
            }
            if (onMore != null) IconButton(
                onClick = onMore,
                modifier = Modifier.testTag("player_more").semantics { contentDescription = "更多设置" },
            ) {
                Icon(AppIcons.MoreHoriz, null, tint = Color.White, modifier = Modifier.size(24.dp))
            }
        }
    }
}

@Composable
private fun SeekDragBadge(targetMs: Long, durationMs: Long, deltaMs: Long, modifier: Modifier = Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = .55f))
        .padding(horizontal = 20.dp, vertical = 12.dp).testTag("player_drag_seek"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${playerTime(targetMs)} / ${playerTime(durationMs)}", color = Color.White, fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold)
        val seconds = kotlin.math.abs(deltaMs) / 1000
        Text(if (deltaMs >= 0) "快进 $seconds 秒" else "快退 $seconds 秒", color = Color.White.copy(alpha = .75f), fontSize = 12.sp)
    }
}

private fun applyPlayerSystemBars(
    controller: WindowInsetsControllerCompat,
    fullScreen: Boolean,
    hideStatusBarOnly: Boolean,
) {
    controller.isAppearanceLightStatusBars = false
    controller.isAppearanceLightNavigationBars = false
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    when {
        fullScreen -> controller.hide(WindowInsetsCompat.Type.systemBars())
        hideStatusBarOnly -> {
            controller.hide(WindowInsetsCompat.Type.statusBars())
            controller.show(WindowInsetsCompat.Type.navigationBars())
        }
        else -> controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

/**
 * Transparent bars with light icons over the black player, including the API 26-28 / three-button navigation
 * bar, which would otherwise keep the light theme's white scrim. The app theme re-applies its own style when the
 * player closes (HongguoTheme regains the window).
 */
private fun ComponentActivity.applyPlayerBarStyle() {
    val transparent = android.graphics.Color.TRANSPARENT
    enableEdgeToEdge(statusBarStyle = SystemBarStyle.dark(transparent), navigationBarStyle = SystemBarStyle.dark(transparent))
}

/** While locked, tapping the video or pressing Back reveals the one control that can unlock it. */
@Composable
private fun LockedPlayerOverlay(timeout: Long, onUnlock: () -> Unit) {
    var revealCount by remember { mutableIntStateOf(0) }
    var showUnlock by remember(revealCount) { mutableStateOf(true) }
    LaunchedEffect(revealCount, timeout) {
        delay(timeout)
        showUnlock = false
    }
    BackHandler { revealCount++ }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.matchParentSize().testTag("player_locked_surface").clickable(
            interactionSource = null,
            indication = null,
            onClickLabel = "显示解锁按钮",
            onClick = { revealCount++ },
        ))
        if (showUnlock) {
            PlayerLockButton(locked = true, modifier = Modifier.align(Alignment.CenterStart), onClick = onUnlock)
        }
    }
}

@Composable
private fun PlayerLockButton(locked: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val label = if (locked) "解锁" else "锁屏"
    Surface(
        onClick = onClick,
        modifier = modifier
            .windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal))
            .padding(start = 12.dp)
            .testTag(if (locked) "player_touch_unlock" else "player_touch_lock"),
        color = Color.Black.copy(alpha = .54f),
        contentColor = Color.White,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.size(width = 48.dp, height = 54.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(if (locked) AppIcons.Lock else AppIcons.LockOpen, null, Modifier.size(21.dp))
            Text(label, fontSize = 12.sp)
        }
    }
}

private const val EpisodeSlideMillis = 320
private const val EpisodeSwitchLoadingDelayMillis = 300L
private const val FullScreenControlsMillis = 4_000L

@Composable
private fun EpisodePlaceholder(index: Int) {
    CircularProgressIndicator(
        modifier = Modifier.size(32.dp).testTag("episode_placeholder_$index")
            .semantics { contentDescription = "正在切换剧集" },
        color = Color.White, strokeWidth = 2.dp,
    )
}

private fun playerTime(positionMs: Long): String {
    val seconds = positionMs.coerceAtLeast(0) / 1000
    return String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60)
}

internal fun preparationLabel(stage: String): String = when {
    stage.contains("download", true) || stage.contains("下载") -> "正在缓冲本集视频"
    stage.contains("decrypt", true) || stage == "processing" || stage.contains("解密") -> "正在准备画面"
    stage.contains("remux", true) || stage.contains("strip", true) || stage.contains("封装") -> "即将开始播放"
    stage == "ready" || stage == "cached" -> "即将开始播放"
    else -> "正在加载视频"
}
