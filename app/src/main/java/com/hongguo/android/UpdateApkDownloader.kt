package com.hongguo.android

import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URI

/** Streams and verifies an APK in a caller-owned partial file before it can be installed. */
internal class UpdateApkDownloader(
    private val connectionFactory: (URI) -> HttpURLConnection = { it.toURL().openConnection() as HttpURLConnection },
) {
    fun download(
        routes: List<UpdateRoute>,
        destination: File,
        expectedSize: Long,
        sha256: String,
        onSource: (UpdateSource) -> Unit = {},
        onProgress: (Long, Long) -> Unit = { _, _ -> },
        checkCancelled: () -> Unit = {},
    ) {
        if (destination.length() > expectedSize) discard(destination)
        UpdateRouteExecutor.execute(routes, checkCancelled, onRoute = { route ->
            onSource(route.source)
            onProgress(destination.length(), expectedSize)
        }) { route ->
            var offset = destination.length()
            var canRetryNetwork = routes.size == 1
            var canRestart = true
            while (true) {
                checkCancelled()
                val savedBeforeAttempt = destination.length()
                val appended = try {
                    offset == expectedSize || transfer(route, destination, expectedSize, offset, onProgress, checkCancelled)
                } catch (error: UnusableRange) {
                    if (!canRestart) throw RetryUpdateRoute(error)
                    canRestart = false
                    offset = 0
                    continue
                } catch (error: IOException) {
                    checkCancelled()
                    if (error is InterruptedIOException && error !is SocketTimeoutException) {
                        throw CancellationException("更新下载已取消")
                    }
                    if (LOCAL_WRITE_FAILURE.containsMatchIn(error.message.orEmpty())) throw error
                    val saved = destination.length()
                    if (canRetryNetwork && (saved != savedBeforeAttempt || error is SocketTimeoutException)) {
                        canRetryNetwork = false
                        offset = saved
                        continue
                    }
                    throw RetryUpdateRoute(error)
                }

                try {
                    UpdateArtifactChecks.verify(destination, expectedSize, sha256, checkCancelled)
                    return@execute
                } catch (error: UpdateInstallException) {
                    discard(destination)
                    // A prior response may have supplied the wrong bytes. Give this route a clean download.
                    if (!appended || !canRestart) throw RetryUpdateRoute(error)
                    canRestart = false
                    offset = 0
                }
            }
        }
    }

    /** Returns whether any bytes from the previous connection were kept. */
    private fun transfer(
        route: UpdateRoute,
        destination: File,
        expectedSize: Long,
        offset: Long,
        onProgress: (Long, Long) -> Unit,
        checkCancelled: () -> Unit,
    ): Boolean {
        var current = UpdateArtifactChecks.checkedUrl(route.url)
        for (redirects in 0..MAX_REDIRECTS) {
            checkCancelled()
            val connection = connectionFactory(current)
            try {
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.connectTimeout = if (route.source == UpdateSource.DIRECT) 5_000 else 8_000
                connection.readTimeout = 15_000
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "Hongguo-Android-Updater")
                connection.setRequestProperty("Accept", "application/octet-stream")
                connection.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")

                val status = connection.responseCode
                checkCancelled()
                if (status in REDIRECT_STATUSES) {
                    if (redirects == MAX_REDIRECTS) throw UpdateInstallException("更新下载重定向次数过多，请稍后重试")
                    val location = connection.getHeaderField("Location")
                        ?: throw UpdateInstallException("更新下载地址暂不可用")
                    current = try { UpdateSources.resolveRedirect(current, location) }
                    catch (_: IllegalArgumentException) { throw UpdateInstallException("更新下载地址无效") }
                    continue
                }

                val start = when (status) {
                    HttpURLConnection.HTTP_OK -> 0L
                    HttpURLConnection.HTTP_PARTIAL -> {
                        val range = connection.getHeaderField("Content-Range")?.trim()
                        if (offset <= 0 || !"bytes $offset-${expectedSize - 1}/$expectedSize".equals(range, ignoreCase = true)) {
                            throw UnusableRange()
                        }
                        offset
                    }
                    416 -> if (offset > 0) throw UnusableRange() else throw httpError(status)
                    else -> throw httpError(status)
                }
                val encoding = connection.getHeaderField("Content-Encoding")?.trim()
                val declared = connection.contentLengthLong
                if ((encoding != null && !encoding.equals("identity", ignoreCase = true)) ||
                    (declared >= 0 && declared != expectedSize - start)
                ) {
                    if (start > 0) throw UnusableRange()
                    throw UpdateInstallException("更新包响应与发布信息不一致，请稍后重新检查更新")
                }
                connection.inputStream.use { input ->
                    checkCancelled()
                    if (start > 0 && destination.length() != start) {
                        throw UpdateInstallException("更新下载缓存已变化，请重试")
                    }
                    FileOutputStream(destination, start > 0).use { output ->
                        var received = start
                        var lastProgress = 0L
                        val stall = UpdateDownloadStallGuard()
                        val buffer = ByteArray(64 * 1024)
                        onProgress(received, expectedSize)
                        while (true) {
                            checkCancelled()
                            val count = input.read(buffer)
                            checkCancelled()
                            if (count < 0) break
                            if (count > expectedSize - received) {
                                output.channel.truncate(start)
                                throw UpdateInstallException("更新包大小与发布信息不一致，请重新检查更新")
                            }
                            received += count
                            stall.received(received - start)
                            if (count == 0) continue
                            output.write(buffer, 0, count)
                            val now = System.nanoTime()
                            if (now - lastProgress > 100_000_000L) {
                                onProgress(received, expectedSize)
                                lastProgress = now
                            }
                        }
                        if (received != expectedSize) throw UpdateInstallException("更新包下载不完整，请重试")
                        output.fd.sync()
                    }
                }
                checkCancelled()
                return start > 0
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateInstallException("更新下载地址暂不可用")
    }

    private fun discard(file: File) {
        if (file.exists() && !file.delete()) throw UpdateInstallException("无法清理损坏的更新包，请稍后重试")
    }

    private fun httpError(status: Int) = UpdateInstallException("更新下载失败，请稍后重试（HTTP $status）")

    private class UnusableRange : IOException("当前线路暂无法继续下载更新包，请稍后重试")

    private companion object {
        const val MAX_REDIRECTS = 5
        val REDIRECT_STATUSES = setOf(301, 302, 303, 307, 308)
        val LOCAL_WRITE_FAILURE = Regex("ENOSPC|no space|EACCES|permission denied|EROFS|read-only file system", RegexOption.IGNORE_CASE)
    }
}
