// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.Configuration
import android.media.AudioManager
import android.view.SurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay

@Composable
internal fun SystemEpisodePlayer(
    video: PreparedVideo,
    episodeIndex: Int,
    start: SystemPlayerHandoff,
    state: HongguoUiState,
    model: HongguoViewModel,
    onReturn: (SystemPlayerHandoff) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val player = remember(video.requestId, lifecycle) {
        SystemEpisodePlayback(context, video, start, model, scope, onReturn)
    }
    DisposableEffect(player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> player.setVisible(true)
                Lifecycle.Event.ON_STOP -> player.setVisible(false)
                else -> Unit
            }
        }
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) player.pause()
            }
        }
        val unregister = model.immersivePlayback.registerPlayerClose { player.close(); null }
        ContextCompat.registerReceiver(context, receiver, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycle.addObserver(observer)
        onDispose {
            unregister()
            context.unregisterReceiver(receiver)
            lifecycle.removeObserver(observer)
            player.close()
        }
    }
    LaunchedEffect(player, state.playbackMuted, state.effectivePlaybackSpeed, state.playbackOptions.alongsideApps) {
        player.configure(state.effectivePlaybackSpeed, state.playbackMuted, state.playbackOptions.alongsideApps)
    }
    val sleepToken = remember(player) { state.sleepTimerPauseToken }
    LaunchedEffect(player, state.sleepTimerPauseToken) {
        if (sleepToken != state.sleepTimerPauseToken) player.pause()
    }
    LaunchedEffect(player, player.prepared) {
        while (player.prepared) {
            delay(400)
            player.sample()
        }
    }
    val pip = rememberPlayerPictureInPicture(
        autoEnterEnabled = state.autoPictureInPicture,
        playing = player.playing,
        videoWidth = player.width,
        videoHeight = player.height,
        onTogglePlay = player::toggle,
    )
    BackHandler { player.exit() }
    var controls by remember { mutableStateOf(true) }
    var showSpeeds by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(controls, showSpeeds, player.playing, preview) {
        if (controls && !showSpeeds && player.playing && preview == null) {
            delay(4_000)
            controls = false
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black).testTag("system_player"), contentAlignment = Alignment.Center) {
        val frame = if (player.width > 0 && player.height > 0) {
            Modifier.aspectRatio(player.width.toFloat() / player.height)
        } else Modifier.fillMaxSize()
        AndroidView(
            factory = { viewContext -> SurfaceView(viewContext).apply { holder.addCallback(player) } },
            modifier = frame,
        )
        if (!player.prepared || player.seeking) {
            CircularProgressIndicator(Modifier.size(28.dp).testTag("system_player_loading"), color = Color.White)
        }
        if (!pip.active) {
            Box(Modifier.fillMaxSize().clickable { controls = !controls }.windowInsetsPadding(WindowInsets.safeDrawing)) {
                val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
                val pinned = landscape && state.landscapeStatusAlwaysVisible
                if (controls || !player.wantsPlay) {
                    Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color.Black.copy(alpha = .55f)),
                        verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = player::exit, modifier = Modifier.testTag("system_player_back")) {
                            Icon(AppIcons.ChevronLeft, "返回默认播放器", tint = Color.White)
                        }
                        Text("系统播放器 · 第 ${episodeIndex} 集", Modifier.weight(1f), color = Color.White, fontSize = 14.sp, maxLines = 1)
                        if (state.defaultMuted) PlaybackSoundButton(state.playbackMuted, model::setSessionSoundEnabled, "system_player_sound")
                        if (pip.supported) IconButton(onClick = { pip.enter() }, enabled = player.prepared) {
                            Icon(AppIcons.PictureInPicture, "小窗播放", tint = Color.White)
                        }
                        if (pinned) PlayerSystemStatusIndicator(Modifier.padding(end = 12.dp))
                    }
                    Row(Modifier.fillMaxWidth().align(Alignment.BottomCenter).background(Color.Black.copy(alpha = .55f))
                        .padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = player::toggle, modifier = Modifier.testTag("system_player_toggle")) {
                            Icon(if (player.wantsPlay) AppIcons.Pause else AppIcons.PlayFilled,
                                if (player.wantsPlay) "暂停" else "播放", tint = Color.White)
                        }
                        val progress = preview ?: (player.positionMs.toFloat() / player.durationMs.coerceAtLeast(1))
                        Text(playerTime((progress * player.durationMs).toLong()), color = Color.White, fontSize = 12.sp)
                        PlayerSeekBar(progress, 0f, onValueChange = { preview = it }, onValueChangeFinished = {
                            preview?.let { player.seek((it * player.durationMs).toLong()) }
                            preview = null
                        }, enabled = player.prepared && !player.seeking && player.durationMs > 0,
                            modifier = Modifier.weight(1f).testTag("system_player_progress"))
                        Text(playerTime(player.durationMs), color = Color.White, fontSize = 12.sp)
                        Box {
                            PlaybackSpeedButton(playbackSpeedLabel(state.effectivePlaybackSpeed), showSpeeds) { showSpeeds = true }
                            DropdownMenu(expanded = showSpeeds, onDismissRequest = { showSpeeds = false }) {
                                PlaybackSpeeds.forEach { speed ->
                                    DropdownMenuItem(text = { Text(playbackSpeedLabel(speed)) }, onClick = {
                                        showSpeeds = false
                                        model.setPlaybackSpeed(speed)
                                    })
                                }
                            }
                        }
                    }
                } else if (pinned) {
                    PlayerSystemStatusIndicator(Modifier.align(Alignment.TopEnd).padding(top = 12.dp, end = 12.dp))
                }
            }
        }
    }
}
