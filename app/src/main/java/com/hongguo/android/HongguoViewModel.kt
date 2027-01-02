package com.hongguo.android

import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCursor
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
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import com.hongguo.android.cast.CastMediaServer
import com.hongguo.android.cast.CastTransport
import com.hongguo.android.cast.DlnaClient
import com.hongguo.android.cast.DlnaDevice
import com.hongguo.android.comments.EpisodeComment
import com.hongguo.android.comments.EpisodeCommentPage
import com.hongguo.android.comments.SeriesReviewPage
import com.hongguo.android.danmaku.DanmakuPrefs
import com.hongguo.android.danmaku.DanmakuSettings

internal val mediaCleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)

@OptIn(ExperimentalCoroutinesApi::class)
internal val libraryPersistence = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))

private const val PERIODIC_CHECKPOINT_INTERVAL_MS = 10_000L
private const val PERIODIC_CLOUD_REPORT_INTERVAL_MS = 15_000L
// Keep the old shared choice for landscape so portrait starts with an uncropped frame.
private const val PREF_LANDSCAPE_ASPECT = "player_aspect_mode"
private const val PREF_PORTRAIT_ASPECT = "player_aspect_mode_portrait"

internal fun isPeriodicSaveDue(lastAtMs: Long, nowMs: Long, intervalMs: Long): Boolean =
    lastAtMs == 0L || nowMs < lastAtMs || nowMs - lastAtMs >= intervalMs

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
    NEW_DRAMA_CALENDAR, DOWNLOADS, DOWNLOAD_SETTINGS, WATCH_STATS, OVERVIEW, FOLLOWING, RESERVATIONS,
}

internal val AppTab.isMyLibrary: Boolean
    get() = this == AppTab.PLAY_HISTORY || this == AppTab.LOCAL_FAVORITES || this == AppTab.RESERVATIONS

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
    val following: List<FollowingEntry> = emptyList(),
    val followingReady: Boolean = false,
    val followingRefreshing: Boolean = false,
    val followingError: String? = null,
    val immersiveResume: LibraryEntry? = null,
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
    /** Resolved for manual swipes too. Only autoplay may attach this to the ExoPlayer queue. */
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
    val defaultMuted: Boolean = false,
    val playbackOptions: PlaybackOptions = PlaybackOptions(),
    /** Shared by the preview and full player for this launch only. */
    val sessionSoundEnabled: Boolean = false,
    val preloadNext: Boolean = true,
    val preloadRecommend: Boolean = true,
    val feedFraming: FeedFraming = FeedFraming.AUTO,
    val autoPictureInPicture: Boolean = false,
    val backgroundPlayback: Boolean = false,
    val portraitHideStatusBar: Boolean = false,
    val landscapeStatusAlwaysVisible: Boolean = false,
    val portraitVideoBackdrop: Boolean = false,
    val sleepTimer: SleepTimerUiState = SleepTimerUiState(),
    val sleepTimerPauseToken: Int = 0,
    val playerNotice: String? = null,
    val playbackSpeed: Float = 1f,
    /** 长按手势锁定的倍速，仅在本次播放会话内有效，不随 [playbackSpeed] 持久化。 */
    val sessionPlaybackSpeed: Float? = null,
    val playbackQuality: String = "",
    val portraitAspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
    val landscapeAspectMode: PlayerAspectMode = PlayerAspectMode.FIT,
    val resumePlayWhenReady: Boolean = true,
    /** 弹幕 rendering preferences; the per-episode comments themselves live in the player layer. */
    val danmaku: DanmakuSettings = DanmakuSettings(),
    /** Landscape full-screen swipe gestures (brightness/volume/seek); portrait paging is unaffected. */
    val playerGestures: PlayerGestureSettings = PlayerGestureSettings(),
    val themeStyle: AppThemeStyle = AppThemeStyle.IMMERSIVE,
    val themeMode: ThemeMode? = null,
    val navBarStyle: NavBarStyle = NavBarStyle.CLASSIC,
    val playbackSpeedStyle: PlaybackSpeedStyle = PlaybackSpeedStyle.GLASS,
    val libraryTabOrder: LibraryTabOrder = LibraryTabOrder.DEFAULT,
    val themeOnboardingPending: Boolean = false,
    /** Confirmation after the first-launch picker; cleared only once the snackbar has been shown. */
    val themeHint: String? = null,
) {
    val hasMoreRanks: Boolean
        get() = if (actorRankSelected) actorRankCursor != null else rankPage < rankTotalPages
    /** The published score shown on the ranking card takes precedence over a cached catalogue.
     *  Library cards can be old, so prefer the catalogue outside the rankings. */
    val reviewScore: Double?
        get() {
            val card = selectedCard ?: return null
            val current = detail?.takeIf { it.id == card.id } ?: return null
            val cardScore = card.score?.takeIf { it > 0 && it <= 10 }
            val catalogueScore = current.score?.takeIf { it > 0 && it <= 10 }
            return if (tab == AppTab.RANK) cardScore ?: catalogueScore else catalogueScore ?: cardScore
        }
    val reviewCount: Int? get() = reviewFirstPage?.total
    /** 实际播放速率：会话锁定值优先于默认设置。 */
    val effectivePlaybackSpeed: Float get() = sessionPlaybackSpeed ?: playbackSpeed
    val holdPlaybackSpeed: Float get() = maxOf(2f, effectivePlaybackSpeed)
    val playbackMuted: Boolean get() = defaultMuted && !sessionSoundEnabled
    fun playerAspectMode(landscape: Boolean): PlayerAspectMode =
        if (landscape) landscapeAspectMode else portraitAspectMode

    internal val canUnmuteWithVolumeUp: Boolean get() = playbackMuted && (playerOpen ||
        (tab == AppTab.HOME && themeStyle == AppThemeStyle.IMMERSIVE && selectedCard == null && home.items.isNotEmpty()))
}

/** A library click can outlive its account's list. Only currently visible positions can be resumed. */
internal fun HongguoUiState.libraryResumeFor(cardId: String): LibraryEntry? =
    history.firstOrNull { it.card.id == cardId } ?: favorites.firstOrNull { it.card.id == cardId }

class HongguoViewModel internal constructor(
    application: Application,
    castTransport: CastTransport?,
    private val fetchRecommendations: suspend (String?, GuessCursor) -> GuessBatch =
        (application as HongguoApplication).accountRepository::recommendations,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, null)

    private val repository = DramaRepository()
    internal val immersivePlayback = ImmersivePlaybackHandoff()
    internal val recentFeedPreviews = RecentFeedPreviews()
    private var immersivePlaybackCardId: String? = null
    internal val downloadManager by lazy { OfflineDownloadManager.get(application) }
    internal val watchStats get() = getApplication<HongguoApplication>().watchStats
    internal val watchTimeTracker get() = getApplication<HongguoApplication>().watchTimeTracker
    private val library = LibraryStore(application, loadImmediately = false)
    internal val localBackup by lazy { LocalBackupController(this, library) }
    private val accounts = (application as HongguoApplication).accountRepository
    internal val episodeCommentAccount get() = accounts.state
    internal val episodeCommentOwner get() = accounts.ownerKey
    private val preferences = application.getSharedPreferences(ThemePreferences.FILE, 0)
    private val mutableState = MutableStateFlow(HongguoUiState(
        query = "",
        searchHistory = loadSearchHistory(preferences),
        autoPlayNext = preferences.getBoolean("auto_play_next", true),
        defaultMuted = preferences.getBoolean("default_muted", false),
        playbackOptions = PlaybackOptions.read(preferences),
        preloadNext = preferences.getBoolean("preload_next", true),
        preloadRecommend = preferences.getBoolean("preload_recommend", true),
        feedFraming = FeedFraming.fromKey(preferences.getString("feed_framing", null)),
        autoPictureInPicture = preferences.getBoolean("auto_picture_in_picture", false),
        backgroundPlayback = preferences.getBoolean("background_playback", false),
        portraitHideStatusBar = preferences.getBoolean("portrait_hide_status_bar", false),
        landscapeStatusAlwaysVisible = preferences.getBoolean("landscape_status_always_visible", false),
        portraitVideoBackdrop = preferences.getBoolean("portrait_video_backdrop", false),
        sleepTimer = SleepTimerUiState(
            finishCurrentEpisodeAfterCountdown = preferences.getBoolean("sleep_timer_finish_episode", true),
        ),
        playbackQuality = preferences.getString("playback_quality", "").orEmpty().takeIf { it in PlaybackQualities } ?: "",
        portraitAspectMode = PlayerAspectMode.fromKey(preferences.getString(PREF_PORTRAIT_ASPECT, null)),
        landscapeAspectMode = PlayerAspectMode.fromKey(preferences.getString(PREF_LANDSCAPE_ASPECT, null)),
        playbackSpeed = runCatching { normalizedPlaybackSpeed(preferences.getFloat("playback_speed", 1f)) }
            .getOrNull() ?: 1f,
        danmaku = DanmakuSettings(
            enabled = preferences.getBoolean("danmaku_enabled", true),
            mergeDuplicates = preferences.getBoolean("danmaku_merge_duplicates", true),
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
        playbackSpeedStyle = PlaybackSpeedStyle.fromKey(preferences.getString(ThemePreferences.PLAYBACK_SPEED_STYLE, null)),
        libraryTabOrder = LibraryTabOrder.fromKey(preferences.getString(ThemePreferences.LIBRARY_TAB_ORDER, null)),
        themeOnboardingPending = !preferences.getBoolean(ThemePreferences.ONBOARDING_DONE, false) ||
            preferences.getInt(ThemePreferences.ONBOARDING_VERSION, 1) < ThemePreferences.CURRENT_ONBOARDING_VERSION))
    val state = mutableState.asStateFlow()
    private var castWatch: WatchTimeTracker.Session? = null
    private val castOwner = lazy {
        CastController(viewModelScope, castTransport ?: DlnaClient(application),
            open = { video, device -> CastMediaServer.open(application, video, device.localAddress, device.address) },
            onProgress = ::recordTvPosition,
            onEnded = { video, duration ->
                stopCastClock()
                onPlaybackEnded(video.episodeId, video.requestId, duration)
            },
            onReturn = ::returnToPhone,
        )
    }
    internal val cast by castOwner
    private val casting get() = castOwner.isInitialized() && cast.active
    private val follows = FollowingController(viewModelScope, mutableState, FollowingStore(application), repository) {
        accounts.state.value.profile?.id
    }
    private var searchJob: Job? = null
    private var detailJob: Job? = null
    private var mediaJob: Job? = null
    private var nextPreload: EpisodePreload? = null
    private val adjacentEpisode = AdjacentEpisode(::releaseVideo)
    private val recommendationPreloads = RecommendationPreloads(
        viewModelScope, repository::details, ::preparePreviewSource,
        warm = repository::warmRecommendation, release = ::releaseVideo,
        checkpointPosition = recentFeedPreviews::checkpointPosition,
    )
    private var playerForeground = false
    private var resumePreparationOnForeground = false
    private var bufferReadyForPrefetch = false
    private var prefetchAttemptedFor = -1L
    // Each channel keeps its own list and in-flight page until refresh or an account change.
    private class HomeRequest(val feed: HomeFeed, var page: FeedState) {
        var job: Job? = null
    }
    private val homeRequests = mutableMapOf<HomeFeed, HomeRequest>()
    private var homeOwner = accounts.ownerKey
    private var lastViewedHomeCardId: String? = null
    private var guessPager: GuessFeedPager? = null
    private val historyDirectory = application.filesDir.resolve("recommendations")
    private val recommendationHistory = RecommendationHistory(historyDirectory)
    private val channelPager = HomeChannelPager(historyDirectory, fetchRecommendations)
    private val loadedRecommendationOwners = mutableSetOf<String>()
    private var relatedJob: Job? = null
    private var seasonJob: Job? = null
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
        var lastPositionMs: Long = 0,
        var hasObservedPosition: Boolean = false,
        var hasPendingPersist: Boolean = false,
        var lastCheckpointAt: Long = 0,
        var lastCloudReportAt: Long = 0,
    )
    private val accountPlaybacks = LinkedHashMap<Long, AccountPlayback>()
    private val episodePositionCache = HashMap<String, Long>()
    private var lastRenderedRequest: Long? = null
    private data class AccountLibrary(
        val owner: String?, val history: List<LibraryEntry>, val favorites: List<LibraryEntry>,
        val historyError: String?, val favoritesError: String?, val hiddenFavoriteIds: Set<String>,
    )
    private var lastLibraryRefreshOwner: String? = null
    private var lastLibraryRefreshAt = 0L
    @Volatile private var searchVersion = 0
    @Volatile private var detailVersion = 0
    @Volatile private var mediaVersion = 0
    private var requestCounter = 0L
    private fun nextRequestId(): Long = ++requestCounter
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
    fun openReservations() {
        if (state.value.playerOpen) closePlayer()
        if (state.value.selectedCard != null) closeDetail()
        selectTab(AppTab.RESERVATIONS)
    }
    /** 播放历史 is a page of where it was opened from, so back returns there; it is not the 追剧 tab. */
    fun openPlayHistory() = selectTab(AppTab.PLAY_HISTORY)
    fun openWatchStats() = selectTab(AppTab.WATCH_STATS)
    fun closeWatchStats() = navigate(AppTab.MINE, rememberOrigin = false)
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
                follows.switchOwner(owner)
                if (state.value.selectedCard != null && detailHistoryOwner != owner) backToSearch()
                if (state.value.historyOwnerId != owner) {
                    clearRecommendationPreloads(includeSelected = true)
                    immersivePlayback.clear()
                    mutableState.update {
                        it.copy(immersiveResume = null, history = emptyList(), chaseFavorites = emptyList(),
                            historyError = null, chaseFavoritesError = null)
                    }
                }
                val personal = owner?.let { withContext(Dispatchers.IO) { library.forHistoryOwner(it) }.state } ?: flowOf(null)
                val accountLibrary = accounts.state.map {
                    AccountLibrary(it.profile?.id, it.history, it.favorites, it.historyError, it.favoritesError, it.hiddenFavoriteIds)
                }.distinctUntilChanged()
                combine(library.state, personal, accountLibrary) { device, scoped, account ->
                    Triple(device, scoped, account)
                }.collectLatest { (device, scoped, account) ->
                    if (account.owner == owner && accounts.state.value.profile?.id == owner) {
                        // An overlapping guest copy must not bring back a hidden title for this account.
                        val localFavorites = if (account.hiddenFavoriteIds.isEmpty()) device.favorites
                            else device.favorites.filterNot { it.card.id in account.hiddenFavoriteIds }
                        val (history, chaseFavorites) = withContext(Dispatchers.Default) {
                            LibraryCodec.mergedHistory(device, scoped, account.history) to
                                LibraryCodec.mergedFavorites(localFavorites, if (owner == null) emptyList() else account.favorites)
                        }
                        if (accounts.state.value.profile?.id == owner) {
                            mutableState.update {
                                val closing = it.immersiveResume
                                val synced = closing != null && history.any { entry ->
                                    entry.card.id == closing.card.id && (entry.updatedAt > closing.updatedAt ||
                                        (entry.episodeId == closing.episodeId && entry.positionMs == closing.positionMs &&
                                            entry.completed == closing.completed))
                                }
                                it.copy(favorites = localFavorites, chaseFavorites = chaseFavorites,
                                    chaseFavoritesError = account.favoritesError.takeIf { owner != null }, history = history,
                                    historyOwnerId = owner, historyError = account.historyError,
                                    immersiveResume = closing?.takeUnless { synced },
                                    libraryError = device.storageError ?: scoped?.storageError)
                            }
                            follows.markWatched(history)
                        }
                    }
                }
            }
        }
        viewModelScope.launch {
            accounts.state.map { accounts.ownerKey }.distinctUntilChanged().collect { owner ->
                if (owner != homeOwner) requestHome(append = false, readStartupCard = true)
            }
        }
        requestHome(append = false, readStartupCard = true)
    }

    /** Profile data may already be on disk while the recommendation owner is still unverified. */
    private suspend fun awaitRecommendationAccount(request: HomeRequest) {
        if (accounts.state.value.sessionStatus != AccountSessionStatus.RESTORING) return
        val settled = withTimeoutOrNull(4_000L) {
            accounts.state.first { it.sessionStatus != AccountSessionStatus.RESTORING }
        }
        if (settled != null) return
        // A late result resumes only this channel. A retry supersedes its waiting request.
        publishHome(request, FeedState(loaded = true, error = "账号恢复时间较长，正在等待验证"))
        accounts.state.first { it.sessionStatus != AccountSessionStatus.RESTORING }
        publishHome(request, FeedState(loading = true))
    }

    internal fun activeSingleColumn(feed: HomeFeed): Boolean =
        if (feed == HomeFeed.GUESS) guessPager != null else channelPager.activeSingleColumn(feed)

    internal fun onHomeCardsVisible(feed: HomeFeed, ids: List<String>) {
        if (state.value.homeFeed != feed || ids.isEmpty()) return
        if (feed == HomeFeed.GUESS) guessPager?.onVisible(ids)
        else channelPager.onVisible(feed, ids)
    }

    // Missing published ratings are cached as zero. Keep them separate from playback identities.
    private val ratings = androidx.compose.runtime.mutableStateMapOf<String, Double>()
    internal val homeRatings: Map<String, Double> get() = ratings

    internal suspend fun loadHomeRatings(ids: List<String>) {
        val visible = ids.toSet()
        val missing = state.value.home.items.filter { it.id in visible && it.score == null && it.id !in ratings }
        if (ratings.size > 200) ratings.keys.retainAll(visible)
        for (batch in missing.chunked(com.hongguo.api.service.Client.EPISODE_BATCH_SIZE)) {
            try {
                ratings.putAll(repository.homeRatings(batch.map { it.id }))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Optional metadata must never block or fail the feed.
                break
            }
        }
    }

    internal fun onHomeCardViewed(cardId: String) {
        val current = state.value
        val owner = homeOwner
        if (current.homeFeed != HomeFeed.GUESS || owner != accounts.ownerKey) return
        if (cardId.isBlank() || cardId == lastViewedHomeCardId) return
        val items = current.home.items
        if (items.none { it.id == cardId }) return
        lastViewedHomeCardId = cardId
        if (items.size <= 1) return
        persistUnviewedHomeCache(owner, items)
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

    fun selectTab(tab: AppTab) = navigate(tab, rememberOrigin = true)

    fun openLibraryTab() = selectTab(state.value.libraryTabOrder.defaultTab)

    private fun navigate(tab: AppTab, rememberOrigin: Boolean) {
        if (tab != AppTab.HOME) {
            // The feed survives tab navigation. Keep its positions, but release media and pending loads.
            recommendationPreloads.clear()
            recentFeedPreviews.clearMedia()
            immersivePlayback.clear()
        }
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
        if (rememberOrigin && tab.isMyLibrary && !state.value.tab.isMyLibrary) myLibraryOrigin = state.value.tab
        if (rememberOrigin && tab.isLibrary && !state.value.tab.isLibrary && state.value.tab != AppTab.ACCOUNT) libraryOrigin = state.value.tab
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
            AppTab.HOME -> if (!state.value.home.loaded && !state.value.home.loading) refreshHome()
            AppTab.PLAY_HISTORY, AppTab.HISTORY, AppTab.FAVORITES, AppTab.OVERVIEW, AppTab.FOLLOWING -> {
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
        val current = state.value
        val sameOwner = homeOwner == accounts.ownerKey
        if (sameOwner && current.homeFeed == feed && (current.home.loaded || current.home.loading)) return
        val saved = homeRequests[feed]?.takeIf {
            sameOwner && (it.page.items.isNotEmpty() || it.job?.isActive == true)
        }
        mutableState.update { it.copy(homeFeed = feed, home = saved?.page ?: FeedState()) }
        if (saved == null) refreshHome() else recommendationPreloads.clear()
    }

    private fun publishHome(request: HomeRequest, page: FeedState) {
        if (homeRequests[request.feed] !== request || homeOwner != accounts.ownerKey) return
        request.page = page
        mutableState.update { if (it.homeFeed == request.feed) it.copy(home = page) else it }
    }

    fun refreshHome() = requestHome(false)
    fun loadMoreHome() = requestHome(true)

    fun retryHome() {
        if (state.value.home.loading || state.value.home.loadingMore) return
        requestHome(append = false, retry = true)
    }

    private fun requestHome(append: Boolean, retry: Boolean = false, readStartupCard: Boolean = false) {
        val owner = accounts.ownerKey
        val ownerChanged = homeOwner != owner
        if (ownerChanged) {
            homeOwner = owner
            homeRequests.values.forEach { it.job?.cancel() }
            homeRequests.clear()
            guessPager = null
            channelPager.clear()
            lastViewedHomeCardId = null
            clearRecommendationPreloads(includeSelected = true)
        }
        val feed = state.value.homeFeed
        val current = homeRequests[feed]?.page ?: FeedState()
        val guess = feed == HomeFeed.GUESS
        val channel = channelPager.supports(feed)
        val continuing = append && !ownerChanged
        if (continuing && (current.loading || current.loadingMore || !current.hasMore)) return
        // A refresh replaces its pager. Keep the visible cards (never its old offset) only for
        // the same channel and owner until the replacement first page contains something.
        val retained = if (channel && !continuing) current.items else emptyList()
        if (!continuing) {
            recommendationPreloads.clear()
            current.items.forEach { recentFeedPreviews.forget(it.id) }
        }
        // A failed first page can leave a playable cached card. Keep it visible through a retry.
        val keepFirst = retry && guess && current.items.isNotEmpty() && !current.hasMore
        val previous = if (continuing || keepFirst) current else FeedState()
        val retryEmpty = retry && current.items.isEmpty()
        val request = HomeRequest(feed, previous.copy(items = retained.ifEmpty { previous.items },
            loading = !continuing, loadingMore = continuing, error = null))
        homeRequests.put(feed, request)?.job?.cancel()
        publishHome(request, request.page)
        request.job = viewModelScope.launch {
            var firstCard = if (keepFirst) previous.items.first() else null
            val home = try {
                if (guess || channel) {
                    awaitRecommendationAccount(request)
                    if (owner != accounts.ownerKey) return@launch
                }
                val page = if (guess) {
                    if (readStartupCard) {
                        val historyKey = accounts.recommendationHistoryKey(owner)
                        firstCard = withContext(Dispatchers.IO) { recommendationHistory.recentHomeCards(historyKey).firstOrNull() }
                        if (owner != accounts.ownerKey) return@launch
                        firstCard?.let { card ->
                            // The first network page owns pagination. The cached card is already playable.
                            publishHome(request, FeedState(items = listOf(card), loading = true))
                        }
                    }
                    guessPage(continuing, owner, retryEmpty)
                } else if (channel) {
                    channelPager.page(feed, accounts.recommendationHistoryKey(owner), previous, owner, retryEmpty = retry) {
                        accounts.ownerKey == owner
                    }
                } else {
                    repository.discover(feed, previous.nextOffset, previous.items.map { it.id })
                }
                val fresh = mergePage(previous, page, continuing)
                firstCard?.let { card -> fresh.copy(items = listOf(card) + fresh.items.filterNot { it.id == card.id }) } ?: fresh
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                previous.copy(items = firstCard?.let { listOf(it) } ?: previous.items,
                    loading = false, loadingMore = false, loaded = true,
                    error = readableFailure(error, if (guess) "加载推荐" else "加载首页"))
            }
            if (!currentCoroutineContext().isActive || owner != accounts.ownerKey) return@launch
            publishHome(request, if (home.items.isEmpty() && retained.isNotEmpty()) {
                home.copy(items = retained, hasMore = false, error = home.error ?: "暂时没有新剧集，已保留当前内容")
            } else home)
            if (guess && home.error == null && home.items.isNotEmpty()) {
                persistUnviewedHomeCache(owner, home.items)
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
                    fetch = fetchRecommendations,
                    previous = previous,
                    history = recommendationHistory,
                    historyKey = historyKey,
                    restoreCheckpoint = firstLoadForOwner,
                    initialCheckpoint = activeCheckpoint,
                    pullRefresh = !firstLoadForOwner,
                    fallbackOldestOnEmpty = true,
                    isCurrentOwner = { accounts.ownerKey == owner },
                    onImpressions = { impressionOwner, impressions ->
                        viewModelScope.launch { accounts.reportRecommendationImpressions(impressionOwner, impressions) }
                    },
                ).also { guessPager = it }
            }
        val page = pager.next(autoContinueEmpty = !append && !retryEmpty)
        if (!append && page.items.isEmpty() && pager.rememberedCount > 0)
            throw NoNewRecommendationsException(pager.rememberedCount)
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
        if (target.id in acc.hiddenFavoriteIds) {
            if (signedIn) accounts.setFavorite(target, add = true, expectedOwner = owner)
            else accounts.verifyFavoriteAccount()
            return
        }
        if (target.id in acc.favoriteUncertainIds) {
            if (signedIn) accounts.resolveFavorite(target.id) else accounts.verifyFavoriteAccount()
            return
        }
        val onDevice = state.value.favorites.any { it.card.id == target.id }
        val inAccount = state.value.historyOwnerId != null && acc.favorites.any { it.card.id == target.id }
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
        if (state.value.historyOwnerId != acc.profile?.id || card.id in acc.hiddenFavoriteIds) return
        val owner = accounts.ownerKey
        val signedIn = acc.sessionStatus == AccountSessionStatus.LOGGED_IN && acc.profile != null && owner != null
        val uncertain = card.id in acc.favoriteUncertainIds
        val inAccount = acc.favorites.any { it.card.id == card.id }
        if ((inAccount || uncertain) && !signedIn) {
            accounts.verifyFavoriteAccount()
            return
        }
        if (uncertain) {
            accounts.resolveFavorite(card.id)
            return
        }
        if (state.value.favorites.any { it.card.id == card.id }) library.removeFavorite(card.id)
        if (inAccount) accounts.setFavorite(card, add = false, expectedOwner = owner)
    }
    fun removeHistory(id: String) {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        val entry = view.history.firstOrNull { it.card.id == id } ?: return
        recentFeedPreviews.forget(id)
        mutableState.update { it.copy(immersiveResume = it.immersiveResume?.takeUnless { saved -> saved.card.id == id }) }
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
        recentFeedPreviews.clear()
        mutableState.update { it.copy(immersiveResume = null) }
        library.forHistoryOwner(view.historyOwnerId).clearHistory(view.history)
    }
    fun openLibrary(entry: LibraryEntry) {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        val resume = view.libraryResumeFor(entry.card.id)
        openDramaInternal(entry.card, resume, returnsToDetail = resume == null)
    }

    internal val followAccount get() = accounts.state
    internal val followOwner: String? get() {
        val owner = accounts.ownerKey ?: return null
        val view = state.value
        return owner.takeIf { view.followingReady && view.historyOwnerId == accounts.state.value.profile?.id }
    }

    internal fun setLocalFollowing(detail: DramaDetail, enabled: Boolean) = follows.set(detail, enabled)

    internal fun syncFollowing(detail: DramaDetail, target: Boolean?, owner: String) {
        if (owner != followOwner || !detail.supportsAccountFollowing()) return
        if (target == true && detail.serializing != true) return
        viewModelScope.launch {
            val confirmed = accounts.syncFollowing(detail.id, target, owner) ?: return@launch
            if (owner == followOwner) setLocalFollowing(detail, confirmed)
        }
    }

    internal fun discardFollowingCheck(id: String, owner: String) {
        if (owner == followOwner) accounts.discardFollowingCheck(id, owner)
    }

    fun removeFollowing(ids: Set<String>) = follows.remove(ids)
    fun restoreFollowing(ownerId: String?, entries: List<FollowingEntry>) = follows.restore(ownerId, entries)
    fun refreshFollowing(force: Boolean = false) = follows.refresh(force)

    fun playFromLibrary(card: DramaCard) {
        val view = state.value
        if (view.historyOwnerId != accounts.state.value.profile?.id) return
        // The follow button promises episode 1 after history is cleared. Ignore stale favorite checkpoints.
        val resume = view.history.firstOrNull { it.card.id == card.id } ?: LibraryEntry(card, episodeIndex = 1)
        openDramaInternal(card, resume, autoPlay = true, returnsToDetail = false)
    }

    internal suspend fun libraryEpisodes(card: DramaCard): DramaDetail {
        val owner = state.value.historyOwnerId
        return repository.details(card).also {
            if (owner == state.value.historyOwnerId) follows.updateDetail(it)
        }
    }

    internal fun playLibraryEpisode(card: DramaCard, detail: DramaDetail, selected: Int) {
        val view = state.value
        if (card.id != detail.id || selected !in detail.episodes.indices ||
            view.historyOwnerId != accounts.state.value.profile?.id) return
        val resume = view.history.firstOrNull { it.card.id == card.id }
        val checkpoint = resume?.let { historyResume(detail.episodes, it) }
        val position = checkpoint?.takeIf { it.episodePosition == selected }?.positionMs ?: 0L
        openPreparedDrama(card, detail, selected, resume = resume, positionOverrideMs = position)
    }
    fun setAutoPlayNext(enabled: Boolean) {
        preferences.edit().putBoolean("auto_play_next", enabled).apply()
        mutableState.update { it.copy(autoPlayNext = enabled) }
        // VideoPlayer removes the playlist item. A manual swipe may still use the prepared stream.
        if (enabled && state.value.preloadNext) prefetchNext()
    }
    fun setPlaybackOptions(options: PlaybackOptions) {
        options.save(preferences)
        mutableState.update { it.copy(playbackOptions = options) }
    }

    fun setDefaultMuted(enabled: Boolean) {
        preferences.edit().putBoolean("default_muted", enabled).apply()
        mutableState.update { it.copy(defaultMuted = enabled, sessionSoundEnabled = false) }
    }

    fun setSessionSoundEnabled(enabled: Boolean) {
        mutableState.update { if (it.defaultMuted) it.copy(sessionSoundEnabled = enabled) else it }
    }
    fun setFeedFraming(framing: FeedFraming) {
        preferences.edit { putString("feed_framing", framing.key) }
        mutableState.update { it.copy(feedFraming = framing) }
    }

    fun setPreloadRecommend(enabled: Boolean) {
        preferences.edit { putBoolean("preload_recommend", enabled) }
        mutableState.update { it.copy(preloadRecommend = enabled) }
        if (!enabled) recommendationPreloads.clear()
    }

    internal fun preloadRecommended(card: DramaCard?) {
        val current = state.value
        val owner = accounts.state.value.profile?.id
        if (card == null || !current.preloadRecommend || current.tab != AppTab.HOME ||
            current.homeFeed != HomeFeed.GUESS || current.selectedCard != null || current.playerOpen ||
            owner != current.historyOwnerId || current.home.items.none { it.id == card.id }) return
        val resume = immersiveHistoryFor(card.id)
        if (recentFeedPreviews.contains(card, owner, current.playbackQuality, resume)) return
        recommendationPreloads.request(card, owner, current.playbackQuality, resume)
    }

    internal fun clearRecommendationPreloads(includeSelected: Boolean = false) {
        recommendationPreloads.clear(if (includeSelected) null else state.value.selectedCard?.id)
        if (includeSelected) recentFeedPreviews.clear()
    }

    internal fun rememberRecentFeedPreview(
        card: DramaCard, ownerId: String?, quality: String, detail: DramaDetail?, video: PreparedVideo,
        positionMs: Long, resumeAtStart: LibraryEntry?, feed: HomeFeed, feedKey: String, switchedCard: Boolean,
    ) {
        val current = state.value
        // Disposal can run after the next channel has already replaced the visible page.
        val source = homeRequests[feed]?.page ?: return
        if (current.themeStyle != AppThemeStyle.IMMERSIVE || current.playerOpen ||
            current.historyOwnerId != ownerId || accounts.state.value.profile?.id != ownerId ||
            homeOwner != accounts.ownerKey || current.playbackQuality != quality ||
            source.items.firstOrNull()?.id != feedKey || source.items.none { it.id == card.id }) return
        // The full player owns its own handoff. Channel switches can use the same bounded preview cache as swipes.
        val keepMedia = when {
            current.tab != AppTab.HOME -> false
            current.selectedCard != null && current.playerReturnsToDetail -> false
            current.selectedCard == null && (feed != current.homeFeed || (switchedCard && feed == HomeFeed.GUESS)) -> true
            else -> return
        }
        recentFeedPreviews.remember(card, ownerId, quality, detail, video, positionMs, resumeAtStart, keepMedia)
    }

    fun setPreloadNext(enabled: Boolean) {
        preferences.edit().putBoolean("preload_next", enabled).apply()
        mutableState.update { it.copy(preloadNext = enabled) }
        if (enabled) { prefetchAttemptedFor = -1; prefetchNext() } else discardPrefetch()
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

    fun setLandscapeStatusAlwaysVisible(enabled: Boolean) {
        preferences.edit { putBoolean("landscape_status_always_visible", enabled) }
        mutableState.update { it.copy(landscapeStatusAlwaysVisible = enabled) }
    }

    fun setPortraitVideoBackdrop(enabled: Boolean) {
        preferences.edit { putBoolean("portrait_video_backdrop", enabled) }
        mutableState.update { it.copy(portraitVideoBackdrop = enabled) }
    }

    fun reportPlayerPlaying(playing: Boolean) {
        playerCurrentlyPlaying = playing
    }

    private fun castTitle(): String {
        val current = state.value
        val detail = current.detail ?: return "有个果"
        val episode = detail.episodes.getOrNull(current.episodePosition) ?: return detail.title
        return "${detail.title} · 第 ${episode.index} 集"
    }

    internal fun castTo(device: DlnaDevice, requestId: Long, positionMs: Long, durationMs: Long) {
        val current = state.value
        val video = current.video
        if (!current.playerOpen || current.playbackError != null || video == null || video.requestId != requestId) {
            cast.dismissPicker()
            showPlayerNotice("剧集已切换，请重新选择电视")
            return
        }
        cast.connect(device, video, castTitle(), positionMs, durationMs)
    }

    private fun recordTvPosition(video: PreparedVideo, remote: CastUiState) {
        if (!isCurrentVideo(video.episodeId, video.requestId)) return
        if (!state.value.firstFrameRendered) onFirstFrame(video.episodeId, video.requestId)
        if (remote.playing) accountPlaybacks[video.requestId]?.let { it.watchState = it.watchState.onPlaying() }
        reportPlayerPlaying(remote.playing)
        val clock = castWatch ?: watchTimeTracker.openSession().also { castWatch = it }
        clock.update(remote.playing, hasMedia = true, visible = true, seeking = false)
        savePosition(video.episodeId, remote.positionMs, video.requestId, remote.durationMs, periodic = true)
    }

    private fun stopCastClock() {
        castWatch?.close()
        castWatch = null
        reportPlayerPlaying(false)
    }

    private fun returnToPhone(video: PreparedVideo?, remote: CastUiState, play: Boolean, message: String?) {
        stopCastClock()
        if (video != null && isCurrentVideo(video.episodeId, video.requestId)) {
            val position = if (remote.ended) 0L else remote.positionMs
            if (!remote.ended) savePosition(video.episodeId, position, video.requestId, remote.durationMs, force = true)
            mutableState.update {
                it.copy(resumePositionMs = position, resumePlayWhenReady = play && !remote.ended,
                    firstFrameRendered = false, playbackStatus = if (play) "正在载入播放器" else "已暂停")
            }
        } else if (!play) {
            mutableState.update { it.copy(resumePlayWhenReady = false) }
        }
        if (message != null) showPlayerNotice(message)
    }

    private fun stopCasting() {
        if (castOwner.isInitialized()) cast.disconnect(resume = false)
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
        if (wasBlocking && state.value.preloadNext) {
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
        if (wasBlocking && state.value.preloadNext) {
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
        seasonJob?.cancel()
        if (casting) cast.pauseForTimer()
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
        if (style != AppThemeStyle.IMMERSIVE) {
            immersivePlayback.clear()
            recentFeedPreviews.clear()
        }
        preferences.edit { putString(ThemePreferences.STYLE, style.key) }
        mutableState.update { it.copy(themeStyle = style) }
    }
    fun setNavBarStyle(style: NavBarStyle) {
        preferences.edit { putString(ThemePreferences.NAV_BAR_STYLE, style.key) }
        mutableState.update { it.copy(navBarStyle = style) }
    }
    fun setPlaybackSpeedStyle(style: PlaybackSpeedStyle) {
        preferences.edit { putString(ThemePreferences.PLAYBACK_SPEED_STYLE, style.key) }
        mutableState.update { it.copy(playbackSpeedStyle = style) }
    }
    fun setLibraryTabOrder(order: LibraryTabOrder) {
        preferences.edit { putString(ThemePreferences.LIBRARY_TAB_ORDER, order.key) }
        mutableState.update { it.copy(libraryTabOrder = order, tab = if (it.tab.isLibrary) order.defaultTab else it.tab) }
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

    fun setPlayerAspectMode(mode: PlayerAspectMode, landscape: Boolean) {
        if (state.value.playerAspectMode(landscape) == mode) return
        preferences.edit { putString(if (landscape) PREF_LANDSCAPE_ASPECT else PREF_PORTRAIT_ASPECT, mode.key) }
        mutableState.update {
            if (landscape) it.copy(landscapeAspectMode = mode) else it.copy(portraitAspectMode = mode)
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        val selected = normalizedPlaybackSpeed(speed) ?: return
        preferences.edit { putFloat("playback_speed", selected) }
        // 手动选速会覆盖手势锁定的值。
        mutableState.update { it.copy(playbackSpeed = selected, sessionPlaybackSpeed = null) }
    }

    /** Keep the lock across episodes, but ignore late callbacks from a previous player. */
    fun togglePlaybackSpeedLock(requestId: Long) {
        mutableState.update { current ->
            if (!current.playerOpen || current.video?.requestId != requestId) current
            else current.copy(sessionPlaybackSpeed = if (current.sessionPlaybackSpeed == null) current.holdPlaybackSpeed else null)
        }
    }

    /** Updates the persisted default quality from settings without starting or reopening playback. */
    fun setDefaultPlaybackQuality(quality: String) {
        if (quality !in PlaybackQualities || quality == state.value.playbackQuality) return
        discardPrefetch()
        clearRecommendationPreloads(includeSelected = true)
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
            putBoolean("danmaku_merge_duplicates", next.mergeDuplicates)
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
            detailReturnsToPlayer = false, lastTransitionAutomatic = false, offlinePlayback = false, sessionPlaybackSpeed = null) }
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

    private suspend fun preparePreviewSource(episode: Episode, seriesId: String, quality: String): PreparedVideo =
        completedDownload(seriesId, episode.id)?.let { downloadManager.verifiedVideo(it) }
            ?: repository.prepare(episode, seriesId, allowFallback = false, quality = quality) { _, _, _ -> }

    internal suspend fun takePreloadedPreview(
        card: DramaCard, resume: LibraryEntry?, quality: String,
    ): Pair<DramaDetail, PreparedVideo>? {
        val owner = accounts.state.value.profile?.id
        if (state.value.historyOwnerId != owner) return null
        return recommendationPreloads.takePreview(card, owner, quality, resume)
    }

    /** Opens the saved episode or the first episode for the active feed card. Only full-screen playback writes history. */
    internal suspend fun preparePreviewEpisode(
        card: DramaCard,
        resume: LibraryEntry?,
        quality: String = state.value.playbackQuality,
    ): Pair<DramaDetail, PreparedVideo> {
        val detail = repository.details(card)
        return detail to preparePreviewSource(previewEpisode(detail, resume), detail.id, quality)
    }

    internal suspend fun previewFirstEpisode(card: DramaCard): Pair<DramaDetail, PreparedVideo> =
        preparePreviewEpisode(card, resume = null, quality = "")

    /** Fast preview path when the feed card already includes episode 1's vid (skips serial details() RTT). */
    internal suspend fun prepareFastPreviewEpisode(card: DramaCard, quality: String = state.value.playbackQuality): PreparedVideo? {
        val vid = card.firstEpisodeVid.takeIf { it.isNotBlank() } ?: return null
        return preparePreviewSource(Episode(vid, 1, ""), card.id, quality)
    }

    internal suspend fun previewCommentsDetail(card: DramaCard): DramaDetail = repository.details(card)

    internal fun immersiveHistoryFor(cardId: String): LibraryEntry? {
        val current = state.value
        if (current.historyOwnerId != accounts.state.value.profile?.id) return null
        val history = current.history.firstOrNull { it.card.id == cardId }
        val closing = current.immersiveResume?.takeIf { it.card.id == cardId }
        return closing?.takeIf { history == null || it.updatedAt >= history.updatedAt } ?: history
    }

    /** Continue the active feed card, transferring the already-buffered player when its media matches. */
    internal fun playFromPreview(
        card: DramaCard,
        resume: LibraryEntry?,
        preloadedDetail: DramaDetail? = null,
        media: ImmersivePlaybackMedia? = null,
    ) {
        val current = state.value
        if (current.historyOwnerId != accounts.state.value.profile?.id || current.tab != AppTab.HOME ||
            current.themeStyle != AppThemeStyle.IMMERSIVE || current.selectedCard != null || current.playerOpen) {
            media?.let(immersivePlayback::releaseMedia)
            return
        }
        val entry = resume?.takeIf { it.card.id == card.id } ?: immersiveHistoryFor(card.id)
        openFromPreview(card, entry, preloadedDetail, fromImmersiveFeed = true, media = media)
    }

    fun playFromPreview(card: DramaCard, episode: Episode, positionMs: Long, preloadedDetail: DramaDetail? = null) {
        val entry = LibraryEntry(card, episode.id, episode.index.coerceAtLeast(1), positionMs)
        openFromPreview(card, entry, preloadedDetail, fromImmersiveFeed = false, media = null)
    }

    private fun openFromPreview(
        card: DramaCard,
        entry: LibraryEntry?,
        preloadedDetail: DramaDetail?,
        fromImmersiveFeed: Boolean,
        media: ImmersivePlaybackMedia?,
    ) {
        if (preloadedDetail != null && preloadedDetail.id == card.id && preloadedDetail.episodes.isNotEmpty()) {
            val target = entry?.let { historyResume(preloadedDetail.episodes, it) }
            val position = target?.positionMs ?: entry?.positionMs?.takeUnless { fromImmersiveFeed }
            openPreparedDrama(card, preloadedDetail, target?.episodePosition ?: 0, resume = entry,
                positionOverrideMs = position, fromImmersiveFeed = fromImmersiveFeed, immersiveMedia = media)
            return
        }
        openDramaInternal(card, entry, autoPlay = true, returnsToDetail = false, fromImmersiveFeed = fromImmersiveFeed,
            immersiveMedia = media)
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
        positionOverrideMs: Long? = null,
        fromImmersiveFeed: Boolean = false,
        immersiveMedia: ImmersivePlaybackMedia? = null,
        returnsToDetail: Boolean = false,
    ) {
        val historyOwner = accounts.state.value.profile?.id
        detailHistoryOwner = historyOwner
        pendingLibrary = resume
        pendingAutoPlay = true
        cancelSearch()
        cancelDetailAndMedia()
        if (fromImmersiveFeed) {
            immersivePlaybackCardId = card.id
            immersivePlayback.begin(card.id, historyOwner, immersiveMedia)
        }
        val version = ++detailVersion
        val position = positionOverrideMs?.coerceAtLeast(0)
        mutableState.update {
            it.copy(
                selectedCard = card, detail = detail, loadingDetail = false, detailError = null,
                related = emptyList(), reviewFirstPage = null, video = null, queuedNextVideo = null,
                preparing = false, preparationStage = "", playbackError = null, episodePosition = selected,
                playbackStatus = "", firstFrameRendered = false, resumePositionMs = position ?: 0,
                resumePlayWhenReady = true, playerOpen = true, detailReturnsToPlayer = false,
                playerReturnsToDetail = returnsToDetail, lastTransitionAutomatic = false, offlinePlayback = downloadId != null,
                sessionPlaybackSpeed = null,
            )
        }
        if (downloadId == null) {
            follows.updateDetail(detail)
            val cardSnapshot = cardFor(detail)
            libraryPersistence.launch {
                library.refreshCard(cardSnapshot)
                if (historyOwner != null) library.forHistoryOwner(historyOwner).refreshCard(cardSnapshot)
            }
        }
        startEpisode(selected, resumeOverrideMs = position, downloadId = downloadId, fromImmersiveFeed = fromImmersiveFeed)
        if (downloadId == null) loadRelatedWorks(card.id, version)
    }

    fun openDrama(card: DramaCard) = openDramaInternal(card, null, returnsToDetail = true)
    /** Opens the drama and starts its last-watched (or first) episode as soon as the episode list arrives. */
    fun playDrama(card: DramaCard) = openDramaInternal(card, null, autoPlay = true, returnsToDetail = false)

    /** A panel can briefly outlive the episode during automatic transitions. */
    internal fun playSeason(currentId: String, work: RelatedWork) {
        val current = state.value
        val detail = current.detail ?: return
        if (current.offlinePlayback || casting || detail.id != currentId || detailHistoryOwner != accounts.state.value.profile?.id) return
        val target = RelatedWorks.seasonChoices(detail.id, detail.title, current.related)
            .firstOrNull { it.work?.series?.id == work.series.id }?.work ?: return
        if (target.upcoming) return
        val card = target.toCard()
        if (!current.playerOpen) {
            openDramaInternal(card, null, autoPlay = true, returnsToDetail = true)
            return
        }

        // Keep the current player (and its landscape orientation) until the target can be opened.
        val owner = detailHistoryOwner
        val version = detailVersion
        fun stillSelected() = version == detailVersion && state.value.playerOpen && !casting &&
            accounts.state.value.profile?.id == owner
        seasonJob?.cancel()
        seasonJob = viewModelScope.launch {
            val next = try { repository.details(card) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (stillSelected()) showPlayerNotice(readableFailure(error, "打开第${target.seasonNumber}季"))
                return@launch
            }
            if (!stillSelected()) return@launch
            seasonJob = null
            val watched = visibleHistoryFor(card.id, owner)
            val checkpoint = watched?.let { historyResume(next.episodes, it) }
            val selected = checkpoint?.episodePosition ?: savedEpisodeIndex(next, owner)
            flushPendingPlaybackPosition()
            state.value.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
            openPreparedDrama(card, next, selected, watched, positionOverrideMs = checkpoint?.positionMs,
                returnsToDetail = current.playerReturnsToDetail)
        }
    }

    private fun savedEpisodeIndex(detail: DramaDetail, owner: String?): Int {
        val key = resumeKey(owner, detail.id)
        val lastId = preferences.getString("$key.episode", null)
        val lastIndex = preferences.getInt("$key.index", -1)
        return detail.episodes.indexOfFirst { it.id == lastId }.takeIf { it >= 0 }
            ?: detail.episodes.indexOfFirst { it.index == lastIndex }.takeIf { it >= 0 } ?: 0
    }

    private fun loadRelatedWorks(seriesId: String, version: Int) {
        relatedJob?.cancel()
        relatedJob = viewModelScope.launch {
            collectRelatedWorks(seriesId) { works ->
                if (version == detailVersion) mutableState.update { it.copy(related = works) }
            }
        }
    }

    /** A library picker owns its results independently of the playing drama. Dates can arrive later. */
    internal suspend fun collectRelatedWorks(seriesId: String, update: (List<RelatedWork>) -> Unit) {
        var works = try { repository.related(seriesId) }
            catch (error: CancellationException) { throw error }
            catch (_: Exception) { return }
        update(works)
        for (work in works.filter { it.upcoming }.take(3)) {
            val text = try { repository.upcomingRelease(work) }
                catch (error: CancellationException) { throw error }
                catch (_: Exception) { continue }
            if (text.isBlank()) continue
            works = works.map { if (it.series.id == work.series.id) it.copy(releaseText = text) else it }
            update(works)
        }
    }

    private fun openDramaInternal(
        card: DramaCard,
        resume: LibraryEntry?,
        autoPlay: Boolean = false,
        returnsToDetail: Boolean = true,
        fromImmersiveFeed: Boolean = false,
        immersiveMedia: ImmersivePlaybackMedia? = null,
    ) {
        val historyOwner = accounts.state.value.profile?.id
        detailHistoryOwner = historyOwner
        pendingLibrary = resume
        pendingAutoPlay = autoPlay
        cancelSearch()
        cancelDetailAndMedia()
        if (fromImmersiveFeed) {
            immersivePlaybackCardId = card.id
            immersivePlayback.begin(card.id, historyOwner, immersiveMedia)
        }
        val version = ++detailVersion
        mutableState.update {
            it.copy(selectedCard = card, detail = null, loadingDetail = true, detailError = null, related = emptyList(), reviewFirstPage = null,
                offlinePlayback = false,
                video = null, queuedNextVideo = null, preparing = false, preparationStage = "", playbackError = null,
                episodePosition = -1, playbackStatus = "", firstFrameRendered = false, resumePositionMs = 0,
                resumePlayWhenReady = true, playerOpen = false, detailReturnsToPlayer = false,
                playerReturnsToDetail = returnsToDetail, lastTransitionAutomatic = false, sessionPlaybackSpeed = null)
        }
        loadRelatedWorks(card.id, version)
        detailJob = viewModelScope.launch {
            try {
                val detail = if (state.value.tab.isLibrary) repository.details(card)
                    else recommendationPreloads.cachedDetail(card.id, historyOwner) ?: repository.details(card)
                if (version != detailVersion || !currentCoroutineContext().isActive || accounts.state.value.profile?.id != historyOwner) return@launch
                follows.updateDetail(detail)
                val watched = resume ?: visibleHistoryFor(card.id, historyOwner)
                val checkpoint = watched?.let { historyResume(detail.episodes, it) }
                val selected = checkpoint?.episodePosition ?: savedEpisodeIndex(detail, historyOwner)
                val shouldAutoPlay = autoPlay || (resume != null && checkpoint != null && !checkpoint.seriesEnded)
                mutableState.update {
                    it.copy(
                        detail = detail,
                        loadingDetail = false,
                        episodePosition = selected,
                        playerReturnsToDetail = if (shouldAutoPlay) it.playerReturnsToDetail else true,
                    )
                }
                val cardSnapshot = cardFor(detail)
                libraryPersistence.launch {
                    library.refreshCard(cardSnapshot)
                    if (historyOwner != null) library.forHistoryOwner(historyOwner).refreshCard(cardSnapshot)
                }
                if (shouldAutoPlay) {
                    startEpisode(selected, resumeOverrideMs = checkpoint?.positionMs, fromImmersiveFeed = fromImmersiveFeed)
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

    fun retryDetails() {
        val current = state.value
        current.selectedCard?.let { card ->
            openDramaInternal(card, pendingLibrary, pendingAutoPlay, current.playerReturnsToDetail,
                fromImmersiveFeed = immersivePlaybackCardId == card.id)
        }
    }

    private var studioCatalog: StudioCatalog? = null

    /** Keep this detail's lookup and pages across layout changes without touching normal search history. */
    internal fun studioFor(detail: DramaDetail, card: DramaCard): StudioCatalog {
        studioCatalog?.takeIf { it.version == detailVersion && it.seriesId == detail.id }?.let { return it }
        return StudioCatalog(detail, card, detailVersion, repository::search, repository::studioPage).also { studioCatalog = it }
    }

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
        val page = repository.seriesReviews.page(seriesId, offset)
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
        clearRecommendationPreloads(includeSelected = true)
        preferences.edit { putString("playback_quality", quality) }
        mutableState.update { it.copy(playbackQuality = quality) }
        playEpisode(current.episodePosition, resumeOverrideMs = positionMs.takeIf { it >= 0 } ?: currentResumePositionMs(current),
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
        fromImmersiveFeed: Boolean = false,
    ) {
        val current = state.value
        val detail = current.detail ?: return
        val episode = detail.episodes.getOrNull(position) ?: return
        val historyOwner = detailHistoryOwner
        if (historyOwner != accounts.state.value.profile?.id) return
        if (!automatic) seasonJob?.cancel()
        val uploadOwner = accounts.ownerKey
        if (historyOwner != accounts.state.value.profile?.id) return
        if (casting) {
            val remote = cast.state.value
            if (current.video != null && !remote.ended) {
                savePosition(current.video.episodeId, remote.positionMs, current.video.requestId, remote.durationMs, force = true)
            }
            stopCastClock()
            cast.preparingNext()
        }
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
        if (fromImmersiveFeed && local != null) immersivePlayback.discardOffer()
        val ready = reusedQueued ?: preload?.takeReady()
            ?: (if (local == null) adjacentEpisode.take(episode.id) else null)
            ?: if (fromImmersiveFeed && local == null) immersivePlayback.offeredVideo(episode.id, current.playbackQuality) else null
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
        val positionKey = "${resumeKey(historyOwner, detail.id)}.${episode.id}.position"
        val savedPosition = if (restart || automatic) 0 else resumeOverrideMs ?: checkpoint?.takeIf { it.episodePosition == position }?.positionMs
            ?: episodePositionCache[positionKey] ?: preferences.getLong(positionKey, 0)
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
        finishEpisodeSwitch(current, position)
        if (readyVideo != null) {
            preload?.discard()
            if (casting) cast.load(readyVideo, castTitle(), savedPosition)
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
                        stopCasting()
                    }
                    video ?: return@launch
                } else {
                    val localVideo = local?.let { downloadManager.verifiedVideo(it) }
                    if (localVideo != null) {
                        localVideo
                    } else {
                        if (local != null) releaseDownload()
                        preload?.awaitVideo()
                            ?: recommendationPreloads.takeEpisode(detail, episode, historyOwner, current.playbackQuality)
                            ?: repository.prepare(episode, detail.id, quality = current.playbackQuality) { stage, done, total ->
                            if (version == mediaVersion) mutableState.update {
                                it.copy(preparationStage = stage, preparationDone = done, preparationTotal = total)
                            }
                        }
                    }
                }
                if (version != mediaVersion || !currentCoroutineContext().isActive) {
                    releaseVideo(prepared)
                    return@launch
                }
                val video = prepared.copy(requestId = requestId)
                mutableState.update { it.copy(video = video, preparing = false, playbackStatus = "正在载入播放器") }
                if (casting) cast.load(video, castTitle(), savedPosition)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                if (version == mediaVersion) {
                    releaseDownload()
                    mutableState.update {
                        it.copy(preparing = false, playbackError = if (current.offlinePlayback)
                            "无法读取下载文件，请检查保存位置或重新下载。" else readableFailure(error, "准备播放"), playbackStatus = "")
                    }
                    stopCasting()
                }
            } finally {
                // A just-finished offline download can win while the online target is resolving.
                preload?.discard()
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
            playEpisode(current.episodePosition, resumeOverrideMs = currentResumePositionMs(current),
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
        seasonJob?.cancel()
        stopCasting()
        flushPendingPlaybackPosition()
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
        seasonJob?.cancel()
        stopCasting()
        val current = state.value
        if (!current.playerOpen) return
        val previous = current.video
        val exitToOrigin = !current.playerReturnsToDetail
        val cardId = current.detail?.id ?: current.selectedCard?.id
        val owner = accounts.state.value.profile?.id
        val returningToFeed = exitToOrigin && !current.offlinePlayback && cardId != null &&
            cardId == immersivePlaybackCardId && current.tab == AppTab.HOME &&
            current.themeStyle == AppThemeStyle.IMMERSIVE && detailHistoryOwner == owner
        immersivePlayback.closePlayer(cardId, owner, returningToFeed)
        flushPendingPlaybackPosition()
        val closing = if (returningToFeed) closingImmersiveResume(cardId, owner) else null
        immersivePlaybackCardId = null
        setSleepTimerOff(silent = true)
        playerCurrentlyPlaying = false
        current.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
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
                    offlinePlayback = false, sessionPlaybackSpeed = null,
                    immersiveResume = closing ?: it.immersiveResume,
                )
            } else {
                it.copy(
                    playerOpen = false, video = null, queuedNextVideo = null, preparing = false,
                    preparationStage = "", playbackError = null, playbackStatus = "", firstFrameRendered = false,
                    resumePlayWhenReady = true, detailReturnsToPlayer = false, lastTransitionAutomatic = false,
                    sessionPlaybackSpeed = null,
                )
            }
        }
        releaseVideo(previous)
        releaseDownload()
    }

    private fun closingImmersiveResume(cardId: String?, owner: String?): LibraryEntry? {
        val playback = lastRenderedRequest?.let(accountPlaybacks::get) ?: return null
        if (!playback.rendered || playback.entry.card.id != cardId || playback.historyOwner != owner ||
            !playback.hasObservedPosition) return null
        val completed = playback.watchState == EpisodeWatchState.COMPLETED
        return playback.entry.copy(
            positionMs = if (completed) playback.durationMs else playback.lastPositionMs,
            completed = completed,
            updatedAt = System.currentTimeMillis(),
        )
    }

    fun onPlayerForeground(active: Boolean) {
        if (active && !playerForeground) prefetchAttemptedFor = -1
        playerForeground = active
        if (!active) {
            flushPendingPlaybackPosition()
            state.value.video?.let { accounts.flushProgress(accountPlaybacks[it.requestId]?.owner) }
            if ((state.value.backgroundPlayback || casting) && state.value.playerOpen) {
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
            playEpisode(state.value.episodePosition, resumeOverrideMs = currentResumePositionMs(state.value), playWhenReady = state.value.resumePlayWhenReady)
        } else if (state.value.firstFrameRendered) prefetchNext()
    }

    private fun finishEpisodeSwitch(current: HongguoUiState, nextPosition: Int) {
        if (current.preloadNext && current.firstFrameRendered && !current.offlinePlayback &&
            current.playbackError == null && kotlin.math.abs(current.episodePosition - nextPosition) == 1) {
            adjacentEpisode.replace(current.video)
        } else {
            adjacentEpisode.replace(null)
            releaseVideo(current.video)
        }
    }

    private fun canPreloadNext(current: HongguoUiState): Boolean =
        current.playerOpen && !current.offlinePlayback && (playerForeground || (current.backgroundPlayback && current.autoPlayNext)) &&
            current.preloadNext && !current.sleepTimer.blocksAutoAdvance && current.playbackError == null

    private fun prefetchNext() {
        val current = state.value
        if (!canPreloadNext(current) || !bufferReadyForPrefetch || !current.firstFrameRendered) return
        val requestId = current.video?.requestId ?: return
        val detail = current.detail ?: return
        val episode = detail.episodes.getOrNull(current.episodePosition + 1) ?: return
        if (current.queuedNextVideo?.episodeId == episode.id || nextPreload?.episodeId == episode.id) return
        if (prefetchAttemptedFor == requestId) return
        prefetchAttemptedFor = requestId
        discardNext()
        val preload = EpisodePreload(episode.id, ::releaseVideo)
        nextPreload = preload
        preload.start(viewModelScope,
            prepare = {
                val local = completedDownload(detail.id, episode.id)
                local?.let { downloadManager.verifiedVideo(it) }
                    ?: adjacentEpisode.take(episode.id)
                    ?: repository.prepare(episode, detail.id, allowFallback = false, quality = current.playbackQuality) { _, _, _ -> }
            },
            warm = repository::warmNext,
            warmAfterHandoff = true,
            onReady = { prepared -> acceptPreloadedNext(requestId, episode.id, preload, prepared) })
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
        // Keep the reader handle until the source is taken, superseded, or discarded.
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
        val now = System.currentTimeMillis()
        accountPlaybacks[nextRequestId] = AccountPlayback(
            nextEntry, historyOwner, store, uploadOwner, rendered = true,
            lastCheckpointAt = now, lastCloudReportAt = now,
        )
        while (accountPlaybacks.size > 16) accountPlaybacks.remove(accountPlaybacks.keys.first())
        lastRenderedRequest = nextRequestId
        libraryPersistence.launch {
            store.recordPlayback(nextEntry.card, nextEpisode.id, nextEpisode.index, 0L)
        }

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
        finishEpisodeSwitch(current, nextPosition)
    }

    fun onQueuedNextFailed(requestId: Long) {
        val queued = state.value.queuedNextVideo ?: return
        if (queued.requestId != requestId) return
        discardNext()
    }

    private fun discardPrefetch() {
        adjacentEpisode.replace(null)
        discardNext()
    }

    private fun discardNext() {
        nextPreload?.discard()
        nextPreload = null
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
            val now = System.currentTimeMillis()
            playback.lastCheckpointAt = now
            playback.lastCloudReportAt = now
            lastRenderedRequest = requestId
            val entry = playback.entry
            val startPos = if (playback.hasObservedPosition) playback.lastPositionMs else state.value.resumePositionMs
            libraryPersistence.launch {
                playback.store.recordPlayback(entry.card, episodeId, entry.episodeIndex, startPos)
            }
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
        // A manual season choice takes priority over autoplay at the end of this episode.
        if (seasonJob?.isActive == true) return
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
                detail.serializing == true -> onPlaybackStatus(episodeId, requestId, "已追平，等待更新")
                next == null -> onPlaybackStatus(episodeId, requestId, "已播完最后一集")
                next.upcoming -> onPlaybackStatus(episodeId, requestId, "已播完最后一集，${next.season}" +
                    next.releaseText.ifEmpty { "待上线" } + "，可在详情页预约")
                current.autoPlayNext && !casting -> playDrama(next.toCard())
                else -> onPlaybackStatus(episodeId, requestId, "已播完最后一集，${next.season}可在详情页观看")
            }
        }
    }

    private fun currentResumePositionMs(current: HongguoUiState): Long {
        val playback = current.video?.let { accountPlaybacks[it.requestId] }
        return if (playback != null && playback.hasObservedPosition) playback.lastPositionMs else current.resumePositionMs
    }

    private fun flushPendingPlaybackPosition() {
        val video = state.value.video ?: return
        val playback = accountPlaybacks[video.requestId] ?: return
        if (!playback.hasPendingPersist) return
        savePosition(playback.entry.episodeId, playback.lastPositionMs, video.requestId, playback.durationMs, force = true)
    }

    private fun persistResumePrefsAsync(
        key: String,
        episodeId: String,
        resumePos: Long,
        updateSeriesEpisode: Boolean,
        episodeIndex: Int,
    ) {
        episodePositionCache["$key.$episodeId.position"] = resumePos
        libraryPersistence.launch {
            val editor = preferences.edit().putLong("$key.$episodeId.position", resumePos)
            if (updateSeriesEpisode) {
                editor.putString("$key.episode", episodeId).putInt("$key.index", episodeIndex)
            }
            editor.apply()
        }
    }

    fun savePosition(episodeId: String, positionMs: Long, requestId: Long? = null,
                     durationMs: Long = 0, force: Boolean = false, completed: Boolean = false,
                     periodic: Boolean = false) {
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
            libraryPersistence.launch {
                playback.store.recordPlayback(entry.card, episodeId, entry.episodeIndex, position)
            }
        }
        playback.watchState = if (completed) EpisodeWatchState.COMPLETED else EpisodeWatchState.WATCHING
        val resumePos = if (completed) 0 else position
        playback.lastPositionMs = resumePos
        playback.hasObservedPosition = true
        val key = resumeKey(playback.historyOwner, entry.card.id)
        val selected = current.detail?.episodes?.getOrNull(current.episodePosition)
        val updateSeriesEpisode = selected?.id == episodeId && current.detail?.id == entry.card.id

        if (periodic && !force && !completed) {
            // Avoid blocking the UI thread with full LibraryStore JSON serialization or triggering
            // root-level Compose recompositions every 2s during active playback.
            playback.hasPendingPersist = true
            episodePositionCache["$key.$episodeId.position"] = resumePos
            val now = System.currentTimeMillis()
            if (isPeriodicSaveDue(playback.lastCheckpointAt, now, PERIODIC_CHECKPOINT_INTERVAL_MS)) {
                playback.lastCheckpointAt = now
                persistResumePrefsAsync(key, episodeId, resumePos, updateSeriesEpisode, entry.episodeIndex)
            }
            if (!playback.offline && isPeriodicSaveDue(playback.lastCloudReportAt, now, PERIODIC_CLOUD_REPORT_INTERVAL_MS)) {
                playback.lastCloudReportAt = now
                accounts.reportProgress(
                    entry.copy(positionMs = position, completed = false, updatedAt = now),
                    playback.durationMs, false, playback.owner)
            }
            return
        }

        playback.hasPendingPersist = false
        val now = System.currentTimeMillis()
        playback.lastCheckpointAt = now
        persistResumePrefsAsync(key, episodeId, resumePos, updateSeriesEpisode, entry.episodeIndex)
        libraryPersistence.launch {
            playback.store.updatePosition(entry.card, episodeId, entry.episodeIndex, position, completed)
        }
        if (!playback.offline && (!completed || playback.durationMs > 0)) {
            playback.lastCloudReportAt = now
            accounts.reportProgress(
                entry.copy(positionMs = position, completed = completed, updatedAt = now),
                playback.durationMs, force, playback.owner)
        }
        if (isCurrentVideo(episodeId, id)) mutableState.update { it.copy(resumePositionMs = resumePos) }
    }

    fun backToSearch() {
        flushPendingPlaybackPosition()
        pendingLibrary = null
        pendingAutoPlay = false
        cancelDetailAndMedia()
        mutableState.update { it.copy(selectedCard = null, detail = null, loadingDetail = false, detailError = null, reviewFirstPage = null,
            preparing = false, video = null, queuedNextVideo = null, playbackError = null, episodePosition = -1,
            playbackStatus = "", firstFrameRendered = false, resumePlayWhenReady = true, playerOpen = false,
            detailReturnsToPlayer = false, playerReturnsToDetail = true, lastTransitionAutomatic = false, offlinePlayback = false,
            sessionPlaybackSpeed = null) }
    }

    private fun cancelDetailAndMedia() {
        seasonJob?.cancel()
        stopCasting()
        immersivePlaybackCardId = null
        immersivePlayback.clear()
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
        detail.episodes.size, detail.summary, score = detail.score, studio = detail.studio)

    override fun onCleared() {
        clearRecommendationPreloads(includeSelected = true)
        flushPendingPlaybackPosition()
        cancelSearch()
        cancelDetailAndMedia()
        homeRequests.values.forEach { it.job?.cancel() }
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
