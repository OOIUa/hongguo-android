// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaDataSource
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import android.os.CancellationSignal
import android.os.SystemClock
import android.view.SurfaceHolder
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.hongguo.api.service.ProgressiveMedia
import com.hongguo.api.service.Stream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

internal data class SystemPlayerHandoff(val positionMs: Long, val play: Boolean, val system: Boolean = true)

/** Own one interruptible reader. Closing it must never cancel another player or a preload. */
internal class SystemMediaInput(private val session: ProgressiveMedia.Session) : MediaDataSource() {
    private val closed = AtomicBoolean(false)
    private val reader: ProgressiveMedia.Reader

    init {
        if (!session.retain()) throw IOException("播放会话已关闭")
        try {
            reader = session.newReader()
        } catch (error: IOException) {
            releaseSessionAsync(session)
            throw error
        }
    }

    override fun getSize() = session.length()
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int) =
        reader.read(position, buffer, offset, size)

    override fun close() {
        if (closed.compareAndSet(false, true)) {
            reader.close()
            releaseSessionAsync(session)
        }
    }
}

/** Only process-local readers or an already opened descriptor go to the platform player. */
private fun MediaPlayer.bindSource(context: Context, path: String, input: SystemMediaInput?, signal: CancellationSignal) {
    when {
        input != null -> setDataSource(input)
        path.startsWith("content://") -> {
            val fd = context.contentResolver.openAssetFileDescriptor(path.toUri(), "r", signal)
                ?: throw IOException("无法读取本集")
            fd.use { setDataSource(it) }
        }
        File(path).isAbsolute -> {
            Stream.pin(path)
            try {
                FileInputStream(path).use { setDataSource(it.fd) }
            } finally {
                // MediaPlayer duplicates this descriptor. No path access is needed after setDataSource.
                Stream.unpin(path)
            }
        }
        else -> throw IOException("本集没有可读的本地媒体源")
    }
}

@Suppress("DEPRECATION") // Audio focus and seek APIs shared by Android 7 and later.
internal class SystemEpisodePlayback(
    private val context: Context,
    private val video: PreparedVideo,
    start: SystemPlayerHandoff,
    private val model: HongguoViewModel,
    private val scope: CoroutineScope,
    private val onReturn: (SystemPlayerHandoff) -> Unit,
) : SurfaceHolder.Callback {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focusListener = AudioManager.OnAudioFocusChangeListener { if (it < 0) pause() }
    private var focused = false
    private var alongsideApps = false
    private var muted = true
    private var speed = 1f
    private var surface: SurfaceHolder? = null
    private var player: MediaPlayer? = null
    private var input: SystemMediaInput? = null
    private var descriptorRequest: CancellationSignal? = null
    private var opening: Job? = null
    private var timeout: Job? = null
    private var watch: WatchTimeTracker.Session? = null
    private var started = false
    private var closed = false
    private var buffering = false
    private var running = false
    private var lastSave = 0L

    var prepared by mutableStateOf(false)
        private set
    var seeking by mutableStateOf(false)
        private set
    var wantsPlay by mutableStateOf(start.play)
        private set
    var playing by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(start.positionMs)
        private set
    var durationMs by mutableLongStateOf(0)
        private set
    var width by mutableIntStateOf(0)
        private set
    var height by mutableIntStateOf(0)
        private set

    override fun surfaceCreated(holder: SurfaceHolder) {
        surface = holder
        openIfReady()
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) = Unit

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        if (surface === holder) {
            surface = null
            release()
        }
    }

    fun setVisible(visible: Boolean) {
        started = visible
        if (visible) openIfReady() else release()
    }

    fun configure(newSpeed: Float, newMuted: Boolean, alongside: Boolean) {
        if (speed == newSpeed && muted == newMuted && alongsideApps == alongside) return
        speed = newSpeed
        muted = newMuted
        alongsideApps = alongside
        if (alongside) abandonFocus()
        applyIntent()
    }

    private fun openIfReady() {
        val holder = surface ?: return
        if (!started || closed || player != null || opening != null) return
        watch = model.watchTimeTracker.openSession()
        armTimeout()
        opening = scope.launch {
            var candidate: MediaPlayer? = null
            try {
                val source = video.session?.let(::SystemMediaInput)
                input = source
                val mp = MediaPlayer()
                candidate = mp
                // The platform may probe a remote range synchronously even before prepareAsync.
                val signal = CancellationSignal()
                descriptorRequest = signal
                withContext(Dispatchers.IO) { mp.bindSource(context, video.path, source, signal) }
                descriptorRequest = null
                player = mp
                candidate = null
                mp.setDisplay(holder)
                mp.setScreenOnWhilePlaying(true)
                mp.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE).build())
                mp.setOnVideoSizeChangedListener { owner, w, h -> if (player === owner) { width = w; height = h } }
                mp.setOnErrorListener { owner, _, _ ->
                    if (player === owner) fail()
                    true
                }
                mp.setOnInfoListener { owner, what, _ ->
                    if (player === owner) when (what) {
                        MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> model.onFirstFrame(video.episodeId, video.requestId)
                        MediaPlayer.MEDIA_INFO_BUFFERING_START -> { buffering = true; sample() }
                        MediaPlayer.MEDIA_INFO_BUFFERING_END -> { buffering = false; sample() }
                    }
                    false
                }
                mp.setOnCompletionListener { owner ->
                    if (player === owner) {
                        closed = true
                        release(capturePosition = false)
                        onReturn(SystemPlayerHandoff(0, play = false, system = false))
                        model.onPlaybackEnded(video.episodeId, video.requestId, durationMs)
                    }
                }
                mp.setOnSeekCompleteListener { owner ->
                    if (player === owner) {
                        timeout?.cancel()
                        seeking = false
                        applyIntent()
                    }
                }
                mp.setOnPreparedListener { owner ->
                    if (player === owner) guarded {
                        timeout?.cancel()
                        prepared = true
                        durationMs = owner.duration.toLong().coerceAtLeast(0)
                        if (positionMs > 0 && durationMs > 0) seek(positionMs) else applyIntent()
                    }
                }
                mp.prepareAsync()
            } catch (_: Exception) {
                if (isActive) fail()
            } finally {
                candidate?.release()
            }
        }
    }

    private fun armTimeout() {
        timeout?.cancel()
        timeout = scope.launch {
            delay(30_000)
            fail()
        }
    }

    fun seek(position: Long) {
        val mp = player ?: return
        if (!prepared || durationMs <= 0 || seeking) return
        positionMs = position.coerceIn(0, durationMs - 1)
        seeking = true
        armTimeout()
        guarded {
            if (Build.VERSION.SDK_INT >= 26) mp.seekTo(positionMs, MediaPlayer.SEEK_CLOSEST)
            else mp.seekTo(positionMs.toInt())
        }
    }

    fun toggle() {
        wantsPlay = !wantsPlay
        applyIntent()
    }

    fun pause() {
        if (wantsPlay) toggle()
    }

    // Shared playback opts out of focus changes. Calls still take priority.
    private fun inCall() = when (audio.mode) {
        AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION, AudioManager.MODE_RINGTONE -> true
        else -> false
    }

    private fun applyIntent() {
        val mp = player ?: return
        if (!prepared) return
        guarded {
            val volume = if (muted) 0f else 1f
            mp.setVolume(volume, volume)
            if (wantsPlay && inCall()) wantsPlay = false
            if (wantsPlay && !seeking) {
                if (!alongsideApps && !focused) {
                    focused = audio.requestAudioFocus(focusListener, AudioManager.STREAM_MUSIC,
                        AudioManager.AUDIOFOCUS_GAIN) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
                    if (!focused) wantsPlay = false
                }
                if (wantsPlay) {
                    // Positive playback params can start a paused MediaPlayer on their own.
                    mp.playbackParams = PlaybackParams().setPitch(1f).setSpeed(speed)
                    if (!running) mp.start()
                    running = true
                }
            }
            if (!wantsPlay) {
                if (running) mp.pause()
                running = false
                abandonFocus()
            }
            sample()
            if (!wantsPlay) save(force = true)
        }
    }

    fun sample() {
        val mp = player ?: return
        if (!prepared) return
        guarded {
            if (wantsPlay && alongsideApps && inCall()) {
                pause()
                return
            }
            if (!seeking) positionMs = mp.currentPosition.toLong().coerceAtLeast(0)
            playing = running && mp.isPlaying && !buffering && !seeking
            model.reportPlayerPlaying(playing)
            watch?.update(playing, hasMedia = true, visible = started, seeking = seeking)
            if (playing) {
                model.onPlaybackBuffered(video.episodeId, video.requestId, 0, durationMs - positionMs)
                if (SystemClock.elapsedRealtime() - lastSave >= 2_000) save(force = false)
            }
        }
    }

    private fun save(force: Boolean) {
        lastSave = SystemClock.elapsedRealtime()
        model.savePosition(video.episodeId, positionMs, video.requestId, durationMs, force = force, periodic = !force)
    }

    fun exit() {
        if (closed) return
        close()
        onReturn(SystemPlayerHandoff(positionMs, wantsPlay, system = false))
    }

    private fun fail() {
        if (closed) return
        closed = true
        // Once the platform enters Error, its reported position may already be zero.
        release(capturePosition = false)
        onReturn(SystemPlayerHandoff(positionMs, wantsPlay, system = false))
        model.showPlayerNotice("系统播放器无法播放本集，已返回默认播放器")
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (_: RuntimeException) {
            fail()
        }
    }

    private fun abandonFocus() {
        if (focused) audio.abandonAudioFocus(focusListener)
        focused = false
    }

    private fun release(capturePosition: Boolean = true) {
        if (opening == null && player == null) return
        val mp = player
        player = null
        timeout?.cancel()
        opening?.cancel()
        opening = null
        descriptorRequest?.cancel()
        descriptorRequest = null
        input?.close() // Unblock any platform read before release waits for it.
        input = null
        if (capturePosition && prepared && mp != null) {
            if (!seeking) runCatching { mp.currentPosition }.getOrNull()?.takeIf { it >= 0 }?.let { positionMs = it.toLong() }
            save(force = true)
        }
        mp?.release()
        abandonFocus()
        prepared = false
        running = false
        playing = false
        seeking = false
        buffering = false
        watch?.close()
        watch = null
        model.reportPlayerPlaying(false)
    }

    fun close() {
        closed = true
        release()
    }
}
