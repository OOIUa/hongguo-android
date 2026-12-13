package com.hongguo.android

import android.content.res.Configuration
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import com.hongguo.android.comments.SeriesReviewFormat
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import kotlinx.coroutines.CancellationException

/* ---------------------------------------------------------------------------------------------
 * B · 沉浸暗场: video-first, dark. Home is a vertical full-screen feed, 剧场 holds ranking and
 * filters, 追剧 shows continue-watching rails, details open on a full-bleed poster.
 * ------------------------------------------------------------------------------------------- */

private val Gold = Color(0xFFFFC56B)
private val CoralGlow = Color(0xFFFF805F)
private val WarmPeach = Color(0xFFFFD0B8)
private val FeedTextShadow = Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset(0f, 2f), blurRadius = 8f)

/** Pager position and open comments describe the feed owned by this ViewModel. */
@Composable
internal fun ImmersiveHome(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel = viewModel(),
    railClearance: Dp = 0.dp,
    onVideoSurfaceVisible: ((Boolean) -> Unit)? = null,
    onCommentsVisibilityChanged: (Boolean) -> Unit = {},
    onCommentsLogin: () -> Unit = { model.selectTab(AppTab.ACCOUNT) },
) = key(model) {
    val items = state.home.items
    val wide = isWideLayout()
    val hostedVideo = items.isNotEmpty() && LocalImmersiveSurfaceHosted.current && model.immersivePlayback.surfaceHasFrame
    val previewEnabled = LocalPageActive.current && state.tab == AppTab.HOME && state.selectedCard == null && !state.playerOpen
    var commentsCardId by rememberSaveable { mutableStateOf<String?>(null) }
    var commentsRequested by rememberSaveable { mutableStateOf(false) }
    val hasCommentsCard = previewEnabled && commentsCardId != null && items.any { it.id == commentsCardId }
    val drawerFraction by animateFloatAsState(
        targetValue = if (hasCommentsCard && commentsRequested) 1f else 0f,
        animationSpec = tween(260),
        label = "immersive_comments_reveal",
        finishedListener = { if (it == 0f && !commentsRequested) commentsCardId = null },
    )
    val commentsVisible = hasCommentsCard && (commentsRequested || drawerFraction > 0f)
    var topHolding by remember { mutableStateOf(false) }
    val reportCommentsVisibility by rememberUpdatedState(onCommentsVisibilityChanged)
    LaunchedEffect(previewEnabled) {
        if (!previewEnabled) {
            commentsRequested = false
            commentsCardId = null
        }
    }
    if (commentsVisible) {
        DisposableEffect(Unit) {
            reportCommentsVisibility(true)
            onDispose { reportCommentsVisibility(false) }
        }
    }
    val dismissComments = { commentsRequested = false }
    BackHandler(enabled = commentsVisible, onBack = dismissComments)

    BoxWithConstraints(
        Modifier.fillMaxSize().background(if (hostedVideo) Color.Transparent else Color.Black)
            .then(if (commentsVisible) Modifier.imePadding() else Modifier)
            .homeFeedSwipe(
                current = state.homeFeed,
                enabled = !commentsVisible && !topHolding,
                onSwitch = model::selectHomeFeed,
            )
            .clipToBounds()
            .testTag("immersive_home"),
    ) {
        // 竖屏沿用底部抽屉，横屏才从右侧打开；视频区域跟着让出高度或宽度。
        val landscapeHome = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
        val drawerHeight = episodeCommentsDrawerHeight(maxHeight)
        val sideDrawerWidth = minOf(maxWidth * .45f, 400.dp)
        val revealHeight = if (commentsVisible && !landscapeHome) drawerHeight * drawerFraction else 0.dp
        val revealWidth = if (commentsVisible && landscapeHome) sideDrawerWidth * drawerFraction else 0.dp
        val previewHeight = (maxHeight - revealHeight).coerceAtLeast(1.dp)
        val previewWidth = (maxWidth - revealWidth).coerceAtLeast(1.dp)
        when {
            items.isEmpty() && (state.home.loading || !state.home.loaded) -> Column(
                Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.history.firstOrNull()?.let { entry ->
                    OutlinedButton(onClick = {
                        val resume = model.immersiveHistoryFor(entry.card.id) ?: entry
                        val media = model.immersivePlayback.takeForFeed(entry.card.id, state.historyOwnerId, state.playbackQuality)
                        model.playFromPreview(entry.card, resume, media = media)
                    },
                        modifier = Modifier.testTag("immersive_loading_continue")) {
                        Text("继续观看 · ${entry.card.title}", color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                    val loadingLabel = if (state.homeFeed == HomeFeed.LIVE_ACTION) "正在加载真人剧…" else "正在查找新推荐…"
                    Text(loadingLabel, Modifier.padding(start = 12.dp), color = Color.White.copy(alpha = .8f), fontSize = 14.sp)
                }
            }
            items.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.home.error ?: "这一组暂时没有剧集", color = Color.White, fontSize = 15.sp)
                OutlinedButton(onClick = model::retryHome, modifier = Modifier.testTag("immersive_retry")) {
                    Text("重新加载", color = Color.White)
                }
            }
            else -> {
                // A saved page index belongs to the same recommendation list, including its first card.
                val pager = key(state.homeFeed, items.first().id) { rememberPagerState(pageCount = { items.size }) }
                val home = state.home
                val canLoadMore = previewEnabled && home.loaded && !home.loading && !home.loadingMore &&
                    home.hasMore && home.error == null
                LaunchedEffect(pager.currentPage, items.size, canLoadMore) {
                    if (canLoadMore && pager.currentPage >= items.size - 3) model.loadMoreHome()
                }
                CoverPreloadEffect(items, { pager.currentPage }, { items.size })
                // The settled page is the only feed card that can play or claim the returned player.
                val settledCard = items.getOrNull(pager.settledPage)
                LaunchedEffect(settledCard?.id) {
                    settledCard?.id?.let(model::onHomeCardViewed)
                }
                val feedKey = items.first().id
                val preview = rememberFeedPreview(settledCard, previewEnabled, state.historyOwnerId, state.playbackQuality, model,
                    feedKey = feedKey) {
                    previewEnabled && commentsCardId == null && !pager.isScrollInProgress &&
                        items.getOrNull(pager.currentPage)?.id == settledCard?.id && model.state.value.homeFeed == state.homeFeed
                }
                val app = LocalContext.current.applicationContext
                val frames = remember(feedKey, state.homeFeed, state.historyOwnerId, state.playbackQuality) {
                    if (state.homeFeed == HomeFeed.GUESS) RecentFeedFrames(cacheDir = { app.cacheDir }) else null
                }
                LifecycleEventEffect(Lifecycle.Event.ON_STOP) { frames?.clear() }
                DisposableEffect(frames) { onDispose { frames?.close() } }
                val nearPage = pager.currentPage
                LaunchedEffect(frames, nearPage, items, previewEnabled) {
                    if (previewEnabled) frames?.warm(listOf(nearPage, nearPage - 1, nearPage + 1, nearPage - 2, nearPage + 2)
                        .mapNotNull { items.getOrNull(it)?.id })
                }
                val dragging = pager.isScrollInProgress
                val playingEpisodeId = preview.episode?.id
                LaunchedEffect(frames, preview.player, preview.cardId, playingEpisodeId, preview.rendered, preview.failed, dragging) {
                    val id = preview.cardId ?: return@LaunchedEffect
                    if (preview.failed) {
                        frames?.forget(id)
                    } else if (preview.rendered && preview.player != null && playingEpisodeId != null) {
                        frames?.capture(model.immersivePlayback, preview.player, id, playingEpisodeId,
                            preview.detail, model.immersiveHistoryFor(id))
                    }
                }
                RecommendationPreloadEffect(state, model) {
                    val page = pager.settledPage
                    if (preview.rendered && !pager.isScrollInProgress && items.getOrNull(page)?.id == preview.cardId)
                        items.getOrNull(page + 1)
                    else null
                }
                val commentsCard = settledCard?.takeIf { commentsVisible && it.id == commentsCardId }
                LaunchedEffect(settledCard?.id, commentsCardId) {
                    if (commentsCardId != null && commentsCardId != settledCard?.id) {
                        commentsRequested = false
                        commentsCardId = null
                    }
                }
                topHolding = preview.holding
                if (onVideoSurfaceVisible != null && previewEnabled && preview.rendered && preview.player != null) {
                    DisposableEffect(onVideoSurfaceVisible) {
                        onVideoSurfaceVisible(true)
                        onDispose { onVideoSurfaceVisible(false) }
                    }
                }
                VerticalPager(state = pager, modifier = Modifier.fillMaxSize().testTag("immersive_feed"), userScrollEnabled = !commentsVisible,
                    key = { items.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 1) { page ->
                    val card = items.getOrNull(page) ?: return@VerticalPager
                    val watched = model.immersiveHistoryFor(card.id)
                    val drawerOpen = commentsCard?.id == card.id
                    val visible by remember(pager, page) {
                        derivedStateOf { kotlin.math.abs(pager.currentPage - page + pager.currentPageOffsetFraction) < 1f }
                    }
                    // The pager retains its full page size; the shared surface tracks that rect exactly.
                    Box(Modifier.fillMaxSize()) {
                        ImmersiveFeedPage(card, page, state.chaseFavorites.any { it.entry.card.id == card.id }, watched, model,
                            preview.takeIf { it.cardId == card.id }, railClearance, drawerOpen,
                            frame = frames?.find(card, watched, playingEpisodeId.takeIf { preview.cardId == card.id }),
                            visible = visible && previewEnabled,
                            openingPlayer = state.selectedCard?.id == card.id && !state.playerReturnsToDetail,
                            modifier = if (drawerOpen) {
                                if (landscapeHome) Modifier.width(previewWidth).fillMaxHeight()
                                else Modifier.fillMaxWidth().height(previewHeight)
                            } else Modifier.fillMaxSize(),
                            onDismissComments = dismissComments,
                            onOpenComments = {
                                if (previewEnabled && pager.settledPage == page && !pager.isScrollInProgress) {
                                    preview.hold(false)
                                    commentsCardId = card.id
                                    commentsRequested = true
                                }
                            })
                    }
                }
                // On the last page, say why nothing follows instead of letting the swipe silently do nothing.
                if (!commentsVisible && !home.loading && pager.currentPage >= items.lastIndex) {
                    val (message, action, onAction) = when {
                        home.error != null -> Triple(home.error, "重试",
                            if (home.hasMore) model::loadMoreHome else model::retryHome)
                        home.loadingMore -> Triple("正在加载更多…", null, {})
                        !home.hasMore -> Triple("已经看到最后一部了", "刷新", model::refreshHome)
                        else -> Triple(null, null, {})
                    }
                    if (message != null) Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp, start = 24.dp + railClearance, end = 24.dp)
                        .clip(RoundedCornerShape(20.dp)).background(Color.Black.copy(alpha = .62f))
                        .padding(start = 16.dp, end = if (action != null) 4.dp else 16.dp).heightIn(min = 40.dp)
                        .testTag("immersive_feed_end"), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, color = Color.White, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp))
                        if (action != null) TextButton(onClick = onAction, modifier = Modifier.testTag("immersive_feed_end_action")) {
                            Text(action, color = Gold, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (commentsCard != null) {
                    ImmersiveEpisodeComments(
                        card = commentsCard,
                        previewDetail = preview.detail,
                        previewEpisodeId = preview.episode?.id,
                        model = model,
                        accountModel = accountModel,
                        onLogin = onCommentsLogin,
                        onDismiss = dismissComments,
                        side = landscapeHome,
                        modifier = if (landscapeHome) {
                            Modifier.align(Alignment.CenterEnd)
                                .offset(x = sideDrawerWidth * (1f - drawerFraction))
                                .width(sideDrawerWidth).fillMaxHeight()
                                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                        } else {
                            Modifier.align(Alignment.BottomCenter)
                                .offset(y = drawerHeight - revealHeight)
                                .fillMaxWidth().height(drawerHeight)
                        },
                    )
                }
            }
        }
        if (commentsVisible) return@BoxWithConstraints
        val topBarAlpha by animateFloatAsState(if (topHolding) 0.14f else 1f, tween(200), label = "immersive_top_alpha")
        // Clean floating top bar: symmetrical refresh/search icons + centered underline channel tabs.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(topBarAlpha)
                .statusBarsPadding()
                .padding(top = if (wide) 2.dp else 6.dp, start = 10.dp + railClearance, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = model::refreshHome, modifier = Modifier.testTag("immersive_refresh")) {
                val refreshLabel = if (state.homeFeed == HomeFeed.LIVE_ACTION) "刷新真人剧" else "刷新推荐"
                Icon(AppIcons.Refresh, refreshLabel, tint = Color.White.copy(alpha = 0.92f))
            }

            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                val tabs = rememberTabIndicator()
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState(Int.MAX_VALUE))
                        .slidingIndicator(
                            state = tabs,
                            selected = state.homeFeed,
                            color = CoralGlow,
                            width = 18.dp,
                            height = 2.8.dp,
                            bottom = 3.dp,
                        ),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    HomeFeedOrder.forEach { feed ->
                        val label = when (feed) {
                            HomeFeed.LATEST -> "最新"
                            HomeFeed.LIVE_ACTION -> "真人剧"
                            HomeFeed.COMIC -> "漫剧"
                            else -> "推荐"
                        }
                        val selected = state.homeFeed == feed
                        val color by animatedTabColor(selected, Color.White, Color.White.copy(alpha = 0.60f))
                        Box(
                            modifier = Modifier
                                .tabAnchor(tabs, feed)
                                .revealSelectedHomeFeed(selected)
                                .quietSelectable(selected) { model.selectHomeFeed(feed) }
                                .heightIn(min = 40.dp)
                                .padding(horizontal = 2.dp)
                                .testTag("immersive_feed_${feed.name.lowercase()}"),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = label,
                                color = color,
                                fontSize = animatedTabSize(selected, 17.sp, 15.sp),
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                style = TextStyle(shadow = FeedTextShadow),
                                maxLines = 1,
                            )
                        }
                    }
                }
            }

            IconButton(onClick = { model.selectTab(AppTab.SEARCH) }, modifier = Modifier.testTag("immersive_search")) {
                Icon(AppIcons.Search, "搜索", tint = Color.White.copy(alpha = 0.92f))
            }
        }
    }
}

@Composable
private fun ImmersiveEpisodeComments(
    card: DramaCard,
    previewDetail: DramaDetail?,
    previewEpisodeId: String?,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    side: Boolean = false,
    modifier: Modifier,
) {
    val currentDetail = previewDetail?.takeIf { it.id == card.id && it.episodes.isNotEmpty() }
    var fallbackDetail by remember(card.id) { mutableStateOf<DramaDetail?>(null) }
    var failed by remember(card.id) { mutableStateOf(false) }
    var attempt by remember(card.id) { mutableIntStateOf(0) }
    LaunchedEffect(card.id, currentDetail?.id, attempt) {
        if (currentDetail != null) return@LaunchedEffect
        failed = false
        try {
            val detail = model.previewCommentsDetail(card)
            fallbackDetail = detail.takeIf { it.id == card.id && it.episodes.isNotEmpty() }
            failed = fallbackDetail == null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }
    val detail = currentDetail ?: fallbackDetail
    val episode = detail?.episodes?.let { episodes ->
        episodes.firstOrNull { it.id == previewEpisodeId } ?: episodes.firstOrNull()
    }
    if (detail == null || episode == null) {
        EpisodeCommentsDrawerPlaceholder(
            message = if (failed) "未能读取试播分集" else "正在读取试播分集…",
            loading = !failed,
            onRetry = { failed = false; attempt++ },
            onDismiss = onDismiss,
            side = side,
            modifier = modifier,
        )
        return
    }
    val accountState by accountModel.state.collectAsStateWithLifecycle()
    val owner = model.episodeCommentOwner.takeIf { accountState.sessionStatus == AccountSessionStatus.LOGGED_IN }
    EpisodeCommentsDrawer(
        seriesId = detail.id,
        episodeId = episode.id,
        episodeNumber = episode.index.coerceAtLeast(1),
        accountKey = owner,
        onLogin = onLogin,
        onDismiss = onDismiss,
        side = side,
        modifier = modifier,
        loadPage = { cursor -> model.loadEpisodeComments(detail.id, episode.id, cursor, expectedOwner = owner) },
        sendComment = { text -> model.sendEpisodeComment(detail.id, episode.id, text, expectedOwner = owner) },
    )
}

@Composable
private fun ImmersiveFeedPage(card: DramaCard, page: Int, favorite: Boolean, watched: LibraryEntry?,
                              model: HongguoViewModel, preview: FeedPreviewUi?, railClearance: Dp,
                              commentsVisible: Boolean, frame: RecentFeedFrames.Frame?, visible: Boolean,
                              openingPlayer: Boolean, modifier: Modifier,
                              onDismissComments: () -> Unit, onOpenComments: () -> Unit) {
    val playing = preview?.player
    val surfaceHosted = LocalImmersiveSurfaceHosted.current
    val sharedSurface = surfaceHosted && model.immersivePlayback.hasSurfaceFor(card.id)
    val sharedPicture = sharedSurface && model.immersivePlayback.surfaceHasFrame
    // Track the page rect exactly at all times: the page may start after the wide rail or end above
    // the bottom nav bar, so sizing or centring the surface in the full window puts the picture
    // off-centre there, and switching sizes on settle made it jump. Same size settled or dragging.
    val viewport = if (sharedSurface && playing != null) {
        Modifier.onGloballyPositioned {
            model.immersivePlayback.updateSurfaceViewport(playing, Rect(it.positionInRoot(), it.size.toSize()))
        }
    } else Modifier
    val wide = isWideLayout()
    val chromeAlpha by animateFloatAsState(if (preview?.holding == true) 0.14f else 1f, tween(200), label = "immersive_chrome_alpha")
    BoxWithConstraints(modifier.then(viewport).clipToBounds()
        .background(if (sharedPicture) Color.Transparent else Color.Black).testTag("immersive_page_$page")) {
        val roomy = maxHeight >= 520.dp
        val topScrim = if (wide) minOf(108.dp, maxHeight * .28f) else 108.dp
        val bottomScrim = if (wide) minOf(220.dp, maxHeight * .46f) else if (roomy) 236.dp else 196.dp
        // A prepared player may still have no visible frame. Reveal the shared surface only for this card.
        val showPoster = if (surfaceHosted) !sharedPicture
            else preview?.rendered != true && preview?.waitingForReturnedFrame != true
        if (!openingPlayer && showPoster) {
            if (frame != null && preview?.failed != true) {
                ReturnFeedFrame(frame, Modifier.fillMaxSize().testTag("immersive_return_frame_$page"))
                if (BuildConfig.DEBUG && visible) LaunchedEffect(card.id, frame.episodeId) {
                    Log.d("FeedPreload", "return_frame card=${card.id} episode=${frame.episodeId} page=$page")
                }
            } else {
                PosterImage(card.cover, Modifier.fillMaxSize().testTag("immersive_poster_$page"))
                if (BuildConfig.DEBUG && visible) LaunchedEffect(card.id) {
                    Log.d("FeedPreload", "poster_visible card=${card.id} page=$page")
                }
            }
        }
        if (!surfaceHosted && playing != null) VideoSurface(VideoPlaybackUi(player = playing, isPlaying = !preview.paused),
            Modifier.fillMaxSize().alpha(if (preview.rendered) 1f else 0f))
        if (commentsVisible) {
            Box(Modifier.fillMaxSize().testTag("immersive_comment_video")
                .clickable(interactionSource = null, indication = null, role = Role.Button, onClick = onDismissComments)
                .semantics { contentDescription = "关闭评论" })
            return@BoxWithConstraints
        }
        // Tap pauses / resumes and holding either side plays at 2×, as in the full player; the buttons drawn above
        // keep their own clicks and a vertical drag still belongs to the pager.
        if (playing != null) PlayerInteractionLayer(Modifier.fillMaxSize().testTag("immersive_preview_$page"),
            onTap = { preview.toggle() }, onHoldSpeedChange = preview.hold)
        AnimatedVisibility(preview?.holding == true, Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp),
            enter = fadeIn(), exit = fadeOut()) {
            Row(Modifier.clip(RoundedCornerShape(50)).background(Color.Black.copy(alpha = .58f))
                .border(0.75.dp, Color.White.copy(alpha = .18f), RoundedCornerShape(50))
                .padding(horizontal = 13.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(AppIcons.FastForward, null, Modifier.size(16.dp), tint = CoralGlow)
                Text(" 2× 临时加速中", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
        }
        if (playing != null && preview.paused && !preview.ended) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.Play, "已暂停", Modifier.size(36.dp), tint = Color.White.copy(alpha = .94f))
            }
        }
        Box(Modifier.fillMaxWidth().height(topScrim).background(Brush.verticalGradient(
            listOf(Color.Black.copy(alpha = .52f), Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottomScrim).background(Brush.verticalGradient(
            0f to Color.Transparent, 0.44f to Color.Black.copy(alpha = .18f), 1f to Color.Black.copy(alpha = .88f))))

        // Left column: status/heat badge + title + collapsible summary + play button with full-button progress sweep.
        // The action rail sits flush with the play button.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .alpha(chromeAlpha)
                .padding(start = 16.dp + railClearance, end = 10.dp, bottom = 16.dp + LocalNavClearance.current),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().widthIn(max = if (wide) 560.dp else Dp.Unspecified),
                verticalAlignment = Alignment.Bottom,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    FeedStatusPill(card, preview, watched)
                    FeedTitle(card, page, roomy) { model.openDrama(card) }
                    FeedPlayButton(card, page, preview, watched, roomy, model, Modifier.fillMaxWidth().padding(top = 2.dp))
                }
                FeedActionRail(card, page, favorite, preview, model, spacing = if (roomy) 14.dp else 8.dp, onOpenComments = onOpenComments)
            }
        }
    }
}

@Composable
private fun FeedStatusPill(card: DramaCard, preview: FeedPreviewUi?, watched: LibraryEntry?) {
    val ended = preview?.ended == true
    val playing = preview?.player != null
    val totalEpisodes = preview?.detail?.episodes?.size?.takeIf { it > 0 } ?: card.episodeCount
    val statusText = when {
        ended -> "第 ${preview?.episode?.index ?: 1} 集已看完"
        watched != null -> "看至第 ${watched.episodeIndex} 集"
        playing -> "试播 · 第 ${preview?.episode?.index ?: 1} 集"
        totalEpisodes > 0 -> "全 $totalEpisodes 集"
        else -> "精选短剧"
    }
    val heat = preview?.detail?.let { detail ->
        when {
            detail.hotScore > 0L -> SeriesReviewFormat.compactWan(detail.hotScore)
            detail.heatText.isNotBlank() -> detail.heatText.removePrefix("红果热度值").removeSuffix("热度").trim()
            else -> ""
        }
    }.orEmpty()
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(Color.Black.copy(alpha = 0.46f))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(if (ended) Gold else CoralGlow))
        Text(statusText, color = Color.White.copy(alpha = 0.92f), fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (heat.isNotBlank()) {
            Text("|", color = Color.White.copy(alpha = 0.4f), fontSize = 10.sp)
            Text("${heat}热播", color = WarmPeach, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun FeedTitle(card: DramaCard, page: Int, roomy: Boolean, onOpenDetail: () -> Unit) {
    var summaryExpanded by rememberSaveable(card.id) { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .clickable(role = Role.Button, onClickLabel = "查看详情", onClick = onOpenDetail)
            .testTag("immersive_detail_$page")
            .padding(end = 2.dp, top = 1.dp, bottom = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = card.title,
            color = Color.White,
            fontSize = 20.sp,
            lineHeight = 26.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(shadow = FeedTextShadow),
            modifier = Modifier.weight(1f, fill = false),
        )
        Box(
            modifier = Modifier
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = .18f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = AppIcons.ChevronRight,
                contentDescription = null,
                tint = Color.White.copy(alpha = .95f),
                modifier = Modifier.size(14.dp),
            )
        }
    }
    if (roomy && card.summary.isNotBlank()) {
        Text(
            text = card.summary,
            color = Color.White.copy(alpha = .82f),
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            maxLines = if (summaryExpanded) 3 else 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(shadow = FeedTextShadow),
            modifier = Modifier
                .fillMaxWidth()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) { summaryExpanded = !summaryExpanded },
        )
    }
}

@Composable
private fun FeedActionRail(card: DramaCard, page: Int, favorite: Boolean, preview: FeedPreviewUi?, model: HongguoViewModel, spacing: Dp,
                           onOpenComments: () -> Unit) {
    val initialFavorite = remember(card.id) { favorite }
    val baseFavorites = preview?.detail?.favorites ?: 0L
    val favoriteDelta = when {
        favorite && !initialFavorite -> 1L
        !favorite && initialFavorite -> -1L
        else -> 0L
    }
    val favoriteCount = if (baseFavorites > 0L) (baseFavorites + favoriteDelta).coerceAtLeast(0L) else 0L
    val commentCount = preview?.episode?.commentCount?.takeIf { it > 0L } ?: card.commentCount
    Column(verticalArrangement = Arrangement.spacedBy(spacing), horizontalAlignment = Alignment.CenterHorizontally) {
        RailAction(
            icon = if (favorite) AppIcons.StarFilled else AppIcons.Star,
            label = formatRailCount(favoriteCount, if (favorite) "已收藏" else "收藏"),
            contentDescription = if (favorite) "取消收藏" else "收藏",
            tint = if (favorite) Gold else Color.White,
            tag = "immersive_favorite_$page",
        ) { model.toggleFavorite(card) }
        RailAction(
            icon = AppIcons.Comment,
            label = formatRailCount(commentCount, "评论"),
            contentDescription = "评论",
            tag = "immersive_comments_$page",
            onClick = onOpenComments,
        )
        RailAction(
            icon = AppIcons.Grid,
            label = "选集",
            contentDescription = "选集",
            tag = "immersive_episodes_$page",
        ) { model.openDrama(card) }
    }
}

/** The button follows the current episode's preview progress. */
@Composable
private fun FeedPlayButton(card: DramaCard, page: Int, preview: FeedPreviewUi?, watched: LibraryEntry?, roomy: Boolean,
                           model: HongguoViewModel, modifier: Modifier) {
    val episodes = preview?.detail?.episodes.orEmpty()
    val totalEpisodes = episodes.size.takeIf { it > 0 } ?: card.episodeCount
    val resume = if (watched != null || preview?.ended == true) feedResume(card, preview, watched) else null
    val targetEpisode = resume?.let { entry ->
        val checkpoint = historyResume(episodes, entry)
        when {
            watched == null && (checkpoint == null || checkpoint.seriesEnded) -> null
            checkpoint != null -> episodes[checkpoint.episodePosition].index
            entry.completed && entry.episodeIndex < totalEpisodes -> entry.episodeIndex + 1
            else -> entry.episodeIndex
        }
    }
    val ended = preview?.ended == true
    val scale by animateFloatAsState(if (targetEpisode != null) 1.02f else 1f, spring(dampingRatio = .6f), label = "immersive_play_scale")
    val targetProgress = preview?.progress?.coerceIn(0f, 1f) ?: 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(260, easing = LinearEasing),
        label = "immersive_play_progress",
    )
    val shape = RoundedCornerShape(12.dp)
    val height = if (roomy) 46.dp else 42.dp
    Surface(
        onClick = {
            val entry = feedResume(card, preview, model.immersiveHistoryFor(card.id))
            val checkpoint = entry?.let { historyResume(episodes, it) }
            val episodeId = if (checkpoint != null) episodes[checkpoint.episodePosition].id else {
                entry?.takeUnless { it.completed }?.episodeId
            }
            val media = episodeId?.let { preview?.takeMedia?.invoke(it) }
            model.playFromPreview(card, entry, preloadedDetail = preview?.detail, media = media)
        },
        shape = shape,
        color = if (ended) Orange else Color.White.copy(alpha = 0.16f),
        border = BorderStroke(0.75.dp, if (targetEpisode != null) Color(0xFFFFC58A).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.22f)),
        modifier = modifier
            .height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .testTag("immersive_play_$page"),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (!ended && animatedProgress > 0f) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .fillMaxHeight()
                        .fillMaxWidth(animatedProgress)
                        .background(
                            Brush.horizontalGradient(
                                listOf(
                                    Color(0xFFC94426).copy(alpha = 0.46f),
                                    CoralGlow.copy(alpha = 0.68f),
                                    Color(0xFFFFD099).copy(alpha = 0.76f),
                                )
                            )
                        ),
                )
            }
            AnimatedContent(targetEpisode, transitionSpec = {
                (slideInVertically { it } + fadeIn()).togetherWith(slideOutVertically { -it } + fadeOut())
            }, label = "immersive_play_label") { target ->
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    Icon(if (target != null) AppIcons.SkipNext else AppIcons.Play, null, Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text(if (target != null) "继续播放" else "立即播放", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                    if (target != null) Text(" · 第 $target 集", fontSize = 13.sp, color = Color.White.copy(alpha = .88f))
                    else if (totalEpisodes > 0) Text(" · 全 $totalEpisodes 集", fontSize = 13.sp, color = Color.White.copy(alpha = .8f))
                }
            }
        }
    }
}

private fun feedResume(card: DramaCard, preview: FeedPreviewUi?, saved: LibraryEntry?): LibraryEntry? {
    val episode = preview?.episode ?: return saved
    if (preview.player == null || (!preview.rendered && !preview.ended)) return saved
    if (saved != null) {
        val episodes = preview.detail?.episodes.orEmpty()
        val checkpoint = historyResume(episodes, saved)
        if (checkpoint != null) {
            if (checkpoint.seriesEnded || episodes[checkpoint.episodePosition].id != episode.id) return saved
        } else if (saved.completed || saved.episodeId != episode.id) return saved
    }
    val savedPosition = saved?.takeIf { !it.completed && it.episodeId == episode.id }?.positionMs ?: 0L
    return LibraryEntry(card, episode.id, episode.index, if (preview.ended) 0 else maxOf(savedPosition, preview.positionMs()),
        completed = preview.ended)
}

@Composable
private fun RailAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    contentDescription: String = label,
    tint: Color = Color.White,
    tag: String,
    onClick: () -> Unit,
) {
    Column(
        Modifier
            .widthIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClickLabel = contentDescription, onClick = onClick)
            .semantics { this.contentDescription = contentDescription }
            .testTag(tag)
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
        Text(
            label,
            color = Color.White,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            style = TextStyle(shadow = FeedTextShadow),
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ImmersiveTheater(state: HongguoUiState, model: HongguoViewModel) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val items = state.category.items
    val ranked = items.take(5)
    val grid = rememberLazyGridState()
    LoadAheadEffect(state.category, { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { grid.layoutInfo.totalItemsCount }, state.browseDraft == state.browseApplied, model::loadMoreBrowse)

    /** 横屏时剧种、筛选与热播榜带都在左栏，网格里不再画一遍（[headerInLeft]）。 */
    @Composable
    fun Results(headerInLeft: Boolean) {
        val gridItems = if (items.size > 3) items.drop(3) else items
        val indexOffset = if (items.size > 3) 3 else 0
        LazyVerticalGrid(columns = GridCells.Fixed(3), state = grid, modifier = Modifier.fillMaxSize().testTag("theater_results"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp).plusNavClearance(),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (!headerInLeft) {
                item(key = "theater_header", span = { GridItemSpan(maxLineSpan) }) {
                    DiscoverSharedHeader(
                        state = state,
                        model = model,
                        searchTag = "theater_search",
                        calendarTag = "theater_calendar",
                        rankTag = "theater_rank",
                        genreTagPrefix = "theater_genre_",
                        filterTag = "theater_filters",
                        stacked = false,
                        onOpenFilters = { showFilters = true },
                    )
                }
                if (ranked.isNotEmpty()) {
                    item(key = "theater_top5", span = { GridItemSpan(maxLineSpan) }) {
                        TheaterTopFiveRail(ranked, model, compact = false)
                    }
                }
            }
            if (state.category.loading && items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DarkLoading("正在读取发现…") }
            if (state.category.loaded && !state.category.loading && items.isEmpty() && state.category.error == null)
                item(span = { GridItemSpan(maxLineSpan) }) { EmptyPrompt("没有符合条件的剧集", "试试减少筛选条件，或切换类型。") }
            if (gridItems.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("全部剧集", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    val sortLabel = state.filterGroups.firstOrNull { it.key == "sort" }?.options
                        ?.firstOrNull { it.id == state.browseApplied.options["sort"] }?.label
                    if (!sortLabel.isNullOrBlank()) {
                        Text(sortLabel, color = Muted, fontSize = 12.sp)
                    }
                }
            }
            itemsIndexed(gridItems, key = { _, card -> card.id }) { index, card ->
                EditorialPosterTile(
                    card = card,
                    tag = "theater_result_${index + indexOffset}",
                    modifier = Modifier.animateItem(),
                ) { model.openDrama(card) }
            }
            state.category.error?.let { error -> item(span = { GridItemSpan(maxLineSpan) }) {
                FailurePanel(error, if (items.isNotEmpty() && state.category.hasMore) model::loadMoreBrowse else model::applyBrowse, "theater_retry")
            } }
            if (state.category.hasMore && items.isNotEmpty() && state.category.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
                LoadAheadFooter("theater_load_more")
            }
            if (!state.category.loading && !state.category.hasMore && items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
                Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = Muted, fontSize = 12.sp)
            }
        }
    }

    if (isWideLayout()) {
        WarmTwoPane(
            left = {
                Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    DiscoverSharedHeader(
                        state = state,
                        model = model,
                        searchTag = "theater_search",
                        calendarTag = "theater_calendar",
                        rankTag = "theater_rank",
                        genreTagPrefix = "theater_genre_",
                        filterTag = "theater_filters",
                        stacked = true,
                        onOpenFilters = { showFilters = true },
                    )
                    if (ranked.isNotEmpty()) TheaterTopFiveRail(ranked, model, compact = true)
                }
            },
            dividerColor = Line,
            right = { Results(headerInLeft = true) },
        )
    } else {
        Results(headerInLeft = false)
    }
    // Swiping the sheet away discards unapplied choices; otherwise auto-loading and retry would be blocked by a hidden draft.
    if (showFilters) ModalBottomSheet(onDismissRequest = { model.discardBrowseDraft(); showFilters = false }, containerColor = CardSurface) {
        FilterSheetContent(state, model) { showFilters = false }
    }
}

/** 横滑大号斜体数字热播 TOP 5 榜带；既保留沉浸暗场看榜定位，又释放首屏给全部剧集。 */
@Composable
private fun TheaterTopFiveRail(ranked: List<DramaCard>, model: HongguoViewModel, compact: Boolean) {
    val cardWidth = if (compact) 96.dp else 108.dp
    Column(
        modifier = Modifier.fillMaxWidth().testTag("theater_ranking"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.width(3.5.dp).height(15.dp).clip(CircleShape).background(Orange))
            Spacer(Modifier.width(7.dp))
            Text("热播 TOP ${ranked.size}", color = Ink, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = model::openRank)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("完整榜单", color = Muted, fontSize = 12.sp)
                Icon(AppIcons.ChevronRight, contentDescription = null, tint = Muted, modifier = Modifier.size(16.dp))
            }
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(ranked.indices.toList(), key = { idx -> ranked[idx].id }) { idx ->
                val card = ranked[idx]
                val numColor = when (idx) {
                    0 -> Color(0xFFFF8B74)
                    1 -> Color(0xFFFBBF24)
                    2 -> Color(0xFFE2E8F0)
                    else -> Color.White.copy(alpha = 0.88f)
                }
                Column(
                    modifier = Modifier
                        .width(cardWidth)
                        .clickable(role = Role.Button) { model.openDrama(card) }
                        .testTag("theater_rank_$idx"),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(DramaPosterRatio)
                            .clip(RoundedCornerShape(14.dp))
                            .background(Cream),
                    ) {
                        Cover(card.cover, card.title, Modifier.fillMaxSize())
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .align(Alignment.BottomCenter)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)),
                                    ),
                                ),
                        )
                        if (card.episodeCount > 0) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(6.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .padding(horizontal = 5.dp, vertical = 2.dp),
                            ) {
                                Text("${card.episodeCount}集", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Text(
                            text = "${idx + 1}",
                            color = numColor,
                            fontSize = if (compact) 28.sp else 32.sp,
                            fontWeight = FontWeight.Black,
                            fontStyle = FontStyle.Italic,
                            style = TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.65f), Offset(0f, 3f), 10f)),
                            modifier = Modifier.align(Alignment.BottomStart).padding(start = 7.dp, bottom = 2.dp),
                        )
                    }
                    Text(
                        text = card.title,
                        color = Ink,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** Filter groups in a sheet; shared by 剧场 (B) and 发现 (C). Applying closes the sheet. */
@Composable
internal fun FilterSheetContent(state: HongguoUiState, model: HongguoViewModel, onDone: () -> Unit) {
    Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 20.dp)
        .verticalScroll(rememberScrollState()).testTag("filter_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("筛选", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        if (state.filtersLoading) DarkLoading("正在读取可选条件…")
        state.filtersError?.let { FailurePanel(it, model::reloadFilters, "retry_filters") }
        state.filterGroups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(group.label, color = Muted, fontSize = 13.sp)
                val selected = state.browseDraft.options[group.key].orEmpty()
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    group.options.forEach { option ->
                        DarkChip(option.label, if (option.id.isBlank()) selected.isBlank() else selected == option.id,
                            "sheet_filter_${group.key}_${option.id}") { model.selectFilter(group.key, option.id) }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 24.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = { model.resetBrowse(); onDone() }, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sheet_reset")) { Text("重置", color = Ink) }
            Button(onClick = { model.applyBrowse(); onDone() }, shape = RoundedCornerShape(12.dp),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sheet_apply")) { Text("查看结果") }
        }
    }
}

@Composable
internal fun DarkChip(label: String, selected: Boolean, tag: String,
                      icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    Surface(onClick = onClick, shape = RoundedCornerShape(50), color = if (selected) Ink else Cream,
        modifier = Modifier.heightIn(min = 36.dp).semantics { this.selected = selected }.testTag(tag)) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (icon != null) Icon(icon, null, tint = if (selected) Canvas else Muted, modifier = Modifier.size(16.dp))
            Text(label, color = if (selected) Canvas else Muted, fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
        }
    }
}

@Composable
private fun DarkLoading(label: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Text(label, Modifier.padding(start = 12.dp), color = Muted, fontSize = 14.sp)
    }
}

@Composable
internal fun ImmersiveLibrary(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "immersive_library")
}
@Composable
internal fun RemoveBadge(description: String, modifier: Modifier, onClick: () -> Unit) {
    // 48dp touch target around a 32dp badge, so a near miss does not open (and auto-play) the poster underneath.
    Box(modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) {
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
            Icon(AppIcons.Close, null, tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ImmersiveDetail(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "immersive_detail")
}
