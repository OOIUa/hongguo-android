package com.hongguo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.android.*

private val libraryMuted = Color(0xffc6bbbf)

@Composable
internal fun TvLibrary(
    state: HongguoUiState,
    model: HongguoViewModel,
    account: AccountViewModel,
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onSwitchToPhone: () -> Unit,
    entryFocus: FocusRequester,
) {
    // The shell can send focus from the rail to the first enabled action in each page or login state.
    Box(Modifier.fillMaxSize().focusRequester(entryFocus).focusGroup()) {
        when (state.tab) {
            AppTab.MINE -> MyPage(model, account, updateState, updateModel, onSwitchToPhone)
            AppTab.ACCOUNT -> TvAccountPage(model, account, state.accountPageVisit)
            AppTab.RESERVATIONS -> ReservationPage(model, account)
            AppTab.SETTINGS -> TvPlaybackSettings(state, model, account, updateState, updateModel, onSwitchToPhone)
            else -> ShelfPage(state, model, account)
        }
    }
}

@Composable
private fun Heading(title: String) {
    Text(title, color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold)
}

private fun accountLabel(state: AccountState) = when {
    state.localReadFailed -> "暂时无法读取本机账号"
    state.waitingForNetwork -> "账号已保存，联网后自动验证"
    state.localClearFailed -> "本机登录信息尚未清除"
    state.sessionExpired -> "账号登录已失效"
    else -> when (state.sessionStatus) {
        AccountSessionStatus.LOGGED_IN -> state.profile?.nickname.orEmpty().ifBlank { "红果用户" }
        AccountSessionStatus.RESTORING -> "正在恢复已保存的账号"
        AccountSessionStatus.WEBSITE_ONLY -> "官网已登录，云账号待连接"
        AccountSessionStatus.NEEDS_VERIFICATION -> "已保存的账号等待验证"
        AccountSessionStatus.SIGNED_OUT -> "尚未登录红果账号"
    }
}

internal fun AccountState.tvAccountAction() = when {
    localReadFailed -> "恢复本机账号"
    localClearFailed -> "管理登录信息"
    sessionExpired -> "重新登录"
    else -> when (sessionStatus) {
        AccountSessionStatus.LOGGED_IN -> "账号管理"
        AccountSessionStatus.RESTORING -> "查看账号状态"
        AccountSessionStatus.NEEDS_VERIFICATION -> "验证账号"
        AccountSessionStatus.WEBSITE_ONLY -> "连接云账号"
        AccountSessionStatus.SIGNED_OUT -> "登录红果账号"
    }
}

@Composable
private fun MyPage(
    model: HongguoViewModel,
    account: AccountViewModel,
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onSwitchToPhone: () -> Unit,
) {
    val user by account.state.collectAsStateWithLifecycle()
    val signed = user.sessionStatus == AccountSessionStatus.LOGGED_IN
    val update = updateState.update
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(23.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Heading("我的")
        Text(accountLabel(user), color = Color.White, fontSize = 20.sp)
        if (user.localReadFailed) Text("登录资料仍保存在本机，可重新读取。", color = libraryMuted)
        else if (user.sessionStatus == AccountSessionStatus.SIGNED_OUT && !user.sessionExpired && !user.localClearFailed) {
            Text("预约可保存在本机，登录后还能查看账号片单。", color = libraryMuted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TvButton(user.tvAccountAction(), {
                if (signed) model.openAccountSection(AccountSection.FAVORITES) else model.selectTab(AppTab.ACCOUNT)
            }, Modifier.testTag("tv_my_login"), selected = true)
            TvButton("播放设置", { model.selectTab(AppTab.SETTINGS) }, Modifier.testTag("tv_my_settings"))
            if (signed) TvButton("账号预约", { model.openAccountSection(AccountSection.RESERVATIONS) }, Modifier.testTag("tv_account_reservations"))
        }
        Text("我的记录", color = Color.White, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            TvButton("我的收藏", { model.selectTab(AppTab.LOCAL_FAVORITES) })
            TvButton("观看历史", model::openPlayHistory)
            TvButton("观看统计", model::openWatchStats, Modifier.testTag("tv_my_watch_stats"))
            TvButton("我的预约", model::openReservations, Modifier.testTag("tv_my_reservations"))
        }
        Text("应用与更新", color = Color.White, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            val pct = updateState.downloadProgress?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
            val updateLabel = when {
                updateState.downloading -> if (pct != null) "后台下载中 $pct%" else "后台下载中…"
                updateState.downloadedFile != null && update != null -> "已下载 v${update.versionName} · 立即安装"
                update != null -> "发现新版 v${update.versionName}"
                else -> "检查更新"
            }
            TvButton(
                label = updateLabel,
                onClick = updateModel::checkForUpdates,
                modifier = Modifier.testTag("tv_my_update"),
                selected = update != null || updateState.downloading,
            )
            TvButton("切换为手机界面", onSwitchToPhone, Modifier.testTag("tv_switch_phone"))
        }
        Text("当前版本 v${BuildConfig.VERSION_NAME}", color = libraryMuted, fontSize = 13.sp)
    }
}

@Composable
private fun ReservationPage(model: HongguoViewModel, account: AccountViewModel) {
    Column(Modifier.fillMaxSize().testTag("tv_reservations_screen")) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Heading("我的预约") }
            TvButton("返回", model::closeMyLibrary, Modifier.testTag("tv_reservations_back"))
        }
        UpcomingScheduleList(account, model::openDrama, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
private fun TvAccountPage(model: HongguoViewModel, account: AccountViewModel, accountPageVisit: Long) {
    val user by account.state.collectAsStateWithLifecycle()
    var other by rememberSaveable(user.sessionStatus) { mutableStateOf(false) }
    val owner = account.ownerKey
    val session = account.sessionKey
    var syncDialog by remember(owner, session) { mutableStateOf(false) }
    if (other || user.localClearFailed || user.localReadFailed || user.sessionStatus != AccountSessionStatus.SIGNED_OUT) {
        AccountScreen(account, onBack = {
            if (other && user.sessionStatus == AccountSessionStatus.SIGNED_OUT) other = false
            else { other = false; model.closeAccount() }
        }, onOpenLibrary = model::openLibrary, onOpenHistory = model::openPlayHistory,
            onAccountSettings = { syncDialog = true },
            accountPageVisit = accountPageVisit)
        if (syncDialog && owner != null && user.sessionStatus == AccountSessionStatus.LOGGED_IN) {
            TvAccountSyncDialog(user.syncEnabled, user.pendingProgressCount, onToggle = { enabled ->
                if (session == account.sessionKey && owner == account.ownerKey) account.setSyncEnabled(enabled)
                syncDialog = false
            }, onDismiss = { syncDialog = false })
        }
        return
    }
    DisposableEffect(account) { onDispose { account.cancelLogin() } }
    TvQrLogin(user, onRequest = account::startQrLogin, onOther = { other = true }, onBack = model::closeAccount)
}

internal fun AccountState.canAutoStartTvQr(): Boolean =
    sessionStatus == AccountSessionStatus.SIGNED_OUT && !localReadFailed && !localClearFailed && !sessionExpired &&
        !busy && qrBytes == null && message.isNullOrBlank() && loginDiagnostic == null

@Composable
internal fun TvQrLogin(user: AccountState, onRequest: () -> Unit, onOther: () -> Unit, onBack: () -> Unit) {
    // A dismissed transient message must never start a new scan over a saved session or an expiry notice.
    LaunchedEffect(Unit) { if (user.canAutoStartTvQr()) onRequest() }
    if (user.sessionExpired) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(23.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp)) {
            Heading("账号登录已失效")
            Text(user.message ?: "已停止账号同步，请重新登录。", color = libraryMuted, fontSize = 15.sp)
            TvButton("重新扫码登录", onRequest, Modifier.testTag("tv_login_retry_qr"), enabled = !user.busy)
            TvButton("其他登录方式", onOther, Modifier.testTag("tv_login_other"))
            TvButton("返回", onBack)
        }
        return
    }
    val image = remember(user.qrBytes) { decodeAccountQr(user.qrBytes) }
    Column(Modifier.fillMaxSize().padding(23.dp), verticalArrangement = Arrangement.spacedBy(15.dp)) {
        Heading("扫码登录")
        Row(horizontalArrangement = Arrangement.spacedBy(22.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(175.dp).background(Color(0xff252227)), contentAlignment = Alignment.Center) {
                if (image != null) Image(image, "红果账号登录二维码", Modifier.fillMaxSize().alpha(if (user.qrRemainingSeconds > 0) 1f else .35f))
                else if (user.busy) CircularProgressIndicator()
                else Text("二维码暂不可用", color = libraryMuted, fontSize = 14.sp)
            }
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("用手机上的红果 App 扫码并确认", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                Text(when {
                    image != null && user.qrRemainingSeconds > 0 -> "二维码将在 ${user.qrRemainingSeconds} 秒后过期"
                    image != null -> "二维码已过期，请刷新"
                    user.busy -> "正在获取二维码…"
                    else -> user.message ?: "请重新获取，或使用其他登录方式。"
                }, color = libraryMuted, fontSize = 14.sp)
                TvButton(if (image != null) "刷新二维码" else "获取二维码", onRequest, enabled = !user.busy || image != null)
                TvButton("其他登录方式", onOther, Modifier.testTag("tv_login_other"))
                TvButton("返回", onBack)
            }
        }
    }
}

@Composable
internal fun TvAccountSyncDialog(enabled: Boolean, pending: Int, onToggle: (Boolean) -> Unit, onDismiss: () -> Unit) {
    val back = remember { FocusRequester() }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("同步此后的观看进度") },
        text = {
            Text(when {
                !enabled -> "当前已关闭。开启后仅上报此后实际播放的进度，不会上传本机旧记录。"
                pending > 0 -> "当前已开启，还有 $pending 条进度待上报。关闭后将移除未发送的进度。"
                else -> "当前已开启。关闭后将停止上报，已保存的观看记录会保留。"
            })
        },
        confirmButton = {
            TvButton(if (enabled) "关闭同步" else "开启同步", { onToggle(!enabled) }, Modifier.testTag("tv_account_toggle_sync"))
        },
        dismissButton = {
            TvButton("返回", onDismiss, Modifier.focusRequester(back).testTag("tv_account_sync_back"))
            LaunchedEffect(back) { back.requestFocus() }
        },
    )
}

@Composable
private fun TvPlaybackSettings(
    state: HongguoUiState,
    model: HongguoViewModel,
    account: AccountViewModel,
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onSwitchToPhone: () -> Unit,
) {
    val user by account.state.collectAsStateWithLifecycle()
    var showSpeed by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(23.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Heading("播放设置")
        TvButton("自动连播下一集　${if (state.autoPlayNext) "开" else "关"}", { model.setAutoPlayNext(!state.autoPlayNext) })
        TvButton("下一集预加载　${if (state.preloadNext) "开" else "关"}", { model.setPreloadNext(!state.preloadNext) })
        TvButton("默认清晰度　${qualityLabel(state.playbackQuality)}", {
            val index = tvQualities.indexOf(state.playbackQuality).coerceAtLeast(0)
            model.setDefaultPlaybackQuality(tvQualities[(index + 1) % tvQualities.size])
        })
        TvButton("播放倍速　${speedLabel(state.playbackSpeed)}", { showSpeed = true })
        val signed = user.sessionStatus == AccountSessionStatus.LOGGED_IN
        val sync = when {
            user.localReadFailed -> "待读取"
            user.localClearFailed -> "需清理"
            user.sessionStatus == AccountSessionStatus.RESTORING -> "恢复中"
            user.sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION -> "待验证"
            user.sessionStatus == AccountSessionStatus.WEBSITE_ONLY -> "待连接"
            !signed -> "需登录"
            user.syncEnabled -> "开"
            else -> "关"
        }
        TvButton("同步此后的观看进度　$sync", { account.setSyncEnabled(!user.syncEnabled) },
            Modifier.testTag("tv_settings_sync"), enabled = signed)
        TvButton("启动时检查更新　${if (updateState.automaticChecksEnabled) "开" else "关"}", { updateModel.setAutomaticChecksEnabled(!updateState.automaticChecksEnabled) })
        TvButton("切换为手机界面", onSwitchToPhone)
        TvButton("返回", model::closeSettings)
    }
    if (showSpeed) TvSpeedDialog(state.playbackSpeed, model::setPlaybackSpeed) { showSpeed = false }
}

@Composable
private fun ShelfPage(state: HongguoUiState, model: HongguoViewModel, account: AccountViewModel) {
    val personal = state.tab == AppTab.LOCAL_FAVORITES || state.tab == AppTab.PLAY_HISTORY
    val history = state.tab == AppTab.HISTORY || state.tab == AppTab.PLAY_HISTORY
    var managing by rememberSaveable(state.tab, state.historyOwnerId) { mutableStateOf(false) }
    var clear by rememberSaveable(state.tab, state.historyOwnerId) { mutableStateOf(false) }
    val entries = if (history) state.history else state.chaseFavorites.map { it.entry }
    val canClear = history || state.historyOwnerId == null
    LaunchedEffect(entries.isEmpty()) { if (entries.isEmpty()) managing = false }
    BackHandler(managing && !clear) { managing = false }
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) { Heading(if (history) "观看历史" else "我的收藏") }
            if (personal) TvButton("返回", model::closeMyLibrary)
            if (!personal) {
                TvButton("收藏", { model.selectTab(AppTab.FAVORITES) }, selected = !history)
                TvButton("观看历史", { model.selectTab(AppTab.HISTORY) }, selected = history)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (entries.isNotEmpty() && state.libraryError == null) {
                TvButton(if (managing) "完成" else "管理", { managing = !managing })
                if (managing && canClear) TvButton("清空", { clear = true })
            }
        }
        val error = state.libraryError ?: if (history) state.historyError else state.chaseFavoritesError
        if (error != null) { Text(error, color = libraryMuted); TvButton("重试", model::reloadLibrary) }
        if (error == null && entries.isEmpty()) {
            Text(if (history) "开始播放后，这里会记住集数和进度。" else "收藏的剧集会出现在这里。", color = libraryMuted)
        }
        LazyVerticalGrid(columns = GridCells.Adaptive(122.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(4.dp)) {
            items(entries, key = { it.card.id }) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Cover(entry.card.cover, entry.card.title, Modifier.fillMaxWidth().height(105.dp),
                        contentScale = ContentScale.Fit)
                    TvButton(if (managing) "移除 · ${entry.card.title}" else entry.card.title, {
                        if (!managing) model.openLibrary(entry)
                        else if (history) model.removeHistory(entry.card.id) else model.removeFavorite(entry.card)
                    }, Modifier.fillMaxWidth())
                    val progress = entry.completedCaption ?: if (entry.episodeIndex > 0)
                        "第 ${entry.episodeIndex} 集 · ${libraryPositionLabel(entry.positionMs)}" else "全 ${entry.card.episodeCount} 集"
                    Text(progress, color = libraryMuted, fontSize = 13.sp)
                }
            }
        }
    }
    if (clear) {
        val cancel = remember { FocusRequester() }
        val kind = if (history) "观看历史" else "收藏"
        AlertDialog(onDismissRequest = { clear = false }, title = { Text("清空$kind？") },
            text = { Text("将移除当前列表中的 ${entries.size} 条记录。") },
            confirmButton = { TvButton("确认清空", {
                clear = false; managing = false
                if (history) model.clearHistory() else model.clearFavorites()
            }) },
            dismissButton = {
                TvButton("取消", { clear = false }, Modifier.focusRequester(cancel))
                LaunchedEffect(Unit) { cancel.requestFocus() }
            })
    }
}
