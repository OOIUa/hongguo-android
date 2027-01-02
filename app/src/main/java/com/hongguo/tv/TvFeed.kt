// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.hongguo.account.AccountSessionStatus
import com.hongguo.android.*
import com.hongguo.api.service.Stream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay

private val homeChannels = listOf(
    HomeFeed.GUESS to "推荐",
    HomeFeed.RECOMMEND to "热度",
    HomeFeed.LIVE_ACTION to "真人剧",
    HomeFeed.COMIC to "漫剧",
)

private class TvPreview {
    var player by mutableStateOf<ExoPlayer?>(null)
    var detail by mutableStateOf<DramaDetail?>(null)
    var rendered by mutableStateOf(false)
    var failed by mutableStateOf(false)
    var ended by mutableStateOf(false)
    var muted by mutableStateOf(true)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun tvPreview(card: DramaCard?, model: HongguoViewModel, retry: Int): TvPreview {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val lifecycleState by lifecycle.currentStateFlow.collectAsState()
    val active = card != null && lifecycleState.isAtLeast(Lifecycle.State.RESUMED)
    val preview = remember(card?.id, active, retry) { TvPreview() }
    LaunchedEffect(preview) {
        if (card == null || !active) return@LaunchedEffect
        // Debounce slightly longer so fast D-pad browsing along the poster rail stays buttery smooth.
        delay(450)
        var video: PreparedVideo? = null
        var pinnedPath: String? = null
        var source: VideoSourceHandle? = null
        var player: ExoPlayer? = null
        var watchTime: WatchTimeBinding? = null
        try {
            val (detail, media) = model.previewFirstEpisode(card)
            video = media
            if (media.session == null && media.path.isNotBlank()) {
                Stream.pin(media.path)
                pinnedPath = media.path
            }
            val handle = videoSourceHandleFor(media)
            source = handle
            val control = DefaultLoadControl.Builder().setBufferDurationsMs(3_000, 15_000, 500, 1_000)
                .setTargetBufferBytes(6 * 1024 * 1024).setPrioritizeTimeOverSizeThresholds(true).build()
            val created = createVideoPlayer(context, control)
            player = created
            watchTime = WatchTimeBinding(model.watchTimeTracker, created, lifecycle, Lifecycle.State.RESUMED)
            val failure = CompletableDeferred<Unit>()
            created.volume = 0f
            created.addListener(object : Player.Listener {
                override fun onRenderedFirstFrame() { preview.rendered = true }
                override fun onPlaybackStateChanged(state: Int) {
                    preview.ended = state == Player.STATE_ENDED
                }
                override fun onPlayerError(error: PlaybackException) { failure.complete(Unit) }
            })
            created.setMediaSource(handle.mediaSource)
            preview.detail = detail
            preview.player = created
            created.prepare()
            created.play()
            failure.await()
            preview.failed = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            preview.failed = true
        } finally {
            watchTime?.close()
            preview.rendered = false
            preview.player = null
            runCatching { source?.cancelActiveReads() }
            player?.release()
            video?.session?.close()
            pinnedPath?.let { Stream.unpin(it) }
        }
    }
    return preview
}

// Only public title/summary text is available in a card. Keep the original order for an equal match.
private fun terms(card: DramaCard): Set<String> =
    (card.title + " " + card.summary.take(180)).split(Regex("[^\\p{L}\\p{N}]+"))
        .flatMap { word -> if (word.length > 1) word.windowed(2) else emptyList() }.toSet()

@Composable
internal fun TvHome(state: HongguoUiState, model: HongguoViewModel, entryFocus: FocusRequester, focusRail: (() -> Unit)?) {
    val application = LocalContext.current.applicationContext as HongguoApplication
    val account by application.accountRepository.state.collectAsStateWithLifecycle()
    val owner = account.profile?.id?.takeIf { account.sessionStatus == AccountSessionStatus.LOGGED_IN }.orEmpty()
    HomeChannelContent(state, owner) { HomeChannel(state, model, entryFocus, focusRail) }
}

@Composable
private fun HomeChannel(state: HongguoUiState, model: HongguoViewModel, entryFocus: FocusRequester, focusRail: (() -> Unit)?) {
    val feed = state.home
    var index by rememberSaveable { mutableIntStateOf(0) }
    var cursor by rememberSaveable { mutableStateOf("") }
    var continueMode by rememberSaveable { mutableStateOf(false) }
    var hidden by rememberSaveable(stateSaver = listSaver(save = { it }, restore = { it })) {
        mutableStateOf(emptyList<String>())
    }
    var preferred by rememberSaveable { mutableStateOf("") }

    val visible = remember(feed.items, hidden) { feed.items.filterNot { it.id in hidden } }
    val ordered = remember(visible, preferred) {
        val source = visible.indexOfFirst { it.id == preferred }
        if (source < 0) visible else {
            val favorites = terms(visible[source])
            val tail = visible.drop(source + 1)
            val score = tail.associate { card -> card.id to terms(card).count { it in favorites } }
            visible.take(source + 1) + tail.sortedByDescending { score.getValue(it.id) }
        }
    }
    val current = ordered.indexOfFirst { it.id == cursor }.takeIf { it >= 0 }
        ?: index.coerceIn(0, ordered.lastIndex.coerceAtLeast(0))
    val card = ordered.getOrNull(current)

    var retry by remember(card?.id) { mutableIntStateOf(0) }
    val preview = tvPreview(card.takeIf { state.selectedCard == null && !state.playerOpen }, model, retry)
    val railFocused by rememberUpdatedState(LocalRailFocused.current)
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val railListState = rememberLazyListState()

    LaunchedEffect(card != null, windowFocused) {
        if (card != null && windowFocused) {
            withFrameNanos { }
            if (!railFocused) runCatching { entryFocus.requestFocus() }
        }
    }
    LaunchedEffect(current, ordered.size, feed.hasMore, feed.error) {
        if (current >= ordered.size - 4 && feed.hasMore && feed.error == null) model.loadMoreHome()
    }
    LaunchedEffect(state.history.isEmpty()) {
        if (state.history.isEmpty()) continueMode = false
    }

    fun playCard(targetCard: DramaCard) {
        if (targetCard.id == card?.id) {
            val list = preview.detail?.episodes.orEmpty()
            val ep = if (preview.ended && list.size > 1) list[1] else list.firstOrNull()
            if (ep != null && preview.rendered) {
                model.playFromPreview(
                    targetCard, ep,
                    if (preview.ended) 0 else preview.player?.currentPosition?.coerceAtLeast(0) ?: 0,
                )
                return
            }
        }
        model.playDrama(targetCard)
    }

    Box(Modifier.fillMaxSize()) {
        TvAmbientBackdrop(card?.cover, alpha = 0.36f)

        Column(
            modifier = Modifier
                .fillMaxSize()
                .focusGroup()
                .testTag("tv_home"),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Top Channel Strip + Continue Watching + Refresh
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                homeChannels.forEachIndexed { idx, (channel, title) ->
                    val target = if (card == null && state.homeFeed == channel) Modifier.focusRequester(entryFocus) else Modifier
                    TvChip(
                        label = title,
                        selected = !continueMode && channel == state.homeFeed,
                        onClick = {
                            continueMode = false
                            model.selectHomeFeed(channel)
                        },
                        modifier = target.onPreviewKeyEvent {
                            if (idx == 0 && it.type == KeyEventType.KeyDown && it.key == Key.DirectionLeft && focusRail != null) {
                                focusRail(); true
                            } else false
                        },
                    )
                }
                if (state.history.isNotEmpty()) {
                    TvChip(
                        label = "继续观看",
                        selected = continueMode,
                        badge = "${state.history.size}",
                        onClick = { continueMode = !continueMode },
                        modifier = Modifier.testTag("tv_feed_continue"),
                    )
                }
                Spacer(Modifier.weight(1f))
                TvButton(
                    label = "换一批",
                    onClick = {
                        continueMode = false
                        index = 0
                        cursor = ""
                        model.refreshHome()
                    },
                    enabled = !feed.loading,
                    icon = AppIcons.Refresh,
                    compact = true,
                )
            }

            if (card == null) {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (feed.loading || !feed.loaded) {
                        CircularProgressIndicator(Modifier.size(28.dp), strokeWidth = 2.5.dp, color = TvPalette.Peach)
                    }
                    Text(
                        when {
                            feed.loading || !feed.loaded -> "正在加载精选剧集…"
                            feed.error != null -> feed.error
                            else -> "这批推荐已看完"
                        },
                        color = TvPalette.Muted,
                        fontSize = 16.sp,
                    )
                    if (!feed.loading) {
                        TvButton(
                            label = "重新加载",
                            onClick = { index = 0; cursor = ""; hidden = emptyList(); model.refreshHome() },
                            primary = true,
                            icon = AppIcons.Refresh,
                        )
                    }
                }
            } else {
                // Spotlight Hero Stage: Left portrait first-episode live preview + Right metadata & actions
                Row(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(26.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    PreviewStage(
                        card = card,
                        preview = preview,
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(0.72f),
                    )

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val channelName = homeChannels.firstOrNull { it.first == state.homeFeed }?.second ?: "精选"
                        val meta = buildList {
                            add(channelName)
                            if (card.episodeCount > 0) add("全 ${card.episodeCount} 集")
                            if (ordered.isNotEmpty()) add("第 ${current + 1} / ${ordered.size} 部")
                        }.joinToString(" · ")
                        Text(meta, fontSize = 14.sp, color = TvPalette.Peach, fontWeight = FontWeight.SemiBold)

                        Text(
                            text = card.title,
                            color = Color.White,
                            fontSize = 28.sp,
                            lineHeight = 34.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )

                        if (card.summary.isNotBlank()) {
                            Text(
                                text = card.summary,
                                fontSize = 14.5.sp,
                                lineHeight = 22.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                color = Color(0xFFD5CDD0),
                            )
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(top = 2.dp),
                        ) {
                            TvButton(
                                label = "观看正片",
                                onClick = { playCard(card) },
                                modifier = Modifier
                                    .testTag("tv_feed_play")
                                    .onPreviewKeyEvent { ev ->
                                        if (ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                                            focusRail(); true
                                        } else false
                                    },
                                primary = true,
                                icon = AppIcons.PlayFilled,
                            )
                            TvButton(
                                label = "剧集详情",
                                onClick = { model.openDrama(card) },
                                modifier = Modifier.testTag("tv_feed_detail"),
                                icon = AppIcons.Info,
                            )
                            if (preview.failed) {
                                TvButton("重试试看", { retry++ }, icon = AppIcons.Refresh, compact = true)
                            } else if (preview.player != null) {
                                val player = preview.player
                                TvButton(
                                    label = if (preview.muted) "开启声音" else "静音",
                                    onClick = {
                                        preview.muted = !preview.muted
                                        player?.volume = if (preview.muted) 0f else 1f
                                    },
                                    icon = if (preview.muted) AppIcons.VolumeOff else AppIcons.VolumeUp,
                                    compact = true,
                                )
                            }
                            if (state.homeFeed == HomeFeed.GUESS) {
                                TvButton(
                                    label = if (preferred == card.id) "已偏好" else "多看这类",
                                    onClick = {
                                        cursor = card.id
                                        preferred = if (preferred == card.id) "" else card.id
                                    },
                                    selected = preferred == card.id,
                                    icon = if (preferred == card.id) AppIcons.StarFilled else AppIcons.Star,
                                    compact = true,
                                )
                                TvButton(
                                    label = "不感兴趣",
                                    onClick = {
                                        if (preferred == card.id) preferred = ""
                                        cursor = (ordered.getOrNull(current + 1) ?: ordered.getOrNull(current - 1))?.id.orEmpty()
                                        hidden = (hidden + card.id).takeLast(540)
                                        index = current.coerceAtMost((ordered.size - 2).coerceAtLeast(0))
                                    },
                                    compact = true,
                                )
                            }
                        }
                    }
                }

                // Bottom Horizontal Poster Rail (Browse smoothly with Left/Right; OK plays directly!)
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (continueMode) "继续观看" else "精选选片轨",
                            color = Color.White,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (continueMode) "按确认键续播上次进度" else "左右选片自动试看 · OK 立即播放",
                            color = TvPalette.Muted,
                            fontSize = 12.5.sp,
                        )
                    }

                    if (continueMode) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().height(178.dp),
                        ) {
                            itemsIndexed(state.history.take(12), key = { _, e -> e.card.id }) { idx, entry ->
                                val progressFraction = when {
                                    entry.seriesCompleted -> 1f
                                    entry.card.episodeCount > 0 && entry.episodeIndex > 0 ->
                                        (entry.episodeIndex / entry.card.episodeCount.toFloat()).coerceIn(0.06f, 1f)
                                    else -> 0.15f
                                }
                                val sub = entry.completedCaption ?: if (entry.episodeIndex > 0) {
                                    "第 ${entry.episodeIndex} 集 · ${libraryPositionLabel(entry.positionMs)}"
                                } else {
                                    "全 ${entry.card.episodeCount} 集"
                                }
                                TvPosterCard(
                                    card = entry.card,
                                    onClick = { model.openLibrary(entry) },
                                    modifier = Modifier
                                        .width(106.dp)
                                        .onPreviewKeyEvent { ev ->
                                            if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                                                focusRail(); true
                                            } else false
                                        },
                                    badge = if (entry.episodeIndex > 0) "第 ${entry.episodeIndex} 集" else null,
                                    subtitle = sub,
                                    progress = progressFraction,
                                )
                            }
                        }
                    } else {
                        LazyRow(
                            state = railListState,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 6.dp),
                            modifier = Modifier.fillMaxWidth().height(178.dp),
                        ) {
                            itemsIndexed(ordered, key = { _, item -> item.id }) { idx, item ->
                                val isCurrent = idx == current
                                TvPosterCard(
                                    card = item,
                                    onClick = { playCard(item) },
                                    modifier = Modifier
                                        .width(106.dp)
                                        .then(if (isCurrent) Modifier.focusRequester(entryFocus) else Modifier)
                                        .onPreviewKeyEvent { ev ->
                                            if (idx == 0 && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft && focusRail != null) {
                                                focusRail(); true
                                            } else false
                                        },
                                    activeSpotlight = isCurrent,
                                    onFocused = {
                                        if (idx != current) {
                                            index = idx
                                            cursor = item.id
                                        }
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
private fun PreviewStage(card: DramaCard, preview: TvPreview, modifier: Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        modifier
            .clip(shape)
            .background(Color(0xFF0E0D10))
            .border(1.dp, Color(0x24FFFFFF), shape),
        contentAlignment = Alignment.Center,
    ) {
        if (!preview.rendered) {
            AsyncImage(
                model = card.cover,
                contentDescription = card.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        val mediaPlayer = preview.player
        if (mediaPlayer != null) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        isFocusable = false
                        isClickable = false
                    }
                },
                update = { view ->
                    view.alpha = if (preview.rendered) 1f else 0f
                    view.player = mediaPlayer
                },
                onRelease = { it.player = null },
                modifier = Modifier.fillMaxSize().testTag("tv_feed_video"),
            )
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(48.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.78f)))),
        )
        val badgeText = when {
            preview.failed -> "试看暂不可用"
            preview.rendered -> "第 1 集试看 · ${if (preview.muted) "静音" else "有声"}"
            else -> "准备试看…"
        }
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(Color(0xC0121016))
                .border(1.dp, TvPalette.Line, RoundedCornerShape(999.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(if (preview.failed) TvPalette.Dim else if (preview.rendered) Color(0xFFFF5A42) else TvPalette.Peach),
            )
            Text(badgeText, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}
