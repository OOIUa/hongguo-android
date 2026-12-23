// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import com.hongguo.android.*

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
            AppTab.MINE -> MyPage(state, model, account, updateState, updateModel, onSwitchToPhone)
            AppTab.ACCOUNT -> TvAccountPage(model, account, state.accountPageVisit)
            AppTab.RESERVATIONS -> ReservationPage(model, account)
            AppTab.SETTINGS -> TvPlaybackSettings(state, model, account, updateState, updateModel, onSwitchToPhone)
            else -> ShelfPage(state, model)
        }
    }
}

@Composable
private fun Heading(title: String) {
    Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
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
        AccountSessionStatus.SIGNED_OUT -> "扫码登录红果账号"
    }
}

/* ==================== Two-Column TV My & Settings Dashboard ==================== */

@Composable
private fun MyPage(
    state: HongguoUiState,
    model: HongguoViewModel,
    account: AccountViewModel,
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onSwitchToPhone: () -> Unit,
) {
    val user by account.state.collectAsStateWithLifecycle()
    val signed = user.sessionStatus == AccountSessionStatus.LOGGED_IN
    val update = updateState.update
    val focusRail = LocalFocusRail.current
    var showSpeed by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Heading("我的与设置")
            Text("当前版本 v${BuildConfig.VERSION_NAME}", color = TvPalette.Muted, fontSize = 13.sp)
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            // Left Column: Account Hero Card + 2x2 Quick Library/Stats Tiles
            Column(
                modifier = Modifier.weight(0.95f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val cardShape = RoundedCornerShape(16.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(cardShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF2B1C1C), Color(0xFF1C1921)),
                            ),
                        )
                        .border(1.dp, TvPalette.Peach.copy(alpha = 0.20f), cardShape)
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(50.dp)
                                .clip(CircleShape)
                                .background(
                                    Brush.linearGradient(listOf(TvPalette.Accent, Color(0xFFFF8F6B))),
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = if (signed) AppIcons.PersonFilled else AppIcons.QrCode,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = accountLabel(user),
                                color = Color.White,
                                fontSize = 19.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            val sub = when {
                                user.localReadFailed -> "登录资料仍保存在本机，可重新读取。"
                                signed -> if (user.syncEnabled) "云端片单与观看进度同步已开启" else "云端片单已连接 · 进度同步已关闭"
                                else -> "手机红果 App 扫码登录，跨端同步片单与预约。"
                            }
                            Text(sub, color = TvPalette.Muted, fontSize = 12.5.sp, maxLines = 2)
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TvButton(
                            label = user.tvAccountAction(),
                            onClick = {
                                if (signed) model.openAccountSection(AccountSection.FAVORITES)
                                else model.selectTab(AppTab.ACCOUNT)
                            },
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { ev ->
                                    if (focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        focusRail(); true
                                    } else false
                                }
                                .testTag("tv_my_login"),
                            primary = true,
                            compact = true,
                        )
                        if (signed) {
                            TvButton(
                                label = "账号预约",
                                onClick = { model.openAccountSection(AccountSection.RESERVATIONS) },
                                modifier = Modifier.testTag("tv_account_reservations"),
                                compact = true,
                            )
                        }
                    }
                }

                // 2x2 Quick Shortcuts
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvStatTile(
                            headline = "我的收藏",
                            caption = "${state.chaseFavorites.size} 部剧集 ›",
                            icon = AppIcons.StarFilled,
                            onClick = { model.selectTab(AppTab.LOCAL_FAVORITES) },
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { ev ->
                                    if (focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        focusRail(); true
                                    } else false
                                },
                        )
                        TvStatTile(
                            headline = "观看历史",
                            caption = "${state.history.size} 条记录 ›",
                            icon = AppIcons.History,
                            onClick = model::openPlayHistory,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TvStatTile(
                            headline = "观看统计",
                            caption = "追剧时长热力图 ›",
                            icon = AppIcons.Leaderboard,
                            onClick = model::openWatchStats,
                            modifier = Modifier
                                .weight(1f)
                                .onPreviewKeyEvent { ev ->
                                    if (focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        focusRail(); true
                                    } else false
                                }
                                .testTag("tv_my_watch_stats"),
                        )
                        TvStatTile(
                            headline = "我的预约",
                            caption = "新剧上线排期 ›",
                            icon = AppIcons.CalendarMonth,
                            onClick = model::openReservations,
                            modifier = Modifier.weight(1f).testTag("tv_my_reservations"),
                        )
                    }
                }
            }

            // Right Column: Grouped Inline Playback & App Settings
            Column(
                modifier = Modifier
                    .weight(1.35f)
                    .fillMaxHeight()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TvSettingRow(
                    title = "自动连播下一集",
                    subtitle = "单集播完自动无缝切换至下一集",
                    value = if (state.autoPlayNext) "已开启" else "已关闭",
                    activeValue = state.autoPlayNext,
                    onClick = { model.setAutoPlayNext(!state.autoPlayNext) },
                )
                TvSettingRow(
                    title = "下一集预加载",
                    subtitle = "提前缓冲下一集，缩短切集等待",
                    value = if (state.preloadNext) "已开启" else "已关闭",
                    activeValue = state.preloadNext,
                    onClick = { model.setPreloadNext(!state.preloadNext) },
                )
                TvSettingRow(
                    title = "默认清晰度",
                    subtitle = "进入播放时优先选择的视频画质",
                    value = qualityLabel(state.playbackQuality),
                    onClick = {
                        val index = tvQualities.indexOf(state.playbackQuality).coerceAtLeast(0)
                        model.setDefaultPlaybackQuality(tvQualities[(index + 1) % tvQualities.size])
                    },
                )
                TvSettingRow(
                    title = "默认播放倍速",
                    subtitle = "点击打开倍速面板调节 0.5× – 3.0×",
                    value = speedLabel(state.playbackSpeed),
                    onClick = { showSpeed = true },
                )
                TvSettingRow(
                    title = "竖屏播放背景氛围",
                    subtitle = "9:16 短剧在大屏两侧启用暗化封面柔光或纯黑留白",
                    value = if (state.portraitVideoBackdrop) "氛围柔光" else "纯黑留白",
                    activeValue = state.portraitVideoBackdrop,
                    onClick = { model.setPortraitVideoBackdrop(!state.portraitVideoBackdrop) },
                )
                val syncLabel = when {
                    user.localReadFailed -> "待读取"
                    user.localClearFailed -> "需清理"
                    user.sessionStatus == AccountSessionStatus.RESTORING -> "恢复中"
                    user.sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION -> "待验证"
                    user.sessionStatus == AccountSessionStatus.WEBSITE_ONLY -> "待连接"
                    !signed -> "需登录"
                    user.syncEnabled -> "已开启"
                    else -> "已关闭"
                }
                TvSettingRow(
                    title = "同步此后的观看进度",
                    subtitle = if (signed) "仅上报此后实际播放的新进度" else "登录红果账号后可开启跨端同步",
                    value = syncLabel,
                    activeValue = signed && user.syncEnabled,
                    enabled = signed,
                    onClick = { account.setSyncEnabled(!user.syncEnabled) },
                    modifier = Modifier.testTag("tv_settings_sync"),
                )
                TvSettingRow(
                    title = "启动时自动检查更新",
                    subtitle = "打开电视版时静默检测新版本",
                    value = if (updateState.automaticChecksEnabled) "已开启" else "已关闭",
                    activeValue = updateState.automaticChecksEnabled,
                    onClick = { updateModel.setAutomaticChecksEnabled(!updateState.automaticChecksEnabled) },
                )
                val pct = updateState.downloadProgress?.let { (it.coerceIn(0f, 1f) * 100).toInt() }
                val updateLabel = when {
                    updateState.downloading -> if (pct != null) "下载中 $pct%" else "下载中…"
                    updateState.downloadedFile != null && update != null -> "安装 v${update.versionName}"
                    update != null -> "新版 v${update.versionName}"
                    else -> "检查更新"
                }
                TvSettingRow(
                    title = "检查应用更新",
                    subtitle = if (update != null) "发现新版本 v${update.versionName}，按确认键查看详情" else "当前 v${BuildConfig.VERSION_NAME}",
                    value = updateLabel,
                    activeValue = update != null || updateState.downloading,
                    onClick = updateModel::checkForUpdates,
                    modifier = Modifier.testTag("tv_my_update"),
                )
                TvSettingRow(
                    title = "界面形态切换",
                    subtitle = "如在触屏平板或手机使用，可切换回手机界面",
                    value = "切换为手机界面",
                    activeValue = false,
                    onClick = onSwitchToPhone,
                    modifier = Modifier.testTag("tv_switch_phone"),
                )
            }
        }
    }

    if (showSpeed) TvSpeedDialog(state.playbackSpeed, model::setPlaybackSpeed) { showSpeed = false }
}

@Composable
private fun ReservationPage(model: HongguoViewModel, account: AccountViewModel) {
    Column(
        modifier = Modifier.fillMaxSize().testTag("tv_reservations_screen"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Heading("我的预约")
            TvButton("返回", model::closeMyLibrary, Modifier.testTag("tv_reservations_back"), compact = true)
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
        AccountScreen(
            account,
            onBack = {
                if (other && user.sessionStatus == AccountSessionStatus.SIGNED_OUT) other = false
                else { other = false; model.closeAccount() }
            },
            onOpenLibrary = model::openLibrary,
            onOpenHistory = model::openPlayHistory,
            onAccountSettings = { syncDialog = true },
            accountPageVisit = accountPageVisit,
        )
        if (syncDialog && owner != null && user.sessionStatus == AccountSessionStatus.LOGGED_IN) {
            TvAccountSyncDialog(
                user.syncEnabled,
                user.pendingProgressCount,
                onToggle = { enabled ->
                    if (session == account.sessionKey && owner == account.ownerKey) account.setSyncEnabled(enabled)
                    syncDialog = false
                },
                onDismiss = { syncDialog = false },
            )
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
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Heading("账号登录已失效")
            Text(user.message ?: "已停止账号同步，请重新登录。", color = TvPalette.Muted, fontSize = 15.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton("重新扫码登录", onRequest, Modifier.testTag("tv_login_retry_qr"), primary = true, enabled = !user.busy)
                TvButton("其他登录方式", onOther, Modifier.testTag("tv_login_other"))
                TvButton("返回", onBack)
            }
        }
        return
    }
    val image = remember(user.qrBytes) { decodeAccountQr(user.qrBytes) }
    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Heading("扫码登录")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(TvPalette.Surface)
                .border(1.dp, TvPalette.Line, RoundedCornerShape(16.dp))
                .padding(24.dp),
            horizontalArrangement = Arrangement.spacedBy(26.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(192.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(if (image != null) Color.White else TvPalette.SurfaceElevated)
                    .padding(10.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (image != null) {
                    Image(
                        image,
                        "红果账号登录二维码",
                        Modifier.fillMaxSize().alpha(if (user.qrRemainingSeconds > 0) 1f else 0.35f),
                    )
                } else if (user.busy) {
                    CircularProgressIndicator(color = TvPalette.Peach)
                } else {
                    Text("二维码暂不可用", color = TvPalette.Muted, fontSize = 14.sp)
                }
            }
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("用手机上的红果 App 扫码并确认", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    when {
                        image != null && user.qrRemainingSeconds > 0 -> "二维码将在 ${user.qrRemainingSeconds} 秒后过期"
                        image != null -> "二维码已过期，请点击下方刷新"
                        user.busy -> "正在获取登录二维码…"
                        else -> user.message ?: "请重新获取，或使用其他登录方式。"
                    },
                    color = TvPalette.Muted,
                    fontSize = 14.5.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(
                        if (image != null) "刷新二维码" else "获取二维码",
                        onRequest,
                        primary = true,
                        enabled = !user.busy || image != null,
                    )
                    TvButton("其他登录方式", onOther, Modifier.testTag("tv_login_other"))
                    TvButton("返回", onBack)
                }
            }
        }
    }
}

@Composable
internal fun TvAccountSyncDialog(enabled: Boolean, pending: Int, onToggle: (Boolean) -> Unit, onDismiss: () -> Unit) {
    TvConfirmDialog(
        title = "同步此后的观看进度",
        message = when {
            !enabled -> "当前已关闭。开启后仅上报此后实际播放的进度，不会上传本机旧记录。"
            pending > 0 -> "当前已开启，还有 $pending 条进度待上报。关闭后将移除未发送的进度。"
            else -> "当前已开启。关闭后将停止上报，已保存的观看记录会保留。"
        },
        confirmLabel = if (enabled) "关闭同步" else "开启同步",
        onConfirm = { onToggle(!enabled) },
        onDismiss = onDismiss,
        dismissLabel = "返回",
        confirmDanger = enabled,
        confirmTag = "tv_account_toggle_sync",
        dismissTag = "tv_account_sync_back",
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
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Heading("播放设置")
        TvSettingRow(
            title = "自动连播下一集",
            value = if (state.autoPlayNext) "开" else "关",
            activeValue = state.autoPlayNext,
            onClick = { model.setAutoPlayNext(!state.autoPlayNext) },
        )
        TvSettingRow(
            title = "下一集预加载",
            value = if (state.preloadNext) "开" else "关",
            activeValue = state.preloadNext,
            onClick = { model.setPreloadNext(!state.preloadNext) },
        )
        TvSettingRow(
            title = "默认清晰度",
            value = qualityLabel(state.playbackQuality),
            onClick = {
                val index = tvQualities.indexOf(state.playbackQuality).coerceAtLeast(0)
                model.setDefaultPlaybackQuality(tvQualities[(index + 1) % tvQualities.size])
            },
        )
        TvSettingRow(
            title = "播放倍速",
            value = speedLabel(state.playbackSpeed),
            onClick = { showSpeed = true },
        )
        TvSettingRow(
            title = "竖屏播放背景氛围",
            value = if (state.portraitVideoBackdrop) "氛围柔光" else "纯黑留白",
            activeValue = state.portraitVideoBackdrop,
            onClick = { model.setPortraitVideoBackdrop(!state.portraitVideoBackdrop) },
        )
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
        TvSettingRow(
            title = "同步此后的观看进度",
            value = sync,
            activeValue = signed && user.syncEnabled,
            enabled = signed,
            onClick = { account.setSyncEnabled(!user.syncEnabled) },
            modifier = Modifier.testTag("tv_settings_sync"),
        )
        TvSettingRow(
            title = "启动时检查更新",
            value = if (updateState.automaticChecksEnabled) "开" else "关",
            activeValue = updateState.automaticChecksEnabled,
            onClick = { updateModel.setAutomaticChecksEnabled(!updateState.automaticChecksEnabled) },
        )
        TvSettingRow(
            title = "切换为手机界面",
            value = "切换",
            activeValue = false,
            onClick = onSwitchToPhone,
        )
    }
    if (showSpeed) TvSpeedDialog(state.playbackSpeed, model::setPlaybackSpeed) { showSpeed = false }
}

/* ==================== Unified Full-Card Poster Shelf (History & Favorites) ==================== */

@Composable
private fun ShelfPage(state: HongguoUiState, model: HongguoViewModel) {
    val personal = state.tab == AppTab.LOCAL_FAVORITES || state.tab == AppTab.PLAY_HISTORY
    val history = state.tab == AppTab.HISTORY || state.tab == AppTab.PLAY_HISTORY
    var managing by rememberSaveable(state.tab, state.historyOwnerId) { mutableStateOf(false) }
    var clear by rememberSaveable(state.tab, state.historyOwnerId) { mutableStateOf(false) }
    val entries = if (history) state.history else state.chaseFavorites.map { it.entry }
    val canClear = history || state.historyOwnerId == null
    val focusRail = LocalFocusRail.current

    LaunchedEffect(entries.isEmpty()) { if (entries.isEmpty()) managing = false }
    BackHandler(managing && !clear) { managing = false }

    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Heading(if (personal) (if (history) "观看历史" else "我的收藏") else "片单")
            if (!personal) {
                TvChip(
                    label = "观看历史 (${state.history.size})",
                    selected = history,
                    onClick = { model.selectTab(AppTab.HISTORY) },
                    modifier = Modifier.onPreviewKeyEvent { ev ->
                        if (focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                            focusRail(); true
                        } else false
                    },
                )
                TvChip(
                    label = "我的收藏 (${state.chaseFavorites.size})",
                    selected = !history,
                    onClick = { model.selectTab(AppTab.FAVORITES) },
                )
            }
            Spacer(Modifier.weight(1f))
            if (entries.isNotEmpty() && state.libraryError == null) {
                TvButton(
                    label = if (managing) "完成管理" else "管理",
                    onClick = { managing = !managing },
                    selected = managing,
                    compact = true,
                )
                if (managing && canClear) {
                    TvButton(
                        label = "清空",
                        onClick = { clear = true },
                        danger = true,
                        compact = true,
                    )
                }
            }
        }

        val error = state.libraryError ?: if (history) state.historyError else state.chaseFavoritesError
        if (error != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(error, color = TvPalette.DangerInk, fontSize = 14.sp)
                TvButton("重试", model::reloadLibrary, primary = true, compact = true)
            }
        }
        if (error == null && entries.isEmpty()) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text(
                    if (history) "开始播放后，这里会记住集数和进度。" else "收藏的剧集会出现在这里。",
                    color = TvPalette.Muted,
                    fontSize = 15.5.sp,
                )
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 8.dp),
                modifier = Modifier.weight(1f),
            ) {
                itemsIndexed(entries, key = { _, it -> it.card.id }) { idx, entry ->
                    val progressFraction = if (history) {
                        when {
                            entry.seriesCompleted -> 1f
                            entry.card.episodeCount > 0 && entry.episodeIndex > 0 ->
                                (entry.episodeIndex / entry.card.episodeCount.toFloat()).coerceIn(0.06f, 1f)
                            entry.episodeIndex > 0 -> 0.25f
                            else -> null
                        }
                    } else null
                    val badge = if (history && entry.episodeIndex > 0) "第 ${entry.episodeIndex} 集" else null
                    val sub = entry.completedCaption ?: if (entry.episodeIndex > 0) {
                        "第 ${entry.episodeIndex} 集 · ${libraryPositionLabel(entry.positionMs)}"
                    } else if (entry.card.episodeCount > 0) {
                        "全 ${entry.card.episodeCount} 集"
                    } else {
                        "已收藏"
                    }

                    TvPosterCard(
                        card = entry.card,
                        onClick = {
                            if (!managing) model.openLibrary(entry)
                            else if (history) model.removeHistory(entry.card.id)
                            else model.removeFavorite(entry.card)
                        },
                        modifier = Modifier.onPreviewKeyEvent { ev ->
                            if (idx == 0 && focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                focusRail(); true
                            } else false
                        },
                        badge = badge,
                        subtitle = sub,
                        progress = progressFraction,
                        removing = managing,
                    )
                }
            }
        }
    }

    if (clear) {
        val kind = if (history) "观看历史" else "收藏"
        TvConfirmDialog(
            title = "清空$kind？",
            message = "将移除当前列表中的 ${entries.size} 条记录。",
            confirmLabel = "确认清空",
            onConfirm = {
                clear = false
                managing = false
                if (history) model.clearHistory() else model.clearFavorites()
            },
            onDismiss = { clear = false },
            confirmDanger = true,
        )
    }
}
