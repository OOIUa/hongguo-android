// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.*
import org.junit.Test

class PlaybackOptionsTest {
    private val codecs = listOf("vendor1", "software1", "unknown", "software2", "vendor2")
    private fun order(mode: VideoDecoderMode, mime: String = "video/avc") =
        mode.order(mime, codecs, { it.startsWith("vendor") }, { it.startsWith("software") })

    @Test fun keepsDefaultSelectionAndAudioUntouched() {
        assertSame(codecs, order(VideoDecoderMode.AUTO))
        assertSame(codecs, order(VideoDecoderMode.SOFTWARE, "audio/mp4a-latm"))
        assertFalse(PlaybackOptions().alongsideApps)
        assertEquals(SpeedEngine.MEDIA3, PlaybackOptions().speedEngine)
    }

    @Test fun preferredVideoDecodersKeepTheirRelativeOrderAndRetainAllFallbacks() {
        assertEquals(listOf("vendor1", "vendor2", "software1", "unknown", "software2"), order(VideoDecoderMode.HARDWARE))
        assertEquals(listOf("software1", "software2", "vendor1", "unknown", "vendor2"), order(VideoDecoderMode.SOFTWARE))
    }
}
