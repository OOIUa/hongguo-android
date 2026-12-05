package com.hongguo.android

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.isWideWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.BasicComponentDefaults
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Refresh
import io.github.suqi8.coui.kmp.icon.extended.UploadCloud
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun accountSettingsStatusPill(state: AccountState): String = when (state.sessionStatus) {
    AccountSessionStatus.LOGGED_IN -> if (state.syncEnabled) "同步已开" else "已登录"
    AccountSessionStatus.WEBSITE_ONLY -> "待连接"
    AccountSessionStatus.NEEDS_VERIFICATION -> "待验证"
    AccountSessionStatus.RESTORING -> "确认中"
    AccountSessionStatus.SIGNED_OUT -> if (state.localClearFailed) "需清理" else "未登录"
}

internal fun formatAccountSyncTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(epochMs))
}

/**
 * 软件设置 › 账号设置:
 * 账号状态概览、同步此后观看进度开关、待上报进度与手动刷新、账号主页入口及退出账号管理。
 */
@Composable
internal fun AccountSettingsScreen(
    accountModel: AccountViewModel,
    historyCount: Int,
    favoriteCount: Int = -1,
    onOpenHistory: () -> Unit,
    onOpenAccount: () -> Unit,
    onBack: () -> Unit,
) {
    val state by accountModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val sessionKey = accountModel.sessionKey
    val ownerKey = accountModel.ownerKey
    val sessionStatus = state.sessionStatus
    val signedIn = sessionStatus == AccountSessionStatus.LOGGED_IN && state.profile != null
    val hasSavedSession = signedIn ||
        sessionStatus == AccountSessionStatus.WEBSITE_ONLY ||
        sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION ||
        state.localClearFailed

    var logoutRequested by remember(sessionKey, ownerKey, state.profile?.id, sessionStatus) { mutableStateOf(false) }
    var diagnosticCopied by remember(state.loginDiagnostic) { mutableStateOf(false) }
    var localResetRequired by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.message, state.sessionStatus, state.localClearFailed) {
        if (state.localClearFailed) {
            localResetRequired = true
        } else if (state.sessionStatus == AccountSessionStatus.LOGGED_IN ||
            state.sessionStatus == AccountSessionStatus.WEBSITE_ONLY ||
            state.message?.startsWith("已退出账号") == true
        ) {
            localResetRequired = false
        } else if (state.sessionStatus == AccountSessionStatus.SIGNED_OUT &&
            state.message?.let { "本机账号资料无法读取" in it || "本机清除保存失败" in it || "账号资料保存失败" in it } == true
        ) {
            localResetRequired = true
        }
    }

    val navClearance = LocalNavClearance.current

    CouiPageScaffold(
        title = "账号设置",
        onBack = onBack,
        wide = isWideWindow(),
        modifier = Modifier.testTag("account_settings_screen"),
    ) { scope ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(scope.contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp + navClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {

        if (state.message != null || state.loginDiagnostic != null) {
            Card(
                cornerRadius = 18.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    state.message?.let { message ->
                        Text(
                            text = message,
                            color = COUITheme.colorScheme.labelPrimary,
                            style = COUITheme.textStyles.bodyS,
                            modifier = Modifier.testTag("account_settings_message"),
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        state.loginDiagnostic?.let { diagnostic ->
                            TextButton(
                                text = if (diagnosticCopied) "诊断信息已复制" else "复制诊断信息",
                                onClick = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    if (clipboard != null) {
                                        clipboard.setPrimaryClip(ClipData.newPlainText("红果登录诊断", diagnostic))
                                        diagnosticCopied = true
                                    }
                                },
                                colors = ButtonDefaults.textButtonColorsTransparent(textColor = COUITheme.colorScheme.primaryText),
                                textStyle = COUITheme.textStyles.bodyXS,
                                modifier = Modifier.testTag("account_settings_copy_diagnostic"),
                            )
                        }
                        if (state.message != null) {
                            TextButton(
                                text = "知道了",
                                onClick = accountModel::consumeMessage,
                                colors = ButtonDefaults.textButtonColorsTransparent(textColor = COUITheme.colorScheme.primaryText),
                                textStyle = COUITheme.textStyles.bodyXS,
                            )
                        }
                    }
                }
            }
        }

        // 1. Account Identity & Status Card
        PreferenceCategory(title = "账号")
        AccountSettingsIdentityCard(
            state = state,
            historyCount = historyCount,
            favoriteCount = if (favoriteCount >= 0) favoriteCount else state.favorites.size,
            onOpenHistory = onOpenHistory,
            signedIn = signedIn,
            onOpenAccount = onOpenAccount,
            onOpenSection = { section ->
                accountModel.selectSection(section)
                onOpenAccount()
            },
            onRetryWebsite = accountModel::retryWebsiteAccount,
            onVerifySaved = accountModel::refresh,
        )

        // 2. Watch Progress Sync & Cloud Sync Card：开关已是 COUI SwitchPreference。
        PreferenceCategory(title = "同步")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp)
                .testTag("account_settings_sync_card"),
        ) {
            CardListGroup {
                item {
                    SwitchPreference(
                        checked = signedIn && state.syncEnabled,
                        onCheckedChange = accountModel::setSyncEnabled,
                        title = "同步此后观看进度",
                        summary = when {
                            signedIn && state.syncEnabled -> "仅同步此后的观看进度"
                            signedIn -> "开启后仅同步新进度"
                            sessionStatus == AccountSessionStatus.WEBSITE_ONLY -> "连接账号后可开启"
                            sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION -> "验证账号后可管理"
                            sessionStatus == AccountSessionStatus.RESTORING -> "正在确认账号状态…"
                            else -> "登录后可开启"
                        },
                        enabled = signedIn && !state.busy,
                        modifier = Modifier.testTag("account_sync_switch"),
                    )
                }

                // Sync status & pending progress queue
                item {
                    val canFlush = signedIn && state.syncEnabled && state.pendingProgressCount > 0 && !state.busy
                    BasicComponent(
                        modifier = Modifier.testTag("account_settings_sync_status"),
                        startAction = {
                            Icon(
                                imageVector = COUIIcons.UploadCloud,
                                contentDescription = null,
                                modifier = Modifier.size(24.dp),
                                tint = if (signedIn && state.syncEnabled) COUITheme.colorScheme.success else COUITheme.colorScheme.labelSecondary,
                            )
                        },
                        endActions = {
                            if (canFlush) {
                                Surface(
                                    shape = CircleShape,
                                    color = COUITheme.colorScheme.containerRed,
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .testTag("account_settings_flush")
                                        .clickable { accountModel.flushProgress(ownerKey) },
                                ) {
                                    Text(
                                        text = "立即上报",
                                        color = COUITheme.colorScheme.primaryText,
                                        style = COUITheme.textStyles.bodyXS,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    )
                                }
                            } else {
                                Surface(
                                    shape = CircleShape,
                                    color = when {
                                        !signedIn -> COUITheme.colorScheme.container4
                                        state.syncEnabled -> COUITheme.colorScheme.success.copy(alpha = 0.12f)
                                        else -> COUITheme.colorScheme.container4
                                    },
                                ) {
                                    Text(
                                        text = when {
                                            !signedIn -> "仅本机"
                                            state.syncEnabled -> "自动上报"
                                            else -> "已关闭"
                                        },
                                        color = if (signedIn && state.syncEnabled) COUITheme.colorScheme.success else COUITheme.colorScheme.labelSecondary,
                                        style = COUITheme.textStyles.bodyXS,
                                        fontWeight = FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        },
                    ) {
                        Text("进度上报状态", color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = when {
                                !signedIn -> "未连接云账号，播放进度仅保存在当前设备"
                                state.pendingProgressCount > 0 -> "还有 ${state.pendingProgressCount} 条观看进度待确认上报"
                                state.lastSyncAt > 0L -> "最近云端同步：${formatAccountSyncTime(state.lastSyncAt)}"
                                state.syncEnabled -> "等待新的播放记录触发自动上报"
                                else -> "已暂停上报，本机观看记录不受影响"
                            },
                            color = if (signedIn && state.pendingProgressCount > 0) COUITheme.colorScheme.orange else COUITheme.colorScheme.labelSecondary,
                            style = COUITheme.textStyles.bodyXS,
                            modifier = if (state.pendingProgressCount > 0) Modifier.testTag("account_pending_progress") else Modifier,
                        )
                    }
                }

                // Manual cloud library refresh
                item {
                    val canRefresh = (signedIn || sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION) && !state.busy
                    BasicComponent(
                        modifier = Modifier.testTag("account_settings_refresh"),
                        startAction = {
                            if (state.busy) {
                                CircularProgressIndicator(
                                    size = 20.dp,
                                    strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.tips),
                                )
                            } else {
                                Icon(
                                    imageVector = COUIIcons.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    tint = if (canRefresh) COUITheme.colorScheme.tips else COUITheme.colorScheme.labelSecondary,
                                )
                            }
                        },
                        endActions = {
                            Surface(
                                shape = CircleShape,
                                color = if (canRefresh) COUITheme.colorScheme.container4 else Color.Transparent,
                            ) {
                                Text(
                                    text = if (state.busy) "同步中" else "刷新",
                                    color = if (canRefresh) COUITheme.colorScheme.labelPrimary else COUITheme.colorScheme.labelSecondary.copy(alpha = 0.65f),
                                    style = COUITheme.textStyles.bodyXS,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                )
                            }
                        },
                        onClick = accountModel::refresh,
                        enabled = canRefresh,
                    ) {
                        Text(
                            text = if (sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION) "重新验证并刷新账号" else "刷新账号数据",
                            color = if (canRefresh || state.busy) COUITheme.colorScheme.labelPrimary else COUITheme.colorScheme.labelPrimary.copy(alpha = 0.55f),
                            style = COUITheme.textStyles.bodyM,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = when {
                                state.busy -> "正在与红果云端同步数据…"
                                signedIn -> "更新观看历史、收藏、点赞和预约"
                                sessionStatus == AccountSessionStatus.NEEDS_VERIFICATION -> "恢复网络后可重新验证账号并刷新数据"
                                else -> "登录红果账号后可手动刷新"
                            },
                            color = COUITheme.colorScheme.labelSecondary,
                            style = COUITheme.textStyles.bodyXS,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        // 3. Account & Session Management Card
        PreferenceCategory(title = "账号管理")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            CardListGroup {
                item {
                    ArrowPreference(
                        title = if (signedIn) "我的账号" else "登录与连接方式",
                        // COUI ArrowPreference 的 summary 是纯 String，没有 maxLines 参数：
                        // 文案缩到一行内（原 12 字会折成两行），单行由短文案保证。
                        summary = if (signedIn) "收藏 · 点赞 · 预约" else "验证码 · 扫码登录",
                        startAction = {
                            Icon(COUIIcons.Contacts, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary)
                        },
                        onClick = onOpenAccount,
                        modifier = Modifier.testTag("account_settings_open_account"),
                    )
                }

                if (hasSavedSession || localResetRequired) {
                    item {
                        ArrowPreference(
                            title = when {
                                localResetRequired -> "清除本机保存的登录态"
                                sessionStatus == AccountSessionStatus.WEBSITE_ONLY -> "退出已保存的官网登录"
                                else -> "退出红果账号"
                            },
                            summary = "停止同步，保留未登录记录",
                            titleColor = BasicComponentDefaults.titleColor(color = COUITheme.colorScheme.primaryText),
                            startAction = {
                                Icon(AppIcons.Logout, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primaryText)
                            },
                            onClick = { logoutRequested = true },
                            enabled = !state.busy,
                            modifier = Modifier.testTag("account_settings_logout"),
                        )
                    }
                }
            }
        }

        // 4. Data Isolation & Privacy Card
        Card(
            cornerRadius = 18.dp,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = COUIIcons.Ok,
                    contentDescription = null,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(16.dp),
                    tint = COUITheme.colorScheme.success,
                )
                Text(
                    text = "登录后自动合并收藏和观看历史。开启同步后只上传新的观看进度。登录信息加密保存在本机。",
                    color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyXS,
                )
            }
        }
    }
    }

    AccountConfirmationDialogs(
        logoutRequested = logoutRequested,
        onDismissLogout = { logoutRequested = false },
        onLogout = {
            logoutRequested = false
            if (accountModel.sessionKey == sessionKey && accountModel.state.value.sessionStatus == sessionStatus) {
                accountModel.logout()
            }
        },
        removeTarget = null,
        onDismissRemove = {},
        onRemove = {},
        accountLabel = if (state.sessionStatus == AccountSessionStatus.WEBSITE_ONLY) {
            state.websiteProfile?.nickname?.let { "官网账号「$it」的本机登录会话" } ?: "本机保存的官网登录会话"
        } else {
            state.profile?.let { "${it.nickname.ifBlank { "红果用户" }}（账号 ${it.id}）" }
        },
        localReset = localResetRequired,
    )
}

@Composable
private fun AccountSettingsIdentityCard(
    state: AccountState,
    historyCount: Int,
    favoriteCount: Int,
    onOpenHistory: () -> Unit,
    signedIn: Boolean,
    onOpenAccount: () -> Unit,
    onOpenSection: (AccountSection) -> Unit,
    onRetryWebsite: () -> Unit,
    onVerifySaved: () -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    val status = state.sessionStatus
    val avatarUrl = if (status == AccountSessionStatus.WEBSITE_ONLY) state.websiteProfile?.avatarUrl else state.profile?.avatarUrl
    val displayTitle = when (status) {
        AccountSessionStatus.LOGGED_IN -> state.profile?.nickname?.ifBlank { "红果用户" } ?: "红果用户"
        AccountSessionStatus.WEBSITE_ONLY -> state.websiteProfile?.nickname ?: "官网登录已保存"
        AccountSessionStatus.NEEDS_VERIFICATION -> state.profile?.nickname?.ifBlank { "已保存账号" } ?: "已保存账号"
        AccountSessionStatus.RESTORING -> "正在确认已保存账号"
        AccountSessionStatus.SIGNED_OUT -> "未登录红果账号"
    }
    val statusSubtitle = when (status) {
        AccountSessionStatus.LOGGED_IN -> "红果号 ${state.profile?.id.orEmpty()} · 账号已连接"
        AccountSessionStatus.WEBSITE_ONLY -> "官网已登录，手机云账号待连接"
        AccountSessionStatus.NEEDS_VERIFICATION -> "登录态需要重新验证后继续同步"
        AccountSessionStatus.RESTORING -> "正在读取本机加密登录态…"
        AccountSessionStatus.SIGNED_OUT -> "登录后可同步收藏与进度"
    }
    val dotColor = when (status) {
        AccountSessionStatus.LOGGED_IN -> COUITheme.colorScheme.success
        AccountSessionStatus.WEBSITE_ONLY, AccountSessionStatus.NEEDS_VERIFICATION -> COUITheme.colorScheme.orange
        else -> null
    }

    // 与“我的”账号卡同款品牌渐变卡：渐变只走 COUI 槽位（cardBackground → container4），
    // COUI Card 没有渐变背景槽位，所以保留自定义 Box，描边已去掉。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(COUITheme.colorScheme.cardBackground, COUITheme.colorScheme.container4)))
            .testTag("account_settings_identity"),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAccount)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(if (signedIn) COUITheme.colorScheme.containerRed else COUITheme.colorScheme.container4),
                    contentAlignment = Alignment.Center,
                ) {
                    if (signedIn) {
                        val initial = displayTitle.trim().firstOrNull()?.toString() ?: "果"
                        Text(initial, color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(COUIIcons.Contacts, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.labelSecondary)
                    }
                    AccountAvatarImage(avatarUrl)
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = displayTitle,
                        color = COUITheme.colorScheme.labelPrimary,
                        style = COUITheme.textStyles.headlineXS,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        dotColor?.let { color ->
                            Box(Modifier.size(7.dp).clip(CircleShape).background(color))
                        }
                        Text(
                            text = statusSubtitle,
                            color = COUITheme.colorScheme.labelSecondary,
                            style = COUITheme.textStyles.bodyXS,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Surface(
                    shape = CircleShape,
                    color = if (signedIn) COUITheme.colorScheme.container4 else COUITheme.colorScheme.containerRed,
                ) {
                    Text(
                        text = when (status) {
                            AccountSessionStatus.LOGGED_IN -> "我的账号"
                            AccountSessionStatus.SIGNED_OUT -> "去登录"
                            else -> "管理"
                        },
                        color = if (signedIn) COUITheme.colorScheme.labelPrimary else COUITheme.colorScheme.primaryText,
                        style = COUITheme.textStyles.bodyXS,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            if (signedIn) {
                // 身份英雄卡不是设置列表行：分隔线不是 CardListGroup 的
                // 行间分隔线，这里保留一条 1dp 细线（foundation Box，非
                // HorizontalDivider）。
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(COUITheme.colorScheme.divider))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 11.dp),
                ) {
                    AccountQuickStat(
                        value = historyCount.toString(),
                        label = "观看历史",
                        modifier = Modifier.weight(1f),
                        onClick = onOpenHistory,
                    )
                    AccountQuickStat(
                        value = favoriteCount.toString(),
                        label = "收藏",
                        valueColor = COUITheme.colorScheme.primaryText,
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSection(AccountSection.FAVORITES) },
                    )
                    AccountQuickStat(
                        value = state.likes.size.toString(),
                        label = "点赞",
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSection(AccountSection.LIKES) },
                    )
                    AccountQuickStat(
                        value = state.reservations.size.toString(),
                        label = "预约",
                        modifier = Modifier.weight(1f),
                        onClick = { onOpenSection(AccountSection.RESERVATIONS) },
                    )
                }
            } else if (status == AccountSessionStatus.WEBSITE_ONLY || status == AccountSessionStatus.NEEDS_VERIFICATION) {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(COUITheme.colorScheme.divider))
                val isWebsiteOnly = status == AccountSessionStatus.WEBSITE_ONLY
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        onClick = { if (isWebsiteOnly) onRetryWebsite() else onVerifySaved() },
                        enabled = !state.busy,
                        shape = CircleShape,
                        color = if (!state.busy) COUITheme.colorScheme.primary else COUITheme.colorScheme.container4,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 40.dp)
                            .testTag(if (isWebsiteOnly) "account_settings_retry_website" else "account_settings_verify"),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        ) {
                            if (state.busy) {
                                CircularProgressIndicator(
                                    size = 15.dp,
                                    strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.labelSecondary),
                                )
                            }
                            Text(
                                text = when {
                                    state.busy && isWebsiteOnly -> "正在连接云账号…"
                                    state.busy -> "正在验证账号…"
                                    isWebsiteOnly -> "重试连接云账号"
                                    else -> "重新验证已保存账号"
                                },
                                color = if (!state.busy) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.labelSecondary,
                                style = COUITheme.textStyles.bodyS,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}
