package com.hongguo.android

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ImmersiveLandscapeInsetsTest {
    @get:Rule val compose = createEmptyComposeRule()

    @Test fun landscapeFeedKeepsDarkEdgesInLightModeAndMineRestoresLightEdges() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val theme = context.getSharedPreferences(ThemePreferences.FILE, 0)
        val updates = context.getSharedPreferences("app_updates", 0)
        val savedStyle = theme.getString(ThemePreferences.STYLE, null)
        val savedMode = theme.getString(ThemePreferences.MODE, null)
        val savedNav = theme.getString(ThemePreferences.NAV_BAR_STYLE, null)
        val savedAutoCheck = if (updates.contains("automatic_checks")) updates.getBoolean("automatic_checks", true) else null
        try {
            assertTrue(theme.edit()
                .putString(ThemePreferences.STYLE, AppThemeStyle.IMMERSIVE.key)
                .putString(ThemePreferences.MODE, ThemeMode.LIGHT.key)
                .putString(ThemePreferences.NAV_BAR_STYLE, NavBarStyle.GLASS.key)
                .commit())
            assertTrue(updates.edit().putBoolean("automatic_checks", false).commit())

            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE }
                compose.waitUntil(10_000) {
                    var landscape = false
                    scenario.onActivity {
                        landscape = it.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    }
                    landscape
                }

                compose.onNodeWithTag("immersive_home").assertExists()
                assertEdgeColors(scenario, Color.BLACK)

                compose.onNodeWithTag("nav_mine").performClick()
                compose.onNodeWithTag("my_screen").assertExists()
                assertEdgeColors(scenario, ImmersiveLightPalette.canvas.toArgb())

                compose.onNodeWithTag("nav_home").performClick()
                compose.onNodeWithTag("immersive_home").assertExists()
                assertEdgeColors(scenario, Color.BLACK)
            }
        } finally {
            val themeRestored = theme.edit().putString(ThemePreferences.STYLE, savedStyle)
                .putString(ThemePreferences.MODE, savedMode).putString(ThemePreferences.NAV_BAR_STYLE, savedNav).commit()
            val updateEditor = updates.edit()
            if (savedAutoCheck == null) updateEditor.remove("automatic_checks")
            else updateEditor.putBoolean("automatic_checks", savedAutoCheck)
            val updatesRestored = updateEditor.commit()
            assertTrue("Restore the saved theme and update preferences", themeRestored && updatesRestored)
        }
    }

    private fun assertEdgeColors(scenario: ActivityScenario<MainActivity>, expected: Int) {
        compose.waitForIdle()
        var safeEdges = Insets.NONE
        scenario.onActivity {
            val insets = requireNotNull(ViewCompat.getRootWindowInsets(it.window.decorView))
            safeEdges = insets.getInsets(WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.navigationBars())
        }
        assertTrue("Expected a landscape cutout or navigation bar inset",
            safeEdges.left > 0 || safeEdges.right > 0 || safeEdges.bottom > 0)

        // Read the composed display so the screenshot includes the background underneath the system navigation bar.
        val screenshot = requireNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
        try {
            // Sample away from the center of each edge to avoid the gesture handle and display cutout itself.
            if (safeEdges.left > 0) {
                assertColor("left", expected, screenshot.getPixel(safeEdges.left / 2, screenshot.height / 4))
            }
            if (safeEdges.right > 0) {
                assertColor("right", expected, screenshot.getPixel(screenshot.width - 1 - safeEdges.right / 2, screenshot.height / 4))
            }
            if (safeEdges.bottom > 0) {
                assertColor("bottom", expected, screenshot.getPixel(screenshot.width / 4, screenshot.height - 1 - safeEdges.bottom / 2))
            }
        } finally {
            screenshot.recycle()
        }
    }

    private fun assertColor(edge: String, expected: Int, actual: Int) {
        // Older Android versions can draw a translucent navigation-bar scrim over the app's background.
        val tolerance = 32
        assertTrue("$edge background expected #${expected.toUInt().toString(16)} but was #${actual.toUInt().toString(16)}",
            abs(Color.red(actual) - Color.red(expected)) <= tolerance &&
                abs(Color.green(actual) - Color.green(expected)) <= tolerance &&
                abs(Color.blue(actual) - Color.blue(expected)) <= tolerance)
    }
}
