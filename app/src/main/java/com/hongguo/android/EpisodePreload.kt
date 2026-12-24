package com.hongguo.android

import android.os.SystemClock
import com.hongguo.api.service.ProgressiveMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch

/** One next-episode source. The player can take ownership as soon as resolution finishes. */
internal class EpisodePreload(val episodeId: String, private val release: (PreparedVideo) -> Unit) {
    private val source = Channel<PreparedVideo>(1, onUndeliveredElement = release)
    private var job: Job? = null
    @Volatile private var warmAllowed = true
    @Volatile private var reader: ProgressiveMedia.Reader? = null

    fun start(
        scope: CoroutineScope,
        prepare: suspend () -> PreparedVideo,
        warm: suspend (PreparedVideo, (ProgressiveMedia.Reader?) -> Unit) -> Unit,
    ) = start(scope, prepare, onReady = { false }, warm = warm)

    fun start(
        scope: CoroutineScope,
        prepare: suspend () -> PreparedVideo,
        onReady: (PreparedVideo) -> Boolean,
        onUnavailable: () -> Unit = {},
        warmAfterHandoff: Boolean = false,
        warm: suspend (PreparedVideo, (ProgressiveMedia.Reader?) -> Unit) -> Unit,
    ) {
        job = scope.launch {
            try {
                val prepared = prepare()
                // Media3 may defer reading the second item until the current one is fully
                // buffered. The queue owns the source immediately, the warm reader does not.
                val handedOff = onReady(prepared)
                if (handedOff && !warmAfterHandoff) return@launch
                if (!handedOff && source.trySend(prepared).isFailure) {
                    release(prepared)
                    return@launch
                }
                if (warmAllowed) warm(prepared) { activeReader ->
                    reader = activeReader
                    if (!warmAllowed) activeReader?.close()
                }
            } catch (failure: Exception) {
                // Release buffered media before the slot owner allows the same target to be requested again.
                source.cancel()
                onUnavailable()
                if (failure is CancellationException) throw failure
            } finally {
                source.close()
            }
        }
    }

    fun takeReady(): PreparedVideo? = source.tryReceive().getOrNull()?.also { discard() }

    suspend fun awaitVideo(): PreparedVideo? {
        warmAllowed = false
        try {
            return source.receiveCatching().getOrNull()
        } finally {
            discard()
        }
    }

    fun discard() {
        warmAllowed = false
        reader?.close()
        job?.cancel()
        source.cancel()
    }
}

/** Own just the last adjacent stream. Swiping back reuses its index and cached blocks, never a decoder. */
internal class AdjacentEpisode(
    private val release: (PreparedVideo) -> Unit,
    private val elapsedMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val reusable: (PreparedVideo) -> Boolean = { video ->
        val session = video.session
        session != null && session.hasCachedBlocks() &&
            session.retainedIndexBytes() <= minOf(8L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 16)
    },
) {
    private var previous: PreparedVideo? = null
    private var parkedAt = 0L

    fun replace(video: PreparedVideo?) {
        previous?.let(release)
        previous = video?.takeIf(reusable)
        if (previous != null) parkedAt = elapsedMs() else video?.let(release)
    }

    fun take(episodeId: String): PreparedVideo? {
        val video = previous?.takeIf { it.episodeId == episodeId } ?: return null
        previous = null
        if (elapsedMs() - parkedAt in 0L..120_000L && reusable(video)) return video
        release(video)
        return null
    }
}
