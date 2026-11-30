package com.hongguo.android

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Exercises the real UpdateDialogs Compose sheet for silent background download and completion handoff. */
@RunWith(AndroidJUnit4::class)
class BackgroundUpdateUiTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private val stores = mutableListOf<ViewModelStore>()
    private val tempFiles = mutableListOf<File>()

    @After fun cleanup() {
        compose.runOnIdle { stores.forEach { it.clear() } }
        tempFiles.forEach { it.delete() }
    }

    @Test fun backgroundButtonDismissesSheetAndCompletionTriggersPermissionOrInstallFlow() {
        val downloadGate = CompletableDeferred<File>()
        val update = AppUpdate(
            versionCode = 999L,
            versionName = "9.9.9",
            apkUrl = "https://github.com/OOIUa/hongguo-android/releases/download/v9.9.9/app.apk",
            sha256 = "c".repeat(64),
            sizeBytes = 1024 * 1024,
            minSdk = 26,
            notes = "### 新增\n- 支持后台静默下载，下载完毕后自动安装",
        )
        val app = compose.activity.applicationContext as Application
        val prefs = app.getSharedPreferences("bg_update_ui_test", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val store = ViewModelStore().also(stores::add)
        val model = ViewModelProvider(
            store,
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = UpdateViewModel(
                    application = app,
                    preferences = prefs,
                    checkManifest = { _, _ -> update },
                    installedVersionCode = 1L,
                    deviceSdk = 36,
                    downloadApk = { _, _, onSource, onProgress ->
                        onSource(UpdateSource.PROXY_PRIMARY)
                        onProgress(512 * 1024, 1024 * 1024)
                        downloadGate.await()
                    },
                    canInstallPackages = { false },
                    createInstallerIntent = { Intent(Intent.ACTION_VIEW) },
                    createPermissionIntent = { Intent(Intent.ACTION_VIEW) },
                ) as T
            },
        )[UpdateViewModel::class.java]

        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                val state by model.state.collectAsState()
                UpdateDialogs(state = state, model = model, activity = compose.activity)
            }
        }

        // Wait for startup check to open sheet with both primary & background buttons visible.
        compose.waitUntil(5_000) { model.state.value.visible && model.state.value.update != null }
        compose.onNodeWithTag("update_dialog").assertIsDisplayed()
        compose.onNodeWithTag("update_download").assertIsDisplayed()
        compose.onNodeWithTag("update_download_background").assertIsDisplayed()

        // Tap silent background download: sheet closes immediately while download keeps running.
        compose.onNodeWithTag("update_download_background").performClick()
        compose.waitUntil(5_000) { !model.state.value.visible && model.state.value.downloading }
        assertTrue(model.state.value.backgroundDownloading)
        compose.onNodeWithTag("update_dialog").assertDoesNotExist()

        // Reopen sheet while downloading: progress + background button are shown, and close minimizes again.
        compose.runOnIdle { model.checkForUpdates() }
        compose.onNodeWithTag("update_dialog").assertIsDisplayed()
        compose.onNodeWithTag("update_background").assertIsDisplayed()
        compose.onNodeWithTag("update_background").performClick()
        compose.waitUntil(5_000) { !model.state.value.visible && model.state.value.downloading }

        // Complete download while hidden (permission denied in fixture): auto-handoff reopens permission prompt.
        val fakeApk = File.createTempFile("hg-ui-test-", ".apk", app.cacheDir).also {
            it.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
            tempFiles += it
        }
        downloadGate.complete(fakeApk)
        compose.waitUntil(5_000) {
            !model.state.value.downloading &&
                !model.state.value.pendingAutoInstall &&
                model.state.value.visible &&
                model.state.value.installPermissionRequired
        }
        assertFalse(model.state.value.backgroundDownloading)
        compose.onNodeWithTag("update_permission").assertIsDisplayed()
    }
}
