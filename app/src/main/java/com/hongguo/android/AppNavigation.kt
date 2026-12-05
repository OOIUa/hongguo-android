package com.hongguo.android

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.LiveTv
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Favorites
import io.github.suqi8.coui.kmp.icon.extended.FavoritesFill
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import java.util.Locale

@Composable
internal fun AppNavigation(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier,
                           style: AppThemeStyle = AppThemeStyle.WARM, backdrop: GlassBackdrop? = null,
                           vertical: Boolean = false, overVideo: Boolean = false,
                           useGlass: Boolean = false) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val active = when (selected) {
        AppTab.HISTORY -> AppTab.FAVORITES
        AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE, AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS, AppTab.STORAGE_SETTINGS, AppTab.ABOUT, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES -> AppTab.MINE
        else -> selected
    }
    val tabs = navTabs(style)
    // Only the explicit glass setting records and samples the page.
    if (backdrop != null && useGlass && isLiquidGlassShaderAvailable()) {
        LiquidGlassNavigationBar(active, onSelect, tabs, style, backdrop, modifier, vertical, overVideo)
        return
    }
    // phase9 的做法：经典底栏也是 COUI 的悬浮导航胶囊（FloatingNavigationBar），而不是自绘的
    // Surface + 分隔线 + 横向拖拽。滑动切 tab 的手势由组件自己驱动（slide-to-select），
    // 点选时同样先收起键盘、清除焦点。FloatingNavigationBar 没有竖排模式，
    // vertical 只在液态玻璃路径（backdrop != null）里有意义。
    fun select(tab: AppTab) {
        keyboard?.hide()
        focus.clearFocus()
        onSelect(tab)
    }
    FloatingNavigationBar(modifier = modifier) {
        tabs.forEach { item ->
            val isSelected = active == item.tab
            FloatingNavigationBarItem(
                selected = isSelected,
                onClick = { select(item.tab) },
                icon = if (isSelected) item.selectedIcon else item.icon,
                label = item.label,
                modifier = Modifier.testTag("nav_${item.tab.name.lowercase(Locale.ROOT)}"),
            )
        }
    }
}

/**
 * Same four destinations in every theme; labels, icons and the selection mark differ per layout.
 *
 * 图标：首页用 COUIIcons.Home；沉浸的“追剧”用 COUIIcons.Favorites/FavoritesFill，
 * 卡片/暖色的“片单”用 COUIIcons.Playlist。COUI 里没有对应的图标，所以
 * 发现（Explore）、剧场（LiveTv）、我的（Person）仍用 Material 图标，见移植报告。
 */
internal fun navTabs(style: AppThemeStyle): List<AppNavTab> = when (style) {
    AppThemeStyle.IMMERSIVE -> listOf(
        AppNavTab(AppTab.HOME, "首页", AppIcons.Home, AppIcons.HomeFilled),
        AppNavTab(AppTab.CATEGORY, "发现", AppIcons.Explore, AppIcons.ExploreFilled),
        AppNavTab(AppTab.FAVORITES, "片单", AppIcons.VideoLibrary, AppIcons.VideoLibraryFilled),
        AppNavTab(AppTab.MINE, "我的", AppIcons.Person, AppIcons.PersonFilled))
    AppThemeStyle.CARDS -> listOf(
        AppNavTab(AppTab.HOME, "首页", COUIIcons.Home, COUIIcons.Home),
        AppNavTab(AppTab.CATEGORY, "发现", Icons.Outlined.Explore, Icons.Filled.Explore),
        AppNavTab(AppTab.FAVORITES, "片单", COUIIcons.Playlist, COUIIcons.Playlist),
        AppNavTab(AppTab.MINE, "我的", Icons.Outlined.PersonOutline, Icons.Filled.Person))
    AppThemeStyle.WARM -> listOf(
        AppNavTab(AppTab.HOME, "首页", COUIIcons.Home, COUIIcons.Home),
        AppNavTab(AppTab.CATEGORY, "发现", Icons.Outlined.Explore, Icons.Outlined.Explore),
        AppNavTab(AppTab.FAVORITES, "片单", COUIIcons.Playlist, COUIIcons.Playlist),
        AppNavTab(AppTab.MINE, "我的", Icons.Outlined.PersonOutline, Icons.Outlined.PersonOutline))
}

/**
 * 横屏把底部 Tab 栏竖到左侧，节省高度；交互与底部栏一致（点选，不含拖动切换）。
 * 只在 `showNav && !floatingNav` 的宽屏页面出现，其余情况仍走底栏。
 * COUI 的 NavigationRail 接管布局与选中态：原来自绘的 Surface + Column、
 * 颜色动画与 testTag 语义保留，点选时同样先收起键盘、清除焦点。
 */
@Composable
internal fun AppNavigationRail(selected: AppTab, onSelect: (AppTab) -> Unit, style: AppThemeStyle,
                               modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val tabs = navTabs(style)
    val active = when (selected) {
        AppTab.HISTORY -> AppTab.FAVORITES
        AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE, AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS,
        AppTab.STORAGE_SETTINGS, AppTab.ABOUT, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES -> AppTab.MINE
        else -> selected
    }
    NavigationRail(
        modifier = modifier.fillMaxHeight(),
        color = if (style == AppThemeStyle.CARDS) COUITheme.colorScheme.cardBackground else COUITheme.colorScheme.backgroundWithCard,
        showDivider = false,
        minWidth = 84.dp,
    ) {
        tabs.forEach { item ->
            val isSelected = active == item.tab
            NavigationRailItem(
                selected = isSelected,
                onClick = {
                    keyboard?.hide()
                    focus.clearFocus()
                    onSelect(item.tab)
                },
                icon = if (isSelected) item.selectedIcon else item.icon,
                label = item.label,
                modifier = Modifier.testTag("nav_rail_${item.tab.name.lowercase(Locale.ROOT)}"),
            )
        }
    }
}

internal data class AppNavTab(val tab: AppTab, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)
