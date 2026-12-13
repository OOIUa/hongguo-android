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
        val order = LibraryTabOrder.DEFAULT
        assertEquals(listOf(AppTab.OVERVIEW, AppTab.FOLLOWING, AppTab.FAVORITES, AppTab.HISTORY), order.tabs)
        assertEquals(AppTab.OVERVIEW, order.defaultTab)
        assertEquals("overview,following,favorites,history", order.key)
        val historyFirst = order.moved(3, 0)
        assertEquals(AppTab.HISTORY, historyFirst.defaultTab)
        assertEquals(2, historyFirst.indexOf(AppTab.FOLLOWING))
        assertEquals(AppTab.FAVORITES, historyFirst.tabAt(3))
        assertEquals(order, historyFirst.moved(0, 3))
        assertEquals(order, order.moved(0, -1))
        assertEquals(order, order.moved(4, 0))

        // Each of the four choices for the first tab and all six remaining permutations.
        val permutations = order.tabs.indices.flatMap { first ->
            (1..3).flatMap { second ->
                (2..3).map { third -> order.moved(first, 0).moved(second, 1).moved(third, 2) }
            }
        }
        assertEquals(24, permutations.toSet().size)
        permutations.forEach { assertEquals(it, LibraryTabOrder.fromKey(it.key)) }
    }

    @Test
    fun legacyLibraryOrderKeepsBothOldChannelsAndMalformedOrdersResetToOverview() {
        assertEquals(listOf(AppTab.FAVORITES, AppTab.HISTORY, AppTab.OVERVIEW, AppTab.FOLLOWING),
            LibraryTabOrder.fromKey("favorites_first").tabs)
        assertEquals(listOf(AppTab.HISTORY, AppTab.FAVORITES, AppTab.OVERVIEW, AppTab.FOLLOWING),
            LibraryTabOrder.fromKey("history_first").tabs)
        listOf(null, "", "unknown", "history,overview,favorites", "history,overview,favorites,history",
            "history,overview,favorites,home", "history,overview,favorites,following,following").forEach { key ->
            assertEquals(key, LibraryTabOrder.DEFAULT, LibraryTabOrder.fromKey(key))
        }
    }

    private fun contrast(a: Color, b: Color): Double {
        val la = a.luminance() + .05
        val lb = b.luminance() + .05
        return maxOf(la, lb).toDouble() / minOf(la, lb).toDouble()
    }
}
