package com.hongguo.android

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

data class UpdateUiState(
    val visible: Boolean = false,
    val checking: Boolean = false,
    val update: AppUpdate? = null,
    val downloadProgress: Float? = null,
    val downloading: Boolean = false,
    val backgroundDownloading: Boolean = false,
    val downloadedFile: File? = null,
    val pendingAutoInstall: Boolean = false,
    val notice: String? = null,
    val error: String? = null,
    val status: String = "",
    val installPermissionRequired: Boolean = false,
    val source: UpdateSource = UpdateSource.AUTO,
    val activeSource: UpdateSource? = null,
    val automaticChecksEnabled: Boolean = true,
    val betaUpdatesEnabled: Boolean = false,
    val updateIsBeta: Boolean = false,
)

class UpdateViewModel internal constructor(
    application: Application,
    private val preferences: SharedPreferences,
    private val checkManifest: suspend (UpdateSource, (UpdateSource) -> Unit) -> AppUpdate,
    private val installedVersionCode: Long = BuildConfig.VERSION_CODE.toLong(),
    private val deviceSdk: Int = Build.VERSION.SDK_INT,
    private val downloadApk: (suspend (AppUpdate, UpdateSource, (UpdateSource) -> Unit, (Long, Long) -> Unit) -> File)? = null,
    private val canInstallPackages: (() -> Boolean)? = null,
    private val createInstallerIntent: ((File) -> Intent)? = null,
    private val createPermissionIntent: (() -> Intent)? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val checkBetaManifest: suspend (UpdateSource, (UpdateSource) -> Unit) -> AppUpdate? = { _, _ -> null },
    private val autoCheckDelayMs: Long = 0L,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(
        application,
        application.getSharedPreferences("app_updates", 0),
        { source, onSource ->
            UpdateRepository().check(BuildConfig.UPDATE_MANIFEST_URL, BuildConfig.UPDATE_REPOSITORY, source, onSource)
        },
        checkBetaManifest = { source, onSource ->
            UpdateRepository().checkBeta(BuildConfig.UPDATE_REPOSITORY, source, onSource)
        },
        autoCheckDelayMs = STARTUP_AUTO_CHECK_DELAY_MS,
    )

    private val installer = UpdateInstaller(application)
    private val mutableState = MutableStateFlow(UpdateUiState(
        source = runCatching {
            UpdateSource.valueOf(preferences.getString("source", UpdateSource.AUTO.name).orEmpty())
        }.getOrDefault(UpdateSource.AUTO),
        automaticChecksEnabled = preferences.getBoolean("automatic_checks", true),
        betaUpdatesEnabled = preferences.getBoolean("beta_updates", false),
    ))
    val state = mutableState.asStateFlow()
    private var checkingJob: Job? = null
    private var delayedAutoCheckJob: Job? = null
    private var downloadJob: Job? = null
    private var installJob: Job? = null
    private var checkVersion = 0
    private var downloadVersion = 0
    private var awaitingPermission = false
    private var checkWasRequestedManually = false

    init {
        // The Activity retains this model across configuration changes. Foreground callbacks
        // only resume installation, so each cold-start model checks once without a daily veto.
        if (state.value.automaticChecksEnabled) {
            if (autoCheckDelayMs > 0L) {
                delayedAutoCheckJob = viewModelScope.launch {
                    delay(autoCheckDelayMs)
                    if (state.value.automaticChecksEnabled && !state.value.checking &&
                        state.value.update == null && !checkWasRequestedManually) {
                        check(false)
                    }
                }
            } else {
                check(false)
            }
        }
    }

    private fun hasInstallPermission(): Boolean = canInstallPackages?.invoke() ?: installer.hasInstallPermission()

    private fun installerIntent(file: File): Intent = createInstallerIntent?.invoke(file) ?: installer.installerIntent(file)

    private fun permissionIntent(): Intent = createPermissionIntent?.invoke() ?: installer.permissionIntent()

    fun setAutomaticChecksEnabled(enabled: Boolean) {
        preferences.edit().putBoolean("automatic_checks", enabled).apply()
        if (!enabled) delayedAutoCheckJob?.cancel()
        if (!enabled && !state.value.visible && state.value.checking) {
            ++checkVersion
            checkingJob?.cancel()
            mutableState.update { it.copy(checking = false) }
        }
        mutableState.update { it.copy(automaticChecksEnabled = enabled) }
    }

    fun setBetaUpdatesEnabled(enabled: Boolean) {
        val current = state.value
        if (current.betaUpdatesEnabled == enabled) return
        preferences.edit().putBoolean("beta_updates", enabled).apply()
        mutableState.update { it.copy(betaUpdatesEnabled = enabled) }
        if (current.checking) {
            ++checkVersion
            checkingJob?.cancel()
            mutableState.update { it.copy(checking = false) }
            check(checkWasRequestedManually)
        } else if (!enabled && current.updateIsBeta) {
            if (current.downloading) cancelDownload()
            installJob?.cancel()
            awaitingPermission = false
            mutableState.update {
                it.copy(visible = false, update = null, updateIsBeta = false, downloadedFile = null,
                    downloadProgress = null, pendingAutoInstall = false, installPermissionRequired = false,
                    notice = null, error = null, status = "", activeSource = null)
            }
        }
    }

    fun showUpdateDialog() {
        mutableState.update { it.copy(visible = true, backgroundDownloading = false) }
    }

    fun consumeNotice() {
        if (state.value.notice != null) mutableState.update { it.copy(notice = null) }
    }

    fun checkForUpdates() {
        val current = state.value
        if (current.downloading || installJob?.isActive == true) {
            mutableState.update { it.copy(visible = true, backgroundDownloading = false) }
            return
        }
        val cached = current.downloadedFile
        if (current.update != null && cached != null && cached.isFile) {
            val allowed = hasInstallPermission()
            mutableState.update {
                it.copy(
                    visible = true,
                    backgroundDownloading = false,
                    installPermissionRequired = !allowed,
                    error = null,
                    status = if (allowed) "更新包已校验，点击安装" else "请允许安装更新，返回后继续安装",
                )
            }
            return
        }
        check(true)
    }

    fun selectSource(source: UpdateSource) {
        if (state.value.downloading || installJob?.isActive == true || source == state.value.source) return
        val recheck = state.value.checking || state.value.update == null
        ++checkVersion
        delayedAutoCheckJob?.cancel()
        checkingJob?.cancel()
        preferences.edit().putString("source", source.name).apply()
        mutableState.update { it.copy(source = source, activeSource = null, checking = false, error = null,
            status = "已选择${source.label}") }
        if (recheck) check(true)
    }

    private fun check(manual: Boolean) {
        delayedAutoCheckJob?.cancel()
        if (state.value.checking) {
            // A manual tap makes the already-running startup request visible. Do not cancel
            // and race another identical request, or lose the manual result behind a silent one.
            if (manual) {
                checkWasRequestedManually = true
                mutableState.update { it.copy(visible = true) }
            }
            return
        }
        checkingJob?.cancel()
        val version = ++checkVersion
        val source = state.value.source
        val includeBeta = state.value.betaUpdatesEnabled
        checkWasRequestedManually = manual
        mutableState.update { it.copy(visible = manual, checking = true, update = null, updateIsBeta = false,
            downloadedFile = null, pendingAutoInstall = false, backgroundDownloading = false,
            error = null, status = "正在检查更新…", installPermissionRequired = false, activeSource = null) }
        checkingJob = viewModelScope.launch {
            try {
                var betaSource: UpdateSource? = null
                val betaRequest = if (includeBeta) async {
                    updateCheckResult { checkBetaManifest(source) { betaSource = it } }
                } else null
                val stableResult = updateCheckResult {
                    checkManifest(source) { active ->
                        if (version == checkVersion) mutableState.update { it.copy(activeSource = active,
                            status = "正在通过${active.label}检查更新…") }
                    }
                }
                val betaResult = betaRequest?.await()
                if (version != checkVersion) return@launch
                val stable = stableResult.getOrNull()
                val beta = betaResult?.getOrNull()?.takeIf { candidate ->
                    candidate.isNewerThan(installedVersionCode) && candidate.minSdk <= deviceSdk &&
                        (stable == null || stable.minSdk > deviceSdk || candidate.versionCode > stable.versionCode)
                }
                val useBeta = beta != null
                val update = beta ?: stableResult.getOrThrow()
                val newer = update.isNewerThan(installedVersionCode)
                val supported = update.minSdk <= deviceSdk
                mutableState.update { it.copy(visible = checkWasRequestedManually || (newer && supported), checking = false,
                    update = update.takeIf { newer && supported }, updateIsBeta = useBeta,
                    activeSource = if (useBeta) betaSource else it.activeSource,
                    status = when {
                        !newer && betaResult?.isFailure == true -> "当前已是最新正式版本，暂时无法检查 Beta 更新"
                        !newer -> "当前已是最新版本（${BuildConfig.VERSION_NAME}）"
                        !supported -> "新版本暂不支持当前系统"
                        useBeta -> "发现 Beta 版本 ${update.versionName}"
                        else -> "发现新版本 ${update.versionName}"
                    }, error = if (newer && !supported) "新版本需要更新的 Android 系统。" else null) }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (version == checkVersion) mutableState.update { it.copy(visible = checkWasRequestedManually, checking = false,
                    status = "暂时无法检查更新", error = updateFailure(error)) }
            }
        }
    }

    fun minimizeToBackground() {
        val current = state.value
        if (!current.downloading) return
        val alreadyHidden = current.backgroundDownloading && !current.visible
        mutableState.update {
            it.copy(
                visible = false,
                backgroundDownloading = true,
                notice = if (alreadyHidden) it.notice else "已转为后台静默下载，完成后自动安装",
            )
        }
    }

    fun dismiss() {
        if (state.value.downloading) {
            minimizeToBackground()
            return
        }
        if (installJob?.isActive == true) return
        ++checkVersion
        delayedAutoCheckJob?.cancel()
        checkingJob?.cancel()
        awaitingPermission = false
        mutableState.update { it.copy(visible = false, checking = false, pendingAutoInstall = false) }
    }

    fun downloadUpdate() = startDownload(background = false)

    fun downloadUpdateInBackground() = startDownload(background = true)

    private fun startDownload(background: Boolean) {
        val update = state.value.update ?: return
        if (!update.isNewerThan(installedVersionCode)) return
        if (state.value.downloading) {
            if (background) minimizeToBackground()
            else mutableState.update { it.copy(visible = true, backgroundDownloading = false) }
            return
        }
        val version = ++downloadVersion
        val source = state.value.source
        downloadJob?.cancel()
        mutableState.update {
            it.copy(
                visible = !background,
                downloading = true,
                backgroundDownloading = background,
                downloadProgress = 0f,
                downloadedFile = null,
                pendingAutoInstall = false,
                error = null,
                notice = if (background) "已开始后台静默下载，完成后自动安装" else null,
                status = if (background) "正在后台下载更新…" else "正在下载更新…",
                installPermissionRequired = false,
            )
        }
        downloadJob = viewModelScope.launch {
            try {
                val onSource: (UpdateSource) -> Unit = { active ->
                    if (version == downloadVersion) mutableState.update {
                        it.copy(
                            activeSource = active,
                            status = "正在通过${active.label}下载更新…",
                        )
                    }
                }
                val onProgress: (Long, Long) -> Unit = { done, total ->
                    if (version == downloadVersion) mutableState.update {
                        it.copy(
                            downloadProgress = if (total > 0) (done.toFloat() / total).coerceIn(0f, 1f) else null,
                        )
                    }
                }
                val file = downloadApk?.invoke(update, source, onSource, onProgress)
                    ?: installer.download(update, source, onSource = onSource, onProgress = onProgress)
                if (version != downloadVersion) return@launch
                val allowed = hasInstallPermission()
                mutableState.update {
                    it.copy(
                        downloading = false,
                        backgroundDownloading = false,
                        downloadProgress = 1f,
                        downloadedFile = file,
                        pendingAutoInstall = true,
                        status = if (allowed) "更新包已校验，正在启动安装…" else "更新包已校验，请先允许安装未知应用",
                        installPermissionRequired = !allowed,
                        error = null,
                    )
                }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                if (version == downloadVersion) {
                    val wasBackground = state.value.backgroundDownloading || !state.value.visible
                    mutableState.update {
                        it.copy(
                            downloading = false,
                            backgroundDownloading = false,
                            downloadProgress = null,
                            pendingAutoInstall = false,
                            status = "更新包下载失败",
                            error = updateFailure(error),
                            notice = if (wasBackground) "后台更新下载失败，点此查看重试" else null,
                        )
                    }
                }
            }
        }
    }

    fun cancelDownload() {
        ++downloadVersion
        downloadJob?.cancel()
        mutableState.update {
            it.copy(
                downloading = false,
                backgroundDownloading = false,
                downloadProgress = null,
                pendingAutoInstall = false,
                notice = null,
                status = "已取消下载，可稍后重试",
                error = null,
            )
        }
    }

    /** Clears any cached downloaded APK reference after storage cleanup deletes cache/updates. */
    fun clearDownloadedFile() {
        if (state.value.downloading || installJob?.isActive == true) return
        mutableState.update {
            it.copy(
                downloadedFile = null,
                downloadProgress = null,
                pendingAutoInstall = false,
                installPermissionRequired = false,
            )
        }
    }

    /** Triggered by resumed UI right after a verified download finishes (or when returning from background). */
    fun deliverPendingAutoInstall(activity: Activity) {
        val current = state.value
        if (!current.pendingAutoInstall) return
        val file = current.downloadedFile
        if (file == null) {
            mutableState.update { it.copy(pendingAutoInstall = false) }
            return
        }
        mutableState.update { it.copy(pendingAutoInstall = false) }
        if (!hasInstallPermission()) {
            mutableState.update {
                it.copy(
                    visible = true,
                    installPermissionRequired = true,
                    error = null,
                    status = "更新包已校验，请先允许安装未知应用",
                )
            }
            return
        }
        openInstaller(activity)
    }

    fun openInstaller(activity: Activity) {
        val file = state.value.downloadedFile ?: return
        if (installJob?.isActive == true) return
        if (!hasInstallPermission()) {
            awaitingPermission = true
            mutableState.update {
                it.copy(
                    visible = true,
                    installPermissionRequired = true,
                    pendingAutoInstall = false,
                    error = null,
                    status = "请允许安装更新，返回后继续安装",
                )
            }
            try { activity.startActivity(permissionIntent()) }
            catch (_: Exception) {
                awaitingPermission = false
                mutableState.update { it.copy(visible = true, error = "无法打开安装权限设置，请在系统设置中允许此应用安装更新。") }
            }
            return
        }
        awaitingPermission = false
        mutableState.update {
            it.copy(
                installPermissionRequired = false,
                pendingAutoInstall = false,
                error = null,
                status = "正在打开系统安装器…",
            )
        }
        installJob = viewModelScope.launch {
            try {
                val intent = withContext(ioDispatcher) { installerIntent(file) }
                if (activity.isFinishing || activity.isDestroyed) {
                    mutableState.update { it.copy(pendingAutoInstall = true) }
                    return@launch
                }
                activity.startActivity(intent)
                mutableState.update { it.copy(status = "请在系统安装器中确认更新") }
            } catch (error: CancellationException) { throw error }
            catch (error: Exception) {
                mutableState.update { it.copy(visible = true, status = "暂时无法安装更新", error = updateFailure(error)) }
            }
        }
    }

    fun onResume(activity: Activity) {
        if (awaitingPermission) {
            awaitingPermission = false
            if (hasInstallPermission()) openInstaller(activity)
            else mutableState.update {
                it.copy(visible = true, status = "尚未允许安装更新，可再次打开设置", installPermissionRequired = true)
            }
            return
        }
        if (state.value.pendingAutoInstall) {
            deliverPendingAutoInstall(activity)
        }
    }

    override fun onCleared() {
        delayedAutoCheckJob?.cancel()
        checkingJob?.cancel()
        downloadJob?.cancel()
        installJob?.cancel()
        super.onCleared()
    }

    companion object {
        internal const val STARTUP_AUTO_CHECK_DELAY_MS = 4_000L
    }
}

private suspend fun <T> updateCheckResult(check: suspend () -> T): Result<T> = try {
    Result.success(check())
} catch (error: CancellationException) {
    throw error
} catch (error: Exception) {
    Result.failure(error)
}

private fun updateFailure(error: Throwable): String {
    val causes = generateSequence(error) { it.cause }.take(6).toList()
    return when {
        causes.any { it.message == "UPDATE_CHECK_TIMEOUT" } -> "当前线路连接超时，可切换加速线路后重试。"
        causes.any { it.message.orEmpty().startsWith("UPDATE_MANIFEST_") || it.message.orEmpty().startsWith("UPDATE_APK_") } ->
            "更新信息校验失败，请切换线路或稍后重试。"
        causes.any { it.message.orEmpty().startsWith("UPDATE_CHECK_") } -> "更新线路暂不可用，请切换其他线路或稍后重试。"
        causes.any { it is SocketTimeoutException } -> "连接超时，请检查网络后重试。"
        causes.any { it is UnknownHostException || it is SSLException } -> "无法连接更新服务，请检查网络或稍后重试。"
        else -> {
            val message = error.message.orEmpty()
            if (message.isNotBlank() && message.length <= 120 && !message.contains(Regex("https?://|[?&](token|sig|key)=", RegexOption.IGNORE_CASE))) message
            else "操作未完成，请稍后重试。"
        }
    }
}
