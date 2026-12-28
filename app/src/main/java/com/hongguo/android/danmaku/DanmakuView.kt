// SPDX-License-Identifier: GPL-3.0-only
// Ported from hongguoTV (HGPlayer) app/src/main/kotlin/com/hongguotv/nativeapp/DanmakuView.kt.
package com.hongguo.android.danmaku

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import androidx.core.graphics.PathParser
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.round
import kotlin.random.Random

/** Shuffle each round so sparse comments spread across the band without forming a staircase. */
internal class DanmakuTracks(private val random: Random = Random.Default) {
    private var order = IntArray(0)
    private var cursor = 0

    fun pick(count: Int, available: (Int) -> Boolean): Int? {
        if (order.size != count) {
            order = IntArray(count) { it }
            cursor = count
        }
        if (cursor == count) {
            order.shuffle(random)
            cursor = 0
        }
        // Leave occupied tracks in the pool, so they get priority as soon as they clear.
        for (index in cursor until count) {
            val track = order[index]
            if (!available(track)) continue
            order[index] = order[cursor]
            order[cursor++] = track
            return track
        }
        // All unused tracks are occupied. Reuse a free track rather than dropping the comment.
        for (index in 0 until cursor) if (available(order[index])) return order[index]
        return null
    }
}

/**
 * Lightweight rolling-comment overlay with a smooth VSync-driven render clock and per-item
 * bitmap caching. The render clock advances monotonically from [System.nanoTime] at the player's
 * playback speed and softly locks onto ExoPlayer's position, eliminating AudioTrack polling
 * jitter and skipped frames on 60/90/120Hz displays.
 */
internal class DanmakuView(
    context: Context,
    textSizeSp: Float = 18f,
    crossMs: Long = 9_000L,
    private val emojiPack: DanmakuEmojiPackStore = DanmakuEmojiPack.store,
) : View(context) {
    private data class OutlineSpan(val start: Int, val end: Int, val offsetX: Float)

    private sealed class Run {
        abstract val width: Float
        data class Text(
            val text: String,
            override val width: Float,
            val outlineSpans: List<OutlineSpan>,
        ) : Run()
        data class Icon(val imageName: String, val fallback: String, override val width: Float) : Run()
    }

    /** 一枚徽章的排版尺寸：测量（碰撞宽度）与绘制共用，避免两处各算一遍。 */
    private class BadgeMetrics(val width: Float, val height: Float, val iconSize: Float)

    /**
     * [anchorMs] is when this comment crossed the right edge (Double for sub-millisecond
     * continuity across speed/size changes). [bitmap] holds the pre-rasterized text, outline/shadow,
     * inline emoji icons and optional like badge so [onDraw] blits a single texture per comment.
     */
    private class Active(
        val danmaku: DisplayDanmaku,
        val text: String,
        val runs: List<Run>,
        val textWidth: Float,
        val width: Float,
        val badge: String?,
        val badgeLayout: BadgeMetrics?,
        var track: Int,
        var anchorMs: Double,
        var bitmap: Bitmap? = null,
        var padLeft: Float = 0f,
        var padTop: Float = 0f,
        var bitmapAttempted: Boolean = false,
    ) {
        fun recycleBitmap() {
            val bmp = bitmap
            if (bmp != null) {
                bitmap = null
                if (!bmp.isRecycled) bmp.recycle()
            }
            bitmapAttempted = false
        }
    }

    private val active = ArrayList<Active>()
    var loader: DanmakuLoader? = null
        private set
    private var positionProvider: () -> Long = { 0L }
    private var playingProvider: () -> Boolean = { true }
    private var speedProvider: () -> Float = { 1f }
    private var needMore: (Long) -> Unit = {}
    private var lastPumpAt = 0L
    private val trackPicker = DanmakuTracks()
    private var displayedTimeline: DanmakuTimeline? = null
    private var lastEmit = -1L
    private var playbackStartMs = 0L
    private var mergeDuplicates = true
    private var renderPosMs = 0.0
    private var renderPosInitialized = false
    private var lastFrameNanos = 0L
    private var bitmapsBuiltThisFrame = 0
    private var running = false
    private var dirty = false
    private var pxPerMs = 0f
    private var tracks = 1
    /** Height of one comment line in px; also the vertical pitch between tracks. */
    private var lineHeight = 0f
    private var laidOutWidth = -1
    private var laidOutHeight = -1
    /**
     * 用户设定的那一块高度（px）。视图本身会多给半行左右的高度用来越界绘制，
     * 但算行数时只认这块带子，所以行距固定、最后一行可以稍微顶出去。
     */
    private var bandHeightPx = 0f
    // Danmaku stay independent of the system font size: 18 here means 18dp, not 18sp, so a phone
    // with a huge reading font does not get two giant comments per screen.
    private val baseTextSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, textSizeSp, resources.displayMetrics)
    private val baseCrossMs = crossMs
    private var currentCrossMs = crossMs
    /** Comments hitting a blocked word are dropped before track allocation. */
    private var blocked: (String) -> Boolean = { false }
    /** 同轨前后间距，随「密度」档位变化。 */
    private var gapPx = 24 * resources.displayMetrics.density
    /** 行距系数，随「密度」档位变化。 */
    private var linePitch = 1.12f
    private var userAlpha = 255
    private var effect = DanmakuPrefs.EFFECT_DEFAULT

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = baseTextSize
    }
    /** Outline pass for 黑边; kept separate so the glyphs stay solid white. */
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        textSize = baseTextSize
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    /** 高赞弹幕点赞数：小一号的白字，与描边图标并排。 */
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = baseTextSize * BADGE_TEXT_SCALE
    }
    /** 点赞数外框：白色描边圆角矩形，内部完全透明（不填充）。 */
    private val badgeBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    /** 黑边/阴影模式下垫在外框和图标后面的深色轮廓：与正文一致的一圈，而不是向下的浮雕。 */
    private val badgeShadePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density
    }
    /** 黑边模式下数字的描边 pass。 */
    private val badgeOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        textSize = baseTextSize * BADGE_TEXT_SCALE
    }
    /**
     * 徽章的所有尺寸都以正文字号为基准等比缩放：正文 18dp 时 1 个基准单位 = 1dp。
     * 边框 1、圆角 3、横向内边距 4、纵向 1.5、图标间距 2、与文字间隔 6、深色轮廓 0.5。
     */
    private fun badgeDim(units: Float) = paint.textSize * units / BASE_FONT_DP

    private fun badgeMetrics(badge: String): BadgeMetrics {
        val height = paint.textSize * BADGE_HEIGHT
        val iconSize = height * BADGE_ICON_RATIO
        return BadgeMetrics(
            width = badgeDim(BADGE_H_PAD) * 2 + iconSize + badgeDim(BADGE_ICON_GAP) +
                badgeTextPaint.measureText(badge),
            height = height,
            iconSize = iconSize,
        )
    }

    /** Material Icons thumb_up 空心描边版（Apache-2.0）：白线勾出拇指，内部透明。 */
    private val likePath = PathParser.createPathFromPathData(
        "M9,21h9c0.83,0 1.54,-0.5 1.84,-1.22l3.02,-7.05c0.09,-0.23 0.14,-0.47 0.14,-0.73v-2c0,-1.1 " +
            "-0.9,-2 -2,-2h-6.31l0.95,-4.57 0.03,-0.32c0,-0.41 -0.17,-0.79 -0.44,-1.06L14.17,1 7.58,7.59" +
            "C7.22,7.95 7,8.45 7,9v10c0,1.1 0.9,2 2,2zM9,9l4.34,-4.34L12,10h9v2l-3,7H9V9zM1,9h4v12H1z",
    )
    private val likeMatrix = Matrix()
    private val likeScaledPath = Path()
    private var likeScaledSize = -1f
    private val likeFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    /** 图标的深色轮廓：与正文黑边同款（描边一半在外，看起来才均匀）。 */
    private val likeStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    /** 绘制时复用，避免每帧每个徽章都新建矩形。 */
    private val badgeRect = RectF()
    /** 官方 CDN 表情图画笔：线性过滤，不描边。 */
    private val emojiBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    /** 绘制官方表情图时复用的目标矩形，避免每帧分配。 */
    private val emojiDstRect = RectF()
    /** 预渲染弹幕位图绘制画笔：双线性滤波保证高刷亚像素横移丝滑，不透明度直控无需重绘位图。 */
    private val bitmapDrawPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    private val emojiPackListener: () -> Unit = {
        post {
            if (running && active.isNotEmpty()) {
                reseat(currentRenderPos(), remeasure = true)
                invalidate()
            }
        }
    }

    private fun emojiIconSize(): Float = paint.textSize * EMOJI_ICON_SCALE
    private fun emojiIconPad(): Float = (paint.textSize * EMOJI_ICON_PAD).coerceAtLeast(1f)

    private fun ensureLikePathScale(size: Float) {
        if (likeScaledSize == size) return
        val path = likePath ?: return
        likeMatrix.setScale(size / 24f, size / 24f)
        likeScaledPath.set(path)
        likeScaledPath.transform(likeMatrix)
        likeScaledSize = size
    }

    private fun precomputeOutlineSpans(text: String): List<OutlineSpan> {
        val ranges = DanmakuEmoji.emojiRanges(text)
        if (ranges.isEmpty()) return listOf(OutlineSpan(0, text.length, 0f))
        val spans = ArrayList<OutlineSpan>(ranges.size + 1)
        var from = 0
        for (range in ranges) {
            if (from < range.first) {
                spans.add(OutlineSpan(from, range.first, paint.measureText(text, 0, from)))
            }
            from = range.last + 1
        }
        if (from < text.length) {
            spans.add(OutlineSpan(from, text.length, paint.measureText(text, 0, from)))
        }
        return spans
    }

    /** 将弹幕拆成文本段与官方 CDN 表情图段，并按当前字号一次性量好每段宽度与描边分段。 */
    private fun buildRuns(rawText: String): Pair<List<Run>, Float> {
        val segments = DanmakuEmoji.tokenize(rawText) { emojiPack.imageName(it) }
        if (segments.isEmpty()) return emptyList<Run>() to 0f
        val iconSlot = emojiIconSize() + emojiIconPad() * 2f
        val runs = ArrayList<Run>(segments.size)
        var total = 0f
        for (segment in segments) {
            when (segment) {
                is DanmakuEmoji.Segment.Text -> {
                    val w = paint.measureText(segment.text)
                    runs.add(Run.Text(segment.text, w, precomputeOutlineSpans(segment.text)))
                    total += w
                }
                is DanmakuEmoji.Segment.Icon -> {
                    if (emojiPack.bitmap(segment.imageName) != null) {
                        runs.add(Run.Icon(segment.imageName, DanmakuEmoji.display("[${segment.code}]"), iconSlot))
                        total += iconSlot
                    } else {
                        val fallback = DanmakuEmoji.display("[${segment.code}]")
                        val w = paint.measureText(fallback)
                        runs.add(Run.Text(fallback, w, precomputeOutlineSpans(fallback)))
                        total += w
                    }
                }
            }
        }
        return runs to total
    }

    init {
        isFocusable = false
        visibility = GONE
    }

    private fun configureStylePaints(alpha: Int) {
        paint.alpha = alpha
        if (effect == DanmakuPrefs.EFFECT_SHADOW) {
            paint.setShadowLayer(paint.textSize / 6f, 0f, 0f, Color.argb(alpha, 0, 0, 0))
        } else {
            paint.clearShadowLayer()
        }
        outlinePaint.alpha = alpha
        badgeTextPaint.alpha = alpha
        badgeBorderPaint.alpha = alpha
        badgeOutlinePaint.alpha = alpha
        badgeShadePaint.alpha = if (effect == DanmakuPrefs.EFFECT_STROKE) {
            alpha
        } else {
            (alpha * 0.45f).toInt().coerceIn(0, 255)
        }
        likeStrokePaint.alpha = when (effect) {
            DanmakuPrefs.EFFECT_STROKE -> alpha
            DanmakuPrefs.EFFECT_SHADOW -> (alpha * 0.45f).toInt().coerceIn(0, 255)
            else -> 0
        }
        likeFillPaint.alpha = alpha
        emojiBitmapPaint.alpha = alpha
        if (effect == DanmakuPrefs.EFFECT_SHADOW) {
            badgeTextPaint.setShadowLayer(
                badgeTextPaint.textSize / 6f, 0f, 0f,
                Color.argb(alpha, 0, 0, 0),
            )
        } else {
            badgeTextPaint.clearShadowLayer()
        }
    }

    private fun buildItemBitmap(item: Active) {
        item.recycleBitmap()
        if (active.size > MAX_CACHED_BITMAPS) return
        val metrics = paint.fontMetrics
        val centerOffset = (metrics.ascent + metrics.descent) / 2f
        val iconSize = emojiIconSize()
        val badgeHalfH = (item.badgeLayout?.height ?: 0f) / 2f
        val strokePad = maxOf(outlinePaint.strokeWidth, badgeShadePaint.strokeWidth) + 2f
        val shadowPad = if (effect == DanmakuPrefs.EFFECT_SHADOW) paint.textSize / 3f + 4f else 0f
        val pad = ceil(maxOf(strokePad, shadowPad))
        val minY = minOf(metrics.top, centerOffset - iconSize / 2f, centerOffset - badgeHalfH)
        val maxY = maxOf(metrics.bottom, centerOffset + iconSize / 2f, centerOffset + badgeHalfH)
        val bmpWidth = ceil(item.width + pad * 2f).toInt()
        val bmpHeight = ceil(maxY - minY + pad * 2f).toInt()
        if (bmpWidth <= 0 || bmpHeight <= 0 || bmpWidth > MAX_BITMAP_WIDTH || bmpHeight > MAX_BITMAP_HEIGHT) return
        val bmp = try {
            Bitmap.createBitmap(bmpWidth, bmpHeight, Bitmap.Config.ARGB_8888)
        } catch (_: Throwable) {
            return
        }
        val padLeft = pad
        val padTop = ceil(-minY + pad)
        configureStylePaints(255)
        val offscreen = Canvas(bmp)
        drawItemDirect(offscreen, item, padLeft, padTop)
        item.bitmap = bmp
        item.padLeft = padLeft
        item.padTop = padTop
    }

    private fun buildItemBitmapWithinBudget(item: Active) {
        if (item.bitmap != null || item.bitmapAttempted) return
        if (bitmapsBuiltThisFrame >= MAX_BITMAPS_PER_FRAME) return
        if (active.size > MAX_CACHED_BITMAPS) return
        buildItemBitmap(item)
        item.bitmapAttempted = true
        bitmapsBuiltThisFrame++
    }

    private fun rebuildAllBitmaps() {
        bitmapsBuiltThisFrame = 0
        for (i in 0 until active.size) {
            val item = active[i]
            item.recycleBitmap()
            buildItemBitmapWithinBudget(item)
        }
    }

    private fun clearActive() {
        for (i in 0 until active.size) active[i].recycleBitmap()
        active.clear()
    }

    /**
     * Applies the user's rendering preferences. Font, speed, opacity, effect and density updates
     * all keep flying comments smoothly anchored at their exact on-screen position.
     */
    fun applyPrefs(
        opacityPct: Int,
        font: Int,
        speed: Int,
        effect: Int,
        density: Int = DanmakuPrefs.DENSITY_DEFAULT,
        mergeDuplicates: Boolean = true,
    ) {
        val oldTextSize = paint.textSize
        val oldEffect = this.effect
        val oldCrossMs = currentCrossMs

        userAlpha = DanmakuPrefs.opacity(opacityPct) * 255 / 100
        bitmapDrawPaint.alpha = userAlpha
        paint.textSize = baseTextSize * DanmakuPrefs.fontScale(font)
        this.effect = DanmakuPrefs.effect(effect)

        outlinePaint.textSize = paint.textSize
        outlinePaint.strokeWidth = (paint.textSize / 14f).coerceAtLeast(1f)
        badgeTextPaint.textSize = paint.textSize * BADGE_TEXT_SCALE
        badgeOutlinePaint.textSize = badgeTextPaint.textSize
        badgeOutlinePaint.strokeWidth = (badgeTextPaint.textSize / 14f).coerceAtLeast(1f)
        badgeBorderPaint.strokeWidth = badgeDim(BADGE_STROKE)
        badgeShadePaint.strokeWidth = badgeDim(BADGE_STROKE + BADGE_RIM * 2)
        likeStrokePaint.strokeWidth = badgeDim(BADGE_RIM * 2)
        ensureLikePathScale(paint.textSize * BADGE_HEIGHT * BADGE_ICON_RATIO)
        configureStylePaints(255)

        val newCrossMs = (baseCrossMs * DanmakuPrefs.speedScale(speed)).toLong().coerceAtLeast(1)
        val newLinePitch = DanmakuPrefs.densityLinePitch(density)
        val newGapPx = DanmakuPrefs.densityGapDp(density) * resources.displayMetrics.density
        val sizeChanged = paint.textSize != oldTextSize
        val effectChanged = this.effect != oldEffect
        val speedChanged = newCrossMs != oldCrossMs
        val densityChanged = newLinePitch != linePitch || newGapPx != gapPx
        val mergeChanged = this.mergeDuplicates != mergeDuplicates
        this.mergeDuplicates = mergeDuplicates

        if (speedChanged && active.isNotEmpty() && width > 0 && oldCrossMs > 0) {
            val pos = currentRenderPos()
            val ratio = newCrossMs.toDouble() / oldCrossMs.toDouble()
            for (i in 0 until active.size) {
                val item = active[i]
                item.anchorMs = pos - (pos - item.anchorMs) * ratio
            }
        }
        currentCrossMs = newCrossMs
        linePitch = newLinePitch
        gapPx = newGapPx
        relayout()

        when {
            mergeChanged -> replayVisibleComments()
            sizeChanged -> reseat(currentRenderPos(), remeasure = true)
            effectChanged -> rebuildAllBitmaps()
            densityChanged && active.isNotEmpty() -> reseat(currentRenderPos(), remeasure = false)
        }
        invalidate()
    }

    /** Reproject the buffered interval immediately, including while paused. Never replay a pre-seek row. */
    private fun replayVisibleComments() {
        val source = loader?.timeline ?: return
        val from = minOf(lastEmit - currentCrossMs, active.minOfOrNull { it.danmaku.original.offsetMs } ?: lastEmit)
            .coerceAtLeast(playbackStartMs)
        clearActive()
        displayedTimeline = source
        bitmapsBuiltThisFrame = 0
        for (item in source.between(from, lastEmit, mergeDuplicates)) {
            emit(item, item.original.offsetMs.toDouble())
        }
        dirty = true
    }

    /** 重排屏上弹幕：可选按当前字号重新量宽度，然后按从右到左的顺序重新找轨道。 */
    private fun reseat(position: Double, remeasure: Boolean) {
        val carried = ArrayList(active)
        active.clear()
        val kept = ArrayList<Active>(carried.size)
        for (i in 0 until carried.size) {
            val item = carried[i]
            val progress = (position - item.anchorMs) / currentCrossMs.toDouble()
            if (progress < 0.0 || progress >= 1.0) {
                item.recycleBitmap()
                continue
            }
            val next = if (remeasure) {
                item.recycleBitmap()
                val (runs, textWidth) = buildRuns(item.danmaku.text)
                val badgeLayout = item.badge?.let(::badgeMetrics)
                Active(
                    danmaku = item.danmaku,
                    text = item.text,
                    runs = runs,
                    textWidth = textWidth,
                    width = textWidth + badgeTotalWidth(badgeLayout),
                    badge = item.badge,
                    badgeLayout = badgeLayout,
                    track = item.track,
                    anchorMs = position - progress * currentCrossMs.toDouble(),
                )
            } else {
                item.anchorMs = position - progress * currentCrossMs.toDouble()
                item
            }
            kept.add(next)
        }
        kept.sortByDescending { x(it, position) }
        bitmapsBuiltThisFrame = 0
        for (i in 0 until kept.size) {
            val item = kept[i]
            fun available(candidate: Int) = active.none { it.track == candidate && overlaps(it, item, position) }
            val track = item.track.takeIf { it < tracks && available(it) } ?: trackPicker.pick(tracks, ::available)
            if (track != null) {
                item.track = track
                active.add(item)
                if (item.bitmap == null) buildItemBitmapWithinBudget(item)
            } else {
                item.recycleBitmap()
            }
        }
        lastEmit = position.toLong()
        dirty = true
    }

    private fun relayout() {
        laidOutWidth = width
        laidOutHeight = height
        if (width <= 0 || height <= 0 || currentCrossMs <= 0) return
        pxPerMs = width.toFloat() / currentCrossMs
        val metrics = paint.fontMetrics
        val ink = (metrics.descent - metrics.ascent).coerceAtLeast(1f)
        lineHeight = ink * linePitch
        val band = if (bandHeightPx > 0f) minOf(bandHeightPx, height.toFloat()) else height.toFloat()
        tracks = round(band / lineHeight + TRACK_ROUND_BIAS).toInt().coerceAtLeast(1)
    }

    /** 告知视图“用户选的那块带子有多高”，视图自身高度可以比它多一点用于越界绘制。 */
    fun setBandHeight(px: Float) {
        if (bandHeightPx == px) return
        bandHeightPx = px
        relayout()
        invalidate()
    }

    /**
     * [position] reports playback milliseconds; [isPlaying] freezes the smooth clock while paused
     * or buffering; [playbackSpeed] matches variable playback rates; [needMore] is raised on the
     * UI thread about once a second while playback advances.
     */
    fun bind(
        loader: DanmakuLoader,
        position: () -> Long,
        needMore: (Long) -> Unit = {},
        isPlaying: () -> Boolean = { true },
        playbackSpeed: () -> Float = { 1f },
    ) {
        unbind()
        this.loader = loader
        positionProvider = position
        playingProvider = isPlaying
        speedProvider = playbackSpeed
        this.needMore = needMore
        val start = position().coerceAtLeast(0L)
        playbackStartMs = start
        lastEmit = start
        renderPosMs = start.toDouble()
        renderPosInitialized = true
        lastFrameNanos = 0L
        lastPumpAt = 0L
        running = true
        visibility = VISIBLE
        emojiPack.addListener(emojiPackListener)
        if (emojiPack === DanmakuEmojiPack.store) {
            DanmakuEmojiPack.prepareIfNeeded(context)
        } else {
            emojiPack.prepareAsync()
        }
        postOnAnimation(frame)
    }

    fun setBlockedFilter(filter: (String) -> Boolean) {
        blocked = filter
        var removed = false
        for (i in active.size - 1 downTo 0) {
            if (blocked(active[i].text)) {
                active[i].recycleBitmap()
                active.removeAt(i)
                removed = true
            }
        }
        if (removed) {
            dirty = true
            invalidate()
        }
    }

    fun unbind() {
        running = false
        removeCallbacks(frame)
        emojiPack.removeListener(emojiPackListener)
        loader = null
        displayedTimeline = null
        needMore = {}
        playingProvider = { true }
        speedProvider = { 1f }
        clearActive()
        lastEmit = -1L
        renderPosMs = 0.0
        renderPosInitialized = false
        lastFrameNanos = 0L
        visibility = GONE
    }

    override fun onDetachedFromWindow() {
        running = false
        removeCallbacks(frame)
        emojiPack.removeListener(emojiPackListener)
        clearActive()
        super.onDetachedFromWindow()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        // AndroidView may temporarily detach without a new bind (e.g. a retained pager page).
        if (!running && loader != null) {
            running = true
            displayedTimeline = null
            lastFrameNanos = 0L
            emojiPack.addListener(emojiPackListener)
            postOnAnimation(frame)
        }
    }

    /** Playback jumped; comments on screen belong to the old position. */
    fun seekTo(positionMs: Long) {
        clearActive()
        val pos = positionMs.coerceAtLeast(0L)
        playbackStartMs = pos
        lastEmit = pos
        renderPosMs = pos.toDouble()
        renderPosInitialized = true
        lastFrameNanos = 0L
        dirty = true
        invalidate()
    }

    /**
     * Orientation change (or any resize) keeps the comments already on screen: each one resumes
     * at the same share of its crossing time in the new width, and is re-seated into a free track
     * for the new height. Only comments that would overlap every track are dropped.
     */
    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        val hasCarried = oldw > 0 && oldh > 0 && active.isNotEmpty()
        val position = if (hasCarried) currentRenderPos() else 0.0
        relayout()
        if (hasCarried) {
            reseat(position, remeasure = false)
        } else {
            clearActive()
        }
        invalidate()
    }

    /** Two comments collide on a track when their text boxes (plus a gap) intersect. */
    private fun overlaps(first: Active, second: Active, position: Double): Boolean {
        val firstLeft = x(first, position)
        val secondLeft = x(second, position)
        return firstLeft < secondLeft + second.width + gapPx && secondLeft < firstLeft + first.width + gapPx
    }

    private val frame = object : Runnable {
        override fun run() {
            if (!running) return
            step()
            postOnAnimation(this)
        }
    }

    private fun currentRenderPos(): Double =
        if (renderPosInitialized) renderPosMs else positionProvider().coerceAtLeast(0L).toDouble()

    private fun x(item: Active, position: Double): Float =
        (width.toDouble() - (position - item.anchorMs) * pxPerMs.toDouble()).toFloat()

    private fun step() {
        val loader = loader ?: return
        if (width == 0) return
        if (width != laidOutWidth || height != laidOutHeight) relayout()
        bitmapsBuiltThisFrame = 0

        val playerPos = positionProvider().coerceAtLeast(0L)
        val playing = playingProvider()
        val nowNanos = System.nanoTime()

        if (!renderPosInitialized) {
            renderPosMs = playerPos.toDouble()
            renderPosInitialized = true
            lastEmit = playerPos
            lastFrameNanos = if (playing) nowNanos else 0L
        }

        // Detect seeks (backward or large forward jumps) against the smooth render clock.
        if (playerPos < lastEmit - SEEK_TOLERANCE_MS ||
            playerPos - lastEmit > SEEK_FORWARD_MS ||
            abs(playerPos.toDouble() - renderPosMs) > HARD_SYNC_DRIFT_MS
        ) {
            val isSeek = playerPos < lastEmit - SEEK_TOLERANCE_MS || playerPos - lastEmit > SEEK_FORWARD_MS
            if (isSeek) {
                clearActive()
                playbackStartMs = playerPos
                lastEmit = playerPos
            }
            renderPosMs = playerPos.toDouble()
            lastFrameNanos = if (playing) nowNanos else 0L
            dirty = true
        } else if (playing) {
            if (lastFrameNanos > 0L) {
                val dtMs = ((nowNanos - lastFrameNanos).coerceIn(0L, MAX_FRAME_DT_NANOS)) / 1_000_000.0
                val rate = speedProvider().coerceIn(0.25f, 4.0f).toDouble()
                renderPosMs += dtMs * rate
                val drift = playerPos.toDouble() - renderPosMs
                if (abs(drift) > SOFT_SYNC_DEADBAND_MS) {
                    renderPosMs += drift * SOFT_SYNC_GAIN
                }
            }
            lastFrameNanos = nowNanos
        } else {
            lastFrameNanos = 0L
            if (abs(playerPos.toDouble() - renderPosMs) > PAUSE_SYNC_THRESHOLD_MS) {
                renderPosMs = playerPos.toDouble()
                dirty = true
            }
        }

        val emitPos = renderPosMs.toLong().coerceAtLeast(0L)
        if (lastEmit < 0L) lastEmit = emitPos
        val timeline = loader.timeline
        if (timeline !== displayedTimeline) {
            // A page may arrive after the clock has passed its offsets, even while paused.
            // Reconcile only rows that could still be visible; keep other flights in place.
            val from = maxOf(playbackStartMs, emitPos - currentCrossMs)
            val previous = displayedTimeline?.between(from, lastEmit, mergeDuplicates).orEmpty()
            val current = timeline.between(from, lastEmit, mergeDuplicates)
            if (previous != current) {
                val removed = previous.toSet() - current.toSet()
                for (i in active.size - 1 downTo 0) {
                    if (active[i].danmaku in removed) active.removeAt(i).recycleBitmap()
                }
                for (item in current) if (item !in previous) emit(item, renderPosMs)
                dirty = true
            }
            displayedTimeline = timeline
        }
        if (emitPos > lastEmit) {
            val incoming = timeline.between(lastEmit, emitPos, mergeDuplicates)
            for (i in 0 until incoming.size) emit(incoming[i], renderPosMs)
            lastEmit = emitPos
            if (incoming.isNotEmpty()) dirty = true
        }

        val nowElapsed = SystemClock.elapsedRealtime()
        if (playerPos > 0L && nowElapsed - lastPumpAt > 1_000L) {
            lastPumpAt = nowElapsed
            needMore(playerPos)
        }

        for (i in active.size - 1 downTo 0) {
            val item = active[i]
            if (x(item, renderPosMs) + item.width < 0f) {
                item.recycleBitmap()
                active.removeAt(i)
                dirty = true
            }
        }

        // Spread bitmap rasterization across frames so a burst of entering comments never blows a 120Hz frame budget.
        if (bitmapsBuiltThisFrame < MAX_BITMAPS_PER_FRAME) {
            for (i in 0 until active.size) {
                if (bitmapsBuiltThisFrame >= MAX_BITMAPS_PER_FRAME) break
                val item = active[i]
                if (item.bitmap == null && !item.bitmapAttempted) {
                    buildItemBitmapWithinBudget(item)
                }
            }
        }

        // Drive every VSync frame smoothly whenever comments are flying during playback.
        if (playing && active.isNotEmpty()) dirty = true

        if (dirty) {
            dirty = false
            invalidate()
        }
    }

    private fun emit(item: DisplayDanmaku, position: Double) {
        if (pxPerMs <= 0f) return
        val comment = item.original
        if (blocked(comment.text)) return
        val text = DanmakuEmoji.display(comment.text)
        val (runs, textWidth) = buildRuns(item.text)
        val badge = DanmakuBadge.label(comment.diggCount)
        val badgeLayout = badge?.let(::badgeMetrics)
        val totalWidth = textWidth + badgeTotalWidth(badgeLayout)
        val flight = Active(
            danmaku = item, text = text, runs = runs, textWidth = textWidth, width = totalWidth,
            badge = badge, badgeLayout = badgeLayout, track = 0, anchorMs = comment.offsetMs.toDouble(),
        )
        // Late arrivals can start between two existing comments, not just at the right edge.
        flight.track = trackPicker.pick(tracks) { track ->
            active.none { it.track == track && overlaps(it, flight, position) }
        } ?: return
        active.add(flight)
        buildItemBitmapWithinBudget(flight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (active.isEmpty()) return
        val position = currentRenderPos()
        val widthF = width.toFloat()
        val baseline = -paint.fontMetrics.ascent
        var fallbackAlphaApplied = false
        for (i in 0 until active.size) {
            val item = active[i]
            val x = x(item, position)
            if (x > widthF || x + item.width < 0f) continue
            val y = item.track * lineHeight + baseline
            val bmp = item.bitmap
            if (bmp != null && !bmp.isRecycled) {
                canvas.drawBitmap(bmp, x - item.padLeft, y - item.padTop, bitmapDrawPaint)
            } else {
                if (!fallbackAlphaApplied) {
                    configureStylePaints(userAlpha)
                    fallbackAlphaApplied = true
                }
                drawItemDirect(canvas, item, x, y)
            }
        }
        if (fallbackAlphaApplied) {
            configureStylePaints(255)
        }
    }

    private fun drawItemDirect(canvas: Canvas, item: Active, x: Float, y: Float) {
        val metrics = paint.fontMetrics
        val centerOffset = (metrics.ascent + metrics.descent) / 2f
        val iconSize = emojiIconSize()
        val iconPad = emojiIconPad()
        val stroked = effect == DanmakuPrefs.EFFECT_STROKE
        if (item.runs.size == 1 && item.runs[0] is Run.Text) {
            val run = item.runs[0] as Run.Text
            if (stroked) drawOutline(canvas, run, x, y)
            canvas.drawText(run.text, x, y, paint)
        } else {
            var cursorX = x
            val iconTop = y + centerOffset - iconSize / 2f
            for (j in 0 until item.runs.size) {
                val run = item.runs[j]
                when (run) {
                    is Run.Text -> {
                        if (stroked) drawOutline(canvas, run, cursorX, y)
                        canvas.drawText(run.text, cursorX, y, paint)
                    }
                    is Run.Icon -> {
                        val bmp = emojiPack.bitmap(run.imageName)
                        if (bmp != null) {
                            emojiDstRect.set(
                                cursorX + iconPad,
                                iconTop,
                                cursorX + iconPad + iconSize,
                                iconTop + iconSize,
                            )
                            canvas.drawBitmap(bmp, null, emojiDstRect, emojiBitmapPaint)
                        } else {
                            canvas.drawText(run.fallback, cursorX, y, paint)
                        }
                    }
                }
                cursorX += run.width
            }
        }
        val badge = item.badge
        val badgeLayout = item.badgeLayout
        if (badge != null && badgeLayout != null) {
            drawBadge(canvas, badge, badgeLayout, x + item.textWidth + badgeDim(BADGE_GAP), y)
        }
    }

    /** 高赞弹幕的点赞数：白色描边圆角框内放大拇指与小一号数字，框内透明。 */
    private fun drawBadge(canvas: Canvas, badge: String, layout: BadgeMetrics, x: Float, baseline: Float) {
        val lineMetrics = paint.fontMetrics
        val centerY = baseline + (lineMetrics.ascent + lineMetrics.descent) / 2f
        val rect = badgeRect
        rect.set(x, centerY - layout.height / 2f, x + layout.width, centerY + layout.height / 2f)
        val corner = minOf(badgeDim(BADGE_CORNER), layout.height / 2f)
        val stroked = effect == DanmakuPrefs.EFFECT_STROKE
        val shadowed = effect == DanmakuPrefs.EFFECT_SHADOW

        if (stroked || shadowed) canvas.drawRoundRect(rect, corner, corner, badgeShadePaint)
        canvas.drawRoundRect(rect, corner, corner, badgeBorderPaint)

        val iconLeft = x + badgeDim(BADGE_H_PAD)
        val iconTop = centerY - layout.iconSize / 2f
        ensureLikePathScale(layout.iconSize)
        if (stroked || shadowed) drawLikePath(canvas, iconLeft, iconTop, likeStrokePaint)
        drawLikePath(canvas, iconLeft, iconTop, likeFillPaint)

        val textMetrics = badgeTextPaint.fontMetrics
        val textBaseline = centerY - (textMetrics.ascent + textMetrics.descent) / 2f
        val textLeft = iconLeft + layout.iconSize + badgeDim(BADGE_ICON_GAP)
        if (stroked) canvas.drawText(badge, textLeft, textBaseline, badgeOutlinePaint)
        canvas.drawText(badge, textLeft, textBaseline, badgeTextPaint)
    }

    private fun drawLikePath(canvas: Canvas, left: Float, top: Float, paint: Paint) {
        if (likePath == null) return
        canvas.save()
        canvas.translate(left, top)
        canvas.drawPath(likeScaledPath, paint)
        canvas.restore()
    }

    private fun badgeTotalWidth(layout: BadgeMetrics?): Float =
        if (layout == null) 0f else badgeDim(BADGE_GAP) + layout.width

    private fun drawOutline(canvas: Canvas, run: Run.Text, x: Float, y: Float) {
        val spans = run.outlineSpans
        for (i in 0 until spans.size) {
            val span = spans[i]
            canvas.drawText(run.text, span.start, span.end, x + span.offsetX, y, outlinePaint)
        }
    }

    companion object {
        private const val EMOJI_ICON_SCALE = 1.15f
        private const val EMOJI_ICON_PAD = 0.06f
        private const val BASE_FONT_DP = 18f
        private const val BADGE_TEXT_SCALE = 0.82f
        private const val BADGE_HEIGHT = 0.9f
        private const val BADGE_ICON_RATIO = 0.82f
        private const val BADGE_STROKE = 1f
        private const val BADGE_RIM = 0.5f
        private const val BADGE_CORNER = 3f
        private const val BADGE_H_PAD = 4f
        private const val BADGE_ICON_GAP = 2f
        private const val BADGE_GAP = 6f
        private const val SEEK_TOLERANCE_MS = 250L
        private const val SEEK_FORWARD_MS = 1_000L
        private const val TRACK_ROUND_BIAS = 0.05f
        private const val MAX_FRAME_DT_NANOS = 50_000_000L
        private const val SOFT_SYNC_DEADBAND_MS = 45.0
        private const val SOFT_SYNC_GAIN = 0.12
        private const val HARD_SYNC_DRIFT_MS = 280.0
        private const val PAUSE_SYNC_THRESHOLD_MS = 60.0
        private const val MAX_CACHED_BITMAPS = 48
        private const val MAX_BITMAPS_PER_FRAME = 2
        private const val MAX_BITMAP_WIDTH = 2048
        private const val MAX_BITMAP_HEIGHT = 256
    }
}
