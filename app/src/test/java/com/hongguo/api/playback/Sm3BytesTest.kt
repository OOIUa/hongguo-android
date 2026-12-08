package com.hongguo.api.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class Sm3BytesTest {
    @Test fun sm3MatchesStandardGbt32905Vectors() {
        // GB/T 32905-2016 Appendix A.1 ("abc")
        assertEquals(
            "66c7f0f462eeedd9d1f2d46bdc10e4e24167c4875cf2f7a2297da02b8f4ba8e0",
            sm3("abc".toByteArray(Charsets.UTF_8)).hex(),
        )
        // GB/T 32905-2016 Appendix A.2 (64-byte "abcd" * 16)
        assertEquals(
            "debe9ff92275b8a138604889c18e5a4d6fdb70e5387e5765293dcba39c0c5732",
            sm3("abcd".repeat(16).toByteArray(Charsets.UTF_8)).hex(),
        )
        // Empty input
        assertEquals(
            "1ab21d8355cfa17f8e61194831e81a8f22bec8c728fefb747ed035eb5082aa2b",
            sm3(ByteArray(0)).hex(),
        )
    }

    @Test fun base64HandlesStandardUrlSafeUnpaddedAndWhitespace() {
        val raw = byteArrayOf(0xfb.toByte(), 0xff.toByte(), 0xfe.toByte(), 0x01, 0x02)
        val encoded = raw.base64()
        assertArrayEquals(raw, decode64(encoded))
        val urlSafeUnpadded = encoded.replace('+', '-').replace('/', '_').trimEnd('=')
        assertArrayEquals(raw, decode64(" $urlSafeUnpadded\n"))
    }
}
