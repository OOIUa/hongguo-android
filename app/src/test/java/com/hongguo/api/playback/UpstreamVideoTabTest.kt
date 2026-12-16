// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback

import com.hongguo.android.WebViewTabEngine
import com.hongguo.api.util.Json
import java.io.InterruptedIOException
import java.util.Base64
import java.util.concurrent.CancellationException
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.*
import org.junit.Test

class UpstreamVideoTabTest {
    private val url = MobilePlayerV5.TAB_ENDPOINT + "?device_id=11&iid=22&cdid=fixture&video_id=1234"
    private val headers = mapOf("Accept" to "application/json", "USER-agent" to "fixture", "x-medusa" to "a",
        "x-khronos" to "b", "X-Helios" to "c")

    private fun fixture(endpoint: String = url, fields: Map<String, *> = headers) =
        Json.stringify(mapOf("url" to endpoint, "headers" to fields))

    private fun build(deadline: Long = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)) =
        UpstreamVideoTab.request("1234", "11", "22", "fixture", deadline)

    @After fun reset() {
        UpstreamVideoTab.engine = null
        Thread.interrupted()
    }

    @Test fun engineGetsOnlyTheCurrentEpisodeAndSessionWithBoundedTime() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
        UpstreamVideoTab.engine = UpstreamVideoTab.Engine { args, local ->
            assertEquals(listOf("1234", "11", "22", "fixture"), Json.parse(args))
            assertTrue(local <= deadline - TimeUnit.MILLISECONDS.toNanos(500))
            fixture()
        }
        assertEquals(MobilePlayerV5.TabRequest(url, headers), build(deadline))
    }

    @Test fun rejectsOtherDestinationsDuplicateParametersOrChangedSession() {
        for (bad in listOf(url.replace("https:", "http:"), url.replace("https://", "https://user@"),
            url.replace(".com/", ".com.evil/"), url.replace(".com/", ".com:443/"), url + "#fragment",
            url.replace(MobilePlayerV5.TAB_ENDPOINT, MobilePlayerV5.SINGLE_TAB_ENDPOINT), url + "&video_id=1234",
            url + "&%76ideo_id=1234", url + ";video_id=5678", url.replace("1234", "5678"),
            url.replace("11", "13"), url.replace("22", "23"), url.replace("fixture", "other"))) {
            UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> fixture(bad) }
            assertNull(build())
        }
    }

    @Test fun rejectsAdditionalCredentialsAndInvalidHeaderValues() {
        for (bad in listOf(headers + ("Cookie" to "forbidden"), headers + ("accept" to "duplicate"),
            headers + ("Accept" to "x\r\nHost: example.invalid"), headers + ("x-medusa" to " "),
            headers + ("x-medusa" to 123), headers - "x-khronos", headers - "USER-agent")) {
            UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> fixture(fields = bad) }
            assertNull(build())
        }
    }

    @Test fun unavailableEngineAndInvalidResultsCannotBecomeARequest() {
        assertNull(build())
        for (invalid in listOf(null, "", "{}", "not-json", "x".repeat(32769))) {
            UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> invalid }
            assertNull(build())
        }
        UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> throw IllegalStateException() }
        assertNull(build())
    }

    @Test fun insufficientTimeSkipsEngineAndInterruptionIsRetained() {
        UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> throw AssertionError() }
        assertNull(build(System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(150)))
        UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> throw CancellationException() }
        assertThrows(CancellationException::class.java) { build() }
        UpstreamVideoTab.engine = UpstreamVideoTab.Engine { _, _ -> throw InterruptedException() }
        assertThrows(InterruptedIOException::class.java) { build() }
        assertTrue(Thread.currentThread().isInterrupted)
    }

    @Test fun localByteHelpersEnforceBothDecodedAndEncodedLimits() {
        val bytes = WebViewTabEngine.Bytes()
        assertEquals("", bytes.random(-1))
        assertEquals("", bytes.random(4097))
        assertEquals(4096, Base64.getDecoder().decode(bytes.random(4096)).size)
        assertEquals("", bytes.md5("invalid!"))
        assertEquals("", bytes.md5(Base64.getEncoder().encodeToString(ByteArray(65537))))
        assertEquals(16, Base64.getDecoder().decode(bytes.md5(Base64.getEncoder().encodeToString(ByteArray(65536)))).size)
        assertEquals("kAFQmDzST7DWlj99KOF/cg==", bytes.md5("YWJj"))
    }
}
