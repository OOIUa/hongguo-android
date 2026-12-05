package com.hongguo.android

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import io.github.suqi8.coui.kmp.basic.BasicComponent
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.ChevronForward
import io.github.suqi8.coui.kmp.icon.extended.Contacts
import io.github.suqi8.coui.kmp.icon.extended.Delete
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.Folder
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.icon.extended.Play
import io.github.suqi8.coui.kmp.icon.extended.Recent
import io.github.suqi8.coui.kmp.icon.extended.Settings
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.icon.extended.Update
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.OverlayDropdownPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.preference.SwitchPreference
import io.github.suqi8.coui.kmp.theme.COUITheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.hongguo.account.AccountSection
import com.hongguo.account.AccountState
import com.hongguo.android.ui.coui.CouiPage
import com.hongguo.android.ui.coui.CouiPageScaffold
import com.hongguo.android.ui.coui.CouiTopBarStyle
import com.hongguo.android.ui.coui.isWideWindow
import com.hongguo.tv.DisplayMode
import com.hongguo.tv.TvMode
import com.hongguo.tv.findActivity
import kotlinx.coroutines.launch

@Composable
internal fun MyScreen(
    state: HongguoUiState,
    model: HongguoViewModel,
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onOpenAccountSection: (AccountSection) -> Unit,
    accountName: String? = null,
    accountStatus: String = "登录后查看收藏、历史与预约",
    accountAvatar: String? = null,
    accountSignedIn: Boolean = false,
) {
    val openSettings = { model.selectTab(AppTab.SETTINGS) }
    val openAbout = { model.selectTab(AppTab.ABOUT) }
    val openLocalFavorites = { model.selectTab(AppTab.LOCAL_FAVORITES) }

    val navClearance = LocalNavClearance.current
    val accountCard: @Composable () -> Unit = {
        RefinedAccountCard(
            accountName = accountName,
            accountStatus = accountStatus,
            accountAvatar = accountAvatar,
            signedIn = accountSignedIn,
            onAccount = { onOpenAccountSection(AccountSection.FAVORITES) },
            onOpenAccountSection = onOpenAccountSection,
        )
    }
    val bento: @Composable () -> Unit = {
        MyBentoSection(
            latest = state.history.firstOrNull(),
            favoriteCount = state.chaseFavorites.size,
            historyCount = state.history.size,
            onContinue = { entry ->
                if (entry != null) model.openLibrary(entry) else model.selectTab(AppTab.HOME)
            },
            onFavorites = openLocalFavorites,
            onHistory = model::openPlayHistory,
        )
    }
    val menu: @Composable (Modifier) -> Unit = { menuModifier ->
        MyMainMenuCard(
            updateState = updateState,
            onSettings = openSettings,
            onAbout = openAbout,
            onQuickUpdate = updateModel::checkForUpdates,
            modifier = menuModifier,
        )
    }

    // ColorOS 设置首页：CouiPageScaffold 大标题（SettingsHome 样式，示例 APP
    // CatalogHomePage 的做法），内容仍是原来的账号卡 + 追剧区 + 设置菜单；
    // 横屏左右分栏不变。卡片自带左右 16dp 边距，外层不再另加横向边距。
    CouiPageScaffold(
        title = "我的",
        topBarStyle = CouiTopBarStyle.SettingsHome,
        wide = isWideWindow(),
        modifier = Modifier.testTag("my_screen"),
    ) { scope ->
        // 横屏：账号卡与快捷数据在左，设置菜单在右；竖屏仍是原来的一整列。
        if (isWideLayout()) {
            val density = LocalDensity.current
            // 右栏只有一张菜单卡，跟左栏的账号卡保持同高。
            var accountCardHeight by remember { mutableStateOf(0.dp) }
            Box(Modifier.fillMaxSize().padding(scope.contentPadding)) {
                WarmTwoPane(
                    left = {
                        Column(
                            modifier = Modifier.padding(bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            Box(Modifier.onSizeChanged { accountCardHeight = with(density) { it.height.toDp() } }) {
                                accountCard()
                            }
                            PreferenceCategory(title = "继续观看")
                            bento()
                        }
                    },
                    rightScroll = true,
                    right = {
                        Column(
                            modifier = Modifier.padding(bottom = 24.dp + navClearance),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            PreferenceCategory(title = "设置与关于")
                            menu(if (accountCardHeight > 0.dp) Modifier.heightIn(min = accountCardHeight) else Modifier)
                        }
                    },
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(scope.contentPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp + navClearance),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                accountCard()
                PreferenceCategory(title = "继续观看")
                bento()
                PreferenceCategory(title = "设置与关于")
                menu(Modifier)
            }
        }
    }
}

@Composable
private fun RefinedAccountCard(
    accountName: String?,
    accountStatus: String,
    accountAvatar: String?,
    signedIn: Boolean,
    onAccount: () -> Unit,
    onOpenAccountSection: (AccountSection) -> Unit,
) {
    val shape = RoundedCornerShape(22.dp)
    // 品牌渐变卡：渐变两端只走 COUI 槽位（cardBackground → container4），光晕是
    // primary 的低透明度，没有写死 hex；COUI Card 没有渐变背景槽位，所以这里
    // 保留自定义 Box 而不用 Card，描边已去掉、只留卡片本身的圆角。
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(shape)
            .background(Brush.linearGradient(listOf(COUITheme.colorScheme.cardBackground, COUITheme.colorScheme.container4))),
    ) {
        Box(Modifier.matchParentSize(), contentAlignment = Alignment.TopEnd) {
            Box(
                Modifier.offset(x = 28.dp, y = (-32).dp).size(136.dp)
                    .background(Brush.radialGradient(listOf(COUITheme.colorScheme.primary.copy(alpha = 0.10f), Color.Transparent))),
            )
            Image(
                painter = painterResource(R.drawable.ic_logo),
                contentDescription = null,
                modifier = Modifier.offset(x = 12.dp, y = (-12).dp).size(84.dp).alpha(0.05f),
            )
        }

        Column(Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("my_account_card")
                    .clickable(onClick = onAccount)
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
                        val initial = accountName?.trim()?.firstOrNull()?.toString() ?: "果"
                        Text(initial, color = COUITheme.colorScheme.primaryText, style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.Bold)
                    } else {
                        Icon(AppIcons.Person, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.labelSecondary)
                    }
                    AccountAvatarImage(accountAvatar)
                }

                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        text = accountName ?: "登录红果账号",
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
                        if (signedIn) {
                            Box(Modifier.size(7.dp).clip(CircleShape).background(COUITheme.colorScheme.success))
                        }
                        Text(
                            text = accountStatus,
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
                        text = if (signedIn) "我的账号" else "去登录",
                        color = if (signedIn) COUITheme.colorScheme.labelPrimary else COUITheme.colorScheme.primaryText,
                        style = COUITheme.textStyles.bodyXS,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }

            if (signedIn) {
                // 品牌渐变卡内的分隔线不是设置行分隔线，用 1dp Box 保留原视觉。
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(COUITheme.colorScheme.divider))
                AccountShortcut("我的预约", Modifier.fillMaxWidth().padding(horizontal = 4.dp).testTag("my_reservations")) {
                    onOpenAccountSection(AccountSection.RESERVATIONS)
                }
            }
        }
    }
}

@Composable
private fun AccountShortcut(label: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier.clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f), color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM, fontWeight = FontWeight.Medium)
        Icon(COUIIcons.ChevronForward, null, modifier = Modifier.size(16.dp), tint = COUITheme.colorScheme.labelSecondary)
    }
}

@Composable
internal fun AccountQuickStat(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color = COUITheme.colorScheme.labelPrimary,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(value, color = valueColor, style = COUITheme.textStyles.bodyXL, fontWeight = FontWeight.Bold)
        Text(label, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
    }
}

@Composable
private fun MyBentoSection(
    latest: LibraryEntry?,
    favoriteCount: Int,
    historyCount: Int,
    onContinue: (LibraryEntry?) -> Unit,
    onFavorites: () -> Unit,
    onHistory: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
        val posterWidth = minOf((maxWidth - 10.dp) * 7f / 12f, 168.dp)
        val titleLines = if (posterWidth < 132.dp * LocalDensity.current.fontScale) 3 else 2
        Row(Modifier.fillMaxWidth().height(posterWidth / DramaPosterRatio), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ContinueWatchingCard(latest, titleLines, Modifier.width(posterWidth), onClick = { onContinue(latest) })
            Column(
                Modifier.weight(1f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                BentoStatTile(
                    label = "我的收藏",
                    count = favoriteCount,
                    icon = COUIIcons.Favorites,
                    iconTint = COUITheme.colorScheme.primaryText,
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("my_favorites"),
                    onClick = onFavorites,
                )
                BentoStatTile(
                    label = "观看历史",
                    count = historyCount,
                    icon = COUIIcons.Recent,
                    iconTint = COUITheme.colorScheme.tips,
                    modifier = Modifier.weight(1f).fillMaxWidth().testTag("my_history"),
                    onClick = onHistory,
                )
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(latest: LibraryEntry?, titleLines: Int, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val progress = latest?.completedCaption ?: when {
        latest == null -> "去首页找部好剧"
        latest.episodeIndex > 0 && latest.card.episodeCount > 0 -> {
            val percent = (100L * latest.episodeIndex / latest.card.episodeCount).coerceIn(1L, 100L)
            "第 ${latest.episodeIndex} 集 · 已看 $percent%"
        }
        latest.episodeIndex > 0 -> "第 ${latest.episodeIndex} 集 · ${libraryPositionLabel(latest.positionMs)}"
        latest.positionMs > 0 -> "看到 ${libraryPositionLabel(latest.positionMs)}"
        else -> "查看剧集"
    }
    // 海报卡：封面图之上的黑色渐变是图片压暗（scrim），文字用白色才能压在照片上，
    // 与主题无关，所以这里的 Color.White / Color.Black 不是写死 UI 配色。
    Box(
        modifier.fillMaxHeight().clip(shape)
            .background(COUITheme.colorScheme.cardBackground)
            .testTag("my_continue_watching")
            .clickable(role = Role.Button, onClickLabel = if (latest == null) "前往首页" else "打开剧集详情", onClick = onClick),
    ) {
        if (latest != null) {
            Cover(latest.card.cover, latest.card.title, Modifier.matchParentSize().testTag("my_continue_poster"))
        } else {
            Box(Modifier.matchParentSize().background(COUITheme.colorScheme.containerRed).padding(bottom = 48.dp), contentAlignment = Alignment.Center) {
                Icon(COUIIcons.Play, null, modifier = Modifier.size(36.dp), tint = COUITheme.colorScheme.primaryText)
            }
        }
        Column(
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth()
                .background(Brush.verticalGradient(
                    0f to Color.Transparent,
                    .25f to Color.Black.copy(alpha = .68f),
                    1f to Color.Black.copy(alpha = .91f),
                ))
                .padding(start = 11.dp, end = 11.dp, top = 32.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            PosterCaption("继续追剧", 10.sp, 12.sp, Color.White, FontWeight.SemiBold)
            PosterCaption(
                latest?.card?.title ?: "还没有观看记录", 13.sp, 20.sp, Color.White, FontWeight.Bold,
                maxLines = titleLines, modifier = Modifier.weight(1f, fill = false),
            )
            PosterCaption(progress, 10.sp, 12.sp, Color.White.copy(alpha = .9f))
            if (latest != null) WatchProgress(latest, Modifier.padding(top = 3.dp),
                track = Color.White.copy(alpha = .32f), fill = COUITheme.colorScheme.primary)
        }
    }
}

@Composable
private fun PosterCaption(
    text: String, minSize: TextUnit, maxSize: TextUnit, color: Color,
    weight: FontWeight = FontWeight.Normal, maxLines: Int = 1, modifier: Modifier = Modifier,
) {
    BasicText(
        text, modifier,
        style = COUITheme.textStyles.bodyM.copy(color = color, fontWeight = weight, lineHeight = 1.18.em, letterSpacing = 0.sp),
        autoSize = TextAutoSize.StepBased(minSize, maxSize, 1.sp),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun BentoStatTile(
    label: String,
    count: Int,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(18.dp)
    Card(
        modifier = modifier,
        cornerRadius = 18.dp,
        onClick = onClick,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, Modifier.size(20.dp), tint = iconTint)
                Icon(COUIIcons.ChevronForward, null, Modifier.size(16.dp), tint = COUITheme.colorScheme.labelSecondary)
            }
            Spacer(Modifier.height(6.dp))
            Text(label, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyXL, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("$count 部", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS, maxLines = 1)
        }
    }
}

/** Only two entries on 我的: 软件设置 and 关于软件. 分组卡片 + ArrowPreference，行间分隔线由 CardListGroup 画。 */
@Composable
private fun MyMainMenuCard(
    updateState: UpdateUiState,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    onQuickUpdate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val update = updateState.update
    Card(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = 16.dp),
    ) {
        CardListGroup {
            item {
                ArrowPreference(
                    title = "软件设置",
                    summary = "外观 · 播放 · 账号 · 存储",
                    modifier = Modifier.testTag("my_settings"),
                    startAction = {
                        Icon(COUIIcons.Settings, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary)
                    },
                    onClick = onSettings,
                )
            }
            item {
                ArrowPreference(
                    title = "关于软件",
                    // 版本号已在右侧 endActions 单独显示，这里不再重复 “红果独立版 vX”：
                    // 文案缩到一行内，summary 不再折行、也不再挤压右侧值。
                    summary = when {
                        updateState.downloading -> "正在后台下载"
                        updateState.downloadedFile != null && update != null -> "更新已就绪"
                        update != null -> "发现新版本"
                        else -> "检查更新 · 版本与许可"
                    },
                    modifier = Modifier.testTag("my_about"),
                    startAction = {
                        Icon(COUIIcons.Info, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary)
                    },
                    endActions = {
                        val badge = updateStatusBadge(updateState)
                        if (badge != null) {
                            Surface(
                                shape = CircleShape,
                                color = COUITheme.colorScheme.containerRed,
                                modifier = Modifier
                                    .testTag("my_update_badge")
                                    .clickable(onClick = onQuickUpdate),
                            ) {
                                Text(
                                    text = badge,
                                    color = COUITheme.colorScheme.primaryText,
                                    style = COUITheme.textStyles.bodyXS,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                )
                            }
                        } else {
                            Text("v${BuildConfig.VERSION_NAME}", style = COUITheme.textStyles.bodyM, color = COUITheme.colorScheme.labelTertiary,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    },
                    startBadge = update != null || updateState.downloading,
                    onClick = onAbout,
                )
            }
        }
    }
}

private fun updateStatusBadge(state: UpdateUiState): String? = when {
    state.downloading -> state.downloadProgress?.let { "${(it.coerceIn(0f, 1f) * 100).toInt()}%" } ?: "下载中"
    state.downloadedFile != null && state.update != null -> "待安装"
    state.update != null -> "新版 ${state.update.versionName}"
    else -> null
}

/** 软件设置: 4 grouped destinations (外观设置 / 播放设置 / 账号设置 / 存储设置), no footer caption. */
@Composable
internal fun SystemSettingsScreen(
    state: HongguoUiState,
    accountState: AccountState = AccountState(),
    onAppearance: () -> Unit,
    onPlayback: () -> Unit,
    onAccount: () -> Unit,
    onStorage: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var cacheBytes by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(Unit) { cacheBytes = CacheStorage.measure(context).totalBytes }

    CouiPage(
        title = "软件设置",
        onBack = onBack,
        wide = isWideWindow(),
        modifier = Modifier.testTag("settings_screen"),
    ) {
        item(key = "destinations") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 16.dp),
            ) {
                CardListGroup {
                    item {
                        SettingsHubRow(
                            title = "外观设置",
                            subtitle = "外观、底栏与电视模式",
                            pill = state.themeMode.orDefaultFor(state.themeStyle).label,
                            icon = COUIIcons.Theme,
                            tag = "settings_theme",
                            onClick = onAppearance,
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = "播放设置",
                            subtitle = "画质、倍速与手势",
                            pill = playbackSpeedLabel(state.playbackSpeed),
                            icon = COUIIcons.Play,
                            tag = "settings_playback",
                            onClick = onPlayback,
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = "账号设置",
                            subtitle = "登录、同步与云端管理",
                            pill = accountSettingsStatusPill(accountState),
                            icon = COUIIcons.Contacts,
                            tag = "settings_account",
                            onClick = onAccount,
                        )
                    }
                    item {
                        SettingsHubRow(
                            title = "存储设置",
                            subtitle = "查看缓存占用与清理缓存",
                            pill = cacheBytes?.let(CacheStorage::formatBytes) ?: "计算中…",
                            icon = COUIIcons.Folder,
                            tag = "settings_storage",
                            onClick = onStorage,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHubRow(
    title: String,
    subtitle: String,
    pill: String,
    icon: ImageVector,
    tag: String,
    onClick: () -> Unit,
) {
    ArrowPreference(
        title = title,
        summary = subtitle,
        modifier = Modifier.testTag(tag),
        startAction = {
            // 行首图标不加边距、不套彩色底块：24dp 图标 + primary 着色，行距由库定。
            Icon(icon, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary)
        },
        endActions = {
            Text(
                pill,
                style = COUITheme.textStyles.bodyM,
                color = COUITheme.colorScheme.labelTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        onClick = onClick,
    )
}

@Composable
internal fun ThemeStyleScreen(state: HongguoUiState, model: HongguoViewModel, onBack: () -> Unit) {
    CouiPage(title = "外观设置", onBack = onBack, wide = isWideWindow(), modifier = Modifier.testTag("theme_screen")) {
        item(key = "appearance") {
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item {
                        OverlayDropdownPreference(
                            items = ThemeMode.entries.map { it.label },
                            selectedIndex = state.themeMode.orDefaultFor(state.themeStyle).ordinal,
                            title = "外观模式",
                            modifier = Modifier.testTag("theme_mode"),
                            onSelectedIndexChange = { model.setThemeMode(ThemeMode.entries[it]) },
                        )
                    }
                    item {
                        OverlayDropdownPreference(
                            items = NavBarStyle.entries.map { it.label },
                            selectedIndex = state.navBarStyle.ordinal,
                            title = "底栏样式",
                            modifier = Modifier.testTag("settings_navbar"),
                            onSelectedIndexChange = { model.setNavBarStyle(NavBarStyle.entries[it]) },
                        )
                    }
                    item { DisplayModeSetting() }
                    item {
                        OverlayDropdownPreference(
                            items = AppThemeStyle.entries.map { it.label },
                            selectedIndex = state.themeStyle.ordinal,
                            title = "页面布局",
                            modifier = Modifier.testTag("settings_theme_style"),
                            onSelectedIndexChange = { model.setThemeStyle(AppThemeStyle.entries[it]) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DisplayModeSetting() {
    val context = LocalContext.current
    var mode by remember(context) { mutableStateOf(TvMode.read(context)) }
    OverlayDropdownPreference(
        items = DisplayMode.entries.map { it.label },
        selectedIndex = mode.ordinal,
        title = "界面模式",
        modifier = Modifier.testTag("settings_display_mode"),
        summary = "自动识别电视与机顶盒",
        onSelectedIndexChange = { index ->
            val option = DisplayMode.entries[index]
            if (option != mode) {
                mode = option
                val activity = context.findActivity()
                if (activity != null) TvMode.applySelectionFromPhone(activity, option)
                else TvMode.write(context, option)
            }
        },
    )
}

@Composable
internal fun PlaybackSettingsScreen(state: HongguoUiState, model: HongguoViewModel, onBack: () -> Unit) {
    val navClearance = LocalNavClearance.current
    CouiPageScaffold(
        title = "播放设置",
        onBack = onBack,
        wide = isWideWindow(),
        modifier = Modifier.testTag("playback_screen"),
    ) { scope ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(scope.contentPadding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 28.dp + navClearance),
        ) {
            PreferenceCategory(title = "播放")
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item {
                        SettingSwitch(
                            title = "自动连播下一集",
                            subtitle = "本集结束后自动切集",
                            checked = state.autoPlayNext,
                            tag = "settings_autoplay",
                            onChange = model::setAutoPlayNext,
                        )
                    }
                    item {
                        SettingSwitch(
                            title = "下一集预加载",
                            subtitle = "关闭可节省流量",
                            checked = state.preloadNext,
                            tag = "settings_preload",
                            onChange = model::setPreloadNext,
                        )
                    }
                    item {
                        SettingSwitch(
                            title = "自动进入画中画",
                            subtitle = "返回桌面时继续播放",
                            checked = state.autoPictureInPicture,
                            tag = "settings_auto_pip",
                            onChange = model::setAutoPictureInPicture,
                        )
                    }
                    item {
                        OverlayDropdownPreference(
                            items = PlaybackQualities.map(::playbackQualityLabel),
                            selectedIndex = PlaybackQualities.indexOf(state.playbackQuality).coerceAtLeast(0),
                            title = "默认播放清晰度",
                            modifier = Modifier.testTag("settings_quality"),
                            summary = "所选档位不可用时自动匹配",
                            onSelectedIndexChange = { model.setDefaultPlaybackQuality(PlaybackQualities[it]) },
                        )
                    }
                    item {
                        OverlayDropdownPreference(
                            items = PlaybackSpeeds.map(::playbackSpeedLabel),
                            selectedIndex = PlaybackSpeeds.indexOf(state.playbackSpeed).coerceAtLeast(0),
                            title = "默认播放倍速",
                            modifier = Modifier.testTag("settings_speed"),
                            onSelectedIndexChange = { model.setPlaybackSpeed(PlaybackSpeeds[it]) },
                        )
                    }
                }
            }
            PreferenceCategory(title = "弹幕")
            Card(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
                CardListGroup {
                    item {
                        SettingSwitch(
                            title = "默认开启官方弹幕",
                            subtitle = "显示样式可在播放页调整",
                            checked = state.danmaku.enabled,
                            tag = "settings_danmaku",
                            onChange = model::setDanmakuEnabled,
                        )
                    }
                }
            }
            PreferenceCategory(title = "横屏手势")
            Card(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp)
                    .testTag("settings_gestures_card"),
            ) {
                CardListGroup {
                    item {
                        OverlayDropdownPreference(
                            items = LandscapeVerticalGesture.entries.map { it.label },
                            selectedIndex = state.playerGestures.leftVertical.ordinal,
                            title = "左侧上下滑动",
                            modifier = Modifier.testTag("settings_gesture_left"),
                            onSelectedIndexChange = { model.setLandscapeLeftGesture(LandscapeVerticalGesture.entries[it]) },
                        )
                    }
                    item {
                        OverlayDropdownPreference(
                            items = LandscapeVerticalGesture.entries.map { it.label },
                            selectedIndex = state.playerGestures.rightVertical.ordinal,
                            title = "右侧上下滑动",
                            modifier = Modifier.testTag("settings_gesture_right"),
                            onSelectedIndexChange = { model.setLandscapeRightGesture(LandscapeVerticalGesture.entries[it]) },
                        )
                    }
                    item {
                        OverlayDropdownPreference(
                            items = LandscapeHorizontalGesture.entries.map { it.label },
                            selectedIndex = state.playerGestures.horizontal.ordinal,
                            title = "左右滑动",
                            modifier = Modifier.testTag("settings_gesture_horizontal"),
                            onSelectedIndexChange = { model.setLandscapeHorizontalGesture(LandscapeHorizontalGesture.entries[it]) },
                        )
                    }
                }
            }
        }
    }
}

/** 存储设置: 实时展示视频/封面/更新包缓存占用并支持单项与一键清理. */
@Composable
internal fun StorageSettingsScreen(
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf(CacheSnapshot()) }
    var loading by remember { mutableStateOf(true) }
    var clearing by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        snapshot = CacheStorage.measure(context)
        loading = false
    }

    fun clearSingle(category: CacheCategory, label: String) {
        if (clearing) return
        if (category == CacheCategory.UPDATES && updateState.downloading) {
            feedback = "更新包正在下载中，暂不可清理"
            return
        }
        val before = when (category) {
            CacheCategory.MEDIA -> snapshot.mediaBytes
            CacheCategory.IMAGE -> snapshot.imageBytes
            CacheCategory.UPDATES -> snapshot.updatesBytes
        }
        if (before <= 0L) return
        clearing = true
        scope.launch {
            snapshot = CacheStorage.clear(context, category, allowUpdatesCleanup = !updateState.downloading)
            if (category == CacheCategory.UPDATES && !updateState.downloading) {
                updateModel.clearDownloadedFile()
            }
            feedback = "已清理$label（释放 ${CacheStorage.formatBytes(before)}）"
            clearing = false
        }
    }

    fun clearAll() {
        if (clearing || snapshot.totalBytes <= 0L) return
        val before = snapshot.totalBytes
        clearing = true
        scope.launch {
            val allowUpdates = !updateState.downloading
            snapshot = CacheStorage.clearAll(context, allowUpdatesCleanup = allowUpdates)
            if (allowUpdates) updateModel.clearDownloadedFile()
            val freed = (before - snapshot.totalBytes).coerceAtLeast(0L)
            feedback = if (allowUpdates) "已清理全部缓存（释放 ${CacheStorage.formatBytes(freed)}）"
            else "已清理视频与图片缓存，正在下载的更新包已跳过"
            clearing = false
        }
    }

    val navClearance = LocalNavClearance.current
    CouiPageScaffold(
        title = "存储设置",
        onBack = onBack,
        wide = isWideWindow(),
        modifier = Modifier.testTag("storage_screen"),
    ) { scope ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(scope.contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp + navClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PreferenceCategory(title = "缓存占用")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("当前缓存占用", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                        Text(
                            text = if (loading) "计算中…" else CacheStorage.formatBytes(snapshot.totalBytes),
                            color = COUITheme.colorScheme.labelPrimary,
                            style = COUITheme.textStyles.headlineL,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Surface(shape = CircleShape, color = COUITheme.colorScheme.container4) {
                        Text(
                            text = if (snapshot.totalBytes > 0L) "均可安全清理" else "空间整洁",
                            color = COUITheme.colorScheme.labelSecondary,
                            style = COUITheme.textStyles.bodyXS,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                // 3-segment proportional bar
                val total = snapshot.totalBytes.coerceAtLeast(1L).toFloat()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(COUITheme.colorScheme.container4),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (snapshot.mediaBytes > 0L) {
                        Box(
                            Modifier
                                .weight((snapshot.mediaBytes / total).coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(COUITheme.colorScheme.primary),
                        )
                    }
                    if (snapshot.imageBytes > 0L) {
                        Box(
                            Modifier
                                .weight((snapshot.imageBytes / total).coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(COUITheme.colorScheme.tips),
                        )
                    }
                    if (snapshot.updatesBytes > 0L) {
                        Box(
                            Modifier
                                .weight((snapshot.updatesBytes / total).coerceAtLeast(0.03f))
                                .fillMaxHeight()
                                .background(COUITheme.colorScheme.success),
                        )
                    }
                }

                // Legend
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    CacheLegendDot("视频", CacheStorage.formatBytes(snapshot.mediaBytes), COUITheme.colorScheme.primary)
                    CacheLegendDot("图片", CacheStorage.formatBytes(snapshot.imageBytes), COUITheme.colorScheme.tips)
                    CacheLegendDot("安装包", CacheStorage.formatBytes(snapshot.updatesBytes), COUITheme.colorScheme.success)
                }

                val canClearAll = !loading && !clearing && snapshot.totalBytes > 0L
                Button(
                    onClick = ::clearAll,
                    enabled = canClearAll,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("storage_clear_all"),
                    minHeight = 44.dp,
                    colors = ButtonDefaults.buttonColorsPrimary(color = COUITheme.colorScheme.primary, contentColor = COUITheme.colorScheme.onPrimary),
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
                ) {
                    if (clearing) {
                        CircularProgressIndicator(
                            Modifier.size(16.dp), strokeWidth = 2.dp,
                            colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.labelSecondary),
                        )
                    } else {
                        Icon(
                            COUIIcons.Delete,
                            null,
                            Modifier.size(17.dp),
                            tint = if (canClearAll) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.labelSecondary,
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = when {
                            clearing -> "正在清理缓存…"
                            canClearAll -> "一键清理全部缓存（${CacheStorage.formatBytes(snapshot.totalBytes)}）"
                            else -> "缓存已清空"
                        },
                        color = if (canClearAll) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.labelSecondary,
                        style = COUITheme.textStyles.bodyM,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                feedback?.let { message ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = COUITheme.colorScheme.success.copy(alpha = 0.12f),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Icon(COUIIcons.Ok, null, Modifier.size(16.dp), tint = COUITheme.colorScheme.success)
                            Text(message, color = COUITheme.colorScheme.success, style = COUITheme.textStyles.bodyXS, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
        PreferenceCategory(title = "分项清理")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            CardListGroup {
                item {
                    CacheItemRow(
                        title = "视频播放缓存",
                        subtitle = "剧集分段缓冲与预加载文件",
                        bytes = snapshot.mediaBytes,
                        dotColor = COUITheme.colorScheme.primary,
                        enabled = !loading && !clearing && snapshot.mediaBytes > 0L,
                        tag = "storage_clear_media",
                        onClear = { clearSingle(CacheCategory.MEDIA, "视频播放缓存") },
                    )
                }
                item {
                    CacheItemRow(
                        title = "封面图片缓存",
                        subtitle = "首页、榜单与收藏剧集封面",
                        bytes = snapshot.imageBytes,
                        dotColor = COUITheme.colorScheme.tips,
                        enabled = !loading && !clearing && snapshot.imageBytes > 0L,
                        tag = "storage_clear_image",
                        onClear = { clearSingle(CacheCategory.IMAGE, "封面图片缓存") },
                    )
                }
                item {
                    CacheItemRow(
                        title = "更新安装包",
                        subtitle = if (updateState.downloading) "正在下载更新包，暂不可清理" else "已下载待安装或残留的 APK",
                        bytes = snapshot.updatesBytes,
                        dotColor = COUITheme.colorScheme.success,
                        enabled = !loading && !clearing && !updateState.downloading && snapshot.updatesBytes > 0L,
                        tag = "storage_clear_updates",
                        onClear = { clearSingle(CacheCategory.UPDATES, "更新安装包") },
                    )
                }
            }
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            cornerRadius = 18.dp,
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    COUIIcons.Ok,
                    null,
                    Modifier.padding(top = 1.dp).size(16.dp),
                    tint = COUITheme.colorScheme.success,
                )
                Text(
                    text = "清理缓存仅删除临时播放与图片文件，不会移除登录状态、收藏与观看记录。",
                    color = COUITheme.colorScheme.labelSecondary,
                    style = COUITheme.textStyles.bodyXS,
                )
            }
        }
    }
    }
}

@Composable
private fun CacheLegendDot(label: String, size: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Box(Modifier.size(7.dp).clip(CircleShape).background(color))
        Text("$label $size", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
    }
}

@Composable
private fun CacheItemRow(
    title: String,
    subtitle: String,
    bytes: Long,
    dotColor: Color,
    enabled: Boolean,
    tag: String,
    onClear: () -> Unit,
) {
    BasicComponent(
        title = title,
        summary = subtitle,
        startAction = {
            Box(Modifier.size(8.dp).clip(CircleShape).background(dotColor))
        },
        endActions = {
            Text(CacheStorage.formatBytes(bytes), color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
            Spacer(Modifier.width(8.dp))
            Button(
                onClick = onClear,
                enabled = enabled,
                modifier = Modifier.testTag(tag),
                minWidth = 0.dp,
                minHeight = 28.dp,
                cornerRadius = 14.dp,
                colors = ButtonDefaults.buttonColors(color = COUITheme.colorScheme.container4, contentColor = COUITheme.colorScheme.labelPrimary),
                insideMargin = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(
                    text = if (bytes > 0L) "清理" else "已清",
                    style = COUITheme.textStyles.bodyXS,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
    )
}

/** 关于软件: 品牌版本卡 + 检查更新 / 启动查新 / 更新线路 + 开源许可. */
@Composable
internal fun AboutSoftwareScreen(
    updateState: UpdateUiState,
    updateModel: UpdateViewModel,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val navClearance = LocalNavClearance.current
    val update = updateState.update

    CouiPageScaffold(
        title = "关于软件",
        onBack = onBack,
        wide = isWideWindow(),
        modifier = Modifier.testTag("about_screen"),
    ) { scope ->
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(scope.contentPadding)
            .verticalScroll(rememberScrollState())
            .padding(bottom = 28.dp + navClearance),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(54.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(COUITheme.colorScheme.container4),
                    contentAlignment = Alignment.Center,
                ) {
                    Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(34.dp))
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("红果独立版", color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.headlineS, fontWeight = FontWeight.Bold)
                    Text(
                        text = "Android ${BuildConfig.VERSION_NAME}（Build ${BuildConfig.VERSION_CODE}）",
                        color = COUITheme.colorScheme.labelSecondary,
                        style = COUITheme.textStyles.bodyXS,
                    )
                }
            }
        }
        PreferenceCategory(title = "更新")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            CardListGroup {
                item {
                    ArrowPreference(
                        title = "检查更新",
                        summary = when {
                            updateState.downloading -> "正在后台下载，完成后自动安装"
                            updateState.downloadedFile != null && update != null -> "更新已校验，可安装"
                            updateState.checking -> "正在检查新版本…"
                            update != null -> "发现新版 v${update.versionName}"
                            else -> "检查是否有新版本"
                        },
                        modifier = Modifier.testTag("update_check"),
                        startAction = {
                            Icon(COUIIcons.Update, null, Modifier.size(24.dp), tint = COUITheme.colorScheme.primary)
                        },
                        endActions = {
                            val badge = updateStatusBadge(updateState)
                            if (updateState.checking) {
                                CircularProgressIndicator(
                                    Modifier.size(18.dp), strokeWidth = 2.dp,
                                    colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.primaryText),
                                )
                            } else if (badge != null) {
                                Surface(shape = CircleShape, color = COUITheme.colorScheme.containerRed) {
                                    Text(
                                        text = badge,
                                        color = COUITheme.colorScheme.primaryText,
                                        style = COUITheme.textStyles.caption,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    )
                                }
                            }
                        },
                        onClick = updateModel::checkForUpdates,
                    )
                }
                item {
                    SettingSwitch(
                        title = "启动时检查更新",
                        subtitle = "发现新版本时提醒",
                        checked = updateState.automaticChecksEnabled,
                        tag = "settings_auto_update",
                        onChange = updateModel::setAutomaticChecksEnabled,
                    )
                }
                item {
                    OverlayDropdownPreference(
                        items = UpdateSource.entries.map { it.label },
                        selectedIndex = updateState.source.ordinal,
                        title = "更新线路",
                        modifier = Modifier.testTag("about_update_source"),
                        enabled = !updateState.downloading,
                        onSelectedIndexChange = { updateModel.selectSource(UpdateSource.entries[it]) },
                    )
                }
            }
        }
        PreferenceCategory(title = "开源")
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
        ) {
            CardListGroup {
                item {
                    BasicComponent(
                        title = "开源项目与发布页",
                        endActions = {
                            Text(BuildConfig.UPDATE_REPOSITORY, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                        },
                        onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/${BuildConfig.UPDATE_REPOSITORY}")),
                                )
                            }
                        },
                    )
                }
                item {
                    BasicComponent(
                        title = "开源许可",
                        endActions = {
                            Text("GPL-3.0-only", color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.bodyXS)
                        },
                    )
                }
            }
        }
    }
    }
}

@Composable
internal fun SettingSwitch(
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SwitchPreference(
        checked = checked,
        onCheckedChange = onChange,
        title = title,
        summary = subtitle,
        modifier = Modifier.testTag(tag),
        enabled = enabled,
    )
}

/** Account avatar over its placeholder; the placeholder stays while loading, without an avatar, or when the image fails. */
@Composable
internal fun AccountAvatarImage(url: String?) {
    if (url.isNullOrBlank()) return
    AsyncImage(
        model = ImageRequest.Builder(LocalContext.current).data(url).crossfade(true).build(),
        contentDescription = "账号头像",
        contentScale = ContentScale.Crop,
        modifier = Modifier.fillMaxSize(),
    )
}
