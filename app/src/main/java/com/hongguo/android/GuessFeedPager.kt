package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCheckpoint
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessImpression
import com.hongguo.account.protocol.GuessTab
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/**
 * One single-column round. Series history survives restarts. Groups, pending card impressions
 * and refresh records stay with the tab and login session that received them. Only the original
 * recommendation tab can resume its short-lived server checkpoint.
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
    private val tab: GuessTab = GuessTab.RECOMMEND,
    private val isCurrentOwner: () -> Boolean = { true },
) {
    private val cursor = GuessCursor(tab).also { it.pullRefresh = pullRefresh }
    private val seen = linkedSetOf<String>()
    // A single round can pass the persisted 540-work window before reaching the server offset limit.
    private val delivered = mutableSetOf<String>()
    private val groups = linkedSetOf<String>()
    private val refreshRecords = linkedSetOf<String>()
    private val recentImprGids = linkedSetOf<String>()
    private val unexposed = linkedMapOf<String, GuessImpression>()

    init {
        if (previous != null && previous.owner == owner && previous.tab == tab && previous.historyKey == historyKey) {
            seen.addAll(previous.seen)
            groups.addAll(previous.groups)
            refreshRecords.addAll(previous.refreshRecords)
            recentImprGids.addAll(previous.recentImprGids)
        }
    }

    /** The UI calls this for settled, visible cards. A prefetched or rejected card is never an impression. */
    fun onVisible(ids: List<String>) {
        if (!isCurrentOwner()) return
        val visible = ids.mapNotNull(unexposed::remove)
        if (visible.isEmpty()) return
        for (impression in visible) {
            recentImprGids.remove(impression.groupId)
            recentImprGids.add(impression.groupId)
        }
        while (recentImprGids.size > RECENT_IMPR_LIMIT) recentImprGids.remove(recentImprGids.first())
        onImpressions?.invoke(owner, visible)
    }

    private var served = 0
    private var restored = false
    private var showedCards = false
    var repeatedFirstPage: List<DramaCard> = emptyList()
        private set
    var canRetryEmptyPage = false
        private set

    val rememberedCount get() = seen.size

    // A refresh may cancel an in-flight append. Only resume the last completed page.
    private var committedCheckpoint: GuessCheckpoint? = null
    internal fun activeCheckpoint(): GuessCheckpoint? = committedCheckpoint

    suspend fun next(autoContinueEmpty: Boolean = false): DramaPage {
        canRetryEmptyPage = false
        var resuming = false
        if (!restored) {
            val saved = history?.let { store -> withContext(Dispatchers.IO) {
                store.recent(historyKey) to (if (restoreCheckpoint && initialCheckpoint == null) store.recentCheckpoint(historyKey) else null)
            } }
            val merged = RecommendationHistory.normalized(seen.toList() + saved?.first.orEmpty())
            seen.clear()
            seen.addAll(merged)
            restored = true
            (initialCheckpoint ?: saved?.second)?.takeIf { tab == GuessTab.RECOMMEND }?.let {
                cursor.restore(it)
                resuming = true
            }
            if (pullRefresh && !resuming) cursor.pendingRecFilterInfo.addAll(refreshRecords)
        }
        currentCoroutineContext().ensureActive()
        val target = if (showedCards) TARGET else 1
        val requestLimit = if (autoContinueEmpty && !showedCards) MAX_REQUESTS + EMPTY_FIRST_PAGE_EXTRA_REQUESTS else MAX_REQUESTS
        val pageSeen = LinkedHashSet(seen)
        val pageGroups = LinkedHashSet(groups)
        val pageRecords = LinkedHashSet(refreshRecords)
        val cards = mutableListOf<GuessCard>()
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
            // Older recommendation checkpoints only contain series IDs. Never substitute these for
            // missing group IDs in the live-action and comic feeds.
            cursor.filterIds = if (tab == GuessTab.RECOMMEND && pageGroups.isEmpty()) pageSeen.toList() else pageGroups.toList()
            cursor.recentImprGids = recentImprGids.toList()
            val batch = try {
                cursor.continueSessionOnly = resumedRequest || continuingEmpty
                fetch(owner, cursor)
            } catch (failure: IOException) {
                currentCoroutineContext().ensureActive()
                if (resumedRequest) {
                    cursor.restartServer()
                    cursor.unsigned = false
                    restartedFromResumed = true
                    history?.let { withContext(Dispatchers.IO) { if (isCurrentOwner()) it.remember(historyKey, pageSeen.toList()) } }
                    continue
                }
                val canRecycle = !showedCards && fallbackPool.isNotEmpty() && (fallbackOldestOnEmpty || tab != GuessTab.RECOMMEND)
                if (cards.isEmpty() && !continuingEmpty && !canRecycle) throw failure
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
                item.filterInfo?.let { pageRecords.add(it) }
                // A previously delivered show can be reissued with a new group. Include that group
                // on the next request too, but don't display the show twice or count it as viewed.
                val group = item.impression?.groupId?.takeIf { it.isNotBlank() }
                if ((group == null || pageGroups.add(group)) && item.series.id !in delivered && pageSeen.add(item.series.id)) {
                    cards += item
                }
            }
            while (pageGroups.size > SEEN_LIMIT) pageGroups.remove(pageGroups.first())
            while (pageRecords.size > REFRESH_RECORD_LIMIT) pageRecords.remove(pageRecords.first())
            while (pageSeen.size > SEEN_LIMIT) pageSeen.remove(pageSeen.first())
            // If a resumed session reached MAX_OFFSET with nothing new, fall back once to a fresh entry with full filter_ids.
            if (cards.isEmpty() && !showedCards && cursor.offset > MAX_OFFSET && !restartedFromResumed && requests < requestLimit) {
                cursor.restartServer()
                restartedFromResumed = true
            }
        }
        var reserve = emptyList<GuessCard>()
        if (cards.isEmpty() && !showedCards && fallbackPool.isNotEmpty()) {
            val order = pageSeen.withIndex().associate { (index, id) -> id to index }
            val recycled = fallbackPool.values.sortedBy { order[it.series.id] ?: Int.MAX_VALUE }.take(TARGET)
            if (fallbackOldestOnEmpty) {
                cards += recycled
                for (item in recycled) {
                    pageSeen.remove(item.series.id)
                    pageSeen.add(item.series.id)
                }
                while (pageSeen.size > SEEN_LIMIT) pageSeen.remove(pageSeen.first())
            } else if (tab != GuessTab.RECOMMEND) {
                // Let the catalogue try to find fresh works before rotating these candidates.
                reserve = recycled
            }
        }
        val checkpoint = if (saveCheckpoint && tab == GuessTab.RECOMMEND) cursor.checkpoint() else null
        history?.let { store ->
            withContext(Dispatchers.IO) {
                if (isCurrentOwner()) store.remember(historyKey, pageSeen.toList(), checkpoint)
            }
        }
        currentCoroutineContext().ensureActive()
        committedCheckpoint = checkpoint
        seen.clear()
        seen.addAll(pageSeen)
        groups.clear()
        groups.addAll(pageGroups)
        refreshRecords.clear()
        refreshRecords.addAll(pageRecords)
        served += requests
        if (cards.isNotEmpty()) showedCards = true
        val items = cards.map { toCard(it) }
        items.mapTo(delivered) { it.id }
        repeatedFirstPage = reserve.map { toCard(it) }
        while (unexposed.size > SEEN_LIMIT) unexposed.remove(unexposed.keys.first())
        canRetryEmptyPage = cards.isEmpty() && cursor.hasProgress && cursor.offset <= MAX_OFFSET
        return DramaPage(items, cards.isNotEmpty() && cursor.offset <= MAX_OFFSET, served)
    }

    private fun toCard(item: GuessCard): DramaCard {
        item.impression?.takeIf { it.groupId.isNotBlank() }?.let { unexposed[item.series.id] = it }
        return DramaCard(item.series.id, item.series.title, item.series.cover, item.episodeCount,
            item.series.description, item.firstEpisodeVid)
    }

    companion object {
        const val TARGET = 6
        const val MAX_REQUESTS = 3
        private const val EMPTY_FIRST_PAGE_EXTRA_REQUESTS = 6
        private const val REFRESH_RECORD_LIMIT = 20
        private const val RECENT_IMPR_LIMIT = 30
        const val MAX_OFFSET = 600
        const val SEEN_LIMIT = RecommendationHistory.LIMIT
    }
}

/** A refreshed round brought only works shown recently; [remembered] is the size of the dedupe window. */
class NoNewRecommendationsException(val remembered: Int) : IOException("推荐接口未返回新作品")
