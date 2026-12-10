package com.hongguo.android

import com.hongguo.account.protocol.RankBoard
import com.hongguo.account.protocol.RankEntry
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.RelatedWorks
import android.app.Application
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.android.comments.EpisodeComment
import com.hongguo.android.comments.EpisodeCommentPage
import com.hongguo.android.comments.SeriesReviewApi
import com.hongguo.android.comments.SeriesReviewPage
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings

internal val mediaCleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

internal fun releaseSessionAsync(session: com.hongguo.api.service.ProgressiveMedia.Session?) {
    if (session == null) return
    mediaCleanup.launch { runCatching { session.close() } }
}

internal data class HistoryResume(val episodePosition: Int, val positionMs: Long, val seriesEnded: Boolean)

internal fun historyResume(episodes: List<Episode>, entry: LibraryEntry): HistoryResume? {
    val byId = episodes.indexOfFirst { it.id == entry.episodeId }
    val position = if (byId >= 0) byId else episodes.indexOfFirst { entry.episodeIndex > 0 && it.index == entry.episodeIndex }
    if (position < 0) return null
    if (!entry.completed) return HistoryResume(position, entry.positionMs, false)
    return HistoryResume((position + 1).coerceAtMost(episodes.lastIndex), 0, position == episodes.lastIndex)
}

internal enum class EpisodeWatchState {
    WATCHING, COMPLETED, PLAYING_AGAIN;

    fun onPlaying(): EpisodeWatchState = if (this == COMPLETED) PLAYING_AGAIN else this

    fun canResumeAt(positionMs: Long, durationMs: Long): Boolean =
        this == PLAYING_AGAIN && positionMs >= 0 && (durationMs <= 0 || positionMs < durationMs)
}

/** SETTINGS (软件设置), ABOUT (关于软件) and settings sub-pages have no bottom bar and return to their origin. */
enum class AppTab {
    HOME, CATEGORY, SEARCH, FAVORITES, MINE, HISTORY, ACCOUNT, SETTINGS, THEME_STYLE,
    PLAYBACK_SETTINGS, ACCOUNT_SETTINGS, STORAGE_SETTINGS, ABOUT, RANK, PLAY_HISTORY, LOCAL_FAVORITES,
    NEW_DRAMA_CALENDAR, DOWNLOADS, DOWNLOAD_SETTINGS,
}

data class FeedState(
    val items: List<DramaCard> = emptyList(),
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val error: String? = null,
    val loaded: Boolean = false,
)

data class HongguoUiState(
    val tab: AppTab = AppTab.HOME,
    val accountPageVisit: Long = 0,
    val homeFeed: HomeFeed = HomeFeed.GUESS,
    val home: FeedState = FeedState(),
    val category: FeedState = FeedState(),
    val browseDraft: BrowseSelection = BrowseSelection(),
    val browseApplied: BrowseSelection = BrowseSelection(),
    val filterGroups: List<FilterGroup> = emptyList(),
    val filtersLoading: Boolean = false,
    val filtersError: String? = null,
    val favorites: List<LibraryEntry> = emptyList(),
    val chaseFavorites: List<ChaseFavorite> = favorites.map { ChaseFavorite(it, onDevice = true, inAccount = false) },
    val chaseFavoritesError: String? = null,
    val libraryError: String? = null,
    val history: List<LibraryEntry> = emptyList(),
    val historyOwnerId: String? = null,
    val historyError: String? = null,
    val libraryCloud: Boolean = false,
    val query: String = "",
    val searchedQuery: String = "",
    val results: List<DramaCard> = emptyList(),
    val searching: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val nextOffset: Int = 0,
    val searchError: String? = null,
    val selectedCard: DramaCard? = null,
    val detail: DramaDetail? = null,
    val loadingDetail: Boolean = false,
    val detailError: String? = null,
    val reviewFirstPage: SeriesReviewPage? = null,
    /** Other seasons and same-IP works of the selected drama; empty when unavailable. */
    val related: List<RelatedWork> = emptyList(),
    val suggestions: List<String> = emptyList(),
    val searchHistory: List<String> = emptyList(),
    val rankBoard: RankBoard = RankBoard.ALL,
    val rankEntries: List<RankEntry> = emptyList(),
    val actorRankSelected: Boolean = false,
    val actorRankBoard: ActorRankBoard = ActorRankBoard.DRAMA_STARS,
    val actorRankEntries: List<ActorRankEntry> = emptyList(),
    val actorRankCursor: ActorRankCursor? = null,
    val rankPage: Int = 0,
    val rankTotalPages: Int = 0,
    val rankLoading: Boolean = false,
    val rankError: String? = null,
    val episodePosition: Int = -1,
    val preparing: Boolean = false,
    val preparationStage: String = "",
    val preparationDone: Long = 0,
    val preparationTotal: Long = 0,
    val video: PreparedVideo? = null,
    /** Next sequential episode already resolved for seamless playback in the active ExoPlayer queue. */
    val queuedNextVideo: PreparedVideo? = null,
    val playbackError: String? = null,
    val playbackStatus: String = "",
    val firstFrameRendered: Boolean = false,
    val resumePositionMs: Long = 0,
    val playerOpen: Boolean = false,
    val offlinePlayback: Boolean = false,
    val activeDownloadId: String? = null,
    /** True when the latest episode change came from automatic连播 rather than a manual swipe or picker choice. */
    val lastTransitionAutomatic: Boolean = false,
    val episodeTransitionToken: Long = 0,
    /** The detail page was opened from the player's title: back returns to the player, which kept its episode. */
    val detailReturnsToPlayer: Boolean = false,
    /** Whether closing the player returns to the detail page (false when launched directly from feed/continue-watching). */
    val playerReturnsToDetail: Boolean = true,
    val autoPlayNext: Boolean = true,
    val preloadNext: Boolean = true,
    val preloadRecommend: Boolean = true,
    val autoPictureInPicture: Boolean = false,
    val backgroundPlayback: Boolean = false,
    val portraitHideStatusBar: Boolean = false,
    val sleepTimer: SleepTimerUiState = SleepTimerUiState(),
    val sleepTimerPauseToken: Int = 0,
    val playerNotice: String? = null,
    val playbackSpeed: Float = 1f,
    val playbackQuality: String = "",
    val resumePlayWhenReady: Boolean = true,
    /** 弹幕 rendering preferences; the per-episode comments themselves live in the player layer. */
    val danmaku: DanmakuSettings = DanmakuSettings(),
    /** Landscape full-screen swipe gestures (brightness/volume/seek); portrait paging is unaffected. */
    val playerGestures: PlayerGestureSettings = PlayerGestureSettings(),
    val themeStyle: AppThemeStyle = AppThemeStyle.IMMERSIVE,
    val themeMode: ThemeMode? = null,
    val navBarStyle: NavBarStyle = NavBarStyle.CLASSIC,
    val themeOnboardingPending: Boolean = false,
    /** Confirmation after the first-launch picker; cleared only once the snackbar has been shown. */
    val themeHint: String? = null,
) {
    val hasMoreRanks: Boolean
        get() = if (actorRankSelected) actorRankCursor != null else rankPage < rankTotalPages
    val reviewCount: Int? get() = reviewFirstPage?.total
}

/** A library click can outlive its account's list. Only currently visible positions can be resumed. */
internal fun HongguoUiState.libraryResumeFor(cardId: String): LibraryEntry? =
    history.firstOrNull { it.card.id == cardId } ?: favorites.firstOrNull { it.card.id == cardId }

class HongguoViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = DramaRepository()
    internal val downloadManager by lazy { OfflineDownloadManager.get(application) }
    private val library = LibraryStore(application, loadImmediately = false)
    private val accounts = (application as HongguoApplication).accountRepository
    internal val episodeCommentAccount get() = accounts.state
    internal val episodeCommentOwner get() = accounts.ownerKey
    private val preferences = application.getSharedPreferences(ThemePreferences.FILE, 0)
    private val mutableState = MutableStateFlow(HongguoUiState(
        query = "",
        searchHistory = loadSearchHistory(preferences),
        autoPlayNext = preferences.getBoolean("auto_play_next", true), preloadNext = preferences.getBoolean("preload_next", true),
        preloadRecommend = preferences.getBoolean("preload_recommend", true),
        autoPictureInPicture = preferences.getBoolean("auto_picture_in_picture", false),
        backgroundPlayback = preferences.getBoolean("background_playback", false),
        portraitHideStatusBar = preferences.getBoolean("portrait_hide_status_bar", false),
        sleepTimer = SleepTimerUiState(
            finishCurrentEpisodeAfterCountdown = preferences.getBoolean("sleep_timer_finish_episode", true),
        ),
        playbackQuality = preferences.getString("playback_quality", "").orEmpty().takeIf { it in PlaybackQualities } ?: "",
        playbackSpeed = runCatching { preferences.getFloat("playback_speed", 1f) }.getOrDefault(1f)
            .takeIf { it in PlaybackSpeeds } ?: 1f,
        danmaku = DanmakuSettings(
            enabled = preferences.getBoolean("danmaku_enabled", true),
            // 屏占比现在按千分数落盘（200/250/333/500/1000），没存过时从旧的下标键换算。
            coverage = preferences.getInt("danmaku_coverage_permille", 0).let { permille ->
                if (permille > 0) DanmakuPrefs.coverageFromPermille(permille)
                else DanmakuPrefs.coverageFromLegacy(
                    preferences.getInt("danmaku_coverage", DanmakuPrefs.COVERAGE_LEGACY_DEFAULT))
            },
            font = preferences.getInt("danmaku_font", DanmakuPrefs.FONT_DEFAULT),
            opacity = preferences.getInt("danmaku_opacity", DanmakuPrefs.OPACITY_DEFAULT),
            effect = preferences.getInt("danmaku_effect", DanmakuPrefs.EFFECT_DEFAULT),
            speed = preferences.getInt("danmaku_speed", DanmakuPrefs.SPEED_DEFAULT),
            // 档位顺序改过（稀疏在前），旧键的值含义已不同，直接换新键从默认档开始。
            density = preferences.getInt("danmaku_density_v2", DanmakuPrefs.DENSITY_DEFAULT),
            blockedWords = DanmakuPrefs.decodeBlockedWords(preferences.getString("danmaku_blocked_words", null)),
        ).normalized(),
        playerGestures = loadPlayerGestures(),
        themeStyle = AppThemeStyle.fromKey(preferences.getString(ThemePreferences.STYLE, null)),
        themeMode = ThemeMode.stored(preferences.getString(ThemePreferences.MODE, null),
            preferences.getBoolean(ThemePreferences.DARK_FOLLOWS_SYSTEM, false)),
        navBarStyle = NavBarStyle.resolve(preferences.getString(ThemePreferences.NAV_BAR_STYLE, null), SystemRom.isHyperOs),
        themeOnboardingPending = !preferences.getBoolean(ThemePreferences.ONBOARDING_DONE, false) ||
            preferences.getInt(ThemePreferences.ONBOARDING_VERSION, 1) < ThemePreferences.CURRENT_ONBOARDING_VERSION))
    val state = mutableState.asStateFlow()
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var mediaJob: Job? = null
    private var nextPreload: EpisodePreload? = null
    /**
     * 上一集的预取槽：往回滑动切集时命中，省掉重新取流。与 [nextPreload] 对称，
     * 但没有 accept 入队机制——预取好的会话留在槽里，等 startEpisode 用 [EpisodePreload.takeReady]
     * 直接交出；槽位存在本身就是「已为本集预取」的标记，不需要额外守卫变量防重复触发。
     */
    private var previousPreload: EpisodePreload? = null
    /**
     * 推荐流里为「下一部」预热的槽位，按最近使用顺序排列，最多 [RecommendPreloadSlots] 个。
     *
     * 只留一个槽是不够的：用户滑到第 N+1 部时可见位置前移，预热目标立刻变成 N+2，
     * 刚预热好的 N+1 会被丢掉，等他点开时反而要重新取流。保留最近两个，
     * 滑一页再点开就能命中。
     *
     * 它和 [nextPreload] 分开，是因为打开新剧时 [cancelDetailAndMedia] 会清掉同剧的预取，
     * 而这条预取的对象正是即将被打开的那部剧：清掉它，预热就白做了。
     * 它只在离开首页、切频道或关掉开关时释放。
     */
    private class RecommendSlot(val card: DramaCard, val preload: EpisodePreload) {
        /** 预热解析出首集后填上，播放时要靠它判断这一部是不是点开的那一集。 */
        @Volatile var episodeId: String? = null
    }
    private val recommendSlots = ArrayDeque<RecommendSlot>()
    /**
     * 最近被划走的预览会话，按新旧排列，最多 [ParkedPreviewSlots] 个。
     *
     * 往回滑动回到刚看过的那部时，详情虽有缓存，但会话早已关闭、前缀数据随之删除，
     * 只能重新取流等上 1–2 秒。划走时把会话留在 park 里，往回一页就是零网络。
     * park 不产生新流量，只是保住已经花过的。
     */
    private class ParkedPreview(val cardId: String, val video: PreparedVideo)
    private val parkedPreviews = ArrayDeque<ParkedPreview>()
    private var playerForeground = false
    private var resumePreparationOnForeground = false
    private var bufferReadyForPrefetch = false
    private var prefetchAttemptedFor = -1L
    private var homeJob: Job? = null
    private var startupHomeJob: Job? = null
    private var startupCacheOwnerKey: String? = null
    private var startupCacheActive = false
    private var lastViewedHomeCardId: String? = null
    private var guessPager: GuessFeedPager? = null
    private val recommendationHistory = RecommendationHistory(application.filesDir.resolve("recommendations"))
    private val loadedRecommendationOwners = mutableSetOf<String>()
    private var relatedJob: Job? = null
    private var categoryJob: Job? = null
    private var filtersJob: Job? = null
    private var pendingLibrary: LibraryEntry? = null
    private var pendingAutoPlay = false
    private var detailHistoryOwner: String? = null
    private data class AccountPlayback(
        val entry: LibraryEntry,
        val historyOwner: String?,
        val store: LibraryStore,
        val owner: String?,
        val offline: Boolean = false,
        var rendered: Boolean = false,
        var watchState: EpisodeWatchState = EpisodeWatchState.WATCHING,
        var durationMs: Long = 0,
    )
    private val accountPlaybacks = LinkedHashMap<Long, AccountPlayback>()
    private var lastRenderedRequest: Long? = null
    private data class AccountLibrary(
        val owner: String?, val history: List<LibraryEntry>, val favorites: List<LibraryEntry>,
        val historyError: String?, val favoritesError: String?,
    )
    private var lastLibraryRefreshOwner: String? = null
    private var lastLibraryRefreshAt = 0L
    @Volatile private var searchVersion = 0
    @Volatile private var detailVersion = 0
    @Volatile private var mediaVersion = 0
    private var requestCounter = 0L
    private fun nextRequestId(): Long = ++requestCounter
    private var homeVersion = 0
    private var categoryVersion = 0
    private var filtersVersion = 0
    private var searchOrigin = AppTab.HOME
    private var rankOrigin = AppTab.HOME
    private var calendarOrigin = AppTab.HOME
    private var librarySourceChosen = false
    private var rankJob: Job? = null
    private var rankVersion = 0L
    private var suggestionJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var playerNoticeJob: Job? = null
    private var playerCurrentlyPlaying = false
    private var accountOrigin = AppTab.MINE
    private var libraryOrigin = AppTab.HOME
    private var myLibraryOrigin = AppTab.MINE
    private var settingsOrigin = AppTab.MINE
    private var themeOrigin = AppTab.SETTINGS
    private var playbackSettingsOrigin = AppTab.SETTINGS
    private var accountSettingsOrigin = AppTab.SETTINGS
    private var storageSettingsOrigin = AppTab.SETTINGS
    private var downloadsOrigin = AppTab.MINE
    private var downloadSettingsOrigin = AppTab.SETTINGS
    private var aboutOrigin = AppTab.MINE

    fun closeSearch() = navigate(searchOrigin, rememberOrigin = false)
    fun closeRank() = navigate(rankOrigin, rememberOrigin = false)
    fun openNewDramaCalendar() = selectTab(AppTab.NEW_DRAMA_CALENDAR)
    fun closeNewDramaCalendar() = navigate(calendarOrigin, rememberOrigin = false)

    internal suspend fun loadCalendarUpcoming(page: Int) = repository.calendarUpcoming(page)

    internal suspend fun loadCalendarPage(genre: String, recent14: Boolean, offset: Int, seenIds: List<String>): DramaPage =
        repository.calendarPage(genre, recent14, offset, seenIds)

    fun openRank() {
        selectTab(AppTab.RANK)
        if (state.value.rankPage == 0 && !state.value.rankLoading) loadRank()
    }

    fun selectRankBoard(board: RankBoard) = changeRankBoard(board, actors = false)

    fun selectActorRank() = selectActorRankBoard(state.value.actorRankBoard)

    fun selectActorRankBoard(board: ActorRankBoard) = changeRankBoard(state.value.rankBoard, actors = true, actorBoard = board)

    private fun changeRankBoard(board: RankBoard, actors: Boolean, actorBoard: ActorRankBoard = state.value.actorRankBoard) {
        val current = state.value
        if (board == current.rankBoard && actors == current.actorRankSelected && actorBoard == current.actorRankBoard) return
        mutableState.update {
            it.copy(rankBoard = board, actorRankSelected = actors, actorRankBoard = actorBoard, rankEntries = emptyList(), actorRankEntries = emptyList(),
                actorRankCursor = null, rankPage = 0, rankTotalPages = 0, rankLoading = true, rankError = null)
        }
        loadRank()
    }

    fun loadMoreRank() {
        val current = state.value
        if (!current.rankLoading && current.rankError == null && current.hasMoreRanks) loadRank()
    }

    fun retryRank() {
        if (!state.value.rankLoading) loadRank()
    }

    fun searchRankActor(name: String) {
        selectTab(AppTab.SEARCH)
        pickSuggestion(name)
    }

    private fun loadRank() {
        val current = state.value
        rankJob?.cancel()
        val version = ++rankVersion
        mutableState.update { it.copy(rankLoading = true, rankError = null) }
        rankJob = viewModelScope.launch {
            try {
                if (current.actorRankSelected) {
                    val result = repository.actorRank(current.actorRankBoard, current.actorRankCursor)
                    if (version != rankVersion) return@launch
                    val entries = (current.actorRankEntries + result.entries).distinctBy(ActorRankEntry::id)
                    mutableState.update {
                        it.copy(rankLoading = false, rankPage = current.rankPage + 1, actorRankEntries = entries,
                            actorRankCursor = result.next.takeIf { entries.size > current.actorRankEntries.size })
                    }
                } else {
                    val result = repository.rank(current.rankBoard, current.rankPage + 1)
                    if (version != rankVersion) return@launch
                    mutableState.update {
                        it.copy(rankLoading = false, rankPage = result.page, rankTotalPages = result.totalPages,
                            rankEntries = (it.rankEntries + result.entries).distinctBy { row -> row.series.id })
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == rankVersion) mutableState.update { it.copy(rankLoading = false, rankError = readableFailure(error, "加载榜单")) }
            }
        }
    }
    fun closeAccount() = navigate(accountOrigin, rememberOrigin = false)
    fun closeLibrary() = navigate(libraryOrigin, rememberOrigin = false)
    fun openAccountSection(section: AccountSection) {
        accounts.selectSection(section)
        mutableState.update { it.copy(accountPageVisit = it.accountPageVisit + 1) }
        selectTab(AppTab.ACCOUNT)
    }
    /** 播放历史 is a page of where it was opened from, so back returns there; it is not the 追剧 tab. */
    fun openPlayHistory() = selectTab(AppTab.PLAY_HISTORY)
    fun closeMyLibrary() = navigate(myLibraryOrigin, rememberOrigin = false)
    fun closeSettings() = navigate(settingsOrigin, rememberOrigin = false)
    fun closeThemeStyle() = navigate(themeOrigin, rememberOrigin = false)
    fun closePlaybackSettings() = navigate(playbackSettingsOrigin, rememberOrigin = false)
    fun closeAccountSettings() = navigate(accountSettingsOrigin, rememberOrigin = false)
    fun closeStorageSettings() = navigate(storageSettingsOrigin, rememberOrigin = false)
    fun openDownloadManager() = selectTab(AppTab.DOWNLOADS)
    fun openDownloadManagerFromNotification() {
        if (state.value.playerOpen) closePlayer()
        if (state.value.selectedCard != null) closeDetail()
        selectTab(AppTab.DOWNLOADS)
    }
    fun closeDownloadManager() = navigate(downloadsOrigin, rememberOrigin = false)
    fun openDownloadSettings() = selectTab(AppTab.DOWNLOAD_SETTINGS)
    fun closeDownloadSettings() = navigate(downloadSettingsOrigin, rememberOrigin = false)
    fun closeAbout() = navigate(aboutOrigin, rememberOrigin = false)
    /** TV offers separate device and cloud shelves. */
    fun selectLibrarySource(cloud: Boolean) {
        librarySourceChosen = true
        mutableState.update { it.copy(libraryCloud = cloud) }
    }

    /** A signed-in account's records come first, until the user picks a source themself. Signing out resets this. */
    fun onAccountSession(signedIn: Boolean) {
        if (!signedIn) librarySourceChosen = false
        if (!librarySourceChosen) mutableState.update { it.copy(libraryCloud = signedIn) }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) { library.reload() }
        viewModelScope.launch {
            accounts.state.map { it.profile?.id }.distinctUntilChanged().collectLatest { owner ->
                if (state.value.selectedCard != null && detailHistoryOwner != owner) backToSearch()
                val personal = owner?.let { withContext(Dispatchers.IO) { library.forHistoryOwner(it) }.state } ?: flowOf(null)
                val accountLibrary = accounts.state.map {
                    AccountLibrary(it.profile?.id, it.history, it.favorites, it.historyError, it.favoritesError)
                }.distinctUntilChanged()
                combine(library.state, personal, accountLibrary) { device, scoped, account ->
                    if (account.owner == owner && accounts.state.value.profile?.id == owner) {
                        val history = LibraryCodec.mergedHistory(device, scoped, account.history)
                        val chaseFavorites = LibraryCodec.mergedFavorites(device.favorites, if (owner == null) emptyList() else account.favorites)
                        mutableState.update {
                            it.copy(favorites = device.favorites, chaseFavorites = chaseFavorites,
                                chaseFavoritesError = account.favoritesError.takeIf { owner != null }, history = history,
                                historyOwnerId = owner, historyError = account.historyError,
                                libraryError = device.storageError ?: scoped?.storageError)
                        }
                    }
                }.collect {}
            }
        }
        viewModelScope.launch {
            // Login, logout or switching account changes whose feed 猜你喜欢 shows.
            accounts.state.map { accounts.ownerKey }.distinctUntilChanged().collect { owner ->
                val pager = guessPager
                if (state.value.homeFeed == HomeFeed.GUESS && pager != null && pager.owner != owner) refreshHome()
            }
        }
        startInitialHomeLoad()
    }

    private fun startInitialHomeLoad() {
        startupHomeJob?.cancel()
        startupHomeJob = viewModelScope.launch {
            if (state.value.tab != AppTab.HOME || state.value.homeFeed != HomeFeed.GUESS) return@launch
            // Wait briefly for AccountRepository to read its local disk snapshot (~5-15ms).
            val diskState = withTimeoutOrNull(1_500L) {
                accounts.state.first { it.sessionStatus != AccountSessionStatus.RESTORING || it.profile != null }
            } ?: accounts.state.value
            if (state.value.tab != AppTab.HOME || state.value.homeFeed != HomeFeed.GUESS || state.value.home.loaded) return@launch

            val cacheHistoryKey = diskState.profile?.id?.let { "account:$it" } ?: "anonymous"
            val cached = withContext(Dispatchers.IO) { recommendationHistory.recentHomeCards(cacheHistoryKey) }
            if (cached.isNotEmpty() && state.value.tab == AppTab.HOME && state.value.homeFeed == HomeFeed.GUESS &&
                state.value.home.items.isEmpty() && !state.value.home.loaded) {
                startupCacheOwnerKey = cacheHistoryKey
                startupCacheActive = true
                mutableState.update {
                    it.copy(home = FeedState(items = cached.take(1), hasMore = true, loaded = true, loading = false))
                }
            }

            // If an account is verifying its saved session, wait briefly so we issue one signed-in
            // recommendation request instead of firing an anonymous request that gets cancelled.
            if (accounts.state.value.sessionStatus == AccountSessionStatus.RESTORING) {
                withTimeoutOrNull(2_500L) {
                    accounts.state.first { it.sessionStatus != AccountSessionStatus.RESTORING }
                }
            }
            if (state.value.tab != AppTab.HOME || state.value.homeFeed != HomeFeed.GUESS) return@launch
            if (startupCacheActive) {
                val resolvedOwner = accounts.ownerKey
                val resolvedHistoryKey = runCatching { accounts.recommendationHistoryKey(resolvedOwner) }.getOrNull()
                if (resolvedHistoryKey != startupCacheOwnerKey) {
                    startupCacheActive = false
                    startupCacheOwnerKey = null
                    refreshHome()
                } else {
                    fetchStartupFreshHome(resolvedOwner)
                }
            } else if (!state.value.home.loaded && !state.value.home.loading) {
                refreshHome()
            }
        }
    }

    private fun fetchStartupFreshHome(owner: String?) {
        val version = ++homeVersion
        homeJob?.cancel()
        homeJob = viewModelScope.launch {
            val result = try {
                Result.success(guessPage(append = false, owner = owner, retryEmpty = false))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Result.failure(error)
            }
            if (version != homeVersion || !currentCoroutineContext().isActive) return@launch
            if (owner != accounts.ownerKey) {
                startupCacheActive = false
                startupCacheOwnerKey = null
                refreshHome()
                return@launch
            }
            result.onSuccess { page ->
                val kept = if (startupCacheActive) state.value.home.items.take(1) else emptyList()
                val keptIds = kept.mapTo(HashSet()) { it.id }
                val combined = kept + page.items.filterNot { it.id in keptIds }
                startupCacheActive = false
                startupCacheOwnerKey = null
                mutableState.update {
                    it.copy(home = FeedState(
                        items = combined,
                        loading = false,
                        loadingMore = false,
                        hasMore = page.hasMore,
                        nextOffset = page.nextOffset,
                        error = null,
                        loaded = true,
                    ))
                }
                persistUnviewedHomeCache(owner, combined)
            }.onFailure { error ->
                startupCacheActive = false
                startupCacheOwnerKey = null
                mutableState.update { current ->
                    current.copy(home = current.home.copy(
                        loading = false,
                        loadingMore = false,
                        loaded = true,
                        error = readableFailure(error as Exception, "加载推荐"),
                    ))
                }
            }
        }
    }

    internal fun onHomeCardViewed(cardId: String) {
        if (cardId.isBlank() || cardId == lastViewedHomeCardId) return
        lastViewedHomeCardId = cardId
        if (state.value.homeFeed != HomeFeed.GUESS) return
        val items = state.value.home.items
        if (items.size <= 1) return
        persistUnviewedHomeCache(accounts.ownerKey, items)
    }

    private fun persistUnviewedHomeCache(owner: String?, items: List<DramaCard>) {
        if (items.isEmpty()) return
        val historyKey = runCatching { accounts.recommendationHistoryKey(owner) }.getOrNull() ?: return
        val viewedIdx = lastViewedHomeCardId?.let { id -> items.indexOfFirst { it.id == id } } ?: -1
        val toCache = if (viewedIdx in 0 until items.lastIndex) {
            items.drop(viewedIdx + 1)
        } else {
            items
        }.take(12)
        if (toCache.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            recommendationHistory.rememberHomeCards(historyKey, toCache)
        }
    }

    fun selectTab(tab: AppTab) {
        // 离开首页就不再需要推荐流的预热和回看缓存了。
        if (tab != AppTab.HOME) { discardRecommendPreload(); discardParkedPreviews() }
        navigate(tab, rememberOrigin = true)
    }

    private fun navigate(tab: AppTab, rememberOrigin: Boolean) {
        val enteringSearchFresh = rememberOrigin && tab == AppTab.SEARCH && state.value.tab != AppTab.SEARCH
        if (enteringSearchFresh) {
            searchOrigin = state.value.tab
            suggestionJob?.cancel()
            cancelSearch()
        }
        if (rememberOrigin && tab == AppTab.RANK && state.value.tab != AppTab.RANK) rankOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.NEW_DRAMA_CALENDAR && state.value.tab != AppTab.NEW_DRAMA_CALENDAR) calendarOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.ACCOUNT && state.value.tab != AppTab.ACCOUNT) {
            if (!(state.value.tab == AppTab.ACCOUNT_SETTINGS && accountSettingsOrigin == AppTab.ACCOUNT)) {
                accountOrigin = state.value.tab
            }
        }
        if (rememberOrigin && tab == AppTab.SETTINGS && state.value.tab != AppTab.SETTINGS) settingsOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.THEME_STYLE && state.value.tab != AppTab.THEME_STYLE) themeOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.PLAYBACK_SETTINGS && state.value.tab != AppTab.PLAYBACK_SETTINGS) playbackSettingsOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.ACCOUNT_SETTINGS && state.value.tab != AppTab.ACCOUNT_SETTINGS) {
            if (!(state.value.tab == AppTab.ACCOUNT && accountOrigin == AppTab.ACCOUNT_SETTINGS)) {
                accountSettingsOrigin = state.value.tab
            }
        }
        if (rememberOrigin && tab == AppTab.STORAGE_SETTINGS && state.value.tab != AppTab.STORAGE_SETTINGS) storageSettingsOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.DOWNLOADS && state.value.tab != AppTab.DOWNLOADS) downloadsOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.DOWNLOAD_SETTINGS && state.value.tab != AppTab.DOWNLOAD_SETTINGS) downloadSettingsOrigin = state.value.tab
        if (rememberOrigin && tab == AppTab.ABOUT && state.value.tab != AppTab.ABOUT) aboutOrigin = state.value.tab
        if (rememberOrigin && tab in setOf(AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES) && state.value.tab !in setOf(AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES)) myLibraryOrigin = state.value.tab
        if (rememberOrigin && tab in setOf(AppTab.HISTORY, AppTab.FAVORITES) && state.value.tab !in setOf(AppTab.HISTORY, AppTab.FAVORITES, AppTab.ACCOUNT)) libraryOrigin = state.value.tab
        if (state.value.selectedCard != null) backToSearch()
        mutableState.update {
            if (enteringSearchFresh) {
                it.copy(
                    tab = tab,
                    query = "",
                    searchedQuery = "",
                    results = emptyList(),
                    suggestions = emptyList(),
                    searchError = null,
                    hasMore = false,
                    nextOffset = 0,
                )
            } else {
                it.copy(tab = tab)
            }
        }
        when (tab) {
            AppTab.HOME -> if ((!state.value.home.loaded && !state.value.home.loading) ||
                (startupCacheActive && homeJob?.isActive != true && startupHomeJob?.isActive != true)) refreshHome()
            AppTab.PLAY_HISTORY, AppTab.HISTORY, AppTab.FAVORITES -> {
                val account = accounts.state.value
                val now = android.os.SystemClock.elapsedRealtime()
                val cloudPage = tab == AppTab.FAVORITES && state.value.libraryCloud
                if (!cloudPage && account.sessionStatus == AccountSessionStatus.LOGGED_IN && !account.busy &&
                    (account.profile?.id != lastLibraryRefreshOwner || now - lastLibraryRefreshAt >= 60_000)) {
                    lastLibraryRefreshOwner = account.profile?.id
                    lastLibraryRefreshAt = now
                    accounts.refresh()
                }
            }
            AppTab.CATEGORY -> if (!state.value.category.loaded && !state.value.category.loading) {
                reloadFilters()
                applyBrowse()
            }
            else -> Unit
        }
    }

    fun selectHomeFeed(feed: HomeFeed) {
        if (state.value.homeFeed == feed && state.value.home.loaded) return
        // 换频道就换了候选，旧的预热和回看缓存不再对题。
        discardRecommendPreload()
        discardParkedPreviews()
        mutableState.update { it.copy(homeFeed = feed) }
        refreshHome()
    }

    fun refreshHome() = requestHome(false)
    fun loadMoreHome() = requestHome(true)

    fun retryHome() {
        if (state.value.home.loading || state.value.home.loadingMore) return
        requestHome(append = false, retry = true)
    }

    private fun requestHome(append: Boolean, retry: Boolean = false) {
        val current = state.value
        val guess = current.homeFeed == HomeFeed.GUESS
        val owner = if (guess) accounts.ownerKey else null
        if (append && (current.home.loading || current.home.loadingMore || !current.home.hasMore)) return
        val continuing = append && (!guess || guessPager?.owner == owner)
        val retryEmpty = retry && current.home.items.isEmpty()
        val version = ++homeVersion
        if (!append) {
            startupHomeJob?.cancel()
            startupCacheActive = false
            startupCacheOwnerKey = null
        }
        homeJob?.cancel()
        val previous = if (continuing) current.home else FeedState()
        mutableState.update { it.copy(home = previous.copy(loading = !continuing, loadingMore = continuing, error = null)) }
        homeJob = viewModelScope.launch {
            val home = try {
                val page = if (guess) guessPage(continuing, owner, retryEmpty)
                    else repository.discover(current.homeFeed, previous.nextOffset, previous.items.map { it.id })
                mergePage(previous, page, continuing)
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                previous.copy(loading = false, loadingMore = false, loaded = true,
                    error = readableFailure(error, if (guess) "加载推荐" else "加载首页"))
            }
            if (version != homeVersion || !currentCoroutineContext().isActive) return@launch
            if (guess && owner != accounts.ownerKey) refreshHome()
            else {
                mutableState.update { it.copy(home = home) }
                if (guess && home.error == null && home.items.isNotEmpty()) {
                    persistUnviewedHomeCache(owner, home.items)
                }
            }
        }
    }

    /** Signed in: the account's own feed; otherwise the anonymous one. A changed owner restarts the round. */
    private suspend fun guessPage(append: Boolean, owner: String?, retryEmpty: Boolean): DramaPage {
        val pager = guessPager?.takeIf { it.owner == owner && (append || (retryEmpty && it.canRetryEmptyPage)) }
            ?: run {
                val previous = guessPager
                val historyKey = accounts.recommendationHistoryKey(owner)
                val firstLoadForOwner = loadedRecommendationOwners.add(historyKey)
                val activeCheckpoint = previous?.takeIf { it.owner == owner }?.activeCheckpoint()
                GuessFeedPager(
                    owner = owner,
                    fetch = accounts::recommendations,
                    previous = previous,
                    history = recommendationHistory,
                    historyKey = historyKey,
                    restoreCheckpoint = firstLoadForOwner,
                    initialCheckpoint = activeCheckpoint,
                    pullRefresh = !firstLoadForOwner,
                    fallbackOldestOnEmpty = true,
                    onImpressions = { impressionOwner, impressions ->
                        viewModelScope.launch { accounts.reportRecommendationImpressions(impressionOwner, impressions) }
                    },
                ).also { guessPager = it }
            }
        var page = pager.next(autoContinueEmpty = !append && !retryEmpty)
        // 刷新时去重把推荐池耗尽（空页且已看记录非空）：清掉记录重开一轮，宁可重看也不卡死在错误页上。
        // 重建时不带 previous（seen 全新），也不恢复 checkpoint（clear 已把记录清空）。
        if (!append && page.items.isEmpty() && pager.rememberedCount > 0) {
            recommendationHistory.clear(accounts.recommendationHistoryKey(owner))
            val fresh = GuessFeedPager(
                owner = owner,
                fetch = accounts::recommendations,
                previous = null,
                history = null,
                fallbackOldestOnEmpty = true,
                onImpressions = { impressionOwner, impressions ->
                    viewModelScope.launch { accounts.reportRecommendationImpressions(impressionOwner, impressions) }
                },
            ).also { guessPager = it }
            page = fresh.next(autoContinueEmpty = true)
            // 重开一轮仍只回到空页：上游真的没有更多内容了，回到错误提示。
            if (page.items.isEmpty()) throw NoNewRecommendationsException(pager.rememberedCount)
        }
        return page
    }

    fun changeGenre(genre: String) {
        if (genre !in setOf("short_play", "comic_series", "ai_series")) return
        if (genre == state.value.browseDraft.genre) return
        mutableState.update { it.copy(browseDraft = BrowseSelection(genre), filterGroups = emptyList(), filtersError = null) }
        reloadFilters()
        applyBrowse()
    }

    fun selectFilter(key: String, value: String) {
        if (key !in setOf("theme", "setting", "background", "sort", "gender", "status", "days")) return
        mutableState.update {
            val options = it.browseDraft.options.toMutableMap()
            if (value.isBlank() || options[key] == value) options.remove(key) else options[key] = value
            it.copy(browseDraft = it.browseDraft.copy(options = options.toMap()))
        }
    }

    fun reloadFilters() {
        val genre = state.value.browseDraft.genre
        val version = ++filtersVersion
        filtersJob?.cancel()
        mutableState.update { it.copy(filtersLoading = true, filtersError = null) }
        filtersJob = viewModelScope.launch {
            try {
                val groups = repository.filters(genre)
                if (version != filtersVersion || !currentCoroutineContext().isActive) return@launch
                mutableState.update { it.copy(filterGroups = groups, filtersLoading = false) }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (version == filtersVersion) mutableState.update { it.copy(filtersLoading = false,
                    filtersError = readableFailure(error, "获取筛选条件")) }
            }
        }
    }

    fun applyBrowse() {
        mutableState.update { it.copy(browseApplied = it.browseDraft.copy(options = it.browseDraft.options.toMap())) }
        requestBrowse(false)
    }

    fun resetBrowse() {
        mutableState.update { it.copy(browseDraft = BrowseSelection(it.browseDraft.genre)) }
        applyBrowse()
    }

    /** Drops unapplied filter choices (e.g. a filter sheet dismissed without 查看结果). */
    fun discardBrowseDraft() {
        mutableState.update {
            if (it.browseDraft == it.browseApplied) it
            else it.copy(browseDraft = it.browseApplied.copy(options = it.browseApplied.options.toMap()))
        }
    }

    fun loadMoreBrowse() {
        if (state.value.browseDraft != state.value.browseApplied) return
        requestBrowse(true)
    }

    private fun requestBrowse(append: Boolean) {
        val current = state.value
        if (append && (current.category.loading || current.category.loadingMore || !current.category.hasMore)) return
        val version = ++categoryVersion
        categoryJob?.cancel()
        val previous = if (append) current.category else FeedState()
        val selection = current.browseApplied
        mutableState.update { it.copy(category = previous.copy(loading = !append, loadingMore = append, error = null)) }
        categoryJob = viewModelScope.launch {
            try {
                val page = repository.browse(selection, if (append) previous.nextOffset else 0, previous.items.map { it.id })
                if (version != categoryVersion || !currentCoroutineContext().isActive) return@launch
                mutableState.update { it.copy(category = mergePage(previous, page, append)) }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (version == categoryVersion) mutableState.update { it.copy(category = previous.copy(
                    loading = false, loadingMore = false, loaded = true, error = readableFailure(error, "加载分类"))) }
            }
        }
    }

    private fun mergePage(previous: FeedState, page: DramaPage, append: Boolean): FeedState {
        val items = ((if (append) previous.items else emptyList()) + page.items).distinctBy { it.id }
        val advances = page.nextOffset > (if (append) previous.nextOffset else -1)
        val added = !append || items.size > previous.items.size
        return FeedState(items = items, hasMore = page.hasMore && advances && added,
            nextOffset = page.nextOffset, loaded = true)
    }

    /** Unified favorite toggle: guest writes locally; signed-in writes to cloud; removal clears both local and cloud. */
    fun toggleFavorite(card: DramaCard) {
        val detail = state.value.detail?.takeIf { it.id == card.id }
        val target = if (detail == null) card else cardFor(detail)
        val acc = accounts.state.value
        val owner = accounts.ownerKey
        val signedIn = acc.sessionStatus == AccountSessionStatus.LOGGED_IN && acc.profile != null && owner != null
        if (target.id in acc.favoriteUncertainIds) {
            if (signedIn) {
                accounts.resolveFavorite(target.id)
            } else {
                accounts.refresh()
            }
            return
        }
        val onDevice = state.value.favorites.any { it.card.id == target.id }
        val inAccount = state.value.historyOwnerId != null &&
            (acc.favorites.any { it.card.id == target.id } || target.id in acc.favoriteUncertainIds)
        if (onDevice || inAccount) {
            removeFavorite(target)
        } else if (signedIn) {
            accounts.setFavorite(target, add = true, expectedOwner = owner)
        } else {
            library.toggleFavorite(target)
        }
    }

    /** Removes a favorite from both device and signed-in account so no ghost copy remains. */
    fun removeFavorite(card: DramaCard) {
        val acc = accounts.state.value
        val owner = accounts.ownerKey
        val signedIn = acc.sessionStatus == AccountSessionStatus.LOGGED_IN && acc.profile != null && owner != null
        val onDevice = state.value.favorites.any { it.card.id == card.id }
        val inAccount = state.value.historyOwnerId != null &&
            (acc.favorites.any { it.card.id == card.id } || card.id in acc.favoriteUncertainIds)
        if (onDevice) library.removeFavorite(card.id)
        if (inAccount && signedIn) {
            if (card.id in acc.favoriteUncertainIds) accounts.resolveFavorite(card.id)
            else accounts.setFavorite(card, add = false, expectedOwner = owner)
        }
    }
    fun removeHistory(id: String) {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        val entry = view.history.firstOrNull { it.card.id == id } ?: return
        library.forHistoryOwner(view.historyOwnerId).deleteHistory(entry)
    }
    fun reloadLibrary() {
        library.reload()
        val account = accounts.state.value
        account.profile?.id?.let { library.forHistoryOwner(it).reload() }
        if (account.profile != null && !account.busy) accounts.refresh()
    }
    /** Automatically refreshes cloud favorites when cached entries still hold placeholder IDs (`剧集 <id>`). */
    fun backfillPlaceholderFavoritesIfNeeded() {
        val account = accounts.state.value
        if (account.sessionStatus != AccountSessionStatus.LOGGED_IN || account.busy) return
        if (account.favorites.any { !it.hasKnownTitle || it.card.cover.isBlank() }) {
            accounts.refresh()
        }
    }
    fun clearFavorites() = library.clearFavorites()
    fun removeLocalFavorite(id: String) = library.removeFavorite(id)
    fun clearHistory() {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        library.forHistoryOwner(view.historyOwnerId).clearHistory(view.history)
    }
    fun openLibrary(entry: LibraryEntry) {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        val resume = view.libraryResumeFor(entry.card.id)
        openDramaInternal(entry.card, resume, returnsToDetail = resume == null)
    }
    fun setAutoPlayNext(enabled: Boolean) {
        preferences.edit().putBoolean("auto_play_next", enabled).apply()
        mutableState.update { it.copy(autoPlayNext = enabled) }
        if (!enabled) {
            val queued = state.value.queuedNextVideo
            if (queued != null) {
                mutableState.update { it.copy(queuedNextVideo = null) }
                releaseVideo(queued)
            }
        } else if (state.value.preloadNext) {
            prefetchAttemptedFor = -1
            prefetchNext()
        }
    }
    fun setPreloadNext(enabled: Boolean) {
        preferences.edit().putBoolean("preload_next", enabled).apply()
        mutableState.update { it.copy(preloadNext = enabled) }
        if (enabled) { prefetchAttemptedFor = -1; prefetchNext(); prefetchPrevious() } else discardPrefetch()
    }

    fun setPreloadRecommend(enabled: Boolean) {
        preferences.edit().putBoolean("preload_recommend", enabled).apply()
        mutableState.update { it.copy(preloadRecommend = enabled) }
        if (!enabled) { discardRecommendPreload(); discardParkedPreviews() }
    }

    /**
     * 为推荐流里的下一部剧预热首集：只读文档头部和一小段前缀，不整集下载。
     *
     * 预热写入的数据挂在这样一次会话上，会话一关就被删掉（`ProgressiveMedia.Session.close()`），
     * 所以这些槽位要一直持有到用户真的点开它，或者明确离开推荐流。
     */
    internal fun preloadRecommendedFirstEpisode(card: DramaCard?, enabled: Boolean) {
        if (!enabled) { discardRecommendPreload(); return }
        if (card == null) return
        // 已经有了就把它挪到最近使用的一端，滑动来回时不重复取流。
        val existing = recommendSlots.indexOfFirst { it.card.id == card.id }
        if (existing >= 0) {
            if (existing != recommendSlots.lastIndex) recommendSlots.addLast(recommendSlots.removeAt(existing))
            return
        }
        val slot = RecommendSlot(card, EpisodePreload(card.id, ::releaseVideo))
        recommendSlots.addLast(slot)
        while (recommendSlots.size > RecommendPreloadSlots) discardRecommendSlot(recommendSlots.removeFirst())
        slot.preload.start(viewModelScope,
            prepare = {
                val detail = repository.details(card)
                val first = detail.episodes.first()
                slot.episodeId = first.id
                // 带上当前画质：这个会话之后会直接移交播放器，不能绕过用户的画质设置。
                repository.prepare(first, detail.id, allowFallback = false,
                    quality = state.value.playbackQuality) { _, _, _ -> }
            },
            warm = repository::warmNext,
            // 这里不接管：预热只是为了把前缀读进会话，播放仍由 startEpisode 按需取用。
            onReady = { false })
    }

    private fun discardRecommendSlot(slot: RecommendSlot) {
        slot.preload.discard()
    }

    /**
     * 沉浸预览取用推荐预热槽里这部剧的首集。
     *
     * 命中已备好的会话就省一次取流和索引探测；还在准备中就等同一个请求完成（不另发一套，
     * 也不和预热抢节流锁）；预热失败返回 null，由调用方回退到原来的 prepare 路径。
     * 取走即从槽位移除，之后由预览自己持有到播完。
     */
    internal suspend fun takePreparedRecommendation(card: DramaCard): PreparedVideo? {
        val slot = recommendSlots.firstOrNull { it.card.id == card.id } ?: return null
        try {
            return slot.preload.awaitVideo()
        } finally {
            // 快速连滑会频繁取消这里的等待；取消路径也要移除槽位，
            // 否则留下一个已 discard 的死槽，同部剧的预热会被它一直挡住。
            recommendSlots.remove(slot)
        }
    }

    private fun discardRecommendPreload() {
        while (recommendSlots.isNotEmpty()) discardRecommendSlot(recommendSlots.removeFirst())
    }

    /** 预览划走时上交会话；收下返回 true，调用方就不再自己关闭。path 型本地文件秒开，不用 park。 */
    internal fun parkPreview(cardId: String?, video: PreparedVideo?): Boolean {
        if (cardId == null || video?.session == null) return false
        // 会话已被当前正式播放持有（「立即播放」消费 park 后 onDispose 再确认的形态）：
        // 不入队也不关闭，所有权本就在播放器手里，否则会留下指向已销毁会话的死条目。
        if (state.value.video?.session === video.session) return true
        // 同一部已有旧会话就换新的；完全相同的实例说明已经上交过（「立即播放」先 park、
        // onDispose 再确认），直接收下，避免同一会话被 park 和播放器双重持有。
        val duplicate = parkedPreviews.indexOfFirst { it.cardId == cardId }
        if (duplicate >= 0) {
            if (parkedPreviews[duplicate].video === video) return true
            releaseVideo(parkedPreviews.removeAt(duplicate).video)
        }
        parkedPreviews.addLast(ParkedPreview(cardId, video))
        while (parkedPreviews.size > ParkedPreviewSlots) releaseVideo(parkedPreviews.removeFirst().video)
        return true
    }

    private fun takeParkedPreview(cardId: String): PreparedVideo? {
        val index = parkedPreviews.indexOfFirst { it.cardId == cardId }
        if (index < 0) return null
        return parkedPreviews.removeAt(index).video
    }

    internal fun discardParkedPreviews() {
        while (parkedPreviews.isNotEmpty()) releaseVideo(parkedPreviews.removeFirst().video)
    }

    fun setAutoPictureInPicture(enabled: Boolean) {
        preferences.edit { putBoolean("auto_picture_in_picture", enabled) }
        mutableState.update { it.copy(autoPictureInPicture = enabled) }
    }

    fun setBackgroundPlayback(enabled: Boolean) {
        preferences.edit { putBoolean("background_playback", enabled) }
        mutableState.update { it.copy(backgroundPlayback = enabled) }
        showPlayerNotice(if (enabled) "已开启后台播放（息屏/切后台继续听剧）" else "已关闭后台播放")
    }

    fun setPortraitHideStatusBar(enabled: Boolean) {
        preferences.edit { putBoolean("portrait_hide_status_bar", enabled) }
        mutableState.update { it.copy(portraitHideStatusBar = enabled) }
    }

    fun reportPlayerPlaying(playing: Boolean) {
        playerCurrentlyPlaying = playing
    }

    fun showPlayerNotice(text: String) {
        playerNoticeJob?.cancel()
        mutableState.update { it.copy(playerNotice = text) }
        playerNoticeJob = viewModelScope.launch {
            delay(2_600L)
            mutableState.update { if (it.playerNotice == text) it.copy(playerNotice = null) else it }
        }
    }

    fun setSleepTimerOff(silent: Boolean = false) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        val wasBlocking = state.value.sleepTimer.blocksAutoAdvance
        mutableState.update {
            it.copy(sleepTimer = it.sleepTimer.copy(mode = SleepTimerMode.Off, waitingForEpisodeEnd = false, remainingSeconds = 0))
        }
        if (wasBlocking && state.value.preloadNext && state.value.autoPlayNext) {
            prefetchAttemptedFor = -1
            prefetchNext()
        }
        if (!silent) showPlayerNotice("已关闭定时暂停")
    }

    fun setSleepTimerEndOfEpisode() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        mutableState.update {
            it.copy(sleepTimer = it.sleepTimer.copy(mode = SleepTimerMode.EndOfEpisode, waitingForEpisodeEnd = false, remainingSeconds = 0))
        }
        discardPrefetch()
        showPlayerNotice("已设为播完本集后自动暂停")
    }

    fun setSleepTimerPresetMinutes(minutes: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        val deadline = now + minutes.coerceAtLeast(1) * 60_000L
        startSleepCountdown(deadline, "${minutes}分钟", minutes, now)
        val tail = if (state.value.sleepTimer.finishCurrentEpisodeAfterCountdown) "播完当前集暂停" else "自动暂停"
        showPlayerNotice("已开启：${minutes} 分钟后$tail")
    }

    fun setSleepTimerCustomDuration(hours: Int, minutes: Int) {
        val now = android.os.SystemClock.elapsedRealtime()
        val spec = SleepTimerRules.durationDeadline(now, hours, minutes)
        startSleepCountdown(spec.deadlineElapsedMs, spec.label, null, now)
        val tail = if (state.value.sleepTimer.finishCurrentEpisodeAfterCountdown) "播完当前集暂停" else "自动暂停"
        showPlayerNotice("已设为 ${spec.label}后$tail")
    }

    fun setSleepTimerCustomClock(hour: Int, minute: Int) {
        val nowWall = System.currentTimeMillis()
        val nowElapsed = android.os.SystemClock.elapsedRealtime()
        val spec = SleepTimerRules.clockDeadline(nowWall, nowElapsed, hour, minute)
        startSleepCountdown(spec.deadlineElapsedMs, spec.label, null, nowElapsed)
        val tail = if (state.value.sleepTimer.finishCurrentEpisodeAfterCountdown) "播完当前集暂停" else "自动暂停"
        showPlayerNotice("已设为 ${spec.label} $tail")
    }

    fun setSleepTimerFinishCurrentEpisode(enabled: Boolean) {
        preferences.edit { putBoolean("sleep_timer_finish_episode", enabled) }
        val wasWaiting = state.value.sleepTimer.waitingForEpisodeEnd
        mutableState.update {
            it.copy(sleepTimer = it.sleepTimer.copy(finishCurrentEpisodeAfterCountdown = enabled))
        }
        if (!enabled && wasWaiting) {
            triggerSleepTimerPause("定时关闭已生效，已自动暂停")
        }
    }

    private fun startSleepCountdown(deadlineElapsedMs: Long, label: String, presetMinutes: Int?, nowElapsedMs: Long) {
        sleepTimerJob?.cancel()
        val wasBlocking = state.value.sleepTimer.blocksAutoAdvance
        val initialRemaining = SleepTimerRules.remainingSeconds(deadlineElapsedMs, nowElapsedMs)
        mutableState.update {
            it.copy(
                sleepTimer = it.sleepTimer.copy(
                    mode = SleepTimerMode.Countdown(deadlineElapsedMs, label, presetMinutes),
                    waitingForEpisodeEnd = false,
                    remainingSeconds = initialRemaining,
                )
            )
        }
        if (wasBlocking && state.value.preloadNext && state.value.autoPlayNext) {
            prefetchAttemptedFor = -1
            prefetchNext()
        }
        sleepTimerJob = viewModelScope.launch {
            while (isActive) {
                delay(1_000L)
                val current = state.value.sleepTimer
                val countdown = current.mode as? SleepTimerMode.Countdown ?: break
                if (countdown.deadlineElapsedMs != deadlineElapsedMs || current.waitingForEpisodeEnd) break
                val left = SleepTimerRules.remainingSeconds(deadlineElapsedMs, android.os.SystemClock.elapsedRealtime())
                if (left > 0) {
                    mutableState.update { st ->
                        if ((st.sleepTimer.mode as? SleepTimerMode.Countdown)?.deadlineElapsedMs == deadlineElapsedMs) {
                            st.copy(sleepTimer = st.sleepTimer.copy(remainingSeconds = left))
                        } else st
                    }
                } else {
                    val action = SleepTimerRules.expiryAction(
                        finishCurrentEpisode = current.finishCurrentEpisodeAfterCountdown,
                        isActivelyPlaying = playerCurrentlyPlaying,
                    )
                    if (action == SleepTimerExpiryAction.WAIT_FOR_EPISODE_END) {
                        mutableState.update { st ->
                            st.copy(sleepTimer = st.sleepTimer.copy(waitingForEpisodeEnd = true, remainingSeconds = 0))
                        }
                        discardPrefetch()
                        showPlayerNotice("定时已到，将在本集播完后自动暂停")
                    } else {
                        triggerSleepTimerPause("定时关闭已到时，已自动暂停")
                    }
                    break
                }
            }
        }
    }

    private fun triggerSleepTimerPause(notice: String) {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        mutableState.update {
            it.copy(
                sleepTimer = it.sleepTimer.copy(mode = SleepTimerMode.Off, waitingForEpisodeEnd = false, remainingSeconds = 0),
                sleepTimerPauseToken = it.sleepTimerPauseToken + 1,
                resumePlayWhenReady = false,
                playbackStatus = notice,
            )
        }
        showPlayerNotice(notice)
    }

    fun setThemeStyle(style: AppThemeStyle) {
        preferences.edit { putString(ThemePreferences.STYLE, style.key) }
        mutableState.update { it.copy(themeStyle = style) }
    }
    fun setNavBarStyle(style: NavBarStyle) {
        preferences.edit { putString(ThemePreferences.NAV_BAR_STYLE, style.key) }
        mutableState.update { it.copy(navBarStyle = style) }
    }
    fun setThemeMode(mode: ThemeMode) {
        preferences.edit { putString(ThemePreferences.MODE, mode.key) }
        mutableState.update { it.copy(themeMode = mode) }
    }
    /** Answers the first-launch picker. A null [choice] keeps the current style ("暂不选择"). Shown only once. */
    fun completeThemeOnboarding(choice: AppThemeStyle?) {
        preferences.edit {
            if (choice != null) putString(ThemePreferences.STYLE, choice.key)
            putBoolean(ThemePreferences.ONBOARDING_DONE, true)
            putInt(ThemePreferences.ONBOARDING_VERSION, ThemePreferences.CURRENT_ONBOARDING_VERSION)
        }
        mutableState.update {
            val style = choice ?: it.themeStyle
            it.copy(themeStyle = style, themeOnboardingPending = false,
                themeHint = themeAppliedMessage(style, chosen = choice != null))
        }
    }
    fun consumeThemeHint() = mutableState.update { it.copy(themeHint = null) }

    fun setPlaybackSpeed(speed: Float) {
        if (speed !in PlaybackSpeeds) return
        preferences.edit { putFloat("playback_speed", speed) }
        mutableState.update { it.copy(playbackSpeed = speed) }
    }

    /** Updates the persisted default quality from settings without starting or reopening playback. */
    fun setDefaultPlaybackQuality(quality: String) {
        if (quality !in PlaybackQualities || quality == state.value.playbackQuality) return
        discardPrefetch()
        preferences.edit { putString("playback_quality", quality) }
        mutableState.update { it.copy(playbackQuality = quality) }
    }

    /** 弹幕开关; the panel's own switch and the player's chip both land here. */
    fun setDanmakuEnabled(enabled: Boolean) = setDanmaku(state.value.danmaku.copy(enabled = enabled))

    /** Stores every danmaku preference at once; values are clamped before they reach disk. */
    fun setDanmaku(settings: DanmakuSettings) {
        val next = settings.normalized()
        preferences.edit {
            putBoolean("danmaku_enabled", next.enabled)
            putInt("danmaku_coverage_permille", DanmakuPrefs.coveragePermille(next.coverage))
            putInt("danmaku_font", next.font)
            putInt("danmaku_opacity", next.opacity)
            putInt("danmaku_effect", next.effect)
            putInt("danmaku_speed", next.speed)
            putInt("danmaku_density_v2", next.density)
            putString("danmaku_blocked_words", DanmakuPrefs.encodeBlockedWords(next.blockedWords))
        }
        mutableState.update { it.copy(danmaku = next) }
    }

    private fun loadPlayerGestures(): PlayerGestureSettings {
        val middle = preferences.getString(PlayerGestureSettings.PREF_MIDDLE_VERTICAL, null)
        return PlayerGestureSettings.fromStored(
            left = preferences.getString(PlayerGestureSettings.PREF_LEFT_VERTICAL, null),
            right = preferences.getString(PlayerGestureSettings.PREF_RIGHT_VERTICAL, null),
            horizontal = preferences.getString(PlayerGestureSettings.PREF_HORIZONTAL, null),
            middle = middle,
        ).also { settings ->
            if (middle == null && settings.middleVertical == LandscapeVerticalGesture.NONE) {
                // Retain the migrated setting if the user later changes an outer region.
                preferences.edit { putString(PlayerGestureSettings.PREF_MIDDLE_VERTICAL, settings.middleVertical.key) }
            }
        }
    }

    fun setLandscapeLeftGesture(gesture: LandscapeVerticalGesture) {
        preferences.edit { putString(PlayerGestureSettings.PREF_LEFT_VERTICAL, gesture.key) }
        mutableState.update { it.copy(playerGestures = it.playerGestures.copy(leftVertical = gesture)) }
    }

    fun setLandscapeMiddleGesture(gesture: LandscapeVerticalGesture) {
        preferences.edit { putString(PlayerGestureSettings.PREF_MIDDLE_VERTICAL, gesture.key) }
        mutableState.update { it.copy(playerGestures = it.playerGestures.copy(middleVertical = gesture)) }
    }

    fun setLandscapeRightGesture(gesture: LandscapeVerticalGesture) {
        preferences.edit { putString(PlayerGestureSettings.PREF_RIGHT_VERTICAL, gesture.key) }
        mutableState.update { it.copy(playerGestures = it.playerGestures.copy(rightVertical = gesture)) }
    }

    fun setLandscapeHorizontalGesture(gesture: LandscapeHorizontalGesture) {
        preferences.edit { putString(PlayerGestureSettings.PREF_HORIZONTAL, gesture.key) }
        mutableState.update { it.copy(playerGestures = it.playerGestures.copy(horizontal = gesture)) }
    }

    fun updateQuery(value: String) {
        if (value.isEmpty()) {
            suggestionJob?.cancel()
            cancelSearch()
            mutableState.update {
                it.copy(
                    query = "",
                    searchedQuery = "",
                    results = emptyList(),
                    suggestions = emptyList(),
                    searchError = null,
                    hasMore = false,
                    nextOffset = 0,
                )
            }
            return
        }
        mutableState.update { it.copy(query = value) }
        suggestionJob?.cancel()
        val query = value.trim()
        if (query.isEmpty() || query == state.value.searchedQuery) { mutableState.update { it.copy(suggestions = emptyList()) }; return }
        suggestionJob = viewModelScope.launch {
            delay(250)
            // Optional help while typing: a failure simply shows no suggestions.
            val rows = try { repository.suggestions(query) }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { emptyList() }
            if (state.value.query.trim() == query) mutableState.update { it.copy(suggestions = rows) }
        }
    }

    fun pickSuggestion(value: String) {
        suggestionJob?.cancel()
        mutableState.update { it.copy(query = value, suggestions = emptyList()) }
        search()
    }

    fun removeSearchHistory(term: String) {
        val next = state.value.searchHistory.filterNot { it == term }
        saveSearchHistory(preferences, next)
        mutableState.update { it.copy(searchHistory = next) }
    }

    fun clearSearchHistory() {
        saveSearchHistory(preferences, emptyList())
        mutableState.update { it.copy(searchHistory = emptyList()) }
    }

    fun search() {
        val query = state.value.query.trim()
        if (query.isEmpty()) return
        suggestionJob?.cancel()
        mutableState.update { it.copy(suggestions = emptyList()) }
        cancelSearch()
        cancelDetailAndMedia()
        val nextHistory = recordSearchHistory(state.value.searchHistory, query)
        saveSearchHistory(preferences, nextHistory)
        val version = ++searchVersion
        mutableState.update { it.copy(tab = AppTab.SEARCH, query = query, searchedQuery = query,
            searchHistory = nextHistory,
            results = emptyList(), searching = true, loadingMore = false, hasMore = false, nextOffset = 0,
            searchError = null, selectedCard = null, detail = null, reviewFirstPage = null, video = null, queuedNextVideo = null,
            preparing = false, playbackError = null, firstFrameRendered = false, playerOpen = false,
            detailReturnsToPlayer = false, lastTransitionAutomatic = false, offlinePlayback = false) }
        searchJob = viewModelScope.launch {
            try {
                val page = repository.search(query, 0)
                if (version != searchVersion || !currentCoroutineContext().isActive) return@launch
                mutableState.update {
                    it.copy(results = page.items.distinctBy(DramaCard::id), searching = false,
                        hasMore = page.hasMore, nextOffset = page.nextOffset)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == searchVersion) mutableState.update {
                    it.copy(searching = false, searchError = readableFailure(error, "搜索"))
                }
            }
        }
    }

    fun loadMore() {
        val current = state.value
        if (current.searching || current.loadingMore || !current.hasMore || current.selectedCard != null) return
        val version = ++searchVersion
        mutableState.update { it.copy(loadingMore = true, searchError = null) }
        searchJob = viewModelScope.launch {
            try {
                val page = repository.search(current.searchedQuery, current.nextOffset)
                if (version != searchVersion || !currentCoroutineContext().isActive) return@launch
                mutableState.update {
                    val merged = (it.results + page.items).distinctBy(DramaCard::id)
                    it.copy(results = merged, loadingMore = false, nextOffset = page.nextOffset,
                        hasMore = page.hasMore && page.nextOffset > current.nextOffset && merged.size > it.results.size)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == searchVersion) mutableState.update {
                    it.copy(loadingMore = false, searchError = readableFailure(error, "加载更多"))
                }
            }
        }
    }

    fun cancelSearch() {
        ++searchVersion
        searchJob?.cancel()
        mutableState.update { it.copy(searching = false, loadingMore = false) }
    }

    /** 沉浸暗场 preview: the episode list plus episode 1's progressive session. Writes no history or progress. */
    internal suspend fun previewFirstEpisode(card: DramaCard): Pair<DramaDetail, PreparedVideo> {
        val detail = repository.details(card)
        val first = detail.episodes.first()
        // 往回滑命中 park（刚看过的）；往前滑命中预热槽；都没有才真正取流。
        val prepared = takeParkedPreview(card.id)
            ?: takePreparedRecommendation(card)
            ?: repository.prepare(first, detail.id, allowFallback = false) { _, _, _ -> }
        return detail to prepared
    }

    /** Fast preview path when the feed card already includes episode 1's vid (skips serial details() RTT). */
    internal suspend fun prepareFastPreviewEpisode(card: DramaCard): PreparedVideo? {
        // park / 预热槽命中的会话同样从这里交出，避免被 vid 直取的快速路径绕过。
        val reused = takeParkedPreview(card.id) ?: takePreparedRecommendation(card)
        if (reused != null) return reused
        val vid = card.firstEpisodeVid.takeIf { it.isNotBlank() } ?: return null
        return repository.prepare(Episode(vid, 1, ""), card.id, allowFallback = false) { _, _, _ -> }
    }

    internal suspend fun previewCommentsDetail(card: DramaCard): DramaDetail = repository.details(card)

    /** Continues a feed preview in the full player at [positionMs] of [episode] instead of restarting it. */
    fun playFromPreview(
        card: DramaCard,
        episode: Episode,
        positionMs: Long,
        preloadedDetail: DramaDetail? = null,
    ) {
        val resume = LibraryEntry(card, episode.id, episode.index.coerceAtLeast(1), positionMs)
        if (preloadedDetail != null && preloadedDetail.id == card.id && preloadedDetail.episodes.isNotEmpty()) {
            val selected = preloadedDetail.episodes.indexOfFirst { it.id == episode.id }
                .takeIf { it >= 0 }
                ?: preloadedDetail.episodes.indexOfFirst { it.index == episode.index }.takeIf { it >= 0 }
                ?: 0
            openPreparedDrama(card, preloadedDetail, selected, resume = resume)
            return
        }
        openDramaInternal(card, resume, autoPlay = true, returnsToDetail = false)
    }

    internal fun playDownload(download: OfflineDownload) {
        if (download.state != DownloadState.COMPLETED) return
        val detail = downloadManager.downloads.value.lastOrNull { record ->
            record.series.id == download.series.id && record.series.episodes.any { it.id == download.episode.id }
        }?.series ?: download.series
        val selected = detail.episodes.indexOfFirst { it.id == download.episode.id }
        if (selected >= 0) openPreparedDrama(cardFor(detail), detail, selected, downloadId = download.id)
    }

    private fun openPreparedDrama(
        card: DramaCard,
        detail: DramaDetail,
        selected: Int,
        resume: LibraryEntry? = null,
        downloadId: String? = null,
    ) {
        val historyOwner = accounts.state.value.profile?.id
        detailHistoryOwner = historyOwner
        pendingLibrary = resume
        pendingAutoPlay = true
        cancelSearch()
        cancelDetailAndMedia()
        val version = ++detailVersion
        val position = resume?.positionMs?.coerceAtLeast(0)
        mutableState.update {
            it.copy(
                selectedCard = card, detail = detail, loadingDetail = false, detailError = null,
                related = emptyList(), reviewFirstPage = null, video = null, queuedNextVideo = null,
                preparing = false, preparationStage = "", playbackError = null, episodePosition = selected,
                playbackStatus = "", firstFrameRendered = false, resumePositionMs = position ?: 0,
                resumePlayWhenReady = true, playerOpen = true, detailReturnsToPlayer = false,
                playerReturnsToDetail = false, lastTransitionAutomatic = false, offlinePlayback = downloadId != null,
            )
        }
        if (downloadId == null) {
            library.refreshCard(cardFor(detail))
            if (historyOwner != null) library.forHistoryOwner(historyOwner).refreshCard(cardFor(detail))
        }
        startEpisode(selected, resumeOverrideMs = position, downloadId = downloadId)
        if (downloadId == null) loadRelatedWorks(card.id, version)
    }

    fun openDrama(card: DramaCard) = openDramaInternal(card, null, returnsToDetail = true)
    /** Opens the drama and starts its last-watched (or first) episode as soon as the episode list arrives. */
    fun playDrama(card: DramaCard) = openDramaInternal(card, null, autoPlay = true, returnsToDetail = false)

    private fun loadRelatedWorks(seriesId: String, version: Int) {
        relatedJob?.cancel()
        relatedJob = viewModelScope.launch {
            // Secondary content: a failure leaves the section out without affecting the drama itself.
            val works = try { repository.related(seriesId) }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { return@launch }
            if (version == detailVersion) mutableState.update { it.copy(related = works) }
            // The related plan carries no release date; look up the few upcoming works one by one.
            for (work in works.filter { it.upcoming }.take(3)) {
                val text = try { repository.upcomingRelease(work) }
                    catch (error: CancellationException) { throw error }
                    catch (_: Exception) { "" }
                if (text.isEmpty() || version != detailVersion) continue
                mutableState.update { state -> state.copy(related = state.related.map {
                    if (it.series.id == work.series.id) it.copy(releaseText = text) else it }) }
            }
        }
    }

    private fun openDramaInternal(
        card: DramaCard,
        resume: LibraryEntry?,
        autoPlay: Boolean = false,
        returnsToDetail: Boolean = true,
    ) {
        val historyOwner = accounts.state.value.profile?.id
        detailHistoryOwner = historyOwner
        pendingLibrary = resume
        pendingAutoPlay = autoPlay
        cancelSearch()
        cancelDetailAndMedia()
        val version = ++detailVersion
        mutableState.update {
            it.copy(selectedCard = card, detail = null, loadingDetail = true, detailError = null, related = emptyList(), reviewFirstPage = null,
                offlinePlayback = false,
                video = null, queuedNextVideo = null, preparing = false, preparationStage = "", playbackError = null,
                episodePosition = -1, playbackStatus = "", firstFrameRendered = false, resumePositionMs = 0,
                resumePlayWhenReady = true, playerOpen = false, detailReturnsToPlayer = false,
                playerReturnsToDetail = returnsToDetail, lastTransitionAutomatic = false)
        }
        loadRelatedWorks(card.id, version)
        detailJob = viewModelScope.launch {
            try {
                val detail = repository.details(card)
                if (version != detailVersion || !currentCoroutineContext().isActive || accounts.state.value.profile?.id != historyOwner) return@launch
                val watched = resume ?: visibleHistoryFor(card.id, historyOwner)
                val checkpoint = watched?.let { historyResume(detail.episodes, it) }
                val key = resumeKey(historyOwner, card.id)
                val lastId = preferences.getString("$key.episode", null)
                val lastIndex = preferences.getInt("$key.index", -1)
                val selected = checkpoint?.episodePosition ?: detail.episodes.indexOfFirst { it.id == lastId }.takeIf { it >= 0 }
                    ?: detail.episodes.indexOfFirst { it.index == lastIndex }.takeIf { it >= 0 } ?: 0
                val shouldAutoPlay = autoPlay || (resume != null && checkpoint != null && !checkpoint.seriesEnded)
                mutableState.update {
                    it.copy(
                        detail = detail,
                        loadingDetail = false,
                        episodePosition = selected,
                        playerReturnsToDetail = if (shouldAutoPlay) it.playerReturnsToDetail else true,
                    )
                }
                library.refreshCard(cardFor(detail))
                if (historyOwner != null) library.forHistoryOwner(historyOwner).refreshCard(cardFor(detail))
                if (shouldAutoPlay) {
                    playEpisode(selected, resumeOverrideMs = checkpoint?.positionMs)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == detailVersion) mutableState.update {
                    it.copy(loadingDetail = false, detailError = readableFailure(error, "获取剧集"))
                }
            }
        }
    }

    fun retryDetails() { state.value.selectedCard?.let { openDramaInternal(it, pendingLibrary, pendingAutoPlay) } }

    internal suspend fun preloadReviewSummary(seriesId: String) {
        if (state.value.detail?.id != seriesId || state.value.reviewFirstPage != null) return
        try {
            loadSeriesReviews(seriesId, 0)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            // The entry remains available. Opening it can retry and show any error in the panel.
        }
    }

    internal suspend fun loadSeriesReviews(seriesId: String, offset: Int): SeriesReviewPage {
        val version = detailVersion
        val current = state.value
        if (offset == 0 && current.detail?.id == seriesId) current.reviewFirstPage?.let { return it }
        val page = SeriesReviewApi.repository.page(seriesId, offset)
        if (offset == 0) mutableState.update {
            if (version == detailVersion && it.detail?.id == seriesId) it.copy(reviewFirstPage = page) else it
        }
        return page
    }

    internal suspend fun loadEpisodeComments(seriesId: String, episodeId: String, cursor: String? = null,
                                             expectedOwner: String? = episodeCommentOwner): EpisodeCommentPage =
        accounts.loadEpisodeComments(seriesId, episodeId, cursor, expectedOwner)

    internal suspend fun sendEpisodeComment(seriesId: String, episodeId: String, text: String,
                                             expectedOwner: String? = episodeCommentOwner): EpisodeComment? =
        accounts.sendEpisodeComment(seriesId, episodeId, text, expectedOwner)

    private fun visibleHistoryFor(id: String, owner: String?): LibraryEntry? =
        state.value.takeIf { it.historyOwnerId == owner }?.history?.firstOrNull { it.card.id == id }

    // The unprefixed keys belong to guest playback saved by earlier versions.
    private fun resumeKey(owner: String?, seriesId: String): String =
        if (owner == null) seriesId else "account.${owner.length}.$owner.$seriesId"

    fun setPlaybackQuality(quality: String, positionMs: Long, playWhenReady: Boolean) {
        val current = state.value
        if (current.offlinePlayback || quality !in PlaybackQualities || quality == current.playbackQuality || !current.playerOpen) return
        discardPrefetch()
        preferences.edit { putString("playback_quality", quality) }
        mutableState.update { it.copy(playbackQuality = quality) }
        playEpisode(current.episodePosition, resumeOverrideMs = positionMs.takeIf { it >= 0 } ?: current.resumePositionMs,
            playWhenReady = playWhenReady)
    }

    fun playEpisode(position: Int, restart: Boolean = false, resumeOverrideMs: Long? = null, automatic: Boolean = false,
                    playWhenReady: Boolean = true) =
        startEpisode(position, restart, resumeOverrideMs, automatic, playWhenReady)

    private fun startEpisode(
        position: Int,
        restart: Boolean = false,
        resumeOverrideMs: Long? = null,
        automatic: Boolean = false,
        playWhenReady: Boolean = true,
        downloadId: String? = null,
    ) {
        val current = state.value
        val detail = current.detail ?: return
        val episode = detail.episodes.getOrNull(position) ?: return
        val historyOwner = detailHistoryOwner
        if (historyOwner != accounts.state.value.profile?.id) return
        val uploadOwner = accounts.ownerKey
        if (historyOwner != accounts.state.value.profile?.id) return
        val local = run {
            val preferredId = downloadId ?: if (current.offlinePlayback) current.activeDownloadId else null
            completedDownload(detail.id, episode.id, preferredId)?.takeIf { downloadManager.setPlaybackInUse(it.id) }
        }
        if (local == null) releaseDownload()
        val reusedQueued = current.queuedNextVideo?.takeIf { it.episodeId == episode.id }
        val staleQueued = current.queuedNextVideo?.takeIf { it !== reusedQueued }
        if (reusedQueued != null) {
            nextPreload?.discard()
            nextPreload = null
        } else if (nextPreload?.episodeId != episode.id) {
            nextPreload?.discard()
            nextPreload = null
        }
        val preload = nextPreload
        nextPreload = null
        // 上一集预热槽：目标对得上就交出会话（未就绪则 mediaJob 里等同一个请求），
        // 对不上说明集数已跳走，旧预取作废，当场丢弃防泄漏。
        val previousSlot = previousPreload
        previousPreload = null
        val previousAwait = previousSlot?.takeIf { it.episodeId == episode.id }
        if (previousAwait == null) previousSlot?.discard()
        val previousReady = previousAwait?.takeReady()
        // 推荐流预热过的首集正被点开：把同一个会话直接交给播放器。播放器会 retain 它，
        // 引用计数因此保持在 0 以上，预热写入的前缀不会被 close() 删掉。
        // 还没预热完时保留槽位，下面的 awaitVideo() 会等它把准备做完，别在这里清掉。
        // 离线播放走本地文件、不消费预热会话，跳过槽位交接（槽位留给离开推荐流时统一释放）。
        val projected = if (current.offlinePlayback) null
            else recommendSlots.firstOrNull { it.episodeId == episode.id }
        val recommendedReady = projected?.preload?.takeReady()
        if (recommendedReady != null) recommendSlots.remove(projected)
        // 推荐页「立即播放」：按钮已把预览会话上交 park，这里按剧命中直接复用，不再重新取流。
        // 仅在正式播放第一集时消费；离线播放走本地文件，不碰流媒体会话。
        val parkReady = if (!current.offlinePlayback && detail.episodes.firstOrNull()?.id == episode.id) takeParkedPreview(detail.id) else null
        val ready = reusedQueued ?: parkReady ?: recommendedReady ?: previousReady ?: preload?.takeReady()
        // 高优先来源短路命中时，急切取出的落选会话（park/预热槽/上一集）当场释放，
        // 否则引用永远不归零，会话和它的磁盘缓存会一直滞留到进程结束。
        if (ready !== parkReady) parkReady?.let(::releaseVideo)
        if (ready !== recommendedReady) recommendedReady?.let(::releaseVideo)
        if (ready !== previousReady) previousReady?.let(::releaseVideo)
        ++mediaVersion
        mediaJob?.cancel()
        resumePreparationOnForeground = false
        bufferReadyForPrefetch = false
        prefetchAttemptedFor = -1
        val version = mediaVersion
        val requestId = reusedQueued?.requestId ?: nextRequestId()
        val readyVideo = when {
            reusedQueued != null -> reusedQueued
            ready != null -> ready.copy(requestId = requestId)
            else -> null
        }
        accountPlaybacks[requestId] = AccountPlayback(
            LibraryEntry(cardFor(detail), episode.id, episode.index), historyOwner, library.forHistoryOwner(historyOwner), uploadOwner,
            offline = current.offlinePlayback)
        while (accountPlaybacks.size > 16) accountPlaybacks.remove(accountPlaybacks.keys.first())
        val checkpoint = visibleHistoryFor(detail.id, historyOwner)?.let { historyResume(detail.episodes, it) }
        val savedPosition = if (restart || automatic) 0 else resumeOverrideMs ?: checkpoint?.takeIf { it.episodePosition == position }?.positionMs
            ?: preferences.getLong("${resumeKey(historyOwner, detail.id)}.${episode.id}.position", 0)
        mutableState.update {
            it.copy(episodePosition = position, preparing = readyVideo == null, video = readyVideo, activeDownloadId = local?.id,
                queuedNextVideo = null, preparationStage = if (current.offlinePlayback) "正在读取下载文件" else "正在获取片源",
                preparationDone = 0, preparationTotal = 0,
                playbackError = null, playbackStatus = if (readyVideo == null) "" else "正在载入播放器",
                firstFrameRendered = false, resumePositionMs = savedPosition, resumePlayWhenReady = playWhenReady, playerOpen = true,
                detailReturnsToPlayer = false, lastTransitionAutomatic = automatic,
                episodeTransitionToken = it.episodeTransitionToken + 1)
        }
        releaseVideo(staleQueued)
        releaseVideo(current.video)
        if (readyVideo != null) {
            // 会话已在手，mediaJob 不会启动：还没被消费的上一集 in-flight 预取当场丢弃。
            previousAwait?.discard()
            return
        }
        mediaJob = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val prepared = if (current.offlinePlayback) {
                    val video = local?.let { downloadManager.verifiedVideo(it) }
                    if (video == null && version == mediaVersion) {
                        releaseDownload()
                        mutableState.update { it.copy(preparing = false, playbackError = if (local == null)
                            "本集未下载。" else "无法读取下载文件，请检查保存位置或重新下载。", playbackStatus = "") }
                    }
                    video ?: return@launch
                } else {
                    val localVideo = local?.let { downloadManager.verifiedVideo(it) }
                    if (localVideo != null) {
                        localVideo
                    } else {
                        if (local != null) releaseDownload()
                        // 预热还没交出结果时，等它把同一个会话准备好，省掉重新取流和索引探测。
                        try {
                            projected?.preload?.awaitVideo() ?: previousAwait?.awaitVideo()
                                ?: preload?.awaitVideo() ?: repository.prepare(episode, detail.id, quality = current.playbackQuality) { stage, done, total ->
                                    if (version == mediaVersion) mutableState.update {
                                        it.copy(preparationStage = stage, preparationDone = done, preparationTotal = total)
                                    }
                                }
                        } finally {
                            // 等待被取消也要把槽位出队，别留下挡住同剧重新预热的死槽；
                            // 上一集预取若没走到 await（离线/高优先短路），这里兜底丢弃。
                            if (projected != null) recommendSlots.remove(projected)
                            previousAwait?.discard()
                        }
                    }
                }
                if (version != mediaVersion || !currentCoroutineContext().isActive) {
                    releaseVideo(prepared)
                    return@launch
                }
                mutableState.update { it.copy(video = prepared.copy(requestId = requestId), preparing = false, playbackStatus = "正在载入播放器") }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == mediaVersion) {
                    releaseDownload()
                    mutableState.update {
                        it.copy(preparing = false, playbackError = if (current.offlinePlayback)
                            "无法读取下载文件，请检查保存位置或重新下载。" else readableFailure(error, "准备播放"), playbackStatus = "")
                    }
                }
            }
        }
    }

    private fun completedDownload(seriesId: String, episodeId: String, preferredId: String? = null): OfflineDownload? {
        val records = downloadManager.downloads.value
        return records.firstOrNull { it.id == preferredId && it.series.id == seriesId &&
            it.episode.id == episodeId && it.state == DownloadState.COMPLETED }
            ?: records.firstOrNull { it.series.id == seriesId && it.episode.id == episodeId && it.state == DownloadState.COMPLETED }
    }

    private fun releaseDownload() {
        if (state.value.activeDownloadId == null) return
        downloadManager.setPlaybackInUse(null)
        mutableState.update { it.copy(activeDownloadId = null) }
    }

    fun cancelPreparation() {
        ++mediaVersion
        mediaJob?.cancel()
        if (state.value.video == null) releaseDownload()
        resumePreparationOnForeground = false
        discardPrefetch()
        mutableState.update { it.copy(preparing = false, preparationStage = "", playbackStatus = "已取消，可重新选择剧集") }
    }

    fun retryPlayback() {
        val current = state.value
        if (current.episodePosition >= 0) {
            playEpisode(current.episodePosition, resumeOverrideMs = current.resumePositionMs,
                playWhenReady = current.resumePlayWhenReady)
        }
    }

    fun openPlayer() {
        val current = state.value
        // An episode still being prepared carries on; the player picks it up when it is ready.
        if (current.video != null || current.preparing) mutableState.update { it.copy(playerOpen = true, detailReturnsToPlayer = false) }
        else playEpisode(current.episodePosition.coerceAtLeast(0))
    }

    /**
     * The player's title opens the drama's detail page without ending the episode: its prepared media stays, and
     * back on that page (or 继续播放) reopens the player where it was. Anything else that leaves the page releases it.
     */
    fun showDetailFromPlayer() {
        val current = state.value
        if (current.selectedCard == null || current.detail == null) return closePlayer()
        current.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
        discardPrefetch()
        mutableState.update { it.copy(playerOpen = false, detailReturnsToPlayer = true) }
    }

    /** 返回 on a detail page: back to the player it was opened from, otherwise back to the list behind it. */
    fun closeDetail() {
        if (state.value.detailReturnsToPlayer && state.value.detail != null) openPlayer() else backToSearch()
    }

    fun closePlayer() {
        setSleepTimerOff(silent = true)
        playerCurrentlyPlaying = false
        val current = state.value
        current.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
        val previous = current.video
        val exitToOrigin = !current.playerReturnsToDetail
        if (exitToOrigin) {
            pendingLibrary = null
            pendingAutoPlay = false
            ++detailVersion
            detailJob?.cancel()
            relatedJob?.cancel()
        }
        ++mediaVersion
        mediaJob?.cancel()
        discardPrefetch()
        resumePreparationOnForeground = false
        mutableState.update {
            if (exitToOrigin) {
                it.copy(
                    selectedCard = null, detail = null, loadingDetail = false, detailError = null,
                    related = emptyList(), reviewFirstPage = null,
                    playerOpen = false, video = null, queuedNextVideo = null, preparing = false,
                    preparationStage = "", playbackError = null, playbackStatus = "", episodePosition = -1,
                    firstFrameRendered = false, resumePlayWhenReady = true,
                    detailReturnsToPlayer = false, playerReturnsToDetail = true, lastTransitionAutomatic = false,
                    offlinePlayback = false,
                )
            } else {
                it.copy(
                    playerOpen = false, video = null, queuedNextVideo = null, preparing = false,
                    preparationStage = "", playbackError = null, playbackStatus = "", firstFrameRendered = false,
                    resumePlayWhenReady = true, detailReturnsToPlayer = false, lastTransitionAutomatic = false,
                )
            }
        }
        releaseVideo(previous)
        releaseDownload()
    }

    fun onPlayerForeground(active: Boolean) {
        if (active && !playerForeground) prefetchAttemptedFor = -1
        playerForeground = active
        if (!active) {
            state.value.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
            if (state.value.backgroundPlayback && state.value.playerOpen) {
                return
            }
            discardPrefetch()
            if (state.value.playerOpen && state.value.preparing) {
                ++mediaVersion
                mediaJob?.cancel()
                resumePreparationOnForeground = true
                mutableState.update { it.copy(preparing = false, preparationStage = "", playbackStatus = "返回后继续播放") }
            }
        } else if (resumePreparationOnForeground && state.value.playerOpen && state.value.video == null) {
            playEpisode(state.value.episodePosition, resumeOverrideMs = state.value.resumePositionMs, playWhenReady = state.value.resumePlayWhenReady)
        } else if (state.value.firstFrameRendered) {
            prefetchNext()
            prefetchPrevious()
        }
    }

    private fun canPreloadNext(current: HongguoUiState): Boolean =
        current.playerOpen && !current.offlinePlayback && (playerForeground || current.backgroundPlayback) &&
            current.autoPlayNext && current.preloadNext && !current.sleepTimer.blocksAutoAdvance && current.playbackError == null

    private fun prefetchNext() {
        val current = state.value
        if (!canPreloadNext(current) || !bufferReadyForPrefetch || !current.firstFrameRendered) return
        val requestId = current.video?.requestId ?: return
        val detail = current.detail ?: return
        val episode = detail.episodes.getOrNull(current.episodePosition + 1) ?: return
        if (current.queuedNextVideo?.episodeId == episode.id || nextPreload?.episodeId == episode.id) return
        if (prefetchAttemptedFor == requestId) return
        prefetchAttemptedFor = requestId
        discardPrefetch()
        val preload = EpisodePreload(episode.id, ::releaseVideo)
        nextPreload = preload
        preload.start(viewModelScope,
            prepare = {
                val local = completedDownload(detail.id, episode.id)
                local?.let { downloadManager.verifiedVideo(it) }
                    ?: repository.prepare(episode, detail.id, allowFallback = false, quality = current.playbackQuality) { _, _, _ -> }
            },
            warm = repository::warmNext,
            onReady = { prepared -> acceptPreloadedNext(requestId, episode.id, preload, prepared) })
    }

    /** 往回滑的对称预取：上一集只在用户真的滑回去时消费，所以 [EpisodePreload.start] 不接管会话。 */
    private fun prefetchPrevious() {
        val current = state.value
        if (!canPreloadNext(current) || !bufferReadyForPrefetch || !current.firstFrameRendered) return
        val requestId = current.video?.requestId ?: return
        val detail = current.detail ?: return
        val episode = detail.episodes.getOrNull(current.episodePosition - 1) ?: return
        if (previousPreload?.episodeId == episode.id) return
        previousPreload?.discard()
        previousPreload = null
        val preload = EpisodePreload(episode.id, ::releaseVideo)
        previousPreload = preload
        preload.start(viewModelScope,
            prepare = {
                val local = completedDownload(detail.id, episode.id)
                local?.let { downloadManager.verifiedVideo(it) }
                    ?: repository.prepare(episode, detail.id, allowFallback = false, quality = current.playbackQuality) { _, _, _ -> }
            },
            warm = repository::warmNext,
            // 这里不接管：会话留在槽里等回滑命中，由 startEpisode 按需取用。
            onReady = { false })
    }

    private fun acceptPreloadedNext(
        forRequestId: Long,
        episodeId: String,
        preload: EpisodePreload,
        prepared: PreparedVideo,
    ): Boolean {
        val current = state.value
        if (nextPreload !== preload || !canPreloadNext(current)) return false
        if (current.video?.requestId != forRequestId) return false
        val expectedNext = current.detail?.episodes?.getOrNull(current.episodePosition + 1) ?: return false
        if (expectedNext.id != episodeId) return false
        nextPreload = null
        val previousQueued = current.queuedNextVideo
        val queued = prepared.copy(requestId = nextRequestId())
        mutableState.update { it.copy(queuedNextVideo = queued) }
        if (previousQueued != null) releaseVideo(previousQueued)
        return true
    }

    fun onSeamlessNextEpisode(
        oldEpisodeId: String,
        oldRequestId: Long,
        oldDurationMs: Long,
        nextEpisodeId: String,
        nextRequestId: Long,
    ) {
        val current = state.value
        val detail = current.detail ?: return
        val oldVideo = current.video ?: return
        val nextVideo = current.queuedNextVideo ?: return
        if (oldVideo.episodeId != oldEpisodeId || oldVideo.requestId != oldRequestId) return
        if (nextVideo.episodeId != nextEpisodeId || nextVideo.requestId != nextRequestId) return
        val nextPosition = current.episodePosition + 1
        val nextEpisode = detail.episodes.getOrNull(nextPosition) ?: return
        if (nextEpisode.id != nextEpisodeId) return
        val historyOwner = detailHistoryOwner
        if (historyOwner != accounts.state.value.profile?.id) return
        val uploadOwner = accounts.ownerKey
        if (historyOwner != accounts.state.value.profile?.id) return

        savePosition(oldEpisodeId, oldDurationMs, oldRequestId, oldDurationMs, force = true, completed = true)

        ++mediaVersion
        mediaJob?.cancel()
        nextPreload?.discard()
        nextPreload = null
        resumePreparationOnForeground = false
        bufferReadyForPrefetch = false
        prefetchAttemptedFor = -1

        val nextEntry = LibraryEntry(cardFor(detail), nextEpisode.id, nextEpisode.index)
        val store = library.forHistoryOwner(historyOwner)
        accountPlaybacks[nextRequestId] = AccountPlayback(nextEntry, historyOwner, store, uploadOwner, rendered = true)
        while (accountPlaybacks.size > 16) accountPlaybacks.remove(accountPlaybacks.keys.first())
        lastRenderedRequest = nextRequestId
        store.recordPlayback(nextEntry.card, nextEpisode.id, nextEpisode.index, 0L)

        mutableState.update {
            it.copy(
                episodePosition = nextPosition,
                preparing = false,
                video = nextVideo,
                queuedNextVideo = null,
                preparationStage = "",
                preparationDone = 0,
                preparationTotal = 0,
                playbackError = null,
                playbackStatus = "正在播放",
                firstFrameRendered = true,
                resumePositionMs = 0L,
                resumePlayWhenReady = true,
                playerOpen = true,
                detailReturnsToPlayer = false,
                lastTransitionAutomatic = true,
                episodeTransitionToken = it.episodeTransitionToken + 1,
            )
        }
        releaseVideo(oldVideo)
    }

    fun onQueuedNextFailed(requestId: Long) {
        val queued = state.value.queuedNextVideo ?: return
        if (queued.requestId != requestId) return
        mutableState.update { it.copy(queuedNextVideo = null) }
        releaseVideo(queued)
    }

    private fun discardPrefetch() {
        nextPreload?.discard()
        nextPreload = null
        previousPreload?.discard()
        previousPreload = null
        val queued = state.value.queuedNextVideo
        if (queued != null) {
            mutableState.update { it.copy(queuedNextVideo = null) }
            releaseVideo(queued)
        }
    }

    private fun releaseVideo(video: PreparedVideo?) {
        releaseSessionAsync(video?.session)
    }

    fun nextEpisode() {
        val current = state.value
        val detail = current.detail ?: return
        if (current.offlinePlayback) {
            val target = nextDownloadedPosition(detail, current.episodePosition)
            if (target != null) {
                if (target > current.episodePosition + 1) {
                    showPlayerNotice("已跳过未下载剧集，播放第 ${detail.episodes[target].index} 集")
                }
                playEpisode(target)
            } else {
                showPlayerNotice("后续暂无已下载剧集")
            }
            return
        }
        if (current.episodePosition < detail.episodes.lastIndex) playEpisode(current.episodePosition + 1)
    }

    fun previousEpisode() {
        val current = state.value
        val detail = current.detail ?: return
        if (current.offlinePlayback) {
            val target = previousDownloadedPosition(detail, current.episodePosition)
            if (target != null) {
                if (target < current.episodePosition - 1) {
                    showPlayerNotice("已跳过未下载剧集，播放第 ${detail.episodes[target].index} 集")
                }
                playEpisode(target)
            } else {
                showPlayerNotice("前面暂无已下载剧集")
            }
            return
        }
        if (current.episodePosition > 0) playEpisode(current.episodePosition - 1)
    }

    private fun nextDownloadedPosition(detail: DramaDetail, fromPosition: Int): Int? {
        for (i in (fromPosition + 1)..detail.episodes.lastIndex) {
            if (completedDownload(detail.id, detail.episodes[i].id) != null) return i
        }
        return null
    }

    private fun previousDownloadedPosition(detail: DramaDetail, fromPosition: Int): Int? {
        for (i in (fromPosition - 1) downTo 0) {
            if (completedDownload(detail.id, detail.episodes[i].id) != null) return i
        }
        return null
    }

    private fun isCurrentVideo(episodeId: String, requestId: Long): Boolean =
        state.value.video?.let { it.episodeId == episodeId && it.requestId == requestId } == true

    @JvmOverloads
    fun onPlaybackBuffered(episodeId: String, requestId: Long, bufferedAheadMs: Long, remainingMs: Long = 0L) {
        if (!isCurrentVideo(episodeId, requestId)) return
        // The player sends this observation only while it is actually playing.
        accountPlaybacks[requestId]?.let { it.watchState = it.watchState.onPlaying() }
        if (!hasBufferForNextEpisode(bufferedAheadMs, remainingMs)) return
        bufferReadyForPrefetch = true
        prefetchNext()
        prefetchPrevious()
    }

    fun onPlaybackStatus(episodeId: String, requestId: Long, status: String) {
        if (isCurrentVideo(episodeId, requestId)) mutableState.update { it.copy(playbackStatus = status) }
    }

    fun onFirstFrame(episodeId: String, requestId: Long) {
        if (!isCurrentVideo(episodeId, requestId)) return
        val playback = accountPlaybacks[requestId] ?: return
        if (playback.historyOwner != accounts.state.value.profile?.id) return
        if (!playback.rendered) {
            playback.rendered = true
            lastRenderedRequest = requestId
            val entry = playback.entry
            playback.store.recordPlayback(entry.card, episodeId, entry.episodeIndex, state.value.resumePositionMs)
        }
        mutableState.update { it.copy(firstFrameRendered = true) }
        prefetchNext()
    }

    fun onPlaybackError(episodeId: String, requestId: Long, unsupported: Boolean) {
        if (isCurrentVideo(episodeId, requestId)) mutableState.update {
            it.copy(playbackError = if (unsupported) "当前设备无法解码这集视频，可重试或选择其他集。" else "视频播放失败，可重试或选择其他集。",
                playbackStatus = "播放失败")
        }
    }

    fun onPlaybackEnded(episodeId: String, requestId: Long, durationMs: Long = 0) {
        val current = state.value
        if (!isCurrentVideo(episodeId, requestId) || detailHistoryOwner != accounts.state.value.profile?.id) return
        savePosition(episodeId, durationMs, requestId, durationMs, force = true, completed = true)
        if (current.sleepTimer.blocksAutoAdvance) {
            triggerSleepTimerPause("本集已播完，定时关闭已暂停")
            return
        }
        val detail = current.detail ?: return
        if (current.offlinePlayback) {
            val target = nextDownloadedPosition(detail, current.episodePosition)
            when {
                target == null -> showPlayerNotice("已播完所有已下载剧集")
                current.autoPlayNext -> {
                    if (target > current.episodePosition + 1) {
                        showPlayerNotice("已跳过未下载剧集，继续播放第 ${detail.episodes[target].index} 集")
                    }
                    playEpisode(target, automatic = true)
                }
                else -> onPlaybackStatus(episodeId, requestId, "本集已播完，上滑观看下一集")
            }
            return
        }
        val nextEpisode = detail.episodes.getOrNull(current.episodePosition + 1)
        if (nextEpisode != null) {
            if (current.autoPlayNext) playEpisode(current.episodePosition + 1, automatic = true)
            else onPlaybackStatus(episodeId, requestId, "本集已播完，上滑观看下一集")
        } else {
            val next = RelatedWorks.nextSeason(current.related)
            when {
                next == null -> onPlaybackStatus(episodeId, requestId, "已播完最后一集")
                next.upcoming -> onPlaybackStatus(episodeId, requestId, "已播完最后一集，${next.season}" +
                    next.releaseText.ifEmpty { "待上线" } + "，可在详情页预约")
                current.autoPlayNext -> playDrama(next.toCard())
                else -> onPlaybackStatus(episodeId, requestId, "已播完最后一集，${next.season}可在详情页观看")
            }
        }
    }

    fun savePosition(episodeId: String, positionMs: Long, requestId: Long? = null,
                     durationMs: Long = 0, force: Boolean = false, completed: Boolean = false) {
        val current = state.value
        val id = requestId ?: current.video?.requestId ?: return
        val playback = accountPlaybacks[id] ?: return
        val entry = playback.entry
        if (id != lastRenderedRequest || !playback.rendered || entry.episodeId != episodeId ||
            playback.historyOwner != accounts.state.value.profile?.id) return
        if (current.video?.episodeId == episodeId && current.video.requestId != id) return
        if (durationMs > 0) playback.durationMs = durationMs
        val position = if (completed && playback.durationMs > 0) playback.durationMs else positionMs.coerceAtLeast(0)
        // Pausing or releasing a completed player can report a position a little short of its duration.
        if (playback.watchState != EpisodeWatchState.WATCHING) {
            if (completed) {
                playback.watchState = EpisodeWatchState.COMPLETED
                return
            }
            if (!isCurrentVideo(episodeId, id) || !playback.watchState.canResumeAt(position, playback.durationMs)) return
            playback.store.recordPlayback(entry.card, episodeId, entry.episodeIndex, position)
        }
        playback.watchState = if (completed) EpisodeWatchState.COMPLETED else EpisodeWatchState.WATCHING
        val key = resumeKey(playback.historyOwner, entry.card.id)
        val editor = preferences.edit().putLong("$key.$episodeId.position", if (completed) 0 else position)
        val selected = current.detail?.episodes?.getOrNull(current.episodePosition)
        if (selected?.id == episodeId && current.detail?.id == entry.card.id) {
            editor.putString("$key.episode", episodeId).putInt("$key.index", entry.episodeIndex)
        }
        editor.apply()
        playback.store.updatePosition(entry.card, episodeId, entry.episodeIndex, position, completed)
        if (!playback.offline && (!completed || playback.durationMs > 0)) accounts.reportProgress(
            entry.copy(positionMs = position, completed = completed, updatedAt = System.currentTimeMillis()),
            playback.durationMs, force, playback.owner)
        if (isCurrentVideo(episodeId, id)) mutableState.update { it.copy(resumePositionMs = if (completed) 0 else position) }
    }

    fun backToSearch() {
        pendingLibrary = null
        pendingAutoPlay = false
        cancelDetailAndMedia()
        mutableState.update { it.copy(selectedCard = null, detail = null, loadingDetail = false, detailError = null, reviewFirstPage = null,
            preparing = false, video = null, queuedNextVideo = null, playbackError = null, episodePosition = -1,
            playbackStatus = "", firstFrameRendered = false, resumePlayWhenReady = true, playerOpen = false,
            detailReturnsToPlayer = false, playerReturnsToDetail = true, lastTransitionAutomatic = false, offlinePlayback = false) }
    }

    private fun cancelDetailAndMedia() {
        ++detailVersion
        ++mediaVersion
        detailJob?.cancel()
        relatedJob?.cancel()
        mediaJob?.cancel()
        discardPrefetch()
        resumePreparationOnForeground = false
        releaseVideo(state.value.video)
        releaseDownload()
    }

    private fun cardFor(detail: DramaDetail) = DramaCard(detail.id, detail.title, detail.cover,
        detail.episodes.size, detail.summary)

    override fun onCleared() {
        cancelSearch()
        discardRecommendPreload()
        discardParkedPreviews()
        cancelDetailAndMedia()
        homeJob?.cancel()
        categoryJob?.cancel()
        filtersJob?.cancel()
        super.onCleared()
    }
}

private const val PREF_SEARCH_HISTORY = "search_history"
private const val MAX_SEARCH_HISTORY = 15

internal fun recordSearchHistory(existing: List<String>, query: String): List<String> {
    val clean = query.trim().take(80)
    if (clean.isEmpty()) return existing
    return (listOf(clean) + existing.filterNot { it.equals(clean, ignoreCase = true) }).take(MAX_SEARCH_HISTORY)
}

private fun loadSearchHistory(prefs: android.content.SharedPreferences): List<String> {
    val raw = prefs.getString(PREF_SEARCH_HISTORY, null)
    if (!raw.isNullOrBlank()) {
        val decoded = runCatching {
            val array = org.json.JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val item = array.optString(i, "").trim()
                    if (item.isNotEmpty()) add(item)
                }
            }.take(MAX_SEARCH_HISTORY)
        }.getOrDefault(emptyList())
        if (decoded.isNotEmpty()) return decoded
    }
    val legacy = prefs.getString("last_query", "").orEmpty().trim()
    return if (legacy.isNotEmpty()) listOf(legacy) else emptyList()
}

private fun saveSearchHistory(prefs: android.content.SharedPreferences, history: List<String>) {
    val array = org.json.JSONArray()
    history.take(MAX_SEARCH_HISTORY).forEach { array.put(it) }
    prefs.edit {
        putString(PREF_SEARCH_HISTORY, array.toString())
        remove("last_query")
    }
}
