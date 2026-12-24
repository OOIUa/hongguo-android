package com.hongguo.android

import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.Surface
import android.view.SurfaceView
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import java.io.IOException
import java.lang.ref.WeakReference
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.roundToInt

/** Only the current foreground feed can index these files. The two decoded sizes have separate byte budgets. */
internal class RecentFeedFrames(
    private val cacheDir: () -> File,
    private val hotLimit: Int = 8 * 1024 * 1024,
    private val thumbnailLimit: Int = 4 * 1024 * 1024,
    private val fileLimit: Long = 32L * 1024 * 1024,
) {
    internal class Frame(val bitmap: Bitmap, val placement: FeedFramePlacement, val episodeId: String)
    private class Entry(val fileId: Long, val thumbnail: Frame, val target: FrameEpisodeTarget) {
        var fileBytes = 0L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var files = FeedFrameFiles(cacheDir)
    private val entries = mutableStateMapOf<String, Entry>()
    private val order = LinkedHashSet<String>()
    private val hot = mutableStateMapOf<String, Frame>()
    private val hotOrder = LinkedHashSet<String>()
    private var hotBytes = 0L
    private var thumbnailBytes = 0L
    private var fileBytes = 0L
    private var nextFile = 0L
    private var generation = 0L

    fun find(card: DramaCard, history: LibraryEntry?, playingEpisodeId: String?): Frame? {
        val entry = entries[card.id] ?: return null
        val episode = entry.thumbnail.episodeId
        if ((playingEpisodeId != null && playingEpisodeId != episode) || !entry.target.matches(card, history)) return null
        return hot[card.id] ?: entry.thumbnail
    }

    private fun removeHot(cardId: String) {
        hotOrder.remove(cardId)
        hot.remove(cardId)?.let { hotBytes -= it.bitmap.allocationByteCount }
    }

    private fun keepHot(cardId: String, frame: Frame) {
        removeHot(cardId)
        hot[cardId] = frame
        hotOrder.add(cardId)
        hotBytes += frame.bitmap.allocationByteCount
        while (hotBytes > hotLimit && hotOrder.isNotEmpty()) removeHot(hotOrder.first())
    }

    fun forget(cardId: String) {
        val entry = entries.remove(cardId) ?: return
        order.remove(cardId)
        removeHot(cardId)
        thumbnailBytes -= entry.thumbnail.bitmap.allocationByteCount
        fileBytes -= entry.fileBytes
        files.delete(entry.fileId)
    }

    private fun trim() {
        while ((thumbnailBytes > thumbnailLimit || fileBytes > fileLimit) && order.isNotEmpty()) forget(order.first())
    }

    fun clear() {
        generation++
        scope.coroutineContext.cancelChildren()
        entries.clear()
        hot.clear()
        order.clear()
        hotOrder.clear()
        hotBytes = 0
        thumbnailBytes = 0
        fileBytes = 0
        files.deleteSession()
        files = FeedFrameFiles(cacheDir)
    }

    fun close() {
        clear()
        scope.cancel()
    }

    suspend fun warm(cardIds: List<String>) {
        val session = files
        for (id in cardIds) {
            val entry = entries[id] ?: continue
            if (hot[id] != null || entry.fileBytes == 0L) continue
            val bitmap = withContext(feedFrameIo) { session.read(entry.fileId) } ?: continue
            if (entries[id] !== entry) continue
            keepHot(id, Frame(bitmap, entry.thumbnail.placement, entry.thumbnail.episodeId))
        }
    }

    internal fun rememberFrame(cardId: String, frame: Frame, detail: DramaDetail?, history: LibraryEntry?) {
        val bitmap = frame.bitmap
        val scale = minOf(1f, 80f / maxOf(bitmap.width, bitmap.height))
        val small = Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
        forget(cardId)
        val entry = Entry(++nextFile, Frame(small, frame.placement, frame.episodeId),
            FrameEpisodeTarget(frame.episodeId, detail, history))
        entries[cardId] = entry
        order.add(cardId)
        thumbnailBytes += small.allocationByteCount
        keepHot(cardId, frame)
        trim()
        if (entries[cardId] === entry) write(cardId, entry.fileId, WeakReference(bitmap))
    }

    private fun write(cardId: String, fileId: Long, bitmap: WeakReference<Bitmap>) {
        val session = files
        scope.launch {
            // Jobs waiting behind slow storage do not retain an unbounded queue of captured bitmaps.
            val bytes = withContext(feedFrameIo) { bitmap.get()?.let { session.write(fileId, it) } ?: 0L }
            val entry = entries[cardId]?.takeIf { it.fileId == fileId } ?: return@launch
            entry.fileBytes = bytes
            fileBytes += bytes
            trim()
        }
    }

    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    suspend fun capture(
        handoff: ImmersivePlaybackHandoff, player: ExoPlayer, cardId: String, episodeId: String,
        detail: DramaDetail?, history: LibraryEntry?, framing: FeedFraming,
    ) {
        val activeGeneration = generation
        val mediaId = player.currentMediaItem?.mediaId ?: return
        // A decoder may report its first frame just before the surface buffer can be copied.
        repeat(4) { attempt ->
            if (attempt > 0) delay(32L * attempt)
            if (activeGeneration != generation || player.playerError != null || player.currentMediaItem?.mediaId != mediaId) return
            val view = handoff.renderedView(cardId, player) ?: return@repeat
            val surface = view.videoSurfaceView as? SurfaceView ?: return@repeat
            if (!surface.isAttachedToWindow || !surface.holder.surface.isValid || view.width <= 0 || view.height <= 0) return@repeat
            // Wait for the shared PlayerView to leave the episode screen and adopt the feed's actual bounds.
            val viewport = handoff.surfaceViewport ?: return@repeat
            if (handoff.feedOffsetY == null || view.width != viewport.width.roundToInt() ||
                view.height != viewport.height.roundToInt()) return@repeat
            val size = player.videoSize
            val source = IntSize(size.displayWidth, size.height)
            if (source.width <= 0 || source.height <= 0) return@repeat
            val placement = FeedFramePlacement.measured(view, surface, source)
            val allowZoom = view.resources.configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
            if (!placement.matchesFeed(allowZoom, framing)) return@repeat
            val bitmap = copyVideoFrame(surface.holder.surface, surface.width, surface.height, maxEdge = 640) ?: return@repeat
            if (activeGeneration != generation || handoff.renderedView(cardId, player) !== view ||
                view.videoSurfaceView !== surface ||
                player.currentMediaItem?.mediaId != mediaId || player.playerError != null) {
                bitmap.recycle()
                return
            }
            if (handoff.feedOffsetY == null || handoff.surfaceViewport != viewport || player.videoSize != size) {
                bitmap.recycle()
                return@repeat
            }
            rememberFrame(cardId, Frame(bitmap, placement, episodeId), detail, history)
            return
        }
    }
}

/** Compact proof of which episode a history entry selects; the frame index never retains full catalogues. */
private class FrameEpisodeTarget(private val id: String, detail: DramaDetail?, history: LibraryEntry?) {
    private data class History(val id: String, val index: Int, val completed: Boolean)
    private fun selection(entry: LibraryEntry?) = entry?.let { History(it.episodeId, it.episodeIndex, it.completed) }
    private val initial = selection(history)
    private val firstId: String?
    private val currentIndex: Int?
    private val preceding: Pair<String, Int>?
    private val last: Boolean
    private val initialMatches: Boolean

    init {
        val episodes = detail?.episodes
        val index = episodes?.indexOfFirst { it.id == id } ?: -1
        firstId = episodes?.firstOrNull()?.id
        currentIndex = episodes?.getOrNull(index)?.index
        preceding = episodes?.getOrNull(index - 1)?.let { it.id to it.index }
        last = index >= 0 && index == episodes?.lastIndex
        initialMatches = if (detail != null) index >= 0 && previewEpisode(detail, history).id == id
        else history == null || history.completed || history.episodeId.isBlank() || history.episodeId == id
    }

    fun matches(card: DramaCard, history: LibraryEntry?): Boolean {
        if (history == null) return (firstId ?: card.firstEpisodeVid).let { it == id || (it.isBlank() && initial == null) }
        if (selection(history) == initial && initialMatches) return true
        fun matchesEpisode(candidateId: String?, candidateIndex: Int?) =
            if (history.episodeId.isNotBlank()) history.episodeId == candidateId else history.episodeIndex == candidateIndex
        return if (!history.completed) matchesEpisode(id, currentIndex)
        else (last && matchesEpisode(id, currentIndex)) || matchesEpisode(preceding?.first, preceding?.second)
    }
}

// All writes, decodes, evictions and session cleanup run on this same lane, including writes finishing during ON_STOP.
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
private val feedFrameIo = Dispatchers.IO.limitedParallelism(1)
private val feedFileCleanup = CoroutineScope(SupervisorJob() + feedFrameIo)

private class FeedFrameFiles(private val cacheDir: () -> File) {
    companion object {
        private val processPrefix = UUID.randomUUID().toString() + "-"
        private val checkedRoots = mutableSetOf<File>()
    }

    private val sessionName = processPrefix + UUID.randomUUID()
    private var directory: File? = null

    init {
        feedFileCleanup.launch {
            val root = File(cacheDir(), "feed-return-frames")
            if (checkedRoots.add(root)) root.listFiles()?.filterNot { it.name.startsWith(processPrefix) }
                ?.forEach { it.deleteRecursively() }
        }
    }

    fun write(id: Long, bitmap: Bitmap): Long {
        val dir = directory ?: File(File(cacheDir(), "feed-return-frames"), sessionName).also { directory = it }
        val file = File(dir, "$id.jpg")
        return try {
            if (!dir.isDirectory && !dir.mkdirs()) return 0
            val saved = file.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 88, it) }
            if (saved) file.length() else { file.delete(); 0L }
        } catch (_: IOException) {
            file.delete()
            0L
        }
    }

    fun read(id: Long): Bitmap? = directory?.let { BitmapFactory.decodeFile(File(it, "$id.jpg").path) }
    fun delete(id: Long) {
        feedFileCleanup.launch { directory?.let { File(it, "$id.jpg").delete() } }
    }
    fun deleteSession() {
        feedFileCleanup.launch { directory?.deleteRecursively() }
    }
}

/** Keep the full source ratio even when PixelCopy downsamples a cropped SurfaceView. */
internal class FeedFramePlacement(
    private val playerSize: IntSize,
    private val video: IntRect,
    private val source: IntSize = video.size,
) {
    fun matchesFeed(allowZoom: Boolean, framing: FeedFraming = FeedFraming.AUTO): Boolean =
        matches(expectedBounds(playerSize, allowZoom, framing))

    fun inPage(pageSize: IntSize, allowZoom: Boolean, framing: FeedFraming = FeedFraming.AUTO): IntRect {
        val expected = expectedBounds(pageSize, allowZoom, framing)
        return if (pageSize == playerSize && matches(expected)) video else expected
    }

    // Native layout and pixel-aspect correction can round an edge by one pixel.
    private fun matches(expected: IntRect) = abs(video.left - expected.left) <= 1 &&
        abs(video.top - expected.top) <= 1 && abs(video.right - expected.right) <= 1 &&
        abs(video.bottom - expected.bottom) <= 1

    private fun expectedBounds(target: IntSize, allowZoom: Boolean, framing: FeedFraming): IntRect {
        val zoom = feedAspectMode(source.width, source.height, target.width, target.height, framing, allowZoom) == PlayerAspectMode.ZOOM
        val ratio = source.width.toFloat() / source.height
        val difference = ratio / (target.width.toFloat() / target.height) - 1f
        // Match Media3's AspectRatioFrameLayout, including its 1% tolerance and pixel truncation.
        val size = when {
            abs(difference) <= 0.01f -> target
            (difference > 0f) == zoom -> IntSize((target.height * ratio).toInt(), target.height)
            else -> IntSize(target.width, (target.width / ratio).toInt())
        }
        return IntRect(IntOffset((target.width - size.width) / 2, (target.height - size.height) / 2), size)
    }

    companion object {
        fun measured(player: View, surface: View, source: IntSize): FeedFramePlacement {
            val playerOrigin = IntArray(2).also(player::getLocationInWindow)
            val surfaceOrigin = IntArray(2).also(surface::getLocationInWindow)
            val offset = IntOffset(surfaceOrigin[0] - playerOrigin[0], surfaceOrigin[1] - playerOrigin[1])
            return FeedFramePlacement(IntSize(player.width, player.height), IntRect(offset, IntSize(surface.width, surface.height)), source)
        }
    }
}

@Composable
internal fun ReturnFeedFrame(
    frame: RecentFeedFrames.Frame, allowZoom: Boolean, modifier: Modifier, framing: FeedFraming,
) {
    val bitmap = remember(frame) { frame.bitmap.asImageBitmap() }
    Canvas(modifier) {
        if (size.isEmpty()) return@Canvas
        val video = frame.placement.inPage(IntSize(size.width.roundToInt(), size.height.roundToInt()), allowZoom, framing)
        drawImage(bitmap, dstOffset = video.topLeft, dstSize = video.size)
    }
}

private val mainHandler = Handler(Looper.getMainLooper())

internal suspend fun copyVideoFrame(surface: Surface, width: Int, height: Int, maxEdge: Int): Bitmap? {
    if (width <= 0 || height <= 0) return null
    val scale = minOf(1f, maxEdge.toFloat() / maxOf(width, height))
    val bitmap = Bitmap.createBitmap((width * scale).roundToInt().coerceAtLeast(1),
        (height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    return suspendCancellableCoroutine { continuation ->
        try {
            PixelCopy.request(surface, bitmap, { result ->
                if (result == PixelCopy.SUCCESS && continuation.isActive) continuation.resume(bitmap)
                else {
                    bitmap.recycle()
                    if (continuation.isActive) continuation.resume(null)
                }
            }, mainHandler)
        } catch (_: IllegalArgumentException) {
            // The platform can destroy the Surface between the validity check and the request.
            bitmap.recycle()
            continuation.resume(null)
        }
    }
}
