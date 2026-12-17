package com.hongguo.android

import android.app.Activity
import android.app.Application
import android.os.Build
import android.os.Bundle
import com.hongguo.account.AccountRepository
import com.hongguo.api.playback.AndroidPlaybackProfile
import com.hongguo.api.playback.UpstreamVideoTab
import com.hongguo.api.service.AppSource
import com.hongguo.api.service.PlaybackDevice
import com.hongguo.api.util.Config
import java.security.SecureRandom
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class HongguoApplication : Application() {
    /** The media and account requesters share lifecycle, never credentials or device identity. */
    val accountRepository: AccountRepository by lazy { AccountRepository(this) }

    internal val localReservations by lazy {
        val reminders = ReservationReminder(this)
        LocalReservationController(
            CoroutineScope(SupervisorJob() + Dispatchers.IO),
            LocalReservationFile(noBackupFilesDir.resolve("local_reservations.json")),
            ReservationLookup(DramaRepository())::check, reminders::post, reminders::cancel,
        )
    }

    // Phone and TV activities hand off the same device-level viewing session.
    internal val watchStats by lazy { WatchStatsStore(this) }
    internal val watchTimeTracker by lazy { WatchTimeTracker(watchStats) }

    override fun onCreate() {
        super.onCreate()
        val preferences = getSharedPreferences("installation", MODE_PRIVATE)
        val deviceId = preferences.getString("device_id", null) ?: run {
            val random = SecureRandom()
            val number = (random.nextLong().ushr(1) % 9_000_000_000_000_000L) + 1_000_000_000_000_000L
            number.toString().also { preferences.edit().putString("device_id", it).apply() }
        }
        val hardware = AndroidPlaybackProfile.Hardware(Build.MODEL, Build.BRAND, Build.MANUFACTURER)
        AndroidPlaybackProfile.setCurrentHardware(hardware)
        val config = assets.open("upstream.json").bufferedReader().use { it.readText() }
        Config.initialize(config, cacheDir.resolve("media").absolutePath, deviceId, hardware)
        AppSource.initializePlaybackIdentityStorage(noBackupFilesDir, hardware)
        // Older Android releases cannot isolate the official login process's WebView profile.
        if (Build.VERSION.SDK_INT >= 28 && getProcessName() == packageName) {
            UpstreamVideoTab.engine = WebViewTabEngine(this)
        }
        PlaybackDevice.initializeRecommendationIdentityStorage(noBackupFilesDir, hardware)
        registerActivityLifecycleCallbacks(RecommendationVisibility())
    }

    private class RecommendationVisibility : Application.ActivityLifecycleCallbacks {
        private val visibleActivities = mutableSetOf<Activity>()

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            // Allow initial recommendation loading before the first Activity reaches onStart.
            markVisible(activity)
        }

        override fun onActivityStarted(activity: Activity) = markVisible(activity)
        override fun onActivityStopped(activity: Activity) = markHidden(activity)
        override fun onActivityDestroyed(activity: Activity) = markHidden(activity)
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        private fun markVisible(activity: Activity) {
            // The isolated login process only hosts its WebView.
            if (activity is OfficialLoginActivity) return
            if (visibleActivities.add(activity) && visibleActivities.size == 1) {
                PlaybackDevice.setRecommendationForeground(true)
            }
        }

        private fun markHidden(activity: Activity) {
            if (visibleActivities.remove(activity) && visibleActivities.isEmpty()) {
                PlaybackDevice.setRecommendationForeground(false)
            }
        }
    }
}
