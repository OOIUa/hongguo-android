// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.hongguo.android.comments.ReviewScoreTier
import com.hongguo.android.comments.SeriesReview
import com.hongguo.android.comments.SeriesReviewFormat
import com.hongguo.android.comments.SeriesReviewPage
import com.hongguo.android.danmaku.DanmakuEmoji
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import io.github.suqi8.coui.kmp.theme.COUITheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A1 2+1 bento metrics block placed beside the detail poster: heat & favorites on top, interactive reviews bar below. */
@Composable
internal fun SeriesReviewStats(
    detail: DramaDetail,
    reviewCount: Int?,
    onReviews: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = COUITheme.colorScheme
    val heat = detail.hotScore
    val heatValue = when {
        heat > 0L -> SeriesReviewFormat.compactWan(heat)
        detail.heatText.isNotBlank() -> detail.heatText
            .removePrefix("红果热度值")
            .removeSuffix("热度")
            .trim()
        else -> ""
    }
    val favorites = detail.favorites
    val favoriteValue = if (favorites > 0L) SeriesReviewFormat.compactWan(favorites) else ""
    val reviewLabel = reviewCount?.let { "$it 条剧评" } ?: "剧评"
    val statCardColor = colors.cardBackground.copy(alpha = if (colors.isDark) 0.78f else 0.88f)
    val statCardBorder = colors.divider

    Column(
        modifier = modifier.fillMaxWidth().testTag("detail_reviews_stats"),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        if (heatValue.isNotBlank() || favoriteValue.isNotBlank()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                if (heatValue.isNotBlank()) {
                    DetailMetricCard(
                        icon = AppIcons.Fire,
                        iconTint = colors.primaryText,
                        label = "热度",
                        value = heatValue,
                        containerColor = statCardColor,
                        borderColor = statCardBorder,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (favoriteValue.isNotBlank()) {
                    DetailMetricCard(
                        icon = COUIIcons.Favorites,
                        iconTint = colors.primaryText,
                        label = "收藏",
                        value = favoriteValue,
                        containerColor = statCardColor,
                        borderColor = statCardBorder,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        Surface(
            onClick = onReviews,
            shape = RoundedCornerShape(12.dp),
            color = colors.containerRed,
            border = BorderStroke(1.dp, colors.divider),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .testTag("detail_reviews"),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(AppIcons.Comment, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(14.dp))
                    Text(
                        text = reviewLabel,
                        color = colors.primaryText,
                        style = COUITheme.textStyles.bodyXS,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(1.dp),
                ) {
                    Text("查看", color = colors.primaryText, style = COUITheme.textStyles.tag, fontWeight = FontWeight.SemiBold)
                    Icon(COUIIcons.ChevronForward, contentDescription = null, tint = colors.primaryText, modifier = Modifier.size(14.dp))
                }
            }
        }
    }
}

@Composable
private fun DetailMetricCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    iconTint: Color,
    label: String,
    value: String,
    containerColor: Color,
    borderColor: Color,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, borderColor),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(12.dp))
                Text(label, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.tag, maxLines = 1)
            }
            Text(
                text = value,
                color = COUITheme.colorScheme.labelPrimary,
                style = COUITheme.textStyles.bodyS,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Retains the loaded pages and cursor when the same reviews switch between a sheet and side panel. */
private class ReviewListState {
    var page by mutableStateOf<SeriesReviewPage?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set

    suspend fun load(loader: suspend (Int) -> SeriesReviewPage, initialPage: SeriesReviewPage? = null) {
        val previous = page
        if (loading || previous?.hasMore == false) return
        loading = true
        failed = false
        try {
            val offset = previous?.nextOffset ?: 0
            val batch = if (previous == null && initialPage != null) initialPage else loader(offset)
            val previousItems = previous?.items.orEmpty()
            val items = (previousItems + batch.items).distinctBy { it.id }
            page = batch.copy(
                items = items,
                total = batch.total ?: previous?.total,
                averageScore = batch.averageScore.takeIf { it > 0.0 } ?: previous?.averageScore ?: 0.0,
                bookName = batch.bookName.ifBlank { previous?.bookName.orEmpty() },
                hasMore = batch.hasMore && batch.nextOffset > offset && items.size > previousItems.size,
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

@Composable
internal fun SeriesReviewsOverlay(
    seriesId: String,
    seriesTitle: String,
    landscape: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    initialPage: SeriesReviewPage? = null,
    pageLoader: suspend (Int) -> SeriesReviewPage,
) {
    key(seriesId) {
        val reviews = remember { ReviewListState() }
        val list = rememberLazyListState()
        val scope = if (visible) rememberCoroutineScope() else null
        LaunchedEffect(visible) {
            if (visible && reviews.page == null) reviews.load(pageLoader, initialPage)
        }
        val content: @Composable (Modifier) -> Unit = { modifier ->
            SeriesReviewsContent(seriesTitle, reviews, list, onDismiss, modifier) {
                scope?.launch { reviews.load(pageLoader) }
            }
        }
        if (landscape) {
            PlayerSidePanel(visible, onDismiss, tag = "detail_reviews_panel", containerColor = COUITheme.colorScheme.backgroundWithCard, contentColor = COUITheme.colorScheme.labelPrimary) {
                content(Modifier.weight(1f).statusBarsPadding())
            }
        } else if (visible) {
            val sheetHeight = (LocalConfiguration.current.screenHeightDp * .86f).dp
            // OverlayBottomSheet：详情页在根 COUI Scaffold 的 content 里，弹窗
            // 画在根 Scaffold 的弹窗层里；模糊接 panelBlur。原 ModalBottomSheet
            // 自带拖动手柄，showDragHandle = true 保留它。
            val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
            OverlayBottomSheet(
                show = true,
                onDismissRequest = onDismiss,
                backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
                backgroundColor = sheetBlur?.backgroundColor ?: COUITheme.colorScheme.backgroundWithCard,
                materialStroke = sheetBlur != null,
                showDragHandle = true,
                modifier = Modifier.testTag("detail_reviews_sheet"),
            ) {
                content(Modifier.fillMaxWidth().height(sheetHeight).navigationBarsPadding()
                    .padding(horizontal = 20.dp))
            }
        }
    }
}

@Composable
private fun SeriesReviewsContent(
    seriesTitle: String,
    reviews: ReviewListState,
    list: LazyListState,
    onDismiss: () -> Unit,
    modifier: Modifier,
    onLoad: () -> Unit,
) {
    val page = reviews.page
    val items = page?.items.orEmpty()
    LaunchedEffect(list, page?.nextOffset, page?.hasMore, reviews.loading, reviews.failed) {
        if (page?.hasMore == true && !reviews.loading && !reviews.failed) {
            snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= items.size }.first { it }
            onLoad()
        }
    }
    val scoreLabel = page?.let { SeriesReviewFormat.score(it.averageScore) }?.takeIf { it.isNotEmpty() }?.let { "$it 分" }
    val countLabel = page?.total?.let { "$it 条" }
    val heading = listOfNotNull("剧评", scoreLabel, countLabel).joinToString(" · ")

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading,
                    style = COUITheme.textStyles.headlineM.copy(fontWeight = FontWeight.Bold, lineHeight = 26.sp),
                    color = COUITheme.colorScheme.labelPrimary,
                    modifier = Modifier.testTag("reviews_title")
                )
                Text(page?.bookName.orEmpty().ifBlank { seriesTitle },
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("reviews_subtitle")
                )
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("reviews_close")) {
                Icon(COUIIcons.Close, contentDescription = "关闭剧评", tint = COUITheme.colorScheme.labelSecondary)
            }
        }
        if (items.isEmpty()) {
            val loading = page == null && !reviews.failed
            Box(Modifier.fillMaxWidth().weight(1f).testTag(if (loading) "reviews_loading" else "reviews_empty"),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (loading) CircularProgressIndicator(
                        size = 22.dp,
                        strokeWidth = 2.dp,
                        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.primaryText),
                    )
                    Text(when {
                        loading -> "正在读取剧评…"
                        reviews.failed -> "剧评加载失败，请稍后重试"
                        else -> "这部剧还没有剧评"
                    },
                        style = COUITheme.textStyles.bodyS,
                        color = COUITheme.colorScheme.labelSecondary
                    )
                    if (reviews.failed) {
                        Text("点击重试",
                            style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                            color = COUITheme.colorScheme.primaryText,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).testTag("reviews_retry")
                                .clickable(role = Role.Button, onClick = onLoad).padding(horizontal = 12.dp, vertical = 10.dp)
                        )
                    }
                }
            }
        } else {
            LazyColumn(state = list, modifier = Modifier.fillMaxWidth().weight(1f).testTag("reviews_list"),
                contentPadding = PaddingValues(vertical = 2.dp)) {
                items(items, key = { it.id }) { review -> SeriesReviewRow(review) }
                item(key = "reviews_footer") {
                    ReviewsFooter(loading = reviews.loading, failed = reviews.failed, hasMore = page?.hasMore == true, onLoad = onLoad)
                }
            }
        }
    }
}

/** 列表最后一项：加载更多/重试/已到末尾，随列表一起滚动，不冻结在视窗底部。 */
@Composable
private fun ReviewsFooter(loading: Boolean, failed: Boolean, hasMore: Boolean, onLoad: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("reviews_more"),
        contentAlignment = Alignment.Center,
    ) {
        when {
            loading -> Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(
                    size = 16.dp,
                    strokeWidth = 2.dp,
                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.primaryText),
                )
                Text("正在加载更多…",
                    style = COUITheme.textStyles.bodyXS,
                    color = COUITheme.colorScheme.labelSecondary
                )
            }
            failed -> Text("加载失败，点击重试",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.primaryText,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLoad)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("reviews_retry")
            )
            hasMore -> Text("加载更多",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.primaryText,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLoad)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
            else -> Text("没有更多剧评了",
                style = COUITheme.textStyles.bodyXS,
                color = COUITheme.colorScheme.labelSecondary
            )
        }
    }
}

/**
 * Score badge colors from COUI hue containers: the tier keeps its hue (grey / yellow / orange /
 * red) while the fill and the text both come from theme slots, so the badge follows light/dark.
 * The top tier follows the current theme accent.
 */
private data class ScoreBadge(val background: Color, val text: Color)

@Composable
private fun scoreBadge(score: Double): ScoreBadge = when (SeriesReviewFormat.scoreTier(score)) {
    ReviewScoreTier.GRAY -> ScoreBadge(COUITheme.colorScheme.containerSolid, COUITheme.colorScheme.labelSecondary)
    ReviewScoreTier.YELLOW -> ScoreBadge(COUITheme.colorScheme.containerYellow, COUITheme.colorScheme.labelPrimary)
    ReviewScoreTier.ORANGE -> ScoreBadge(COUITheme.colorScheme.containerOrange, COUITheme.colorScheme.labelPrimary)
    ReviewScoreTier.RED -> ScoreBadge(COUITheme.colorScheme.primary, COUITheme.colorScheme.onPrimary)
}

@Composable
private fun SeriesReviewRow(review: SeriesReview) {
    Column(Modifier.fillMaxWidth().testTag("review_${review.id}")) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // The App comment endpoint anonymizes every avatar to the same placeholder, so the
            // score is a more useful and distinctive identity in the list.
            val score = SeriesReviewFormat.score(review.score)
            val badge = scoreBadge(review.score)
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(badge.background),
                contentAlignment = Alignment.Center,
            ) {
                Text(score.ifEmpty { "—" },
                    style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.Bold),
                    color = badge.text,
                    maxLines = 1
                )
            }
            Column(
                Modifier.weight(1f).padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(SeriesReviewFormat.displayName(review.author),
                        style = COUITheme.textStyles.bodyS.copy(fontWeight = FontWeight.SemiBold),
                        color = COUITheme.colorScheme.labelPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    val meta = listOfNotNull(
                        SeriesReviewFormat.time(review.createdAt).takeIf { it.isNotBlank() },
                        if (review.likes > 0) "${review.likes} 赞" else null,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta,
                            style = COUITheme.textStyles.bodyXS.copy(fontSize = 11.sp),
                            color = COUITheme.colorScheme.labelSecondary,
                            maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
                Text(DanmakuEmoji.display(review.text),
                    style = COUITheme.textStyles.bodyM.copy(lineHeight = 21.sp),
                    color = COUITheme.colorScheme.labelPrimary.copy(alpha = .9f),
                    modifier = Modifier.padding(top = 2.dp)
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(COUITheme.colorScheme.divider.copy(alpha = .6f)))
    }
}
