// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.cast

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.core.net.toUri
import com.hongguo.android.PreparedVideo
import com.hongguo.api.service.ProgressiveMedia
import com.hongguo.api.service.Stream
import java.io.Closeable
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer

/** One sequential response. A new HTTP range gets an independent reader. */
internal fun interface CastMediaReader : Closeable {
    fun read(position: Long, buffer: ByteArray, count: Int): Int
    override fun close() = Unit
}

/** A document can be a bounded file region or a pipe. Each GET starts at the document origin. */
internal class CastMediaDocumentReader(private val input: InputStream) : CastMediaReader {
    private var offset = 0L

    override fun read(position: Long, buffer: ByteArray, count: Int): Int {
        if (position > offset) {
            // Providers backed by pipes may reject skip. Read forward only for the initial seek.
            val skipped = try { input.skip(position - offset) } catch (_: IOException) { 0L }
            if (skipped > 0) offset += skipped
            while (offset < position) {
                if (Thread.currentThread().isInterrupted) return -1
                val n = input.read(buffer, 0, minOf(position - offset, buffer.size.toLong()).toInt())
                if (n <= 0) return -1
                offset += n
            }
        }
        if (position != offset) throw IOException("无法定位至所选视频位置。")
        val n = input.read(buffer, 0, count)
        if (n > 0) offset += n
        return n
    }

    override fun close() = input.close()
}

/** The cast owns its own reference, independent of the local player and its preloads. */
internal class CastMediaSource(
    val length: Long,
    val mimeType: String,
    private val release: () -> Unit,
    val newReader: () -> CastMediaReader,
) : Closeable {
    override fun close() = release()

    companion object {
        const val MP4 = "video/mp4"
        const val THREE_GP = "video/3gpp"

        fun acquire(context: Context, video: PreparedVideo): CastMediaSource {
            video.session?.let { return progressive(it) }
            if (video.path.startsWith("content://")) {
                return document(context.contentResolver, video.path.toUri())
            }
            return localFile(File(video.path))
        }

        private fun progressive(session: ProgressiveMedia.Session): CastMediaSource {
            if (!session.retain()) throw IOException("播放会话已结束，请重新播放后投屏。")
            return CastMediaSource(session.length(), MP4, session::close) {
                val reader = session.newReader()
                object : CastMediaReader {
                    override fun read(position: Long, buffer: ByteArray, count: Int) =
                        reader.read(position, buffer, 0, count)
                    override fun close() = reader.close()
                }
            }
        }

        internal fun localFile(file: File): CastMediaSource {
            if (!file.isAbsolute || !file.isFile) throw IOException("无法读取本集的本地视频。")
            Stream.pin(file.path)
            try {
                // Hold one descriptor. Positional reads never move the other TV connections' offsets.
                val stream = FileInputStream(file)
                try {
                    val channel = stream.channel
                    val type = if (file.extension.equals("3gp", ignoreCase = true)) THREE_GP else MP4
                    return CastMediaSource(channel.size(), type, {
                        try { stream.close() } finally { Stream.unpin(file.path) }
                    }) {
                        CastMediaReader { position, buffer, count ->
                            channel.read(ByteBuffer.wrap(buffer, 0, count), position)
                        }
                    }
                } catch (failure: Throwable) {
                    stream.close()
                    throw failure
                }
            } catch (failure: Throwable) {
                Stream.unpin(file.path)
                throw failure
            }
        }

        private fun document(resolver: ContentResolver, uri: Uri): CastMediaSource {
            val type = when (resolver.getType(uri)?.lowercase()) {
                THREE_GP, "video/3gp" -> THREE_GP
                else -> MP4
            }
            val length = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                ?.takeIf { it >= 0 } ?: resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null }
                ?: throw IOException("无法确定下载文件的大小，暂时无法投屏。")
            return CastMediaSource(length, type, {}) {
                val descriptor = resolver.openAssetFileDescriptor(uri, "r")
                    ?: throw IOException("无法读取下载文件。")
                val input = try { descriptor.createInputStream() } catch (failure: Throwable) {
                    descriptor.close()
                    throw failure
                }
                CastMediaDocumentReader(input)
            }
        }
    }
}
