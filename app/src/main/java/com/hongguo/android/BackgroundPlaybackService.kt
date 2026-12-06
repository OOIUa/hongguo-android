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
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper

/** Lightweight callback bridge between the background media notification / MediaSession and the active player screen. */
internal object BackgroundPlaybackBridge {
    interface Listener {
        fun onTogglePlay()
        fun onNextEpisode()
        fun onPreviousEpisode()
        fun onStopBackground()
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var listener: Listener? = null

    fun attach(next: Listener?) {
        listener = next
    }

    fun dispatchTogglePlay() { mainHandler.post { listener?.onTogglePlay() } }
    fun dispatchNext() { mainHandler.post { listener?.onNextEpisode() } }
    fun dispatchPrevious() { mainHandler.post { listener?.onPreviousEpisode() } }
    fun dispatchStop() { mainHandler.post { listener?.onStopBackground() } }
}

/**
 * Keeps audio playback alive when the screen locks or the user switches apps with「后台播放」enabled,
 * and exposes lock-screen / notification-shade media controls using platform MediaSession (no extra dependencies).
 */
class BackgroundPlaybackService : Service() {
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        mediaSession = MediaSession(this, "HongguoBackgroundPlayback").apply {
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = BackgroundPlaybackBridge.dispatchTogglePlay()
                override fun onPause() = BackgroundPlaybackBridge.dispatchTogglePlay()
                override fun onSkipToNext() = BackgroundPlaybackBridge.dispatchNext()
                override fun onSkipToPrevious() = BackgroundPlaybackBridge.dispatchPrevious()
                override fun onStop() = BackgroundPlaybackBridge.dispatchStop()
            })
            isActive = true
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_TOGGLE -> {
                BackgroundPlaybackBridge.dispatchTogglePlay()
                return START_NOT_STICKY
            }
            ACTION_NEXT -> {
                BackgroundPlaybackBridge.dispatchNext()
                return START_NOT_STICKY
            }
            ACTION_PREV -> {
                BackgroundPlaybackBridge.dispatchPrevious()
                return START_NOT_STICKY
            }
            ACTION_STOP -> {
                BackgroundPlaybackBridge.dispatchStop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "红果独立版" }
        val subtitle = intent?.getStringExtra(EXTRA_SUBTITLE).orEmpty()
        val playing = intent?.getBooleanExtra(EXTRA_PLAYING, true) ?: true
        val hasPrev = intent?.getBooleanExtra(EXTRA_HAS_PREV, false) ?: false
        val hasNext = intent?.getBooleanExtra(EXTRA_HAS_NEXT, false) ?: false

        updateMediaSession(title, subtitle, playing, hasPrev, hasNext)
        val notification = buildNotification(title, subtitle, playing, hasPrev, hasNext)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: Throwable) {
            stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        mediaSession?.isActive = false
        mediaSession?.release()
        mediaSession = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun updateMediaSession(title: String, subtitle: String, playing: Boolean, hasPrev: Boolean, hasNext: Boolean) {
        val session = mediaSession ?: return
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, subtitle)
                .build()
        )
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (hasPrev) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (hasNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        val state = PlaybackState.Builder()
            .setActions(actions)
            .setState(
                if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                PlaybackState.PLAYBACK_POSITION_UNKNOWN,
                if (playing) 1f else 0f,
            )
            .build()
        session.setPlaybackState(state)
    }

    private fun buildNotification(title: String, subtitle: String, playing: Boolean, hasPrev: Boolean, hasNext: Boolean): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPending = PendingIntent.getActivity(
            this, 0, launchIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(subtitle)
            .setContentIntent(contentPending)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)

        val compactIndices = mutableListOf<Int>()
        var actionIndex = 0
        if (hasPrev) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_previous),
                    "上一集",
                    serviceAction(ACTION_PREV, 1),
                ).build()
            )
            compactIndices += actionIndex++
        }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
                if (playing) "暂停" else "播放",
                serviceAction(ACTION_TOGGLE, 2),
            ).build()
        )
        compactIndices += actionIndex++
        if (hasNext) {
            builder.addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_next),
                    "下一集",
                    serviceAction(ACTION_NEXT, 3),
                ).build()
            )
            compactIndices += actionIndex++
        }
        builder.addAction(
            Notification.Action.Builder(
                Icon.createWithResource(this, android.R.drawable.ic_menu_close_clear_cancel),
                "停止",
                serviceAction(ACTION_STOP, 4),
            ).build()
        )

        val style = Notification.MediaStyle()
            .setShowActionsInCompactView(*compactIndices.take(3).toIntArray())
        mediaSession?.sessionToken?.let { style.setMediaSession(it) }
        builder.style = style
        return builder.build()
    }

    private fun serviceAction(action: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, BackgroundPlaybackService::class.java).setAction(action)
        return PendingIntent.getService(
            this, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "后台听剧播放",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "开启后台播放后，在锁屏与通知栏控制短剧播放"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val CHANNEL_ID = "hongguo_background_playback"
        private const val NOTIFICATION_ID = 4801
        private const val ACTION_TOGGLE = "com.hongguo.android.action.BG_TOGGLE"
        private const val ACTION_NEXT = "com.hongguo.android.action.BG_NEXT"
        private const val ACTION_PREV = "com.hongguo.android.action.BG_PREV"
        private const val ACTION_STOP = "com.hongguo.android.action.BG_STOP"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_SUBTITLE = "subtitle"
        private const val EXTRA_PLAYING = "playing"
        private const val EXTRA_HAS_PREV = "has_prev"
        private const val EXTRA_HAS_NEXT = "has_next"

        fun sync(context: Context, title: String, subtitle: String, playing: Boolean, hasPrev: Boolean, hasNext: Boolean) {
            val app = context.applicationContext
            val intent = Intent(app, BackgroundPlaybackService::class.java).apply {
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_SUBTITLE, subtitle)
                putExtra(EXTRA_PLAYING, playing)
                putExtra(EXTRA_HAS_PREV, hasPrev)
                putExtra(EXTRA_HAS_NEXT, hasNext)
            }
            runCatching {
                app.startForegroundService(intent)
            }
        }

        fun stop(context: Context) {
            val app = context.applicationContext
            runCatching { app.stopService(Intent(app, BackgroundPlaybackService::class.java)) }
        }
    }
}
