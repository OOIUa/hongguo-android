package com.hongguo.android

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppThemeStyleTest {
    @Test
    fun persistedKeysAreStableAndUnknownFallsBackToImmersive() {
        assertEquals(listOf("warm", "immersive", "cards"), AppThemeStyle.entries.map { it.key })
        AppThemeStyle.entries.forEach { assertEquals(it, AppThemeStyle.fromKey(it.key)) }
        assertEquals(AppThemeStyle.IMMERSIVE, AppThemeStyle.fromKey(null))
        assertEquals(AppThemeStyle.IMMERSIVE, AppThemeStyle.fromKey("removed-style"))
    }

    @Test
    fun everyLayoutHasALightAndADarkPalette() {
        AppThemeStyle.entries.forEach { style ->
            assertTrue(style.palette(dark = true).isDark)
            assertFalse(style.palette(dark = false).isDark)
        }
    }

    @Test
    fun withoutAChoiceEveryLayoutFollowsTheSystem() {
        assertEquals(listOf(AppThemeStyle.IMMERSIVE), AppThemeStyle.entries.filter { it.palette().isDark })
        AppThemeStyle.entries.forEach { style ->
            assertEquals(ThemeMode.SYSTEM, null.orDefaultFor(style))
            assertTrue(resolveDark(null, style, systemDark = true))
            assertFalse(resolveDark(null, style, systemDark = false))
        }
    }

    @Test
    fun modeDecidesDarkAndTheOldSwitchMeansFollowingTheSystem() {
        AppThemeStyle.entries.forEach { style ->
            assertTrue(resolveDark(ThemeMode.DARK, style, systemDark = false))
            assertFalse(resolveDark(ThemeMode.LIGHT, style, systemDark = true))
            assertTrue(resolveDark(ThemeMode.SYSTEM, style, systemDark = true))
            assertFalse(resolveDark(ThemeMode.SYSTEM, style, systemDark = false))
        }
        assertEquals(listOf("system", "light", "dark"), ThemeMode.entries.map { it.key })
        assertEquals(ThemeMode.SYSTEM, ThemeMode.stored(null, legacyFollowsSystem = true))
        assertEquals(ThemeMode.LIGHT, ThemeMode.stored("light", legacyFollowsSystem = true))
        assertNull(ThemeMode.stored(null, legacyFollowsSystem = false))
        assertNull(ThemeMode.stored("removed", legacyFollowsSystem = false))
    }

    @Test
    fun warmKeepsTheEstablishedColors() {
        val p = AppThemeStyle.WARM.palette()
        assertEquals(Color(0xFFC94426), p.accent)
        assertEquals(Color(0xFF292421), p.ink)
        assertEquals(Color(0xFFFCF8F4), p.canvas)
    }

    @Test
    fun textColorsMeetContrastOnEveryTheme() {
        AppThemeStyle.entries.flatMap { listOf(it.palette(true), it.palette(false)) }.forEach { p ->
            val textAccent = if (p.isDark) p.accentText else p.accent
            listOf(
                "button label" to contrast(p.onAccent, p.accent),
                "body on canvas" to contrast(p.ink, p.canvas),
                "body on card" to contrast(p.ink, p.card),
                "secondary on canvas" to contrast(p.muted, p.canvas),
                "secondary on card" to contrast(p.muted, p.card),
                "accent text on card" to contrast(textAccent, p.card),
                "body on account card start" to contrast(p.ink, p.accountCardStart),
                "body on account card end" to contrast(p.ink, p.accountCardEnd),
                "secondary on account card end" to contrast(p.muted, p.accountCardEnd),
                "notice" to contrast(p.noticeText, p.noticeBackground),
            ).forEach { (name, ratio) -> assertTrue("${p.canvas} $name contrast $ratio", ratio >= 4.5) }
        }
    }

    @Test
    fun libraryTabOrderPersistsStableKeysAndResolvesDefaultTab() {
        assertEquals(listOf("favorites_first", "history_first"), LibraryTabOrder.entries.map { it.key })
        LibraryTabOrder.entries.forEach { assertEquals(it, LibraryTabOrder.fromKey(it.key)) }
        assertEquals(LibraryTabOrder.FAVORITES_FIRST, LibraryTabOrder.fromKey(null))
        assertEquals(LibraryTabOrder.FAVORITES_FIRST, LibraryTabOrder.fromKey("unknown"))

        assertEquals(AppTab.FAVORITES, LibraryTabOrder.FAVORITES_FIRST.defaultTab)
        assertEquals(0, LibraryTabOrder.FAVORITES_FIRST.indexOf(AppTab.FAVORITES))
        assertEquals(1, LibraryTabOrder.FAVORITES_FIRST.indexOf(AppTab.HISTORY))
        assertEquals(AppTab.HISTORY, LibraryTabOrder.FAVORITES_FIRST.tabAt(1))
        assertEquals(LibraryTabOrder.HISTORY_FIRST, LibraryTabOrder.FAVORITES_FIRST.toggled())

        assertEquals(AppTab.HISTORY, LibraryTabOrder.HISTORY_FIRST.defaultTab)
        assertEquals(0, LibraryTabOrder.HISTORY_FIRST.indexOf(AppTab.HISTORY))
        assertEquals(1, LibraryTabOrder.HISTORY_FIRST.indexOf(AppTab.FAVORITES))
        assertEquals(AppTab.FAVORITES, LibraryTabOrder.HISTORY_FIRST.tabAt(1))
        assertEquals(LibraryTabOrder.FAVORITES_FIRST, LibraryTabOrder.HISTORY_FIRST.toggled())
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + .05
        val lb = b.luminance() + .05
        return maxOf(la, lb).toDouble() / minOf(la, lb).toDouble()
    }
}
