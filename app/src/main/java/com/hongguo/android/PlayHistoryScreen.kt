package com.hongguo.android

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel

@Composable
internal fun MyReservationsScreen(accountModel: AccountViewModel, model: HongguoViewModel) {
    Column(Modifier.fillMaxSize().testTag("my_reservations_screen")) {
        LocalPageHeader("我的预约", "my_reservations_back", model::closeMyLibrary)
        UpcomingScheduleList(accountModel, model::openDrama, Modifier.fillMaxWidth().weight(1f))
    }
}

@Composable
internal fun PlayHistoryScreen(state: HongguoUiState, model: HongguoViewModel) {
    var managing by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().testTag("play_history_screen")) {
        LocalPageHeader("观看历史", "play_history_back", model::closeMyLibrary, state.history.isNotEmpty(), managing,
            { managing = !managing }, { confirmClear = true }, "history")
        LocalLibraryList(state.history, true, managing, model, Modifier.fillMaxWidth().weight(1f), state.libraryError ?: state.historyError)
    }
    if (confirmClear) LocalClearDialog(true, model) { confirmClear = false }
}

/** 我的收藏 opened from 我的: unified favorites list across device and signed-in account. */
@Composable
internal fun LocalFavoritesScreen(state: HongguoUiState, model: HongguoViewModel, account: AccountState) {
    var managing by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    var confirmClear by rememberSaveable(state.historyOwnerId) { mutableStateOf(false) }
    val entries = state.chaseFavorites.map { it.entry }
    val canClear = state.historyOwnerId == null && state.favorites.isNotEmpty()
    LaunchedEffect(state.historyOwnerId) {
        model.backfillPlaceholderFavoritesIfNeeded()
    }
    Column(Modifier.fillMaxSize().testTag("local_favorites_screen")) {
        LocalPageHeader("我的收藏", "local_favorites_back", model::closeMyLibrary, entries.isNotEmpty(), managing,
            { managing = !managing }, { confirmClear = true }, "favorites", showClear = canClear,
            onRefresh = if (state.historyOwnerId != null) model::reloadLibrary else null)
        LocalLibraryList(entries, false, managing, model, Modifier.fillMaxWidth().weight(1f),
            state.libraryError ?: state.chaseFavoritesError, account)
    }
    if (confirmClear) LocalClearDialog(false, model) { confirmClear = false }
}

@Composable
private fun LocalPageHeader(title: String, backTag: String, onBack: () -> Unit, hasEntries: Boolean = false, managing: Boolean = false,
                            onManage: () -> Unit = {}, onClear: () -> Unit = {}, kind: String = "", showClear: Boolean = true,
                            onRefresh: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 12.dp, top = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack, modifier = Modifier.testTag(backTag)) {
            Icon(AppIcons.ArrowBack, "返回", tint = Ink)
        }
        Text(title, color = Ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        if (onRefresh != null) {
            IconButton(onClick = onRefresh, modifier = Modifier.testTag("refresh_$kind")) {
                Icon(AppIcons.Refresh, "刷新收藏", tint = Muted)
            }
        }
        if (hasEntries) {
            if (managing && showClear) TextButton(onClick = onClear, modifier = Modifier.testTag("clear_$kind")) { Text("清空") }
            TextButton(onClick = onManage, modifier = Modifier.testTag("library_manage")) { Text(if (managing) "完成" else "管理", color = Muted) }
        }
    }
}
