package com.hongguo.android

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.selection.selectable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toDrawable
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.theme.ColorSchemeMode
import io.github.suqi8.coui.kmp.theme.Colors
import io.github.suqi8.coui.kmp.theme.ThemeController
import io.github.suqi8.coui.kmp.theme.darkColorScheme as couiDarkColorScheme
import io.github.suqi8.coui.kmp.theme.lightColorScheme as couiLightColorScheme

/** User-selectable interface styles. The key is what is persisted, so never rename an existing key. */
enum class AppThemeStyle(val key: String, val label: String, val summary: String) {
    WARM("warm", "暖白精修", "温暖留白的经典布局：推荐位、继续观看横滑和三列封面，适合日常找剧。"),
    IMMERSIVE("immersive", "沉浸暗场", "竖屏沉浸布局：首页上下滑动刷剧，发现看榜单，片单页接着看。"),
    CARDS("cards", "内容卡片", "切换推荐、新剧和漫剧频道，用双列卡片浏览剧集。");

    companion object {
        fun fromKey(key: String?): AppThemeStyle = entries.firstOrNull { it.key == key } ?: CARDS
    }
}

/** Whether the interface is light or dark, independent of the layout. */
enum class ThemeMode(val key: String, val label: String) {
    SYSTEM("system", "跟随系统"), LIGHT("light", "浅色"), DARK("dark", "深色");

    companion object {
        /** The old switch meant following the system. Null means nothing was chosen yet. */
        fun stored(savedKey: String?, legacyFollowsSystem: Boolean): ThemeMode? =
            entries.firstOrNull { it.key == savedKey } ?: if (legacyFollowsSystem) SYSTEM else null
    }
}

/** The mode in effect: without an explicit choice, follow the system light/dark setting. */
internal fun ThemeMode?.orDefaultFor(style: AppThemeStyle): ThemeMode = this ?: ThemeMode.SYSTEM

internal fun resolveDark(mode: ThemeMode?, style: AppThemeStyle, systemDark: Boolean): Boolean = when (mode.orDefaultFor(style)) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** phase9's overload: without a layout, an unset mode follows the system. Used by [storedCouiPalette]. */
internal fun resolveDark(mode: ThemeMode?, systemDark: Boolean): Boolean = when (mode ?: ThemeMode.SYSTEM) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Preference keys in the "hongguo_local" store. Never rename: they are persisted on users' devices. */
internal object ThemePreferences {
    const val FILE = "hongguo_local"
    const val STYLE = "theme_style"
    /** The 0.7.13 switch 深色模式时自动切换; read only to carry its choice over to [MODE]. */
    const val DARK_FOLLOWS_SYSTEM = "theme_dark_follows_system"
    /** 跟随系统, 浅色 or 深色; absent until the user picks one, so each layout keeps its natural look. */
    const val MODE = "theme_mode"
    const val NAV_BAR_STYLE = "nav_bar_style"
}

/** Bottom bar look, chosen in 我的 › 设置. */
enum class NavBarStyle(val key: String, val label: String) {
    CLASSIC("classic", "经典"),
    GLASS("glass", "液态玻璃");

    companion object {
        /** A saved choice wins; new installs use the classic COUI bar. */
        fun resolve(savedKey: String?): NavBarStyle = entries.firstOrNull { it.key == savedKey } ?: CLASSIC
    }
}

/** Every color the screens read. Screens use the named accessors below instead of literal colors. */
@Immutable
internal data class HongguoPalette(
    val isDark: Boolean,
    val accent: Color,
    val onAccent: Color,
    val accentText: Color,
    val accentBorder: Color,
    val softAccent: Color,
    val ink: Color,
    val muted: Color,
    val canvas: Color,
    val cream: Color,
    val line: Color,
    val card: Color,
    val navMuted: Color,
    val navDivider: Color,
    val noticeBackground: Color,
    val noticeText: Color,
    val accountCardStart: Color,
    val accountCardEnd: Color,
    val accountCardBorder: Color,
    val accountCardGlow: Color,
    val accountHeroStart: Color,
    val accountHeroEnd: Color,
    val accountHeroGlow: Color,
    val statusOk: Color,
    val statusOkSoft: Color,
    val statusWarn: Color,
    val statusWarnSoft: Color,
    val statusBlue: Color,
    val statusBlueSoft: Color,
)

internal val WarmPalette = HongguoPalette(
    isDark = false,
    accent = Color(0xFFC94426), onAccent = Color.White,
    accentText = Color(0xFFB84428), accentBorder = Color(0xFFE6B6A5), softAccent = Color(0xFFFFEADF),
    ink = Color(0xFF292421), muted = Color(0xFF6B625C),
    canvas = Color(0xFFFCF8F4), cream = Color(0xFFF5EDE5), line = Color(0xFFE5DCD5), card = Color.White,
    navMuted = Color(0xFF827970), navDivider = Color(0xFFEAE3DD),
    noticeBackground = Color(0xFFFFEFE7), noticeText = Color(0xFF96492F),
    accountCardStart = Color(0xFFFFFFFF), accountCardEnd = Color(0xFFFAF2EA),
    accountCardBorder = Color(0xFFE9DDD3), accountCardGlow = Color(0x17C94426),
    accountHeroStart = Color(0xFFB9371E), accountHeroEnd = Color(0xFF8D2616), accountHeroGlow = Color(0x47FFD6B2),
    statusOk = Color(0xFF1E8E5A), statusOkSoft = Color(0xFFE6F6EE),
    statusWarn = Color(0xFFC77700), statusWarnSoft = Color(0xFFFFF4E0),
    statusBlue = Color(0xFF2F6FD6), statusBlueSoft = Color(0xFFEAF1FD),
)

internal val WarmDarkPalette = HongguoPalette(
    isDark = true,
    accent = Color(0xFFC94426), onAccent = Color.White,
    accentText = Color(0xFFFF9B7A), accentBorder = Color(0xFF7A4030), softAccent = Color(0xFF3A241C),
    ink = Color(0xFFF5EEE8), muted = Color(0xFFB8ACA3),
    canvas = Color(0xFF1A1512), cream = Color(0xFF2C2520), line = Color(0xFF3A322C), card = Color(0xFF241E1A),
    navMuted = Color(0xFF9C9087), navDivider = Color(0xFF2C2520),
    noticeBackground = Color(0xFF33221B), noticeText = Color(0xFFFFB8A0),
    accountCardStart = Color(0xFF2B231E), accountCardEnd = Color(0xFF221C18),
    accountCardBorder = Color(0xFF3F342D), accountCardGlow = Color(0x1CFF9B7A),
    accountHeroStart = Color(0xFF5B2317), accountHeroEnd = Color(0xFF331712), accountHeroGlow = Color(0x3DFF9B7A),
    statusOk = Color(0xFF4FD18B), statusOkSoft = Color(0xFF1B3326),
    statusWarn = Color(0xFFF6B94E), statusWarnSoft = Color(0xFF362A16),
    statusBlue = Color(0xFF74A8FF), statusBlueSoft = Color(0xFF1C293D),
)

internal val ImmersiveLightPalette = HongguoPalette(
    isDark = false,
    accent = Color(0xFFD63A24), onAccent = Color.White,
    accentText = Color(0xFFB8301C), accentBorder = Color(0xFFF0B5A8), softAccent = Color(0xFFFDE9E4),
    ink = Color(0xFF17171B), muted = Color(0xFF62626C),
    canvas = Color(0xFFF6F6F8), cream = Color(0xFFE9E9ED), line = Color(0xFFDFDFE5), card = Color.White,
    navMuted = Color(0xFF6E6E78), navDivider = Color(0xFFE4E4E9),
    noticeBackground = Color(0xFFFDEDE9), noticeText = Color(0xFF9A2E1E),
    accountCardStart = Color(0xFFFFFFFF), accountCardEnd = Color(0xFFF4F4F8),
    accountCardBorder = Color(0xFFE2E2E9), accountCardGlow = Color(0x14D63A24),
    accountHeroStart = Color(0xFFB82F1B), accountHeroEnd = Color(0xFF7A1D12), accountHeroGlow = Color(0x42FFCDB4),
    statusOk = Color(0xFF1E8E5A), statusOkSoft = Color(0xFFE6F6EE),
    statusWarn = Color(0xFFC77700), statusWarnSoft = Color(0xFFFFF4E0),
    statusBlue = Color(0xFF2F6FD6), statusBlueSoft = Color(0xFFEAF1FD),
)

internal val CardsDarkPalette = HongguoPalette(
    isDark = true,
    accent = Color(0xFFD42E24), onAccent = Color.White,
    accentText = Color(0xFFFF8A80), accentBorder = Color(0xFF7A2E28), softAccent = Color(0xFF3A1C1A),
    ink = Color(0xFFF2F3F5), muted = Color(0xFFA5A9B1),
    canvas = Color(0xFF0F1012), cream = Color(0xFF23252A), line = Color(0xFF2C2F35), card = Color(0xFF1A1B1F),
    navMuted = Color(0xFF8F939B), navDivider = Color(0xFF23252A),
    noticeBackground = Color(0xFF2C1A18), noticeText = Color(0xFFFFB4AB),
    accountCardStart = Color(0xFF212329), accountCardEnd = Color(0xFF18191E),
    accountCardBorder = Color(0xFF30333B), accountCardGlow = Color(0x21D42E24),
    accountHeroStart = Color(0xFF541A18), accountHeroEnd = Color(0xFF211214), accountHeroGlow = Color(0x3DFF8A80),
    statusOk = Color(0xFF4FD18B), statusOkSoft = Color(0xFF183124),
    statusWarn = Color(0xFFF6B94E), statusWarnSoft = Color(0xFF332714),
    statusBlue = Color(0xFF76A9FF), statusBlueSoft = Color(0xFF1B273B),
)

internal val ImmersivePalette = HongguoPalette(
    isDark = true,
    accent = Color(0xFFD63A24), onAccent = Color.White,
    accentText = Color(0xFFFF8B74), accentBorder = Color(0xFF7A3426), softAccent = Color(0xFF3A1E19),
    ink = Color(0xFFF5F5F7), muted = Color(0xFFA3A3AD),
    canvas = Color(0xFF0E0E11), cream = Color(0xFF26262D), line = Color(0xFF2E2E35), card = Color(0xFF1A1A1F),
    navMuted = Color(0xFF8E8E98), navDivider = Color(0xFF26262D),
    noticeBackground = Color(0xFF2A1A16), noticeText = Color(0xFFFFB4A2),
    accountCardStart = Color(0xFF212128), accountCardEnd = Color(0xFF17171C),
    accountCardBorder = Color(0xFF31313A), accountCardGlow = Color(0x24D63A24),
    accountHeroStart = Color(0xFF541D15), accountHeroEnd = Color(0xFF221213), accountHeroGlow = Color(0x3DFF8B74),
    statusOk = Color(0xFF4FD18B), statusOkSoft = Color(0xFF173024),
    statusWarn = Color(0xFFF6B94E), statusWarnSoft = Color(0xFF332714),
    statusBlue = Color(0xFF76A9FF), statusBlueSoft = Color(0xFF1A263C),
)

internal val CardsPalette = HongguoPalette(
    isDark = false,
    accent = Color(0xFFD42E24), onAccent = Color.White,
    accentText = Color(0xFFB8261D), accentBorder = Color(0xFFF0B3AE), softAccent = Color(0xFFFDE8E6),
    ink = Color(0xFF17181B), muted = Color(0xFF5F646C),
    canvas = Color(0xFFF3F4F6), cream = Color(0xFFE9EBEE), line = Color(0xFFE1E4E8), card = Color.White,
    navMuted = Color(0xFF666B73), navDivider = Color(0xFFE6E8EB),
    noticeBackground = Color(0xFFFDEDEB), noticeText = Color(0xFF9A2A21),
    accountCardStart = Color(0xFFFFFFFF), accountCardEnd = Color(0xFFF5F6F8),
    accountCardBorder = Color(0xFFE0E3E8), accountCardGlow = Color(0x12D42E24),
    accountHeroStart = Color(0xFFB6261D), accountHeroEnd = Color(0xFF7E1A15), accountHeroGlow = Color(0x42FFC8C0),
    statusOk = Color(0xFF1E8E5A), statusOkSoft = Color(0xFFE6F6EE),
    statusWarn = Color(0xFFC77700), statusWarnSoft = Color(0xFFFFF4E0),
    statusBlue = Color(0xFF2F6FD6), statusBlueSoft = Color(0xFFEAF1FD),
)

internal fun AppThemeStyle.palette(dark: Boolean = this == AppThemeStyle.IMMERSIVE): HongguoPalette = when (this) {
    AppThemeStyle.WARM -> if (dark) WarmDarkPalette else WarmPalette
    AppThemeStyle.IMMERSIVE -> if (dark) ImmersivePalette else ImmersiveLightPalette
    AppThemeStyle.CARDS -> if (dark) CardsDarkPalette else CardsPalette
}

internal val LocalHongguoPalette = staticCompositionLocalOf { storedCouiPalette(false) }

// Named colors used across the screens. They follow the active theme.
internal val Orange: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accent
internal val OnOrange: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.onAccent
/** Accent for text and icons: the brand red on light themes, a lighter red on dark so small text stays readable. */
internal val AccentInk: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.let { if (it.isDark) it.accentText else it.accent }
internal val AccentText: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accentText
internal val AccentBorder: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accentBorder
internal val Ink: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.ink
internal val Muted: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.muted
internal val Canvas: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.canvas
internal val Cream: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.cream
internal val Line: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.line
internal val SoftOrange: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.softAccent
internal val CardSurface: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.card
internal val NavMuted: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.navMuted
internal val NavDivider: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.navDivider
internal val NoticeBackground: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.noticeBackground
internal val NoticeText: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.noticeText
internal val AccountCardStart: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountCardStart
internal val AccountCardEnd: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountCardEnd
internal val AccountCardBorder: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountCardBorder
internal val AccountCardGlow: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountCardGlow
internal val AccountHeroStart: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountHeroStart
internal val AccountHeroEnd: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountHeroEnd
internal val AccountHeroGlow: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.accountHeroGlow
internal val StatusOk: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusOk
internal val StatusOkSoft: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusOkSoft
internal val StatusWarn: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusWarn
internal val StatusWarnSoft: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusWarnSoft
internal val StatusBlue: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusBlue
internal val StatusBlueSoft: Color @Composable @ReadOnlyComposable get() = LocalHongguoPalette.current.statusBlueSoft

/**
 * Build a [HongguoPalette] from live COUI colors. The first 16 fields are phase9's exact mapping
 * (decompiled AppThemeKt.couiHongguoPalette): accent from primary, soft accents from containerRed,
 * text from the label slots, surfaces from backgroundWithCard / container4 / cardBackground.
 *
 * TODO(COUI): the 13 fields below are new in v0.8.2 and have no phase9 counterpart, so they are
 * derived from the closest COUI slots instead of restored. `success`/`tips`/`orange` are COUI's
 * own status hues (green #00BD13, blue #0080FF, orange #FF7700 in the light scheme); the soft
 * variants are the same hue at low alpha over the card, which reads like the original light tints
 * on light themes and like the original dark tints on dark themes. The account hero has no COUI
 * slot: it reuses the brand red (`primary` / theme-colored `primaryText`) with the original glow
 * alphas (card 0.10, hero 0.25). Revisit visually if the account header or status chips look off.
 */
internal fun couiHongguoPalette(coui: Colors): HongguoPalette = HongguoPalette(
    isDark = coui.isDark,
    accent = coui.primary,
    onAccent = coui.onPrimary,
    accentText = coui.primaryText,
    accentBorder = coui.containerSolid,
    softAccent = coui.containerRed,
    ink = coui.labelPrimary,
    muted = coui.labelSecondary,
    canvas = coui.backgroundWithCard,
    cream = coui.container4,
    line = coui.divider,
    card = coui.cardBackground,
    navMuted = coui.labelTertiary,
    navDivider = coui.divider,
    noticeBackground = coui.containerRed,
    noticeText = coui.primaryText,
    accountCardStart = coui.cardBackground,
    accountCardEnd = coui.container4,
    accountCardBorder = coui.divider,
    accountCardGlow = coui.primary.copy(alpha = 0.10f),
    accountHeroStart = coui.primary,
    accountHeroEnd = coui.primaryText,
    accountHeroGlow = coui.primary.copy(alpha = 0.25f),
    statusOk = coui.success,
    statusOkSoft = coui.success.copy(alpha = 0.12f),
    statusWarn = coui.orange,
    statusWarnSoft = coui.containerOrange,
    statusBlue = coui.tips,
    statusBlueSoft = coui.tips.copy(alpha = 0.12f),
)

/** Match the COUI default palette before Compose draws the first frame. */
internal fun storedCouiPalette(dark: Boolean): HongguoPalette =
    couiHongguoPalette(if (dark) couiDarkColorScheme() else couiLightColorScheme())

private val LightNavigationScrim = android.graphics.Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DarkNavigationScrim = android.graphics.Color.argb(0x80, 0x1b, 0x1b, 0x1b)

/**
 * Window background plus system-bar styles for [palette]. Going through enableEdgeToEdge keeps icons, the
 * API 26-28 navigation-bar scrim and the API 29+ contrast handling consistent with the theme, not the system mode.
 */
internal fun ComponentActivity.applyThemeWindow(palette: HongguoPalette, statusBarOverPicture: Boolean = false) {
    window.setBackgroundDrawable(palette.canvas.toArgb().toDrawable())
    val transparent = android.graphics.Color.TRANSPARENT
    enableEdgeToEdge(
        statusBarStyle = if (palette.isDark || statusBarOverPicture) SystemBarStyle.dark(transparent) else SystemBarStyle.light(transparent, transparent),
        navigationBarStyle = if (palette.isDark) SystemBarStyle.dark(DarkNavigationScrim)
            else SystemBarStyle.light(LightNavigationScrim, DarkNavigationScrim),
    )
}

/**
 * Native Android type and shared surfaces across content, forms and system dialogs.
 * [applyToWindow] is false for nested previews, and while the player owns the system bars. Turning it back on
 * re-applies the theme after the player restores its saved bar state, which may predate a rotation.
 *
 * COUI (phase9): colors no longer come from the Warm/Immersive/Cards palettes — [style] is kept for
 * signature compatibility but does not select colors; the layout is chosen by the screens. A
 * [ThemeController] uses the default COUI family; the live COUI colors
 * are bridged into a [HongguoPalette] for the screens, and a Material3 scheme bridged from the same
 * COUI colors feeds [MaterialTheme]. [windowDark] / [statusBarOverPicture] are kept from v0.8.2: the
 * window paint uses the stored COUI palette for [windowDark] (feed video can be dark while the
 * content stays light), and the status bar is forced dark over pictures.
 */
@Composable
internal fun HongguoTheme(style: AppThemeStyle = AppThemeStyle.WARM, dark: Boolean = false,
                          windowDark: Boolean = dark, statusBarOverPicture: Boolean = false, applyToWindow: Boolean = true,
                          content: @Composable () -> Unit) {
    val couiMode = if (dark) ColorSchemeMode.Dark else ColorSchemeMode.Light
    // ThemeController is immutable: a mode change rebuilds it (COUI skill rule).
    val couiController = remember(couiMode) {
        ThemeController(colorSchemeMode = couiMode)
    }
    COUITheme(couiController) {
        val couiColors = COUITheme.colorScheme
        val palette = remember(couiColors) { couiHongguoPalette(couiColors) }
        val view = LocalView.current
        if (applyToWindow && !view.isInEditMode) {
            LaunchedEffect(windowDark, statusBarOverPicture) {
                (view.context as? ComponentActivity)?.applyThemeWindow(storedCouiPalette(windowDark), statusBarOverPicture)
            }
        }
        val bridgedScheme = remember(palette, couiColors) { palette.couiBridgedColorScheme(couiColors) }
        CompositionLocalProvider(LocalHongguoPalette provides palette) {
            MaterialTheme(
                colorScheme = bridgedScheme,
                typography = Typography(
                    headlineSmall = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 24.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold),
                    titleLarge = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 22.sp, lineHeight = 30.sp, fontWeight = FontWeight.Bold),
                    titleMedium = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 17.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold),
                    titleSmall = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium),
                    bodyLarge = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 16.sp, lineHeight = 24.sp),
                    bodyMedium = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 22.sp),
                    bodySmall = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 19.sp),
                    labelLarge = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
                    labelMedium = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium),
                    labelSmall = nativeStyle(fontFamily = FontFamily.SansSerif, fontSize = 12.sp, lineHeight = 18.sp),
                ),
                shapes = Shapes(extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(12.dp),
                    medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(20.dp), extraLarge = RoundedCornerShape(24.dp)),
                content = content,
            )
        }
    }
}

/**
 * Bridge the live COUI colors into the Material3 scheme the non-COUI screens still read. This is
 * phase9's exact mapping (decompiled AppThemeKt.couiBridgedColorScheme), written with named
 * arguments: containers come from `containerRed`, text from the label slots, surfaces from
 * `backgroundWithCard` / `cardBackground`, outlines from `divider`. It replaces the old
 * `HongguoPalette.colorScheme()`, which read the Warm/Immersive/Cards palettes.
 */
private fun HongguoPalette.couiBridgedColorScheme(coui: Colors): ColorScheme = if (isDark) darkColorScheme(
    primary = coui.primary, onPrimary = coui.onPrimary,
    primaryContainer = coui.containerRed, onPrimaryContainer = coui.labelPrimary,
    secondary = coui.secondary, onSecondary = coui.onPrimary,
    secondaryContainer = coui.containerRed, onSecondaryContainer = coui.labelPrimary,
    background = coui.backgroundWithCard, onBackground = coui.labelPrimary,
    surface = coui.backgroundWithCard, onSurface = coui.labelPrimary,
    surfaceVariant = coui.container4, onSurfaceVariant = coui.labelSecondary,
    surfaceTint = Color.Transparent,
    error = coui.error, onError = coui.onError,
    outline = coui.divider, outlineVariant = coui.divider,
    surfaceContainer = coui.cardBackground, surfaceContainerHigh = coui.cardBackground,
    surfaceContainerHighest = coui.containerSolid, surfaceContainerLow = coui.backgroundWithCard,
) else lightColorScheme(
    primary = coui.primary, onPrimary = coui.onPrimary,
    primaryContainer = coui.containerRed, onPrimaryContainer = coui.labelPrimary,
    secondary = coui.secondary, onSecondary = coui.onPrimary,
    secondaryContainer = coui.containerRed, onSecondaryContainer = coui.labelPrimary,
    background = coui.backgroundWithCard, onBackground = coui.labelPrimary,
    surface = coui.backgroundWithCard, onSurface = coui.labelPrimary,
    surfaceVariant = coui.container4, onSurfaceVariant = coui.labelSecondary,
    surfaceTint = Color.Transparent,
    error = coui.error, onError = coui.onError,
    outline = coui.divider, outlineVariant = coui.divider,
    surfaceContainer = coui.cardBackground, surfaceContainerHigh = coui.cardBackground,
    surfaceContainerHighest = coui.containerSolid, surfaceContainerLow = coui.backgroundWithCard,
)

private fun nativeStyle(fontFamily: FontFamily, fontSize: TextUnit, lineHeight: TextUnit,
                        fontWeight: FontWeight = FontWeight.Normal) = TextStyle(
    fontFamily = fontFamily, fontSize = fontSize, lineHeight = lineHeight, fontWeight = fontWeight,
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
)

/**
 * Selection for tab-like text (feed, genre, library and range tabs). The default ripple drew a white or grey box
 * behind the label for a moment after each tap; these labels show their state with colour and an underline instead,
 * so a press only dims them briefly.
 */
internal fun Modifier.quietSelectable(selected: Boolean, role: Role = Role.Tab, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dim by animateFloatAsState(if (pressed) .55f else 1f, tween(if (pressed) 60 else 160), label = "tab_press")
    this.selectable(selected = selected, interactionSource = source, indication = null, role = role, onClick = onClick)
        .graphicsLayer { alpha = dim }
}
