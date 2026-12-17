// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.android.cast.CastSource
import com.hongguo.android.cast.CastTransport
import com.hongguo.android.cast.DlnaDevice
import com.hongguo.android.cast.DlnaStatus
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class CastUiState(
    val picker: Boolean = false,
    val scanning: Boolean = false,
    val devices: List<DlnaDevice> = emptyList(),
    val device: DlnaDevice? = null,
    val connecting: Boolean = false,
    val playing: Boolean = false,
    val ended: Boolean = false,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val message: String? = null,
)

/** Owned by the player ViewModel. All state transitions and callbacks run on the main dispatcher. */
internal class CastController(
    private val scope: CoroutineScope,
    private val transport: CastTransport,
    private val open: (PreparedVideo, DlnaDevice) -> CastSource,
    private val onProgress: (PreparedVideo, CastUiState) -> Unit,
    private val onEnded: (PreparedVideo, Long) -> Unit,
    private val onReturn: (PreparedVideo?, CastUiState, Boolean, String?) -> Unit,
    private val pollMs: Long = 1_250L,
) {
    private val mutableState = MutableStateFlow(CastUiState())
    val state = mutableState.asStateFlow()
    val active get() = state.value.device != null
    private var scan: Job? = null
    private var current: EpisodeCast? = null
    // A slow Stop from the previous episode must never overtake the next SetAVTransportURI.
    private val commands = Mutex()

    private class EpisodeCast(val device: DlnaDevice, val video: PreparedVideo, val title: String) {
        var job: Job? = null
        var server: CastSource? = null
        var loaded = false
        var started = false
    }

    fun search() {
        if (active) return
        scan?.cancel()
        mutableState.value = CastUiState(picker = true, scanning = true)
        scan = scope.launch {
            val search = currentCoroutineContext()
            val message = try {
                transport.discover { device ->
                    if (search.isActive) mutableState.update {
                        it.copy(devices = (it.devices + device).distinctBy(DlnaDevice::id))
                    }
                }
                null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: IOException) {
                e.message ?: "搜索电视失败，请检查局域网连接"
            } catch (_: Exception) {
                "无法搜索电视，请检查网络连接及本地网络权限"
            }
            search.ensureActive()
            mutableState.update { it.copy(scanning = false, message = message) }
        }
    }

    fun dismissPicker() {
        scan?.cancel()
        if (!active) mutableState.value = CastUiState()
    }

    fun connect(device: DlnaDevice, video: PreparedVideo, title: String, positionMs: Long, durationMs: Long) {
        if (device !in state.value.devices || !state.value.picker) return
        scan?.cancel()
        mutableState.value = CastUiState(device = device, connecting = true)
        load(video, title, positionMs, durationMs)
    }

    fun preparingNext() {
        val device = state.value.device ?: return
        retire()
        mutableState.value = CastUiState(device = device, connecting = true)
    }

    fun load(video: PreparedVideo, title: String, positionMs: Long, durationMs: Long = 0) {
        val device = state.value.device ?: return
        retire()
        val session = EpisodeCast(device, video, title)
        current = session
        val start = positionMs.coerceAtLeast(0)
        mutableState.value = CastUiState(device = device, connecting = true, positionMs = start,
            durationMs = durationMs.coerceAtLeast(0))
        session.job = scope.launch {
            var opened: CastSource? = null
            try {
                // Keep ownership across cancellation at the IO -> main dispatcher boundary.
                withContext(Dispatchers.IO) { opened = open(video, device) }
                val server = checkNotNull(opened)
                session.server = server
                commands.withLock {
                    transport.load(device, server.url, title, server.mimeType)
                    session.loaded = true
                    currentCoroutineContext().ensureActive()
                    transport.play(device)
                }
                poll(session, start)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (current === session) disconnect(resume = false, message = "投屏失败，请确认电视支持 DLNA 并与手机在同一局域网")
            } finally {
                if (session.server == null) opened?.close()
            }
        }
    }

    private suspend fun poll(session: EpisodeCast, start: Long) {
        var failures = 0
        var waiting = 0
        while (current === session) {
            try {
                commands.withLock {
                    val sample = transport.status(session.device)
                    currentCoroutineContext().ensureActive()
                    if (current !== session) return
                    if (!sample.uri.isNullOrBlank() && sample.uri != session.server?.url) {
                        // Another sender has taken over the TV. Never stop their playback.
                        session.loaded = false
                        disconnect(resume = false, message = "电视已切换到其他内容")
                        return
                    }
                    if (sample.state == "PLAYING" || sample.state == "PAUSED_PLAYBACK") {
                        val first = !session.started
                        session.started = true
                        waiting = 0
                        val seek = first && start >= 1_000L
                        val sought = seek && tryCommand { transport.seek(session.device, start) }
                        currentCoroutineContext().ensureActive()
                        val duration = sample.durationMs?.takeIf { it > 0 } ?: state.value.durationMs
                        val position = if (sought) start else sample.positionMs ?: state.value.positionMs
                        val previous = state.value
                        val status = previous.copy(
                            connecting = false, playing = sample.state == "PLAYING",
                            positionMs = position.coerceIn(0L, duration.takeIf { it > 0 } ?: Long.MAX_VALUE),
                            durationMs = duration,
                            message = if (seek && !sought) "电视不支持跳转，已从头播放" else null,
                        )
                        mutableState.value = status
                        if (status.playing || status != previous) onProgress(session.video, status)
                    } else if (session.started && sample.state in setOf("STOPPED", "NO_MEDIA_PRESENT")) {
                        stopped(session, sample)
                        return
                    } else if (++waiting >= 12) {
                        disconnect(resume = false, message = "电视未开始播放，请检查电视和视频格式")
                        return
                    }
                }
                failures = 0
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: IOException) {
                if (++failures >= 3) {
                    if (current === session) disconnect(resume = false, message = "与电视的连接已中断，已保留播放进度")
                    return
                }
            }
            delay(pollMs)
        }
    }

    private fun stopped(session: EpisodeCast, sample: DlnaStatus) {
        session.loaded = false
        val last = state.value
        val duration = sample.durationMs?.takeIf { it > 0 } ?: last.durationMs
        // Many renderers reset RelTime to zero at EOF. A stop in the middle must not advance.
        val position = maxOf(last.positionMs, sample.positionMs ?: 0L)
        if (duration <= 0 || position < duration - minOf(3_000L, duration / 4) || !last.playing) {
            disconnect(resume = false, message = "电视已停止播放")
            return
        }
        session.server?.close()
        mutableState.value = last.copy(playing = false, ended = true, positionMs = duration, durationMs = duration)
        onEnded(session.video, duration)
    }

    fun toggle() {
        val session = current ?: return
        if (state.value.ended) {
            load(session.video, session.title, 0, state.value.durationMs)
        } else {
            control("电视未响应播放控制") {
                val playing = !state.value.playing
                if (playing) transport.play(it) else transport.pause(it)
                mutableState.update { s -> s.copy(playing = playing) }
            }
        }
    }

    fun pauseForTimer() {
        if (state.value.connecting) {
            // A pending source or first seek must not start a fresh episode after the deadline.
            disconnect(resume = false)
        } else if (state.value.playing) control("电视未响应定时暂停", stopOnFailure = true) {
            transport.pause(it)
            mutableState.update { s -> s.copy(playing = false) }
        }
    }

    fun seek(positionMs: Long) {
        val duration = state.value.durationMs.takeIf { it > 0 } ?: return
        val target = positionMs.coerceIn(0, duration)
        control("电视不支持跳转或暂时无法定位") {
            transport.seek(it, target)
            mutableState.update { s -> s.copy(positionMs = target) }
        }
    }

    private fun control(failure: String, stopOnFailure: Boolean = false, action: suspend (DlnaDevice) -> Unit) {
        val session = current ?: return
        if (!session.started || state.value.connecting || state.value.ended) return
        scope.launch(session.job ?: return) {
            commands.withLock {
                if (current !== session || state.value.ended) return@launch
                if (tryCommand { action(session.device) }) {
                    if (current === session) onProgress(session.video, state.value)
                } else if (current === session) {
                    if (stopOnFailure) disconnect(resume = false, message = failure)
                    else mutableState.update { it.copy(message = failure) }
                }
            }
        }
    }

    private suspend fun tryCommand(action: suspend () -> Unit): Boolean = try {
        action()
        true
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        false
    }

    fun disconnect(resume: Boolean? = null, message: String? = null) {
        val previous = state.value
        val video = current?.video
        retire()
        dismissPicker()
        if (previous.device == null) return
        onReturn(video, previous, resume ?: (previous.playing || previous.connecting), message)
        mutableState.value = CastUiState()
    }

    private fun retire() {
        val session = current ?: return
        current = null
        session.job?.cancel()
        session.server?.close()
        // Queue cleanup immediately even when the ViewModel's parent job has already been cancelled.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            withContext(NonCancellable) {
                commands.withLock {
                    if (session.loaded) withTimeoutOrNull(3_000L) {
                        tryCommand {
                            val uri = transport.status(session.device).uri
                            if (uri.isNullOrBlank() || uri == session.server?.url) transport.stop(session.device)
                        }
                    }
                }
            }
        }
    }
}
