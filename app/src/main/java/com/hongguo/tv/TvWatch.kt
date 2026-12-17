package com.hongguo.tv

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.Player
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.android.*
import com.hongguo.android.danmaku.DanmakuOverlay
import com.hongguo.android.danmaku.DanmakuPrefs
import kotlinx.coroutines.delay

private val panelColor = Color(0xff211e22)
private val secondaryText = Color(0xffd6cdd0)
internal val tvSpeeds = PlaybackSpeeds
internal fun speedLabel(value: Float) = playbackSpeedLabel(value)
internal val tvQualities = PlaybackQualities
internal fun qualityLabel(value: String) = playbackQualityLabel(value)

@Composable
internal fun TvWatch(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val card = state.selectedCard ?: return
    key(card.id) {
        if (state.playerOpen) WatchPlayer(state, model, account) else WatchDetail(state, model, account)
    }
}

@Composable
private fun WatchDetail(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val card = state.selectedCard ?: return
    val detail = state.detail
    val episodes = detail?.episodes.orEmpty()
    val current = episodes.getOrNull(state.episodePosition)
    var chooser by rememberSaveable { mutableStateOf(false) }
    val primary = remember { FocusRequester() }
    val back = remember { FocusRequester() }
    LaunchedEffect(detail != null, state.detailError) {
        if (current != null || state.detailError != null) primary.requestFocus() else back.requestFocus()
    }
    Row(Modifier.fillMaxSize().background(Color(0xff171518)).padding(horizontal = 34.dp, vertical = 23.dp), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(Modifier.width(145.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
            TvButton("返回", model::closeDetail, Modifier.focusRequester(back))
            Cover(detail?.cover ?: card.cover, card.title, Modifier.fillMaxWidth().aspectRatio(.69f),
                contentScale = ContentScale.Fit)
            val count = episodes.size.takeIf { it > 0 } ?: card.episodeCount
            if (count > 0) Text("全 $count 集", color = secondaryText)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(13.dp)) {
            Text("剧集详情", color = secondaryText, fontSize = 15.sp)
            Text(detail?.title ?: card.title, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
            (detail?.summary ?: card.summary).takeIf { it.isNotBlank() }?.let { Text(it, color = secondaryText, fontSize = 15.sp, lineHeight = 23.sp, maxLines = 5, overflow = TextOverflow.Ellipsis) }
            if (state.loadingDetail) Text("正在获取剧集…", color = secondaryText)
            state.detailError?.let { Text(it, color = secondaryText); TvButton("重试", model::retryDetails, Modifier.focusRequester(primary)) }
            if (current != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TvButton("播放第 ${current.index} 集", { model.playEpisode(state.episodePosition) }, Modifier.focusRequester(primary).testTag("tv_detail_play"), selected = true)
                    TvButton("选集", { chooser = true }, Modifier.testTag("tv_detail_episodes"))
                }
            } else if (!state.loadingDetail && state.detailError == null) Text("暂时没有可播放的集数", color = secondaryText)
            val favorited = state.chaseFavorites.any { it.entry.card.id == card.id }
            TvButton(if (favorited) "已收藏" else "收藏", { model.toggleFavorite(card) }, selected = favorited)
            detail?.cast?.takeIf { it.isNotEmpty() }?.let { cast ->
                Text("演员", color = Color.White, fontWeight = FontWeight.SemiBold)
                Text(cast.joinToString("　") { if (it.role.isBlank()) it.name else "${it.name} 饰 ${it.role}" }, color = secondaryText, fontSize = 14.sp, lineHeight = 22.sp)
            }
            RelatedWorksSection(state, model, account)
        }
    }
    if (chooser) TvEpisodeChooser(state, account, { chooser = false }, model::playEpisode, model::playSeason)
}

@Composable
private fun WatchDialog(title: String, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(Modifier.fillMaxHeight().fillMaxWidth(.49f).background(panelColor).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f), fontSize = 23.sp, fontWeight = FontWeight.Bold, color = Color.White)
                    TvButton("关闭", onDismiss)
                }
                content()
            }
        }
    }
}

@Composable
internal fun TvSpeedDialog(speed: Float, onSpeed: (Float) -> Unit, onDismiss: () -> Unit) {
    val slider = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var value by remember(speed) { mutableFloatStateOf(speed) }
    WatchDialog("倍速", onDismiss) {
        val focus = LocalFocusManager.current
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${speedLabel(value)}　左右键微调 0.01×", color = Color.White, fontSize = 15.sp)
            Slider(
                value = value,
                valueRange = PlaybackSpeedRange,
                onValueChange = { next -> value = normalizedPlaybackSpeed(next) ?: value },
                onValueChangeFinished = { onSpeed(value) },
                modifier = Modifier.fillMaxWidth().testTag("tv_speed_slider")
                    .semantics { contentDescription = "播放倍速"; stateDescription = speedLabel(value) }
                    .focusRequester(slider).onFocusChanged { focused = it.isFocused }
                    .border(2.dp, if (focused) Color.White else Color.Transparent, RoundedCornerShape(6.dp))
                    .padding(horizontal = 10.dp)
                    .onPreviewKeyEvent { key ->
                        val event = key.nativeKeyEvent
                        // Slider consumes vertical keys too. Keep them available for the preset rows and Close.
                        when (event.keyCode) {
                            KeyEvent.KEYCODE_DPAD_UP -> if (event.action == KeyEvent.ACTION_DOWN) focus.moveFocus(FocusDirection.Up)
                            KeyEvent.KEYCODE_DPAD_DOWN -> if (event.action == KeyEvent.ACTION_DOWN) focus.moveFocus(FocusDirection.Down)
                            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> if (event.action == KeyEvent.ACTION_UP) onDismiss()
                            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> if (event.action == KeyEvent.ACTION_DOWN) {
                                val delta = if (event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT) -PlaybackSpeedStep else PlaybackSpeedStep
                                normalizedPlaybackSpeed(value + delta)?.let { next -> value = next; onSpeed(next) }
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
            )
            for (row in tvSpeeds.chunked(2)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { preset ->
                        TvButton(speedLabel(preset), { onSpeed(preset); onDismiss() },
                            Modifier.weight(1f),
                            selected = value == preset)
                    }
                }
            }
        }
        // A speed saved on mobile need not correspond to any preset.
        LaunchedEffect(Unit) { slider.requestFocus() }
    }
}

@Composable
internal fun TvEpisodeChooser(
    state: HongguoUiState,
    account: AccountViewModel,
    dismiss: () -> Unit,
    select: (Int) -> Unit,
    playSeason: (String, RelatedWork) -> Unit,
) {
    val detail = state.detail ?: return
    if (detail.episodes.isEmpty()) return
    val selected = state.episodePosition
    var page by rememberSaveable(detail.id) { mutableIntStateOf(selected.coerceIn(detail.episodes.indices) / 20) }
    val start = page * 20
    val end = minOf(start + 20, detail.episodes.size)
    val focus = remember { FocusRequester() }
    WatchDialog("选集", dismiss) {
        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
            TvButton("上一组", { page-- }, enabled = page > 0)
            Text("${start + 1}–$end / ${detail.episodes.size}", Modifier.weight(1f), color = secondaryText, fontSize = 13.sp)
            TvButton("下一组", { page++ }, enabled = end < detail.episodes.size)
        }
        val focusIndex = if (selected in start until end) selected else start
        // Keep Up inside the episodes and seasons before moving to the page controls.
        Column(Modifier.verticalScroll(rememberScrollState()).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SeasonSelector(detail, state, account) { work ->
                dismiss()
                playSeason(detail.id, work)
            }
            for (row in (start until end).chunked(5)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    row.forEach { index ->
                        val target = if (index == focusIndex) Modifier.focusRequester(focus) else Modifier
                        TvButton("${detail.episodes[index].index}", { dismiss(); select(index) },
                            Modifier.weight(1f).then(target).testTag("tv_episode_${index + 1}"),
                            selected = index == selected)
                    }
                    repeat(5 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        LaunchedEffect(detail.id, page) { focus.requestFocus() }
    }
}

@Composable
private fun WatchPlayer(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val detail = state.detail ?: return
    val episode = detail.episodes.getOrNull(state.episodePosition) ?: return
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model) {
        val listener = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_START) model.onPlayerForeground(true)
            if (event == Lifecycle.Event.ON_STOP) model.onPlayerForeground(false)
        }
        lifecycle.addObserver(listener)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) model.onPlayerForeground(true)
        onDispose { lifecycle.removeObserver(listener); model.onPlayerForeground(false) }
    }
    val playback = rememberVideoPlayback(
        video = state.video,
        initialPositionMs = state.resumePositionMs,
        initialPlayWhenReady = state.resumePlayWhenReady,
        model = model,
        playbackSpeed = state.playbackSpeed,
        queuedNextVideo = state.queuedNextVideo,
        autoPlayNext = state.autoPlayNext,
    )
    val loadingAllowed = rememberEpisodeLoadingAllowed(
        episodeId = episode.id,
        firstFrameRendered = state.firstFrameRendered && state.video?.episodeId == episode.id,
        playbackFailed = state.playbackError != null,
        pageSettled = true,
    )
    var chrome by rememberSaveable { mutableStateOf(true) }
    var panel by rememberSaveable { mutableStateOf("") }
    var activity by remember { mutableIntStateOf(0) }
    val picture = remember { FocusRequester() }
    val actionFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    var lastAction by remember { mutableStateOf("play") }
    fun focusedAction(name: String) = if (lastAction == name) Modifier.focusRequester(actionFocus) else Modifier
    fun openPanel(name: String) { lastAction = name; panel = name }
    fun toggle() {
        val player = playback.player ?: return
        if (playback.ended) { player.seekTo(0); player.play() }
        else if (player.playWhenReady) player.pause() else player.play()
    }
    fun seek(delta: Long) {
        val player = playback.player ?: return
        val upper = playback.durationMs.takeIf { it > 0 } ?: return
        player.seekTo((player.currentPosition + delta).coerceIn(0, upper))
    }
    LaunchedEffect(chrome, panel, state.playbackError) {
        if (panel.isEmpty()) (if (chrome) actionFocus else picture).requestFocus()
    }
    LaunchedEffect(chrome, panel, activity, playback.isPlaying) {
        if (chrome && panel.isEmpty() && playback.isPlaying) { delay(6500); chrome = false }
    }
    LaunchedEffect(state.playbackError, playback.ended) {
        if (state.playbackError != null || playback.ended) { lastAction = "play"; chrome = true }
    }
    BackHandler { if (panel.isNotEmpty()) panel = "" else if (chrome && state.playbackError == null) chrome = false else model.closePlayer() }
    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black).onPreviewKeyEvent { key ->
        val event = key.nativeKeyEvent
        if (panel.isNotEmpty()) return@onPreviewKeyEvent false
        val command = event.keyCode
        val transport = command in listOf(KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_NEXT, KeyEvent.KEYCODE_MEDIA_PREVIOUS)
        val pictureKeys = !chrome && command in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)
        if (event.action == KeyEvent.ACTION_DOWN) activity++
        if (!transport && !pictureKeys) return@onPreviewKeyEvent false
        if (event.action != KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent true
        when (command) {
            KeyEvent.KEYCODE_DPAD_LEFT -> seek(-10000)
            KeyEvent.KEYCODE_DPAD_RIGHT -> seek(10000)
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> { lastAction = "play"; chrome = true }
            KeyEvent.KEYCODE_MEDIA_NEXT -> if (event.repeatCount == 0) model.nextEpisode()
            KeyEvent.KEYCODE_MEDIA_PREVIOUS -> if (event.repeatCount == 0) model.previousEpisode()
            KeyEvent.KEYCODE_MEDIA_PAUSE -> playback.player?.pause()
            KeyEvent.KEYCODE_MEDIA_PLAY -> playback.player?.play()
            else -> if (event.repeatCount == 0) toggle()
        }; true
    }.testTag("tv_player")) {
        VideoSurface(playback, Modifier.fillMaxSize(), keepContentOnReset = true)
        if (state.danmaku.enabled && state.firstFrameRendered && playback.durationMs > 0 && playback.player != null) {
            val band = maxHeight * DanmakuPrefs.coverageFraction(state.danmaku.coverage)
            DanmakuOverlay(detail.id, episode.id, playback.durationMs, playback.player, state.danmaku,
                bandHeightPx = with(LocalDensity.current) { band.toPx() }, modifier = Modifier.fillMaxWidth().height(band))
        }
        if (!chrome) Box(Modifier.fillMaxSize().focusRequester(picture).focusable())
        if (loadingAllowed && (state.preparing || (playback.isBuffering && playback.playWhenReady))) CircularProgressIndicator(Modifier.align(Alignment.Center))
        state.playerNotice?.let { notice ->
            Text(notice, Modifier.align(Alignment.Center).background(panelColor, RoundedCornerShape(12.dp)).padding(16.dp),
                color = Color.White, fontSize = 15.sp)
        }
        if (chrome) {
            Column(Modifier.align(Alignment.TopStart).fillMaxWidth().background(Color.Black.copy(alpha = .78f)).padding(horizontal = 30.dp, vertical = 14.dp)) {
                Text(detail.title, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("第 ${episode.index} 集 / 全 ${detail.episodes.size} 集", color = secondaryText, fontSize = 14.sp)
            }
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color.Black.copy(alpha = .84f)).padding(horizontal = 30.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val status = state.playbackError ?: if (state.preparing) state.preparationStage else state.playbackStatus.replace("上滑观看", "可播放")
                Text("${libraryPositionLabel(playback.positionMs)} / ${libraryPositionLabel(playback.durationMs)}    $status", color = Color.White, fontSize = 14.sp, maxLines = 2)
                LinearProgressIndicator(progress = { if (playback.durationMs > 0) (playback.positionMs / playback.durationMs.toFloat()).coerceIn(0f, 1f) else 0f }, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val playLabel = when {
                        state.playbackError != null -> "重试"
                        playback.ended -> "重播"
                        playback.player != null && playback.playWhenReady -> "暂停"
                        else -> "播放"
                    }
                    TvButton(if (state.preparing) "取消加载" else playLabel, { when { state.preparing -> model.cancelPreparation(); state.playbackError != null || playback.player == null -> model.retryPlayback(); else -> toggle() } }, focusedAction("play").testTag("tv_player_play"))
                    TvButton("−10 秒", { seek(-10000) }, enabled = playback.durationMs > 0)
                    TvButton("+10 秒", { seek(10000) }, enabled = playback.durationMs > 0)
                    TvButton("下一集", model::nextEpisode, enabled = state.episodePosition < detail.episodes.lastIndex)
                    TvButton("选集", { openPanel("选集") }, focusedAction("选集").testTag("tv_player_episodes"))
                    TvButton(qualityLabel(state.playbackQuality), { openPanel("画质") }, focusedAction("画质"))
                    TvButton(speedLabel(state.playbackSpeed), { openPanel("倍速") }, focusedAction("倍速"))
                    val favorited = state.selectedCard?.let { card -> state.chaseFavorites.any { it.entry.card.id == card.id } } == true
                    TvButton(if (favorited) "已收藏" else "收藏", { state.selectedCard?.let(model::toggleFavorite) }, focusedAction("收藏"), selected = favorited)
                    TvButton("弹幕", { openPanel("弹幕") }, focusedAction("弹幕"))
                }
            }
        }
    }
    when (panel) {
        "选集" -> TvEpisodeChooser(state, account, { panel = "" }, model::playEpisode, model::playSeason)
        "画质" -> WatchDialog(panel, { panel = "" }) {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tvQualities.forEach { quality ->
                    TvButton(qualityLabel(quality), {
                        val player = playback.player.takeIf { state.video != null }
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
                        model.setPlaybackQuality(quality, positionMs, playWhenReady)
                        panel = ""
                    }, if (state.playbackQuality == quality) Modifier.focusRequester(panelFocus) else Modifier,
                        selected = state.playbackQuality == quality)
                }
            }
            LaunchedEffect(Unit) { panelFocus.requestFocus() }
        }
        "倍速" -> TvSpeedDialog(state.playbackSpeed, model::setPlaybackSpeed) { panel = "" }
        "弹幕" -> WatchDialog("弹幕设置", { panel = "" }) { DanmakuSettingsPanel(state.danmaku, model::setDanmaku) }
    }
}
