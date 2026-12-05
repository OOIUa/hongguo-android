package com.hongguo.android

import androidx.compose.foundation.isSystemInDarkTheme
import android.content.res.Configuration
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.SnackbarDuration
import io.github.suqi8.coui.kmp.basic.SnackbarResult
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.animation.togetherWith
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTagsAsResourceId
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.android.ui.coui.LocalCouiBlurEnabled
import com.hongguo.android.ui.coui.LocalPublishNavBackdrop
import com.hongguo.android.ui.coui.rememberMaterialBackdropProvider
import io.github.suqi8.coui.kmp.blur.LayerBackdrop
import io.github.suqi8.coui.kmp.effect.LocalMaterialBackdrop
import com.hongguo.tv.TvMode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (TvMode.redirectFromPhoneIfNeeded(this)) return
        applyThemeWindow(storedThemePalette())
        setContent {
            val model: HongguoViewModel = viewModel()
            val state by model.state.collectAsStateWithLifecycle()
            val snackbar = remember { SnackbarHostState() }
            // The style picks each page's layout; the mode picks light or dark colors for it.
            val layout = state.themeStyle
            val dark = resolveDark(state.themeMode, layout, isSystemInDarkTheme())
            // 沉浸暗场's video feed stays dark in every mode, with its status bar and bottom bar.
            val feedDark = layout == AppThemeStyle.IMMERSIVE && state.tab == AppTab.HOME && state.selectedCard == null
            // A detail page's blurred header and the account page's cinema hero run behind the transparent status bar.
            var detailPictureUnderBar by remember(state.selectedCard?.id) { mutableStateOf(true) }
            var accountHeroUnderBar by remember(state.tab, state.accountPageVisit) { mutableStateOf(true) }
            val statusBarOverPicture = (state.selectedCard != null && !isWideLayout() && detailPictureUnderBar) ||
                (state.selectedCard == null && state.tab == AppTab.ACCOUNT && accountHeroUnderBar)
            // The player owns the system bars while open; the theme re-applies them when it closes.
            HongguoTheme(layout, dark = dark, windowDark = dark || feedDark, statusBarOverPicture = statusBarOverPicture, applyToWindow = !state.playerOpen) {
                CompositionLocalProvider(
                    LocalDetailPictureUnderBar provides { detailPictureUnderBar = it },
                    LocalAccountHeroUnderBar provides { accountHeroUnderBar = it },
                ) {
                val pageStates = rememberSaveableStateHolder()
                val accountModel: AccountViewModel = viewModel()
                val accountState by accountModel.state.collectAsStateWithLifecycle()
                val updateModel: UpdateViewModel = viewModel()
                val updateState by updateModel.state.collectAsStateWithLifecycle()
                val signedIn = accountState.sessionStatus == AccountSessionStatus.LOGGED_IN
                BackHandler(enabled = state.playerOpen || state.selectedCard != null || state.tab != AppTab.HOME) {
                    when {
                        state.playerOpen -> model.closePlayer()
                        state.selectedCard != null -> model.closeDetail()
                        state.tab == AppTab.SEARCH -> model.closeSearch()
                        state.tab == AppTab.RANK -> model.closeRank()
                        state.tab == AppTab.ACCOUNT -> model.closeAccount()
                        state.tab == AppTab.SETTINGS -> model.closeSettings()
                        state.tab == AppTab.THEME_STYLE -> model.closeThemeStyle()
                        state.tab == AppTab.PLAYBACK_SETTINGS -> model.closePlaybackSettings()
                        state.tab == AppTab.ACCOUNT_SETTINGS -> model.closeAccountSettings()
                        state.tab == AppTab.STORAGE_SETTINGS -> model.closeStorageSettings()
                        state.tab == AppTab.ABOUT -> model.closeAbout()
                        state.tab in setOf(AppTab.HISTORY, AppTab.FAVORITES) -> model.closeLibrary()
                        state.tab in setOf(AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES) -> model.closeMyLibrary()
                        else -> model.selectTab(AppTab.HOME)
                    }
                }
                // The player rises over the detail page and fades away when closed.
                AnimatedContent(targetState = state.playerOpen && state.detail != null, label = "player_transition",
                    transitionSpec = {
                        if (targetState) (slideInVertically(tween(300, easing = FastOutSlowInEasing)) { it / 8 } + fadeIn(tween(220)))
                            .togetherWith(fadeOut(tween(180)))
                        else fadeIn(tween(220)).togetherWith(slideOutVertically(tween(260)) { it / 10 } + fadeOut(tween(200)))
                    }) { playerShown ->
                // False as soon as the player starts closing (or the page starts leaving), not when the fade ends.
                val playerActive = transition.targetState == EnterExitState.Visible
                if (playerShown) {
                    HongguoTheme(layout, dark = true, applyToWindow = false) {
                        EpisodePlayerScreen(state, model, accountModel, active = playerActive)
                    }
                } else {
                    val showNav = state.selectedCard == null && state.tab.showsAppNavigation()
                    val wide = isWideLayout()
                    val floatingNav = showNav && !wide
                    val density = LocalDensity.current
                    val bottomSafe = WindowInsets.systemBars.asPaddingValues().calculateBottomPadding()
                    var capsuleHeight by remember(density) { mutableStateOf(0.dp) }
                    val navClearance = capsuleHeight.takeIf { it > 0.dp } ?: (72.dp + bottomSafe)
                    val screenKey = state.selectedCard?.let { "detail_${it.id}" } ?: "tab_${state.tab.name}"
                    val navBackdrop = remember(screenKey, floatingNav) { mutableStateOf<LayerBackdrop?>(null) }
                    val publishNavBackdrop = remember(navBackdrop) { { layer: LayerBackdrop? -> navBackdrop.value = layer } }
                    Row(Modifier.fillMaxSize()) {
                    if (wide && showNav) {
                        HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                            AppNavigationRail(state.tab, model::selectTab, layout)
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                    Scaffold(
                        containerColor = COUITheme.colorScheme.backgroundWithCard,
                        // Snackbar's own Scaffold offset already includes the system navigation bar.
                        snackbarHost = { SnackbarHost(snackbar, Modifier.testTag("app_snackbar")
                            .padding(bottom = if (floatingNav) (navClearance - bottomSafe).coerceAtLeast(0.dp) else 0.dp)) },
                    ) { insets ->
                        val direction = LocalLayoutDirection.current
                        val topInset = insets.calculateTopPadding()
                        val pagePadding = PaddingValues(
                            start = insets.calculateStartPadding(direction),
                            end = insets.calculateEndPadding(direction),

                        )
                        val lastDetail = remember { LastDetailState() }
                        SideEffect { state.selectedCard?.let { lastDetail.key = "detail_${it.id}"; lastDetail.state = state } }
                        Box(Modifier.fillMaxSize().padding(pagePadding).semantics { testTagsAsResourceId = true }) {
                        AnimatedContent(targetState = screenKey, label = "page_transition", modifier = Modifier.fillMaxSize().clipToBounds(),
                            transitionSpec = { pageTransition(initialState, targetState, direction) }) { key ->
                        val pageActive = playerActive && transition.targetState == EnterExitState.Visible
                        val keyTab = if (key.startsWith("detail_")) null else AppTab.valueOf(key.removePrefix("tab_"))
                        // Keep the leaving page's inset until its transition finishes.
                        val pageHasFloatingNav = !wide && keyTab?.showsAppNavigation() == true
                        CompositionLocalProvider(
                            LocalPageActive provides pageActive,
                            LocalNavClearance provides if (pageHasFloatingNav) navClearance else 0.dp,
                            LocalPublishNavBackdrop provides publishNavBackdrop.takeIf { floatingNav && pageActive && key == screenKey },
                            LocalCouiBlurEnabled provides (LocalCouiBlurEnabled.current && pageActive),
                        ) {
                        pageStates.SaveableStateProvider(key) {
                        Box(Modifier.fillMaxSize().padding(bottom = if (pageHasFloatingNav) 0.dp else insets.calculateBottomPadding())) {
                        Column(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)
                            .padding(top = if (drawsUnderStatusBar(key, layout)) 0.dp else topInset)) {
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
                            else if (keyTab != null) {
                            val tabState = if (state.tab == keyTab) state else state.copy(tab = keyTab)
                            when (keyTab) {
                                AppTab.HOME -> when (layout) {
                                    AppThemeStyle.IMMERSIVE -> HongguoTheme(layout, dark = true, applyToWindow = false) {
                                        ImmersiveHome(state, model)
                                    }
                                    AppThemeStyle.CARDS -> CardsHome(state, model)
                                    AppThemeStyle.WARM -> {
                                        // 首页不再画品牌头：大标题就是 CouiPageScaffold 的“首页”
                                        // 大标题，搜索胶囊挂在顶栏下方，导航/搜索功能都在 HomeScreen 里。
                                        HomeScreen(state, model)
                                    }
                                }
                                AppTab.CATEGORY -> when (layout) {
                                    AppThemeStyle.IMMERSIVE -> ImmersiveTheater(state, model)
                                    AppThemeStyle.CARDS -> CardsDiscover(state, model)
                                    AppThemeStyle.WARM -> CategoryScreen(state, model)
                                }
                                AppTab.RANK -> RankScreen(state, model)
                                AppTab.SEARCH -> SearchScreen(state, model,
                                    trending = if (layout == AppThemeStyle.CARDS) state.home.items.take(10) else emptyList())
                                AppTab.FAVORITES, AppTab.HISTORY -> when (layout) {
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
                                        AccountSessionStatus.NEEDS_VERIFICATION -> "已保存账号，等待重新验证"
                                        else -> "登录后查看收藏、历史与预约"
                                    },
                                    accountSignedIn = signedIn,
                                    onOpenAccountSection = model::openAccountSection)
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
                                    onBack = model::closeSettings)
                                AppTab.THEME_STYLE -> ThemeStyleScreen(tabState, model, model::closeThemeStyle)
                                AppTab.PLAYBACK_SETTINGS -> PlaybackSettingsScreen(tabState, model, model::closePlaybackSettings)
                                AppTab.ACCOUNT_SETTINGS -> AccountSettingsScreen(accountModel,
                                    historyCount = state.history.size,
                                    favoriteCount = state.chaseFavorites.size,
                                    onOpenHistory = model::openPlayHistory,
                                    onOpenAccount = { model.selectTab(AppTab.ACCOUNT) },
                                    onBack = model::closeAccountSettings)
                                AppTab.STORAGE_SETTINGS -> StorageSettingsScreen(updateState, updateModel, model::closeStorageSettings)
                                AppTab.ABOUT -> AboutSoftwareScreen(updateState, updateModel, model::closeAbout)
                                AppTab.PLAY_HISTORY -> PlayHistoryScreen(tabState, model)
                                AppTab.LOCAL_FAVORITES -> LocalFavoritesScreen(tabState, model)
                            }
                            }
                        }
                        // A leaving page still shows for a moment; block its outgoing overlay from taking taps.
                        if (!pageActive) Box(Modifier.matchParentSize().pointerInput(Unit) {
                            awaitPointerEventScope { while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() } }
                        })
                        }
                        }
                        }
                        }
                        if (floatingNav) {
                            HongguoTheme(layout, dark = dark || feedDark, applyToWindow = false) {
                                val material = rememberMaterialBackdropProvider(navBackdrop.value.takeIf { playerActive })
                                CompositionLocalProvider(LocalMaterialBackdrop provides material) {
                                    AppNavigation(state.tab, model::selectTab,
                                        Modifier.align(Alignment.BottomCenter).onSizeChanged {
                                            capsuleHeight = with(density) { it.height.toDp() }
                                        })
                                }
                            }
                        }
                        }
                    }
                    }
                    }
                }
                }
                val updateNotice = updateState.notice
                LaunchedEffect(updateNotice, state.playerOpen) {
                    if (updateNotice == null) return@LaunchedEffect
                    val failed = updateState.error != null && !updateState.downloading
                    if (state.playerOpen) {
                        updateModel.consumeNotice()
                        Toast.makeText(this@MainActivity, updateNotice, Toast.LENGTH_SHORT).show()
                        return@LaunchedEffect
                    }
                    val result = snackbar.showSnackbar(
                        message = updateNotice,
                        actionLabel = if (failed) "查看" else null,
                        duration = if (failed) SnackbarDuration.Long else SnackbarDuration.Short,
                    )
                    updateModel.consumeNotice()
                    if (result == SnackbarResult.ActionPerformed) updateModel.showUpdateDialog()
                }
                UpdateDialogs(updateState, updateModel, this@MainActivity)
                ReservationResultDialog(accountState.reservationResult, accountModel::consumeReservationResult)
                }
            }
        }
    }
}

/**
 * The saved theme, read before composition so the window and system bars match it from the first Compose frame.
 * The system's starting window (themes.xml) is drawn earlier and stays light; a dark splash would need a
 * separate starting theme.
 */
private fun ComponentActivity.storedThemePalette(): HongguoPalette {
    val preferences = getSharedPreferences(ThemePreferences.FILE, android.content.Context.MODE_PRIVATE)
    val systemDark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val mode = ThemeMode.stored(preferences.getString(ThemePreferences.MODE, null),
        preferences.getBoolean(ThemePreferences.DARK_FOLLOWS_SYSTEM, false))
    // COUI (phase9): the pre-Compose window paint uses the stored COUI palette. The layout no
    // longer forces dark — 沉浸暗场 opens on its always-dark feed through HongguoTheme instead.
    return storedCouiPalette(resolveDark(mode, systemDark))
}

private fun AppTab.showsAppNavigation(): Boolean = when (this) {
    AppTab.HOME, AppTab.CATEGORY, AppTab.FAVORITES, AppTab.HISTORY, AppTab.MINE -> true
    else -> false
}

/** Pages opened on top (detail, 搜索, 账号, 设置, 主题样式) slide in from the right and back out; switching tabs cross-fades. */
private fun pageTransition(from: String, to: String, direction: LayoutDirection): ContentTransform {
    fun depth(key: String) = when {
        key.startsWith("detail_") -> 3
        key == "tab_${AppTab.THEME_STYLE.name}" || key == "tab_${AppTab.PLAYBACK_SETTINGS.name}" ||
            key == "tab_${AppTab.ACCOUNT_SETTINGS.name}" || key == "tab_${AppTab.STORAGE_SETTINGS.name}" ||
            key == "tab_${AppTab.ACCOUNT.name}" -> 2
        key == "tab_${AppTab.SEARCH.name}" || key == "tab_${AppTab.RANK.name}" ||
            key == "tab_${AppTab.SETTINGS.name}" || key == "tab_${AppTab.ABOUT.name}" ||
            key == "tab_${AppTab.PLAY_HISTORY.name}" || key == "tab_${AppTab.LOCAL_FAVORITES.name}" -> 1
        else -> 0
    }
    val depthChange = depth(to) - depth(from)
    val end = if (direction == LayoutDirection.Ltr) 1 else -1
    val slide = tween<IntOffset>(260, easing = FastOutSlowInEasing)
    return when {
        depthChange > 0 -> (slideInHorizontally(slide) { end * it / 6 } + fadeIn(tween(200)))
            .togetherWith(slideOutHorizontally(slide) { -end * it / 18 } + fadeOut(tween(220)))
        depthChange < 0 -> (slideInHorizontally(slide) { -end * it / 18 } + fadeIn(tween(220)))
            .togetherWith(slideOutHorizontally(slide) { end * it / 6 } + fadeOut(tween(200)))
            .apply { targetContentZIndex = -1f }
        else -> fadeIn(tween(180)).togetherWith(fadeOut(tween(180)))
    }
}

/** Pages whose own picture or hero fills the area behind the status bar (they pad their top controls themselves). */
private fun drawsUnderStatusBar(key: String, layout: AppThemeStyle): Boolean =
    key.startsWith("detail_") || key == "tab_${AppTab.ACCOUNT.name}" ||
        (layout == AppThemeStyle.IMMERSIVE && key == "tab_${AppTab.HOME.name}")

/** False while a page is animating out, so its back handlers and taps stand down. */
internal val LocalPageActive = compositionLocalOf { true }

/** The detail page last shown, so it can keep drawing its drama while it slides out. Not observable state. */
private class LastDetailState {
    var key: String? = null
    var state: HongguoUiState? = null
}
