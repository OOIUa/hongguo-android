// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import kotlin.math.roundToInt

internal data class DownloadNotificationState(
    val title: String,
    val subtitle: String,
    val progressPercent: Int?,
    val activeCount: Int,
    val queuedCount: Int,
)

internal interface DownloadServiceController {
    fun onPauseAllFromNotification()
    fun onCancelAllFromNotification()
}

/**
 * Foreground service keeping offline drama downloads alive when the app is backgrounded or the screen turns off,
 * while surfacing live progress, transfer speed, and quick pause/cancel controls in the notification shade.
 */
class OfflineDownloadService : Service() {
    private var published: DownloadNotificationState? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PAUSE_ALL -> {
                controller?.onPauseAllFromNotification()
                return START_NOT_STICKY
            }
            ACTION_CANCEL_ALL -> {
                controller?.onCancelAllFromNotification()
                return START_NOT_STICKY
            }
            ACTION_SYNC -> {
                val initial = pendingStart
                pendingStart = null
                val desired = requestedState
                val notification = desired ?: initial ?: DownloadNotificationState(
                    title = "正在准备离线下载",
                    subtitle = "有个果",
                    progressPercent = null,
                    activeCount = 0,
                    queuedCount = 0,
                )
                if (publish(notification, starting = true) && desired != null) {
                    running = this
                } else {
                    stopSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        // Android 15+ limits dataSync foreground services; pause gracefully instead of crashing.
        controller?.onPauseAllFromNotification()
        stop()
        stopSelf()
    }

    private fun publish(state: DownloadNotificationState, starting: Boolean = false): Boolean {
        if (!starting && published == state) return true
        val notification = buildNotification(state)
        return try {
            if (starting) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            } else {
                getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, notification)
            }
            published = state
            true
        } catch (_: RuntimeException) {
            if (running === this) running = null
            stopSelf()
            false
        }
    }

    override fun onDestroy() {
        if (running === this) running = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun buildNotification(state: DownloadNotificationState): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_DOWNLOADS, true)
        }
        val contentPending = PendingIntent.getActivity(
            this, 4901, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = notificationBuilder(CHANNEL_ID, silent = true)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(state.title)
            .setContentText(state.subtitle)
            .setContentIntent(contentPending)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_PROGRESS)

        val percent = state.progressPercent
        if (percent == null) {
            builder.setProgress(100, 0, true)
        } else {
            builder.setProgress(100, percent.coerceIn(0, 100), false)
        }

        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                "全部暂停",
                serviceAction(ACTION_PAUSE_ALL, 4902),
            ).build()
        )
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "全部取消",
                serviceAction(ACTION_CANCEL_ALL, 4903),
            ).build()
        )
        return builder.build()
    }

    private fun serviceAction(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, OfflineDownloadService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT < 26) return
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "离线视频下载",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "离线缓存短剧时在通知栏显示实时进度与暂停控制"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        internal const val EXTRA_OPEN_DOWNLOADS = "com.hongguo.android.extra.OPEN_DOWNLOADS"
        private const val CHANNEL_ID = "hongguo_offline_downloads"
        private const val NOTIFICATION_ID = 4901
        private const val ACTION_SYNC = "com.hongguo.android.action.DL_SYNC"
        private const val ACTION_PAUSE_ALL = "com.hongguo.android.action.DL_PAUSE_ALL"
        private const val ACTION_CANCEL_ALL = "com.hongguo.android.action.DL_CANCEL_ALL"

        private val mainHandler = Handler(Looper.getMainLooper())
        @Volatile private var controller: DownloadServiceController? = null
        private var requestedState: DownloadNotificationState? = null
        private var pendingStart: DownloadNotificationState? = null
        private var running: OfflineDownloadService? = null

        internal fun attachController(next: DownloadServiceController?) {
            controller = next
        }

        internal fun sync(context: Context, state: DownloadNotificationState) {
            val app = context.applicationContext
            mainHandler.post {
                requestedState = state
                running?.let { service ->
                    service.publish(state)
                    return@post
                }
                if (pendingStart != null) return@post
                pendingStart = state
                val intent = Intent(app, OfflineDownloadService::class.java).setAction(ACTION_SYNC)
                runCatching { androidx.core.content.ContextCompat.startForegroundService(app, intent) }.onFailure { pendingStart = null }
            }
        }

        internal fun stop() {
            mainHandler.post {
                requestedState = null
                val service = running ?: return@post
                running = null
                service.stopSelf()
            }
        }

        internal fun buildState(active: List<OfflineDownload>, queuedCount: Int, totalSpeed: Long): DownloadNotificationState {
            val first = active.first()
            val title = if (active.size == 1) {
                "正在下载《${first.series.title}》第 ${first.episode.index} 集"
            } else {
                "正在同时下载 ${active.size} 集"
            }
            val progressList = active.mapNotNull { it.progress?.takeIf(Float::isFinite) }
            val avgPercent = if (progressList.isEmpty()) null else (progressList.average() * 100.0).roundToInt().coerceIn(0, 100)
            val parts = buildList {
                if (avgPercent != null) add("$avgPercent%")
                if (totalSpeed > 0L) add(formatDownloadSpeed(totalSpeed))
                if (active.size == 1 && first.totalBytes > 0L) {
                    add("${CacheStorage.formatBytes(first.downloadedBytes)} / ${CacheStorage.formatBytes(first.totalBytes)}")
                } else if (active.size > 1) {
                    add("《${first.series.title}》第 ${first.episode.index} 集")
                }
                if (queuedCount > 0) add("待下 $queuedCount 集")
            }
            return DownloadNotificationState(
                title = title,
                subtitle = parts.joinToString(" · ").ifEmpty { "准备片源中…" },
                progressPercent = avgPercent,
                activeCount = active.size,
                queuedCount = queuedCount,
            )
        }
    }
}

internal fun formatDownloadSpeed(bytesPerSec: Long): String {
    if (bytesPerSec <= 0L) return ""
    val kb = bytesPerSec / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.ROOT, "%.0f KB/s", kb.coerceAtLeast(1.0))
    val mb = kb / 1024.0
    return String.format(java.util.Locale.ROOT, "%.1f MB/s", mb)
}
