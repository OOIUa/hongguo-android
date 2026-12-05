package com.hongguo.android

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.account.AccountViewModel
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import androidx.compose.runtime.CompositionLocalProvider
import com.hongguo.android.ui.coui.LocalPageBackdrop
import com.hongguo.android.ui.coui.panelBlur
import com.hongguo.android.ui.coui.rememberPageBackdrop
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.blur.layerBackdrop
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Image
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Sort
import io.github.suqi8.coui.kmp.theme.COUITheme

@Composable
internal fun DetailScreen(state: HongguoUiState, model: HongguoViewModel, accountModel: AccountViewModel) {
    CinemaDetailScreen(state = state, model = model, accountModel = accountModel, rootTag = "detail_screen")
}

/**
 * 详情页由柔焦背景、完整海报和右侧剧集资料组成；点击海报可查看原图。
 */
@Composable
internal fun CinemaDetailScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String = "detail_screen",
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // During rotation the new window bounds can arrive before the orientation changes.
        // A portrait-height measurement would clamp both landscape scroll positions.
        val wide = isWideLayout() && maxWidth >= maxHeight
        val posterWidth = if (wide) (maxHeight * .26f).coerceIn(92.dp, 124.dp) else 120.dp
        CinemaDetailContent(state, model, accountModel, rootTag, wide, posterWidth)
    }
}

@Composable
private fun CinemaDetailContent(
    state: HongguoUiState,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
    rootTag: String,
    wide: Boolean,
    posterWidth: Dp,
) {
    val card = state.selectedCard ?: return
    val detail = state.detail
    val pageActive = LocalPageActive.current
    LaunchedEffect(card.id, detail?.id, pageActive) {
        if (pageActive && detail?.id == card.id) model.preloadReviewSummary(card.id)
    }
    val coverCandidates = remember(detail?.cover, card.cover) {
        listOfNotNull(detail?.cover, card.cover).map(String::trim).filter(String::isNotEmpty).distinct()
    }
    var failedCoverUrls by remember(card.id, coverCandidates) { mutableStateOf(emptySet<String>()) }
    val coverUrl = coverCandidates.firstOrNull { it !in failedCoverUrls }.orEmpty()
    val coverContext = LocalContext.current
    val coverRequest = remember(coverContext, coverUrl) {
        coverUrl.takeIf(String::isNotEmpty)?.let { ImageRequest.Builder(coverContext).data(it).crossfade(true).build() }
    }
    var posterLoaded by remember(card.id, coverUrl) { mutableStateOf(false) }
    val title = detail?.title?.takeIf { it.isNotBlank() } ?: card.title
    val totalEpisodes = detail?.episodes?.size ?: card.episodeCount
    val favorite = state.chaseFavorites.any { it.entry.card.id == card.id }

    var range by rememberSaveable(card.id) { mutableIntStateOf(-1) }
    var reverseOrder by rememberSaveable(card.id) { mutableStateOf(false) }
    var summaryExpanded by rememberSaveable(card.id) { mutableStateOf(false) }
    var posterPreviewOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    var reviewsOpen by rememberSaveable(card.id) { mutableStateOf(false) }
    // Adaptive portrait ratio matching the poster's intrinsic ratio (defaults to 3:4 = 0.75f).
    var posterRatio by remember(card.id, coverUrl) { mutableFloatStateOf(0.75f) }

    val portraitList = rememberLazyListState()
    val wideInfoList = rememberLazyListState()
    val wideEpisodeList = rememberLazyListState()
    val infoList = if (wide) wideInfoList else portraitList
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val posterTop = if (wide) 52.dp else statusTop + 52.dp
    val posterHeight = posterWidth / posterRatio
    val backdropHeight = posterTop + posterHeight + 24.dp
    val episodeLabel = detail?.episodes?.getOrNull(state.episodePosition)?.index
        ?: detail?.episodes?.firstOrNull()?.index

    val episodes: LazyListScope.() -> Unit = {
        if (detail != null) {
            detailEpisodes(detail, state.episodePosition, range, reverseOrder,
                onRange = { range = it },
                onToggleSort = {
                    reverseOrder = !reverseOrder
                    range = -1
                },
                onPlay = model::playEpisode,
            )
        }
    }
    val infoPane: @Composable () -> Unit = {
        val backdrop = rememberPageBackdrop()
        Box(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard)) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
                    .then(if (wide) Modifier else Modifier.testTag(rootTag)),
                state = infoList,
                contentPadding = PaddingValues(bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Full-bleed backdrop, uncut poster and adjacent detail information
                item(key = "hero") {
                    Box(modifier = Modifier.fillMaxWidth()) {
                        // Ambient blurred backdrop running edge-to-edge under the transparent status bar
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(backdropHeight)
                                .clip(RoundedCornerShape(0.dp)),
                        ) {
                            val blurModifier = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = 1.24f
                                        scaleY = 1.24f
                                    }
                                    .blur(28.dp)
                            } else {
                                Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = 1.18f
                                        scaleY = 1.18f
                                        alpha = 0.55f
                                    }
                            }
                            Box(
                                Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(
                                    COUITheme.colorScheme.containerRed,
                                    COUITheme.colorScheme.backgroundWithCard,
                                ))),
                            )
                            if (coverUrl.isNotBlank()) {
                                AsyncImage(
                                    model = coverRequest,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = blurModifier,
                                )
                            }
                            // Soft ambient vignette & seamless bottom melt into the current theme background.
                            // The vignette itself is pure black over the photo (a photo scrim, not UI chrome),
                            // so it stays black in both themes; only its bottom stop follows the theme.
                            Box(
                                Modifier
                                    .fillMaxSize()
                                    .background(
                                        Brush.verticalGradient(
                                            0.0f to Color.Black.copy(alpha = 0.36f),
                                            0.48f to Color.Black.copy(alpha = 0.16f),
                                            1.0f to COUITheme.colorScheme.backgroundWithCard,
                                        ),
                                    ),
                            )
                        }

                        // Foreground A1 Hero: Left uncut vertical poster + Right title, single-line meta & 2+1 stats bento
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = posterTop, bottom = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            val posterShape = RoundedCornerShape(14.dp)
                            Box(
                                modifier = Modifier
                                    .width(posterWidth)
                                    .aspectRatio(posterRatio)
                                    .shadow(
                                        elevation = 16.dp,
                                        shape = posterShape,
                                        ambientColor = Color.Black.copy(alpha = 0.42f),
                                        spotColor = Color.Black.copy(alpha = 0.42f),
                                    )
                                    .clip(posterShape)
                                    // Poster placeholder behind the image: neutral COUI container, not a fixed dark hex.
                                    .background(COUITheme.colorScheme.containerSolid)
                                    .border(1.dp, COUITheme.colorScheme.labelOnColor.copy(alpha = 0.24f), posterShape)
                                    .testTag("detail_poster")
                                    .clickable(enabled = posterLoaded) { posterPreviewOpen = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (!posterLoaded) {
                                    Icon(
                                        imageVector = COUIIcons.Image,
                                        contentDescription = if (coverUrl.isEmpty()) "$title 海报不可用" else null,
                                        modifier = Modifier.size(28.dp),
                                        tint = COUITheme.colorScheme.labelSecondary.copy(alpha = 0.45f),
                                    )
                                }
                                if (coverUrl.isNotBlank()) {
                                    AsyncImage(
                                        model = coverRequest,
                                        contentDescription = "$title 完整海报",
                                        contentScale = ContentScale.Fit,
                                        onError = { failedCoverUrls = failedCoverUrls + coverUrl },
                                        onSuccess = { result ->
                                            posterLoaded = true
                                            val w = result.painter.intrinsicSize.width
                                            val h = result.painter.intrinsicSize.height
                                            if (w > 0f && h > 0f && w.isFinite() && h.isFinite()) {
                                                posterRatio = (w / h).coerceIn(0.62f, 0.85f)
                                            }
                                        },
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                                if (posterLoaded) {
                                    Surface(
                                        shape = CircleShape,
                                        color = Color.Black.copy(alpha = 0.54f),
                                        modifier = Modifier
                                            .align(Alignment.BottomEnd)
                                            .padding(6.dp),
                                    ) {
                                        Text(text = "看原图",
                                            style = COUITheme.textStyles.tag,
                                            color = COUITheme.colorScheme.labelOnColor.copy(alpha = 0.92f),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = posterHeight),
                                verticalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(5.dp),
                                ) {
                                    Text(
                                        text = title,
                                        color = COUITheme.colorScheme.labelPrimary,
                                        style = COUITheme.textStyles.headlineXS.copy(
                                            fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Black,
                                        ),
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = when {
                                                totalEpisodes > 0 -> "全 $totalEpisodes 集"
                                                state.loadingDetail -> "正在读取剧集"
                                                else -> "短剧详情"
                                            },
                                            color = COUITheme.colorScheme.labelSecondary,
                                            style = COUITheme.textStyles.bodyXS,
                                            maxLines = 1,
                                        )
                                        if (episodeLabel != null) {
                                            Text("·", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                                            Text(
                                                text = "看至第 $episodeLabel 集",
                                                color = AccentInk,
                                                style = COUITheme.textStyles.bodyXS,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                    }
                                }

                                if (detail?.id == card.id) {
                                    SeriesReviewStats(
                                        detail = detail,
                                        reviewCount = state.reviewCount,
                                        onReviews = { reviewsOpen = true },
                                        modifier = Modifier.padding(top = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }

                // 2. Primary Action Row cleanly below the Hero
                item(key = "title_and_actions") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp),
                    ) {
                        DetailActions(card, detail, favorite, episodeLabel, state.loadingDetail, model, accountModel)
                    }
                }

                if (!wide) detailLoadState(state, model)

                if (detail != null) {
                    if (detail.summary.isNotBlank()) {
                        item(key = "summary") {
                            DetailSummary(
                                detail.summary, summaryExpanded, { summaryExpanded = !summaryExpanded },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                    }

                    if (state.related.isNotEmpty()) {
                        item(key = "related") {
                            RelatedWorksSection(state, model, accountModel, horizontalPadding = 16)
                        }
                    }

                    if (detail.cast.isNotEmpty()) {
                        item(key = "cast") {
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                CastSection(detail.cast)
                            }
                        }
                    }

                    if (!wide) episodes()
                }
            }

            // The lit circle samples the scrolling pane; the 48dp click target stays above it.
            CompositionLocalProvider(LocalPageBackdrop provides backdrop) {
                val blur = panelBlur(MaterialBlurDefaults::bottomSheet)
                Box(Modifier.align(Alignment.TopStart)
                    .then(if (wide) Modifier else Modifier.statusBarsPadding())
                    .padding(horizontal = 10.dp, vertical = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(36.dp).clip(CircleShape)
                        .then(blur?.backgroundModifier ?: Modifier)
                        .background(Color.Black.copy(alpha = if (blur == null) .52f else .24f)))
                    IconButton(onClick = model::closeDetail, modifier = Modifier.size(48.dp).testTag("detail_back")) {
                        Icon(COUIIcons.Back, contentDescription = "返回", modifier = Modifier.size(22.dp),
                            tint = COUITheme.colorScheme.labelOnColor)
                    }
                }
            }

            // Keep light status-bar icons while the blurred backdrop is visibly behind the transparent bar
            if (!wide) DetailStatusBar(infoList, backdropHeight - 48.dp)
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize().background(COUITheme.colorScheme.backgroundWithCard).testTag(rootTag).statusBarsPadding()) {
            Box(Modifier.weight(1f).fillMaxHeight()) { infoPane() }
            Box(Modifier.width(1.dp).fillMaxHeight().background(COUITheme.colorScheme.divider))
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxHeight(),
                state = wideEpisodeList,
                contentPadding = PaddingValues(top = 10.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                detailLoadState(state, model)
                episodes()
            }
        }
    } else {
        infoPane()
    }

    if (detail != null && detail.id == card.id) {
        SeriesReviewsOverlay(
            seriesId = detail.id, seriesTitle = title, landscape = wide, visible = reviewsOpen && pageActive,
            initialPage = state.reviewFirstPage, onDismiss = { reviewsOpen = false },
            pageLoader = { offset -> model.loadSeriesReviews(card.id, offset) },
        )
    }

    if (posterPreviewOpen && posterLoaded) {
        DetailPosterLightbox(
            url = coverUrl,
            title = title,
            onDismiss = { posterPreviewOpen = false },
        )
    }
}

private fun LazyListScope.detailLoadState(state: HongguoUiState, model: HongguoViewModel) {
    if (state.loadingDetail) {
        item(key = "loading") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // COUI 圆形进度条没有 color 参数，用 loadingViewColors 指定弧线颜色；轨道透明，与原来一致。
                CircularProgressIndicator(
                    colors = ProgressIndicatorDefaults.loadingViewColors(
                        foregroundColor = COUITheme.colorScheme.primaryText, backgroundColor = Color.Transparent),
                    strokeWidth = 2.dp, size = 20.dp)
                Text("正在获取完整选集…",
                    style = COUITheme.textStyles.bodyM,
                    modifier = Modifier.padding(start = 10.dp),
                    color = COUITheme.colorScheme.labelSecondary
                )
            }
        }
    }

    state.detailError?.let { error ->
        item(key = "error") {
            Box(Modifier.padding(horizontal = 16.dp)) { FailurePanel(error, model::retryDetails) }
        }
    }
}

@Composable
private fun DetailActions(
    card: DramaCard,
    detail: DramaDetail?,
    favorite: Boolean,
    episodeLabel: Int?,
    loading: Boolean,
    model: HongguoViewModel,
    accountModel: AccountViewModel,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Button(
            onClick = model::openPlayer,
            enabled = detail != null && detail.episodes.isNotEmpty(),
            colors = ButtonDefaults.buttonColorsPrimary(color = COUITheme.colorScheme.primary, contentColor = COUITheme.colorScheme.onPrimary),
            cornerRadius = 14.dp,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("open_player"),
        ) {
            Icon(COUIIcons.Play, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(text = when {
                    episodeLabel != null -> "立即播放 第 $episodeLabel 集"
                    detail != null -> "暂无可播放剧集"
                    loading -> "正在读取选集…"
                    else -> "暂时无法播放"
                },
                style = COUITheme.textStyles.bodyL.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        val accountState by accountModel.state.collectAsStateWithLifecycle()
        val busy = card.id in accountState.favoriteBusyIds
        val uncertain = card.id in accountState.favoriteUncertainIds
        val favoriteLabel = when {
            busy -> "正在同步收藏"
            uncertain -> "核对收藏状态"
            favorite -> "取消收藏"
            else -> "加入收藏"
        }
        val favoriteColor = if (favorite) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary
        Surface(
            onClick = { model.toggleFavorite(card) },
            enabled = !busy,
            shape = RoundedCornerShape(14.dp),
            color = if (favorite) COUITheme.colorScheme.containerRed else COUITheme.colorScheme.cardBackground,
            border = BorderStroke(1.dp, COUITheme.colorScheme.divider),
            modifier = Modifier
                .heightIn(min = 48.dp)
                .testTag("favorite_toggle")
                .semantics { contentDescription = favoriteLabel },
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        colors = ProgressIndicatorDefaults.loadingViewColors(
                            foregroundColor = favoriteColor, backgroundColor = Color.Transparent,
                        ),
                        strokeWidth = 2.dp,
                        size = 18.dp,
                    )
                } else {
                    Icon(
                        imageVector = if (favorite) COUIIcons.FavoritesFill else COUIIcons.Favorites,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        tint = favoriteColor,
                    )
                }
                Text(
                    text = if (uncertain) "核对" else if (favorite) "已收藏" else "收藏",
                    color = favoriteColor,
                    style = COUITheme.textStyles.bodyM,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                )
            }
        }
    }
}

/** 简介：三行折叠，超过 68 字给「展开 / 收起」。 */
@Composable
private fun DetailSummary(
    summary: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("简介",
                style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary
            )
            if (summary.length > 68) {
                Text(text = if (expanded) "收起" else "展开",
                    style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.Medium),
                    color = COUITheme.colorScheme.primaryText,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggle)
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                        .testTag("detail_summary_toggle")
                )
            }
        }
        Text(text = summary,
            style = COUITheme.textStyles.bodyM.copy(lineHeight = 22.sp),
            color = COUITheme.colorScheme.labelSecondary,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * 选集：范围 Tab、正序 / 倒序与 6 列网格。竖屏作为主列表的分节，横屏放进右栏列表，
 * 两种布局共用这一份实现（避免复制两份选集网格）。
 */
private fun LazyListScope.detailEpisodes(
    detail: DramaDetail,
    episodePosition: Int,
    range: Int,
    reverseOrder: Boolean,
    onRange: (Int) -> Unit,
    onToggleSort: () -> Unit,
    onPlay: (Int) -> Unit,
) {
    if (detail.episodes.isEmpty()) return
    val orderedIndices = if (reverseOrder) detail.episodes.indices.reversed() else detail.episodes.indices.toList()
    val ranges = orderedIndices.chunked(30)
    val currentRange = if (range in ranges.indices) range
    else ranges.indexOfFirst { episodePosition in it }.coerceAtLeast(0)

    item(key = "episode_header") {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("选集",
                style = COUITheme.textStyles.headlineS.copy(fontSize = 17.sp, fontWeight = FontWeight.Bold),
                color = COUITheme.colorScheme.labelPrimary
            )
            Row(
                modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (ranges.size > 1) {
                    ranges.forEachIndexed { i, indices ->
                        val selected = i == currentRange
                        Text(
                            text = "${detail.episodes[indices.first()].index}-${detail.episodes[indices.last()].index}",
                            style = COUITheme.textStyles.bodyS,
                            color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary,
                            fontSize = 13.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier
                                .quietSelectable(selected) { onRange(i) }
                                .heightIn(min = 36.dp)
                                .wrapContentHeight()
                                .testTag("episode_range_$i"),
                        )
                    }
                }
            }
            if (detail.episodes.size > 1) {
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable(onClick = onToggleSort)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .testTag("detail_episode_sort"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(COUIIcons.Sort, null, Modifier.size(14.dp), tint = COUITheme.colorScheme.labelSecondary)
                    Text(if (reverseOrder) "倒序" else "正序",
                        style = COUITheme.textStyles.bodyXS,
                        color = COUITheme.colorScheme.labelSecondary
                    )
                }
            }
        }
    }

    val activeIndices = ranges.getOrElse(currentRange) { emptyList() }
    items(activeIndices.chunked(6), key = { "ep_row_${it.first()}_$reverseOrder" }) { row ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            row.forEach { index ->
                val selected = episodePosition == index
                Surface(
                    onClick = { onPlay(index) },
                    shape = RoundedCornerShape(10.dp),
                    color = if (selected) COUITheme.colorScheme.primary else COUITheme.colorScheme.container4,
                    modifier = Modifier.weight(1f).heightIn(min = 44.dp).testTag("episode_$index"),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "${detail.episodes[index].index}",
                            style = COUITheme.textStyles.bodyM,
                            color = if (selected) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.labelPrimary,
                            fontSize = 14.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            modifier = Modifier.padding(vertical = 10.dp),
                        )
                    }
                }
            }
            repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

/**
 * 海报原图全屏查看。COUI 没有全屏图片查看器：OverlayDialog / WindowDialog 都是带标题、
 * 摘要与按钮栏的定宽提示框（DialogDefaults.MaxWidth），装不下全屏原图，所以这里保留
 * androidx Dialog 只做全屏窗口宿主，窗口内的关闭按钮与文字已是 COUI 组件与 COUI 颜色；
 * 背景是盖在照片上的纯黑遮罩（照片面常暗，深浅主题下都保持黑色），不是 UI 配色。
 */
@Composable
private fun DetailPosterLightbox(url: String, title: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.92f))
                .clickable(onClick = onDismiss)
                .testTag("detail_poster_lightbox"),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                AsyncImage(
                    model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
                    contentDescription = "$title 原图海报",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(16.dp)),
                )
                Text(text = "完整海报 · 点击任意位置关闭",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelOnColor.copy(alpha = 0.72f)
                )
            }
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(16.dp)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(COUITheme.colorScheme.labelOnColor.copy(alpha = 0.14f)),
            ) {
                Icon(COUIIcons.Close, contentDescription = "关闭原图", tint = COUITheme.colorScheme.labelOnColor)
            }
        }
    }
}

/** 演员表: 横向头像行，点击演员展开简介；上游未返回数据时隐藏。 */
@Composable
internal fun CastSection(cast: List<CastMember>) {
    var expandedId by remember { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("演员表",
            style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.Bold),
            color = COUITheme.colorScheme.labelPrimary
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            items(cast, key = { it.id }) { member ->
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                    modifier = Modifier
                        .width(68.dp)
                        .clickable(enabled = member.intro.isNotBlank()) {
                            expandedId = if (expandedId == member.id) null else member.id
                        },
                ) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(CircleShape)
                            .background(COUITheme.colorScheme.container4)
                            .border(1.dp, COUITheme.colorScheme.divider, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (member.avatar.isNotBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(LocalContext.current).data(member.avatar).crossfade(true).build(),
                                contentDescription = member.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize().clip(CircleShape),
                            )
                        } else {
                            Text(member.name.take(1),
                                style = COUITheme.textStyles.headlineS.copy(fontWeight = FontWeight.SemiBold),
                                color = COUITheme.colorScheme.labelPrimary
                            )
                        }
                    }
                    Text(text = member.name,
                        style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(text = if (member.role.isBlank()) "演员" else "饰 ${member.role}",
                        style = COUITheme.textStyles.bodyXS.copy(fontSize = 11.sp),
                        color = COUITheme.colorScheme.labelSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        val selected = cast.firstOrNull { it.id == expandedId }
        if (selected != null && selected.intro.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = COUITheme.colorScheme.cardBackground,
                border = BorderStroke(1.dp, COUITheme.colorScheme.divider),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(selected.name,
                        style = COUITheme.textStyles.bodyXS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.primaryText
                    )
                    Text(selected.intro,
                        style = COUITheme.textStyles.bodyXS.copy(lineHeight = 19.sp),
                        color = COUITheme.colorScheme.labelSecondary
                    )
                }
            }
        }
    }
}
