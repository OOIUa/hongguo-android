package com.hongguo.android

import android.os.SystemClock
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** All playback callbacks and the single checkpoint job run on the main thread. */
internal class WatchTimeTracker(
    private val addMillis: (Long, LocalDate) -> Unit,
    private val flush: () -> Unit,
    private val clearStats: () -> Unit,
    private val elapsedMillis: () -> Long,
    private val localNow: () -> ZonedDateTime,
    private val scope: CoroutineScope,
) {
    constructor(store: WatchStatsStore) : this(
        store::addMillis, store::flush, store::clear, SystemClock::elapsedRealtime,
        { ZonedDateTime.now() }, CoroutineScope(Dispatchers.Main.immediate),
    )

    private var current: Session? = null
    private var startedAt: Long? = null
    private var checkpointJob: Job? = null

    // A preview and the full screen can own the same ExoPlayer in succession. A fresh
    // session makes a late callback or disposal from the previous owner harmless.
    fun openSession(): Session {
        current?.close()
        return Session().also { current = it }
    }

    fun clear() {
        if (startedAt != null) startedAt = elapsedMillis()
        clearStats()
    }

    inner class Session {
        private var needsFlush = false

        fun update(playing: Boolean, hasMedia: Boolean, visible: Boolean, seeking: Boolean) {
            if (current !== this) return
            val watching = playing && hasMedia && visible && !seeking
            if (watching && startedAt == null) {
                startedAt = elapsedMillis()
                checkpointJob = scope.launch {
                    while (true) {
                        delay(5_000L)
                        checkpoint()
                    }
                }
            } else if (!watching && startedAt != null) {
                checkpointJob?.cancel()
                checkpointJob = null
                checkpoint()
                startedAt = null
            }
            // Pausing and scrubbing may happen repeatedly. The store batches those
            // writes, but leaving the page should persist even the final short interval.
            if (!visible && needsFlush) {
                needsFlush = false
                flush()
            }
        }

        fun close() {
            if (current !== this) return
            update(playing = false, hasMedia = false, visible = false, seeking = false)
            current = null
        }

        private fun checkpoint() {
            if (current !== this) return
            val start = startedAt ?: return
            val now = elapsedMillis()
            startedAt = now
            val duration = now - start
            if (duration <= 0L) return
            needsFlush = true

            // Wall time only assigns the monotonic duration to local calendar days.
            // Use actual local midnights, including on daylight-saving transitions.
            val local = localNow()
            val end = local.toInstant().toEpochMilli()
            var cursor = end - duration
            while (cursor < end) {
                val day = Instant.ofEpochMilli(cursor).atZone(local.zone).toLocalDate()
                val midnight = day.plusDays(1).atStartOfDay(local.zone).toInstant().toEpochMilli()
                val next = minOf(midnight, end)
                addMillis(next - cursor, day)
                cursor = next
            }
        }
    }
}

/** Bound only to an active playback owner, never to preloads or surface views. */
internal class WatchTimeBinding(
    tracker: WatchTimeTracker,
    private val player: Player,
    private val lifecycle: Lifecycle,
    private val visibleAt: Lifecycle.State = Lifecycle.State.STARTED,
    seeking: Boolean = false,
) : Player.Listener, LifecycleEventObserver {
    private val session = tracker.openSession()
    private var closed = false
    var seeking = seeking
        set(value) {
            if (field == value) return
            field = value
            sync()
        }

    init {
        player.addListener(this)
        lifecycle.addObserver(this)
        sync() // The transferred player may already be playing.
    }

    private fun sync() {
        if (closed) return
        session.update(
            playing = player.isPlaying,
            hasMedia = player.currentMediaItem != null,
            visible = lifecycle.currentState.isAtLeast(visibleAt),
            seeking = seeking,
        )
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) = sync()
    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) = sync()

    override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
        if (event == Lifecycle.Event.ON_DESTROY) close() else sync()
    }

    fun close() {
        if (closed) return
        closed = true
        session.close()
        lifecycle.removeObserver(this)
        player.removeListener(this)
    }
}
