package com.hongguo.android

import com.hongguo.api.util.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.format.DateTimeParseException
import javax.net.ssl.HttpsURLConnection

/** Anonymous GitHub update metadata. Routing changes transport; manifests and APKs stay canonical. */
class UpdateRepository internal constructor(private val connectionFactory: (URI) -> HttpsURLConnection) {
    constructor() : this({ uri -> uri.toURL().openConnection() as HttpsURLConnection })

    suspend fun check(
        manifestUrl: String,
        expectedRepository: String,
        source: UpdateSource = UpdateSource.AUTO,
        onSource: (UpdateSource) -> Unit = {},
    ): AppUpdate = checkManifest(manifestUrl, expectedRepository, source, onSource)

    suspend fun checkBeta(
        repository: String,
        source: UpdateSource,
        onSource: (UpdateSource) -> Unit,
    ): AppUpdate? {
        val routes = UpdateSources.betaReleaseListRoutes(repository, source)
        val tag = checkRoutes(routes, onSource) { route, ensureNotCancelled ->
            // These URLs are generated for the exact releases API endpoint and may not redirect.
            val json = fetch(
                URI(route.url), route.source, maxBytes = 512 * 1024,
                followRedirects = false, ensureNotCancelled = ensureNotCancelled,
            )
            newestBetaTag(json)
        } ?: return null
        val manifestUrl = "https://github.com/$repository/releases/download/$tag/update.json"
        return checkManifest(manifestUrl, repository, source, onSource, expectedTag = tag)
    }

    private suspend fun checkManifest(
        manifestUrl: String,
        expectedRepository: String,
        source: UpdateSource,
        onSource: (UpdateSource) -> Unit,
        expectedTag: String? = null,
    ): AppUpdate {
        UpdateManifestCodec.validatedRepository(expectedRepository)
        val routes = try { UpdateSources.routes(manifestUrl, source) }
        catch (_: IllegalArgumentException) { throw IOException("UPDATE_CHECK_URL_INVALID") }
        if (!URI(manifestUrl).path.orEmpty().startsWith("/$expectedRepository/releases/", ignoreCase = true)) {
            throw IOException("UPDATE_CHECK_URL_INVALID")
        }
        return checkRoutes(routes, onSource) { route, ensureNotCancelled ->
            val json = fetch(transportUri(route.url), route.source, ensureNotCancelled = ensureNotCancelled)
            ensureNotCancelled()
            // HTML, damaged metadata and a wrong-repository APK all fail this route too.
            val update = UpdateManifestCodec.parse(json, expectedRepository)
            if (expectedTag != null && !URI(update.apkUrl).path.startsWith("/$expectedRepository/releases/download/$expectedTag/")) {
                throw IOException("UPDATE_BETA_APK_TAG_MISMATCH")
            }
            update
        }
    }

    private suspend fun <T> checkRoutes(
        routes: List<UpdateRoute>,
        onSource: (UpdateSource) -> Unit,
        load: (UpdateRoute, () -> Unit) -> T,
    ): T {
        val context = currentCoroutineContext()
        context.ensureActive()
        return runInterruptible(Dispatchers.IO) {
            val ensureNotCancelled = {
                context.ensureActive()
                cancelled()
            }
            var lastError: IOException? = null
            for (route in routes) {
                ensureNotCancelled()
                onSource(route.source)
                ensureNotCancelled()
                try {
                    return@runInterruptible load(route, ensureNotCancelled)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: InterruptedIOException) {
                    // An interrupted read can clear the thread flag; never treat it as a failed line.
                    context.ensureActive()
                    throw InterruptedIOException("UPDATE_CHECK_CANCELLED")
                } catch (error: Exception) {
                    ensureNotCancelled()
                    lastError = safeFailure(error)
                }
            }
            ensureNotCancelled()
            throw (lastError ?: IOException("UPDATE_CHECK_NO_SOURCE"))
        }
    }

    private fun newestBetaTag(json: String): String? {
        val releases = try {
            UpdateManifestCodec.validateDepth(json)
            Json.parse(json) as? List<*>
        } catch (_: RuntimeException) { null } ?: throw IOException("UPDATE_BETA_RELEASES_INVALID")
        return releases.asSequence().mapNotNull { item ->
            val release = item as? Map<*, *> ?: return@mapNotNull null
            if (release["draft"] != false || release["prerelease"] != true) return@mapNotNull null
            val tag = release["tag_name"] as? String ?: return@mapNotNull null
            if (!tag.matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}"))) return@mapNotNull null
            val assets = release["assets"] as? List<*> ?: return@mapNotNull null
            if (assets.none { asset ->
                    val fields = asset as? Map<*, *>
                    fields?.get("name") == "update.json" && fields["state"] == "uploaded"
                }) return@mapNotNull null
            val publishedAt = release["published_at"] as? String ?: return@mapNotNull null
            val published = try { Instant.parse(publishedAt) }
            catch (_: DateTimeParseException) { return@mapNotNull null }
            published to tag
        }.maxByOrNull { it.first }?.second
    }

    private fun fetch(
        initialUri: URI,
        source: UpdateSource,
        maxBytes: Int = UpdateManifestCodec.MAX_MANIFEST_BYTES,
        followRedirects: Boolean = true,
        ensureNotCancelled: () -> Unit,
    ): String {
        var uri = initialUri
        val direct = source == UpdateSource.DIRECT
        val budgetMillis = if (direct) 8_000L else 15_000L
        val connectLimit = if (direct) 3_000 else 5_000
        val readLimit = if (direct) 4_000 else 7_000
        val deadline = System.nanoTime() + budgetMillis * 1_000_000L
        repeat(6) { redirects ->
            ensureNotCancelled()
            val connection = try { connectionFactory(uri) }
            catch (error: CancellationException) { throw error }
            catch (error: SocketTimeoutException) { ensureNotCancelled(); throw IOException("UPDATE_CHECK_TIMEOUT") }
            catch (error: InterruptedIOException) { throw InterruptedIOException("UPDATE_CHECK_CANCELLED") }
            catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("UPDATE_CHECK_CANCELLED")
            }
            catch (error: Exception) { ensureNotCancelled(); throw safeFailure(error) }
            try {
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = remaining(deadline).coerceAtMost(connectLimit)
                connection.readTimeout = remaining(deadline).coerceAtMost(readLimit)
                val accept = if (followRedirects) "application/json, application/octet-stream" else "application/vnd.github+json"
                connection.setRequestProperty("Accept", accept)
                connection.setRequestProperty("Accept-Encoding", "identity")
                connection.setRequestProperty("Cache-Control", "no-cache")
                connection.setRequestProperty("User-Agent", "hongguo-android-updater")
                connection.connect()
                ensureNotCancelled()
                connection.readTimeout = remaining(deadline).coerceAtMost(readLimit)
                val status = connection.responseCode
                ensureNotCancelled()
                if (status in listOf(301, 302, 303, 307, 308)) {
                    if (!followRedirects) throw IOException("UPDATE_CHECK_REDIRECT_INVALID")
                    if (redirects == 5) throw IOException("UPDATE_CHECK_REDIRECT_LIMIT")
                    val location = connection.getHeaderField("Location") ?: throw IOException("UPDATE_CHECK_REDIRECT_INVALID")
                    uri = try { UpdateSources.resolveRedirect(uri, location) }
                    catch (_: Exception) { throw IOException("UPDATE_CHECK_URL_INVALID") }
                    return@repeat
                }
                if (status != HttpURLConnection.HTTP_OK) throw IOException("UPDATE_CHECK_HTTP_$status")
                val declared = connection.contentLengthLong
                if (declared > maxBytes) throw IOException("UPDATE_MANIFEST_TOO_LARGE")
                val output = ByteArrayOutputStream(4096)
                connection.inputStream.use { input ->
                    val buffer = ByteArray(4096)
                    while (true) {
                        ensureNotCancelled()
                        connection.readTimeout = remaining(deadline).coerceAtMost(readLimit)
                        val count = input.read(buffer)
                        ensureNotCancelled()
                        if (count < 0) break
                        if (output.size() > maxBytes - count)
                            throw IOException("UPDATE_MANIFEST_TOO_LARGE")
                        output.write(buffer, 0, count)
                    }
                }
                if (output.size() == 0) throw IOException("UPDATE_MANIFEST_EMPTY")
                return try {
                    StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(output.toByteArray())).toString()
                } catch (_: Exception) { throw IOException("UPDATE_MANIFEST_ENCODING_INVALID") }
            } catch (error: CancellationException) {
                throw error
            } catch (error: SocketTimeoutException) {
                ensureNotCancelled()
                throw IOException("UPDATE_CHECK_TIMEOUT")
            } catch (error: InterruptedIOException) {
                throw InterruptedIOException("UPDATE_CHECK_CANCELLED")
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw InterruptedIOException("UPDATE_CHECK_CANCELLED")
            } catch (error: IOException) {
                ensureNotCancelled()
                throw safeFailure(error)
            } finally { connection.disconnect() }
        }
        throw IOException("UPDATE_CHECK_REDIRECT_LIMIT")
    }

    private fun transportUri(value: String): URI = try { UpdateSources.checkedTransportUri(value) }
    catch (_: IllegalArgumentException) { throw IOException("UPDATE_CHECK_URL_INVALID") }

    private fun safeFailure(error: Exception): IOException {
        val code = error.message.orEmpty()
        return IOException(if (code.matches(Regex("UPDATE_[A-Z0-9_]+"))) code else "UPDATE_CHECK_NETWORK_FAILED")
    }

    private fun cancelled() {
        if (Thread.currentThread().isInterrupted) throw InterruptedIOException("UPDATE_CHECK_CANCELLED")
    }

    private fun remaining(deadline: Long): Int {
        val millis = (deadline - System.nanoTime()) / 1_000_000L
        if (millis <= 0) throw IOException("UPDATE_CHECK_TIMEOUT")
        return millis.coerceAtMost(Int.MAX_VALUE.toLong()).toInt().coerceAtLeast(1)
    }
}
