package com.hongguo.android

import androidx.compose.foundation.isSystemInDarkTheme
import android.content.Intent
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.IntOffset
import androidx.compose.animation.EnterExitState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountForegroundEffect
import com.hongguo.account.AccountViewModel
import com.hongguo.tv.TvMode

private val GlassRailWidth = 60.dp
private val GlassRailMargin = 8.dp

class MainActivity : ComponentActivity() {
    private val model by viewModels<HongguoViewModel>()
    private val pendingOpenReservations = mutableStateOf(false)
    private val pendingOpenDownloads = mutableStateOf(false)

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP && event.repeatCount == 0 && model.state.value.canUnmuteWithVolumeUp) {
            model.setSessionSoundEnabled(true)
        }
        // Leave the actual media volume and system UI to Android.
        return super.onKeyDown(keyCode, event)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ReservationReminder.ACTION_OPEN) pendingOpenReservations.value = true
        if (intent.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false)) {
            pendingOpenDownloads.value = true
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        setTheme(R.style.Theme_Hongguo)
        super.onCreate(savedInstanceState)
        if (TvMode.redirectFromPhoneIfNeeded(this)) return
        OfflineDownloadManager.get(this)
        if (savedInstanceState == null && intent?.action == ReservationReminder.ACTION_OPEN) {
            pendingOpenReservations.value = true
        }
        if (intent?.getBooleanExtra(OfflineDownloadService.EXTRA_OPEN_DOWNLOADS, false) == true) {
            pendingOpenDownloads.value = true
        }
        applyThemeWindow(storedThemePalette())
        setContent {
            LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
                model.clearRecommendationPreloads(includeSelected = true)
            }
            LaunchedEffect(pendingOpenReservations.value) {
                if (pendingOpenReservations.value) {
                    pendingOpenReservations.value = false
                    model.openReservations()
                }
            }
            LaunchedEffect(pendingOpenDownloads.value) {
                if (pendingOpenDownloads.value) {
                    pendingOpenDownloads.value = false
                    model.openDownloadManagerFromNotification()
                }
            }
            val state by model.state.collectAsStateWithLifecycle()
            val snackbar = remember { SnackbarHostState() }
            // The style picks each page's layout; the mode picks light or dark colors for it.
            val layout = state.themeStyle
            val dark = resolveDark(state.themeMode, layout, isSystemInDarkTheme())
            val showDetailPage = state.selectedCard != null &&
                (state.playerReturnsToDetail || state.detailReturnsToPlayer || state.detailError != null)
            // 沉浸暗场's video feed stays dark in every mode, with its status bar and bottom bar.
            val feedDark = layout == AppThemeStyle.IMMERSIVE && state.tab == AppTab.HOME && !showDetailPage
            // A detail page's blurred header and the account page's cinema hero run behind the transparent status bar.
            var detailPictureUnderBar by remember(state.selectedCard?.id) { mutableStateOf(true) }
            var accountHeroUnderBar by remember(state.tab, state.accountPageVisit) { mutableStateOf(true) }
            val statusBarOverPicture = (showDetailPage && detailPictureUnderBar) ||
                (!showDetailPage && state.tab == AppTab.ACCOUNT && accountHeroUnderBar) ||
                (!showDetailPage && (state.tab == AppTab.RANK || state.tab == AppTab.NEW_DRAMA_CALENDAR || state.tab == AppTab.SEARCH))
            // The player owns the system bars while open; the theme re-applies them when it closes.
            HongguoTheme(layout, dark = dark, windowDark = dark || feedDark, statusBarOverPicture = statusBarOverPicture, applyToWindow = !state.playerOpen) {
                CompositionLocalProvider(
                    LocalDetailPictureUnderBar provides { detailPictureUnderBar = it },
                    LocalHomeRatings provides model.homeRatings,
                    LocalAccountHeroUnderBar provides { accountHeroUnderBar = it },
                ) {
                val pageStates = rememberSaveableStateHolder()
                val accountModel: AccountViewModel = viewModel()
                val accountState by accountModel.state.collectAsStateWithLifecycle()
                AccountForegroundEffect(accountModel, accountState.sessionStatus)
                LaunchedEffect(accountModel) {
                    accountModel.localMessages.collect { snackbar.showSnackbar(it, duration = SnackbarDuration.Short) }
                }
                val updateModel: UpdateViewModel = viewModel()
                val updateState by updateModel.state.collectAsStateWithLifecycle()
                val signedIn = accountState.sessionStatus == AccountSessionStatus.LOGGED_IN
                var immersiveCommentsOpen by remember { mutableStateOf(false) }
                var commentLoginVisible by rememberSaveable { mutableStateOf(false) }
                val openCommentLogin: () -> Unit = { commentLoginVisible = true }
                val feedCommentsOpen = feedDark && immersiveCommentsOpen && !state.playerOpen
                LaunchedEffect(signedIn, commentLoginVisible) {
                    if (signedIn && commentLoginVisible) commentLoginVisible = false
                }
                // Surface account favorite/sync feedback on detail, immersive home and local favorites pages where no inline AccountNotice exists.
                val accountMessageInline = state.selectedCard == null && !state.playerOpen &&
                    state.tab in setOf(AppTab.ACCOUNT, AppTab.ACCOUNT_SETTINGS, AppTab.FAVORITES)
                LaunchedEffect(accountState.message, accountMessageInline, state.playerOpen) {
                    val msg = accountState.message ?: return@LaunchedEffect
                    if (!state.playerOpen && !accountMessageInline) {
                        snackbar.showSnackbar(msg, duration = SnackbarDuration.Short)
                        accountModel.consumeMessage()
                    }
                }
                BackHandler(enabled = state.playerOpen || state.selectedCard != null || state.tab != AppTab.HOME) {
                    when {
                        state.playerOpen -> model.closePlayer()
                        state.selectedCard != null -> model.closeDetail()
                        state.tab == AppTab.SEARCH -> model.closeSearch()
                        state.tab == AppTab.RANK -> model.closeRank()
                        state.tab == AppTab.NEW_DRAMA_CALENDAR -> model.closeNewDramaCalendar()
                        state.tab == AppTab.ACCOUNT -> model.closeAccount()
                        state.tab == AppTab.SETTINGS -> model.closeSettings()
                        state.tab == AppTab.THEME_STYLE -> model.closeThemeStyle()
                        state.tab == AppTab.PLAYBACK_SETTINGS -> model.closePlaybackSettings()
                        state.tab == AppTab.ACCOUNT_SETTINGS -> model.closeAccountSettings()
                        state.tab == AppTab.STORAGE_SETTINGS -> model.closeStorageSettings()
                        state.tab == AppTab.DOWNLOAD_SETTINGS -> model.closeDownloadSettings()
                        state.tab == AppTab.DOWNLOADS -> model.closeDownloadManager()
                        state.tab == AppTab.ABOUT -> model.closeAbout()
                        state.tab == AppTab.WATCH_STATS -> model.closeWatchStats()
                        state.tab.isLibrary -> model.closeLibrary()
                        state.tab.isMyLibrary -> model.closeMyLibrary()
                        else -> model.selectTab(AppTab.HOME)
                    }
                }
                val playerShown = state.playerOpen && state.detail != null
                val directPlayLoading = state.selectedCard != null && !playerShown && !showDetailPage && state.loadingDetail
                val immersivePlayback = model.immersivePlayback
                val sharedPlayerShown = playerShown && state.detail?.id?.let(immersivePlayback::isSurfaceRoute) == true
                val sharedFeedPicture = feedDark && immersivePlayback.surfacePlayer != null
                // Keep the underlying navigation tree mounted while the player overlays it, so returning to
                // Immersive Home resumes smoothly at the exact same card without rebuilding the pager.
                ImmersiveVideoHost(immersivePlayback) {
                Box(Modifier.fillMaxSize()) {
                    val showNav = !sharedPlayerShown && !feedCommentsOpen && !showDetailPage && state.tab !in setOf(
                        AppTab.SEARCH, AppTab.RANK, AppTab.NEW_DRAMA_CALENDAR, AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE,
                        AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS, AppTab.STORAGE_SETTINGS, AppTab.ABOUT, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES,
                        AppTab.DOWNLOADS, AppTab.DOWNLOAD_SETTINGS, AppTab.WATCH_STATS, AppTab.RESERVATIONS,
                    )
                    // 液态玻璃: the bar floats as a liquid-glass capsule and the page runs underneath it.
                    val floatingNav = showNav && state.navBarStyle == NavBarStyle.GLASS
                    val backdrop = rememberGlassBackdrop()
                    val wide = isWideLayout()
                    val glassRail = floatingNav && wide
                    val glassBottom = floatingNav && !wide
                    val navClearance = if (glassBottom) floatingNavClearance() else 0.dp
                    val railClearance = if (glassRail) GlassRailWidth + GlassRailMargin * 2 else 0.dp
                    var previewSurfaceVisible by remember { mutableStateOf(false) }
                    val reportPreviewSurface = remember { { visible: Boolean -> previewSurfaceVisible = visible } }
                    val glassOverVideo = floatingNav && feedDark && previewSurfaceVisible
                    // The scaffold also paints the safe areas outside the feed's padded bounds.
                    val screenCanvas = when {
                        sharedFeedPicture -> Color.Transparent
                        feedDark -> Color.Black
                        else -> Canvas
                    }
                    val selectNavTab: (AppTab) -> Unit = { tab ->
                        if (tab == AppTab.FAVORITES) model.openLibraryTab() else model.selectTab(tab)
                    }
                    Row(Modifier.fillMaxSize().then(
                        if (sharedPlayerShown) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier,
                    )) {
                    if (wide && showNav && !floatingNav) {
                        HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                            AppNavigationRail(state.tab, selectNavTab, layout)
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                    Scaffold(containerColor = screenCanvas, contentColor = Ink,
                        snackbarHost = { SnackbarHost(snackbar, Modifier.testTag("app_snackbar")
                            .padding(start = railClearance, bottom = if (glassBottom) 76.dp else 0.dp)) }, bottomBar = {
                        if (showNav && !floatingNav && !wide) HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                            AppNavigation(state.tab, selectNavTab, style = layout)
                        }
                    }) { insets ->
                        val direction = LocalLayoutDirection.current
                        // The top inset is applied per page: 沉浸暗场's feed and detail picture run up under the transparent
                        // status bar instead of leaving a solid band above them.
                        val topInset = insets.calculateTopPadding()
                        val safe = WindowInsets.safeDrawing.asPaddingValues()
                        val safeStart = if (glassRail) maxOf(safe.calculateStartPadding(direction), insets.calculateStartPadding(direction))
                            else insets.calculateStartPadding(direction)
                        val safeEnd = if (glassRail) maxOf(safe.calculateEndPadding(direction), insets.calculateEndPadding(direction))
                            else insets.calculateEndPadding(direction)
                        val pagePadding = PaddingValues(start = safeStart, top = 0.dp, end = safeEnd,
                            bottom = if (glassBottom) 0.dp else insets.calculateBottomPadding())
                        Box(Modifier.fillMaxSize()) {
                        if (feedCommentsOpen) Spacer(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                            .height(pagePadding.calculateBottomPadding()).background(EpisodeCommentsFooterColor))
                        CompositionLocalProvider(LocalNavClearance provides navClearance) {
                        // A detail page keeps drawing its last state while it slides out after 返回.
                        val lastDetail = remember { LastDetailState() }
                        var lastLibraryTab by remember { mutableStateOf(state.libraryTabOrder.defaultTab) }
                        SideEffect {
                            if (showDetailPage) state.selectedCard?.let { lastDetail.key = "detail_${it.id}"; lastDetail.state = state }
                            if (state.tab.isLibrary) lastLibraryTab = state.tab
                        }
                        // Keep the four library channels inside the same pager and transition host.
                        val screenKey = when {
                            showDetailPage -> "detail_${state.selectedCard!!.id}"
                            state.tab.isLibrary -> "tab_${AppTab.FAVORITES.name}"
                            else -> "tab_${state.tab.name}"
                        }
                        Column(Modifier.fillMaxSize()
                            .then(if (floatingNav && !glassOverVideo) Modifier.glassBackdropSource(backdrop).background(screenCanvas) else Modifier)
                            .padding(pagePadding).semantics { testTagsAsResourceId = true }) {
                        AnimatedContent(targetState = screenKey, label = "page_transition", modifier = Modifier.fillMaxSize().clipToBounds(),
                            transitionSpec = { pageTransition(initialState, targetState) }) { key ->
                        val pageActive = !playerShown && transition.targetState == EnterExitState.Visible
                        CompositionLocalProvider(LocalPageActive provides pageActive) {
                        pageStates.SaveableStateProvider(key) {
                        Box(Modifier.fillMaxSize()) {
                        val immersiveHome = layout == AppThemeStyle.IMMERSIVE && key == "tab_${AppTab.HOME.name}"
                        Column(Modifier.fillMaxSize().background(when {
                            immersiveHome && sharedFeedPicture -> Color.Transparent
                            immersiveHome -> Color.Black
                            else -> Canvas
                        })
                            .padding(start = if (immersiveHome) 0.dp else railClearance,
                                top = if (drawsUnderStatusBar(key, layout)) 0.dp else topInset)) {
                            // Each page draws its own state: a leaving detail page keeps its drama, never the next one.
                            val detailState = when {
                                !key.startsWith("detail_") -> null
                                state.selectedCard?.let { "detail_${it.id}" } == key -> state
                                lastDetail.key == key -> lastDetail.state
                                else -> null
                            }
                            if (detailState != null) when (layout) {
                                AppThemeStyle.IMMERSIVE -> ImmersiveDetail(detailState, model, accountModel)
                                AppThemeStyle.CARDS -> CardsDetail(detailState, model, accountModel)
                                AppThemeStyle.WARM -> DetailScreen(detailState, model, accountModel)
                            }
                            else if (key.startsWith("detail_")) Unit
                            else {
                            val keyTab = AppTab.valueOf(key.removePrefix("tab_"))
                            val resolvedTab = if (keyTab == AppTab.FAVORITES) {
                                if (state.tab.isLibrary) state.tab else lastLibraryTab
                            } else keyTab
                            val tabState = if (state.tab == resolvedTab) state else state.copy(tab = resolvedTab)
                            when (keyTab) {
                                AppTab.HOME -> when (layout) {
                                    AppThemeStyle.IMMERSIVE -> HongguoTheme(layout, dark = true, applyToWindow = false) {
                                        ImmersiveHome(state, model, accountModel, railClearance = railClearance,
                                            onVideoSurfaceVisible = if (floatingNav) reportPreviewSurface else null,
                                            onCommentsVisibilityChanged = { immersiveCommentsOpen = it },
                                            onCommentsLogin = openCommentLogin)
                                    }
                                    AppThemeStyle.CARDS -> CardsHome(state, model)
                                    AppThemeStyle.WARM -> {
                                        BrandHeader()
                                        HomeScreen(state, model)
                                    }
                                }
                                AppTab.CATEGORY -> DiscoverScreen(state, model, layout)
                                AppTab.RANK -> RankScreen(state, model)
                                AppTab.NEW_DRAMA_CALENDAR -> NewDramaCalendarScreen(model, accountModel)
                                AppTab.SEARCH -> SearchScreen(state, model,
                                    trending = state.home.items.ifEmpty { state.category.items }.take(10))
                                AppTab.FAVORITES, AppTab.HISTORY, AppTab.OVERVIEW, AppTab.FOLLOWING -> when (layout) {
                                    AppThemeStyle.IMMERSIVE -> ImmersiveLibrary(tabState, model, accountModel)
                                    AppThemeStyle.CARDS -> CardsLibrary(tabState, model, accountModel)
                                    AppThemeStyle.WARM -> LibraryScreen(tabState, model, accountModel)
                                }
                                AppTab.MINE -> MyScreen(state, model, updateState, updateModel,
                                    accountName = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                        accountState.websiteProfile?.nickname ?: "官网登录已保存" else accountState.profile?.nickname,
                                    accountAvatar = if (accountState.sessionStatus == AccountSessionStatus.WEBSITE_ONLY)
                                        accountState.websiteProfile?.avatarUrl else accountState.profile?.avatarUrl,
                                    accountStatus = when (accountState.sessionStatus) {
                                        AccountSessionStatus.WEBSITE_ONLY -> "官网已登录，手机云账号未接通"
                                        AccountSessionStatus.LOGGED_IN -> if (accountState.syncEnabled) "观看进度同步已开启" else "观看进度同步已关闭"
                                        AccountSessionStatus.RESTORING -> "正在读取并验证本机账号"
                                        AccountSessionStatus.NEEDS_VERIFICATION -> if (accountState.localReadFailed)
                                            "本机账号读取失败，点击重试" else "已保存账号，等待重新验证"
                                        AccountSessionStatus.SIGNED_OUT -> if (accountState.sessionExpired)
                                            "登录已失效，请重新登录" else "登录后查看账号收藏、历史与预约"
                                    },
                                    accountSignedIn = signedIn,
                                    accountRecovering = accountState.sessionStatus == AccountSessionStatus.RESTORING ||
                                        accountState.sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION,
                                    onOpenAccountSection = { section ->
                                        if (section == AccountSection.RESERVATIONS) model.openReservations()
                                        else model.openAccountSection(section)
                                    })
                                AppTab.ACCOUNT -> AccountScreen(accountModel, onBack = model::closeAccount, accountPageVisit = state.accountPageVisit,
                                    onOpenHistory = model::openPlayHistory,
                                    onOpenLibrary = model::openLibrary,
                                    onRemoveFavorite = model::removeFavorite,
                                    onAccountSettings = { model.selectTab(AppTab.ACCOUNT_SETTINGS) },
                                    latestHistory = state.history.firstOrNull(),
                                    historyCount = state.history.size)
                                AppTab.SETTINGS -> SystemSettingsScreen(tabState,
                                    accountState = accountState,
                                    onAppearance = { model.selectTab(AppTab.THEME_STYLE) },
                                    onPlayback = { model.selectTab(AppTab.PLAYBACK_SETTINGS) },
                                    onAccount = { model.selectTab(AppTab.ACCOUNT_SETTINGS) },
                                    onStorage = { model.selectTab(AppTab.STORAGE_SETTINGS) },
                                    onDownloads = model::openDownloadSettings,
                                    onBack = model::closeSettings)
                                AppTab.THEME_STYLE -> ThemeStyleScreen(tabState, model, model::closeThemeStyle)
                                AppTab.PLAYBACK_SETTINGS -> PlaybackSettingsScreen(tabState, model, model::closePlaybackSettings)
                                AppTab.ACCOUNT_SETTINGS -> AccountSettingsScreen(accountModel,
                                    historyCount = state.history.size,
                                    favoriteCount = state.chaseFavorites.size,
                                    onOpenHistory = model::openPlayHistory,
                                    onOpenAccount = { model.selectTab(AppTab.ACCOUNT) },
                                    onBack = model::closeAccountSettings)
                                AppTab.STORAGE_SETTINGS -> StorageSettingsScreen(updateState, updateModel, model, model::closeStorageSettings)
                                AppTab.DOWNLOADS -> DownloadManagerScreen(
                                    manager = model.downloadManager,
                                    activeDownloadId = state.activeDownloadId,
                                    onPlay = model::playDownload,
                                    onOpenSettings = model::openDownloadSettings,
                                    onBack = model::closeDownloadManager,
                                )
                                AppTab.DOWNLOAD_SETTINGS -> DownloadSettingsScreen(model.downloadManager, model::closeDownloadSettings)
                                AppTab.ABOUT -> AboutSoftwareScreen(updateState, updateModel, model::closeAbout)
                                AppTab.WATCH_STATS -> WatchStatsScreen(model.watchStats, model::closeWatchStats)
                                AppTab.RESERVATIONS -> MyReservationsScreen(accountModel, model)
                                AppTab.PLAY_HISTORY -> PlayHistoryScreen(tabState, model)
                                AppTab.LOCAL_FAVORITES -> LocalFavoritesScreen(tabState, model, accountState)
                            }
                            }
                        }
                        // A leaving page still shows for a moment; it must not take taps meant for the new page.
                        if (!pageActive) Box(Modifier.matchParentSize().pointerInput(Unit) {
                            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                        })
                        }
                        }
                        }
                        }
                        }
                        }
                        if (floatingNav) HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                            val placement = if (glassRail) Modifier.align(Alignment.CenterStart)
                                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start + WindowInsetsSides.Vertical))
                                .padding(start = GlassRailMargin, top = GlassRailMargin, bottom = GlassRailMargin)
                                .size(GlassRailWidth, 256.dp)
                            else Modifier.align(Alignment.BottomCenter)
                            AppNavigation(state.tab, selectNavTab, placement,
                                style = layout, backdrop = backdrop, vertical = glassRail, overVideo = glassOverVideo)
                        }
                        }
                    }
                    }
                    }
                    AnimatedVisibility(
                        visible = directPlayLoading,
                        enter = fadeIn(tween(160)),
                        exit = fadeOut(tween(140)),
                        modifier = Modifier.align(Alignment.Center),
                    ) {
                        Surface(
                            color = Color.Black.copy(alpha = 0.72f),
                            shape = RoundedCornerShape(16.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = Orange)
                                Text("正在打开剧集…", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                    AnimatedVisibility(
                        visible = playerShown,
                        enter = fadeIn(tween(220, easing = SmoothEase)) +
                            scaleIn(tween(260, easing = SmoothEase), initialScale = 0.96f),
                        exit = fadeOut(tween(190, easing = FastOutLinearInEasing)) +
                            scaleOut(tween(220, easing = SmoothEase), targetScale = 0.96f),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        // False as soon as the player starts closing, not when the exit animation ends.
                        val playerActive = transition.targetState == EnterExitState.Visible
                        EpisodePlayerScreen(state, model, accountModel, active = playerActive,
                            onCommentsLogin = openCommentLogin)
                    }
                }
                }
                if (commentLoginVisible && !signedIn) Dialog(onDismissRequest = { commentLoginVisible = false },
                    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
                    CompositionLocalProvider(LocalAccountHeroUnderBar provides {}) {
                        Box(Modifier.fillMaxSize().background(Canvas)
                            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
                            AccountScreen(accountModel, onBack = { commentLoginVisible = false },
                                onOpenLibrary = {}, onOpenHistory = {})
                        }
                    }
                }
                if (state.themeOnboardingPending) {
                    ThemeOnboardingDialog(current = state.themeStyle,
                        onConfirm = { choice -> model.completeThemeOnboarding(choice) },
                        onSkip = { model.completeThemeOnboarding(null) })
                }
                // The "change it in settings" hint waits for any update dialog, and survives rotation: it is only
                // cleared after it has been shown. A dialog appearing mid-way cancels it and it is shown again later.
                val themeHint = state.themeHint
                LaunchedEffect(themeHint, updateState.visible, state.themeOnboardingPending) {
                    if (themeHint == null || updateState.visible || state.themeOnboardingPending) return@LaunchedEffect
                    snackbar.showSnackbar(themeHint, withDismissAction = true, duration = SnackbarDuration.Long)
                    model.consumeThemeHint()
                }
                val updateNotice = updateState.notice
                LaunchedEffect(updateNotice, state.playerOpen) {
                    if (updateNotice == null) return@LaunchedEffect
                    val failed = updateState.error != null && !updateState.downloading
                    updateModel.consumeNotice()
                    if (state.playerOpen) {
                        Toast.makeText(this@MainActivity, updateNotice, Toast.LENGTH_SHORT).show()
                        return@LaunchedEffect
                    }
                    val result = snackbar.showSnackbar(
                        message = updateNotice,
                        actionLabel = if (failed) "查看" else null,
                        duration = if (failed) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    if (result == SnackbarResult.ActionPerformed) updateModel.showUpdateDialog()
                }
                // A startup update prompt waits until the theme picker has been answered, so two dialogs never stack.
                UpdateDialogs(updateState, updateModel, this@MainActivity, deferred = state.themeOnboardingPending)
                ReservationResultDialog(accountState.reservationResult, accountModel::consumeReservationResult)
                FavoriteRemovalDialog(accountState.favoriteRemovalIssue, accountModel::hideFavoriteLocally,
                    accountModel::recheckFavoriteRemoval, accountModel::dismissFavoriteRemoval)
                }
            }
        }
    }
}

/** Match the first app frame and system bars to the saved theme as the system launch window leaves. */
private fun ComponentActivity.storedThemePalette(): HongguoPalette {
    val preferences = getSharedPreferences(ThemePreferences.FILE, android.content.Context.MODE_PRIVATE)
    val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val style = AppThemeStyle.fromKey(preferences.getString(ThemePreferences.STYLE, null))
    val mode = ThemeMode.stored(preferences.getString(ThemePreferences.MODE, null),
        preferences.getBoolean(ThemePreferences.DARK_FOLLOWS_SYSTEM, false))
    // 沉浸暗场 opens on its always-dark feed.
    return style.palette(resolveDark(mode, style, systemDark) || style == AppThemeStyle.IMMERSIVE)
}

@Composable
private fun BrandHeader() {
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        // Minimal red-fruit brand mark, shared with the launcher icon (res/drawable/ic_logo.xml, vector).
        Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(34.dp))
        Text("有个果", fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Ink)
    }
}

private val SmoothEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/** Deeper pages slide above their parent. Both layers stay opaque while the pages move. */
internal fun AnimatedContentTransitionScope<String>.pageTransition(from: String, to: String): ContentTransform {
    fun depth(key: String) = when {
        key.startsWith("detail_") -> 3
        key == "tab_${AppTab.THEME_STYLE.name}" || key == "tab_${AppTab.PLAYBACK_SETTINGS.name}" ||
            key == "tab_${AppTab.ACCOUNT_SETTINGS.name}" || key == "tab_${AppTab.STORAGE_SETTINGS.name}" ||
            key == "tab_${AppTab.DOWNLOAD_SETTINGS.name}" || key == "tab_${AppTab.ACCOUNT.name}" -> 2
        key == "tab_${AppTab.SEARCH.name}" || key == "tab_${AppTab.RANK.name}" ||
            key == "tab_${AppTab.NEW_DRAMA_CALENDAR.name}" || key == "tab_${AppTab.DOWNLOADS.name}" ||
            key == "tab_${AppTab.SETTINGS.name}" || key == "tab_${AppTab.ABOUT.name}" ||
            key == "tab_${AppTab.WATCH_STATS.name}" || key == "tab_${AppTab.RESERVATIONS.name}" ||
            key == "tab_${AppTab.PLAY_HISTORY.name}" || key == "tab_${AppTab.LOCAL_FAVORITES.name}" -> 1
        else -> 0
    }
    val fromDepth = depth(from)
    val toDepth = depth(to)
    val slide = tween<IntOffset>(if (toDepth > fromDepth) 260 else 220, easing = SmoothEase)
    return when {
        toDepth > fromDepth -> slideInHorizontally(slide) { it }
            .togetherWith(slideOutHorizontally(slide) { -it / 10 })
        toDepth < fromDepth -> slideInHorizontally(slide) { -it / 10 }
            .togetherWith(slideOutHorizontally(slide) { it })
        else -> EnterTransition.None.togetherWith(ExitTransition.None)
    }.using(null).apply { targetContentZIndex = toDepth.toFloat() }
}

/** Pages whose own picture or hero fills the area behind the status bar (they pad their top controls themselves). */
private fun drawsUnderStatusBar(key: String, layout: AppThemeStyle): Boolean =
    key.startsWith("detail_") || key == "tab_${AppTab.ACCOUNT.name}" ||
        key == "tab_${AppTab.RANK.name}" || key == "tab_${AppTab.NEW_DRAMA_CALENDAR.name}" ||
        key == "tab_${AppTab.SEARCH.name}" ||
        (layout == AppThemeStyle.IMMERSIVE && key == "tab_${AppTab.HOME.name}")

/** False while a page is animating out, so its back handlers and taps stand down. */
internal val LocalPageActive = compositionLocalOf { true }

/** The detail page last shown, so it can keep drawing its drama while it slides out. Not observable state. */
private class LastDetailState {
    var key: String? = null
    var state: HongguoUiState? = null
}
