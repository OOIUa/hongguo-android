// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.SoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.hongguo.android.*
import com.hongguo.android.R
import kotlinx.coroutines.flow.first

private val keyRows = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".chunked(6)

@Composable
private fun rememberPinyinSyllables(): Map<String, String> {
    val resources = LocalResources.current
    return remember(resources) {
        resources.openRawResource(R.raw.tv_pinyin).bufferedReader().useLines { lines ->
            lines.associate { it.substringBefore(' ') to it.substringAfter(' ') }
        }
    }
}

/**
 * TV-native non-modal 3-column search workspace:
 * - Left: persistent 6x6 remote keyboard + inline pinyin candidate strip (no blocking IME popup)
 * - Middle: live search suggestions or recent search history (with one-click clear)
 * - Right: 3-column poster results (or recommended dramas before searching)
 */
@Composable
internal fun TvSearchWorkspace(
    state: HongguoUiState,
    model: HongguoViewModel,
    entry: FocusRequester,
    focusRail: (() -> Unit)?,
) {
    val resultFocus = remember { FocusRequester() }
    val firstKeyFocus = remember { FocusRequester() }
    var moveToResults by remember { mutableStateOf(false) }
    var showSystemIme by remember { mutableStateOf(false) }
    val imeFocus = remember { FocusRequester() }
    val syllables = rememberPinyinSyllables()

    // Track local query edits immediately so rapid D-pad presses never drop letters between VM snapshots.
    var localQuery by remember { mutableStateOf(state.query) }
    LaunchedEffect(state.query) {
        if (state.query != localQuery) localQuery = state.query
    }

    fun editQuery(next: String) {
        localQuery = next
        model.updateQuery(next)
    }

    fun submitSearch() {
        if (localQuery.isBlank()) return
        moveToResults = true
        model.search()
    }

    fun pickTerm(value: String) {
        localQuery = value
        moveToResults = true
        model.pickSuggestion(value)
    }

    val suffix = localQuery.takeLastWhile { it in 'A'..'Z' || it in 'a'..'z' }.lowercase()
    val candidates = syllables[suffix].orEmpty()

    Column(
        modifier = Modifier.fillMaxSize().testTag("tv_search"),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("搜索", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Text(
                "左侧遥控器键盘输拼音选字，右侧实时浏览结果",
                color = TvPalette.Muted,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TvButton(
                label = if (showSystemIme) "收起系统键盘" else "系统键盘",
                onClick = { showSystemIme = !showSystemIme },
                compact = true,
            )
        }

        if (showSystemIme) {
            TvSearchInput(
                query = localQuery,
                onQueryChange = ::editQuery,
                onSubmit = {
                    showSystemIme = false
                    submitSearch()
                },
                entry = imeFocus,
                searching = state.searching,
                onCancel = model::cancelSearch,
                suggestions = state.suggestions,
                onSuggestion = {
                    showSystemIme = false
                    pickTerm(it)
                },
            )
            LaunchedEffect(Unit) {
                withFrameNanos { }
                runCatching { imeFocus.requestFocus() }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Left Column: Persistent Remote Keyboard + Inline Pinyin Picker
            Column(
                modifier = Modifier
                    .weight(1.08f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvPalette.Surface)
                    .border(1.dp, TvPalette.Line, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Live query display bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(TvPalette.SurfaceElevated)
                        .border(1.dp, Color(0x28FFFFFF), RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(AppIcons.Search, null, Modifier.size(16.dp), tint = TvPalette.Peach)
                    Text(
                        text = localQuery.ifEmpty { "输入拼音或剧名首字母…" },
                        color = if (localQuery.isEmpty()) TvPalette.Dim else Color.White,
                        fontSize = 15.5.sp,
                        fontWeight = if (localQuery.isEmpty()) FontWeight.Normal else FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                        modifier = Modifier.weight(1f),
                    )
                }

                // 6x6 Alphabet + Number grid
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    keyRows.forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            row.forEachIndexed { colIdx, letter ->
                                val isEntry = letter == 'A'
                                val leftEdge = colIdx == 0 && focusRail != null
                                TvButton(
                                    label = letter.toString(),
                                    onClick = { if (localQuery.length < 200) editQuery(localQuery + letter) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .then(if (isEntry) Modifier.focusRequester(entry).focusRequester(firstKeyFocus) else Modifier)
                                        .onPreviewKeyEvent { ev ->
                                            if (leftEdge && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                                focusRail?.invoke(); true
                                            } else false
                                        }
                                        .testTag("tv_key_$letter"),
                                    compact = true,
                                )
                            }
                        }
                    }

                    // Bottom action row: Delete, Clear, Search / Cancel
                    Row(
                        modifier = Modifier.fillMaxWidth().height(38.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TvButton(
                            label = "删除",
                            onClick = {
                                if (localQuery.isNotEmpty()) {
                                    editQuery(localQuery.take(localQuery.offsetByCodePoints(localQuery.length, -1)))
                                }
                            },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .onPreviewKeyEvent { ev ->
                                    if (focusRail != null && ev.type == KeyEventType.KeyDown && ev.key == Key.DirectionLeft) {
                                        focusRail(); true
                                    } else false
                                }
                                .testTag("tv_key_delete"),
                            compact = true,
                        )
                        TvButton(
                            label = "清空",
                            onClick = { editQuery("") },
                            modifier = Modifier.weight(1f).fillMaxHeight().testTag("tv_key_clear"),
                            compact = true,
                        )
                        if (state.searching) {
                            TvButton(
                                label = "取消",
                                onClick = model::cancelSearch,
                                modifier = Modifier.weight(1.2f).fillMaxHeight(),
                                danger = true,
                                compact = true,
                            )
                        } else {
                            TvButton(
                                label = "搜索",
                                onClick = ::submitSearch,
                                modifier = Modifier.weight(1.2f).fillMaxHeight().testTag("tv_key_search"),
                                primary = true,
                                enabled = localQuery.isNotBlank(),
                                compact = true,
                            )
                        }
                    }
                }

                // Inline Pinyin Candidate Strip (always visible below keyboard, zero modal overlay!)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color(0x28000000))
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Text(
                        text = if (candidates.isNotEmpty()) "拼音选字 · ${suffix.uppercase()}（按 ↓ 选字）" else "拼音选字：输入如 HONG 选「红」，V 代替 ü",
                        color = if (candidates.isNotEmpty()) TvPalette.Peach else TvPalette.Muted,
                        fontSize = 12.sp,
                        fontWeight = if (candidates.isNotEmpty()) FontWeight.SemiBold else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (candidates.isNotEmpty()) {
                        key(suffix) {
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                contentPadding = PaddingValues(vertical = 2.dp),
                                modifier = Modifier.fillMaxWidth().height(38.dp),
                            ) {
                                items(candidates.length) { idx ->
                                    val word = candidates[idx].toString()
                                    TvButton(
                                        label = word,
                                        onClick = {
                                            editQuery(localQuery.dropLast(suffix.length) + word)
                                            runCatching { firstKeyFocus.requestFocus() }
                                        },
                                        modifier = Modifier.widthIn(min = 42.dp).testTag("tv_char_$word"),
                                        compact = true,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Middle Column: Live Suggestions or Search History
            val showingSuggestions = localQuery.isNotBlank() && state.suggestions.isNotEmpty()
            val middleItems = if (showingSuggestions) state.suggestions else state.searchHistory
            Column(
                modifier = Modifier
                    .weight(0.78f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(14.dp))
                    .background(TvPalette.Surface)
                    .border(1.dp, TvPalette.Line, RoundedCornerShape(14.dp))
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = if (showingSuggestions) "搜索建议" else "最近搜索",
                        color = Color.White,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    if (!showingSuggestions && state.searchHistory.isNotEmpty()) {
                        TvButton(
                            label = "清空",
                            onClick = model::clearSearchHistory,
                            compact = true,
                        )
                    }
                }
                if (middleItems.isEmpty()) {
                    Text(
                        text = if (localQuery.isNotBlank()) "点击「搜索」查看结果" else "搜过的剧名会保存在这里，下次一键直达。",
                        color = TvPalette.Muted,
                        fontSize = 13.sp,
                        lineHeight = 20.sp,
                    )
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        contentPadding = PaddingValues(2.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        items(middleItems, key = { it }) { term ->
                            TvButton(
                                label = term,
                                onClick = { pickTerm(term) },
                                modifier = Modifier.fillMaxWidth(),
                                compact = true,
                            )
                        }
                    }
                }
            }

            // Right Column: Search Results or Recommended Dramas
            Column(
                modifier = Modifier.weight(1.38f).fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val hasSearched = state.searchedQuery.isNotBlank() || state.searching || state.searchError != null
                Text(
                    text = if (hasSearched) {
                        if (state.results.isNotEmpty()) "搜索结果 (${state.results.size})" else "搜索结果"
                    } else {
                        "你可能喜欢"
                    },
                    color = Color.White,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (hasSearched) {
                    key(state.searchedQuery) {
                        TvCatalogGrid(
                            cards = state.results,
                            open = model::openDrama,
                            loading = state.searching || state.loadingMore,
                            error = state.searchError,
                            retry = if (state.results.isEmpty()) model::search else model::loadMore,
                            hasMore = state.hasMore,
                            more = model::loadMore,
                            empty = "没有找到相关剧集",
                            firstFocus = resultFocus,
                            columns = GridCells.Fixed(3),
                        )
                    }
                } else if (state.home.items.isNotEmpty()) {
                    TvCatalogGrid(
                        cards = state.home.items.take(12),
                        open = model::openDrama,
                        loading = false,
                        error = null,
                        retry = {},
                        hasMore = false,
                        more = {},
                        empty = "",
                        columns = GridCells.Fixed(3),
                    )
                }
            }
        }
    }

    LaunchedEffect(state.searching, state.results) {
        if (moveToResults && !state.searching) {
            if (state.results.isNotEmpty()) runCatching { resultFocus.requestFocus() }
            moveToResults = false
        }
    }
}

/* ==================== Standalone TvSearchInput (System IME + Modal Keyboard Fallback) ==================== */

@Composable
internal fun TvSearchInput(
    query: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    entry: FocusRequester,
    searching: Boolean = false,
    onCancel: () -> Unit = {},
    suggestions: List<String> = emptyList(),
    onSuggestion: (String) -> Unit = {},
    keyboard: SoftwareKeyboardController? = tvKeyboardController(),
) {
    val window = LocalWindowInfo.current
    val focusManager = LocalFocusManager.current
    val remoteButton = remember { FocusRequester() }
    var focused by remember { mutableStateOf(false) }
    var remoteOpen by remember { mutableStateOf(false) }
    var editor by remember { mutableStateOf(TextFieldValue(query, TextRange(query.length))) }
    val value = if (editor.text == query) editor else TextFieldValue(query, TextRange(query.length))

    // A TV may focus the field before its window can accept IME requests. Do this
    // once per focus gain, never on query updates or when Back hides the keyboard.
    LaunchedEffect(focused) {
        if (focused) {
            snapshotFlow { window.isWindowFocused }.first { it }
            withFrameNanos { }
            if (focused) keyboard?.show()
        }
    }

    fun openRemote() {
        keyboard?.hide()
        remoteButton.requestFocus()
        remoteOpen = true
    }

    fun requestInput() {
        if (keyboard == null) openRemote() else keyboard.show()
    }

    fun submit() {
        if (query.isBlank()) {
            requestInput()
            return
        }
        keyboard?.hide()
        remoteOpen = false
        onSubmit()
    }

    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = value,
            onValueChange = {
                editor = it
                if (it.text != query) onQueryChange(it.text)
            },
            placeholder = { Text("输入剧名或关键词") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            modifier = Modifier.weight(1f).focusRequester(entry)
                .onFocusChanged { focused = it.isFocused }
                .onPreviewKeyEvent { event ->
                    // Remotes can send a keyboard or virtual-device event instead of SOURCE_DPAD.
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val selection = value.selection
                    when (event.key) {
                        Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                            if (event.nativeKeyEvent.repeatCount == 0) {
                                if (event.key == Key.DirectionCenter) requestInput() else submit()
                            }
                            true
                        }
                        // Keyboard-style D-pad events otherwise get trapped at the edge of the text.
                        Key.DirectionRight -> selection.collapsed && selection.end == query.length && remoteButton.requestFocus()
                        Key.DirectionLeft -> selection.collapsed && selection.start == 0 && focusManager.moveFocus(FocusDirection.Left)
                        Key.DirectionDown -> focusManager.moveFocus(FocusDirection.Down)
                        else -> false
                    }
                }
                .testTag("tv_search_query"),
        )
        TvButton("遥控器键盘", ::openRemote, Modifier.focusRequester(remoteButton).testTag("tv_search_keyboard"), compact = true)
        TvButton("搜索", ::submit, enabled = query.isNotBlank(), primary = true, compact = true)
        if (searching) TvButton("取消", onCancel, danger = true, compact = true)
    }
    if (remoteOpen) {
        TvRemoteKeyboard(
            query, onQueryChange, ::submit, if (searching) emptyList() else suggestions,
            onSuggestion = { remoteOpen = false; onSuggestion(it) },
            onDismiss = { remoteOpen = false },
        )
    }
}

// Compose provides a controller even on TV boxes with no enabled input method.
@Composable
private fun tvKeyboardController(): SoftwareKeyboardController? {
    val context = LocalContext.current
    val enabled = remember(context) {
        context.getSystemService(InputMethodManager::class.java)?.enabledInputMethodList?.isNotEmpty() == true
    }
    return if (enabled) LocalSoftwareKeyboardController.current else null
}

@Composable
private fun TvRemoteKeyboard(
    initialQuery: String,
    onQueryChange: (String) -> Unit,
    onSubmit: () -> Unit,
    suggestions: List<String>,
    onSuggestion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val firstKey = remember { FocusRequester() }
    // Multiple presses can arrive before the next ViewModel snapshot reaches this dialog.
    var query by remember { mutableStateOf(initialQuery) }
    fun edit(text: String) {
        query = text
        onQueryChange(text)
    }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        BoxWithConstraints(
            Modifier.padding(12.dp).widthIn(max = 680.dp).fillMaxWidth()
                .background(TvPalette.SurfaceElevated, RoundedCornerShape(18.dp))
                .border(1.dp, TvPalette.Line, RoundedCornerShape(18.dp))
                .padding(18.dp),
        ) {
            val keyHeight = ((maxHeight - 84.dp) / 7).coerceAtMost(44.dp)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier.heightIn(min = 32.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        query.ifEmpty { "输入剧名或关键词" },
                        Modifier.weight(1f),
                        color = if (query.isEmpty()) TvPalette.Muted else Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.StartEllipsis,
                    )
                    Text("返回键收起", color = TvPalette.Muted, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        keyRows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { letter ->
                                    val focus = if (letter == 'A') Modifier.focusRequester(firstKey) else Modifier
                                    TvButton(
                                        letter.toString(),
                                        { if (query.length < 200) edit(query + letter) },
                                        Modifier.weight(1f).height(keyHeight).then(focus).testTag("tv_key_$letter"),
                                        compact = true,
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvButton(
                                "删除",
                                {
                                    if (query.isNotEmpty()) edit(query.take(query.offsetByCodePoints(query.length, -1)))
                                },
                                Modifier.weight(1f).height(keyHeight).testTag("tv_key_delete"),
                                compact = true,
                            )
                            TvButton("清空", { edit("") }, Modifier.weight(1f).height(keyHeight).testTag("tv_key_clear"), compact = true)
                            TvButton(
                                "搜索",
                                onSubmit,
                                Modifier.weight(1f).height(keyHeight).testTag("tv_key_search"),
                                primary = true,
                                selected = true,
                                enabled = query.isNotBlank(),
                                compact = true,
                            )
                        }
                    }
                    Column(
                        Modifier.weight(1f).height(keyHeight * 7 + 36.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TvKeyboardChoices(query, keyHeight, suggestions, onSuggestion) { newQuery ->
                            firstKey.requestFocus()
                            edit(newQuery)
                        }
                    }
                }
            }
        }
        LaunchedEffect(Unit) { firstKey.requestFocus() }
    }
}

@Composable
private fun TvKeyboardChoices(
    query: String,
    keyHeight: Dp,
    suggestions: List<String>,
    onSuggestion: (String) -> Unit,
    onConvert: (String) -> Unit,
) {
    val syllables = rememberPinyinSyllables()
    // Letters remain directly searchable. Only choosing a character replaces the last syllable.
    val suffix = query.takeLastWhile { it in 'A'..'Z' || it in 'a'..'z' }.lowercase()
    val candidates = syllables[suffix].orEmpty()
    if (candidates.isNotEmpty()) {
        Text("拼音选字  ·  $suffix", color = TvPalette.Peach, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        key(suffix) {
            LazyVerticalGrid(
                GridCells.Fixed(5),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                items(candidates.length) { index ->
                    val word = candidates[index].toString()
                    TvButton(
                        word,
                        { onConvert(query.dropLast(suffix.length) + word) },
                        Modifier.height(keyHeight).testTag("tv_char_$word"),
                        compact = true,
                    )
                }
            }
        }
    } else if (suggestions.isNotEmpty()) {
        Text("搜索建议", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(suggestions.size) { index ->
                val title = suggestions[index]
                TvButton(title, { onSuggestion(title) }, Modifier.fillMaxWidth(), compact = true)
            }
        }
    } else {
        Text("拼音选字", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "输入单字拼音，按右键选字，按确认键输入。用 V 代替 ü。\n\n例如，输入 HONG 选「红」，再输入 GUO 选「果」。",
            color = TvPalette.Muted,
            fontSize = 13.5.sp,
            lineHeight = 21.sp,
        )
    }
}
