// SPDX-License-Identifier: GPL-3.0-only
// Runtime loader for the official ByteDance/Douyin emoticon CDN archive (Option A).
// No proprietary image assets are bundled in the repository; the archive is fetched on demand
// when danmaku is enabled, unpacked atomically into cacheDir, and falls back to Unicode emoji
// whenever offline or for platform-exclusive codes absent from the archive.
package com.hongguo.android.danmaku

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

internal class DanmakuEmojiPackStore(
    private val rootDirProvider: () -> File?,
    private val fetcher: (String) -> ByteArray = ::defaultFetch,
    private val clockMs: () -> Long = { SystemClock.elapsedRealtime() },
    private val decodeBitmap: (File) -> Bitmap? = { file -> BitmapFactory.decodeFile(file.path) },
) {
    private val lock = Any()
    private val mapping = HashMap<String, String>()
    private val bitmapCache = HashMap<String, Bitmap>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    @Volatile private var loaded = false
    private var loading = false
    private var lastFailureAtMs = -1L
    private var packDir: File? = null

    val isReady: Boolean
        get() = synchronized(lock) { loaded && mapping.isNotEmpty() }

    val entryCount: Int
        get() = synchronized(lock) { mapping.size }

    fun addListener(listener: () -> Unit) {
        listeners.addIfAbsent(listener)
    }

    fun removeListener(listener: () -> Unit) {
        listeners.remove(listener)
    }

    /** Resolves a lower-cased bracket code (without brackets) to an archive image key if ready. */
    fun imageName(normalizedCode: String): String? {
        if (!loaded) return null
        synchronized(lock) {
            if (!loaded) return null
            mapping[normalizedCode]?.let { return it }
            val canonical = ALIASES[normalizedCode] ?: return null
            return mapping[canonical]
        }
    }

    /** Lazily decodes and caches one 64×64 PNG bitmap for an image key returned by [imageName]. */
    fun bitmap(imageName: String): Bitmap? {
        val dir: File
        synchronized(lock) {
            bitmapCache[imageName]?.let { return it }
            dir = packDir ?: return null
        }
        val file = File(dir, "$imageName@2x.png")
        if (!file.isFile) return null
        val decoded = runCatching { decodeBitmap(file) }.getOrNull() ?: return null
        synchronized(lock) {
            if (packDir == dir) bitmapCache[imageName] = decoded
        }
        return decoded
    }

    /** Reads raw PNG bytes for an image key (used by JVM tests without Android BitmapFactory). */
    internal fun pngBytes(imageName: String): ByteArray? {
        val dir = synchronized(lock) { packDir } ?: return null
        val file = File(dir, "$imageName@2x.png")
        if (!file.isFile) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        return if (hasPngSignature(bytes)) bytes else null
    }

    /** Kicks off disk load / one-time CDN download on a background thread without blocking UI. */
    fun prepareAsync() {
        val shouldStart = synchronized(lock) {
            if (loaded || loading) false
            else {
                val now = clockMs()
                if (lastFailureAtMs >= 0 && now - lastFailureAtMs < RETRY_COOLDOWN_MS) false
                else {
                    loading = true
                    true
                }
            }
        }
        if (!shouldStart) return
        executor.execute { performPrepare() }
    }

    /** Synchronous prepare used by unit tests and blocking callers. */
    fun prepareSync(): Boolean {
        val shouldRun = synchronized(lock) {
            if (loaded) return true
            if (loading) return false
            loading = true
            true
        }
        if (!shouldRun) return isReady
        return performPrepare()
    }

    private fun performPrepare(): Boolean {
        val root = rootDirProvider()
        if (root == null) {
            markFailed()
            return false
        }
        val targetDir = File(root, PACK_ID)
        loadUnpackedIndex(targetDir)?.let { index ->
            activate(index, targetDir)
            return true
        }
        return try {
            val archive = fetcher(PACK_URL)
            if (archive.isEmpty() || archive.size > MAX_ARCHIVE_BYTES) {
                markFailed()
                return false
            }
            val index = unpackArchive(archive, targetDir, root)
            activate(index, targetDir)
            true
        } catch (_: Exception) {
            markFailed()
            false
        }
    }

    private fun activate(index: Map<String, String>, dir: File) {
        synchronized(lock) {
            mapping.clear()
            mapping.putAll(index)
            bitmapCache.clear()
            packDir = dir
            loaded = true
            loading = false
            lastFailureAtMs = -1L
        }
        for (listener in listeners) {
            runCatching { listener() }
        }
    }

    private fun markFailed() {
        synchronized(lock) {
            loading = false
            lastFailureAtMs = clockMs()
        }
    }

    companion object {
        const val PACK_ID = "emoji_bdao_sdk_20220630"
        const val PACK_URL = "https://p6-webcast.douyinpic.com/obj/webcast/short_video/emoji_bdao_sdk_20220630.zip"

        /** Exact semantic aliases from the platform's own emoticon sets pointing to icons in the CDN archive. */
        val ALIASES: Map<String, String> = mapOf(
            "狗头" to "看",
            "doge" to "看",
            "吃瓜" to "吃瓜群众",
            "送花" to "玫瑰",
            "鲜花" to "玫瑰",
            "哭" to "大哭",
            "泪" to "流泪",
            "怒" to "发怒",
            "生气" to "发怒",
            "什么" to "what",
            "点赞" to "赞",
            "抱抱" to "求抱抱",
            "拜拜" to "再见",
            "捂嘴笑" to "偷笑",
            "猪" to "猪头",
            "心疼" to "伤心",
        )

        private const val MAX_ARCHIVE_BYTES = 2 * 1024 * 1024
        private const val MAX_ENTRIES = 512
        private const val MAX_SINGLE_ENTRY_BYTES = 256 * 1024
        private const val MAX_TOTAL_EXTRACTED_BYTES = 4 * 1024 * 1024
        private const val RETRY_COOLDOWN_MS = 60_000L
        private const val READY_MARKER = ".ready"
        private const val PLIST_NAME = "emoticon.plist"
        private val PNG_SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        private val executor = Executors.newSingleThreadExecutor { runnable ->
            Thread(runnable, "danmaku-emoji-pack").apply { isDaemon = true }
        }

        private val http: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .callTimeout(45, TimeUnit.SECONDS)
                .build()
        }

        private fun defaultFetch(url: String): ByteArray {
            val request = Request.Builder().url(url).get().build()
            return http.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Emoji pack HTTP ${response.code}")
                val body = response.body ?: throw IOException("Empty emoji pack body")
                if (body.contentLength() > MAX_ARCHIVE_BYTES) throw IOException("Emoji pack too large")
                val bytes = body.bytes()
                if (bytes.size > MAX_ARCHIVE_BYTES) throw IOException("Emoji pack too large")
                bytes
            }
        }

        private fun loadUnpackedIndex(dir: File): Map<String, String>? {
            val marker = File(dir, READY_MARKER)
            val plist = File(dir, PLIST_NAME)
            if (!marker.isFile || !plist.isFile) return null
            val xml = runCatching { plist.readText(Charsets.UTF_8) }.getOrNull() ?: return null
            val parsed = parseEmoticonPlist(xml)
            if (parsed.isEmpty()) return null
            val verified = HashMap<String, String>(parsed.size)
            for ((code, image) in parsed) {
                if (File(dir, "$image@2x.png").isFile) verified[code] = image
            }
            return verified.ifEmpty { null }
        }

        private fun unpackArchive(archive: ByteArray, targetDir: File, root: File): Map<String, String> {
            val entries = extractZip(archive)
            val plistBytes = entries[PLIST_NAME] ?: throw IOException("Missing $PLIST_NAME")
            val parsed = parseEmoticonPlist(String(plistBytes, Charsets.UTF_8))
            if (parsed.isEmpty()) throw IOException("Empty $PLIST_NAME")

            if (!root.exists() && !root.mkdirs() && !root.isDirectory) {
                throw IOException("Cannot create emoji cache directory")
            }
            val staging = File(root, ".staging-${UUID.randomUUID()}")
            if (!staging.mkdirs()) throw IOException("Cannot create staging directory")
            try {
                File(staging, PLIST_NAME).writeBytes(plistBytes)
                val writtenImages = HashSet<String>()
                val verified = HashMap<String, String>(parsed.size)
                for ((code, image) in parsed) {
                    if (!isSafeImageKey(image)) continue
                    val fileName = "$image@2x.png"
                    val bundlePath = "Emoticons.bundle/$fileName"
                    if (image !in writtenImages) {
                        val png = entries[bundlePath] ?: entries[fileName] ?: continue
                        if (!hasPngSignature(png)) continue
                        File(staging, fileName).writeBytes(png)
                        writtenImages.add(image)
                    }
                    verified[code] = image
                }
                if (verified.isEmpty()) throw IOException("No valid PNG icons in archive")
                File(staging, READY_MARKER).writeText("ok\n", Charsets.UTF_8)

                if (targetDir.exists()) targetDir.deleteRecursively()
                if (!staging.renameTo(targetDir)) {
                    loadUnpackedIndex(targetDir)?.let { return it }
                    throw IOException("Failed to activate emoji pack directory")
                }
                return verified
            } finally {
                if (staging.exists()) staging.deleteRecursively()
            }
        }

        internal fun extractZip(archive: ByteArray): Map<String, ByteArray> {
            val result = LinkedHashMap<String, ByteArray>()
            var entryCount = 0
            var totalBytes = 0
            val buffer = ByteArray(8192)
            ZipInputStream(ByteArrayInputStream(archive)).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ENTRIES) throw IOException("Too many ZIP entries")
                    val name = entry.name.orEmpty()
                    if (entry.isDirectory || name.isEmpty() || name.startsWith("__MACOSX/") ||
                        name.contains("/._") || name.startsWith("._") || name.contains("..")
                    ) {
                        zis.closeEntry()
                        continue
                    }
                    val out = ByteArrayOutputStream()
                    var entryBytes = 0
                    while (true) {
                        val read = zis.read(buffer)
                        if (read <= 0) break
                        entryBytes += read
                        totalBytes += read
                        if (entryBytes > MAX_SINGLE_ENTRY_BYTES || totalBytes > MAX_TOTAL_EXTRACTED_BYTES) {
                            throw IOException("ZIP entry exceeds safety limit")
                        }
                        out.write(buffer, 0, read)
                    }
                    result[name] = out.toByteArray()
                    zis.closeEntry()
                }
            }
            return result
        }

        /**
         * Parses the archive's XML `emoticon.plist` (`<dict><key>desc</key><string>...</string>
         * <key>image</key><string>...</string></dict>`) without touching external DTDs or Android APIs.
         */
        internal fun parseEmoticonPlist(xml: String): Map<String, String> {
            val result = LinkedHashMap<String, String>()
            // Match only leaf <dict> blocks (those containing no nested <dict> or </dict>).
            val dictPattern = Regex("<dict>((?:(?!</?dict>).)*)</dict>", RegexOption.DOT_MATCHES_ALL)
            val pairPattern = Regex("<key>\\s*([^<]+?)\\s*</key>\\s*<string>(.*?)</string>", RegexOption.DOT_MATCHES_ALL)
            for (dictMatch in dictPattern.findAll(xml)) {
                val body = dictMatch.groupValues[1]
                var image: String? = null
                val names = ArrayList<String>(2)
                for (pair in pairPattern.findAll(body)) {
                    val key = pair.groupValues[1].trim()
                    val value = unescapeXml(pair.groupValues[2].trim())
                    when (key) {
                        "image" -> if (isSafeImageKey(value)) image = value
                        "desc", "show_name" -> if (value.isNotEmpty()) names.add(value.lowercase())
                    }
                }
                val resolvedImage = image ?: continue
                for (code in names) {
                    if (code !in result) result[code] = resolvedImage
                }
            }
            return result
        }

        private fun unescapeXml(text: String): String =
            if (!text.contains('&')) text
            else text
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
                .replace("&quot;", "\"")
                .replace("&apos;", "'")

        private fun isSafeImageKey(value: String): Boolean {
            if (value.isEmpty() || value.length > 64) return false
            return value.all { c ->
                c in '0'..'9' || c in 'A'..'Z' || c in 'a'..'z' || c == '_' || c == '-'
            }
        }

        private fun hasPngSignature(bytes: ByteArray): Boolean {
            if (bytes.size < PNG_SIGNATURE.size) return false
            for (i in PNG_SIGNATURE.indices) {
                if (bytes[i] != PNG_SIGNATURE[i]) return false
            }
            return true
        }
    }
}

/** Shared singleton backing [DanmakuView] across episodes. */
internal object DanmakuEmojiPack {
    @Volatile private var cacheRoot: File? = null

    val store: DanmakuEmojiPackStore = DanmakuEmojiPackStore(rootDirProvider = { cacheRoot })

    fun prepareIfNeeded(context: Context) {
        if (cacheRoot == null) {
            cacheRoot = File(context.applicationContext.cacheDir, "hongguo_danmaku_emoji_v1")
        }
        store.prepareAsync()
    }

    fun imageName(normalizedCode: String): String? = store.imageName(normalizedCode)

    fun bitmap(imageName: String): Bitmap? = store.bitmap(imageName)

    fun addListener(listener: () -> Unit) = store.addListener(listener)

    fun removeListener(listener: () -> Unit) = store.removeListener(listener)
}
