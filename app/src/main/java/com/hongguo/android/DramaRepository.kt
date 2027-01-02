package com.hongguo.android

import com.hongguo.account.protocol.RankBoard
import com.hongguo.account.protocol.seriesRating
import com.hongguo.account.protocol.RankPage
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.UpcomingRankPage
import com.hongguo.account.protocol.WebsiteCatalogClient
import com.hongguo.account.protocol.RelatedWorksClient
import com.hongguo.android.comments.SeriesReviewRepository
import com.hongguo.api.core.Safeguards
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import com.hongguo.api.service.Client
import com.hongguo.api.service.AppSource
import com.hongguo.api.service.PlaybackDevice
import com.hongguo.api.service.PublicEpisodeSource
import com.hongguo.api.service.Stream
import com.hongguo.api.service.ProgressiveMedia
import com.hongguo.api.util.Json
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.CancellationException
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class DramaCard(
    val id: String,
    val title: String,
    val cover: String,
    val episodeCount: Int,
    val summary: String,
    val firstEpisodeVid: String = "",
    val commentCount: Long = 0,
    val score: Double? = null,
    val studio: String = "",
)

data class Episode(
    val id: String, val index: Int, val title: String, val commentCount: Long = 0,
    /** Set only for a verified album child. The library and downloads keep the parent series ID. */
    val albumId: String = "",
) {
    internal fun checkSeries(seriesId: String) {
        if (albumId.isEmpty()) return
        require(albumId == seriesId && id != albumId && albumId.matches(ALBUM_ID) && id.matches(ALBUM_ID)) {
            "合集分集编号无效"
        }
    }

    internal fun fetchTrack(seriesId: String, quality: String): Stream.VideoTrack {
        checkSeries(seriesId)
        return if (albumId.isEmpty()) AppSource.fetch(id, quality, seriesId)
        else AppSource.fetchAlbumChild(id, quality, albumId)
    }

    private companion object { val ALBUM_ID = Regex("[1-9][0-9]{0,29}") }
}

/** Compact count formatter for vertical action rails (e.g. 856, 5.9万, 1.2亿); falls back to [fallback] when unavailable. */
internal fun formatRailCount(count: Long, fallback: String): String {
    if (count <= 0L) return fallback
    return when {
        count >= 100_000_000L -> {
            val tenths = (count + 5_000_000L) / 10_000_000L
            if (tenths % 10L == 0L) "${tenths / 10L}亿" else "${tenths / 10L}.${tenths % 10L}亿"
        }
        count >= 10_000L -> {
            val tenths = (count + 500L) / 1_000L
            if (tenths % 10L == 0L) "${tenths / 10L}万" else "${tenths / 10L}.${tenths % 10L}万"
        }
        else -> count.toString()
    }
}

/** One entry of the detail payload's celebrities list; upstream may omit any field. */
data class CastMember(
    val id: String,
    val name: String,
    val role: String,
    val avatar: String,
    val intro: String,
)

data class DramaDetail(
    val id: String,
    val title: String,
    val cover: String,
    val summary: String,
    val episodes: List<Episode>,
    /** Empty when the platform returns no cast data; the detail page hides the section then. */
    val cast: List<CastMember> = emptyList(),
    /** Official heat text from the detail payload, e.g. "红果热度值8480万". */
    val heatText: String = "",
    /** Numeric heat, shown when the text is absent. */
    val hotScore: Long = 0,
    /** Followers/favorites count from the detail payload. */
    val favorites: Long = 0,
    /** True for a running series, false for a completed series, null when unspecified. */
    val serializing: Boolean? = null,
    val updateFrequency: String = "",
    val score: Double? = null,
    val studio: String = "",
    val tags: List<String> = emptyList(),
)

data class DramaPage(
    val items: List<DramaCard>,
    val hasMore: Boolean,
    val nextOffset: Int,
    val retryNeeded: Boolean = false,
)
data class PreparedVideo(
    val episodeId: String,
    val path: String,
    val requestId: Long = 0,
    val session: ProgressiveMedia.Session? = null,
    val qualityLabel: String = "",
)

/** UI uses the on-device Java core directly; no localhost service is involved. */
class DramaRepository {
    suspend fun discover(
        feed: HomeFeed, offset: Int, seenIds: List<String>, historyIds: List<String> = emptyList(),
    ): DramaPage =
        runInterruptible(Dispatchers.IO) {
            val start = offset.coerceAtLeast(0)
            val seen = DiscoveryMapper.seenTail(seenIds)
            when (feed) {
                HomeFeed.RECOMMEND, HomeFeed.LIVE_ACTION -> {
                    val page = Client.browsePage(
                        "short_play",
                        mapOf("sort" to "hot_score", "limit" to DiscoveryMapper.PAGE_SIZE.toString()),
                        seen,
                        start,
                        historyIds,
                    )
                    DiscoveryMapper.page(page.items, page.hasMore, page.nextSkip, start, seen)
                }
                HomeFeed.GUESS -> throw IllegalStateException("猜你喜欢由账号推荐流分页加载")
                HomeFeed.COMIC -> {
                    val page = Client.rankPage("recommend", DiscoveryMapper.PAGE_SIZE, start, historyIds)
                    // HomeChannelPager filters against the preceding single-column cards. A whole
                    // overlapping rank page must keep its cursor so the caller can scan the next one.
                    DramaPage(DiscoveryMapper.cards(page.items), page.hasMore, page.nextOffset)
                }
            }
        }

    suspend fun filters(genre: String): List<FilterGroup> = runInterruptible(Dispatchers.IO) {
        DiscoveryMapper.filterGroups(Client.filters(genre))
    }

    suspend fun browse(selection: BrowseSelection, offset: Int, seenIds: List<String>): DramaPage =
        runInterruptible(Dispatchers.IO) {
            val start = offset.coerceAtLeast(0)
            val seen = DiscoveryMapper.seenTail(seenIds)
            val page = Client.browsePage(selection.genre, DiscoveryMapper.options(selection), seen, start)
            DiscoveryMapper.page(page.items, page.hasMore, page.nextSkip, start, seen)
        }

    suspend fun calendarPage(
        genre: String, recent14: Boolean, offset: Int, seenIds: List<String>,
    ): DramaPage =
        runInterruptible(Dispatchers.IO) {
            val page = Client.calendarPage(genre, recent14, DiscoveryMapper.PAGE_SIZE, seenIds, offset)
            DramaPage(DiscoveryMapper.cards(page.items), page.hasMore, page.nextSkip, page.retryNeeded)
        }

    suspend fun search(query: String, offset: Int): DramaPage = runInterruptible(Dispatchers.IO) {
        val page = Client.searchPage(query, 20, offset)
        DramaPage(searchCards(page.items), page.hasMore, page.nextSkip)
    }

    internal suspend fun studioPage(query: String, cursor: StudioCursor): StudioPage = runInterruptible(Dispatchers.IO) {
        val batch = Client.searchBatch(query, cursor.offset, cursor.passback, cursor.searchId)
        val next = if (batch.hasMore) StudioCursor(batch.nextOffset, batch.passback, batch.searchId) else null
        StudioPage(searchCards(batch.items), next)
    }

    private fun searchCards(items: List<*>): List<DramaCard> =
        items.mapNotNull { raw ->
            val item = Json.optObj(raw) ?: return@mapNotNull null
            val id = Json.optStr(item["series_id"], "")
            if (id.isBlank()) return@mapNotNull null
            DramaCard(
                id = id,
                title = Json.optStr(item["title"], "未命名短剧"),
                cover = Json.optStr(item["cover"], ""),
                episodeCount = Json.optInt(item["episode_cnt"], 0),
                summary = Json.optStr(item["abstract"], ""),
                studio = Json.optStr(item["copyright"], "").trim(),
            )
        }

    private val publicHttp by lazy { OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build() }
    private val relatedClient by lazy { RelatedWorksClient(publicHttp) }
    private val websiteClient by lazy { WebsiteCatalogClient(publicHttp) }
    internal val seriesReviews by lazy { SeriesReviewRepository(websiteClient::seriesReviews) }

    suspend fun rank(board: RankBoard, page: Int): RankPage = runInterruptible(Dispatchers.IO) { websiteClient.rank(board, page) }

    internal suspend fun calendarUpcoming(page: Int): UpcomingRankPage =
        runInterruptible(Dispatchers.IO) { websiteClient.upcomingRank(page) }

    suspend fun actorRank(board: ActorRankBoard, cursor: ActorRankCursor?): ActorRankPage = runInterruptible(Dispatchers.IO) {
        ActorRankCatalog.page(board, cursor)
    }

    suspend fun suggestions(query: String): List<String> = runInterruptible(Dispatchers.IO) { websiteClient.suggestions(query) }

    suspend fun related(id: String): List<RelatedWork> = runInterruptible(Dispatchers.IO) { relatedClient.related(id) }

    /** 待上线作品的预计上线文案；查不到时为空。 */
    suspend fun upcomingRelease(work: RelatedWork): String = runInterruptible(Dispatchers.IO) {
        val release = Client.upcomingRelease(work.series.id, work.series.title) ?: return@runInterruptible ""
        releaseLabel(Json.optStr(release["text"], ""), Json.optLong(release["publish_at"], 0))
    }

    suspend fun details(card: DramaCard): DramaDetail = runInterruptible(Dispatchers.IO) {
        detail(card, Client.getEpisodes(card.id))
    }

    suspend fun homeRatings(ids: List<String>): Map<String, Double> = runInterruptible(Dispatchers.IO) {
        Client.homeRatingLabels(ids).mapValues { (_, text) -> seriesRating(text) ?: 0.0 }
    }

    /** A successful catalogue can omit unreleased series. Transport failures must reach reminder checks. */
    internal suspend fun freshDetailsBatch(cards: List<DramaCard>): Map<String, DramaDetail> =
        runInterruptible(Dispatchers.IO) {
            val response = Client.refreshEpisodesBatch(cards.map { it.id })
            buildMap {
                for (card in cards) {
                    val result = response[card.id] ?: continue
                    put(card.id, detail(card, result))
                }
            }
        }

    /** Refresh only the supplied series. Callers keep their local snapshot for missing IDs. */
    suspend fun refreshedDetails(cards: List<DramaCard>): Map<String, DramaDetail> {
        val validId = Regex("[0-9]{1,30}")
        val requests = cards.filter { validId.matches(it.id) }.distinctBy { it.id }
        val updated = linkedMapOf<String, DramaDetail>()
        for (batch in requests.chunked(Client.EPISODE_BATCH_SIZE)) {
            currentCoroutineContext().ensureActive()
            try {
                updated.putAll(freshDetailsBatch(batch))
            } catch (error: Safeguards.ApiError) {
                if (error !is Safeguards.UpstreamResponseError) break
            } catch (_: IOException) {
                currentCoroutineContext().ensureActive()
            }
        }
        return updated
    }

    internal fun detail(card: DramaCard, result: Map<String, Any>): DramaDetail {
        val meta = Json.optObj(result["meta"]) ?: emptyMap<String, Any>()
        val album = Json.optInt(meta["content_type"], 0) == 1003
        if (album && Json.optStr(meta["series_id"]) != card.id) throw IOException("合集编号与请求不符")
        val episodes = Json.optArr(result["episodes"]).mapNotNull { raw ->
            val item = Json.optObj(raw) ?: return@mapNotNull null
            val id = Json.optStr(item["vid"], "")
            if (album != (Json.optInt(item["content_type"], 0) == 1001)) throw IOException("合集分集类型不符")
            if (id.isBlank()) return@mapNotNull null
            Episode(
                id = id,
                index = Json.optInt(item["index"], 0),
                title = Json.optStr(item["title"], ""),
                commentCount = Json.optLong(item["comment_count"], 0L),
                albumId = if (album) card.id else "",
            ).also { it.checkSeries(card.id) }
        }.sortedBy { it.index }
        if (episodes.isEmpty()) throw IOException("EMPTY_EPISODES")
        if (album && (episodes.size != Json.optInt(meta["episode_cnt"], 0) ||
                episodes.map { it.id }.distinct().size != episodes.size ||
                episodes.withIndex().any { it.value.index != it.index + 1 })) {
            throw IOException("合集分集目录不完整")
        }
        // Client normalizes celebrity rows to Chinese keys (演员/角色/头像/简介); upstream rows
        // carry the English names, so both spellings are accepted here.
        val cast = Json.optArr(meta["celebrities"]).mapNotNull { raw ->
            val item = Json.optObj(raw) ?: return@mapNotNull null
            val name = Json.optStr(item["nickname"], "").ifBlank { Json.optStr(item["演员"], "") }.trim()
            if (name.isBlank()) return@mapNotNull null
            CastMember(
                id = Json.optStr(item["celebrity_id"], name),
                name = name,
                role = Json.optStr(item["role_name"], "").ifBlank { Json.optStr(item["角色"], "") }.trim(),
                avatar = cleanUrl(Json.optStr(item["avatar"], "").ifBlank { Json.optStr(item["头像"], "") }),
                intro = Json.optStr(item["intro"], "").ifBlank { Json.optStr(item["简介"], "") }.replace(Regex("<[^>]+>"), "").trim(),
            )
        }
        return DramaDetail(
            id = card.id,
            title = Json.optStr(meta["title"], card.title),
            cover = Json.optStr(meta["cover"], card.cover),
            summary = Json.optStr(meta["abstract"], card.summary),
            episodes = episodes,
            cast = cast,
            score = seriesRating(meta["score_text"]) ?: card.score,
            studio = Json.optStr(meta["copyright"], "").trim().ifBlank { card.studio },
            tags = (Json.optArr(meta["category"]) + Json.optArr(meta["tags"]))
                .filterIsInstance<String>().map(String::trim).filter { it.isNotBlank() && it.length <= 30 }.distinct().take(12),
            heatText = Json.optStr(meta["heat_text"], "").trim(),
            hotScore = Json.optLong(meta["hot_score"], 0),
            favorites = Json.optLong(meta["followed_cnt"], 0),
            serializing = when (meta["status"]) {
                "连载中" -> true
                "完结" -> false
                else -> null
            },
            updateFrequency = Json.optStr(meta["update_frequency"], ""),
        )
    }

    /** Detail payloads escape separators; covers keep working after unescaping them. */
    private fun cleanUrl(value: String) = value.replace("\\/", "/").replace("\\u002F", "/").replace("&amp;", "&")

    suspend fun prepare(episode: Episode, seriesId: String, allowFallback: Boolean = true, quality: String = "",
                        progress: (String, Long, Long) -> Unit): PreparedVideo {
        episode.checkSeries(seriesId)
        val context = currentCoroutineContext()
        var allocated: ProgressiveMedia.Session? = null
        var handedOff = false
        try {
            val result = runInterruptible(Dispatchers.IO) {
                Stream.cachedPath(episode.id, quality)?.let { return@runInterruptible PreparedVideo(episode.id, it) }
                var opening = true
                val listener = object : Stream.Progress {
                    override fun update(stage: String, done: Long, total: Long) { progress(stage, done, total) }
                    override fun isCancelled(): Boolean = Thread.currentThread().isInterrupted || (opening && !context.isActive)
                }
                listener.update("resolving", 0, -1)
                val track = try {
                    episode.fetchTrack(seriesId, quality)
                } catch (failure: Exception) {
                    context.ensureActive()
                    if (episode.albumId.isEmpty() && quality.isEmpty() && failure !is CancellationException &&
                        failure !is AppSource.PlaybackRejectedException && !listener.isCancelled()) {
                        Stream.cachedLegacyAutomaticPath(episode.id)?.let { return@runInterruptible PreparedVideo(episode.id, it) }
                    }
                    throw failure
                }
                context.ensureActive()
                val qualityLabel = track.definition.orEmpty().takeUnless { it == "?" }.orEmpty()
                track.publicDurationSeconds?.let { duration ->
                    Stream.cachedPath(episode.id, quality, duration)?.let { return@runInterruptible PreparedVideo(episode.id, it, qualityLabel = qualityLabel) }
                }
                try {
                    allocated = ProgressiveMedia.open(track, listener)
                    opening = false
                    PreparedVideo(episode.id, "", session = allocated, qualityLabel = qualityLabel)
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (unsupported: ProgressiveMedia.UnsupportedException) {
                    if (!allowFallback) throw unsupported
                    progress("compatibility", 0, -1)
                    val path = Stream.prepare(episode.id, quality, track, object : Stream.Progress {
                        override fun update(stage: String, done: Long, total: Long) { if (context.isActive) progress(stage, done, total) }
                        override fun isCancelled(): Boolean = !context.isActive || Thread.currentThread().isInterrupted
                    })
                    PreparedVideo(episode.id, path, qualityLabel = qualityLabel)
                }
            }
            handedOff = true
            return result
        } finally {
            if (!handedOff) allocated?.close()
        }
    }

    internal suspend fun prepareOfflineSource(episode: Episode, seriesId: String, quality: String, target: File,
                                              progress: (String, Long, Long) -> Unit) {
        episode.checkSeries(seriesId)
        val context = currentCoroutineContext()
        runInterruptible(Dispatchers.IO) {
            val listener = object : Stream.Progress {
                override fun update(stage: String, done: Long, total: Long) = progress(stage, done, total)
                override fun isCancelled(): Boolean = !context.isActive || Thread.currentThread().isInterrupted
            }
            if (Stream.copyCachedForDownload(episode.id, quality, null, target.toPath(), listener)) return@runInterruptible
            listener.update("resolving", 0, -1)
            val track = episode.fetchTrack(seriesId, quality)
            context.ensureActive()
            if (track.publicDurationSeconds == null ||
                !Stream.copyCachedForDownload(episode.id, quality, track.publicDurationSeconds, target.toPath(), listener)) {
                Stream.prepareForDownload(track, target.toPath(), listener)
            }
        }
    }

    suspend fun warmNext(video: PreparedVideo, onReader: (ProgressiveMedia.Reader?) -> Unit = {}) =
        warmRecommendation(video, 0L, onReader)

    /** Read a bounded range starting at the sync sample for the saved position, or at the start for a new episode. */
    internal suspend fun warmRecommendation(video: PreparedVideo, positionMs: Long, onReader: (ProgressiveMedia.Reader?) -> Unit) {
        val session = video.session ?: return
        runInterruptible(Dispatchers.IO) {
            session.newReader().use { reader ->
                onReader(reader)
                try {
                    val buffer = ByteArray(64 * 1024)
                    var position = previewWarmOffset(session, positionMs)
                    val limit = minOf(session.length(), position + 512L * 1024)
                    while (position < limit && !Thread.currentThread().isInterrupted) {
                        val count = reader.read(position, buffer, 0, minOf(buffer.size.toLong(), limit - position).toInt())
                        if (count <= 0) break
                        position += count
                    }
                } finally { onReader(null) }
            }
        }
    }
}

/** Never expose provider response bodies, signed URLs or device identifiers in UI. */
fun readableFailure(error: Throwable, action: String): String {
    val chain = generateSequence(error) { it.cause }.take(8).toList()
    val hint = chain.joinToString(" ") { it.message.orEmpty() }.lowercase()
    chain.firstNotNullOfOrNull { it as? NoNewRecommendationsException }?.let {
        return "推荐接口暂未返回新作品（最近已去重 ${it.remembered} 部），可稍后刷新，或切换其他分类继续发现。"
    }
    if (chain.any { it is PublicEpisodeSource.GuestUnavailableException }) {
        return "播放服务暂未返回本集片源，官网备用线路也无法提供完整视频。请稍后重试。"
    }
    chain.filterIsInstance<PublicEpisodeSource.GuestPlaybackException>().firstOrNull()?.message?.let { return it }
    chain.firstNotNullOfOrNull { it as? AppSource.PlaybackRejectedException }?.let {
        return it.message ?: "播放服务拒绝请求，请稍后重试。"
    }
    if (chain.any { it is AppSource.EmptyPlaybackResponseException }) {
        return "播放服务连续返回空响应，请稍后重试或选择其他集。"
    }
    val registration = chain.filterIsInstance<PlaybackDevice.RegistrationException>().firstOrNull()?.message
    return when {
        chain.any { it is UnknownHostException } -> "网络连接不可用，请检查网络后重试。"
        chain.any { it is SocketTimeoutException } -> "连接超时，请稍后重试。"
        chain.any { it is SSLException } -> "安全连接失败，请检查网络和设备时间。"
        registration != null -> registration
        hint.contains("no space") || hint.contains("enospc") -> "设备存储空间不足，请清理空间后重试。"
        hint.contains("上游未返回数据") -> "内容服务暂未返回数据，请稍后重试。"
        hint.contains("empty_episodes") -> "暂时没有获取到可播放剧集，请稍后重试。"
        hint.contains("风控") || hint.contains("risk") || hint.contains("429") -> "片源服务暂时限制访问，请稍后重试。"
        hint.contains("bytevc2") -> "该集目前只有本机无法解码的 ByteVC2 片源，重试也无法播放，请选择其他集或稍后再试。"
        hint.contains("官网片源时长与完整分集不符") -> "官网返回的视频时长与本集不符，请选择其他集或稍后重试。"
        hint.contains("无直链") || hint.contains("video_model") || hint.contains("片源") -> "该集片源暂时不可用，可重试或选择其他集。"
        hint.contains("解密") || hint.contains("cenc") || hint.contains("decrypt") ||
            hint.contains("封装") || hint.contains("媒体校验") || hint.contains("密钥格式") ||
            hint.contains("媒体索引") || hint.contains("媒体样本") -> "该集媒体格式暂不支持，可重试或选择其他集。"
        else -> "${action}失败，请检查网络后重试。"
    }
}
