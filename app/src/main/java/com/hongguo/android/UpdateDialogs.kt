package com.hongguo.android

import android.app.Activity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.hongguo.android.ui.coui.panelBlur
import io.github.suqi8.coui.kmp.basic.Button
import io.github.suqi8.coui.kmp.basic.ButtonDefaults
import io.github.suqi8.coui.kmp.basic.CircularProgressIndicator
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.LinearProgressIndicator
import io.github.suqi8.coui.kmp.basic.ProgressIndicatorDefaults
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.blur.MaterialBlurDefaults
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Close
import io.github.suqi8.coui.kmp.icon.extended.Info
import io.github.suqi8.coui.kmp.icon.extended.Ok
import io.github.suqi8.coui.kmp.overlay.OverlayBottomSheet
import java.util.Locale

internal data class ReleaseNoteSection(
    val title: String?,
    val items: List<String>,
)

/** Parses Markdown changelog headings (### 新增 / ### 优化 / ### 修复) into structured display groups. */
internal fun parseUpdateNotes(raw: String): List<ReleaseNoteSection> {
    if (raw.isBlank()) return emptyList()
    val sections = mutableListOf<ReleaseNoteSection>()
    var currentTitle: String? = null
    val currentItems = mutableListOf<String>()

    fun flush() {
        if (currentItems.isNotEmpty()) {
            sections += ReleaseNoteSection(currentTitle, currentItems.toList())
            currentItems.clear()
        }
    }

    raw.lineSequence().forEach { line ->
        val trimmed = line.trim()
        if (trimmed.isEmpty()) return@forEach
        if (trimmed.startsWith("#")) {
            flush()
            currentTitle = trimmed.trimStart('#').trim().ifEmpty { null }
        } else {
            val cleaned = trimmed
                .removePrefix("- ")
                .removePrefix("* ")
                .removePrefix("• ")
                .trim()
            if (cleaned.isNotEmpty()) currentItems += cleaned
        }
    }
    flush()
    return sections
}

private fun updateSourceShortLabel(source: UpdateSource): String = when (source) {
    UpdateSource.AUTO -> "自动"
    UpdateSource.DIRECT -> "直连"
    UpdateSource.PROXY_PRIMARY -> "加速1"
    UpdateSource.PROXY_BACKUP -> "加速2"
}

/** Installation and download remain owned by the update model, including return from Settings. */
@Composable
internal fun UpdateDialogs(state: UpdateUiState, model: UpdateViewModel, activity: Activity, deferred: Boolean = false) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    DisposableEffect(lifecycle, model, activity, deferred) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && !deferred) model.onResume(activity)
        }
        lifecycle.addObserver(observer)
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) && !deferred) model.onResume(activity)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(state.pendingAutoInstall, state.downloadedFile, deferred) {
        if (!deferred && state.pendingAutoInstall && lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            model.deliverPendingAutoInstall(activity)
        }
    }
    if (!state.visible || deferred) return

    var showErrorDetails by rememberSaveable(state.error) { mutableStateOf(false) }
    var routePickerExpanded by rememberSaveable { mutableStateOf(false) }
    val showRouteBar = routePickerExpanded || state.error != null || (state.update == null && !state.downloading)
    val update = state.update
    val screenHeight = LocalConfiguration.current.screenHeightDp
    val bodyMaxHeight = (screenHeight * 0.48f).coerceIn(140f, 380f).dp
    val sections = remember(update?.notes) { parseUpdateNotes(update?.notes.orEmpty()) }

    val sheetBlur = panelBlur(MaterialBlurDefaults::bottomSheet)
    OverlayBottomSheet(
        show = true,
        onDismissRequest = model::dismiss,
        backgroundModifier = sheetBlur?.backgroundModifier ?: Modifier,
        backgroundColor = sheetBlur?.backgroundColor ?: COUITheme.colorScheme.cardBackground,
        materialStroke = sheetBlur != null,
        showDragHandle = true,
        modifier = Modifier.testTag("update_dialog"),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 10.dp, bottom = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Header: version milestone + close circle
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = if (update != null) "v${update.versionName}" else "检查更新",
                                    color = COUITheme.colorScheme.labelPrimary,
                                    style = COUITheme.textStyles.headlineM,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                                if (update != null) {
                                    Surface(shape = CircleShape, color = COUITheme.colorScheme.containerRed) {
                                        Text(
                                            text = "新版本",
                                            color = COUITheme.colorScheme.primaryText,
                                            style = COUITheme.textStyles.description,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        )
                                    }
                                }
                            }
                            Text(
                                text = "当前 v${BuildConfig.VERSION_NAME} · 红果独立版 Android",
                                color = COUITheme.colorScheme.labelSecondary,
                                style = COUITheme.textStyles.bodyXS,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(COUITheme.colorScheme.container4)
                                .testTag("update_close")
                                .clickable(onClick = model::dismiss),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                COUIIcons.Close,
                                contentDescription = if (state.downloading) "转入后台下载" else "关闭",
                                modifier = Modifier.size(16.dp),
                                tint = COUITheme.colorScheme.labelSecondary,
                            )
                        }
                    }

                    // 3-Column Meta Pills Strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        UpdateMetaPill(
                            label = "安装包",
                            value = if (update != null && update.sizeBytes > 0) updateSize(update.sizeBytes) else "—",
                            modifier = Modifier.weight(1f),
                        )
                        val routeActive = showRouteBar
                        val pillShape = RoundedCornerShape(14.dp)
                        Surface(
                            onClick = { routePickerExpanded = !routePickerExpanded },
                            enabled = !state.downloading,
                            shape = pillShape,
                            color = if (routeActive) COUITheme.colorScheme.containerRed else COUITheme.colorScheme.backgroundWithCard,
                            border = BorderStroke(
                                1.dp,
                                if (routeActive) COUITheme.colorScheme.containerSolid else Color.Transparent,
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("update_route_toggle"),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text("线路 ▾", color = if (routeActive) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.description)
                                Text(
                                    text = updateSourceShortLabel(state.source),
                                    color = if (routeActive) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelPrimary,
                                    style = COUITheme.textStyles.bodyS,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        UpdateMetaPill(
                            label = "校验",
                            value = if (state.downloadedFile != null) "通过 ✓" else "SHA-256",
                            valueColor = if (state.downloadedFile != null) COUITheme.colorScheme.success else COUITheme.colorScheme.labelPrimary,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Expandable 4-segment route picker
                    AnimatedVisibility(
                        visible = showRouteBar,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut(),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(COUITheme.colorScheme.container4)
                                    .padding(4.dp)
                                    .selectableGroup(),
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                UpdateSource.entries.forEach { source ->
                                    val selected = state.source == source
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 36.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(if (selected) COUITheme.colorScheme.cardBackground else Color.Transparent)
                                            .selectable(
                                                selected = selected,
                                                enabled = !state.downloading,
                                                role = Role.RadioButton,
                                            ) {
                                                model.selectSource(source)
                                                routePickerExpanded = false
                                            }
                                            .testTag("update_source_${source.name.lowercase(Locale.ROOT)}"),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = updateSourceShortLabel(source),
                                            color = if (selected) COUITheme.colorScheme.primaryText else COUITheme.colorScheme.labelSecondary,
                                            style = COUITheme.textStyles.bodyXS,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                            val routeHint = state.activeSource?.let { "当前命中：${it.label}" }
                                ?: if (state.source == UpdateSource.AUTO) "直连失败时自动回退两条国内加速线路" else "已指定 ${state.source.label}"
                            Text(routeHint, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.description)
                        }
                    }

                    // Scrollable body: checking / changelog / status / permission / error
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = bodyMaxHeight)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        if (state.checking) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = COUITheme.colorScheme.backgroundWithCard,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 24.dp, horizontal = 16.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    CircularProgressIndicator(
                                        size = 24.dp,
                                        strokeWidth = 2.5.dp,
                                        colors = ProgressIndicatorDefaults.loadingViewColors(foregroundColor = COUITheme.colorScheme.primary),
                                    )
                                    Text(
                                        text = "正在通过${(state.activeSource ?: state.source).label}检查版本…",
                                        color = COUITheme.colorScheme.labelPrimary,
                                        style = COUITheme.textStyles.bodyS,
                                        fontWeight = FontWeight.Medium,
                                        textAlign = TextAlign.Center,
                                    )
                                }
                            }
                        } else if (update != null && sections.isNotEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = COUITheme.colorScheme.backgroundWithCard,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    sections.forEach { section ->
                                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                            section.title?.let { heading ->
                                                val (bg, fg) = when {
                                                    heading.contains("新增") -> COUITheme.colorScheme.containerRed to COUITheme.colorScheme.primaryText
                                                    heading.contains("优化") -> COUITheme.colorScheme.tips.copy(alpha = 0.12f) to COUITheme.colorScheme.tips
                                                    heading.contains("修复") -> COUITheme.colorScheme.success.copy(alpha = 0.12f) to COUITheme.colorScheme.success
                                                    else -> COUITheme.colorScheme.container4 to COUITheme.colorScheme.labelPrimary
                                                }
                                                Surface(shape = RoundedCornerShape(6.dp), color = bg) {
                                                    Text(
                                                        text = heading,
                                                        color = fg,
                                                        style = COUITheme.textStyles.description,
                                                        fontWeight = FontWeight.Bold,
                                                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                                                    )
                                                }
                                            }
                                            section.items.forEach { itemText ->
                                                Row(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                                                    verticalAlignment = Alignment.Top,
                                                ) {
                                                    Box(
                                                        modifier = Modifier
                                                            .padding(top = 7.dp)
                                                            .size(4.dp)
                                                            .clip(CircleShape)
                                                            .background(COUITheme.colorScheme.labelSecondary),
                                                    )
                                                    Text(
                                                        text = itemText,
                                                        color = COUITheme.colorScheme.labelPrimary.copy(alpha = 0.9f),
                                                        style = COUITheme.textStyles.bodyS,
                                                        lineHeight = 20.sp,
                                                        modifier = Modifier.weight(1f),
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        } else if (update == null && state.error == null && state.status.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = COUITheme.colorScheme.backgroundWithCard,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 18.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(COUIIcons.Ok, null, Modifier.size(20.dp), tint = COUITheme.colorScheme.success)
                                    Text(state.status, color = COUITheme.colorScheme.labelPrimary, style = COUITheme.textStyles.bodyM, lineHeight = 21.sp)
                                }
                            }
                        }

                        if (state.installPermissionRequired) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = COUITheme.colorScheme.containerOrange,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(14.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Icon(
                                        COUIIcons.Info,
                                        null,
                                        Modifier.padding(top = 1.dp).size(17.dp),
                                        tint = COUITheme.colorScheme.orange,
                                    )
                                    Text(
                                        text = "需授权「安装未知应用」，允许后返回本页即可自动继续安装。",
                                        color = COUITheme.colorScheme.orange,
                                        style = COUITheme.textStyles.bodyXS,
                                        lineHeight = 19.sp,
                                    )
                                }
                            }
                        }

                        if (state.error != null) {
                            val fallbackSource = if (state.source == UpdateSource.PROXY_PRIMARY) {
                                UpdateSource.PROXY_BACKUP
                            } else {
                                UpdateSource.PROXY_PRIMARY
                            }
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = COUITheme.colorScheme.containerOrange,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Icon(COUIIcons.Info, null, Modifier.size(16.dp), tint = COUITheme.colorScheme.orange)
                                        Text(
                                            text = state.status.ifBlank { "当前线路暂时无法完成更新" },
                                            color = COUITheme.colorScheme.orange,
                                            style = COUITheme.textStyles.bodyS,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Surface(
                                            onClick = {
                                                model.selectSource(fallbackSource)
                                                if (update != null) model.downloadUpdate()
                                            },
                                            shape = CircleShape,
                                            color = COUITheme.colorScheme.orange,
                                        ) {
                                            Text(
                                                text = "改用${fallbackSource.label}重试",
                                                color = COUITheme.colorScheme.labelOnColor,
                                                style = COUITheme.textStyles.bodyXS,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                            )
                                        }
                                        Text(
                                            text = if (showErrorDetails) "收起详情" else "查看详情",
                                            color = COUITheme.colorScheme.orange,
                                            style = COUITheme.textStyles.bodyXS,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { showErrorDetails = !showErrorDetails }
                                                .padding(horizontal = 4.dp, vertical = 4.dp),
                                        )
                                    }
                                    if (showErrorDetails) {
                                        Text(
                                            text = state.error,
                                            color = COUITheme.colorScheme.orange.copy(alpha = 0.88f),
                                            style = COUITheme.textStyles.bodyXS,
                                            lineHeight = 18.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Thumb-zone Footer (Button-as-Progress during download)
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when {
                            state.downloading -> {
                                val rawProgress = state.downloadProgress?.coerceIn(0f, 1f)
                                val animatedProgress by animateFloatAsState(
                                    targetValue = rawProgress ?: 0f,
                                    animationSpec = tween(160),
                                    label = "update_download_progress",
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .clip(CircleShape)
                                            .background(COUITheme.colorScheme.containerRed),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        if (rawProgress != null) {
                                            Box(
                                                modifier = Modifier
                                                    .align(Alignment.CenterStart)
                                                    .fillMaxHeight()
                                                    .fillMaxWidth(animatedProgress)
                                                    .background(COUITheme.colorScheme.primary),
                                            )
                                            val pct = (rawProgress * 100).toInt()
                                            val sizeNote = if (update != null && update.sizeBytes > 0) {
                                                val done = (update.sizeBytes * rawProgress).toLong()
                                                " · ${updateSize(done)}/${updateSize(update.sizeBytes)}"
                                            } else ""
                                            Text(
                                                text = "下载中 $pct%$sizeNote",
                                                color = if (rawProgress > 0.45f) COUITheme.colorScheme.onPrimary else COUITheme.colorScheme.primaryText,
                                                style = COUITheme.textStyles.bodyS,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                            )
                                        } else {
                                            LinearProgressIndicator(
                                                modifier = Modifier.fillMaxSize(),
                                                colors = ProgressIndicatorDefaults.progressIndicatorColors(
                                                    foregroundColor = COUITheme.colorScheme.primary.copy(alpha = 0.25f),
                                                    backgroundColor = COUITheme.colorScheme.containerRed,
                                                ),
                                            )
                                            Text(
                                                text = "正在下载更新…",
                                                color = COUITheme.colorScheme.primaryText,
                                                style = COUITheme.textStyles.bodyS,
                                                fontWeight = FontWeight.Bold,
                                            )
                                        }
                                    }
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(COUITheme.colorScheme.container4)
                                            .testTag("update_cancel")
                                            .clickable(onClick = model::cancelDownload),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Icon(COUIIcons.Close, contentDescription = "取消下载", modifier = Modifier.size(18.dp), tint = COUITheme.colorScheme.labelPrimary)
                                    }
                                }
                                UpdatePrimaryPillButton(
                                    label = "后台静默下载",
                                    containerColor = COUITheme.colorScheme.container4,
                                    contentColor = COUITheme.colorScheme.labelPrimary,
                                    tag = "update_background",
                                    onClick = model::minimizeToBackground,
                                )
                                Text(
                                    text = "${(state.activeSource ?: state.source).label} · 完成后自动校验并安装",
                                    color = COUITheme.colorScheme.labelSecondary,
                                    style = COUITheme.textStyles.description,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }

                            state.checking -> {
                                UpdatePrimaryPillButton(
                                    label = "后台继续检查",
                                    containerColor = COUITheme.colorScheme.container4,
                                    contentColor = COUITheme.colorScheme.labelPrimary,
                                    tag = "update_cancel",
                                    onClick = model::dismiss,
                                )
                            }

                            state.installPermissionRequired -> {
                                UpdatePrimaryPillButton(
                                    label = "去授权并继续安装",
                                    containerColor = COUITheme.colorScheme.primary,
                                    contentColor = COUITheme.colorScheme.onPrimary,
                                    tag = "update_permission",
                                    onClick = { model.openInstaller(activity) },
                                )
                            }

                            state.downloadedFile != null -> {
                                UpdatePrimaryPillButton(
                                    label = "校验通过 · 立即安装",
                                    containerColor = COUITheme.colorScheme.success,
                                    contentColor = COUITheme.colorScheme.labelOnColor,
                                    tag = "update_install",
                                    leadingIcon = COUIIcons.Ok,
                                    onClick = { model.openInstaller(activity) },
                                )
                            }

                            state.error != null -> {
                                UpdatePrimaryPillButton(
                                    label = if (update != null) "重新下载" else "重试",
                                    containerColor = COUITheme.colorScheme.primary,
                                    contentColor = COUITheme.colorScheme.onPrimary,
                                    tag = "update_retry",
                                    onClick = { if (update != null) model.downloadUpdate() else model.checkForUpdates() },
                                )
                                if (update != null) {
                                    UpdatePrimaryPillButton(
                                        label = "后台静默重试",
                                        containerColor = COUITheme.colorScheme.container4,
                                        contentColor = COUITheme.colorScheme.labelPrimary,
                                        tag = "update_download_background",
                                        onClick = model::downloadUpdateInBackground,
                                    )
                                }
                            }

                            update != null -> {
                                UpdatePrimaryPillButton(
                                    label = "立即下载更新",
                                    containerColor = COUITheme.colorScheme.primary,
                                    contentColor = COUITheme.colorScheme.onPrimary,
                                    tag = "update_download",
                                    onClick = model::downloadUpdate,
                                )
                                UpdatePrimaryPillButton(
                                    label = "后台静默下载",
                                    containerColor = COUITheme.colorScheme.container4,
                                    contentColor = COUITheme.colorScheme.labelPrimary,
                                    tag = "update_download_background",
                                    onClick = model::downloadUpdateInBackground,
                                )
                            }

                            else -> {
                                UpdatePrimaryPillButton(
                                    label = "关闭",
                                    containerColor = COUITheme.colorScheme.container4,
                                    contentColor = COUITheme.colorScheme.labelPrimary,
                                    tag = "update_cancel",
                                    onClick = model::dismiss,
                                )
                            }
                        }
                    }
                }
            }
}

@Composable
private fun UpdateMetaPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    valueColor: Color = COUITheme.colorScheme.labelPrimary,
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = COUITheme.colorScheme.backgroundWithCard,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(label, color = COUITheme.colorScheme.labelSecondary, style = COUITheme.textStyles.description)
            Text(value, color = valueColor, style = COUITheme.textStyles.bodyS, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** 底部主操作：COUI Button 胶囊（原来是自绘 Surface 圆角条）。调用方传的
 * containerColor / contentColor 已由 COUITheme 走 token（primary /
 * container4 / success），这里只负责套进 COUI Button。下载中的进度条
 * 按钮仍是自绘（Button 内容里放不下填充式进度），见 UpdateDialogs 正文。 */
@Composable
private fun UpdatePrimaryPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    tag: String,
    leadingIcon: ImageVector? = null,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        cornerRadius = 24.dp,
        minHeight = 48.dp,
        colors = ButtonDefaults.buttonColorsPrimary(color = containerColor, contentColor = contentColor),
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, null, Modifier.size(18.dp), tint = contentColor)
        }
        Text(label, color = contentColor, style = COUITheme.textStyles.bodyL, fontWeight = FontWeight.Bold)
    }
}

private fun updateSize(size: Long): String = if (size >= 1024 * 1024)
    String.format(Locale.ROOT, "%.1f MB", size / (1024.0 * 1024.0)) else "${size / 1024} KB"
