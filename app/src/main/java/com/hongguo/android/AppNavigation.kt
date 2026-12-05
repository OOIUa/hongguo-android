package com.hongguo.android

import androidx.compose.foundation.layout.fillMaxHeight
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
import io.github.suqi8.coui.kmp.icon.extended.Home
import io.github.suqi8.coui.kmp.icon.extended.Playlist
import java.util.Locale

@Composable
internal fun AppNavigation(selected: AppTab, onSelect: (AppTab) -> Unit, modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    val active = when (selected) {
        AppTab.HISTORY -> AppTab.FAVORITES
        AppTab.ACCOUNT, AppTab.SETTINGS, AppTab.THEME_STYLE, AppTab.PLAYBACK_SETTINGS, AppTab.ACCOUNT_SETTINGS, AppTab.STORAGE_SETTINGS, AppTab.ABOUT, AppTab.PLAY_HISTORY, AppTab.LOCAL_FAVORITES -> AppTab.MINE
        else -> selected
    }
    fun select(tab: AppTab) {
        keyboard?.hide()
        focus.clearFocus()
        onSelect(tab)
    }
    FloatingNavigationBar(modifier = modifier) {
        appNavTabs.forEach { item ->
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

private val appNavTabs = listOf(
    AppNavTab(AppTab.HOME, "首页", COUIIcons.Home, COUIIcons.Home),
    AppNavTab(AppTab.CATEGORY, "发现", AppIcons.Explore, AppIcons.ExploreFilled),
    AppNavTab(AppTab.FAVORITES, "片单", COUIIcons.Playlist, COUIIcons.Playlist),
    AppNavTab(AppTab.MINE, "我的", AppIcons.Person, AppIcons.PersonFilled),
)

/** Wide screens use COUI's side rail with the same destinations as the floating bar. */
@Composable
internal fun AppNavigationRail(selected: AppTab, onSelect: (AppTab) -> Unit, style: AppThemeStyle,
                               modifier: Modifier = Modifier) {
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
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
        appNavTabs.forEach { item ->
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

private data class AppNavTab(val tab: AppTab, val label: String, val icon: ImageVector, val selectedIcon: ImageVector)
