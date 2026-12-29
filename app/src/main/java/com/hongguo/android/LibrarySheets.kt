package com.hongguo.android

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWorks
import com.hongguo.account.protocol.SeasonChoice
import kotlinx.coroutines.CancellationException

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryTabOrderSheet(
    current: LibraryTabOrder,
    onDismiss: () -> Unit,
    onSelect: (LibraryTabOrder) -> Unit,
) {
    var draft by remember(current) { mutableStateOf(current) }
    ModalBottomSheet(
        onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = CardSurface,
    ) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 14.dp, bottom = 14.dp)) {
            Text("频道排序", color = Ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("进入片单时默认打开第一个频道", color = Muted, fontSize = 13.sp,
                modifier = Modifier.padding(top = 4.dp, bottom = 12.dp))
            draft.tabs.forEachIndexed { index, tab ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(tab.channelLabel, Modifier.weight(1f), color = Ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    if (index == 0) Text("默认打开", color = Muted, fontSize = 12.sp)
                    for (direction in listOf(-1, 1)) {
                        val up = direction < 0
                        val enabled = index + direction in draft.tabs.indices
                        IconButton(
                            enabled = enabled,
                            onClick = { draft = draft.moved(index, index + direction) },
                            modifier = Modifier.testTag("library_move_${if (up) "up" else "down"}_${tab.name.lowercase()}"),
                        ) {
                            Icon(if (up) AppIcons.ExpandLess else AppIcons.ExpandMore,
                                (if (up) "上移" else "下移") + tab.channelLabel,
                                tint = if (enabled) Ink else Muted.copy(alpha = .35f))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
                TextButton(onClick = { onSelect(draft) }, modifier = Modifier.testTag("library_order_save")) {
                    Text("完成", color = AccentInk, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LibraryEpisodeSheet(card: DramaCard, state: HongguoUiState, model: HongguoViewModel,
                                 accountModel: AccountViewModel, onDismiss: () -> Unit) {
    var detail by remember(card.id) { mutableStateOf<DramaDetail?>(null) }
    var seasons by remember(card.id) { mutableStateOf(emptyList<SeasonChoice>()) }
    var failure by remember(card.id) { mutableStateOf<String?>(null) }
    var retry by remember(card.id) { mutableIntStateOf(0) }
    val entry = state.following.firstOrNull { it.card.id == card.id }
    LaunchedEffect(card.id, entry?.card?.episodeCount, retry) {
        failure = null
        try {
            detail = model.libraryEpisodes(card)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = readableFailure(e, "加载选集")
        }
    }
    LaunchedEffect(card.id, detail?.title) {
        val series = detail ?: return@LaunchedEffect
        model.collectRelatedWorks(series.id) { seasons = RelatedWorks.seasonChoices(series.id, series.title, it) }
    }
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = PlayerPanelColor, contentColor = Color.White,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        val series = detail
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 16.dp, end = 16.dp, bottom = 20.dp)
            .testTag("library_episode_sheet")) {
            when {
                failure != null -> {
                    Text(failure.orEmpty(), color = Color.White)
                    TextButton(onClick = { retry++ }) { Text("重试", color = Color.White) }
                }
                series == null -> CircularProgressIndicator(Modifier.align(Alignment.CenterHorizontally).size(30.dp), color = Orange)
                else -> {
                    val history = state.history.firstOrNull { it.card.id == card.id }
                    val selected = history?.let { historyResume(series.episodes, it) }?.episodePosition ?: 0
                    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
                    EpisodeChooser(series, selected, maxGridHeight = windowHeight * .48f,
                        history = history,
                        following = entry != null, followAction = { FollowSeriesControl(series, state, model) },
                        newAfter = entry?.baseline, seasons = {
                            SeasonRow(series.id, seasons, accountModel) { work ->
                                onDismiss()
                                model.playFromLibrary(work.toCard())
                            }
                        }) { index ->
                        onDismiss()
                        model.playLibraryEpisode(card, series, index)
                    }
                }
            }
        }
    }
}
