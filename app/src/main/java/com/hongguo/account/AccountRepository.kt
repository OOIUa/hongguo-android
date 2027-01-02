package com.hongguo.account

import android.content.Context
import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.AccountCredentialSource
import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.AccountVerificationStage
import com.hongguo.account.protocol.CloudAccountClient
import com.hongguo.account.protocol.CloudFavorite
import com.hongguo.account.protocol.FavoriteShelf
import com.hongguo.account.protocol.FavoriteFolder
import com.hongguo.account.protocol.FollowingProtocol
import com.hongguo.account.protocol.CloudLike
import com.hongguo.account.protocol.CloudStats
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.CloudProgress
import com.hongguo.account.protocol.CloudReservation
import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessFeedClient
import com.hongguo.account.protocol.GuessImpression
import com.hongguo.account.protocol.AppPhoneLogin
import com.hongguo.account.protocol.PhoneLogin
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.ReservationOrigin
import com.hongguo.account.protocol.Series
import com.hongguo.account.protocol.WebLogin
import com.hongguo.account.protocol.WebsiteProfile
import com.hongguo.account.protocol.validBusinessAccountId
import com.hongguo.android.DramaCard
import com.hongguo.android.LibraryCodec
import com.hongguo.android.LibraryEntry
import com.hongguo.android.LibrarySnapshot
import com.hongguo.android.comments.EpisodeComment
import com.hongguo.android.comments.EpisodeCommentClient
import com.hongguo.android.comments.EpisodeCommentPage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong

/** A small injectable boundary keeps auth, persistence and account-switch tests off the network. */
internal interface AccountGateway {
    fun prepareCredentials(credentials: AccountCredentials): AccountCredentials
    fun profile(credentials: AccountCredentials, onWebsite: (WebsiteProfile) -> Unit = {}): CloudProfile
    fun history(credentials: AccountCredentials): List<CloudProgress>
    fun favorites(credentials: AccountCredentials): FavoriteShelf
    fun favoriteFolders(credentials: AccountCredentials, ownerId: String, shelf: List<CloudFavorite>): List<FavoriteFolder> = emptyList()
    /** Lightweight shelf check used before/after favorite writes; defaults to [favorites] for test doubles. */
    fun favoriteShelf(credentials: AccountCredentials): FavoriteShelf = favorites(credentials)
    fun reservations(credentials: AccountCredentials, online: Boolean): List<CloudReservation>
    fun reservationsForConfirmation(credentials: AccountCredentials, online: Boolean): List<CloudReservation> =
        reservations(credentials, online)
    fun readHistory(credentials: AccountCredentials): List<CloudProgress>
    fun likes(credentials: AccountCredentials): List<CloudLike>
    fun stats(credentials: AccountCredentials): CloudStats
    fun setFavorite(credentials: AccountCredentials, id: String, add: Boolean, bookType: Int)
    fun isFollowing(credentials: AccountCredentials, id: String, beforeExecute: () -> Unit): Boolean
    fun setFollowing(credentials: AccountCredentials, id: String, add: Boolean, beforeExecute: () -> Unit)
    fun reserve(credentials: AccountCredentials, work: RelatedWork)
    fun cancelReservation(credentials: AccountCredentials, reservation: CloudReservation, origin: ReservationOrigin)
    fun upload(credentials: AccountCredentials, progress: CloudProgress, episodeCount: Int)
    /** 猜你喜欢；credentials 为 null 时请求匿名推荐流。 */
    fun recommendations(credentials: AccountCredentials?, cursor: GuessCursor): GuessBatch
    /** 尽力上报已展示的推荐卡片曝光统计；测试替身默认忽略。 */
    fun reportRecommendationImpressions(credentials: AccountCredentials?, impressions: List<GuessImpression>) {}
    fun cancelAll()
}

internal interface AccountLogin {
    fun qr(): WebLogin.Qr
    fun poll(): Boolean
    fun credentials(): AccountCredentials
    fun send(number: String): PhoneLogin.Sent
    fun verify(code: String): AccountCredentials
    fun cancel()
}

private fun accountHttp() = OkHttpClient.Builder().callTimeout(25, TimeUnit.SECONDS)
    .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()

private class LiveAccountGateway(http: OkHttpClient) : AccountGateway {
    private val client = CloudAccountClient(http)
    override fun prepareCredentials(credentials: AccountCredentials) = client.prepareCredentials(credentials)
    override fun profile(credentials: AccountCredentials, onWebsite: (WebsiteProfile) -> Unit) = client.profile(credentials, onWebsite)
    override fun history(credentials: AccountCredentials) = client.history(credentials)
    override fun favorites(credentials: AccountCredentials) = client.favorites(credentials)
    override fun favoriteFolders(credentials: AccountCredentials, ownerId: String, shelf: List<CloudFavorite>) =
        client.favoriteFolders(credentials, ownerId, shelf)
    override fun favoriteShelf(credentials: AccountCredentials) = client.favoriteShelf(credentials)
    override fun reservations(credentials: AccountCredentials, online: Boolean) = client.reservations(credentials, online)
    override fun reservationsForConfirmation(credentials: AccountCredentials, online: Boolean) =
        client.reservations(credentials, online, requireComplete = true)
    override fun readHistory(credentials: AccountCredentials) = client.readHistory(credentials)
    override fun likes(credentials: AccountCredentials) = client.likes(credentials)
    override fun stats(credentials: AccountCredentials) = client.stats(credentials)
    override fun setFavorite(credentials: AccountCredentials, id: String, add: Boolean, bookType: Int) =
        client.setFavorite(credentials, id, add, bookType)
    override fun isFollowing(credentials: AccountCredentials, id: String, beforeExecute: () -> Unit) =
        client.isFollowing(credentials, id, beforeExecute)
    override fun setFollowing(credentials: AccountCredentials, id: String, add: Boolean, beforeExecute: () -> Unit) =
        client.setFollowing(credentials, id, add, beforeExecute)
    override fun reserve(credentials: AccountCredentials, work: RelatedWork) = client.reserve(credentials, work)
    override fun cancelReservation(credentials: AccountCredentials, reservation: CloudReservation, origin: ReservationOrigin) =
        client.cancelReservation(credentials, reservation, origin)
    override fun upload(credentials: AccountCredentials, progress: CloudProgress, episodeCount: Int) = client.upload(credentials, progress, episodeCount)
    private val guess = GuessFeedClient(http)
    override fun recommendations(credentials: AccountCredentials?, cursor: GuessCursor) = guess.page(credentials, cursor)
    override fun reportRecommendationImpressions(credentials: AccountCredentials?, impressions: List<GuessImpression>) {
        guess.reportImpressions(credentials, impressions)
    }
    override fun cancelAll() { client.cancelAll(); guess.cancelAll() }
}

private class LiveAccountLogin(private val http: OkHttpClient, private val smsDevice: SmsDeviceRegistration) : AccountLogin {
    private val login = WebLogin(http)
    @Volatile private var cancelled = false
    @Volatile private var phone: AppPhoneLogin? = null
    override fun qr() = login.qr()
    override fun poll() = login.poll()
    override fun credentials() = login.credentials()
    override fun send(number: String): PhoneLogin.Sent {
        if (cancelled) throw CancellationException()
        val attempt = AppPhoneLogin(http, smsDevice.obtain())
        phone = attempt
        if (cancelled) {
            attempt.cancel()
            throw CancellationException()
        }
        return attempt.send(number)
    }
    override fun verify(code: String) = checkNotNull(phone).verify(code)
    override fun cancel() {
        cancelled = true
        login.cancel()
        phone?.cancel()
    }
}

private fun liveAccountLoginFactory(http: OkHttpClient, store: AccountStore): () -> AccountLogin {
    val registration = store.smsDeviceRegistration(CloudAccountClient(http)::registerDevice)
    return { LiveAccountLogin(http, registration) }
}

/** Application-owned session. Every async result is fenced by the active session generation. */
class AccountRepository internal constructor(
    private val persistence: AccountPersistence,
    private val gateway: AccountGateway,
    private val loginFactory: () -> AccountLogin,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val now: () -> Long = System::currentTimeMillis,
    private val episodeComments: EpisodeCommentClient = EpisodeCommentClient(accountHttp()),
) {
    constructor(context: Context) : this(AccountStore(context), accountHttp())

    private constructor(store: AccountStore, http: OkHttpClient) : this(
        store,
        LiveAccountGateway(http),
        liveAccountLoginFactory(http, store),
        CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        episodeComments = EpisodeCommentClient(http),
    )

    private val lock = Any()
    private val mutableState = MutableStateFlow(AccountState(sessionStatus = AccountSessionStatus.RESTORING, busy = true))
    val state: StateFlow<AccountState> = mutableState.asStateFlow()
    private var disk = AccountDisk()
    private var generation = 0L
    private var ownerGeneration = 0L
    private val observationSequence = AtomicLong()
    private val lastObserved = mutableMapOf<String, PendingProgress>()
    private var forceProgressThroughSequence = -1L
    private var favoriteRevision = 0L
    private var reservationRevision = 0L
    private val reservationWrites = Mutex()
    private var activeLogin: AccountLogin? = null
    private var loginJob: Job? = null
    private var refreshJob: Job? = null
    private var networkRetryJob: Job? = null
    private var networkRevision = 0L
    private var progressJob: Job? = null
    private var progressWriting = false
    private var progressTaskId = 0L
    private var countdownJob: Job? = null
    private val favoriteJobs = mutableMapOf<String, Job>()
    private val lastUploaded = mutableMapOf<String, PendingProgress>()
    private var lastProgressUploadAt = 0L

    val ownerKey: String? get() = synchronized(lock) {
        disk.profile?.id?.takeIf { mutableState.value.sessionStatus == AccountSessionStatus.LOGGED_IN }?.let { "$it:$ownerGeneration" }
    }
    fun recommendationHistoryKey(expectedOwner: String?): String = synchronized(lock) {
        if (expectedOwner == null) "anonymous"
        else {
            check(expectedOwner == ownerKey) { "账号已变化，请刷新猜你喜欢" }
            "account:${disk.profile!!.id}"
        }
    }
    /**
     * 猜你喜欢一批。[owner] 为调用方开始本轮时读到的 [ownerKey]：null 走匿名流；非空时只在
     * 仍是同一登录会话时携带该账号凭据，账号已切换或退出则报错，不会把旧会话的分页混入新账号。
     */
    suspend fun recommendations(owner: String?, cursor: GuessCursor): GuessBatch {
        val credentials = synchronized(lock) {
            if (owner == null) null
            else if (ownerKey != owner) throw AccountProtocolException("账号已变化，请刷新猜你喜欢")
            else disk.credentials ?: throw AccountProtocolException("账号已退出，请刷新猜你喜欢")
        }
        return runInterruptible(io) { gateway.recommendations(credentials, cursor) }
    }

    /** 尽力异步上报推荐曝光过滤信号；账号已变化或失败时静默忽略。 */
    suspend fun reportRecommendationImpressions(owner: String?, impressions: List<GuessImpression>) {
        if (impressions.isEmpty()) return
        val credentials = synchronized(lock) {
            if (owner == null) null
            else if (ownerKey != owner) return
            else disk.credentials ?: return
        }
        try {
            runInterruptible(io) { gateway.reportRecommendationImpressions(credentials, impressions) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            // 曝光上报仅用于辅助服务端去重，失败不影响推荐浏览。
        }
    }

    internal suspend fun loadEpisodeComments(seriesId: String, episodeId: String, cursor: String?, expectedOwner: String?): EpisodeCommentPage =
        withEpisodeCommentSession(expectedOwner, sending = false) { credentials, checkSession ->
            episodeComments.page(seriesId, episodeId, cursor, credentials, checkSession)
        }

    internal suspend fun sendEpisodeComment(seriesId: String, episodeId: String, text: String, expectedOwner: String?): EpisodeComment? =
        withEpisodeCommentSession(expectedOwner, sending = true) { credentials, checkSession ->
            episodeComments.send(seriesId, episodeId, text, checkNotNull(credentials), checkSession)
        }

    private suspend fun <T> withEpisodeCommentSession(expectedOwner: String?, sending: Boolean,
                                                       operation: (AccountCredentials?, () -> Unit) -> T): T {
        val (ticket, credentials) = synchronized(lock) {
            if (expectedOwner != ownerKey) throw CancellationException("评论账号已切换。")
            val credentials = if (expectedOwner == null) null else
                disk.credentials ?: throw CancellationException("评论账号已切换。")
            if (sending && credentials == null) throw AccountProtocolException("请先登录红果账号再发表评论。")
            generation to credentials
        }
        fun checkSession() = synchronized(lock) {
            if (ticket != generation || expectedOwner != ownerKey) throw CancellationException("评论账号已切换。")
        }

        return try {
            val result = runInterruptible(io) { checkSession(); operation(credentials, ::checkSession) }
            currentCoroutineContext().ensureActive()
            checkSession()
            result
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            checkSession()
            if (credentials != null && requiresLogin(error)) invalidate(ticket)
            throw error
        }
    }

    /** UI confirmation fence only; it never grants cloud access like ownerKey. */
    val sessionKey: String get() = synchronized(lock) { generation.toString() }

    init {
        synchronized(lock) { readSavedAccountLocked() }
    }

    private fun readSavedAccountLocked() {
        val g = generation
        mutableState.value = AccountState(sessionStatus = AccountSessionStatus.RESTORING, busy = true)
        refreshJob = scope.launch(io) {
            // Some TVs briefly cannot open the keystore during cold start.
            val loaded = try {
                loadWithRetry()
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                val stage = (error as? AccountReadFailure)?.stage ?: AccountReadStage.FILE
                synchronized(lock) {
                    if (generation == g) mutableState.value = AccountState(
                        sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION, localReadFailed = true,
                        loginDiagnostic = "ACCOUNT_LOCAL_${stage.name}",
                        message = "${stage.hint}，已保留原有登录资料，请稍后重试")
                }
                return@launch
            }
            synchronized(lock) {
                if (generation != g) return@launch
                disk = loaded
                val status = when {
                    loaded.profile != null -> AccountSessionStatus.RESTORING
                    loaded.websiteCredentials != null -> AccountSessionStatus.WEBSITE_ONLY
                    else -> AccountSessionStatus.SIGNED_OUT
                }
                showCacheLocked(AccountState(sessionStatus = status, busy = status == AccountSessionStatus.RESTORING,
                    websiteProfile = loaded.websiteProfile.takeIf { status == AccountSessionStatus.WEBSITE_ONLY }))
                updatePhoneCountdownLocked()
                if (loaded.profile != null) restoreLocked()
            }
            startCountdown()
        }
    }

    private suspend fun loadWithRetry(): AccountDisk {
        for (backoff in longArrayOf(250, 750, 2_000)) {
            try { return runInterruptible(io) { persistence.load() } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                val stage = (error as? AccountReadFailure)?.stage
                if (stage == AccountReadStage.CONTENT) throw error
                // A cold Keystore may expose only the shared key on the first read. Reopen
                // once, still requiring full authentication before any use of the snapshot.
                if (stage == AccountReadStage.INTEGRITY && backoff != 250L) throw error
                // A cold TV's Keystore can still be starting after the ordinary one-second retry.
                if (backoff == 2_000L && stage != AccountReadStage.KEYSTORE) throw error
                delay(backoff)
            }
        }
        return runInterruptible(io) { persistence.load() }
    }

    private fun state(change: (AccountState) -> AccountState) = synchronized(lock) { mutableState.value = change(mutableState.value) }
    private fun current(g: Long) = synchronized(lock) { generation == g }
    private fun cacheLocked() = disk.profile?.id?.let { disk.accounts[it] } ?: AccountCache()
    private fun showCacheLocked(state: AccountState = mutableState.value) {
        val c = cacheLocked()
        // Keep the actual shelf and the write guard intact. A local choice only affects this account's display.
        val visible = if (c.hiddenFavoriteIds.isEmpty()) c.favorites else c.favorites.filterNot { it.card.id in c.hiddenFavoriteIds }
        mutableState.value = state.copy(profile = disk.profile, history = c.history, favorites = visible, likes = c.likes,
            favoriteFolders = c.favoriteFolders,
            pendingFollowing = c.pendingFollowing,
            followingStatus = if (state.profile?.id == disk.profile?.id) state.followingStatus else emptyMap(),
            reservations = c.reservations, reservationOnlineIds = c.reservationOnlineIds,
            reservationReleaseTexts = c.reservationReleaseTexts, syncEnabled = c.syncEnabled,
            hiddenFavoriteIds = c.hiddenFavoriteIds, favoriteUncertainIds = c.favoriteAttempts.keys - c.hiddenFavoriteIds,
            favoriteRemovalIssue = state.favoriteRemovalIssue?.takeIf { issue -> visible.any { it.card.id == issue.seriesId } },
            pendingProgressCount = c.pending.size, lastSyncAt = c.lastSyncAt,
            progressUploadError = state.progressUploadError.takeIf { c.pending.isNotEmpty() && state.profile?.id == disk.profile?.id })
    }
    private fun saveLocked(next: AccountDisk): Boolean = try {
        persistence.save(next)
        disk = next
        true
    } catch (_: Exception) {
        mutableState.value = mutableState.value.copy(message = SAVE_FAILURE)
        false
    }
    private fun cacheChange(g: Long, transform: (AccountCache) -> AccountCache): Boolean = synchronized(lock) {
        if (generation != g) return@synchronized false
        val uid = disk.profile?.id ?: return@synchronized false
        val next = transform(cacheLocked())
        if (!saveLocked(disk.copy(accounts = disk.accounts + (uid to next)))) return@synchronized false
        showCacheLocked()
        true
    }

    private fun resetRequestsLocked() {
        loginJob?.cancel(); refreshJob?.cancel(); progressJob?.cancel()
        networkRetryJob?.cancel()
        progressJob = null; progressWriting = false; progressTaskId++
        favoriteRevision++
        favoriteJobs.values.forEach { it.cancel() }; favoriteJobs.clear()
        activeLogin?.cancel(); activeLogin = null
        gateway.cancelAll()
        episodeComments.cancelAll()
        mutableState.value = mutableState.value.copy(busy = false, waitingForNetwork = false, qrBytes = null, qrExpiresAt = 0, qrRemainingSeconds = 0,
            phoneStep = PhoneStep.IDLE, phoneMasked = "", favoriteBusyIds = emptySet(), favoriteRemovalIssue = null,
            reservationBusyIds = emptySet(), reservationItemIds = emptyMap(), reservationResult = null,
            followingStatus = emptyMap())
    }

    /** A canceled scan, verification or old player can never restore a superseded account. */
    fun cancelLogin() = synchronized(lock) {
        // Leaving the account screen after success must not invalidate an active player's owner.
        if (activeLogin == null) return@synchronized
        generation++
        resetRequestsLocked()
    }

    private fun loginBlockedLocked() = mutableState.value.run {
        localReadFailed || localClearFailed || sessionStatus == AccountSessionStatus.RESTORING
    }

    private fun beginLogin(): Pair<Long, AccountLogin>? = synchronized(lock) {
        if (loginBlockedLocked()) return@synchronized null
        generation++
        resetRequestsLocked()
        val login = loginFactory()
        activeLogin = login
        mutableState.value = mutableState.value.copy(message = null, loginDiagnostic = null, sessionExpired = false, busy = true)
        generation to login
    }

    fun startQrLogin() {
        val (g, login) = beginLogin() ?: return
        loginJob = scope.launch(io) {
            try {
                val qr = runInterruptible(io) { login.qr() }
                val expires = now() + qr.expiresIn.coerceIn(0, 600) * 1000L
                if (!current(g)) return@launch
                state { it.copy(busy = false, qrBytes = qr.image, qrExpiresAt = expires, qrRemainingSeconds = qr.expiresIn.coerceAtLeast(0)) }
                while (isActive && current(g) && now() < expires) {
                    delay(2_000)
                    if (!current(g) || now() >= expires) break
                    state { it.copy(qrRemainingSeconds = ((expires - now() + 999) / 1000).coerceAtLeast(0).toInt()) }
                    if (runInterruptible(io) { login.poll() }) {
                        val credentials = runInterruptible(io) { login.credentials() }
                        finishLogin(g, credentials)
                        return@launch
                    }
                }
                if (current(g)) state { it.copy(qrBytes = null, qrRemainingSeconds = 0, message = "二维码已过期，请手动重新获取") }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { handleLoginFailure(g, error, "扫码登录未完成，请重新获取二维码后再试") }
        }
    }

    fun sendSms(phone: String) {
        val number = try {
            PhoneLogin.parse(phone)
        } catch (error: IllegalArgumentException) {
            state { it.copy(message = error.message ?: "请输入有效手机号") }; return
        }
        val (g, login) = synchronized(lock) {
            if (loginBlockedLocked() || mutableState.value.busy || now() < disk.smsRetryAt) {
                updatePhoneCountdownLocked(); return
            }
            // Guard is persisted BEFORE the request, including uncertain delivery and process restarts.
            if (!saveLocked(disk.copy(smsRetryAt = now() + 60_000))) return
            updatePhoneCountdownLocked()
            beginLogin() ?: return
        }
        startCountdown()
        loginJob = scope.launch(io) {
            try {
                val sent = runInterruptible(io) { login.send(number) }
                if (!current(g)) return@launch
                synchronized(lock) {
                    if (generation != g) return@synchronized
                    saveLocked(disk.copy(smsRetryAt = maxOf(disk.smsRetryAt, now() + sent.retrySeconds.coerceIn(1, 3600) * 1000L)))
                    updatePhoneCountdownLocked()
                    mutableState.value = mutableState.value.copy(busy = false, phoneStep = PhoneStep.CODE_SENT,
                        phoneMasked = sent.maskedMobile)
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { handleLoginFailure(g, error, "验证码发送未获确认，请稍后重新获取") }
        }
    }

    fun verifySms(code: String) {
        val value = code.trim()
        if (!value.matches(Regex("[0-9]{4,8}"))) { state { it.copy(message = "请输入短信中的验证码") }; return }
        val pair = synchronized(lock) {
            if (mutableState.value.busy || mutableState.value.phoneStep != PhoneStep.CODE_SENT) return
            val login = activeLogin ?: return
            mutableState.value = mutableState.value.copy(busy = true, phoneStep = PhoneStep.IDLE, message = null)
            generation to login
        }
        loginJob = scope.launch(io) {
            try { finishLogin(pair.first, runInterruptible(io) { pair.second.verify(value) }) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (error is PhoneLogin.Failure && error.canRetryCode) {
                    if (current(pair.first)) state { it.copy(busy = false, phoneStep = PhoneStep.CODE_SENT, message = error.message) }
                } else handleLoginFailure(pair.first, error, "本次验证未完成，请稍后重新获取验证码")
            }
        }
    }

    fun importCookie(cookie: String) = completeWebLogin(cookie)

    /** An explicit App import has its own authentication proof; a website session is not required. */
    fun importAppCookie(cookie: String) = completeImportedLogin(cookie, AccountCredentialSource.APP)

    /** Called only with cookies captured from the official HTTPS website or entered by the user. */
    fun completeWebLogin(cookie: String) = completeImportedLogin(cookie, AccountCredentialSource.WEBSITE)

    private fun completeImportedLogin(cookie: String, source: AccountCredentialSource) {
        val clean = cookie.trim()
        if (clean.length !in 1..65_536 || clean.any { it == '\r' || it == '\n' || it == '\u0000' } ||
            clean.split(';').none { part -> part.substringBefore('=').trim() in setOf("sessionid", "sessionid_ss") && part.substringAfter('=', "").trim().isNotBlank() }) {
            state { it.copy(message = "未取得完整的登录态，请重新登录") }; return
        }
        val (g, _) = beginLogin() ?: return
        loginJob = scope.launch(io) {
            try { finishLogin(g, AccountCredentials(clean, source = source)) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { handleLoginFailure(g, error, "账号验证请求未完成，请检查网络后重试") }
        }
    }

    fun retryWebsiteAccount() {
        val (g, saved) = synchronized(lock) {
            if (mutableState.value.busy || disk.profile != null) return
            val credentials = disk.websiteCredentials ?: return
            (beginLogin() ?: return).first to credentials
        }
        loginJob = scope.launch(io) {
            try { finishLogin(g, saved) }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) { handleLoginFailure(g, error, "账号资料读取未完成，请稍后重试", saved) }
        }
    }

    private suspend fun finishLogin(g: Long, web: AccountCredentials) {
        if (!current(g)) return
        val credentials = runInterruptible(io) { gateway.prepareCredentials(web) }
        if (!current(g)) return
        var website: WebsiteProfile? = null
        val profile = try { runInterruptible(io) { gateway.profile(credentials) { website = it } } }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            // PROFILE is reached only after the website has proved its session. Keep that proof
            // separate from an active cloud owner; retry never requests another SMS or QR.
            if (credentials.source == AccountCredentialSource.WEBSITE && error is AccountProtocolException &&
                error.verificationStage == AccountVerificationStage.PROFILE) synchronized(lock) {
                if (generation == g && disk.profile == null) {
                    if (!saveLocked(disk.copy(websiteCredentials = credentials, websiteProfile = website))) {
                        throw AccountProtocolException("官网会话未能保存，请检查本机空间后重试",
                            verificationStage = AccountVerificationStage.PROFILE, diagnostic = error.diagnostic)
                    }
                    mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.WEBSITE_ONLY,
                        websiteProfile = website, localClearFailed = false)
                }
            }
            throw error
        }
        if (!validBusinessAccountId(profile.id)) throw AccountProtocolException("未取得有效的红果账号身份，请重新验证",
            verificationStage = AccountVerificationStage.PROFILE)
        synchronized(lock) {
            if (generation != g) return
            if (!saveLocked(disk.copy(credentials = credentials, profile = profile, websiteCredentials = null, websiteProfile = null))) {
                // The QR has already been consumed. Use the regular failure path to end polling and remove it.
                throw AccountProtocolException(SAVE_FAILURE)
            }
            ownerGeneration++
            lastUploaded.clear(); lastObserved.clear(); lastProgressUploadAt = 0
            activeLogin?.cancel(); activeLogin = null
            showCacheLocked(mutableState.value.copy(websiteProfile = null, sessionStatus = AccountSessionStatus.LOGGED_IN,
                busy = false, qrBytes = null, qrExpiresAt = 0, qrRemainingSeconds = 0, phoneStep = PhoneStep.IDLE,
                historyError = null, favoritesError = null, reservationsError = null, loginDiagnostic = null, localClearFailed = false,
                message = null))
        }
        refresh()
    }

    /** A new default network may arrive while the old profile request is still failing. */
    internal fun onNetworkAvailable() = synchronized(lock) {
        networkRevision++
        if (mutableState.value.waitingForNetwork) scheduleVerificationLocked()
    }

    private fun scheduleVerificationLocked() {
        if (networkRetryJob?.isActive == true) return
        val g = generation
        networkRetryJob = scope.launch(io) {
            delay(750) // Coalesce availability and validation events while the TV reconnects.
            synchronized(lock) {
                if (generation == g && mutableState.value.waitingForNetwork &&
                    mutableState.value.sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION) {
                    restoreLocked()
                }
            }
        }
    }

    private fun restoreLocked() {
        val credentials = disk.credentials ?: run {
            mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION,
                localReadFailed = true, busy = false, message = "本机账号资料不完整，请重试读取")
            return
        }
        val g = generation
        val networkAtStart = networkRevision
        networkRetryJob?.cancel()
        mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.RESTORING,
            busy = true, waitingForNetwork = false, message = null, loginDiagnostic = null)
        refreshJob = scope.launch(io) {
            val profile = try {
                runInterruptible(io) { gateway.profile(credentials) }.also {
                    if (!validBusinessAccountId(it.id)) throw AccountProtocolException("暂未取得有效的红果账号身份")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                synchronized(lock) {
                    if (generation != g) return@launch
                    if (requiresLogin(error)) {
                        invalidate(g)
                        return@launch
                    }
                    val waitingForNetwork = if (error is AccountProtocolException) error.networkFailure else error is IOException
                    mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION,
                        busy = false, waitingForNetwork = waitingForNetwork, loginDiagnostic = (error as? AccountProtocolException)?.diagnostic,
                        message = loginFailureMessage(error, "账号验证未完成") +
                            if (waitingForNetwork) "。已保留登录资料，联网后将自动重试" else "。已保留本机登录态与片单，可点击重新验证")
                    if (waitingForNetwork && networkRevision != networkAtStart) scheduleVerificationLocked()
                }
                return@launch
            }
            synchronized(lock) {
                if (generation != g) return@launch
                if (profile.id != disk.profile?.id) {
                    invalidate(g)
                    return@launch
                }
                if (!saveLocked(disk.copy(profile = profile))) {
                    mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION, busy = false)
                    return@launch
                }
                mutableState.value = mutableState.value.copy(sessionStatus = AccountSessionStatus.LOGGED_IN, profile = profile)
            }
            refreshLists(g, credentials)
            if (current(g)) scheduleProgress(false)
        }
    }

    fun refresh() = synchronized(lock) {
        val snapshot = mutableState.value
        when (snapshot.sessionStatus) {
            AccountSessionStatus.WEBSITE_ONLY -> retryWebsiteAccount()
            AccountSessionStatus.NEEDS_VERIFICATION -> if (activeLogin == null && !snapshot.busy) {
                if (snapshot.localReadFailed) readSavedAccountLocked() else restoreLocked()
            }
            AccountSessionStatus.LOGGED_IN -> {
                val credentials = disk.credentials ?: return
                val g = generation
                refreshJob?.cancel()
                refreshJob = scope.launch(io) {
                    refreshLists(g, credentials)
                    if (current(g)) scheduleProgress(true, manual = true)
                }
            }
            AccountSessionStatus.RESTORING, AccountSessionStatus.SIGNED_OUT -> Unit
        }
        Unit
    }

    private suspend fun refreshLists(g: Long, credentials: AccountCredentials) {
        if (!current(g)) return
        state { it.copy(busy = true) }
        var anySuccess = false
        var folderRead: Pair<Long, List<CloudFavorite>>? = null
        for (section in AccountSection.entries) {
            if (!current(g)) return
            try {
                when (section) {
                    AccountSection.HISTORY -> {
                        val progress = runInterruptible(io) { gateway.history(credentials) }
                        // Watch records add works the progress list leaves out; a failure there keeps the progress list.
                        val records = try { runInterruptible(io) { gateway.readHistory(credentials) } }
                            catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { emptyList() }
                        val rows = (progress + records).map(::historyEntry)
                        cacheChange(g) { cache ->
                            // Preserve a newer local observation and any queued update while reads are in flight.
                            // A detail batch can miss series; known names and posters survive, placeholders do not.
                            cache.copy(history = normalizeHistory(LibraryCodec.latestHistory(cache.history + rows)))
                        }
                        if (current(g)) state { it.copy(historyError = null) }
                    }
                    AccountSection.FAVORITES -> {
                        val readRevision = synchronized(lock) { favoriteRevision }
                        val shelf = runInterruptible(io) { gateway.favorites(credentials) }
                        synchronized(lock) {
                            // A list read started before/during a confirmed write must not restore the old shelf.
                            if (generation == g && favoriteRevision == readRevision && mutableState.value.favoriteBusyIds.isEmpty()) {
                                val saved = cacheChange(g) { cache ->
                                    if (!shelf.complete) return@cacheChange cache.withCheckedShelf(shelf)
                                    val normalized = normalizeFavorites(shelf.map(::favoriteEntry), cache.favorites)
                                    cache.copy(favorites = normalized, favoriteFolders = cache.favoriteFolders.onShelf(normalized))
                                }
                                if (saved && shelf.complete) folderRead = readRevision to shelf
                                state { it.copy(favoritesError = if (shelf.complete) null else "收藏列表未读全，已保留上次记录") }
                            }
                        }
                    }
                    AccountSection.LIKES -> {
                        val rows = runInterruptible(io) { gateway.likes(credentials) }.map(::likeEntry).take(200)
                        cacheChange(g) { it.copy(likes = backfilled(rows, it.likes)) }
                        if (current(g)) state { it.copy(likesError = null) }
                    }
                    AccountSection.RESERVATIONS -> {
                        val readRevision = synchronized(lock) { reservationRevision }
                        val upcoming = runInterruptible(io) { gateway.reservations(credentials, false) }
                        val online = runInterruptible(io) { gateway.reservations(credentials, true) }
                        synchronized(lock) {
                            // A refresh begun before a reservation change must not restore the old list.
                            if (generation == g && reservationRevision == readRevision && mutableState.value.reservationBusyIds.isEmpty()) {
                                if (saveReservations(g, upcoming, online)) state { it.copy(reservationsError = null) }
                            }
                        }
                    }
                }
                anySuccess = true
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (!current(g)) return
                if (requiresLogin(error)) { invalidate(g); return }
                state { current -> when (section) {
                    AccountSection.HISTORY -> current.copy(historyError = "历史读取失败，已保留上次记录")
                    AccountSection.FAVORITES -> current.copy(favoritesError = "收藏读取失败，已保留上次记录")
                    AccountSection.LIKES -> current.copy(likesError = "点赞读取失败，已保留上次记录")
                    AccountSection.RESERVATIONS -> current.copy(reservationsError = "预约读取失败，已保留上次记录")
                } }
            }
        }
        val stats = try { runInterruptible(io) { gateway.stats(credentials) } }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
        // Publish all regular lists before the optional directory request. A delayed result
        // cannot repopulate an old account or overwrite a newer confirmed favorite change.
        folderRead?.let { (revision, shelf) ->
            fun stillCurrent() = generation == g && favoriteRevision == revision && mutableState.value.favoriteBusyIds.isEmpty()
            val owner = synchronized(lock) { disk.profile?.id?.takeIf { stillCurrent() } } ?: return@let
            val folders = try { runInterruptible(io) { gateway.favoriteFolders(credentials, owner, shelf) } }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            synchronized(lock) {
                if (stillCurrent()) {
                    val cache = cacheLocked()
                    val previous = cache.favoriteFolders.associateBy { it.id }
                    val next = folders?.map { row ->
                        if (!row.detailUnavailable) row
                        else row.copy(seriesIds = row.seriesIds + previous[row.id]?.seriesIds.orEmpty())
                    }?.onShelf(cache.favorites)
                    val saved = next != null && (next == cache.favoriteFolders || cacheChange(g) { it.copy(favoriteFolders = next) })
                    state { it.copy(foldersUnavailable = !saved) }
                }
            }
        }
        if (current(g)) {
            if (stats != null) state { it.copy(stats = stats) }
            if (anySuccess) cacheChange(g) { it.copy(lastSyncAt = now()) }
            state { it.copy(busy = false) }
        }
    }

    private fun List<FavoriteFolder>.onShelf(shelf: List<LibraryEntry>): List<FavoriteFolder> {
        val ids = shelf.mapTo(hashSetOf()) { it.card.id }
        return map { it.copy(seriesIds = it.seriesIds.intersect(ids), partial = it.partial || !ids.containsAll(it.seriesIds)) }
    }

    fun selectSection(section: AccountSection) = state { it.copy(selectedSection = section) }
    fun consumeMessage() = state { it.copy(message = null) }

    fun consumeReservationResult(result: ReservationResult) = state {
        if (it.reservationResult === result) it.copy(reservationResult = null) else it
    }

    private fun reservationResult(g: Long, id: String, title: String, message: String) = synchronized(lock) {
        if (generation == g) mutableState.value = mutableState.value.copy(message = message,
            reservationResult = ReservationResult(id, title, message))
    }

    fun setSyncEnabled(enabled: Boolean) {
        synchronized(lock) {
            if (mutableState.value.sessionStatus != AccountSessionStatus.LOGGED_IN) return
            if (cacheLocked().syncEnabled == enabled) return
            // Enabling starts with future first-frame observations only, never an import of guest history.
            if (!cacheChange(generation) { it.copy(syncEnabled = enabled, pending = emptyMap()) }) return
            progressTaskId++
            progressJob?.cancel(); progressJob = null; progressWriting = false
            lastUploaded.clear(); lastObserved.clear(); lastProgressUploadAt = 0
            state { it.copy(message = if (enabled) "已开启：只上报此后实际播放的进度，本机游客记录不会上传" else "已关闭播放进度上报，未发送的进度已移除") }
        }
    }

    internal fun verifyFavoriteAccount() {
        state { it.copy(message = "正在验证账号，请在验证完成后重试。") }
        refresh()
    }

    private fun reportFavoriteFailure(g: Long, id: String, removing: Boolean, message: String) = synchronized(lock) {
        if (generation != g) return@synchronized
        val current = mutableState.value
        val entry = if (removing) current.favorites.firstOrNull { it.card.id == id } else null
        mutableState.value = if (entry == null) current.copy(message = message)
        else current.copy(message = null, favoriteRemovalIssue = FavoriteRemovalIssue(id, entry.card.title, message))
    }

    fun dismissFavoriteRemoval(issue: FavoriteRemovalIssue) = state {
        if (it.favoriteRemovalIssue === issue) it.copy(favoriteRemovalIssue = null) else it
    }

    fun hideFavoriteLocally(issue: FavoriteRemovalIssue) {
        scope.launch(io) {
            synchronized(lock) {
                val current = mutableState.value
                if (current.favoriteRemovalIssue !== issue || ownerKey == null || current.favoriteBusyIds.isNotEmpty()) return@launch
                if (cacheChange(generation) { it.copy(hiddenFavoriteIds = it.hiddenFavoriteIds + issue.seriesId) }) {
                    state { it.copy(message = "已从本机移除《${issue.title}》") }
                } else {
                    reportFavoriteFailure(generation, issue.seriesId, true, "本机保存失败，请检查存储空间后重试。")
                }
            }
        }
    }

    /** Keep the directory, but forget membership once the shelf confirms a removal. A later
     * re-add does not imply the old grouping. Compare before the local 200-entry limit. */
    private fun AccountCache.withCheckedShelf(
        shelf: FavoriteShelf, selected: DramaCard? = null, restoredAt: Long? = null,
    ): AccountCache {
        val rows = shelf.map(::favoriteEntry)
        if (!shelf.complete) {
            // A partial response can add known items, never erase unobserved entries or folder membership.
            val seen = rows.mapTo(hashSetOf()) { it.card.id }
            val merged = rows + favorites.filterNot { it.card.id in seen }
            return copy(favorites = normalizeFavorites(merged, favorites, selected, restoredAt))
        }
        val normalized = normalizeFavorites(rows, favorites, selected, restoredAt)
        if (favoriteFolders.isEmpty()) return copy(favorites = normalized)
        val ids = rows.mapTo(hashSetOf()) { it.card.id }
        return copy(favorites = normalized, favoriteFolders = favoriteFolders.map { folder ->
            folder.copy(seriesIds = folder.seriesIds.intersect(ids))
        })
    }

    fun setFavorite(card: DramaCard, add: Boolean, expectedOwner: String? = ownerKey) {
        val g: Long
        val credentials: AccountCredentials
        synchronized(lock) {
            if (expectedOwner == null || expectedOwner != ownerKey) { state { it.copy(message = "账号已变化，请重新确认收藏操作") }; return }
            val current = mutableState.value
            if (!validContentId(card.id) || current.favoriteBusyIds.isNotEmpty()) return
            if (!add && card.id in current.hiddenFavoriteIds) return
            if (card.id in current.favoriteUncertainIds) { state { it.copy(message = "此收藏操作结果待核对，请先读取云端状态") }; return }
            g = generation; credentials = disk.credentials ?: return
            favoriteRevision++
            mutableState.value = current.copy(favoriteBusyIds = setOf(card.id), favoriteRemovalIssue = null)
        }
        favoriteJobs[card.id] = scope.launch(io) {
            var submitted = false
            var acknowledged = false
            try {
                val before = runInterruptible(io) { gateway.favoriteShelf(credentials) }
                if (!current(g)) return@launch
                val item = before.checkedItem(card.id)
                // An explicit re-add first reconciles the old removal. If the server still has it, no write is needed.
                if (!cacheChange(g) { cache ->
                    val restoring = add && card.id in cache.hiddenFavoriteIds
                    val shelf = cache.withCheckedShelf(before, card, restoredAt = if (restoring) now() else null)
                    if (restoring) shelf.copy(
                        hiddenFavoriteIds = cache.hiddenFavoriteIds - card.id, favoriteAttempts = cache.favoriteAttempts - card.id,
                    ) else shelf
                }) return@launch
                if ((item != null) == add) {
                    state { it.copy(message = if (add) "已收藏" else "已取消收藏") }; return@launch
                }
                // Persist uncertainty before dispatch. Process death/cancel must not replay this write.
                if (!cacheChange(g) { it.copy(favoriteAttempts = it.favoriteAttempts + (card.id to FavoriteAttempt(add, now()))) }) return@launch
                submitted = true
                runInterruptible(io) { gateway.setFavorite(credentials, card.id, add, item?.bookType ?: 2) }
                acknowledged = true
                if (!current(g)) return@launch
                var after = runInterruptible(io) { gateway.favoriteShelf(credentials) }
                if (!current(g)) return@launch
                // Brief read-only recheck absorbs upstream shelf propagation lag without replaying the write.
                if ((after.checkedItem(card.id) != null) != add) {
                    delay(600L)
                    if (!current(g)) return@launch
                    after = runInterruptible(io) { gateway.favoriteShelf(credentials) }
                    if (!current(g)) return@launch
                }
                if ((after.checkedItem(card.id) != null) == add) {
                    if (!cacheChange(g) { it.withCheckedShelf(after, card).copy(favoriteAttempts = it.favoriteAttempts - card.id) }) return@launch
                    state { it.copy(message = if (add) "已收藏" else "已取消收藏") }
                } else {
                    if (!cacheChange(g) { it.withCheckedShelf(after, card) }) return@launch
                    reportFavoriteFailure(g, card.id, !add, if (add) "云端未确认本次收藏变化，请点击「核对」刷新状态。不会自动重试。"
                        else "已提交取消请求，云端仍显示已收藏。")
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (current(g)) {
                    if (requiresLogin(error)) {
                        invalidate(g)
                    } else if (submitted && !acknowledged && error is AccountProtocolException && error.businessRefusal) {
                        // A non-zero business code on the write itself means the server rejected it cleanly; never stick in 核对.
                        if (!cacheChange(g) { it.copy(favoriteAttempts = it.favoriteAttempts - card.id) }) return@launch
                        val code = error.errorCode
                        val action = if (add) "收藏" else "取消收藏"
                        val reason = if (code == SHARK_REJECTED) "红果风控" else "红果"
                        reportFavoriteFailure(g, card.id, !add, "${reason}拒绝了本次${action}请求" +
                            (code?.let { "（错误码 $it）" } ?: "") + "，账号收藏未变。")
                    } else {
                        reportFavoriteFailure(g, card.id, !add, when {
                            !submitted -> "无法读取云端收藏，本次未提交修改。"
                            !add -> "暂时无法确认云端是否已取消收藏。"
                            else -> "收藏请求结果不确定，请点击「核对」确认云端状态；不会自动重试"
                        })
                    }
                }
            } finally {
                synchronized(lock) {
                    if (generation == g) {
                        favoriteRevision++
                        mutableState.value = mutableState.value.copy(favoriteBusyIds = mutableState.value.favoriteBusyIds - card.id)
                        favoriteJobs.remove(card.id)
                    }
                }
            }
        }
    }

    /** The write is followed by a separate read, because code 0 only acknowledges it. A failure is never retried. */
    fun reserve(work: RelatedWork, expectedOwner: String? = ownerKey) {
        if (!work.upcoming) return
        changeReservation(work.series.id, work.series.title, expectedOwner, work)
    }

    fun cancelReservation(card: DramaCard, expectedOwner: String? = ownerKey, origin: ReservationOrigin = ReservationOrigin.DEFAULT) {
        changeReservation(card.id, card.title, expectedOwner, workToReserve = null, cancelOrigin = origin)
    }

    private fun changeReservation(displayId: String, title: String, expectedOwner: String?, workToReserve: RelatedWork?,
                                  cancelOrigin: ReservationOrigin = ReservationOrigin.DEFAULT) {
        val id = displayId.removePrefix("reservation:")
        val action = if (workToReserve == null) "取消预约" else "预约"
        val key = "reserve:$id"
        val job = synchronized(lock) {
            if (expectedOwner == null || expectedOwner != ownerKey) {
                state { it.copy(message = "账号已变化，请重新确认$action") }
                return
            }
            if (!validContentId(id) || id in mutableState.value.reservationBusyIds) return
            val g = generation
            val credentials = disk.credentials ?: return
            val itemIdHint = mutableState.value.reservationItemIds[displayId]
            reservationRevision++
            mutableState.value = mutableState.value.copy(reservationBusyIds = mutableState.value.reservationBusyIds + id)
            scope.launch(io, start = CoroutineStart.LAZY) {
                try {
                    reservationWrites.withLock {
                        if (current(g)) updateReservation(g, credentials, displayId, title, itemIdHint, workToReserve, cancelOrigin)
                    }
                } finally {
                    synchronized(lock) {
                        if (generation == g) {
                            reservationRevision++
                            mutableState.value = mutableState.value.copy(reservationBusyIds = mutableState.value.reservationBusyIds - id)
                            favoriteJobs.remove(key)
                        }
                    }
                }
            }.also { favoriteJobs[key] = it }
        }
        job.start()
    }

    private suspend fun updateReservation(
        g: Long,
        credentials: AccountCredentials,
        displayId: String,
        title: String,
        itemIdHint: String?,
        workToReserve: RelatedWork?,
        cancelOrigin: ReservationOrigin,
    ) {
        val id = displayId.removePrefix("reservation:")
        val cancelling = workToReserve == null
        val action = if (cancelling) "取消预约" else "预约"
        var submitted = false
        var acknowledged = false
        try {
            val currentRows = readReservations(g, credentials, requireComplete = cancelling)
            val matchingRows = currentRows.filter { it.itemId == itemIdHint }
                .ifEmpty { currentRows.filter { it.series.id == displayId } }
                .ifEmpty { currentRows.filter { it.series.id.removePrefix("reservation:") == id || it.itemId == id } }
            val existing = matchingRows.firstOrNull()
            if (if (cancelling) existing == null else existing != null) {
                reservationResult(g, id, title, if (cancelling) "云端已没有此预约" else "已在云端预约")
                return
            }
            if (cancelling) {
                if (matchingRows.map { it.itemId to it.online }.distinct().size > 1) {
                    reservationResult(g, id, title, "红果返回多项匹配的预约，请刷新后重试")
                    return
                }
                if (cancelOrigin == ReservationOrigin.DRAMA_CALENDAR && existing?.itemId != (itemIdHint ?: id)) {
                    reservationResult(g, id, title, "这项预约的编号已变化，请刷新后重新确认")
                    return
                }
                if (existing?.itemId.isNullOrBlank()) {
                    reservationResult(g, id, title, "红果未返回这项预约的编号，请刷新后重试")
                    return
                }
            }
            if (!current(g)) return
            submitted = true
            runInterruptible(io) {
                if (workToReserve != null) gateway.reserve(credentials, workToReserve)
                else gateway.cancelReservation(credentials, checkNotNull(existing), cancelOrigin)
            }
            acknowledged = true
            if (!current(g)) return
            val reserved = readReservations(g, credentials, requireComplete = cancelling)
                .any { row ->
                    row.series.id.removePrefix("reservation:") == id || row.itemId == id ||
                        (cancelling && (row.itemId == existing?.itemId || row.series.id == existing?.series?.id))
                }
            reservationResult(g, id, title, if (reserved != cancelling) "已确认云端${action}成功"
                else "云端未确认本次$action，请稍后刷新核对；不会自动重试")
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            if (requiresLogin(error)) synchronized(lock) {
                if (generation == g) {
                    invalidate(g)
                    reservationResult(generation, id, title, mutableState.value.message.orEmpty() +
                        if (acknowledged) "；${action}结果不确定，请在官方 App 核对" else "；本次${action}未完成，请重新登录后核对")
                }
            } else reservationResult(g, id, title, reserveFailure(error, submitted, acknowledged, action))
        }
    }

    private suspend fun readReservations(g: Long, credentials: AccountCredentials, requireComplete: Boolean): List<CloudReservation> {
        val (upcoming, online) = runInterruptible(io) {
            if (requireComplete) gateway.reservationsForConfirmation(credentials, false) to gateway.reservationsForConfirmation(credentials, true)
            else gateway.reservations(credentials, false) to gateway.reservations(credentials, true)
        }
        synchronized(lock) {
            if (generation == g) {
                if (!saveReservations(g, upcoming, online)) throw java.io.IOException("本机预约列表保存失败")
                state { it.copy(reservationsError = null) }
            }
        }
        return upcoming + online
    }

    private fun saveReservations(g: Long, upcoming: List<CloudReservation>, online: List<CloudReservation>): Boolean {
        val rows = (upcoming + online).distinctBy { it.series.id }
        if (!cacheChange(g) { it.copy(reservations = rows.map(::reservationEntry),
            reservationOnlineIds = online.map { row -> row.series.id }.toSet(), reservationReleaseTexts = releaseTexts(upcoming)) }) return false
        state { it.copy(reservationItemIds = rows.filter { row -> row.itemId.isNotBlank() }.associate { row -> row.series.id to row.itemId }) }
        return true
    }

    /** Read only. Clearing the guard permits a new explicit user action, never an automatic replay. */
    fun resolveFavorite(seriesId: String, issue: FavoriteRemovalIssue? = null) {
        val removing: Boolean
        val pair = synchronized(lock) {
            val current = mutableState.value
            if (ownerKey == null || current.favoriteBusyIds.isNotEmpty() || seriesId in current.hiddenFavoriteIds) return
            if (issue != null && (issue !== current.favoriteRemovalIssue || issue.seriesId != seriesId)) return
            removing = issue != null || cacheLocked().favoriteAttempts[seriesId]?.add == false
            favoriteRevision++
            mutableState.value = current.copy(favoriteBusyIds = setOf(seriesId), favoriteRemovalIssue = null)
            generation to (disk.credentials ?: return)
        }
        favoriteJobs[seriesId] = scope.launch(io) {
            try {
                val rows = runInterruptible(io) { gateway.favoriteShelf(pair.second) }
                if (!current(pair.first)) return@launch
                val added = rows.checkedItem(seriesId) != null
                if (!cacheChange(pair.first) { it.withCheckedShelf(rows).copy(favoriteAttempts = it.favoriteAttempts - seriesId) }) return@launch
                if (removing && added) {
                    reportFavoriteFailure(pair.first, seriesId, true, "已核对，云端仍收藏着这部剧。")
                } else {
                    state { it.copy(message = when {
                        removing -> "已核对，云端已取消收藏"
                        added -> "已核对，云端当前已收藏"
                        else -> "已核对，云端当前未收藏，可重新点击收藏"
                    }) }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (error: Exception) {
                if (current(pair.first)) {
                    if (requiresLogin(error)) invalidate(pair.first)
                    else reportFavoriteFailure(pair.first, seriesId, removing, "暂时无法核对云端收藏，请稍后再试。")
                }
            } finally {
                synchronized(lock) {
                    if (generation == pair.first) {
                        favoriteRevision++
                        mutableState.value = mutableState.value.copy(favoriteBusyIds = mutableState.value.favoriteBusyIds - seriesId)
                        favoriteJobs.remove(seriesId)
                    }
                }
            }
        }
    }

    /**
     * A passive read never imports or uploads local follows. A pending intent may only be
     * checked against the account. Confirmed explicit actions return the new local state.
     */
    internal suspend fun syncFollowing(id: String, target: Boolean?, owner: String): Boolean? {
        val credentials: AccountCredentials
        val g: Long
        val pending: Boolean?
        synchronized(lock) {
            if (ownerKey != owner || !FollowingProtocol.supports(id)) return null
            credentials = disk.credentials ?: return null
            val previous = mutableState.value.followingStatus[id] ?: FollowingStatus()
            if (previous.busy) return null
            g = generation
            pending = cacheLocked().pendingFollowing[id]
            showFollowingStatus(id, previous.copy(busy = true, message = null))
        }
        val task = currentCoroutineContext()
        // Called again on every page and after signing, when cancelAll can see the active call.
        fun checkSession() {
            task.ensureActive()
            synchronized(lock) {
                if (generation != g || ownerKey != owner) throw CancellationException("账号已变化")
            }
        }
        fun saveIntent(value: Boolean?): Boolean = synchronized(lock) {
            checkSession()
            cacheChange(g) { cache ->
                val next = if (value == null) cache.pendingFollowing - id else cache.pendingFollowing + (id to value)
                cache.copy(pendingFollowing = next)
            }
        }
        var observed: Boolean? = null
        var message: String? = null
        try {
            return withContext(io) {
                fun read(): Boolean {
                    checkSession()
                    val followed = gateway.isFollowing(credentials, id, ::checkSession)
                    checkSession()
                    observed = followed
                    return followed
                }
                val before = read()
                val desired = pending ?: target ?: return@withContext null
                if (pending == null && before == desired) return@withContext desired
                if (pending == null) {
                    if (!saveIntent(desired)) {
                        message = "本机记录保存失败，未提交追更操作"
                        return@withContext null
                    }
                    try {
                        gateway.setFollowing(credentials, id, desired, ::checkSession)
                    } catch (cancelled: CancellationException) { throw cancelled }
                    catch (error: Exception) {
                        if (requiresLogin(error)) throw error
                        if (error is AccountProtocolException && error.businessRefusal) {
                            message = if (saveIntent(null)) "账号追更操作被拒绝（错误码 ${error.errorCode}）"
                                else "账号追更操作被拒绝，待核对记录未清除"
                            return@withContext null
                        }
                        // If the response was lost, read back instead of resending.
                    }
                    read()
                }
                if (observed != desired) {
                    message = if (desired) "账号仍未确认追更" else "账号仍未确认取消追更"
                    return@withContext null
                }
                if (!saveIntent(null)) message = "账号追更已核对，本机记录保存失败"
                desired
            }
        } catch (cancelled: CancellationException) { throw cancelled }
        catch (error: Exception) {
            if (requiresLogin(error)) invalidate(g)
            else message = if (id in mutableState.value.pendingFollowing) "账号追更结果待核对" else "暂时无法读取账号追更"
            return null
        } finally {
            synchronized(lock) {
                if (generation == g && ownerKey == owner) showFollowingStatus(id, FollowingStatus(observed, message = message))
            }
        }
    }

    private fun showFollowingStatus(id: String, status: FollowingStatus) = state {
        it.copy(followingStatus = it.followingStatus + (id to status))
    }

    /** Explicitly releasing a local guard never cancels or repeats a cloud action. */
    internal fun discardFollowingCheck(id: String, owner: String) {
        scope.launch(io) {
            synchronized(lock) {
                val status = mutableState.value.followingStatus[id] ?: FollowingStatus()
                if (ownerKey != owner || status.busy || id !in cacheLocked().pendingFollowing) return@launch
                val saved = cacheChange(generation) { it.copy(pendingFollowing = it.pendingFollowing - id) }
                showFollowingStatus(id, status.copy(message = if (saved) "已停止核对，账号状态以官方为准" else "待核对记录未清除，请稍后重试"))
            }
        }
    }

    /** Caller must have rendered a first frame for this exact playback/owner. Indices are 1-based. */
    fun reportProgress(entry: LibraryEntry, durationMs: Long, force: Boolean = false, ownerKey: String? = this.ownerKey) {
        if (ownerKey == null) return
        // This method runs on the player's Main thread. Never take the disk
        // transaction lock or perform Keystore/encryption/fsync on that calling thread.
        val sequence = observationSequence.incrementAndGet()
        val observedAt = now()
        scope.launch(io) {
            var dispatch = false
            var expedite = force
            synchronized(lock) {
                if (ownerKey != this@AccountRepository.ownerKey || !validContentId(entry.card.id) || !validContentId(entry.episodeId) || entry.episodeIndex < 1) return@launch
                val cache = cacheLocked()
                if (!cache.syncEnabled) return@launch
                val seen = lastObserved[entry.card.id]
                if (seen != null && seen.revision >= sequence) return@launch
                val duration = durationMs.coerceAtLeast(0)
                val clean = entry.copy(positionMs = entry.positionMs.coerceAtLeast(0), updatedAt = observedAt)
                val pending = PendingProgress(clean, duration, sequence)
                lastObserved[entry.card.id] = pending
                expedite = force || sequence <= forceProgressThroughSequence
                val previous = cache.pending[entry.card.id] ?: lastUploaded[entry.card.id]
                if (previous != null && sameObservation(previous, clean, duration)) {
                    dispatch = expedite && cache.pending.isNotEmpty()
                } else {
                    dispatch = cacheChange(generation) { it.copy(
                        pending = ((it.pending - entry.card.id) + (entry.card.id to pending)).entries.toList().takeLast(200).associate { row -> row.toPair() },
                        history = normalizeHistory(listOf(clean) + it.history.filterNot { row -> row.card.id == clean.card.id })) }
                }
            }
            if (dispatch) scheduleProgress(expedite)
        }
    }

    fun flushProgress(ownerKey: String?, manual: Boolean = false) {
        if (ownerKey == null) return
        val through = observationSequence.get()
        scope.launch(io) {
            synchronized(lock) {
                if (ownerKey != this@AccountRepository.ownerKey) return@launch
                // A pause can overtake a queued IO persistence task. That task inherits force.
                forceProgressThroughSequence = maxOf(forceProgressThroughSequence, through)
            }
            scheduleProgress(true, manual)
        }
    }

    private fun scheduleProgress(force: Boolean, manual: Boolean = false) {
        synchronized(lock) {
            if (ownerKey == null || !cacheLocked().syncEnabled || cacheLocked().pending.isEmpty()) return
            // A failed attempt can be followed by several lifecycle saves. Keep the usual
            // cooldown for these, while still allowing an explicit retry from account settings.
            val immediate = force && (manual || mutableState.value.progressUploadError == null)
            if (progressJob?.isActive == true) {
                // Pause/finish can expedite a queued timer, but never replay a submitted write.
                if (!immediate || progressWriting) return
                progressTaskId++
                progressJob?.cancel()
                progressJob = null
            }
            val g = generation
            val credentials = disk.credentials ?: return
            val wait = if (immediate) 0 else (15_000 - (now() - lastProgressUploadAt)).coerceIn(0, 15_000)
            val taskId = ++progressTaskId
            progressWriting = false
            progressJob = scope.launch(io) {
                var batch = emptyMap<String, PendingProgress>()
                try {
                    if (wait > 0) delay(wait)
                    batch = synchronized(lock) {
                        if (generation != g || progressTaskId != taskId || !cacheLocked().syncEnabled) return@launch
                        progressWriting = true
                        cacheLocked().pending
                    }
                    // A stale rejected item must not prevent the current series from being sent.
                    for (pending in batch.values.sortedByDescending { it.entry.updatedAt }) {
                        val id = pending.entry.card.id
                        val current = synchronized(lock) {
                            if (generation != g || progressTaskId != taskId) return@launch
                            cacheLocked().pending[id] === pending
                        }
                        if (!current) continue
                        runInterruptible(io) { gateway.upload(credentials, cloudProgress(pending), pending.entry.card.episodeCount) }
                        synchronized(lock) {
                            if (generation != g || progressTaskId != taskId) return@launch
                            lastUploaded[id] = pending
                            lastProgressUploadAt = now()
                            // Persisted revisions can repeat after a restart. Only remove the exact
                            // immutable snapshot submitted by this job, never its replacement.
                            if (cacheLocked().pending[id] === pending && !cacheChange(g) { it.copy(pending = it.pending - id) }) {
                                return@launch
                            }
                            state { it.copy(progressUploadError = null) }
                        }
                    }
                } catch (cancelled: CancellationException) { throw cancelled }
                catch (error: Exception) {
                    synchronized(lock) {
                        if (generation != g || progressTaskId != taskId) return@launch
                        if (requiresLogin(error)) invalidate(g)
                        else {
                            lastProgressUploadAt = now()
                            state { it.copy(progressUploadError = progressFailure(error)) }
                        }
                    }
                } finally {
                    synchronized(lock) {
                        if (generation == g && progressTaskId == taskId) {
                            progressJob = null; progressWriting = false
                            // Playback may have advanced while even a failed request was in flight.
                            // Schedule only newer observations, never a retry loop for the same batch.
                            if (cacheLocked().pending.any { (id, value) -> batch[id] !== value }) scheduleProgress(false)
                        }
                    }
                }
            }
        }
    }

    private enum class SessionClear { SAVED, ERASED, FAILED }

    /** A failed token-free rewrite must never silently leave a restorable signed-in snapshot. */
    private fun clearSessionLocked(next: AccountDisk): SessionClear {
        if (!mutableState.value.localReadFailed && saveLocked(next)) return SessionClear.SAVED
        return try {
            persistence.erase()
            // The fallback erased account caches as well; never claim they survived this failure.
            disk = AccountDisk(smsRetryAt = next.smsRetryAt)
            SessionClear.ERASED
        } catch (_: Exception) {
            // Keep all runtime account use stopped, and retain an explicit recovery flag for the UI.
            disk = next
            SessionClear.FAILED
        }
    }

    fun logout() = synchronized(lock) {
        generation++
        ownerGeneration++
        resetRequestsLocked()
        val uid = disk.profile?.id
        val accounts = if (uid == null) disk.accounts else disk.accounts + (uid to cacheLocked().copy(pending = emptyMap()))
        val next = disk.copy(credentials = null, profile = null, accounts = accounts, websiteCredentials = null, websiteProfile = null)
        val cleared = clearSessionLocked(next)
        lastUploaded.clear(); lastObserved.clear(); lastProgressUploadAt = 0
        mutableState.value = AccountState(phoneRemainingSeconds = ((disk.smsRetryAt - now() + 999) / 1000).coerceAtLeast(0).toInt(),
            localClearFailed = cleared == SessionClear.FAILED,
            message = when (cleared) {
                SessionClear.SAVED -> "已退出账号，本机游客记录和账号片单保留"
                SessionClear.ERASED -> "已退出账号，已清除加密登录文件及账号缓存。本机游客记录保留"
                SessionClear.FAILED -> "已停止账号会话，但本机清除保存失败：原登录文件仍可能存在。请检查存储权限或空间后再次清除，重新启动可能恢复旧登录态"
            })
    }

    private fun invalidate(g: Long) = synchronized(lock) {
        if (generation != g) return@synchronized
        generation++
        ownerGeneration++
        resetRequestsLocked()
        val uid = disk.profile?.id
        val accounts = if (uid == null) disk.accounts else disk.accounts + (uid to cacheLocked().copy(pending = emptyMap(), syncEnabled = false))
        val next = disk.copy(credentials = null, profile = null, accounts = accounts, websiteCredentials = null, websiteProfile = null)
        val cleared = clearSessionLocked(next)
        lastUploaded.clear(); lastObserved.clear()
        mutableState.value = AccountState(sessionExpired = true, localClearFailed = cleared == SessionClear.FAILED, message = when (cleared) {
            SessionClear.SAVED -> "红果登录态已失效，已停止同步，请重新登录"
            SessionClear.ERASED -> "红果登录态已失效，已清除加密登录文件及账号缓存；本机游客记录保留，请重新登录"
            SessionClear.FAILED -> "红果登录态已失效，已停止同步，但本机清除保存失败。原登录文件仍可能存在，请检查存储权限或空间后再次清除"
        })
    }

    private fun updatePhoneCountdownLocked() {
        mutableState.value = mutableState.value.copy(phoneRemainingSeconds = ((disk.smsRetryAt - now() + 999) / 1000).coerceIn(0, 3600).toInt())
    }
    private fun startCountdown() {
        if (countdownJob?.isActive == true) return
        countdownJob = scope.launch(io) {
            while (isActive) {
                synchronized(lock) { updatePhoneCountdownLocked() }
                if (mutableState.value.phoneRemainingSeconds == 0) break
                delay(1_000)
            }
        }
    }

    private fun requiresLogin(error: Exception) = error is AccountProtocolException && error.requiresLogin

    private fun handleLoginFailure(g: Long, error: Exception, fallback: String,
                                   websiteToClear: AccountCredentials? = null) = synchronized(lock) {
        if (generation != g) return@synchronized
        var clearFailed = mutableState.value.localClearFailed
        if (disk.profile == null && websiteToClear != null && disk.websiteCredentials == websiteToClear && error is AccountProtocolException &&
            error.verificationStage == AccountVerificationStage.WEBSITE && error.requiresLogin) {
            clearFailed = clearSessionLocked(disk.copy(websiteCredentials = null, websiteProfile = null)) == SessionClear.FAILED
        }
        activeLogin?.cancel(); activeLogin = null
        mutableState.value = mutableState.value.copy(busy = false, qrBytes = null, qrExpiresAt = 0, qrRemainingSeconds = 0,
            phoneStep = PhoneStep.IDLE, localClearFailed = clearFailed,
            websiteProfile = disk.websiteProfile.takeIf { disk.profile == null && disk.websiteCredentials != null },
            sessionStatus = if (disk.profile != null) mutableState.value.sessionStatus
                else if (disk.websiteCredentials != null) AccountSessionStatus.WEBSITE_ONLY else AccountSessionStatus.SIGNED_OUT,
            loginDiagnostic = (error as? AccountProtocolException)?.diagnostic,
            message = loginFailureMessage(error, fallback))
    }

    private fun loginFailureMessage(error: Exception, fallback: String): String = when (error) {
        // Only these two types contain locally generated, credential-free messages.
        is AccountProtocolException -> error.verificationStage?.let { "${it.label}：" }.orEmpty() +
            (error.message ?: fallback)
        is PhoneLogin.Failure -> error.message ?: fallback
        else -> fallback
    }

    internal companion object {
        private const val SAVE_FAILURE = "账号资料保存失败，请检查本机空间后重试"
        private fun progressFailure(error: Exception): String {
            val protocol = error as? AccountProtocolException
            return when {
                protocol?.businessRefusal == true && protocol.errorCode != null -> "云端拒绝上报（错误码 ${protocol.errorCode}）"
                protocol?.errorCode != null -> "进度上报失败（HTTP ${protocol.errorCode}）"
                protocol?.emptyResponse == true -> "上报接口返回空响应"
                protocol?.networkFailure == true || (protocol == null && error is IOException) -> "上报时网络连接失败"
                else -> "未收到有效的上报确认"
            }
        }
        const val SHARK_REJECTED = 101144
        /** A business code in the reply is a definite refusal, not an unknown outcome (issue #7). */
        fun reserveFailure(error: Exception, submitted: Boolean, acknowledged: Boolean = false, action: String = "预约"): String {
            val refusal = (error as? AccountProtocolException)?.takeIf { it.businessRefusal }
            val code = refusal?.errorCode
            return when {
                !submitted && code != null -> "读取预约列表被红果拒绝（错误码 $code），本次${action}未提交；可稍后重试或在官方 App 核对"
                !submitted -> "预约列表读取失败，本次${action}未提交，请稍后重试"
                acknowledged -> "${action}请求已被接受，但回读或保存预约列表失败${code?.let { "（错误码 $it）" }.orEmpty()}，${action}结果不确定，请稍后刷新核对；不会自动重试"
                code == SHARK_REJECTED -> "红果风控拒绝了本次$action（错误码 $code），未写入账号；可稍后重试或在官方 App $action"
                code != null -> "红果拒绝了本次$action（错误码 $code），未写入账号"
                refusal != null -> "红果拒绝了本次$action，未修改云端预约"
                else -> "${action}结果不确定，请稍后刷新核对；不会自动重试"
            }
        }
        fun card(series: Series, count: Int = 0) = DramaCard(series.id, series.title, series.cover,
            if (count > 0) count else Regex("[0-9]+").find(series.badge)?.value?.toIntOrNull() ?: 0, series.description)
        fun backfilled(rows: List<LibraryEntry>, previous: List<LibraryEntry>): List<LibraryEntry> {
            val known = previous.filter { it.hasKnownTitle }.associateBy { it.card.id }
            return rows.map { row -> known[row.card.id]?.let { row.backfillCard(it) } ?: row }
        }
        fun historyEntry(progress: CloudProgress) = LibraryEntry(card(progress.series, progress.episodeCount), progress.episodeId,
            progress.episodeIndex.coerceIn(0, Int.MAX_VALUE - 1) + 1, progress.position.coerceAtLeast(0), progress.updatedAt.coerceAtLeast(0),
            completed = progress.duration > 0 && progress.position >= progress.duration)
        fun favoriteEntry(favorite: CloudFavorite) = LibraryEntry(card(favorite.series), updatedAt = favorite.collectedAt.coerceAtLeast(0))
        fun likeEntry(like: CloudLike) = LibraryEntry(card(like.series), updatedAt = like.likedAt.coerceAtLeast(0))
        /** Release texts of upcoming reservations; short, single-line platform text only. */
        fun releaseTexts(upcoming: List<CloudReservation>) = upcoming.mapNotNull { row ->
            row.publishText.replace(Regex("\\s+"), " ").trim().take(RELEASE_TEXT_LIMIT).takeIf { it.isNotEmpty() }?.let { row.series.id to it }
        }.toMap()
        const val RELEASE_TEXT_LIMIT = 40
        fun reservationEntry(reservation: CloudReservation) = LibraryEntry(card(reservation.series), updatedAt = reservation.publishAt.coerceAtLeast(0))
        fun cloudProgress(pending: PendingProgress) = pending.entry.let { entry -> CloudProgress(
            Series(entry.card.id, entry.card.title, entry.card.cover, entry.card.summary, "全 ${entry.card.episodeCount} 集"),
            entry.episodeId, entry.episodeIndex - 1, entry.positionMs, pending.durationMs, entry.updatedAt, entry.card.episodeCount) }
        private fun normalizeHistory(rows: List<LibraryEntry>) = LibraryCodec.normalize(LibrarySnapshot(history = rows)).history
        private fun normalizeFavorites(
            rows: List<LibraryEntry>, cached: List<LibraryEntry>, selected: DramaCard? = null, restoredAt: Long? = null,
        ): List<LibraryEntry> {
            val byId = cached.associateBy { it.card.id }
            val selectedEntry = selected?.let { LibraryEntry(it) }
            val favorites = rows.map { row ->
                val previous = byId[row.card.id]
                val fromCache = previous?.let { row.backfillCard(it) } ?: row
                val isSelected = selectedEntry?.card?.id == row.card.id
                val entry = if (isSelected) fromCache.backfillCard(selectedEntry) else fromCache
                // A local re-add can still have an old server timestamp, outside the 200 most recent entries.
                val stamp = maxOf(entry.updatedAt, previous?.updatedAt ?: 0L, if (isSelected) restoredAt ?: 0L else 0L)
                if (stamp > entry.updatedAt) entry.copy(updatedAt = stamp) else entry
            }
            return LibraryCodec.normalize(LibrarySnapshot(favorites = favorites)).favorites
        }
        private fun sameObservation(previous: PendingProgress, entry: LibraryEntry, duration: Long) = previous.entry.episodeId == entry.episodeId &&
            previous.entry.episodeIndex == entry.episodeIndex && previous.entry.positionMs == entry.positionMs &&
            previous.entry.completed == entry.completed && previous.durationMs == duration
    }
}
