package com.hongguo.android

import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.DataInputStream
import java.io.File
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DownloadFormatTest {
    @Test fun threeGpPreservesBothTracksAndUsesARealThreeGpContainer() = withFiles { folder ->
        val source = File(folder, "source.mp4")
        val target = File(folder, "target.3gp")
        writeDownloadFixtureMp4(source)

        remuxForDownload(source, target, DownloadFormat.THREE_GP) {}

        DataInputStream(target.inputStream()).use { stream ->
            val boxSize = stream.readInt()
            val box = ByteArray(boxSize - 4)
            stream.readFully(box)
            assertEquals("ftyp", box.decodeToString(0, 4))
            val majorBrand = box.decodeToString(4, 8)
            assertTrue(majorBrand.startsWith("3gp"))
            val compatibleBrands = (12 until box.size step 4).map { box.decodeToString(it, it + 4) }
            assertTrue(majorBrand in compatibleBrands)
        }
        val before = sampleTimes(source)
        assertEquals(setOf(MediaFormat.MIMETYPE_VIDEO_AVC, MediaFormat.MIMETYPE_AUDIO_AAC), before.keys)
        assertEquals(before, sampleTimes(target))
    }

    @Test fun unsupportedInputProvidesMp4FallbackAndWritesNothing() = withFiles { folder ->
        val source = File(folder, "audio.wav")
        val target = File(folder, "target.3gp")
        val samples = 8_000
        source.writeBytes(ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + samples * 2)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(samples)
            putInt(samples * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(samples * 2)
        }.array())

        val error = assertThrows(IOException::class.java) { remuxForDownload(source, target, DownloadFormat.THREE_GP) {} }
        assertTrue(error.message.orEmpty().contains("MP4"))
        assertFalse(target.exists())
    }

    @Test fun cancellationAfterOpeningTheMuxerRemovesPartialFile() = withFiles { folder ->
        val source = File(folder, "source.mp4")
        val target = File(folder, "target.3gp")
        writeDownloadFixtureMp4(source)
        var checks = 0

        assertThrows(CancellationException::class.java) {
            remuxForDownload(source, target, DownloadFormat.THREE_GP) {
                if (++checks == 4) throw CancellationException("Test cancellation")
            }
        }

        assertFalse(target.exists())
        assertTrue(source.isFile)
    }

    private fun withFiles(test: (File) -> Unit) {
        val cacheDir = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val folder = kotlin.io.path.createTempDirectory(cacheDir.toPath(), "download-format-").toFile()
        try {
            test(folder)
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun sampleTimes(file: File): Map<String, List<Long>> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.absolutePath)
            val samples = List(extractor.trackCount) { mutableListOf<Long>() }
            val types = List(extractor.trackCount) { requireNotNull(extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)) }
            types.indices.forEach(extractor::selectTrack)
            while (extractor.sampleTrackIndex >= 0) {
                samples[extractor.sampleTrackIndex] += extractor.sampleTime
                extractor.advance()
            }
            assertTrue(samples.all { it.size > 1 })
            return types.zip(samples).toMap()
        } finally {
            extractor.release()
        }
    }
}

private data class EncodedSample(val bytes: ByteArray, val timeUs: Long, val flags: Int)
private data class EncodedTrack(val format: MediaFormat, val samples: List<EncodedSample>)

internal fun writeDownloadFixtureMp4(
    file: File, rotation: Int = 0, videoFrames: Int = 12, width: Int = 128, height: Int = 96,
    toneHz: Int = 0,
) {
    val video = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
        setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
        setInteger(MediaFormat.KEY_PROFILE, MediaCodecInfo.CodecProfileLevel.AVCProfileBaseline)
        setInteger(MediaFormat.KEY_FRAME_RATE, 10)
        setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        setInteger(MediaFormat.KEY_BIT_RATE, 96_000)
    }
    val videoTrack = encode(video, frames = videoFrames, inputSize = width * height * 3 / 2, intervalUs = 100_000) { codec, index ->
        val image = requireNotNull(codec.getInputImage(index))
        image.planes.forEachIndexed { planeIndex, plane ->
            val planeWidth = if (planeIndex == 0) width else width / 2
            val planeHeight = if (planeIndex == 0) height else height / 2
            for (row in 0 until planeHeight) for (column in 0 until planeWidth) {
                val shade = if (planeIndex == 0) 48 + row else 128
                plane.buffer.put(row * plane.rowStride + column * plane.pixelStride, shade.toByte())
            }
        }
    }
    val audio = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 32_000, 1).apply {
        setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
        setInteger(MediaFormat.KEY_BIT_RATE, 32_000)
    }
    val pcm = ByteBuffer.allocate(1_024 * 2).order(ByteOrder.LITTLE_ENDIAN)
    if (toneHz > 0) repeat(1_024) { sample ->
        pcm.putShort((3_000 * kotlin.math.sin(2 * Math.PI * sample * toneHz / 32_000)).toInt().toShort())
    }
    val audioTrack = encode(audio, frames = videoFrames * 3, inputSize = pcm.capacity(), intervalUs = 32_000) { codec, index ->
        requireNotNull(codec.getInputBuffer(index)).put(pcm.array())
    }

    val muxer = MediaMuxer(file.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    try {
        if (rotation != 0) muxer.setOrientationHint(rotation)
        val tracks = listOf(videoTrack, audioTrack)
        val outputIndices = tracks.map { muxer.addTrack(it.format) }
        muxer.start()
        val info = MediaCodec.BufferInfo()
        val samples = tracks.flatMapIndexed { index, track -> track.samples.map { outputIndices[index] to it } }
        for ((index, sample) in samples.sortedBy { it.second.timeUs }) {
            info.set(0, sample.bytes.size, sample.timeUs, sample.flags)
            muxer.writeSampleData(index, ByteBuffer.wrap(sample.bytes), info)
        }
        muxer.stop()
    } finally {
        muxer.release()
    }
}

private fun encode(format: MediaFormat, frames: Int, inputSize: Int, intervalUs: Long,
                   writeInput: (MediaCodec, Int) -> Unit): EncodedTrack {
    val codec = MediaCodec.createEncoderByType(requireNotNull(format.getString(MediaFormat.KEY_MIME)))
    try {
        codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        val info = MediaCodec.BufferInfo()
        val deadline = SystemClock.elapsedRealtime() + 10_000L
        var outputFormat: MediaFormat? = null
        val samples = mutableListOf<EncodedSample>()
        var input = 0
        var ended = false
        while (!ended) {
            check(SystemClock.elapsedRealtime() < deadline) { "Fixture encoder timed out" }
            if (input <= frames) {
                val index = codec.dequeueInputBuffer(10_000L)
                if (index >= 0) {
                    val last = input == frames
                    if (!last) writeInput(codec, index)
                    codec.queueInputBuffer(index, 0, if (last) 0 else inputSize, input * intervalUs,
                        if (last) MediaCodec.BUFFER_FLAG_END_OF_STREAM else 0)
                    input++
                }
            }
            when (val index = codec.dequeueOutputBuffer(info, 10_000L)) {
                MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> outputFormat = codec.outputFormat
                else -> if (index >= 0) {
                    val bytes = ByteArray(info.size)
                    if (bytes.isNotEmpty() && info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG == 0) {
                        val buffer = requireNotNull(codec.getOutputBuffer(index))
                        buffer.position(info.offset)
                        buffer.get(bytes)
                        samples += EncodedSample(bytes, info.presentationTimeUs, info.flags and MediaCodec.BUFFER_FLAG_KEY_FRAME)
                    }
                    ended = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    codec.releaseOutputBuffer(index, false)
                }
            }
        }
        return EncodedTrack(requireNotNull(outputFormat), samples)
    } finally {
        codec.release()
    }
}
