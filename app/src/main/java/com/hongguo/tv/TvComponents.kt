// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.hongguo.android.AppIcons
import com.hongguo.android.DramaCard

internal object TvPalette {
    val Canvas = Color(0xFF111013)
    val Surface = Color(0xFF1B191F)
    val SurfaceElevated = Color(0xFF242129)
    val SurfaceInteractive = Color(0xFF2B2730)
    val Rail = Color(0xFF141218)
    val Accent = Color(0xFFD63A24)
    val AccentFocused = Color(0xFFEF4D34)
    val AccentSoft = Color(0xFF4E2420)
    val Peach = Color(0xFFFFC6B4)
    val FocusRing = Color(0xFFFFF3E6)
    val Ink = Color(0xFFF6F3F1)
    val FocusInk = Color(0xFF161317)
    val Muted = Color(0xFFB5ADB2)
    val Dim = Color(0xFF7C757A)
    val Line = Color(0x1AFFFFFF)
    val DangerBg = Color(0x45C42A2A)
    val DangerInk = Color(0xFFFFB8B2)
    val Gold = Color(0xFFF3B73E)
    val Silver = Color(0xFFC2CBD8)
    val Bronze = Color(0xFFCF8552)
}

internal val TvFocusSpring = spring<Float>(dampingRatio = 0.82f, stiffness = Spring.StiffnessMedium)
internal val LocalRailFocused = compositionLocalOf { false }
internal val LocalFocusRail = compositionLocalOf<(() -> Unit)?> { null }

/** Primary / secondary / danger D-pad button with smooth scale and high-contrast focus feedback. */
@Composable
internal fun TvButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    enabled: Boolean = true,
    icon: ImageVector? = null,
    primary: Boolean = false,
    danger: Boolean = false,
    compact: Boolean = false,
    played: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(if (compact) 8.dp else 10.dp)
    val scale by animateFloatAsState(if (focused) 1.05f else 1f, TvFocusSpring, label = "tvBtnScale")
    val bgColor by animateColorAsState(
        when {
            !enabled -> Color(0xFF211E24)
            focused && primary -> TvPalette.AccentFocused
            focused && danger -> Color(0xFFE03E36)
            focused -> TvPalette.FocusRing
            primary -> TvPalette.Accent
            danger -> TvPalette.DangerBg
            selected -> TvPalette.AccentSoft
            else -> TvPalette.SurfaceInteractive
        },
        tween(130),
        label = "tvBtnBg",
    )
    val textColor = when {
        !enabled -> TvPalette.Dim
        focused && (primary || danger) -> Color.White
        focused -> TvPalette.FocusInk
        primary -> Color.White
        danger -> TvPalette.DangerInk
        selected -> TvPalette.Peach
        played -> TvPalette.Muted
        else -> TvPalette.Ink
    }
    val borderColor = when {
        focused -> TvPalette.FocusRing
        selected -> TvPalette.Peach.copy(alpha = 0.36f)
        danger -> TvPalette.DangerInk.copy(alpha = 0.30f)
        else -> TvPalette.Line
    }
    val borderWidth = if (focused) 2.5.dp else 1.dp

    Row(
        modifier = modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusProperties { canFocus = enabled }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .border(borderWidth, borderColor, shape)
            .semantics { if (played && !selected) stateDescription = "已播放" }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = if (compact) 36.dp else 42.dp)
            .padding(horizontal = if (compact) 12.dp else 16.dp, vertical = if (compact) 6.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(if (compact) 15.dp else 17.dp), tint = textColor)
        }
        Text(
            text = label,
            color = textColor,
            fontSize = if (compact) 13.5.sp else 14.5.sp,
            fontWeight = if (focused || primary || selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Pill-shaped TV filter/channel chip with crisp selected and focused states. */
@Composable
internal fun TvChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(999.dp)
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, TvFocusSpring, label = "tvChipScale")
    val bgColor by animateColorAsState(
        when {
            !enabled -> Color(0xFF1F1C22)
            focused -> TvPalette.FocusRing
            selected -> TvPalette.AccentSoft
            else -> Color(0x18FFFFFF)
        },
        tween(130),
        label = "tvChipBg",
    )
    val textColor = when {
        !enabled -> TvPalette.Dim
        focused -> TvPalette.FocusInk
        selected -> TvPalette.Peach
        else -> Color(0xFFD2CACE)
    }
    val borderColor = when {
        focused -> TvPalette.FocusRing
        selected -> TvPalette.Peach.copy(alpha = 0.42f)
        else -> Color.Transparent
    }
    Row(
        modifier = modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusProperties { canFocus = enabled }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .border(if (focused) 2.dp else 1.dp, borderColor, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .heightIn(min = 36.dp)
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(15.dp), tint = textColor)
        }
        Text(
            text = label,
            color = textColor,
            fontSize = 14.sp,
            fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!badge.isNullOrBlank()) {
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(if (focused) TvPalette.Accent else TvPalette.Accent)
                    .padding(horizontal = 6.dp, vertical = 1.dp),
            ) {
                Text(badge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            }
        }
    }
}

/**
 * Unified 10-foot portrait poster card (3:4 aspect ratio, full-card focusable, scale + glow).
 * Replaces both small clipped grid tiles and split cover+button library cards.
 */
@Composable
internal fun TvPosterCard(
    card: DramaCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    rank: Int? = null,
    badge: String? = null,
    subtitle: String? = null,
    progress: Float? = null,
    activeSpotlight: Boolean = false,
    removing: Boolean = false,
    onFocused: (() -> Unit)? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val artShape = RoundedCornerShape(10.dp)
    val scale by animateFloatAsState(if (focused) 1.06f else 1f, TvFocusSpring, label = "tvPosterScale")

    Column(
        modifier = modifier
            .zIndex(if (focused) 6f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { state ->
                val now = state.isFocused
                if (now && !focused) onFocused?.invoke()
                focused = now
            }
            .clip(shape)
            .background(if (focused) Color(0x1AFFFFFF) else Color.Transparent)
            .border(
                width = if (focused) 2.5.dp else if (activeSpotlight) 1.5.dp else 0.dp,
                color = when {
                    focused -> TvPalette.FocusRing
                    activeSpotlight -> TvPalette.Peach.copy(alpha = 0.72f)
                    else -> Color.Transparent
                },
                shape = shape,
            )
            .clickable(role = Role.Button, onClick = onClick)
            .padding(5.dp)
            .testTag("tv_card_${card.id}"),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(artShape)
                .background(TvPalette.SurfaceElevated),
        ) {
            AsyncImage(
                model = card.cover,
                contentDescription = card.title,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
            // Subtle bottom gradient so badges and progress bars stay legible on bright covers
            Box(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
            )
            if (rank != null && rank > 0) {
                val (badgeBg, badgeInk) = when (rank) {
                    1 -> TvPalette.Gold to Color(0xFF241604)
                    2 -> TvPalette.Silver to Color(0xFF191D24)
                    3 -> TvPalette.Bronze to Color(0xFF241005)
                    else -> Color(0xCC141218) to Color.White
                }
                Box(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(badgeBg)
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("#$rank", color = badgeInk, fontSize = 12.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            if (removing) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xE6D63028))
                        .padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text("移除", color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold)
                }
            }
            val bottomBadge = badge ?: if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else null
            if (!bottomBadge.isNullOrBlank()) {
                Box(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(5.dp))
                        .background(Color(0xC8111014))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                ) {
                    Text(bottomBadge, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
            if (progress != null) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .height(3.5.dp)
                        .background(Color.White.copy(alpha = 0.24f)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progress.coerceIn(0.03f, 1f))
                            .background(TvPalette.Accent),
                    )
                }
            }
        }
        Text(
            text = card.title,
            color = if (focused) Color.White else TvPalette.Ink,
            fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
            fontSize = 15.sp,
            lineHeight = 19.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        val sub = subtitle ?: if (card.episodeCount > 0) "全 ${card.episodeCount} 集" else "精选短剧"
        Text(
            text = sub,
            color = if (focused) TvPalette.Peach else TvPalette.Muted,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Full-width TV setting row with high-contrast focus invert and right-side value badge. */
@Composable
internal fun TvSettingRow(
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    activeValue: Boolean = true,
    enabled: Boolean = true,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val scale by animateFloatAsState(if (focused) 1.02f else 1f, TvFocusSpring, label = "tvRowScale")
    val bgColor by animateColorAsState(
        when {
            !enabled -> Color(0xFF17151A)
            focused -> TvPalette.FocusRing
            else -> TvPalette.Surface
        },
        tween(130),
        label = "tvRowBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusProperties { canFocus = enabled }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .border(if (focused) 2.5.dp else 1.dp, if (focused) TvPalette.FocusRing else TvPalette.Line, shape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                color = when {
                    !enabled -> TvPalette.Dim
                    focused -> TvPalette.FocusInk
                    else -> TvPalette.Ink
                },
                fontSize = 15.5.sp,
                fontWeight = if (focused) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    color = when {
                        !enabled -> TvPalette.Dim
                        focused -> Color(0xFF3E363B)
                        else -> TvPalette.Muted
                    },
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(
                    when {
                        !enabled -> Color(0x14FFFFFF)
                        focused -> TvPalette.Accent
                        activeValue -> TvPalette.AccentSoft
                        else -> Color(0x16FFFFFF)
                    },
                )
                .padding(horizontal = 12.dp, vertical = 5.dp),
        ) {
            Text(
                text = value,
                color = when {
                    !enabled -> TvPalette.Dim
                    focused -> Color.White
                    activeValue -> TvPalette.Peach
                    else -> TvPalette.Muted
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

/** Compact metric/shortcut tile for the My dashboard. */
@Composable
internal fun TvStatTile(
    headline: String,
    caption: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    val scale by animateFloatAsState(if (focused) 1.04f else 1f, TvFocusSpring, label = "tvTileScale")
    val bgColor by animateColorAsState(
        if (focused) TvPalette.FocusRing else TvPalette.Surface,
        tween(130),
        label = "tvTileBg",
    )
    Column(
        modifier = modifier
            .zIndex(if (focused) 4f else 0f)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused }
            .clip(shape)
            .background(bgColor)
            .border(if (focused) 2.5.dp else 1.dp, if (focused) TvPalette.FocusRing else TvPalette.Line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (icon != null) {
                Icon(icon, null, Modifier.size(16.dp), tint = if (focused) TvPalette.Accent else TvPalette.Peach)
            }
            Text(
                text = headline,
                color = if (focused) TvPalette.FocusInk else Color.White,
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = caption,
            color = if (focused) Color(0xFF423A3E) else TvPalette.Muted,
            fontSize = 12.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Cinema-style darkened cover backdrop used on Home spotlight and Drama Detail. */
@Composable
internal fun TvAmbientBackdrop(
    coverUrl: String?,
    modifier: Modifier = Modifier,
    alpha: Float = 0.42f,
) {
    Box(modifier.fillMaxSize()) {
        if (!coverUrl.isNullOrBlank()) {
            val blurMod = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Modifier.blur(36.dp) else Modifier
            AsyncImage(
                model = coverUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .then(blurMod)
                    .alpha(alpha),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to TvPalette.Canvas.copy(alpha = 0.58f),
                        0.55f to TvPalette.Canvas.copy(alpha = 0.84f),
                        0.92f to TvPalette.Canvas,
                    ),
                ),
        )
    }
}

/** Unified TV right-aligned side sheet overlay (used for Filters, Episodes, Speed, Quality, Danmaku). */
@Composable
internal fun TvSideSheet(
    title: String,
    onDismiss: () -> Unit,
    widthFraction: Float = 0.46f,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(enabled = true) { onDismiss() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.58f)),
            contentAlignment = Alignment.CenterEnd,
        ) {
            // The dialog fills the window, so a touch on its dimmed area is still inside it.
            Box(
                Modifier.align(Alignment.CenterStart)
                    .fillMaxHeight().fillMaxWidth(1f - widthFraction)
                    .testTag("tv_sheet_scrim")
                    .pointerInput(onDismiss) { detectTapGestures { onDismiss() } },
            )
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(widthFraction)
                    .background(Color(0xF81B1820))
                    .border(1.dp, TvPalette.Line)
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (!subtitle.isNullOrBlank()) {
                            Text(subtitle, fontSize = 12.5.sp, color = TvPalette.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    if (LocalInputModeManager.current.inputMode == InputMode.Touch) {
                        Icon(
                            AppIcons.Close,
                            contentDescription = "关闭$title",
                            tint = TvPalette.Ink,
                            modifier = Modifier.size(48.dp).clip(CircleShape)
                                .clickable(role = Role.Button, onClick = onDismiss)
                                .padding(12.dp),
                        )
                    } else {
                        Text("按返回键关闭", color = TvPalette.Muted, fontSize = 12.5.sp)
                    }
                }
                content()
            }
        }
    }
}

/** Unified TV dark confirmation dialog with D-pad friendly focusable buttons. */
@Composable
internal fun TvConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissLabel: String = "取消",
    confirmDanger: Boolean = false,
    extraLabel: String? = null,
    onExtra: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    confirmTag: String? = null,
    dismissTag: String? = null,
    extraTag: String? = null,
) {
    val safeFocus = remember { FocusRequester() }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        BackHandler(enabled = true) { onDismiss() }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.68f))
                .padding(40.dp)
                .then(modifier),
            contentAlignment = Alignment.Center,
        ) {
            val shape = RoundedCornerShape(16.dp)
            Column(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(TvPalette.SurfaceElevated)
                    .border(1.dp, Color(0x28FFFFFF), shape)
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Text(title, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(message, color = TvPalette.Muted, fontSize = 14.5.sp, lineHeight = 21.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvButton(
                        label = dismissLabel,
                        onClick = onDismiss,
                        modifier = Modifier
                            .focusRequester(safeFocus)
                            .then(if (dismissTag != null) Modifier.testTag(dismissTag) else Modifier),
                        compact = true,
                    )
                    if (extraLabel != null && onExtra != null) {
                        TvButton(
                            label = extraLabel,
                            onClick = onExtra,
                            modifier = if (extraTag != null) Modifier.testTag(extraTag) else Modifier,
                            compact = true,
                        )
                    }
                    TvButton(
                        label = confirmLabel,
                        onClick = onConfirm,
                        modifier = if (confirmTag != null) Modifier.testTag(confirmTag) else Modifier,
                        primary = !confirmDanger,
                        danger = confirmDanger,
                        compact = true,
                    )
                }
            }
        }
        LaunchedEffect(Unit) {
            withFrameNanos { }
            runCatching { safeFocus.requestFocus() }
        }
    }
}

/** Subtle translucent remote-key hint pill anchored at the bottom-right corner. */
@Composable
internal fun TvKeyHintsBar(
    hint: String,
    modifier: Modifier = Modifier,
    bottomPadding: Dp = 12.dp,
) {
    Box(
        modifier = modifier
            .padding(end = 24.dp, bottom = bottomPadding)
            .clip(RoundedCornerShape(999.dp))
            .background(Color(0xB8141218))
            .border(1.dp, TvPalette.Line, RoundedCornerShape(999.dp))
            .padding(horizontal = 14.dp, vertical = 5.dp),
    ) {
        Text(hint, color = Color(0xCCECE4E7), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
