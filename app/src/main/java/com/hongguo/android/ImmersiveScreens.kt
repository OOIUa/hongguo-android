package com.hongguo.android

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
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import com.hongguo.android.comments.SeriesReviewFormat
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.couiPageScroll
import com.hongguo.android.ui.coui.mergedWith
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Chip
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.TabRow
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchBar
import io.github.suqi8.coui.kmp.basic.rememberTopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.topAppBarSearchContent
import io.github.suqi8.coui.kmp.basic.topAppBarSearchResults
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.GridView
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.Search
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountViewModel

/* ---------------------------------------------------------------------------------------------
 * B · 沉浸暗场: video-first, dark. Home is a vertical full-screen feed, 剧场 holds ranking and
 * filters, 追剧 shows continue-watching rails, details open on a full-bleed poster.
 *
 * COUI 视觉（对照示例 App 的 CatalogHomePage / SettingsPage）：
 * - 列表页（剧场）用 CouiPageScaffold + SettingsHome 大标题（116dp、40sp）+ TopAppBarSearchBar
 *   联动搜索，内容放分组卡片（Card 左右 16dp、下 16dp，圆角与分隔线由 CardListGroup 负责）。
 * - 颜色只读 COUITheme.colorScheme，文字只读 COUITheme.textStyles（.copy 只改字重/行高）。
 * - 视频流本身是全屏照片/视频内容：ImmersiveHome 不套脚手架（大标题会盖住视频），
 *   画面上的白字用 labelOnColor（COUI 在亮暗两套 scheme 里都是 #FFFFFF），
 *   上下渐变遮罩用 backgroundWithCard（本页强制深色主题，所以是近黑的 surface 槽位），
 *   只有直接压在照片/视频上的小徽标还用 Color.Black（见 RemoveBadge 注释）。
 * ------------------------------------------------------------------------------------------- */

private val Gold = Color(0xFFFFC56B)
private val CoralGlow = Color(0xFFFF805F)
private val WarmPeach = Color(0xFFFFD0B8)
private val FeedTextShadow = Shadow(color = Color.Black.copy(alpha = 0.65f), offset = Offset(0f, 2f), blurRadius = 8f)

@Composable
internal fun ImmersiveHome(state: HongguoUiState, model: HongguoViewModel, railClearance: Dp = 0.dp,
                           onVideoSurfaceVisible: ((Boolean) -> Unit)? = null) {
    val items = state.home.items
    val wide = isWideLayout()
    var topHolding by remember { mutableStateOf(false) }
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    // 视频底色：播放器表面与黑边本身就是黑色，不是 UI 配色，保留 Color.Black。
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("immersive_home")) {
        when {
            items.isEmpty() && (state.home.loading || !state.home.loaded) -> Row(Modifier.align(Alignment.Center),
                verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(strokeWidth = 2.dp, size = 20.dp, colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = colors.labelOnColor, backgroundColor = Color.Transparent))
                Text("正在准备推荐…", Modifier.padding(start = 12.dp), color = colors.labelOnColor.copy(alpha = .8f), style = styles.bodyM)
            }
            items.isEmpty() -> Column(Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(state.home.error ?: "这一组暂时没有剧集", color = colors.labelOnColor, style = styles.bodyL)
                // COUI 没有 OutlinedButton：暗场视频上用半透明按钮代替描边按钮。
                Button(onClick = model::refreshHome, colors = ButtonDefaults.buttonColorsTransparent(),
                    modifier = Modifier.testTag("immersive_retry")) {
                    Text("重新加载", style = styles.buttonM)
                }
            }
            else -> {
                val pager = rememberPagerState(pageCount = { items.size })
                LaunchedEffect(pager.currentPage, items.size, state.home.error) {
                    if (pager.currentPage >= items.size - 3 && state.home.hasMore && state.home.error == null) model.loadMoreHome()
                }
                // Only the settled page of a visible, unobscured home plays; anything else releases the preview.
                val previewEnabled = LocalPageActive.current && state.tab == AppTab.HOME && state.selectedCard == null && !state.playerOpen
                val preview = rememberFeedPreview(items.getOrNull(pager.settledPage), previewEnabled, model)
                topHolding = preview.holding
                if (onVideoSurfaceVisible != null && previewEnabled && preview.rendered && preview.player != null) {
                    DisposableEffect(onVideoSurfaceVisible) {
                        onVideoSurfaceVisible(true)
                        onDispose { onVideoSurfaceVisible(false) }
                    }
                }
                VerticalPager(state = pager, modifier = Modifier.fillMaxSize().testTag("immersive_feed"),
                    key = { items.getOrNull(it)?.id ?: it }, beyondViewportPageCount = 1) { page ->
                    val card = items.getOrNull(page) ?: return@VerticalPager
                    val watchedEpisode = state.history.firstOrNull { it.card.id == card.id }?.episodeIndex?.takeIf { it > 1 }
                    ImmersiveFeedPage(card, page, state.chaseFavorites.any { it.entry.card.id == card.id }, watchedEpisode, model,
                        preview.takeIf { it.cardId == card.id }, railClearance)
                }
                // On the last page, say why nothing follows instead of letting the swipe silently do nothing.
                if (pager.currentPage >= items.lastIndex) {
                    val home = state.home
                    val (message, action, onAction) = when {
                        home.error != null -> Triple(home.error, "重试", model::loadMoreHome)
                        home.loadingMore -> Triple("正在加载更多…", null, {})
                        !home.hasMore -> Triple("已经看到最后一部了", "刷新", model::refreshHome)
                        else -> Triple(null, null, {})
                    }
                    if (message != null) Row(Modifier.align(Alignment.TopCenter).statusBarsPadding().padding(top = 64.dp, start = 24.dp + railClearance, end = 24.dp)
                        .clip(RoundedCornerShape(20.dp)).background(colors.cardBackground.copy(alpha = .8f))
                        .padding(start = 16.dp, end = if (action != null) 4.dp else 16.dp).heightIn(min = 40.dp)
                        .testTag("immersive_feed_end"), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, color = colors.labelPrimary, style = styles.bodyS, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false).padding(vertical = 8.dp))
                        if (action != null) TextButton(text = action, onClick = onAction,
                            modifier = Modifier.testTag("immersive_feed_end_action"),
                            colors = ButtonDefaults.textButtonColorsBorderless(),
                            minWidth = 0.dp, minHeight = 0.dp)
                    }
                }
            }
        }
        val topBarAlpha by animateFloatAsState(if (topHolding) 0.14f else 1f, tween(200), label = "immersive_top_alpha")
        // Feed switcher and search float above the feed. On a landscape screen the status bar gap is kept tight:
        // no extra 6dp on top and no 8dp inside the tabs, so the row sits right under the bar instead of leaving a band.
        Row(Modifier.fillMaxWidth().alpha(topBarAlpha).statusBarsPadding().padding(top = if (wide) 0.dp else 6.dp, start = 12.dp + railClearance, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = model::refreshHome, modifier = Modifier.testTag("immersive_refresh")) {
                Icon(COUIIcons.Refresh, "刷新推荐", tint = colors.labelOnColor)
            }
            // 竖屏保留 tab 下划线；横屏不画：下划线离文字太远，而且压在画面上显乱。
            // 视频上的 tab 仍用原来的滑动下划线（COUI TabRow 是为页面底色设计的，盖在视频上会带底色），
            // 颜色改走 labelOnColor 槽位。
            val tabs = rememberTabIndicator()
            Row(Modifier.weight(1f).then(if (wide) Modifier else Modifier.slidingIndicator(tabs, state.homeFeed, CoralGlow)),
                horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.Bottom) {
                listOf(HomeFeed.LATEST to "最新", HomeFeed.COMIC to "漫剧", HomeFeed.GUESS to "推荐").forEach { (feed, label) ->
                    val selected = state.homeFeed == feed
                    val color by animatedTabColor(selected, Color.White, Color.White.copy(alpha = .72f))
                    Column(Modifier.tabAnchor(tabs, feed).quietSelectable(selected) { model.selectHomeFeed(feed) }
                        .heightIn(min = 44.dp).testTag("immersive_feed_${feed.name.lowercase()}").padding(top = if (wide) 0.dp else 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(label, color = color, fontSize = animatedTabSize(selected, 17.sp, 15.sp),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            style = TextStyle(shadow = FeedTextShadow))
                        Spacer(Modifier.height(3.dp))
                    }
                }
            }
            IconButton(onClick = { model.selectTab(AppTab.SEARCH) }, modifier = Modifier.testTag("immersive_search")) {
                Icon(COUIIcons.Search, "搜索", tint = colors.labelOnColor)
            }
        }
    }
}

@Composable
private fun ImmersiveFeedPage(card: DramaCard, page: Int, favorite: Boolean, watchedEpisode: Int?,
                              model: HongguoViewModel, preview: FeedPreviewUi?, railClearance: Dp) {
    val playing = preview?.player
    val wide = isWideLayout()
    val chromeAlpha by animateFloatAsState(if (preview?.holding == true) 0.14f else 1f, tween(200), label = "immersive_chrome_alpha")
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    // 视频底色同 ImmersiveHome：播放器表面本身就是黑色。
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).testTag("immersive_page_$page")) {
        val roomy = maxHeight >= 520.dp
        val topScrim = if (wide) minOf(108.dp, maxHeight * .28f) else 108.dp
        val bottomScrim = if (wide) minOf(220.dp, maxHeight * .46f) else if (roomy) 236.dp else 196.dp
        // The cover stays until the first frame; then landscape episodes sit on black, not on their poster.
        if (preview?.rendered != true) PosterImage(card.cover, Modifier.fillMaxSize())
        if (playing != null) VideoSurface(VideoPlaybackUi(player = playing, isPlaying = !preview.paused),
            Modifier.fillMaxSize().alpha(if (preview.rendered) 1f else 0f))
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
        // Right column: bottom-aligned bare 收藏 & 选集 aligned flush with the play button.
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
                    FeedStatusPill(card, preview, watchedEpisode)
                    FeedTitle(card, page, roomy) { model.openDrama(card) }
                    FeedPlayButton(card, page, preview, roomy, model, Modifier.fillMaxWidth().padding(top = 2.dp))
                }
                FeedActionRail(card, page, favorite, model, spacing = if (roomy) 14.dp else 8.dp)
            }
        }
    }
}

@Composable
private fun FeedStatusPill(card: DramaCard, preview: FeedPreviewUi?, watchedEpisode: Int?) {
    val ended = preview?.ended == true
    val playing = preview?.player != null
    val totalEpisodes = preview?.detail?.episodes?.size?.takeIf { it > 0 } ?: card.episodeCount
    val statusText = when {
        ended -> "EP.01 已看完"
        watchedEpisode != null -> "看至第 $watchedEpisode 集"
        playing -> "试播 · EP.01"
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
private fun FeedActionRail(card: DramaCard, page: Int, favorite: Boolean, model: HongguoViewModel, spacing: Dp) {
    Column(verticalArrangement = Arrangement.spacedBy(spacing), horizontalAlignment = Alignment.CenterHorizontally) {
        RailAction(if (favorite) AppIcons.StarFilled else AppIcons.Star, if (favorite) "已收藏" else "收藏",
            tint = if (favorite) Gold else Color.White, tag = "immersive_favorite_$page") { model.toggleFavorite(card) }
        RailAction(AppIcons.Grid, "选集", tag = "immersive_episodes_$page") { model.openDrama(card) }
    }
}

/** Whole play button animates left-to-right with episode 1 preview progress, turning solid vermilion when ended. */
@Composable
private fun FeedPlayButton(card: DramaCard, page: Int, preview: FeedPreviewUi?, roomy: Boolean, model: HongguoViewModel, modifier: Modifier) {
    val next = preview?.detail?.episodes?.getOrNull(1)?.takeIf { preview.ended }
    val totalEpisodes = preview?.detail?.episodes?.size?.takeIf { it > 0 } ?: card.episodeCount
    val scale by animateFloatAsState(if (next != null) 1.02f else 1f, spring(dampingRatio = .6f), label = "immersive_play_scale")
    val targetProgress = when {
        next != null -> 1f
        preview?.player != null -> preview.progress.coerceIn(0f, 1f)
        else -> 0f
    }
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = tween(260, easing = LinearEasing),
        label = "immersive_play_progress",
    )
    val shape = RoundedCornerShape(12.dp)
    val height = if (roomy) 46.dp else 42.dp
    Surface(
        onClick = {
            // 立即播放 continues the preview where it is instead of restarting episode 1.
            val first = preview?.detail?.episodes?.firstOrNull()
            when {
                next != null -> model.playFromPreview(card, next, 0)
                first != null && !preview.ended -> model.playFromPreview(card, first, preview.positionMs())
                else -> model.playDrama(card)
            }
        },
        shape = shape,
        color = if (next != null) Orange else Color.White.copy(alpha = 0.16f),
        border = BorderStroke(0.75.dp, if (next != null) Color(0xFFFFC58A).copy(alpha = 0.45f) else Color.White.copy(alpha = 0.22f)),
        modifier = modifier
            .height(height)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .testTag("immersive_play_$page"),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            if (next == null && animatedProgress > 0f) {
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
            AnimatedContent(next, transitionSpec = {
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
                    if (target != null) Text(" · 第 ${target.index} 集", fontSize = 13.sp, color = Color.White.copy(alpha = .88f))
                    else if (totalEpisodes > 0) Text(" · 全 $totalEpisodes 集", fontSize = 13.sp, color = Color.White.copy(alpha = .8f))
                }
            }
        }
    }
}

@Composable
private fun RailAction(icon: ImageVector, label: String, tint: Color = COUITheme.colorScheme.labelOnColor,
                       tag: String, onClick: () -> Unit) {
    Column(Modifier.widthIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable(role = Role.Button, onClick = onClick)
        .testTag(tag).padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
        Text(label, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            style = TextStyle(shadow = FeedTextShadow))
    }
}

/**
 * 剧场：示例 App CatalogHomePage 的结构——CouiPageScaffold + SettingsHome 大标题，
 * 搜索胶囊长在顶栏里（TopAppBarSearchBar + rememberTopAppBarSearchState），
 * 内容是分组卡片。搜到的本地结果用结果列表；按键盘搜索则带着词去真正的搜索页。
 */
@Composable
internal fun ImmersiveTheater(state: HongguoUiState, model: HongguoViewModel) {
    var showFilters by rememberSaveable { mutableStateOf(false) }
    val items = state.category.items
    val ranked = items.take(3)
    val grid = rememberLazyGridState()
    val wide = isWideLayout()
    val colors = COUITheme.colorScheme
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val searchState = rememberTopAppBarSearchState(active = searching)
    val searchResults = rememberLazyListState()
    val matches = remember(query, items) {
        if (query.isBlank()) emptyList() else items.filter { it.title.contains(query, ignoreCase = true) }
    }
    LoadAheadEffect(state.category, { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1 },
        { grid.layoutInfo.totalItemsCount }, state.browseDraft == state.browseApplied, model::loadMoreBrowse)

    CouiPageScaffold(
        title = "剧场",
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = wide,
        actions = { RankEntryButton(model, "theater_rank") },
        topBarSearchState = searchState,
        topBarBottomContent = {
            TopAppBarSearchBar(
                query = query,
                onQueryChange = { query = it },
                expanded = searching,
                onExpandedChange = { active -> searching = active; if (!active) query = "" },
                cancelText = "取消",
                modifier = Modifier.testTag("theater_search"),
                onSearch = { text -> if (text.isNotBlank()) { model.updateQuery(text); model.search() } },
                label = "搜索剧名或关键词",
            )
        },
    ) { scope ->
        Box(Modifier.fillMaxSize()) {
            if (searchState.isContentVisible) {
                Box(Modifier.fillMaxSize().topAppBarSearchContent(searchState)) {
                    if (wide) {
                        Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
                            WarmTwoPane(
                                left = {
                                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp),
                                        verticalArrangement = Arrangement.spacedBy(16.dp)) {
                                        TheaterGenres(state, model)
                                        TheaterFilters(state, model, stacked = true) { showFilters = true }
                                        if (ranked.isNotEmpty()) TheaterRanking(ranked, model, compact = true)
                                    }
                                },
                                dividerColor = colors.divider,
                                right = {
                                    TheaterGrid(state, model, grid, scope, ranked, headerInLeft = true,
                                        PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp).plusNavClearance()) { showFilters = true }
                                },
                            )
                        }
                    } else {
                        TheaterGrid(state, model, grid, scope, ranked, headerInLeft = false,
                            scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance()) { showFilters = true }
                    }
                }
            }
            if (searchState.isResultsVisible) {
                LazyColumn(
                    modifier = Modifier.fillMaxSize().couiPageScroll().topAppBarSearchResults(searchState),
                    state = searchResults,
                    contentPadding = scope.contentPadding.mergedWith(PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)).plusNavClearance(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    flingBehavior = rememberCOUIFlingBehavior(),
                ) {
                    if (matches.isEmpty()) {
                        item { EmptyPrompt("没有找到相关剧集", "试试缩短关键词，或换个剧名再搜索。") }
                    } else {
                        itemsIndexed(matches, key = { _, card -> card.id }) { index, card ->
                            DramaResult(card, index, tag = "theater_search_$index") { model.openDrama(card) }
                        }
                    }
                }
            }
            // Swiping the sheet away discards unapplied choices; otherwise auto-loading and retry would be blocked by a hidden draft.
            // COUI 底部弹窗画在根 Scaffold 的弹窗层里（MainActivity 已换成 COUI Scaffold）；
            // 模糊按 CouiBlur.kt 接 panelBlur，没有页面背景层时退回不透明底色。
            val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
            OverlayBottomSheet(
                show = showFilters,
                onDismissRequest = { model.discardBrowseDraft(); showFilters = false },
                backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
                backgroundColor = sheetBlur?.backgroundColor ?: colors.cardBackground,
                materialStroke = sheetBlur != null,
            ) {
                FilterSheetContent(state, model) { showFilters = false }
            }
        }
    }
}

/** 剧场网格：竖屏时顶部是剧种 tab、筛选与热播榜；横屏时它们在左栏，网格里不再画一遍。 */
@Composable
private fun TheaterGrid(state: HongguoUiState, model: HongguoViewModel, grid: androidx.compose.foundation.lazy.grid.LazyGridState,
                        scope: com.hongguo.android.ui.coui.CouiPageContentScope, ranked: List<DramaCard>,
                        headerInLeft: Boolean, contentPadding: PaddingValues, onShowFilters: () -> Unit) {
    val items = state.category.items
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    LazyVerticalGrid(columns = GridCells.Fixed(3), state = grid,
        modifier = Modifier.fillMaxSize().couiPageScroll().testTag("theater_results"),
        contentPadding = contentPadding,
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        flingBehavior = rememberCOUIFlingBehavior()) {
        if (!headerInLeft) {
            item(span = { GridItemSpan(maxLineSpan) }) { TheaterGenres(state, model) }
            item(span = { GridItemSpan(maxLineSpan) }) { TheaterFilters(state, model, stacked = false, onMore = onShowFilters) }
            if (ranked.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { TheaterRanking(ranked, model, compact = false) }
        }
        if (state.category.loading && items.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) { DarkLoading("正在读取剧场…") }
        if (state.category.loaded && !state.category.loading && items.isEmpty() && state.category.error == null)
            item(span = { GridItemSpan(maxLineSpan) }) { EmptyPrompt("没有符合条件的剧集", "试试减少筛选条件，或切换类型。") }
        val featuredCount = ranked.size
        if (featuredCount > 0 && items.size > featuredCount) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("全部剧集", color = colors.labelPrimary, style = styles.headlineS.copy(fontWeight = FontWeight.Bold),
                modifier = Modifier.padding(top = 4.dp))
        }
        itemsIndexed(items.subList(featuredCount, items.size), key = { _, card -> card.id }) { index, card ->
            Column(Modifier.animateItem().clickable(role = Role.Button) { model.openDrama(card) }.testTag("theater_result_${index + featuredCount}"),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Cover(card.cover, card.title, Modifier.fillMaxWidth().aspectRatio(DramaPosterRatio))
                Text(card.title, color = colors.labelPrimary, style = styles.bodyS,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        state.category.error?.let { error -> item(span = { GridItemSpan(maxLineSpan) }) {
            FailurePanel(error, if (items.isNotEmpty() && state.category.hasMore) model::loadMoreBrowse else model::applyBrowse, "theater_retry")
        } }
        if (state.category.hasMore && items.isNotEmpty() && state.category.error == null) item(span = { GridItemSpan(maxLineSpan) }) {
            LoadAheadFooter("theater_load_more")
        }
        if (!state.category.loading && !state.category.hasMore && items.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("已经到底了", Modifier.fillMaxWidth().padding(vertical = 8.dp), color = colors.labelTertiary, style = styles.bodyXS)
        }
    }
}

/** 剧场剧种 tab：COUI TabRow（原来是手写的大字 tab + 滑动下划线）。筛选入口原来在这里的 IconButton 已移到顶栏 actions（榜单）与搜索胶囊。 */
@Composable
private fun TheaterGenres(state: HongguoUiState, model: HongguoViewModel) {
    val genres = listOf("short_play" to "短剧", "comic_series" to "漫剧", "ai_series" to "AI 剧")
    TabRow(
        tabs = genres.map { it.second },
        selectedTabIndex = genres.indexOfFirst { it.first == state.browseDraft.genre }.coerceAtLeast(0),
        onTabSelected = { index -> model.changeGenre(genres[index].first) },
        modifier = Modifier.fillMaxWidth().testTag("theater_genres"),
    )
}

/** 筛选与排序 chip；半宽左栏里横向滚动看不全，改成换行。 */
@Composable
private fun TheaterFilters(state: HongguoUiState, model: HongguoViewModel, stacked: Boolean, onMore: () -> Unit) {
    val selected = state.browseApplied.options.values.count { it.isNotBlank() }

    @Composable
    fun Chips() {
        DarkChip(if (selected > 0) "筛选 · $selected" else "筛选", selected > 0, "theater_filters", COUIIcons.Tune, onMore)
        state.filterGroups.firstOrNull { it.key == "sort" }?.options?.filter { it.id.isNotBlank() }?.forEach { option ->
            val on = state.browseApplied.options["sort"] == option.id
            DarkChip(option.label, on, "theater_sort_${option.id}") {
                model.selectFilter("sort", option.id)
                model.applyBrowse()
            }
        }
    }
    if (stacked) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) { Chips() }
    } else {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { Chips() }
    }
}

/** 热播榜前三：分组卡片 + CardListGroup 行；[compact] 是半宽左栏用的窄版本，播放按钮只剩图标。 */
@Composable
private fun TheaterRanking(ranked: List<DramaCard>, model: HongguoViewModel, compact: Boolean) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("热播榜", color = colors.labelPrimary, style = styles.headlineS.copy(fontWeight = FontWeight.Bold))
        Card(modifier = Modifier.fillMaxWidth().testTag("theater_ranking")) {
            CardListGroup {
                ranked.forEachIndexed { index, card ->
                    item(key = card.id) {
                        BasicComponent(
                            title = card.title,
                            summary = card.episodeCount.takeIf { it > 0 }?.let { "全 $it 集" },
                            startAction = {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(if (compact) 8.dp else 12.dp)) {
                                    Text("${index + 1}",
                                        color = listOf(colors.primary, colors.orange, colors.yellow)[index],
                                        style = styles.displayXS.copy(fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic),
                                        modifier = Modifier.width(if (compact) 20.dp else 22.dp))
                                    Cover(card.cover, card.title, Modifier.width(if (compact) 40.dp else 48.dp).height(if (compact) 54.dp else 64.dp))
                                }
                            },
                            endActions = {
                                Button(onClick = { model.playDrama(card) }, cornerRadius = 50.dp,
                                    colors = ButtonDefaults.buttonColors(),
                                    modifier = Modifier.heightIn(min = 36.dp).testTag("theater_rank_play_$index")) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(COUIIcons.Play, null, modifier = Modifier.size(16.dp))
                                        if (!compact) Text("播放", style = styles.buttonS)
                                    }
                                }
                            },
                            onClick = { model.openDrama(card) },
                            modifier = Modifier.testTag("theater_rank_$index"),
                        )
                    }
                }
            }
        }
    }
}

/** Filter groups in a sheet; shared by 剧场 (B) and 发现 (C). Applying closes the sheet. */
@Composable
internal fun FilterSheetContent(state: HongguoUiState, model: HongguoViewModel, onDone: () -> Unit) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Column(Modifier.fillMaxWidth().heightIn(max = 520.dp).padding(horizontal = 20.dp)
        .verticalScroll(rememberScrollState()).testTag("filter_sheet"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("筛选", color = colors.labelPrimary, style = styles.headlineS.copy(fontWeight = FontWeight.Bold))
        if (state.filtersLoading) DarkLoading("正在读取可选条件…")
        state.filtersError?.let { FailurePanel(it, model::reloadFilters, "retry_filters") }
        state.filterGroups.forEach { group ->
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(group.label, color = colors.labelSecondary, style = styles.bodyS)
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
            // COUI 没有 OutlinedButton：重置用次要按钮，查看结果用主按钮。
            Button(onClick = { model.resetBrowse(); onDone() }, cornerRadius = 12.dp,
                colors = ButtonDefaults.buttonColors(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sheet_reset")) { Text("重置", style = styles.buttonM) }
            Button(onClick = { model.applyBrowse(); onDone() }, cornerRadius = 12.dp,
                colors = ButtonDefaults.buttonColorsPrimary(),
                modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("sheet_apply")) { Text("查看结果", style = styles.buttonM) }
        }
    }
}

@Composable
internal fun DarkChip(label: String, selected: Boolean, tag: String,
                      icon: ImageVector? = null, onClick: () -> Unit) {
    Chip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = Modifier.semantics { this.selected = selected }.testTag(tag),
        icon = icon?.let { { Icon(it, null, Modifier.size(16.dp)) } },
    )
}

@Composable
private fun DarkLoading(label: String) {
    val colors = COUITheme.colorScheme
    val styles = COUITheme.textStyles
    Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(strokeWidth = 2.dp, size = 20.dp)
        Text(label, Modifier.padding(start = 12.dp), color = colors.labelSecondary, style = styles.bodyM)
    }
}

@Composable
internal fun ImmersiveLibrary(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaChaseScreen(state = state, model = model, accountModel = accountModel, rootTag = "immersive_library")
}
@Composable
internal fun RemoveBadge(description: String, modifier: Modifier, onClick: () -> Unit) {
    val colors = COUITheme.colorScheme
    // 48dp touch target around a 32dp badge, so a near miss does not open (and auto-play) the poster underneath.
    Box(modifier.size(48.dp).clickable(role = Role.Button, onClick = onClick).semantics { contentDescription = description },
        contentAlignment = Alignment.Center) {
        // 徽标直接压在海报照片上：主题 surface 在浅色下是白底，白图标会看不见，
        // 所以这里仍用黑色半透明底——它是照片上的阴影，不是 UI 配色。
        Box(Modifier.size(32.dp).clip(CircleShape).background(Color.Black.copy(alpha = .6f)), contentAlignment = Alignment.Center) {
            Icon(COUIIcons.Close, null, tint = colors.labelOnColor, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
internal fun ImmersiveDetail(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "immersive_detail")
}
