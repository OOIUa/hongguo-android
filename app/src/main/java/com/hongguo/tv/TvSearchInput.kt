// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import android.view.inputmethod.InputMethodManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.hongguo.android.R
import kotlinx.coroutines.flow.first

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
        TvButton("遥控器键盘", ::openRemote, Modifier.focusRequester(remoteButton).testTag("tv_search_keyboard"))
        TvButton("搜索", ::submit, enabled = query.isNotBlank())
        if (searching) TvButton("取消", onCancel)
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

private val keyRows = "ABCDEFGHIJKLMNOPQRSTUVWXYZ1234567890".chunked(6)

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
        BoxWithConstraints(Modifier.padding(12.dp).widthIn(max = 680.dp).fillMaxWidth()
            .background(Color(0xFF201E22), RoundedCornerShape(18.dp)).padding(18.dp)) {
            val keyHeight = ((maxHeight - 84.dp) / 7).coerceAtMost(44.dp)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(query.ifEmpty { "输入剧名或关键词" }, Modifier.weight(1f),
                        color = if (query.isEmpty()) Color.LightGray else Color.White,
                        fontSize = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.StartEllipsis)
                    Text("返回键收起", color = Color.LightGray, fontSize = 13.sp)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    Column(Modifier.weight(1.1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        keyRows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                row.forEach { letter ->
                                    val focus = if (letter == 'A') Modifier.focusRequester(firstKey) else Modifier
                                    TvButton(letter.toString(), { if (query.length < 200) edit(query + letter) },
                                        Modifier.weight(1f).height(keyHeight).then(focus).testTag("tv_key_$letter"))
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TvButton("删除", {
                                if (query.isNotEmpty()) edit(query.take(query.offsetByCodePoints(query.length, -1)))
                            }, Modifier.weight(1f).height(keyHeight).testTag("tv_key_delete"))
                            TvButton("清空", { edit("") }, Modifier.weight(1f).height(keyHeight).testTag("tv_key_clear"))
                            TvButton("搜索", onSubmit, Modifier.weight(1f).height(keyHeight).testTag("tv_key_search"),
                                selected = true, enabled = query.isNotBlank())
                        }
                    }
                    Column(Modifier.weight(1f).height(keyHeight * 7 + 36.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)) {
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
    val resources = LocalResources.current
    val syllables = remember(resources) {
        resources.openRawResource(R.raw.tv_pinyin).bufferedReader().useLines { lines ->
            lines.associate { it.substringBefore(' ') to it.substringAfter(' ') }
        }
    }
    // Letters remain directly searchable. Only choosing a character replaces the last syllable.
    val suffix = query.takeLastWhile { it in 'A'..'Z' || it in 'a'..'z' }.lowercase()
    val candidates = syllables[suffix].orEmpty()
    if (candidates.isNotEmpty()) {
        Text("拼音选字  ·  $suffix", color = Color.White, fontSize = 16.sp)
        key(suffix) {
            LazyVerticalGrid(GridCells.Fixed(5), horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(candidates.length) { index ->
                    val word = candidates[index].toString()
                    TvButton(word, { onConvert(query.dropLast(suffix.length) + word) },
                        Modifier.height(keyHeight).testTag("tv_char_$word"))
                }
            }
        }
    } else if (suggestions.isNotEmpty()) {
        Text("搜索建议", color = Color.White, fontSize = 16.sp)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(suggestions.size) { index ->
                val title = suggestions[index]
                TvButton(title, { onSuggestion(title) }, Modifier.fillMaxWidth())
            }
        }
    } else {
        Text("拼音选字", color = Color.White, fontSize = 16.sp)
        Text("输入单字拼音，按右键选字，按确认键输入。用 V 代替 ü。\n\n例如，输入 HONG 选「红」，再输入 GUO 选「果」。",
            color = Color.LightGray, fontSize = 14.sp, lineHeight = 22.sp)
    }
}
