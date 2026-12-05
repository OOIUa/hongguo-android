package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SystemRomTest {
    @Test fun hyperOsVersionCodeMeansHyperOs() {
        assertTrue(SystemRom.isHyperOs { if (it == "ro.mi.os.version.code") "4" else null })
    }

    @Test fun miuiAndOtherVendorsAreNotHyperOs() {
        // MIUI only exposes ro.miui.ui.version.*; stock Android returns an empty string for unknown keys.
        assertFalse(SystemRom.isHyperOs { if (it == "ro.miui.ui.version.name") "V14" else "" })
        assertFalse(SystemRom.isHyperOs { null })
    }

    @Test fun navBarDefaultsToClassicAndPreservesExplicitGlass() {
        assertEquals(NavBarStyle.CLASSIC, NavBarStyle.resolve(null))
        assertEquals(NavBarStyle.CLASSIC, NavBarStyle.resolve("unknown"))
        assertEquals(NavBarStyle.CLASSIC, NavBarStyle.resolve("classic"))
        assertEquals(NavBarStyle.GLASS, NavBarStyle.resolve("glass"))
    }
}
