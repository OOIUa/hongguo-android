package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCheckpoint
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessImpression
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One browse round of 猜你喜欢 for one owner (null = anonymous). The server cursor stays in memory only
 * except for a short-lived checkpoint; a manual refresh by the same owner can continue the active session
 * instead of resetting back to offset 0, and falls back to a fresh entry carrying the full filter_ids window.
 *
 * The first page returns the first batch with new cards. If the initial [MAX_REQUESTS] batches are empty,
 * it can scan up to [EMPTY_FIRST_PAGE_EXTRA_REQUESTS] more in the same session. Later pages aim for [TARGET]
 * new cards within [MAX_REQUESTS] requests. A manual retry can advance an empty page's cursor up to [MAX_OFFSET].
 *
 * A refresh by the same owner keeps the most recent [SEEN_LIMIT] shown ids (hongguoTV 3d319a6): a rebuilt server
 * session that only returns the old batch reports that nothing new arrived unless [fallbackOldestOnEmpty] is enabled.
 */
internal class GuessFeedPager(
    val owner: String?,
    private val fetch: suspend (String?, GuessCursor) -> GuessBatch,
    previous: GuessFeedPager? = null,
    private val history: RecommendationHistory? = null,
    private val historyKey: String = "anonymous",
    private val restoreCheckpoint: Boolean = false,
    private val initialCheckpoint: GuessCheckpoint? = null,
    private val pullRefresh: Boolean = false,
    private val fallbackOldestOnEmpty: Boolean = false,
    private val onImpressions: ((String?, List<GuessImpression>) -> Unit)? = null,
) {
    private val cursor = GuessCursor().also { it.pullRefresh = pullRefresh }
    private val seen: LinkedHashSet<String> = LinkedHashSet<String>().apply { if (previous != null && previous.owner == owner) addAll(previous.seen) }
    private val recentImprGids: LinkedHashSet<String> = LinkedHashSet<String>().apply {
        if (previous != null && previous.owner == owner) addAll(previous.recentImprGids)
    }
    private var served = 0
    private var restored = false
    private var showedCards = false
    var canRetryEmptyPage = false
        private set

    val rememberedCount get() = seen.size

    internal fun activeCheckpoint(): GuessCheckpoint? = cursor.checkpoint()

    suspend fun next(autoContinueEmpty: Boolean = false): DramaPage {
        canRetryEmptyPage = false
        var resuming = false
        if (!restored) {
            val saved = history?.let { store -> withContext(Dispatchers.IO) {
                store.recent(historyKey) to (if (restoreCheckpoint && initialCheckpoint == null) store.recentCheckpoint(historyKey) else null)
            } }
            val merged = RecommendationHistory.normalized(saved?.first.orEmpty() + seen)
            seen.clear(); seen.addAll(merged); restored = true
            (initialCheckpoint ?: saved?.second)?.let {
                cursor.restore(it)
                resuming = true
            }
        }
        currentCoroutineContext().ensureActive()
        val target = if (showedCards) TARGET else 1
        val requestLimit = if (autoContinueEmpty && !showedCards) MAX_REQUESTS + EMPTY_FIRST_PAGE_EXTRA_REQUESTS else MAX_REQUESTS
        val pageSeen = LinkedHashSet(seen)
        val pageRecentImpr = LinkedHashSet(recentImprGids)
        val cards = mutableListOf<DramaCard>()
        val deliveredImpressions = mutableListOf<GuessImpression>()
        val fallbackPool = LinkedHashMap<String, GuessCard>()
        var requests = 0
        var sessionAdvanced = false
        var saveCheckpoint = true
        var restartedFromResumed = false
        while (cards.size < target && requests < requestLimit && cursor.offset <= MAX_OFFSET) {
            val continuingEmpty = requests >= MAX_REQUESTS
            if (continuingEmpty && !sessionAdvanced) break
            val offset = cursor.offset
            val session = cursor.session
            val resumedRequest = resuming
            resuming = false
            cursor.filterIds = pageSeen.toList()
            cursor.recentImprGids = pageRecentImpr.toList()
            val batch = try {
                cursor.continueSessionOnly = resumedRequest || continuingEmpty
                fetch(owner, cursor)
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                if (resumedRequest) {
                    cursor.restartServer()
                    cursor.unsigned = false
                    restartedFromResumed = true
                    history?.let { withContext(Dispatchers.IO) { it.remember(historyKey, pageSeen.toList()) } }
                    continue
                }
                if (cards.isEmpty() && !continuingEmpty) throw failure
                saveCheckpoint = false
                break
            } finally {
                cursor.continueSessionOnly = false
            }
            currentCoroutineContext().ensureActive()
            requests++
            sessionAdvanced = cursor.session.isNotEmpty() && cursor.offset > offset && !batch.restarted
            if (continuingEmpty && (!sessionAdvanced || cursor.session != session)) break
            batch.items.forEach { item ->
                fallbackPool.putIfAbsent(item.series.id, item)
                item.impression?.groupId?.takeIf { it.isNotBlank() }?.let { gid ->
                    pageRecentImpr.remove(gid)
                    pageRecentImpr.add(gid)
                    while (pageRecentImpr.size > RECENT_IMPR_LIMIT) pageRecentImpr.remove(pageRecentImpr.first())
                }
                if (pageSeen.add(item.series.id)) {
                    cards += DramaCard(item.series.id, item.series.title,
                        item.series.cover, item.episodeCount, item.series.description, item.firstEpisodeVid)
                    item.impression?.let { deliveredImpressions += it }
                }
            }
            while (pageSeen.size > SEEN_LIMIT) pageSeen.remove(pageSeen.first())
            // If a resumed session reached MAX_OFFSET with nothing new, fall back once to a fresh entry with full filter_ids.
            if (cards.isEmpty() && !showedCards && cursor.offset > MAX_OFFSET && !restartedFromResumed && requests < requestLimit) {
                cursor.restartServer()
                restartedFromResumed = true
            }
        }
        if (cards.isEmpty() && !showedCards && fallbackOldestOnEmpty && fallbackPool.isNotEmpty()) {
            val order = pageSeen.withIndex().associate { (index, id) -> id to index }
            val recycled = fallbackPool.values.sortedBy { order[it.series.id] ?: Int.MAX_VALUE }.take(TARGET)
            recycled.forEach { item ->
                cards += DramaCard(item.series.id, item.series.title,
                    item.series.cover, item.episodeCount, item.series.description, item.firstEpisodeVid)
                item.impression?.let { deliveredImpressions += it }
                pageSeen.remove(item.series.id)
                pageSeen.add(item.series.id)
            }
            while (pageSeen.size > SEEN_LIMIT) pageSeen.remove(pageSeen.first())
        }
        val checkpoint = if (saveCheckpoint) cursor.checkpoint() else null
        history?.let { withContext(Dispatchers.IO) { it.remember(historyKey, pageSeen.toList(), checkpoint) } }
        seen.clear()
        seen.addAll(pageSeen)
        recentImprGids.clear()
        recentImprGids.addAll(pageRecentImpr)
        served += requests
        if (cards.isNotEmpty()) {
            showedCards = true
            if (deliveredImpressions.isNotEmpty()) onImpressions?.invoke(owner, deliveredImpressions)
        }
        canRetryEmptyPage = cards.isEmpty() && cursor.hasProgress && cursor.offset <= MAX_OFFSET
        return DramaPage(cards, cards.isNotEmpty() && cursor.offset <= MAX_OFFSET, served)
    }

    companion object {
        const val TARGET = 6
        const val MAX_REQUESTS = 3
        private const val EMPTY_FIRST_PAGE_EXTRA_REQUESTS = 6
        private const val RECENT_IMPR_LIMIT = 30
        const val MAX_OFFSET = 600
        const val SEEN_LIMIT = RecommendationHistory.LIMIT
    }
}

/** A refreshed round brought only works shown recently; [remembered] is the size of the dedupe window. */
class NoNewRecommendationsException(val remembered: Int) : IOException("推荐接口未返回新作品")
