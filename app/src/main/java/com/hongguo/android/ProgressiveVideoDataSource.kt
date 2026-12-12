package com.hongguo.android

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.ContentDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSourceException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.FileDataSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorInput
import androidx.media3.extractor.DiscardingTrackOutput
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.PositionHolder
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.mp4.Mp4Extractor
import com.hongguo.api.service.ProgressiveMedia
import java.io.EOFException
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException

/** Use the player's MP4 sync-sample lookup without fetching media or starting a second decoder. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun previewWarmOffset(session: ProgressiveMedia.Session, positionMs: Long): Long {
    if (positionMs <= 0L) return 0L
    val index = session.openMovieIndex()
    val input = DefaultExtractorInput(index::read, 0, index.available().toLong())
    val extractor = Mp4Extractor()
    var offset: Long? = null
    val tracks = DiscardingTrackOutput()
    extractor.init(object : ExtractorOutput {
        override fun track(id: Int, type: Int) = tracks
        override fun endTracks() = Unit
        override fun seekMap(seekMap: SeekMap) {
            val timeUs = positionMs.coerceAtMost(Long.MAX_VALUE / 1000) * 1000
            offset = seekMap.getSeekPoints(timeUs).first.position
        }
    })
    try {
        val seek = PositionHolder()
        while (offset == null && !Thread.currentThread().isInterrupted) {
            if (extractor.read(input, seek) != Extractor.RESULT_CONTINUE) break
        }
    } catch (_: IOException) {
        // Some extractors try to read the first sample after emitting the index. Input ends at the moov.
    } catch (_: RuntimeException) {
        // Optional warm-up: an unsupported index can still be opened by normal playback.
    } finally {
        extractor.release()
    }
    return offset?.takeIf { it in 0 until session.length() } ?: 0L
}

/** Reads the decrypted virtual MP4; the owning ViewModel retains the shared download session. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ProgressiveVideoDataSource private constructor(
    private val session: ProgressiveMedia.Session,
    private val ownerCancelled: () -> Boolean,
    private val onFailure: () -> Unit,
) : BaseDataSource(false) {
    constructor(session: ProgressiveMedia.Session) : this(session, { false }, {})

    class Factory(private val session: ProgressiveMedia.Session) : DataSource.Factory {
        private val guard = Any()
        private val sources = mutableSetOf<ProgressiveVideoDataSource>()
        @Volatile private var cancelled = false
        @Volatile var failed: Boolean = false
            private set

        override fun createDataSource(): ProgressiveVideoDataSource = synchronized(guard) {
            ProgressiveVideoDataSource(session, { cancelled }, { if (!cancelled) failed = true })
                .also { if (!cancelled) sources.add(it) }
        }

        /** Terminal for this player's factory; another factory over the same session remains usable. */
        fun cancelActiveReads() {
            val opened = synchronized(guard) {
                cancelled = true
                sources.toList().also { sources.clear() }
            }
            opened.forEach { source -> runCatching { source.close() } }
        }
    }

    private class OpenRead(
        val reader: ProgressiveMedia.Reader,
        val uri: Uri,
        var position: Long,
        var remaining: Long,
    )

    private val stateLock = Any()
    private var active: OpenRead? = null

    override fun open(dataSpec: DataSpec): Long = synchronized(stateLock) {
        if (ownerCancelled()) throw InterruptedIOException("MEDIA_READ_CANCELLED")
        check(active == null) { "MEDIA_SOURCE_ALREADY_OPEN" }
        transferInitializing(dataSpec)
        val total = session.length()
        if (dataSpec.position > total) {
            onFailure()
            throw DataSourceException(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
        }
        val available = total - dataSpec.position
        val remaining = if (dataSpec.length == C.LENGTH_UNSET.toLong()) available else minOf(available, dataSpec.length)
        val reader = try { session.newReader() } catch (error: IOException) {
            if (error !is InterruptedIOException) onFailure()
            throw error
        }
        active = OpenRead(reader, dataSpec.uri, dataSpec.position, remaining)
        transferStarted(dataSpec)
        // Media3 requires a bounded request's original length, even when the resource ends earlier.
        if (dataSpec.length == C.LENGTH_UNSET.toLong()) remaining else dataSpec.length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        require(offset >= 0 && length >= 0 && offset <= buffer.size - length)
        if (length == 0) return 0
        val opened = synchronized(stateLock) {
            val value = active ?: throw IOException("MEDIA_SOURCE_CLOSED")
            if (value.remaining == 0L) return C.RESULT_END_OF_INPUT
            value
        }
        val wanted = minOf(length.toLong(), opened.remaining).toInt()
        // Never hold stateLock while waiting for a missing range: close must cancel this reader.
        val count = try {
            opened.reader.read(opened.position, buffer, offset, wanted)
        } catch (error: IOException) {
            if (error !is InterruptedIOException && !ownerCancelled()) onFailure()
            throw error
        }
        return synchronized(stateLock) {
            if (active !== opened) throw InterruptedIOException("MEDIA_READ_CANCELLED")
            if (count == C.RESULT_END_OF_INPUT) {
                onFailure()
                throw EOFException("MEDIA_SOURCE_TRUNCATED")
            }
            if (count <= 0 || count > wanted) {
                onFailure()
                throw IOException("MEDIA_READ_INVALID")
            }
            opened.position += count
            opened.remaining -= count
            bytesTransferred(count)
            count
        }
    }

    override fun getUri(): Uri? = synchronized(stateLock) { active?.uri }

    override fun close() {
        var opened: OpenRead? = null
        try {
            synchronized(stateLock) {
                opened = active ?: return
                active = null
                transferEnded()
            }
        } finally {
            // Disconnect even if a transfer listener fails. Session.close is deliberately absent:
            // configuration changes and seeks may create another DataSource over this same session.
            opened?.reader?.close()
        }
    }
}

/** A player-scoped cancellation boundary, separate from the ViewModel's reusable session. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class VideoSourceHandle internal constructor(
    val mediaSource: MediaSource,
    private val cancelReads: () -> Unit,
    private val hasReadFailure: () -> Boolean = { false },
) {
    fun cancelActiveReads() = cancelReads()
    val failed: Boolean get() = hasReadFailure()
}

/** The URI contains no upstream address, authorization data, or content identifier. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun videoSourceHandleFor(video: PreparedVideo, context: Context? = null): VideoSourceHandle {
    val session = video.session
    val factory: DataSource.Factory
    val cancelReads: () -> Unit
    val hasFailure: () -> Boolean
    val uri: Uri
    if (session != null) {
        val progressive = ProgressiveVideoDataSource.Factory(session)
        factory = progressive
        cancelReads = progressive::cancelActiveReads
        hasFailure = { progressive.failed }
        uri = Uri.parse("hongguo-progressive://local/video.mp4")
    } else {
        val contentUri = video.path.startsWith("content://")
        factory = if (contentUri) DataSource.Factory { ContentDataSource(requireNotNull(context)) }
            else FileDataSource.Factory()
        cancelReads = {}
        hasFailure = { false }
        uri = if (contentUri) Uri.parse(video.path) else Uri.fromFile(File(video.path))
    }
    val item = MediaItem.Builder()
        .setMediaId(video.requestId.toString())
        .setUri(uri)
        .setMimeType(MimeTypes.VIDEO_MP4)
        .build()
    return VideoSourceHandle(ProgressiveMediaSource.Factory(factory).createMediaSource(item), cancelReads, hasFailure)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun mediaSourceFor(video: PreparedVideo): MediaSource = videoSourceHandleFor(video).mediaSource
