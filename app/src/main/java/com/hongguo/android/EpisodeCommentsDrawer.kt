// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.BoxWithConstraintsScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.android.comments.EpisodeComment
import com.hongguo.android.comments.EpisodeCommentPage
import com.hongguo.android.comments.EpisodeCommentProtocol
import com.hongguo.android.comments.EpisodeCommentSendUnconfirmedException
import com.hongguo.android.comments.SeriesReviewFormat
import com.hongguo.android.danmaku.DanmakuEmoji
import com.hongguo.android.danmaku.DanmakuEmojiPack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal val EpisodeCommentsFooterColor = Color(0xFF181719)
private val DrawerTopColor = Color(0xFF211D20)
private val DrawerInk = Color(0xFFF7F0ED)
private val DrawerMuted = Color(0xFFB9ADB0)
private val DrawerAccent = Color(0xFFF3AD97)
private val DrawerControl = Color.White.copy(alpha = .075f)
private val DrawerDivider = Color.White.copy(alpha = .09f)

internal class EpisodeCommentsLayout(val video: Modifier, val drawer: Modifier)

/** Slide the full-size drawer into view while the video yields just the revealed space. */
internal fun BoxWithConstraintsScope.episodeCommentsLayout(side: Boolean, fraction: Float): EpisodeCommentsLayout {
    val size = if (side) minOf(maxWidth * .45f, 400.dp)
        else minOf(maxOf(maxHeight * .62f, 220.dp), maxOf(maxHeight - 40.dp, 0.dp))
    val revealed = size * fraction
    return if (side) EpisodeCommentsLayout(
        video = Modifier.width(maxWidth - revealed).fillMaxHeight(),
        drawer = Modifier.align(Alignment.CenterEnd).offset(x = size - revealed).width(size).fillMaxHeight(),
    ) else EpisodeCommentsLayout(
        video = Modifier.fillMaxWidth().height(maxHeight - revealed),
        drawer = Modifier.align(Alignment.BottomCenter).offset(y = size - revealed).fillMaxWidth().height(size),
    )
}

@Composable
internal fun EpisodeCommentsDrawer(
    seriesId: String,
    episodeId: String,
    episodeNumber: Int,
    accountKey: String?,
    onLogin: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    side: Boolean = false,
    loadPage: suspend (String?) -> EpisodeCommentPage,
    sendComment: suspend (String) -> EpisodeComment?,
) {
    val thread = remember(seriesId, episodeId, accountKey) { EpisodeCommentsThread() }
    val activeThread by rememberUpdatedState(thread)
    val scope = rememberCoroutineScope()
    val emojiReady = rememberEpisodeEmojiPackReady()
    var draft by rememberSaveable(seriesId, episodeId) { mutableStateOf("") }
    var sending by remember(seriesId, episodeId) { mutableStateOf(false) }
    var sendStatus by remember(seriesId, episodeId) { mutableStateOf<SendStatus?>(null) }
    val trimmed = draft.trim()
    val length = trimmed.codePointCount(0, trimmed.length)
    val canSend = accountKey != null && !sending && length in 1..EpisodeCommentProtocol.MAX_TEXT_LENGTH

    BackHandler(enabled = sending) { /* Keep the pending result visible. */ }
    val readVersion = thread.readVersion
    LaunchedEffect(thread, readVersion) { thread.load(readVersion, loadPage) }

    fun send() {
        if (!canSend || sending) return
        val submitted = draft
        sending = true
        sendStatus = null
        scope.launch {
            try {
                // Leaving the drawer cancels reads. A write that has started still receives at most one attempt.
                val posted = withContext(NonCancellable) { sendComment(trimmed) }
                if (activeThread === thread) thread.record(posted)
                if (draft == submitted) draft = ""
                sendStatus = SendStatus("已发送", failed = false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: EpisodeCommentSendUnconfirmedException) {
                sendStatus = SendStatus("发送结果未确认，草稿已保留。请先刷新确认是否已发布，再决定是否重发。", failed = true)
            } catch (e: Exception) {
                sendStatus = SendStatus(e.message ?: "暂时无法发表评论，请稍后重试。", failed = true)
            } finally {
                sending = false
            }
        }
    }

    BoxWithConstraints(modifier = modifier) {
        val compact = maxHeight < 220.dp
        EpisodeDrawerFrame(
            episodeLabel = "第 $episodeNumber 集",
            canClose = !sending,
            onRefresh = if (thread.loading) null else thread::refresh,
            onDismiss = onDismiss,
            side = side,
        ) {
            EpisodeCommentsList(thread, emojiReady, Modifier.weight(1f))
            EpisodeCommentComposer(
                draft = draft,
                onDraft = {
                    if (it != draft) {
                        draft = it
                        sendStatus = null
                    }
                },
                length = length,
                signedIn = accountKey != null,
                sending = sending,
                sendStatus = sendStatus,
                canSend = canSend,
                compact = compact,
                onLogin = onLogin,
                onSend = ::send,
            )
        }
    }
}

@Composable
internal fun EpisodeCommentsDrawerPlaceholder(
    message: String,
    loading: Boolean,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    side: Boolean,
    modifier: Modifier = Modifier,
) {
    EpisodeDrawerFrame("试播", canClose = true, onRefresh = if (loading) null else onRetry,
        onDismiss = onDismiss, side = side, modifier = modifier) {
        Box(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            if (loading) DrawerLoading(message) else DrawerFailure(message, onRetry)
        }
    }
}

@Composable
private fun EpisodeDrawerFrame(
    episodeLabel: String,
    canClose: Boolean,
    onRefresh: (() -> Unit)?,
    onDismiss: () -> Unit,
    side: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    var dragOffset by remember(side) { mutableFloatStateOf(0f) }
    val density = LocalDensity.current
    val flingVelocity = with(density) { 650.dp.toPx() }
    val dismissDistance = with(density) { 64.dp.toPx() }
    val minimumFlingDistance = with(density) { 20.dp.toPx() }
    val dragState = rememberDraggableState { delta -> dragOffset = (dragOffset + delta).coerceAtLeast(0f) }
    Column(
        modifier.fillMaxSize()
            .offset { IntOffset(0, dragOffset.roundToInt()) }
            .clip(if (side) RoundedCornerShape(topStart = 20.dp, bottomStart = 20.dp)
                else RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
            .background(Brush.verticalGradient(listOf(DrawerTopColor, EpisodeCommentsFooterColor)))
            .testTag("episodeComments.drawer"),
    ) {
        Column(
            Modifier.fillMaxWidth().then(if (side) Modifier.statusBarsPadding() else Modifier)
                .testTag("episodeComments.header").draggable(
                dragState, Orientation.Vertical, enabled = canClose && !side,
                onDragStopped = { velocity ->
                    if (dragOffset >= dismissDistance || (dragOffset >= minimumFlingDistance && velocity >= flingVelocity)) {
                        onDismiss()
                    } else {
                        animate(dragOffset, 0f, animationSpec = tween(180)) { value, _ -> dragOffset = value }
                    }
                },
            ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (!side) Box(Modifier.padding(top = 8.dp).width(34.dp).height(4.dp)
                .background(DrawerInk.copy(alpha = .28f), CircleShape))
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text("本集评论", color = DrawerInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    Text(episodeLabel, color = DrawerAccent, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 8.dp, end = 4.dp)
                            .background(DrawerAccent.copy(alpha = .11f), CircleShape).padding(horizontal = 7.dp, vertical = 4.dp))
                }
                DrawerIconButton(AppIcons.Refresh, "刷新评论", onRefresh != null, { onRefresh?.invoke() })
                DrawerIconButton(AppIcons.Close, "关闭本集评论", canClose, onDismiss, Modifier.testTag("episodeComments.done"))
            }
        }
        content()
    }
}

@Composable
private fun DrawerIconButton(icon: ImageVector, label: String, enabled: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    IconButton(onClick = onClick, enabled = enabled, modifier = modifier.size(44.dp)) {
        Box(Modifier.size(30.dp).background(DrawerControl, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, label, tint = DrawerMuted.copy(alpha = if (enabled) 1f else .40f), modifier = Modifier.size(15.dp))
        }
    }
}

private enum class ReadMode { Refresh, More }

private const val MAX_EMPTY_COMMENT_PAGES = 2

private class EpisodeCommentsThread {
    var rows by mutableStateOf<List<EpisodeComment>>(emptyList()); private set
    var loading by mutableStateOf(true); private set
    var nextCursor by mutableStateOf<String?>(null); private set
    var error by mutableStateOf<String?>(null); private set
    var readVersion by mutableIntStateOf(0); private set
    private var readMode = ReadMode.Refresh
    private var sentRows = emptyList<EpisodeComment>()
    private val cursors = mutableSetOf<String>()

    fun refresh() = request(ReadMode.Refresh)
    fun prefetch(cursor: String) {
        if (error == null && nextCursor == cursor) request(ReadMode.More)
    }
    fun retry() = request(readMode)

    private fun request(mode: ReadMode, replace: Boolean = false) {
        if (loading && !replace) return
        readMode = mode
        loading = true
        error = null
        readVersion += 1
    }

    suspend fun load(version: Int, fetch: suspend (String?) -> EpisodeCommentPage) {
        try {
            repeat(MAX_EMPTY_COMMENT_PAGES) {
                val replacing = readMode == ReadMode.Refresh
                val cursor = if (replacing) null else nextCursor
                val page = fetch(cursor)
                currentCoroutineContext().ensureActive()
                if (version != readVersion) return
                if (replacing) cursors.clear()
                if (cursor != null) cursors.add(cursor)
                nextCursor = page.nextCursor?.takeIf { it.isNotBlank() && it !in cursors }
                val previous = if (replacing) sentRows else rows
                rows = (previous + page.comments).distinctBy(EpisodeComment::id)
                if (rows.size > previous.size || nextCursor == null) return
                // A retry after a failed continuation can resume from this cursor.
                readMode = ReadMode.More
            }
            nextCursor = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (version == readVersion) error = e.message ?: "暂时无法读取评论，请稍后重试。"
        } finally {
            if (version == readVersion) loading = false
        }
    }

    fun record(comment: EpisodeComment?) {
        if (comment == null) {
            request(ReadMode.Refresh, replace = true)
        } else {
            sentRows = (listOf(comment) + sentRows).distinctBy(EpisodeComment::id)
            rows = (listOf(comment) + rows).distinctBy(EpisodeComment::id)
        }
    }
}

private data class SendStatus(val message: String, val failed: Boolean)

@Composable
private fun EpisodeCommentsList(thread: EpisodeCommentsThread, emojiReady: Boolean, modifier: Modifier) {
    val listState = key(thread) { rememberLazyListState() }
    LaunchedEffect(thread, listState) {
        snapshotFlow {
            if (thread.loading || thread.error != null) return@snapshotFlow null
            thread.nextCursor?.takeIf {
                val rows = thread.rows
                val lastVisible = listState.layoutInfo.visibleItemsInfo.lastOrNull { item ->
                    rows.getOrNull(item.index)?.id == item.key
                }
                lastVisible != null && (lastVisible.index + 1L) * 5 >= rows.size * 4L
            }
        }.collect { cursor ->
            if (cursor != null) thread.prefetch(cursor)
        }
    }
    LazyColumn(
        modifier.fillMaxWidth().testTag("episodeComments.list"),
        state = listState,
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        items(thread.rows, key = EpisodeComment::id) { EpisodeCommentRow(it, emojiReady) }
        val error = thread.error
        if (error != null || thread.loading || thread.rows.isEmpty()) {
            // Keep the list anchored to comments when a page moves the footer.
            item(key = "thread-footer-${thread.rows.size}") {
                Box(Modifier.fillMaxWidth().heightIn(min = 44.dp), contentAlignment = Alignment.Center) {
                    when {
                        error != null -> DrawerFailure(error, thread::retry)
                        thread.loading -> DrawerLoading("正在读取评论")
                        else -> Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Icon(AppIcons.Comment, contentDescription = null, tint = DrawerMuted, modifier = Modifier.size(16.dp))
                            Text("本集暂无评论", color = DrawerMuted, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DrawerLoading(message: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = DrawerAccent)
        Text(message, color = DrawerMuted, fontSize = 13.sp)
    }
}

@Composable
private fun DrawerFailure(message: String, onRetry: () -> Unit) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(message, color = DrawerMuted, fontSize = 13.sp, textAlign = TextAlign.Center)
        TextButton(onClick = onRetry, colors = drawerTextButtonColors()) { Text("重新加载") }
    }
}

@Composable
private fun drawerTextButtonColors() = ButtonDefaults.textButtonColors(
    contentColor = DrawerAccent,
    disabledContentColor = DrawerMuted,
)

@Composable
private fun EpisodeCommentRow(comment: EpisodeComment, emojiReady: Boolean) {
    val name = comment.author.ifBlank { "红果用户" }
    val initial = name.substring(0, name.offsetByCodePoints(0, 1))
    Row(Modifier.fillMaxWidth().testTag("episodeComments.row.${comment.id}"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(DrawerControl).clearAndSetSemantics {},
            contentAlignment = Alignment.Center) {
            Text(initial, color = DrawerAccent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            AccountAvatarImage(comment.avatarUrl)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, color = DrawerInk, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            EpisodeCommentText(comment.text, emojiReady)
            val metadata = listOfNotNull(
                comment.createdAtMillis?.let { SeriesReviewFormat.time(it / 1000L) }?.takeIf { it.isNotBlank() },
                comment.likes.takeIf { it > 0 }?.let { "$it 赞" },
            ).joinToString(" · ")
            if (metadata.isNotEmpty()) Text(metadata, color = DrawerMuted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun EpisodeCommentText(text: String, emojiReady: Boolean) {
    val annotated = remember(text, emojiReady) {
        val icons = mutableMapOf<String, InlineTextContent>()
        val rich = buildAnnotatedString {
            val segments = DanmakuEmoji.tokenize(text) { if (emojiReady) DanmakuEmojiPack.imageName(it) else null }
            for (segment in segments) {
                when (segment) {
                    is DanmakuEmoji.Segment.Text -> append(segment.text)
                    is DanmakuEmoji.Segment.Icon -> {
                        val fallback = DanmakuEmoji.display("[${segment.code}]")
                        val id = "${segment.imageName}:${segment.code}"
                        appendInlineContent(id, fallback)
                        icons[id] = InlineTextContent(Placeholder(17.sp, 17.sp, PlaceholderVerticalAlign.TextCenter)) {
                            EpisodeInlineEmoji(segment.imageName, fallback)
                        }
                    }
                }
            }
        }
        rich to icons
    }
    Text(annotated.first, inlineContent = annotated.second, color = DrawerInk.copy(alpha = .91f), fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun EpisodeInlineEmoji(imageName: String, fallback: String) {
    val bitmap by produceState<ImageBitmap?>(null, imageName) {
        value = withContext(Dispatchers.IO) { DanmakuEmojiPack.bitmap(imageName)?.asImageBitmap() }
    }
    val image = bitmap
    if (image == null) {
        Text(fallback, color = DrawerInk, fontSize = 14.sp, maxLines = 1)
    } else {
        Image(image, contentDescription = null, modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun rememberEpisodeEmojiPackReady(): Boolean {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var ready by remember { mutableStateOf(DanmakuEmojiPack.store.isReady) }
    DisposableEffect(context) {
        val onUpdate: () -> Unit = { scope.launch { ready = DanmakuEmojiPack.store.isReady } }
        DanmakuEmojiPack.addListener(onUpdate)
        ready = DanmakuEmojiPack.store.isReady
        DanmakuEmojiPack.prepareIfNeeded(context)
        onDispose { DanmakuEmojiPack.removeListener(onUpdate) }
    }
    return ready
}

@Composable
private fun EpisodeCommentComposer(
    draft: String,
    onDraft: (String) -> Unit,
    length: Int,
    signedIn: Boolean,
    sending: Boolean,
    sendStatus: SendStatus?,
    canSend: Boolean,
    compact: Boolean,
    onLogin: () -> Unit,
    onSend: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().background(EpisodeCommentsFooterColor)) {
        HorizontalDivider(color = DrawerDivider)
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (sendStatus != null) {
                Text(sendStatus.message, color = if (sendStatus.failed) DrawerAccent else DrawerMuted,
                    fontSize = 12.sp, modifier = Modifier.testTag("episodeComments.sendStatus"))
            }
            if (signedIn) {
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                        BasicTextField(
                            value = draft,
                            onValueChange = onDraft,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(color = DrawerInk),
                            cursorBrush = SolidColor(DrawerAccent),
                            maxLines = if (compact) 1 else 3,
                            modifier = Modifier.fillMaxWidth().testTag("episodeComments.input")
                                .semantics { contentDescription = "写下本集评论" }
                                .background(DrawerControl, RoundedCornerShape(12.dp)),
                            decorationBox = { input ->
                                Box(
                                    Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    if (draft.isEmpty()) Text("写下本集评论", color = DrawerMuted, fontSize = 14.sp,
                                        modifier = Modifier.clearAndSetSemantics {})
                                    input()
                                }
                            },
                        )
                        if (draft.isNotEmpty()) {
                            val limit = EpisodeCommentProtocol.MAX_TEXT_LENGTH
                            Text("$length/$limit", color = if (length > limit) DrawerAccent else DrawerMuted,
                                fontSize = 11.sp, modifier = Modifier.padding(top = 2.dp))
                        }
                    }
                    Surface(onClick = onSend, enabled = canSend, shape = CircleShape,
                        color = if (canSend) DrawerAccent else DrawerControl, modifier = Modifier.testTag("episodeComments.send")) {
                        Box(Modifier.size(width = 58.dp, height = 44.dp), contentAlignment = Alignment.Center) {
                            if (sending) {
                                CircularProgressIndicator(Modifier.size(16.dp).clearAndSetSemantics {
                                    contentDescription = "正在发送"
                                }, strokeWidth = 2.dp, color = DrawerAccent)
                            } else {
                                Text("发送", color = if (canSend) EpisodeCommentsFooterColor else DrawerMuted,
                                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            } else {
                Surface(onClick = onLogin, shape = RoundedCornerShape(12.dp), color = DrawerControl,
                    modifier = Modifier.fillMaxWidth().testTag("episodeComments.login")) {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(AppIcons.Person, contentDescription = null, tint = DrawerAccent, modifier = Modifier.size(17.dp))
                        Text("登录后发表评论", color = DrawerAccent, modifier = Modifier.weight(1f),
                            fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Icon(AppIcons.ChevronRight, contentDescription = null, tint = DrawerAccent, modifier = Modifier.size(14.dp))
                    }
                }
            }
        }
    }
}
