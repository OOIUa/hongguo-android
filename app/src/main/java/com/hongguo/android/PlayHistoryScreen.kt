package com.hongguo.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import com.hongguo.android.ui.coui.CouiScreenHost
import com.hongguo.android.ui.coui.topBarColor
import com.hongguo.android.ui.coui.topBarGlow
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.TextButton
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic

/**
 * 观看历史页（phase9 结构）：[CouiScreenHost] + 固定小顶栏，
 * 返回在顶栏导航位，管理 / 清空在顶栏 actions。
 */
@Composable
internal fun PlayHistoryScreen(state: HongguoUiState, model: HongguoViewModel) {
    var managing by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    val scrollBehavior = COUIScrollBehavior()
    CouiScreenHost(
        modifier = Modifier.fillMaxSize().testTag("play_history_screen"),
        topBar = {
            SmallTopAppBar(
                title = "观看历史",
                color = topBarColor(),
                navigationIcon = {
                    IconButton(onClick = model::closeMyLibrary, modifier = Modifier.testTag("play_history_back")) {
                        Icon(COUIIcons.Back, "返回", tint = COUITheme.colorScheme.labelPrimary)
                    }
                },
                actions = {
                    if (state.history.isNotEmpty()) {
                        if (managing) TextButton("清空", onClick = { confirmClear = true }, modifier = Modifier.testTag("clear_history"))
                        TextButton(if (managing) "完成" else "管理", onClick = { managing = !managing },
                            modifier = Modifier.testTag("library_manage"))
                    }
                },
                scrollBehavior = scrollBehavior,
                glow = topBarGlow(scrollBehavior),
            )
        },
    ) { hostPadding ->
        Column(Modifier.fillMaxSize().padding(hostPadding)) {
            LocalLibraryList(state.history, true, managing, model,
                Modifier.fillMaxWidth().weight(1f)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .overScrollVertical().scrollEndHaptic(),
                state.libraryError ?: state.historyError)
            // 放在 CouiScreenHost 内容里才能拿到页面 backdrop 做模糊。
            if (confirmClear) LocalClearDialog(true, model) { confirmClear = false }
        }
    }
}

/** 我的收藏 opened from 我的: unified favorites list across device and signed-in account. */
@Composable
internal fun LocalFavoritesScreen(state: HongguoUiState, model: HongguoViewModel) {
    var managing by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    val entries = state.chaseFavorites.map { it.entry }
    val canClear = state.historyOwnerId == null && state.favorites.isNotEmpty()
    val scrollBehavior = COUIScrollBehavior()
    CouiScreenHost(
        modifier = Modifier.fillMaxSize().testTag("local_favorites_screen"),
        topBar = {
            SmallTopAppBar(
                title = "我的收藏",
                color = topBarColor(),
                navigationIcon = {
                    IconButton(onClick = model::closeMyLibrary, modifier = Modifier.testTag("local_favorites_back")) {
                        Icon(COUIIcons.Back, "返回", tint = COUITheme.colorScheme.labelPrimary)
                    }
                },
                actions = {
                    if (entries.isNotEmpty()) {
                        if (managing && canClear) TextButton("清空", onClick = { confirmClear = true }, modifier = Modifier.testTag("clear_favorites"))
                        TextButton(if (managing) "完成" else "管理", onClick = { managing = !managing },
                            modifier = Modifier.testTag("library_manage"))
                    }
                },
                scrollBehavior = scrollBehavior,
                glow = topBarGlow(scrollBehavior),
            )
        },
    ) { hostPadding ->
        Column(Modifier.fillMaxSize().padding(hostPadding)) {
            LocalLibraryList(entries, false, managing, model,
                Modifier.fillMaxWidth().weight(1f)
                    .nestedScroll(scrollBehavior.nestedScrollConnection)
                    .overScrollVertical().scrollEndHaptic(),
                state.libraryError ?: state.chaseFavoritesError)
            // 放在 CouiScreenHost 内容里才能拿到页面 backdrop 做模糊。
            if (confirmClear && canClear) LocalClearDialog(false, model) { confirmClear = false }
        }
    }
}
