package com.hongguo.android

import com.hongguo.account.AccountViewModel

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.activity.SystemBarStyle
import androidx.activity.compose.LocalActivity
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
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
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Lock
import io.github.suqi8.coui.kmp.icon.extended.Pause
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Unlock
import io.github.suqi8.coui.kmp.theme.LocalContentColor
import io.github.suqi8.coui.kmp.window.WindowBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import java.util.Locale

@Composable
internal fun EpisodePlayerScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel? = null,
                                 active: Boolean = true) {
    val detail = state.detail ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = LocalView.current
    val activity = LocalActivity.current
    // Portrait is the normal vertical-drama view: system bars stay visible (transparent, white icons), so the
    // system does not treat the app as full screen. Only landscape hides them for full-screen viewing.
    // Holding for 2× and the clean screen only hide the player's own controls; the system bars stay.
    val fullScreen = playerHidesSystemBars(LocalConfiguration.current.orientation)
    val currentFullScreen by rememberUpdatedState(fullScreen)
    // [active] is false while the closing player fades out: the bars and foreground state are handed back at once,
    // and taken again if the player is reopened before the fade ends.
    DisposableEffect(lifecycle, model, activity, view, active) {
        if (!active) return@DisposableEffect onDispose { }
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val lightStatus = controller?.isAppearanceLightStatusBars
        val lightNavigation = controller?.isAppearanceLightNavigationBars
        val barBehavior = controller?.systemBarsBehavior
        (activity as? ComponentActivity)?.applyPlayerBarStyle()
        controller?.let { applyPlayerSystemBars(it, currentFullScreen) }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> model.onPlayerForeground(true)
                Lifecycle.Event.ON_RESUME -> controller?.let { applyPlayerSystemBars(it, currentFullScreen) }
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
    LaunchedEffect(activity, view, fullScreen, active) {
        if (active) activity?.window?.let { applyPlayerSystemBars(WindowCompat.getInsetsController(it, view), fullScreen) }
    }
    // 全屏观看 locks the orientation; closing the player hands back whatever the app had before.
    DisposableEffect(activity, active) {
        if (!active || activity == null) return@DisposableEffect onDispose { }
        val original = activity.requestedOrientation
        onDispose { activity.requestedOrientation = original }
    }
    key(detail.id) { EpisodePager(state, model, detail, accountModel, active) }
}

/** Full screen (hidden status and navigation bars) only in landscape; portrait keeps the system bars. */
internal fun playerHidesSystemBars(orientation: Int): Boolean = orientation == Configuration.ORIENTATION_LANDSCAPE

private data class PagerMovement(val scrolling: Boolean, val settled: Int, val synchronizing: Int?)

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EpisodePager(state: HongguoUiState, model: HongguoViewModel, detail: DramaDetail, accountModel: AccountViewModel?,
                         active: Boolean) {
    if (detail.episodes.isEmpty()) return
    val selected = state.episodePosition.coerceIn(detail.episodes.indices)
    val pager = rememberPagerState(initialPage = selected, pageCount = { detail.episodes.size })
    val latestSelected = rememberUpdatedState(selected)
    var scrollSyncing by remember { mutableStateOf<Int?>(null) }
    var animatingSync by remember { mutableStateOf<Int?>(null) }
    var showEpisodes by rememberSaveable(detail.id) { mutableStateOf(false) }
    var showSpeed by rememberSaveable(detail.id) { mutableStateOf(false) }
    var showQuality by rememberSaveable(detail.id) { mutableStateOf(false) }
    // Full screen: the drama's details beside the title instead of leaving the player for its page.
    var showInfo by rememberSaveable(detail.id) { mutableStateOf(false) }
    var showDanmaku by rememberSaveable(detail.id) { mutableStateOf(false) }
    var doubleSpeedHeld by remember(state.video?.requestId) { mutableStateOf(false) }
    var seeking by remember(state.video?.requestId) { mutableStateOf(false) }
    var seekFraction by remember(state.video?.requestId) { mutableStateOf<Float?>(null) }
    // 清屏: only the picture remains until a tap, an inward pinch or back brings the controls back.
    var cleanScreen by rememberSaveable(detail.id) { mutableStateOf(false) }
    // Where a sideways drag across the picture began; non-null while that drag moves the progress.
    var dragSeekFrom by remember(state.video?.requestId) { mutableStateOf<Long?>(null) }
    val brightnessController = rememberPlayerBrightnessController(active)
    val volumeController = rememberPlayerVolumeController()
    val gestureDensity = LocalDensity.current
    val maxVerticalGestureSpanPx = remember(gestureDensity) { with(gestureDensity) { 360.dp.toPx() } }
    var gestureHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var renderedGestureHud by remember { mutableStateOf<Pair<LandscapeGestureKind, Float>?>(null) }
    var verticalGestureActive by remember { mutableStateOf(false) }
    var verticalGestureStart by remember { mutableStateOf(0f) }
    var gestureHudToken by remember { mutableIntStateOf(0) }
    if (gestureHud != null) renderedGestureHud = gestureHud

    // Model-driven manual changes (sheet selection and next button) slide like a swipe.
    // Automatic sequential连播 and small-window (小窗) playback jump silently without sliding through
    // an episode placeholder, keeping the shared video surface intact across episodes.
    val pipActivity = LocalActivity.current as? ComponentActivity
    LaunchedEffect(selected, detail.id, state.episodeTransitionToken) {
        if (pager.currentPage != selected || pager.settledPage != selected) {
            val instant = pipActivity?.isInPictureInPictureMode == true || state.lastTransitionAutomatic
            scrollSyncing = selected
            if (!instant) animatingSync = selected
            // animateScrollToPage itself jumps close first when the target is several pages away.
            try {
                if (instant) pager.scrollToPage(selected)
                else pager.animateScrollToPage(selected, animationSpec = tween(EpisodeSlideMillis, easing = FastOutSlowInEasing))
            } finally {
                animatingSync = null
                scrollSyncing = null
            }
        }
    }
    LaunchedEffect(pager, detail.id) {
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
    val selectedPageSettled = animatingSync == null && (state.lastTransitionAutomatic || pager.settledPage == selected)
    val activeVideo = state.video?.takeIf { selectedPageSettled && it.episodeId == selectedEpisodeId }
    // A temporary drag disables the owner without discarding this request's pause/resume intent.
    val sheetOpen = showEpisodes || showSpeed || showQuality || showInfo || showDanmaku
    val temporaryDoubleSpeed = doubleSpeedHeld && activeVideo != null && !sheetOpen
    val holdSpeed = maxOf(2f, state.playbackSpeed)
    val playback = rememberVideoPlayback(
        video = activeVideo,
        initialPositionMs = state.resumePositionMs,
        initialPlayWhenReady = state.resumePlayWhenReady,
        model = model,
        enabled = active,
        playbackSpeed = if (temporaryDoubleSpeed) holdSpeed else state.playbackSpeed,
        queuedNextVideo = if (activeVideo != null) state.queuedNextVideo else null,
        autoPlayNext = state.autoPlayNext,
    )
    val loadingAllowed = rememberEpisodeLoadingAllowed(
        episodeId = selectedEpisodeId,
        firstFrameRendered = state.firstFrameRendered && state.video?.episodeId == selectedEpisodeId,
        playbackFailed = state.playbackError != null,
        pageSettled = selectedPageSettled && !pager.isScrollInProgress,
    )
    val togglePlayback = {
        playback.player?.let {
            if (it.playbackState == Player.STATE_ENDED) { it.seekTo(0); it.play() }
            else if (it.playWhenReady) it.pause() else it.play()
        }
        Unit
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
    // Landscape is full-screen viewing, whether 全屏观看 turned the screen or the user did: a tap shows or hides
    // the controls, and episodes change from the controls, the episode list or autoplay rather than by swiping.
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var lockRequested by rememberSaveable(detail.id, landscape) { mutableStateOf(false) }
    val touchLocked = landscape && lockRequested
    val pip = rememberPlayerPictureInPicture(
        autoEnterEnabled = state.autoPictureInPicture && active && activeVideo != null && !sheetOpen,
        playing = playback.isPlaying, videoWidth = playback.videoWidth, videoHeight = playback.videoHeight,
        onTogglePlay = togglePlayback)
    // The small window shows only the picture.
    val inPip = pip.active
    val controlsTimeout = LocalAccessibilityManager.current?.calculateRecommendedTimeoutMillis(
        FullScreenControlsMillis, containsIcons = true, containsText = true, containsControls = true,
    ) ?: FullScreenControlsMillis
    val chromeHidden = cleanScreen || temporaryDoubleSpeed || inPip || touchLocked
    BackHandler(enabled = cleanScreen) { cleanScreen = false }
    val onPlayerBack: () -> Unit = {
        if (landscape && backReturnsToPortrait(activity?.requestedOrientation)) {
            activity?.requestPlayerFullScreen(false)
        } else {
            model.closePlayer()
        }
    }
    BackHandler(enabled = landscape && !touchLocked, onBack = onPlayerBack)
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
    LaunchedEffect(landscape, cleanScreen, playback.isPlaying, seeking, verticalGestureActive, sheetOpen, touchLocked, controlsTimeout) {
        if (landscape && !touchLocked && !cleanScreen && playback.isPlaying && !seeking && !verticalGestureActive && !sheetOpen) {
            delay(controlsTimeout)
            cleanScreen = true
        }
    }
    // Anything the viewer has to act on brings the controls back: an error, a pause they did not ask for, or an
    // ending with nothing playing next. Pinching while already paused stays clean, since this only runs on a change.
    val endedForGood = playback.ended && !(state.autoPlayNext && selected + 1 < detail.episodes.size)
    LaunchedEffect(playback.playWhenReady, endedForGood, state.playbackError) {
        if (!playback.playWhenReady || endedForGood || state.playbackError != null) cleanScreen = false
    }
    LaunchedEffect(activeVideo?.requestId, playback.playWhenReady, playback.ended, sheetOpen) {
        if (activeVideo == null || !playback.playWhenReady || playback.ended || sheetOpen) doubleSpeedHeld = false
    }
    // Pause while a swipe is in progress (the episode must not end and autoplay mid-drag); a swipe that comes back to
    // the same episode resumes it, a swipe to another episode leaves the release to the settled page change.
    // The hold starts on the drag's first event (not a frame later) and never changes the user's pause intent.
    val hold = rememberUpdatedState(playback.holdForGesture)
    LaunchedEffect(pager) {
        pager.interactionSource.interactions.collect { if (it is DragInteraction.Start) hold.value(true) }
    }
    val dragging = pager.isScrollInProgress && scrollSyncing == null
    LaunchedEffect(dragging, playback.player) {
        if (playback.player == null) return@LaunchedEffect
        if (dragging) hold.value(true)
        else if (pager.settledPage == latestSelected.value) hold.value(false)
    }
    // Fade the picture in from black on first open or manual jumps. Automatic sequential连播 keeps the
    // persistent surface uncovered so gapless playback (or the held last frame on fallback) never flashes black.
    var hasRenderedInDrama by remember(detail.id) { mutableStateOf(false) }
    if (state.firstFrameRendered) hasRenderedInDrama = true
    val showBlackCover = !state.firstFrameRendered && !(state.lastTransitionAutomatic && hasRenderedInDrama)
    val pictureCover = animateFloatAsState(
        targetValue = if (showBlackCover) 1f else 0f,
        animationSpec = tween(if (showBlackCover || state.lastTransitionAutomatic) 0 else 240),
        label = "first_frame_fade",
    )
    // During an instant automatic advance, keep the currently visible page transparent for the single frame
    // before LaunchedEffect syncs pager.scrollToPage(selected), preventing even a 1-frame placeholder flash.
    val videoPage = if (state.lastTransitionAutomatic && !pager.isScrollInProgress && pager.currentPage != selected) {
        pager.currentPage
    } else {
        selected
    }
    val view = LocalView.current
    // A sheet owns another window and can reveal system bars or change their icons without resuming the Activity.
    val fullScreen = playerHidesSystemBars(LocalConfiguration.current.orientation)
    LaunchedEffect(sheetOpen, activity, view, fullScreen, active) {
        if (active && !sheetOpen) activity?.window?.let { applyPlayerSystemBars(WindowCompat.getInsetsController(it, view), fullScreen) }
    }
    val visibleIndex = (if (state.lastTransitionAutomatic && !pager.isScrollInProgress) selected else pager.currentPage)
        .coerceIn(detail.episodes.indices)
    val visibleEpisode = detail.episodes[visibleIndex]
    val favorite = state.chaseFavorites.any { it.entry.card.id == detail.id }
    val cloudState = accountModel?.state?.collectAsStateWithLifecycle()?.value
    val favoriteBusy = cloudState?.favoriteBusyIds?.contains(detail.id) == true
    val anyFavorite = favorite || (cloudState?.let { account ->
        account.sessionStatus == AccountSessionStatus.LOGGED_IN && account.favorites.any { it.card.id == detail.id }
    } == true)
    val card = state.selectedCard ?: DramaCard(detail.id, detail.title, detail.cover, detail.episodes.size, detail.summary)
    // Both option lists open directly above the corresponding button.
    var playerOrigin by remember { mutableStateOf(Offset.Zero) }
    var pagerHeightPx by remember { mutableIntStateOf(0) }
    var topChromeHeightPx by remember(landscape) { mutableIntStateOf(0) }
    var bottomChromeHeightPx by remember(landscape) { mutableIntStateOf(0) }
    val landscapeVerticalDrag: (LandscapeGestureKind, LandscapeDragPhase, Float) -> Boolean = vertical@{ kind, phase, totalDy ->
        if (!landscape || touchLocked || sheetOpen || inPip) return@vertical false
        when (phase) {
            LandscapeDragPhase.START -> {
                if (seeking || doubleSpeedHeld) return@vertical false
                val start = when (kind) {
                    LandscapeGestureKind.BRIGHTNESS -> brightnessController.readLevel()
                    LandscapeGestureKind.VOLUME -> volumeController.readLevel()
                    LandscapeGestureKind.HORIZONTAL_SEEK -> return@vertical false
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
                    LandscapeGestureKind.HORIZONTAL_SEEK -> return@vertical false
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
    var speedAnchor by remember { mutableStateOf<Rect?>(null) }
    var qualityAnchor by remember { mutableStateOf<Rect?>(null) }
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
    val qualityButton: @Composable () -> Unit = {
        val currentQuality = playbackQualityLabel(state.playbackQuality)
        PlayerTextButton(
            onClick = { showQuality = !showQuality; if (showQuality) showSpeed = false },
            modifier = Modifier.testTag("player_quality")
                .onGloballyPositioned { qualityAnchor = it.boundsInRoot() }
                .semantics { contentDescription = "清晰度，当前$currentQuality" },
        ) {
            Text(currentQuality, style = COUITheme.textStyles.bodyS, color = COUITheme.colorScheme.labelOnColor,
                fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }

    // The player is a black video surface in both themes (letterboxing, scrims and the
    // picture cover stay pure black); only the controls on top of it use COUI theme slots,
    // with labelOnColor for text/icons over the black picture.
    Box(Modifier.fillMaxSize().background(Color.Black).semantics { testTagsAsResourceId = true }
        .onGloballyPositioned {
            playerOrigin = it.positionInRoot()
            pagerHeightPx = it.size.height
        }
        .playerPinch(active && !sheetOpen && !landscape && !inPip) { cleanScreen = it }) {
        // One persistent surface across the drama; moves with the active page during manual drags and stays
        // completely untouched during automatic sequential连播.
        if (playback.player != null) {
            Box(Modifier.fillMaxSize().offset {
                val offsetPages = (videoPage - pager.currentPage) - pager.currentPageOffsetFraction
                val y = if (pagerHeightPx > 0) (offsetPages * pagerHeightPx).roundToInt() else 0
                IntOffset(0, y)
            }) {
                VideoSurface(playback, Modifier.fillMaxSize(), keepContentOnReset = true)
                Box(Modifier.fillMaxSize().graphicsLayer { alpha = pictureCover.value }.background(Color.Black))
            }
        }
        VerticalPager(state = pager, modifier = Modifier.fillMaxSize().testTag("episode_pager"),
            key = { detail.episodes[it].id }, beyondViewportPageCount = 1,
            userScrollEnabled = active && scrollSyncing == null && !sheetOpen && !seeking &&
                !landscape && !inPip) { page ->
            val isVideoPage = page == videoPage
            Box(Modifier.fillMaxSize().then(if (isVideoPage) Modifier else Modifier.background(Color.Black))
                .testTag("episode_page_$page"), Alignment.Center) {
                if (isVideoPage && activeVideo != null && playback.player != null) {
                    // Keep comments below the top bar and above the footer in both orientations.
                    // Keep these measured limits when the chrome fades out so the lanes stay put.
                    if (state.danmaku.enabled && !inPip) {
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val density = LocalDensity.current
                            val top = with(density) { topChromeHeightPx.toDp() }
                                .takeIf { it > 0.dp } ?: if (landscape) 74.dp else 88.dp
                            val bottom = with(density) { bottomChromeHeightPx.toDp() }
                                .takeIf { it > 0.dp } ?: if (landscape) 124.dp else 160.dp
                            // The renderer rounds its track count, so the last line can extend a
                            // little past the band. Set aside that space before applying coverage.
                            val slack = 18.dp * DanmakuPrefs.fontScale(state.danmaku.font) * 0.8f
                            val available = (maxHeight - top - bottom - slack).coerceAtLeast(0.dp)
                            val bandHeight = available * DanmakuPrefs.coverageFraction(state.danmaku.coverage)
                            if (bandHeight > 0.dp) {
                                DanmakuOverlay(seriesId = detail.id, episodeId = selectedEpisodeId,
                                    durationMs = playback.durationMs, player = playback.player, settings = state.danmaku,
                                    bandHeightPx = with(density) { bandHeight.toPx() },
                                    modifier = Modifier.fillMaxWidth().height(bandHeight + slack)
                                        .align(Alignment.TopCenter).offset(y = top).clipToBounds())
                            }
                        }
                    }
                    // A tap toggles controls and a double tap toggles playback. Swipe sideways to seek
                    // when enabled. Once a long press starts, moving keeps the temporary speed until release.
                    if (!touchLocked) PlayerInteractionLayer(modifier = Modifier.fillMaxSize().testTag("player_toggle"),
                        enabled = !sheetOpen && !inPip, onTap = { cleanScreen = !cleanScreen },
                        onDoubleTap = { togglePlayback() },
                        onHoldSpeedChange = { holding ->
                            // Holding a paused video must not resume it or change the saved speed.
                            doubleSpeedHeld = holding && playback.isPlaying && !sheetOpen
                        }, tapLabel = if (playback.playWhenReady && !playback.ended) "暂停" else "播放",
                        onAccessibilityClick = togglePlayback,
                        accessibilityActions = listOf(
                            (if (cleanScreen) "显示控制栏" else "隐藏控制栏") to { cleanScreen = !cleanScreen },
                        ), onSeekDrag = seekDrag,
                        landscapeGestures = if (landscape) state.playerGestures else null,
                        onLandscapeVerticalDrag = if (landscape) landscapeVerticalDrag else null)
                }
                when {
                    // The small window shows only the picture, or a small spinner while the next one loads.
                    inPip -> if (isVideoPage && loadingAllowed && (state.preparing || playback.player == null || (playback.isBuffering && playback.playWhenReady)))
                        CircularProgressIndicator(
                            colors = ProgressIndicatorDefaults.loadingViewColors(
                                foregroundColor = COUITheme.colorScheme.labelOnColor, backgroundColor = Color.Transparent),
                            strokeWidth = 2.dp, size = 24.dp)
                    // Neighbouring episodes carry their number, so a manual swipe visibly brings the next one in.
                    !isVideoPage -> EpisodePlaceholder(detail.episodes[page].index, detail.title)
                    // While manually sliding to an episode that has no picture yet, show its number rather than an empty frame.
                    pager.isScrollInProgress && !state.lastTransitionAutomatic -> if (activeVideo == null || playback.player == null)
                        EpisodePlaceholder(detail.episodes[page].index, detail.title)
                    // Only the picture while it can show; loading with no picture and errors still appear.
                    chromeHidden && !state.preparing && activeVideo != null && playback.player != null && state.playbackError == null -> Unit
                    state.playbackError != null -> Column(Modifier.padding(horizontal = 34.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Text(state.playbackError,
                            style = COUITheme.textStyles.bodyM.copy(lineHeight = 23.sp),
                            color = COUITheme.colorScheme.labelOnColor,
                            modifier = Modifier.testTag("media_status")
                        )
                        if (!touchLocked) Button(onClick = model::retryPlayback, modifier = Modifier.testTag("retry_playback"),
                            colors = ButtonDefaults.buttonColorsPrimary(color = COUITheme.colorScheme.primary, contentColor = COUITheme.colorScheme.onPrimary),
                            cornerRadius = 13.dp, minWidth = ButtonDefaults.MinWidthSmall,
                            minHeight = ButtonDefaults.MinHeightSmall) {
                            Text("重新播放",
                                style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium)
                            )
                        }
                    }
                    state.preparing || (activeVideo != null && playback.player == null) || (playback.isBuffering && playback.playWhenReady) -> if (loadingAllowed) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(13.dp)) {
                            CircularProgressIndicator(
                                colors = ProgressIndicatorDefaults.loadingViewColors(
                                    foregroundColor = COUITheme.colorScheme.labelOnColor, backgroundColor = Color.Transparent),
                                strokeWidth = 2.dp, size = 32.dp)
                            Text(if (state.preparing) preparationLabel(state.preparationStage) else "正在缓冲",
                                style = COUITheme.textStyles.bodyXS,
                                color = COUITheme.colorScheme.labelOnColor.copy(alpha = .85f),
                                modifier = Modifier.testTag("media_status")
                            )
                            if (state.preparing && !touchLocked) PlayerTextButton(onClick = model::closePlayer) { Text("返回详情", color = COUITheme.colorScheme.labelOnColor.copy(alpha = .75f)) }
                        }
                    }
                    activeVideo != null && playback.player != null && (!playback.playWhenReady || playback.ended) -> {
                        IconButton(onClick = togglePlayback, modifier = Modifier.size(56.dp).testTag("player_resume")
                            .semantics { contentDescription = if (playback.ended) "重新播放" else "继续播放" }) {
                            Surface(color = PlayerPanelColor.copy(alpha = .82f), shape = CircleShape) {
                                Box(Modifier.size(48.dp), Alignment.Center) {
                                    Icon(COUIIcons.Play, null, tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(22.dp))
                                }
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
        // Holding plays at 2× with the controls gone; the pill says so until release.
        AnimatedVisibility(temporaryDoubleSpeed, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 8.dp),
            enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(PlayerPanelColor.copy(alpha = .85f))
                .padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.FastForward, null, Modifier.size(16.dp), tint = COUITheme.colorScheme.labelOnColor)
                Text(" ${playbackSpeedLabel(holdSpeed)} 临时加速中",
                    style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.Bold),
                    color = COUITheme.colorScheme.labelOnColor
                )
            }
        }

        if (!touchLocked) AnimatedVisibility(!chromeHidden, Modifier.align(Alignment.TopCenter), enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
            PlayerTopBar(episodeIndex = visibleEpisode.index, episodeCount = detail.episodes.size,
                modifier = Modifier.onSizeChanged { topChromeHeightPx = it.height },
                // Full screen hides the status bar; keeping its height there pushed the title down. A bar swiped in
                // for a moment draws over the top edge instead.
                statusBarInsets = if (landscape) WindowInsets(0, 0, 0, 0) else WindowInsets.statusBarsIgnoringVisibility,
                onBack = onPlayerBack,
                onShowEpisodes = { showEpisodes = true },
                title = detail.title.takeIf { landscape },
                // Only the title's own words respond: they slide the drama's details in from the left.
                onTitle = if (landscape) ({ showInfo = true }) else null,
                // Full screen has no title row above the seek bar, so 收藏 moves up here, as on iOS.
                favorite = anyFavorite,
                onFavorites = if (landscape) ({ if (!favoriteBusy) model.toggleFavorite(card) }) else null,
                onPictureInPicture = if (pip.supported && activeVideo != null) {
                    { if (!pip.enter()) Toast.makeText(context, "系统未允许小窗播放，可在系统设置中为本应用开启画中画", Toast.LENGTH_LONG).show() }
                } else null,
                showSystemStatus = landscape)
        }

        // Just under a picture wider than tall, as in the official app; landscape is already full screen.
        val fullScreenOffered = !landscape && !chromeHidden && activeVideo != null && playback.player != null &&
            state.firstFrameRendered && state.playbackError == null && !pager.isScrollInProgress &&
            isLandscapeVideo(playback.videoWidth, playback.videoHeight)
        if (fullScreenOffered) BoxWithConstraints(Modifier.fillMaxSize()) {
            val top = fullScreenButtonTop(maxWidth.value, maxHeight.value, playback.videoWidth, playback.videoHeight, 14f)
            FullScreenWatchButton(onClick = { activity?.requestPlayerFullScreen(true) },
                modifier = Modifier.align(Alignment.TopCenter).padding(top = top.dp))
        }

        // Keep the middle and subtitle area clear. Controls occupy only the lower edge of the frame.
        if (!touchLocked) AnimatedVisibility(!chromeHidden, Modifier.align(Alignment.BottomCenter), enter = fadeIn(tween(180)), exit = fadeOut(tween(180))) {
        Column(Modifier.fillMaxWidth()
            .onSizeChanged { bottomChromeHeightPx = it.height }
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .74f))))
            // Full screen lines up with the top bar's edges and keeps clear of a camera cutout at either side.
            .then(if (landscape) Modifier.windowInsetsPadding(WindowInsets.displayCutout.union(WindowInsets.navigationBars)
                    .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))
                    .padding(start = 9.dp, end = 14.dp, top = 24.dp, bottom = 4.dp)
                else Modifier.navigationBarsPadding().padding(start = 23.dp, end = 21.dp, top = 14.dp, bottom = 10.dp))) {
            // Full screen shows the title in the top bar, with 收藏 beside it, and keeps nothing above the seek bar:
            // a whole-width title row there was easily hit by mistake and closed the player (issue #5).
            if (!landscape) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                // The title opens the drama's detail page, which the player covers; back there returns to this
                // episode. Only the words and the chevron respond; the gap up to 收藏 stays inert.
                Row(Modifier.weight(1f, fill = false).padding(end = 8.dp).heightIn(min = 44.dp).testTag("player_drama_title")
                    .clickable(onClickLabel = "打开短剧详情") { model.showDetailFromPlayer() },
                    verticalAlignment = Alignment.CenterVertically) {
                    // Size is screen-width dependent (16sp / 18sp), so it stays an explicit param
                    // over the COUI base style; explicit params override the style in COUI Text.
                    Text(detail.title, style = COUITheme.textStyles.bodyXL, modifier = Modifier.weight(1f, fill = false), color = COUITheme.colorScheme.labelOnColor,
                        fontSize = if (LocalConfiguration.current.screenWidthDp < 380) 16.sp else 18.sp,
                        lineHeight = 25.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                    Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.labelOnColor.copy(alpha = .8f), modifier = Modifier.size(22.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    qualityButton()
                    PlayerTextButton(onClick = { model.toggleFavorite(card) }, enabled = !favoriteBusy, modifier = Modifier.testTag("player_favorite_options")
                        .semantics { contentDescription = if (anyFavorite) "取消收藏" else "收藏" }) {
                        Icon(if (anyFavorite) COUIIcons.FavoritesFill else COUIIcons.Favorites, null,
                            tint = if (anyFavorite) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(24.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(if (anyFavorite) "已收藏" else "收藏", style = COUITheme.textStyles.bodyXS, color = COUITheme.colorScheme.labelOnColor, maxLines = 1)
                    }
                }
            }
            val duration = playback.durationMs
            val fraction = seekFraction ?: if (duration > 0) (playback.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
            val displayedPosition = seekFraction?.let { (duration * it).toLong() } ?: playback.positionMs
            val seekBar: @Composable (Modifier) -> Unit = { barModifier -> PlayerSeekBar(value = fraction,
                onValueChange = { seeking = true; seekFraction = it },
                onValueChangeFinished = {
                    val video = activeVideo
                    if (video != null && duration > 0) {
                        val target = ((seekFraction ?: fraction) * duration).toLong().coerceIn(0, duration)
                        playback.player?.seekTo(target)
                        model.savePosition(video.episodeId, target, video.requestId, duration)
                    }
                    seeking = false; seekFraction = null
                }, enabled = duration > 0 && activeVideo != null && state.playbackError == null,
                modifier = barModifier.testTag("player_seek").semantics { contentDescription = "播放进度" }) }
            val durationLabel = if (duration > 0) playerTime(duration) else "--:--"
            // Full screen, as on iOS: elapsed time and length either side of the bar, the buttons right under it.
            if (landscape) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(playerTime(displayedPosition),
                    style = COUITheme.textStyles.bodyXS,
                    modifier = Modifier.widthIn(min = 40.dp).testTag("player_time"),
                    color = COUITheme.colorScheme.labelOnColor.copy(alpha = .9f),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
                seekBar(Modifier.weight(1f).padding(horizontal = 10.dp))
                Text(durationLabel,
                    style = COUITheme.textStyles.bodyXS,
                    modifier = Modifier.widthIn(min = 40.dp),
                    color = COUITheme.colorScheme.labelOnColor.copy(alpha = .62f),
                    textAlign = TextAlign.Center,
                    maxLines = 1
                )
            } else seekBar(Modifier)
            Row(Modifier.fillMaxWidth().then(if (landscape) Modifier.offset(y = (-4).dp) else Modifier),
                verticalAlignment = Alignment.CenterVertically) {
                if (landscape) {
                    IconButton(onClick = togglePlayback, enabled = activeVideo != null && playback.player != null, modifier = Modifier.testTag("player_play_pause")
                        .semantics { contentDescription = if (playback.playWhenReady && !playback.ended) "暂停" else "播放" }) {
                        Icon(if (playback.playWhenReady && !playback.ended) COUIIcons.Pause else COUIIcons.Play, null,
                            tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(24.dp))
                    }
                    IconButton(onClick = { model.playEpisode(selected + 1) }, enabled = selected + 1 < detail.episodes.size,
                        modifier = Modifier.testTag("player_next").semantics { contentDescription = "下一集" }) {
                        Icon(AppIcons.SkipNext, null, tint = COUITheme.colorScheme.labelOnColor.copy(alpha = if (selected + 1 < detail.episodes.size) 1f else .35f),
                            modifier = Modifier.size(22.dp))
                    }
                } else Text("${playerTime(displayedPosition)} / $durationLabel",
                    style = COUITheme.textStyles.bodyXS,
                    modifier = Modifier.testTag("player_time"),
                    color = COUITheme.colorScheme.labelOnColor.copy(alpha = .9f)
                )
                Spacer(Modifier.weight(1f))
                DanmakuControl(enabled = state.danmaku.enabled, onToggle = { model.setDanmakuEnabled(!state.danmaku.enabled) },
                    onSettings = { showDanmaku = true })
                if (landscape) qualityButton()
                PlayerTextButton(onClick = { showSpeed = !showSpeed; if (showSpeed) showQuality = false }, modifier = Modifier.testTag("player_speed")
                    .onGloballyPositioned { speedAnchor = it.boundsInRoot() }
                    .semantics { contentDescription = "播放速度，当前${playbackSpeedLabel(state.playbackSpeed)}" }) {
                    Text("倍速 ${playbackSpeedLabel(state.playbackSpeed)}",
                        style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Medium),
                        color = COUITheme.colorScheme.labelOnColor
                    )
                }
                if (landscape) IconButton(onClick = { activity?.requestPlayerFullScreen(false) },
                    modifier = Modifier.testTag("player_exit_full_screen").semantics { contentDescription = "退出全屏" }) {
                    Icon(AppIcons.FullscreenExit, null, tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(22.dp))
                }
            }
        }
        }

        if (showSpeed && !chromeHidden) speedAnchor?.let { anchor ->
            PlaybackOptionPicker(state.playbackSpeed, PlaybackSpeeds.asReversed(), anchor, playerOrigin,
                tag = "player_speed", optionName = "倍速", label = ::playbackSpeedLabel,
                onSelect = { model.setPlaybackSpeed(it); showSpeed = false }, onDismiss = { showSpeed = false },
                itemMinHeight = 40.dp)
        }
        if (showQuality && !chromeHidden) qualityAnchor?.let { anchor ->
            PlaybackOptionPicker(state.playbackQuality, PlaybackQualities, anchor, playerOrigin,
                tag = "player_quality", optionName = "清晰度", label = ::playbackQualityLabel,
                onSelect = { quality ->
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
                    showQuality = false
                }, onDismiss = { showQuality = false }, itemMinHeight = 48.dp)
        }

        PlayerSidePanel(visible = landscape && showEpisodes, onDismiss = { showEpisodes = false }, tag = "player_episode_panel") {
            EpisodeChooser(detail, selected, Modifier.weight(1f)) { index ->
                showEpisodes = false
                model.playEpisode(index)
            }
        }
        PlayerSidePanel(visible = landscape && showInfo, onDismiss = { showInfo = false }, tag = "player_info_panel", fromStart = true) {
            DramaInfo(detail, selected, Modifier.weight(1f), onEpisodes = { showInfo = false; showEpisodes = true })
        }
        // 弹幕设置：右侧面板不压暗画面，改参数时还能看清弹幕本身的变化。
        PlayerSidePanel(visible = landscape && showDanmaku, onDismiss = { showDanmaku = false },
            tag = "player_danmaku_side", dim = false) {
            DanmakuSettingsPanel(state.danmaku, model::setDanmaku)
        }

        if (active && landscape && !inPip && !sheetOpen) {
            if (touchLocked) {
                LockedPlayerOverlay(controlsTimeout, onUnlock = {
                    lockRequested = false
                    cleanScreen = false
                })
            } else if (!chromeHidden && !seeking) {
                PlayerLockButton(locked = false, modifier = Modifier.align(Alignment.CenterStart), onClick = { lockRequested = true })
            }
        }
    }

    // Portrait keeps bottom sheets; full screen uses the side panels above.
    // 播放器不在任何 COUI Scaffold 之内，OverlayBottomSheet 找不到弹窗宿主、不会显示；
    // 按技能的 Overlay/Window 规则用 WindowBottomSheet（自带窗口，与原来 ModalBottomSheet
    // 的窗口行为一致，包括会透出系统栏）。播放器也没有录进背景层的祖先，模糊接线退回
    // 不透明底色 PlayerPanelColor；Window 变体本来就不能用页面背景层模糊。
    WindowBottomSheet(show = showEpisodes && !landscape, onDismissRequest = { showEpisodes = false },
        backgroundColor = PlayerPanelColor, showDragHandle = true) {
        CompositionLocalProvider(LocalContentColor provides COUITheme.colorScheme.labelOnColor) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
                EpisodeChooser(detail, selected, maxGridHeight = (LocalConfiguration.current.screenHeightDp * .52f).dp) { index ->
                    showEpisodes = false
                    model.playEpisode(index)
                }
                Spacer(Modifier.height(20.dp))
            }
        }
    }

    // 原来 scrimColor = Transparent：弹幕设置时画面不压暗。WindowBottomSheet 用 enableWindowDim = false 对应。
    WindowBottomSheet(show = showDanmaku && !landscape, onDismissRequest = { showDanmaku = false },
        backgroundColor = PlayerPanelColor, enableWindowDim = false, showDragHandle = true) {
        CompositionLocalProvider(LocalContentColor provides COUITheme.colorScheme.labelOnColor) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).navigationBarsPadding()) {
                DanmakuSettingsPanel(state.danmaku, model::setDanmaku)
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}

/** Full screen 剧集详情: cover, title, episode count and the story, with a way on to 选集. */
@Composable
private fun DramaInfo(detail: DramaDetail, selected: Int, modifier: Modifier = Modifier, onEpisodes: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Cover(detail.cover, detail.title, Modifier.width(84.dp).height(116.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(detail.title,
                style = COUITheme.textStyles.headlineM.copy(fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 26.sp),
                modifier = Modifier.testTag("player_info_title"),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            Text("共 ${detail.episodes.size} 集 · 正在看第 ${detail.episodes[selected].index} 集",
                style = COUITheme.textStyles.bodyS,
                color = COUITheme.colorScheme.labelOnColor.copy(alpha = .62f)
            )
        }
    }
    Spacer(Modifier.height(18.dp))
    Column(modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("故事简介", style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold))
        Text(detail.summary.ifBlank { "暂无简介" },
            style = COUITheme.textStyles.bodyM.copy(lineHeight = 23.sp),
            modifier = Modifier.testTag("player_info_summary"),
            color = COUITheme.colorScheme.labelOnColor.copy(alpha = .72f)
        )
    }
    PlayerTextButton(onClick = onEpisodes, modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("player_info_episodes")) {
        Text("选集 · 全 ${detail.episodes.size} 集",
            style = COUITheme.textStyles.bodyM,
            color = COUITheme.colorScheme.labelOnColor
        )
        Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.labelOnColor.copy(alpha = .8f), modifier = Modifier.size(20.dp))
    }
}

/**
 * 原 Material TextButton 的位置：无底色的紧凑文字 / 图文按钮。COUI TextButton 只有纯文字签名，
 * 带图标的沿用 COUI Button（RowScope 内容）；透明底色 + labelOnColor 内容色（视频面常暗）+
 * 0 最小尺寸 + 8dp/4dp 内边距，贴近原来 TextButton 的尺寸（COUI Button 默认最小 132×44dp
 * 会把播放器里的小按钮撑大）。
 */
@Composable
private fun PlayerTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
                             content: @Composable RowScope.() -> Unit) {
    Button(onClick = onClick, modifier = modifier, enabled = enabled,
        colors = ButtonDefaults.buttonColors(color = Color.Transparent, contentColor = COUITheme.colorScheme.labelOnColor),
        minWidth = 48.dp, minHeight = 48.dp,
        insideMargin = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
        content = content)
}

/**
 * The episode grid, current episode highlighted and scrolled into view. The grid stops at [maxGridHeight], or without
 * one fills whatever height [modifier] gives the chooser.
 */
@Composable
private fun EpisodeChooser(detail: DramaDetail, selected: Int, modifier: Modifier = Modifier, maxGridHeight: Dp? = null,
                           onChoose: (Int) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(13.dp)) {
        Text(detail.title,
            style = COUITheme.textStyles.headlineM.copy(fontWeight = FontWeight.Bold),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text("共 ${detail.episodes.size} 集 · 当前第 ${detail.episodes[selected].index} 集",
            style = COUITheme.textStyles.bodyXS,
            color = COUITheme.colorScheme.labelOnColor.copy(alpha = .65f)
        )
        val grid = rememberLazyGridState(initialFirstVisibleItemIndex = (selected / 5) * 5)
        LazyVerticalGrid(columns = GridCells.Fixed(5), state = grid,
            modifier = (if (maxGridHeight != null) Modifier.heightIn(max = maxGridHeight) else Modifier.weight(1f, fill = false))
                .fillMaxWidth().testTag("player_episode_list"),
            horizontalArrangement = Arrangement.spacedBy(9.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            itemsIndexed(detail.episodes, key = { _, episode -> episode.id }) { index, episode ->
                Surface(onClick = { onChoose(index) },
                    color = if (index == selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelOnColor.copy(alpha = .08f), shape = PlayerControlShape,
                    modifier = Modifier.height(44.dp).testTag("player_episode_$index")) {
                    Box(contentAlignment = Alignment.Center) { Text("${episode.index}",
                        style = COUITheme.textStyles.bodyM,
                        color = COUITheme.colorScheme.labelOnColor
                    ) }
                }
            }
        }
    }
}

/** Stable safe area: transient system bars must never move these controls into the status bar. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PlayerTopBar(
    episodeIndex: Int,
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
) {
    val safeInsets = statusBarInsets.union(cutoutInsets).only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
    Column(modifier.fillMaxWidth().testTag("player_top_bar")
        .background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .68f),
            .55f to Color.Black.copy(alpha = .46f), 1f to Color.Transparent))
        .windowInsetsPadding(safeInsets).padding(start = 8.dp, end = 12.dp, top = 4.dp, bottom = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.size(48.dp).testTag("player_back")
                .semantics { contentDescription = if (title != null) "退出全屏" else "返回详情" }) {
                Icon(COUIIcons.Back, null, tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(22.dp))
            }
            val labelSize = if (LocalConfiguration.current.screenWidthDp < 360) 14.sp else 16.sp
            Row(Modifier.weight(1f).testTag("player_episode_label"), verticalAlignment = Alignment.CenterVertically) {
                if (title != null) {
                    // The episode count keeps its width; a long title gives way with an ellipsis.
                    Row(Modifier.weight(1f, fill = false).heightIn(min = 44.dp).testTag("player_top_title")
                        .then(if (onTitle != null) Modifier.clickable(onClickLabel = "打开短剧详情", onClick = onTitle) else Modifier),
                        verticalAlignment = Alignment.CenterVertically) {
                        // labelSize is screen-width dependent (14sp / 16sp), so it stays an explicit
                        // param over the COUI base style; explicit params override the style in COUI Text.
                        Text(title, style = COUITheme.textStyles.bodyXL, modifier = Modifier.weight(1f, fill = false), color = COUITheme.colorScheme.labelOnColor, fontSize = labelSize,
                            fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (onTitle != null) Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.labelOnColor.copy(alpha = .8f),
                            modifier = Modifier.size(20.dp))
                    }
                    Spacer(Modifier.width(10.dp))
                }
                Text("第 $episodeIndex 集 / 共 $episodeCount 集", style = COUITheme.textStyles.bodyXL, color = COUITheme.colorScheme.labelOnColor, fontSize = labelSize,
                    fontWeight = FontWeight.Medium, maxLines = 1, softWrap = false)
            }
            if (showSystemStatus) {
                Spacer(Modifier.width(8.dp))
                PlayerSystemStatusIndicator()
            }
            if (onPictureInPicture != null) IconButton(onClick = onPictureInPicture,
                modifier = Modifier.testTag("player_pip").semantics { contentDescription = "小窗播放" }) {
                Icon(AppIcons.PictureInPicture, null, tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(22.dp))
            }
            if (onFavorites != null) IconButton(onClick = onFavorites,
                modifier = Modifier.testTag("player_favorite_options").semantics { contentDescription = if (favorite) "取消收藏" else "收藏" }) {
                Icon(if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites, null,
                    tint = if (favorite) COUITheme.colorScheme.primary else COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(24.dp))
            }
            Box(Modifier.testTag("player_chapters")) {
                PlayerTextButton(onClick = onShowEpisodes, modifier = Modifier.testTag("player_episode_picker")) {
                    Text("选集",
                        style = COUITheme.textStyles.bodyM.copy(fontWeight = FontWeight.Medium),
                        color = COUITheme.colorScheme.labelOnColor
                    )
                    Icon(COUIIcons.ChevronForward, null, tint = COUITheme.colorScheme.labelOnColor, modifier = Modifier.size(16.dp))
                }
            }
        }
    }
}

@Composable
private fun SeekDragBadge(targetMs: Long, durationMs: Long, deltaMs: Long, modifier: Modifier = Modifier) {
    Column(modifier.clip(PlayerControlShape).background(PlayerPanelColor.copy(alpha = .9f))
        .padding(horizontal = 20.dp, vertical = 12.dp).testTag("player_drag_seek"),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("${playerTime(targetMs)} / ${playerTime(durationMs)}",
            style = COUITheme.textStyles.headlineS.copy(fontWeight = FontWeight.SemiBold),
            color = COUITheme.colorScheme.labelOnColor
        )
        val seconds = kotlin.math.abs(deltaMs) / 1000
        Text(if (deltaMs >= 0) "快进 $seconds 秒" else "快退 $seconds 秒",
            style = COUITheme.textStyles.bodyXS,
            color = COUITheme.colorScheme.labelOnColor.copy(alpha = .75f)
        )
    }
}

private fun applyPlayerSystemBars(controller: WindowInsetsControllerCompat, fullScreen: Boolean) {
    controller.isAppearanceLightStatusBars = false
    controller.isAppearanceLightNavigationBars = false
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (fullScreen) controller.hide(WindowInsetsCompat.Type.systemBars())
    else controller.show(WindowInsetsCompat.Type.systemBars())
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
        color = PlayerPanelColor.copy(alpha = .86f),
        contentColor = COUITheme.colorScheme.labelOnColor,
        shape = RoundedCornerShape(14.dp),
    ) {
        Column(Modifier.size(width = 48.dp, height = 54.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center) {
            Icon(if (locked) COUIIcons.Lock else COUIIcons.Unlock, null, Modifier.size(21.dp))
            Text(label, style = COUITheme.textStyles.bodyXS)
        }
    }
}

private const val EpisodeSlideMillis = 320
private const val EpisodeSwitchLoadingDelayMillis = 300L
private const val FullScreenControlsMillis = 4_000L

@Composable
private fun EpisodePlaceholder(index: Int, title: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 40.dp).testTag("episode_placeholder_$index")) {
        Text("第 $index 集",
            style = COUITheme.textStyles.headlineM.copy(fontWeight = FontWeight.SemiBold),
            color = COUITheme.colorScheme.labelOnColor.copy(alpha = .78f)
        )
        Text(title,
            style = COUITheme.textStyles.bodyS,
            color = COUITheme.colorScheme.labelOnColor.copy(alpha = .45f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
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
