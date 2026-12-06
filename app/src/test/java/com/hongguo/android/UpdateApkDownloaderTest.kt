package com.hongguo.android

import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.security.MessageDigest

class UpdateApkDownloaderTest {
    @get:Rule val folder = TemporaryFolder()

    private val apkUrl = "https://github.com/example/project/releases/download/v1/app.apk"
    private val apk = ByteArray(1024) { (it % 251).toByte() }.apply {
        byteArrayOf(0x50, 0x4b, 0x03, 0x04).copyInto(this)
    }
    private val size = apk.size.toLong()
    private val digest = UpdateArtifactChecks.hex(MessageDigest.getInstance("SHA-256").digest(apk))
    private val prefix = apk.copyOfRange(0, 256)
    private val tail = apk.copyOfRange(prefix.size, apk.size)
    private val range = "bytes=${prefix.size}-"
    private val contentRange = "bytes ${prefix.size}-${apk.lastIndex}/${apk.size}"

    @Test fun automaticFallbackResumesTruncatedBodyAndForwardsRangeAfterRedirect() {
        val file = folder.newFile()
        val progress = mutableListOf<Long>()
        val sources = mutableListOf<UpdateSource>()
        val transport = Transport(
            Response(200, prefix, length = size),
            Response(302, headers = mapOf("Location" to "https://release-assets.githubusercontent.com/assets/app.apk")),
            partial(),
        )

        transport.downloader.download(
            UpdateSources.routes(apkUrl, UpdateSource.AUTO),
            file,
            size,
            digest,
            onSource = { sources += it },
            onProgress = { done, _ -> progress += done },
        )

        assertEquals(listOf(UpdateSource.DIRECT, UpdateSource.PROXY_PRIMARY), sources)
        assertEquals(listOf("github.com", "gh-proxy.com", "release-assets.githubusercontent.com"), transport.hosts)
        assertEquals(listOf(null, range, range), transport.ranges)
        assertTrue(progress.contains(prefix.size.toLong()))
        assertEquals(progress.sorted(), progress)
        assertTrue(transport.calls.all { it.closed })
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun autoModeCarriesPartialToMonlorAfterOtherProxiesFail() {
        val file = folder.newFile()
        val transport = Transport(Response(200, prefix, length = size), Response(503), Response(503), partial())

        transport.downloader.download(UpdateSources.routes(apkUrl, UpdateSource.AUTO), file, size, digest)

        assertEquals(listOf("github.com", "gh-proxy.com", "ghfast.top", "gh.monlor.com"), transport.hosts)
        assertEquals(listOf(null, range, range, range), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun laterDownloadResumesPrefixAlreadyOnDisk() {
        val file = folder.newFile().apply { writeBytes(prefix) }
        val transport = Transport(partial())

        transport.download(file)

        assertEquals(listOf(range), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun manualSourceRetriesATruncatedBodyOnTheSameRoute() {
        val file = folder.newFile()
        val transport = Transport(Response(200, prefix, length = size), partial())

        transport.download(file)

        assertEquals(listOf("github.com", "github.com"), transport.hosts)
        assertEquals(listOf(null, range), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun fullResponseToRangeRequestReplacesPrefix() {
        val file = folder.newFile().apply { writeBytes(prefix) }
        val transport = Transport(Response(200, apk))

        transport.download(file)

        assertEquals(listOf(range), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun rejectedRangeRetriesWithFullRequest() {
        val file = folder.newFile().apply { writeBytes(prefix) }
        val transport = Transport(Response(416), Response(200, apk))

        transport.download(file)

        assertEquals(listOf(range, null), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun invalidPartialResponseDoesNotDamagePrefixWhenFullRetryFails() {
        val invalidResponses = listOf(
            partial("bytes 0-${apk.lastIndex}/${apk.size}"),
            partial("bytes ${prefix.size}-${apk.lastIndex}/${apk.size + 1}"),
            partial(length = tail.size.toLong() - 1),
        )
        for (response in invalidResponses) {
            val file = folder.newFile().apply { writeBytes(prefix) }
            val transport = Transport(response, Response(503))

            expectIOException { transport.download(file) }

            assertEquals(listOf(range, null), transport.ranges)
            assertArrayEquals(prefix, file.readBytes())
        }
    }

    @Test fun incorrectResumedHashRestartsOnTheSameSource() {
        val corruptPrefix = prefix.copyOf().apply { this[12] = (this[12].toInt() xor 1).toByte() }
        val file = folder.newFile().apply { writeBytes(corruptPrefix) }
        val transport = Transport(partial(), Response(200, apk))

        transport.download(file)

        assertEquals(listOf(range, null), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun incorrectFullHashDoesNotKeepAReusablePartial() {
        val incorrectApk = apk.copyOf().apply { this[12] = (this[12].toInt() xor 1).toByte() }
        val file = folder.newFile()
        val transport = Transport(Response(200, incorrectApk))

        expectIOException { transport.download(file) }

        assertFalse(file.exists() && file.length() > 0)
    }

    @Test fun automaticModeDiscardsInvalidFullResponsesBeforeSwitchingSources() {
        val file = folder.newFile()
        val invalidHeader = ByteArray(apk.size) { '<'.code.toByte() }
        val invalidHash = apk.copyOf().apply { this[12] = (this[12].toInt() xor 1).toByte() }
        val transport = Transport(Response(200, invalidHeader), Response(200, invalidHash), Response(200, apk))

        transport.downloader.download(UpdateSources.routes(apkUrl, UpdateSource.AUTO), file, size, digest)

        assertEquals(listOf("github.com", "gh-proxy.com", "ghfast.top"), transport.hosts)
        assertEquals(listOf(null, null, null), transport.ranges)
        assertArrayEquals(apk, file.readBytes())
    }

    @Test fun cancellationKeepsWrittenBytesAndStopsBeforeFallback() {
        val file = folder.newFile()
        val transport = Transport(Response(200, prefix, length = size))

        val exception = runCatching {
            transport.downloader.download(
                UpdateSources.routes(apkUrl, UpdateSource.AUTO),
                file,
                size,
                digest,
                checkCancelled = {
                    if (file.length() >= prefix.size) throw CancellationException("test canceled")
                },
            )
        }.exceptionOrNull()

        assertTrue("expected cancellation, got $exception", exception is CancellationException)
        assertEquals(listOf("github.com"), transport.hosts)
        assertArrayEquals(prefix, file.readBytes())
    }

    @Test fun completePartialIsVerifiedWithoutNetwork() {
        val file = folder.newFile().apply { writeBytes(apk) }
        val transport = Transport()

        transport.download(file)

        assertTrue(transport.calls.isEmpty())
        assertArrayEquals(apk, file.readBytes())
    }

    private fun partial(value: String = contentRange, length: Long = tail.size.toLong()) =
        Response(206, tail, length, mapOf("Content-Range" to value))

    private fun expectIOException(block: () -> Unit) {
        val exception = runCatching(block).exceptionOrNull()
        assertTrue("expected IOException, got $exception", exception is IOException)
    }

    private inner class Transport(vararg responses: Response) {
        val calls = mutableListOf<TestConnection>()
        val downloader = UpdateApkDownloader { uri ->
            check(calls.size < responses.size) { "unexpected download request" }
            TestConnection(uri, responses[calls.size]).also { calls += it }
        }
        val hosts: List<String> get() = calls.map { it.url.host }
        val ranges: List<String?> get() = calls.map { it.getRequestProperty("Range") }

        fun download(file: File) {
            downloader.download(UpdateSources.routes(apkUrl, UpdateSource.DIRECT), file, size, digest)
        }
    }

    private data class Response(
        val code: Int,
        val body: ByteArray = byteArrayOf(),
        val length: Long = body.size.toLong(),
        val headers: Map<String, String> = emptyMap(),
    )

    private class TestConnection(uri: URI, private val response: Response) : HttpURLConnection(uri.toURL()) {
        var closed = false
            private set

        override fun connect() = Unit
        override fun disconnect() { closed = true }
        override fun usingProxy() = false
        override fun getResponseCode() = response.code
        override fun getContentLengthLong() = response.length
        override fun getInputStream() = ByteArrayInputStream(response.body)
        override fun getHeaderField(name: String?) =
            response.headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
    }
}
