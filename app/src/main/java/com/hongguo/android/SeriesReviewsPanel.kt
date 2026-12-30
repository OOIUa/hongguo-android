// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.android.comments.ReviewScoreTier
import com.hongguo.android.comments.SeriesReview
import com.hongguo.android.comments.SeriesReviewFormat
import com.hongguo.android.comments.SeriesReviewPage
import com.hongguo.android.danmaku.DanmakuEmoji
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
internal fun SeriesScoreBadge(score: Double?, modifier: Modifier = Modifier) {
    if (score == null || !score.isFinite() || score <= 0 || score > 10) return
    Row(
        modifier = modifier.background(Color.Black.copy(alpha = 0.76f), RoundedCornerShape(50))
            .padding(horizontal = 6.dp, vertical = 3.dp).testTag("series_score"),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        val gold = Color(0xFFFFDA81)
        Icon(AppIcons.StarFilled, contentDescription = "评分", tint = gold, modifier = Modifier.size(10.dp))
        Text(SeriesReviewFormat.score(score), color = gold, fontSize = 11.sp, lineHeight = 13.sp,
            fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** A1 2+1 bento metrics block placed beside the detail poster: heat & favorites on top, interactive reviews bar below. */
@Composable
internal fun SeriesReviewStats(
    detail: DramaDetail,
    reviewCount: Int?,
    seriesScore: Double?,
    onReviews: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalHongguoPalette.current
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
    val countLabel = reviewCount?.let { "$it 条剧评" } ?: "剧评"
    val reviewLabel = seriesScore?.let { "${SeriesReviewFormat.score(it)} 分 · $countLabel" } ?: countLabel
    val statCardColor = if (palette.isDark) CardSurface.copy(alpha = 0.78f) else CardSurface.copy(alpha = 0.88f)
    val statCardBorder = if (palette.isDark) Color.White.copy(alpha = 0.11f) else Line
    val starTint = if (palette.isDark) Color(0xFFF5B841) else Color(0xFFD68910)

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
                        iconTint = AccentInk,
                        label = "热度",
                        value = heatValue,
                        containerColor = statCardColor,
                        borderColor = statCardBorder,
                        modifier = Modifier.weight(1f),
                    )
                }
                if (favoriteValue.isNotBlank()) {
                    DetailMetricCard(
                        icon = AppIcons.Star,
                        iconTint = starTint,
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
            color = SoftOrange,
            border = BorderStroke(1.dp, AccentBorder),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 36.dp)
                .testTag("detail_reviews"),
        ) {
            BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                val compact = maxWidth / LocalDensity.current.fontScale < 210.dp
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (!compact) {
                        Icon(AppIcons.Comment, contentDescription = null, tint = AccentInk,
                            modifier = Modifier.padding(end = 6.dp).size(14.dp))
                    }
                    Text(
                        text = reviewLabel,
                        modifier = Modifier.weight(1f),
                        color = AccentInk,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!compact) {
                        Text("查看", color = AccentInk, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Icon(AppIcons.ChevronRight, contentDescription = null, tint = AccentInk, modifier = Modifier.size(14.dp))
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
                Text(label, color = Muted, fontSize = 10.sp, maxLines = 1)
            }
            Text(
                text = value,
                color = Ink,
                fontSize = 14.sp,
                fontWeight = FontWeight.ExtraBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Retains the loaded pages and cursor when the same reviews switch between a sheet and side panel. */
internal class ReviewListState {
    var page by mutableStateOf<SeriesReviewPage?>(null)
        private set
    var loading by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var needsTap by mutableStateOf(false)
        private set

    suspend fun load(loader: suspend (Int) -> SeriesReviewPage, initialPage: SeriesReviewPage? = null) {
        if (loading || page?.hasMore == false) return
        loading = true
        failed = false
        try {
            // An entire batch can contain duplicates or filtered rows. Follow the server cursor,
            // but require a tap after three such batches to bound automatic requests.
            repeat(3) {
                val previous = page
                val offset = previous?.nextOffset ?: 0
                val batch = if (previous == null && initialPage != null) initialPage else loader(offset)
                val previousItems = previous?.items.orEmpty()
                val items = (previousItems + batch.items).distinctBy { it.id }
                val hasMore = batch.hasMore && batch.nextOffset > offset
                page = batch.copy(items = items, total = previous?.total ?: batch.total, hasMore = hasMore)
                if (items.size > previousItems.size || !hasMore) {
                    needsTap = false
                    return
                }
            }
            needsTap = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SeriesReviewsOverlay(
    seriesId: String,
    seriesTitle: String,
    landscape: Boolean,
    visible: Boolean,
    onDismiss: () -> Unit,
    seriesScore: Double? = null,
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
            SeriesReviewsContent(seriesTitle, seriesScore, reviews, list, onDismiss, modifier) {
                scope?.launch { reviews.load(pageLoader) }
            }
        }
        if (landscape) {
            PlayerSidePanel(visible, onDismiss, tag = "detail_reviews_panel", containerColor = Canvas, contentColor = Ink) {
                content(Modifier.weight(1f).statusBarsPadding())
            }
        } else if (visible) {
            val sheetHeight = (LocalConfiguration.current.screenHeightDp * .86f).dp
            ModalBottomSheet(
                onDismissRequest = onDismiss, containerColor = Canvas, contentColor = Ink,
                sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            ) {
                content(Modifier.fillMaxWidth().height(sheetHeight).navigationBarsPadding()
                    .padding(horizontal = 20.dp).testTag("detail_reviews_sheet"))
            }
        }
    }
}

@Composable
private fun SeriesReviewsContent(
    seriesTitle: String,
    seriesScore: Double?,
    reviews: ReviewListState,
    list: LazyListState,
    onDismiss: () -> Unit,
    modifier: Modifier,
    onLoad: () -> Unit,
) {
    val page = reviews.page
    val items = page?.items.orEmpty()
    LaunchedEffect(list, page?.nextOffset, page?.hasMore, reviews.loading, reviews.failed, reviews.needsTap) {
        if (page?.hasMore == true && !reviews.loading && !reviews.failed && !reviews.needsTap) {
            snapshotFlow { (list.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) >= items.size }.first { it }
            onLoad()
        }
    }
    val scoreLabel = seriesScore?.let { "${SeriesReviewFormat.score(it)} 分" }
    val countLabel = page?.total?.let { "$it 条" }
    val heading = listOfNotNull("剧评", scoreLabel, countLabel).joinToString(" · ")

    Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(heading, color = Ink, fontSize = 20.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.testTag("reviews_title"))
                Text(seriesTitle, color = Muted, fontSize = 12.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("reviews_subtitle"))
            }
            IconButton(onClick = onDismiss, modifier = Modifier.testTag("reviews_close")) {
                Icon(AppIcons.Close, contentDescription = "关闭剧评", tint = Muted)
            }
        }
        if (items.isEmpty()) {
            val loading = reviews.loading || (page == null && !reviews.failed)
            Box(Modifier.fillMaxWidth().weight(1f).testTag(if (loading) "reviews_loading" else "reviews_empty"),
                contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp, color = AccentInk)
                    Text(when {
                        loading -> "正在读取剧评…"
                        reviews.failed -> "剧评加载失败，请稍后重试"
                        page?.hasMore == true || (page?.total ?: 0) > 0 -> "暂未找到可显示的文字剧评"
                        else -> "这部剧还没有剧评"
                    }, color = Muted, fontSize = 13.sp)
                    if (!loading && (reviews.failed || page?.hasMore == true)) {
                        Text(if (reviews.failed) "点击重试" else "继续加载", color = AccentInk, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.clip(RoundedCornerShape(8.dp)).testTag(if (reviews.failed) "reviews_retry" else "reviews_more")
                                .clickable(role = Role.Button, onClick = onLoad).padding(horizontal = 12.dp, vertical = 10.dp))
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
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AccentInk)
                Text("正在加载更多…", color = Muted, fontSize = 12.sp)
            }
            failed -> Text(
                "加载失败，点击重试",
                color = AccentInk,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLoad)
                    .padding(horizontal = 10.dp, vertical = 6.dp)
                    .testTag("reviews_retry"),
            )
            hasMore -> Text(
                "加载更多",
                color = AccentInk,
                fontSize = 12.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLoad)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            else -> Text("没有更多剧评了", color = Muted, fontSize = 12.sp)
        }
    }
}

/** Solid score badge colors; the top tier follows the current theme accent. */
private data class ScoreBadge(val background: Color, val text: Color)

@Composable
private fun scoreBadge(score: Double): ScoreBadge = when (SeriesReviewFormat.scoreTier(score)) {
    ReviewScoreTier.GRAY -> ScoreBadge(Color(0xFFB0B5BC), Color.Black)
    ReviewScoreTier.YELLOW -> ScoreBadge(Color(0xFFFFC01F), Color(0xFF221A14))
    ReviewScoreTier.ORANGE -> ScoreBadge(Color(0xFFF5821F), Color(0xFF221A14))
    ReviewScoreTier.RED -> ScoreBadge(Orange, OnOrange)
}

@Composable
private fun SeriesReviewRow(review: SeriesReview) {
    Column(Modifier.fillMaxWidth().testTag("review_${review.id}")) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 10.dp),
            verticalAlignment = Alignment.Top,
        ) {
            // This badge belongs to the reviewer, independent of the published drama score.
            val score = SeriesReviewFormat.score(review.score)
            val badge = scoreBadge(review.score)
            Box(
                Modifier.size(36.dp).clip(CircleShape).background(badge.background),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    score.ifEmpty { "—" },
                    color = badge.text,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                )
            }
            Column(
                Modifier.weight(1f).padding(start = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        SeriesReviewFormat.displayName(review.author),
                        color = Ink,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    val meta = listOfNotNull(
                        SeriesReviewFormat.time(review.createdAt).takeIf { it.isNotBlank() },
                        if (review.likes > 0) "${review.likes} 赞" else null,
                    ).joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(meta, color = Muted, fontSize = 11.sp, maxLines = 1,
                            modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Text(
                    DanmakuEmoji.display(review.text),
                    color = Ink.copy(alpha = .9f),
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line.copy(alpha = .6f)))
    }
}
