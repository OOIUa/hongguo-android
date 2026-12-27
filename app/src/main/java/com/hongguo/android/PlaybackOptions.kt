// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector

enum class VideoDecoderMode(val label: String) {
    AUTO("自动"), HARDWARE("硬解优先"), SOFTWARE("软解优先"),
}

enum class SpeedEngine(val label: String) {
    MEDIA3("Media3"), SYSTEM("系统 AudioTrack"),
}

/** The renderer and the audio clock are chosen together when a new player is built. */
data class PlaybackOptions(
    val alongsideApps: Boolean = false,
    val decoder: VideoDecoderMode = VideoDecoderMode.AUTO,
    val speedEngine: SpeedEngine = SpeedEngine.MEDIA3,
) {
    internal fun save(prefs: SharedPreferences) {
        prefs.edit {
            putBoolean("play_alongside_apps", alongsideApps)
            putString("video_decoder_mode", decoder.name)
            putString("speed_engine", speedEngine.name)
        }
    }

    companion object {
        internal fun read(prefs: SharedPreferences): PlaybackOptions {
            val decoder = prefs.getString("video_decoder_mode", null)
            val engine = prefs.getString("speed_engine", null)
            return PlaybackOptions(
                prefs.getBoolean("play_alongside_apps", false),
                VideoDecoderMode.entries.find { it.name == decoder } ?: VideoDecoderMode.AUTO,
                SpeedEngine.entries.find { it.name == engine } ?: SpeedEngine.MEDIA3,
            )
        }
    }
}

/** Preserve platform ordering within each group, and retain every fallback decoder. */
internal fun <T> VideoDecoderMode.order(
    mimeType: String, codecs: List<T>, hardware: (T) -> Boolean, software: (T) -> Boolean,
): List<T> {
    if (!mimeType.startsWith("video/") || this == VideoDecoderMode.AUTO) return codecs
    return codecs.sortedByDescending(if (this == VideoDecoderMode.HARDWARE) hardware else software)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal fun VideoDecoderMode.selector(): MediaCodecSelector {
    if (this == VideoDecoderMode.AUTO) return MediaCodecSelector.DEFAULT
    return MediaCodecSelector { mime, secure, tunneling ->
        val candidates = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
        order(mime, candidates, { it.hardwareAccelerated }, { it.softwareOnly })
    }
}
