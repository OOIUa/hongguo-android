package com.hongguo.android

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
class BackgroundUpdateFlowTest {
    private val main = StandardTestDispatcher()
    private val stores = mutableListOf<ViewModelStore>()
    private val tempFiles = mutableListOf<File>()
    private val installedVersion = 11L

    @Before fun setUp() { Dispatchers.setMain(main) }

    @After fun tearDown() {
        stores.forEach { it.clear() }
        tempFiles.forEach { it.delete() }
        Dispatchers.resetMain()
    }

    private class TestApplication : Application() {
        override fun getApplicationContext(): Context = this
    }

    private class RecordingActivity : Activity() {
        val started = mutableListOf<Intent>()
        override fun startActivity(intent: Intent) { started += intent }
        override fun isFinishing(): Boolean = false
        override fun isDestroyed(): Boolean = false
    }

    private fun fixtureUpdate(version: Long = 12L) = AppUpdate(
        versionCode = version,
        versionName = "0.8.4",
        apkUrl = "https://github.com/OOIUa/hongguo-android/releases/download/v0.8.4/app.apk",
        sha256 = "b".repeat(64),
        sizeBytes = 4096,
        minSdk = 26,
        notes = "### 新增\n- 支持后台静默下载更新",
    )

    private fun tempApk(): File = Files.createTempFile("hg-update-test-", ".apk").toFile().also {
        it.writeBytes(byteArrayOf(0x50, 0x4b, 0x03, 0x04))
        tempFiles += it
    }

    private fun createModel(
        check: suspend (UpdateSource, (UpdateSource) -> Unit) -> AppUpdate = { _, _ -> fixtureUpdate() },
        download: suspend (AppUpdate, UpdateSource, (UpdateSource) -> Unit, (Long, Long) -> Unit) -> File,
        canInstall: () -> Boolean = { true },
        installerIntent: Intent = Intent("TEST_INSTALL"),
        permissionIntent: Intent = Intent("TEST_PERMISSION"),
    ): UpdateViewModel {
        val store = ViewModelStore().also(stores::add)
        val factory = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = UpdateViewModel(
                application = TestApplication(),
                preferences = MemoryPreferences(),
                checkManifest = check,
                installedVersionCode = installedVersion,
                deviceSdk = 36,
                downloadApk = download,
                canInstallPackages = canInstall,
                createInstallerIntent = { installerIntent },
                createPermissionIntent = { permissionIntent },
                ioDispatcher = main,
            ) as T
        }
        return ViewModelProvider(store, factory)[UpdateViewModel::class.java]
    }

    @Test fun backgroundDownloadClosesDialogAndAutoInstallsWhenPermissionGranted() = runTest {
        val gate = CompletableDeferred<File>()
        val installIntent = Intent("INSTALL_NOW")
        var progressCallback: ((Long, Long) -> Unit)? = null
        val model = createModel(
            download = { _, _, onSource, onProgress ->
                onSource(UpdateSource.PROXY_PRIMARY)
                progressCallback = onProgress
                onProgress(1024, 4096)
                gate.await()
            },
            canInstall = { true },
            installerIntent = installIntent,
        )
        runCurrent()
        assertTrue(model.state.value.visible)

        model.downloadUpdateInBackground()
        runCurrent()
        assertFalse(model.state.value.visible)
        assertTrue(model.state.value.downloading)
        assertTrue(model.state.value.backgroundDownloading)
        assertTrue(model.state.value.notice.orEmpty().contains("后台静默下载"))
        assertEquals(0.25f, model.state.value.downloadProgress!!, 1e-4f)
        assertEquals(UpdateSource.PROXY_PRIMARY, model.state.value.activeSource)

        model.consumeNotice()
        assertNull(model.state.value.notice)
        progressCallback?.invoke(3072, 4096)
        assertEquals(0.75f, model.state.value.downloadProgress!!, 1e-4f)

        val apk = tempApk()
        gate.complete(apk)
        runCurrent()
        assertFalse(model.state.value.downloading)
        assertFalse(model.state.value.backgroundDownloading)
        assertEquals(apk, model.state.value.downloadedFile)
        assertTrue(model.state.value.pendingAutoInstall)
        assertFalse(model.state.value.visible)

        val activity = RecordingActivity()
        model.deliverPendingAutoInstall(activity)
        runCurrent()
        assertFalse(model.state.value.pendingAutoInstall)
        assertEquals(1, activity.started.size)
        assertSame(installIntent, activity.started.single())
    }

    @Test fun dismissDuringForegroundDownloadMinimizesToBackgroundWithoutCancelling() = runTest {
        val gate = CompletableDeferred<File>()
        var downloadCalls = 0
        val model = createModel(
            download = { _, _, _, _ ->
                downloadCalls++
                gate.await()
            },
        )
        runCurrent()
        model.downloadUpdate()
        runCurrent()
        assertTrue(model.state.value.visible)
        assertTrue(model.state.value.downloading)
        assertFalse(model.state.value.backgroundDownloading)

        model.dismiss()
        assertFalse(model.state.value.visible)
        assertTrue(model.state.value.downloading)
        assertTrue(model.state.value.backgroundDownloading)
        assertTrue(model.state.value.notice.orEmpty().contains("后台静默下载"))

        // Re-opening checkForUpdates shows the live progress sheet without spawning a duplicate download.
        model.checkForUpdates()
        runCurrent()
        assertTrue(model.state.value.visible)
        assertFalse(model.state.value.backgroundDownloading)
        assertEquals(1, downloadCalls)

        gate.complete(tempApk())
        runCurrent()
        assertFalse(model.state.value.downloading)
        assertTrue(model.state.value.pendingAutoInstall)
    }

    @Test fun missingInstallPermissionShowsPromptThenResumesAutoInstallAfterSettingsReturn() = runTest {
        val gate = CompletableDeferred<File>()
        var allowed = false
        val installIntent = Intent("INSTALL_AFTER_GRANT")
        val permissionIntent = Intent("OPEN_PERMISSION_SETTINGS")
        val model = createModel(
            download = { _, _, _, _ -> gate.await() },
            canInstall = { allowed },
            installerIntent = installIntent,
            permissionIntent = permissionIntent,
        )
        runCurrent()
        model.downloadUpdateInBackground()
        gate.complete(tempApk())
        runCurrent()

        val activity = RecordingActivity()
        model.deliverPendingAutoInstall(activity)
        runCurrent()
        assertTrue("Dialog should surface permission prompt when ungranted", model.state.value.visible)
        assertTrue(model.state.value.installPermissionRequired)
        assertFalse(model.state.value.pendingAutoInstall)
        assertTrue("Must not abruptly jump to Settings before user confirms", activity.started.isEmpty())

        model.openInstaller(activity)
        assertEquals(1, activity.started.size)
        assertSame(permissionIntent, activity.started.last())

        allowed = true
        model.onResume(activity)
        runCurrent()
        assertEquals(2, activity.started.size)
        assertSame(installIntent, activity.started.last())
    }

    @Test fun backgroundDownloadFinishedWhileStoppedInstallsImmediatelyOnResume() = runTest {
        val gate = CompletableDeferred<File>()
        val installIntent = Intent("INSTALL_ON_RESUME")
        val model = createModel(
            download = { _, _, _, _ -> gate.await() },
            canInstall = { true },
            installerIntent = installIntent,
        )
        runCurrent()
        model.downloadUpdateInBackground()
        gate.complete(tempApk())
        runCurrent()
        assertTrue(model.state.value.pendingAutoInstall)

        val activity = RecordingActivity()
        model.onResume(activity)
        runCurrent()
        assertFalse(model.state.value.pendingAutoInstall)
        assertEquals(1, activity.started.size)
        assertSame(installIntent, activity.started.single())
    }

    @Test fun backgroundDownloadFailureSurfacesQuietNoticeAndReopensOnDemand() = runTest {
        val model = createModel(
            download = { _, _, _, _ -> throw IOException("连接已中断") },
        )
        runCurrent()
        model.downloadUpdateInBackground()
        runCurrent()

        assertFalse("Background failure must stay non-intrusive", model.state.value.visible)
        assertFalse(model.state.value.downloading)
        assertFalse(model.state.value.backgroundDownloading)
        assertFalse(model.state.value.pendingAutoInstall)
        assertNotNull(model.state.value.error)
        assertTrue(model.state.value.notice.orEmpty().contains("失败"))

        model.showUpdateDialog()
        assertTrue(model.state.value.visible)
    }

    @Test fun checkForUpdatesReopensVerifiedApkWithoutDuplicateManifestRequest() = runTest {
        var checkCalls = 0
        val apk = tempApk()
        val model = createModel(
            check = { _, _ -> checkCalls++; fixtureUpdate() },
            download = { _, _, _, _ -> apk },
            canInstall = { true },
        )
        runCurrent()
        assertEquals(1, checkCalls)

        model.downloadUpdateInBackground()
        runCurrent()
        val activity = RecordingActivity()
        model.deliverPendingAutoInstall(activity)
        runCurrent()
        assertFalse(model.state.value.visible)

        // User backed out of system installer and taps "检查更新" / "待安装" later.
        model.checkForUpdates()
        runCurrent()
        assertEquals("Existing verified APK must reopen install sheet without re-checking", 1, checkCalls)
        assertTrue(model.state.value.visible)
        assertEquals(apk, model.state.value.downloadedFile)
    }

    @Test fun cancelDownloadStopsInFlightBackgroundTransfer() = runTest {
        val gate = CompletableDeferred<File>()
        var cancelled = false
        val model = createModel(
            download = { _, _, _, _ ->
                try { gate.await() }
                catch (e: CancellationException) { cancelled = true; throw e }
            },
        )
        runCurrent()
        model.downloadUpdateInBackground()
        runCurrent()

        model.cancelDownload()
        runCurrent()
        assertTrue(cancelled)
        assertFalse(model.state.value.downloading)
        assertFalse(model.state.value.backgroundDownloading)
        assertFalse(model.state.value.pendingAutoInstall)
        assertNull(model.state.value.downloadProgress)
    }

    private class MemoryPreferences : SharedPreferences {
        private val values = linkedMapOf<String, Any>()
        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun getString(key: String?, defValue: String?): String? = values[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun getInt(key: String?, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = linkedMapOf<String, Any?>()
            private var clearFirst = false
            private fun put(key: String?, value: Any?): SharedPreferences.Editor = apply { if (key != null) pending[key] = value }
            override fun putString(key: String?, value: String?) = put(key, value)
            override fun putStringSet(key: String?, values: MutableSet<String>?) = put(key, values?.toSet())
            override fun putBoolean(key: String?, value: Boolean) = put(key, value)
            override fun putInt(key: String?, value: Int) = put(key, value)
            override fun putLong(key: String?, value: Long) = put(key, value)
            override fun putFloat(key: String?, value: Float) = put(key, value)
            override fun remove(key: String?) = put(key, null)
            override fun clear(): SharedPreferences.Editor = apply { clearFirst = true }
            override fun commit(): Boolean {
                if (clearFirst) values.clear()
                pending.forEach { (key, value) -> if (value == null) values.remove(key) else values[key] = value }
                return true
            }
            override fun apply() { commit() }
        }
    }
}
