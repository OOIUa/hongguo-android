package com.hongguo.android

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import kotlinx.coroutines.CancellationException

internal enum class DownloadFormat(val extension: String, val mimeType: String, val label: String) {
    MP4("mp4", "video/mp4", "MP4"),
    THREE_GP("3gp", "video/3gpp", "3GP"),
}

private const val MAX_SAMPLE_BYTES = 32 * 1024 * 1024
private val threeGpVideo = setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_VIDEO_H263)
private val threeGpAudio = setOf(MediaFormat.MIMETYPE_AUDIO_AAC, MediaFormat.MIMETYPE_AUDIO_AMR_NB,
    MediaFormat.MIMETYPE_AUDIO_AMR_WB)

/** Writes 3GPP into application-owned staging. The caller publishes the file once this returns. */
internal fun remuxForDownload(source: File, target: File, format: DownloadFormat, checkCancelled: () -> Unit) {
    require(format == DownloadFormat.THREE_GP)
    if (Build.VERSION.SDK_INT < 26) throw unsupportedThreeGp()
    require(source.canonicalFile != target.canonicalFile && (!target.exists() || target.isFile && target.length() == 0L))
    val extractor = MediaExtractor()
    var muxer: MediaMuxer? = null
    var writing = false
    var complete = false
    try {
        checkCancelled()
        extractor.setDataSource(source.absolutePath)
        val tracks = List(extractor.trackCount, extractor::getTrackFormat)
        val types = tracks.map { it.getString(MediaFormat.KEY_MIME) }
        val videoIndex = types.indexOfFirst { it in threeGpVideo }
        if (videoIndex < 0 || types.size > 2 || types.withIndex().any { (index, type) -> index != videoIndex && type !in threeGpAudio }) {
            throw unsupportedThreeGp()
        }

        val video = tracks[videoIndex]
        val rotation = if (video.containsKey(MediaFormat.KEY_ROTATION)) video.getInteger(MediaFormat.KEY_ROTATION) else 0
        val output = MediaMuxer(target.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_3GPP)
        muxer = output
        if (rotation != 0) output.setOrientationHint(rotation)
        val outputTracks = tracks.mapIndexed { index, track ->
            extractor.selectTrack(index)
            output.addTrack(track)
        }
        val initialCapacity = if (Build.VERSION.SDK_INT >= 28) 256 * 1024 else legacySampleCapacity(tracks)
        var buffer = ByteBuffer.allocateDirect(initialCapacity)
        val previousTime = LongArray(tracks.size) { -1L }
        val info = MediaCodec.BufferInfo()
        output.start()
        writing = true
        while (true) {
            checkCancelled()
            val index = extractor.sampleTrackIndex
            if (index < 0) break
            val time = extractor.sampleTime
            val flags = extractor.sampleFlags
            if (time < 0 || time < previousTime[index] ||
                flags and (MediaExtractor.SAMPLE_FLAG_ENCRYPTED or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0) {
                throw unsupportedThreeGp()
            }
            val sync = flags and MediaExtractor.SAMPLE_FLAG_SYNC != 0
            if (index == videoIndex && previousTime[index] < 0 && !sync) throw unsupportedThreeGp()
            if (Build.VERSION.SDK_INT >= 28) {
                val sampleSize = extractor.sampleSize
                if (sampleSize <= 0 || sampleSize > MAX_SAMPLE_BYTES) throw unsupportedThreeGp()
                if (sampleSize > buffer.capacity()) buffer = ByteBuffer.allocateDirect(sampleSize.toInt())
            }
            buffer.clear()
            val size = extractor.readSampleData(buffer, 0)
            if (size <= 0 || size > buffer.capacity()) throw unsupportedThreeGp()
            info.set(0, size, time, if (sync) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0)
            output.writeSampleData(outputTracks[index], buffer, info)
            previousTime[index] = time
            extractor.advance()
        }
        if (previousTime.any { it < 0 }) throw unsupportedThreeGp()
        output.stop()
        writing = false
        finalizeThreeGpBrand(target)
        if (rotation != 0) {
            // Some devices may ignore the muxer's orientation hint for 3GPP.
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(target.absolutePath)
                if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() != rotation) {
                    throw unsupportedThreeGp()
                }
            } finally {
                retriever.release()
            }
        }
        checkCancelled()
        complete = true
    } catch (error: CancellationException) {
        throw error
    } catch (error: IllegalArgumentException) {
        throw unsupportedThreeGp(error)
    } catch (error: IllegalStateException) {
        throw unsupportedThreeGp(error)
    } finally {
        if (writing) runCatching { muxer?.stop() }
        runCatching { muxer?.release() }
        extractor.release()
        if (!complete) target.delete()
    }
}

private fun legacySampleCapacity(tracks: List<MediaFormat>): Int {
    val declared = tracks.maxOf { if (it.containsKey(MediaFormat.KEY_MAX_INPUT_SIZE)) it.getInteger(MediaFormat.KEY_MAX_INPUT_SIZE) else 0 }
    return declared.coerceIn(8 * 1024 * 1024, MAX_SAMPLE_BYTES)
}

private fun finalizeThreeGpBrand(target: File) {
    // Some Android versions use the same ISO BMFF writer for both formats without setting the 3GPP file type.
    // Only finalize the file type of our newly muxed, compatible tracks. The box size and chunk offsets stay intact.
    RandomAccessFile(target, "rw").use { file ->
        val boxSize = file.readInt()
        if (boxSize < 20 || boxSize > file.length() || boxSize % 4 != 0 || file.readFourCc() != "ftyp") {
            throw unsupportedThreeGp()
        }
        val originalBrand = file.readFourCc()
        file.skipBytes(4) // Minor version.
        var existingThreeGpBrand: String? = null
        var isoCompatible = false
        var genericMp4BrandPosition: Long? = null
        while (file.filePointer < boxSize) {
            val position = file.filePointer
            val brand = file.readFourCc()
            when {
                brand.isThreeGpBrand() -> existingThreeGpBrand = brand
                brand == "isom" -> isoCompatible = true
                brand == "mp42" || brand == "mp41" -> genericMp4BrandPosition = position
            }
            if (brand == originalBrand && brand.isThreeGpBrand()) return
        }
        if (originalBrand !in setOf("mp42", "mp41", "isom") || !isoCompatible) throw unsupportedThreeGp()
        val brand = existingThreeGpBrand ?: "3gp6" // Release 6 supports AVC alongside the earlier codecs.
        if (existingThreeGpBrand == null) {
            file.seek(genericMp4BrandPosition ?: throw unsupportedThreeGp())
            file.writeBytes(brand)
        }
        file.seek(8L)
        file.writeBytes(brand)
        file.writeInt(0)
    }
}

private fun RandomAccessFile.readFourCc(): String = ByteArray(4).also { readFully(it) }.decodeToString()

private fun String.isThreeGpBrand(): Boolean = length == 4 && startsWith("3gp") && last() in '4'..'9'

private fun unsupportedThreeGp(cause: Exception? = null) = IOException("当前片源无法保存为 3GP，请选择 MP4 格式。", cause)
