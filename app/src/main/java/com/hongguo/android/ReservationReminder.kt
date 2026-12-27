// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.hongguo.account.AccountViewModel
import java.util.UUID

private const val CHANNEL_ID = "hongguo_reservation_releases"
private const val CHANNEL_NAME = "预约剧上线提醒"
private const val NOTIFICATION_ID = 4904

private enum class ReminderAccess { ALLOWED, REQUEST_PERMISSION, APP_BLOCKED, CHANNEL_BLOCKED }

private fun Context.reminderAccess(createChannel: Boolean = false): ReminderAccess {
    if (Build.VERSION.SDK_INT >= 33 &&
        checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    ) return ReminderAccess.REQUEST_PERMISSION
    val manager = getSystemService(NotificationManager::class.java) ?: return ReminderAccess.APP_BLOCKED
    if (!manager.areNotificationsEnabled()) return ReminderAccess.APP_BLOCKED
    if (Build.VERSION.SDK_INT < 26) return ReminderAccess.ALLOWED
    var channel = manager.getNotificationChannel(CHANNEL_ID)
    if (createChannel && channel == null) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
                description = "本机预约的剧集上线时发送通知"
            },
        )
        // A recreated channel can retain its prior blocked setting.
        channel = manager.getNotificationChannel(CHANNEL_ID) ?: return ReminderAccess.APP_BLOCKED
    }
    return if (channel?.importance == NotificationManager.IMPORTANCE_NONE) {
        ReminderAccess.CHANNEL_BLOCKED
    } else ReminderAccess.ALLOWED
}

@Composable
internal fun ReservationReminderControl(model: AccountViewModel) {
    val state by model.localState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var access by remember(context) { mutableStateOf(context.reminderAccess()) }
    var pending by rememberSaveable { mutableStateOf(false) }
    var denied by rememberSaveable { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        access = context.reminderAccess()
    }

    // Only an explicit opt-in can enable reminders. Returning from another settings screen cannot.
    fun finishRequest(granted: Boolean) {
        if (!pending) return
        pending = false
        access = context.reminderAccess()
        denied = !granted || access != ReminderAccess.ALLOWED
        if (!denied && !model.localState.value.remindersEnabled) model.setReservationReminders(true)
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        finishRequest(it)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        // Android's settings activities do not return a meaningful result code.
        finishRequest(true)
    }
    fun openSettings() {
        val intent = if (Build.VERSION.SDK_INT < 26) {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri())
        } else if (access == ReminderAccess.CHANNEL_BLOCKED) {
            Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_CHANNEL_ID, CHANNEL_ID)
        } else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        pending = true
        try {
            if (Build.VERSION.SDK_INT >= 26) intent.putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            settings.launch(intent)
        } catch (_: RuntimeException) {
            try {
                settings.launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${context.packageName}".toUri()))
            } catch (_: RuntimeException) {
                finishRequest(false)
                Toast.makeText(context, "请在系统设置中允许有个果发送通知", Toast.LENGTH_LONG).show()
            }
        }
    }

    val blocked = (denied || state.remindersEnabled) && access != ReminderAccess.ALLOWED
    Column {
        SettingSwitch(
            title = "上线提醒",
            subtitle = when {
                !blocked -> "打开应用时检查本机预约，有新剧上线时发送通知。"
                access == ReminderAccess.CHANNEL_BLOCKED -> "请在系统设置中开启「$CHANNEL_NAME」通知。"
                else -> "系统通知未开启，暂时收不到上线提醒。"
            },
            checked = state.remindersEnabled,
            enabled = state.ready && !pending,
            tag = "reservation_reminders",
        ) { enabled ->
            denied = false
            access = context.reminderAccess()
            when {
                !enabled -> model.setReservationReminders(false)
                access == ReminderAccess.ALLOWED -> model.setReservationReminders(true)
                access == ReminderAccess.REQUEST_PERMISSION && Build.VERSION.SDK_INT >= 33 -> {
                    pending = true
                    try {
                        permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    } catch (_: RuntimeException) {
                        finishRequest(false)
                    }
                }
                else -> openSettings()
            }
        }
        if (blocked) {
            TextButton(
                onClick = { openSettings() },
                enabled = state.ready && !pending,
                modifier = Modifier.padding(start = 8.dp).testTag("reservation_notification_settings"),
            ) { Text("通知设置") }
        }
    }
}

internal class ReservationReminder(context: Context) {
    private val app = context.applicationContext

    fun post(id: String, card: DramaCard): Boolean {
        if (id.isBlank()) return false
        return try {
            if (app.reminderAccess(createChannel = true) != ReminderAccess.ALLOWED) return false
            val manager = app.getSystemService(NotificationManager::class.java) ?: return false
            val open = Intent(app, MainActivity::class.java).apply {
                action = ACTION_OPEN
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val title = card.title.filterNot(Char::isISOControl).trim().take(80)
            val notification = app.notificationBuilder(CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_launcher_monochrome)
                .setContentTitle(if (title.isEmpty()) "你预约的剧已上线" else "《$title》已上线")
                .setContentText("点击查看我的预约")
                .setContentIntent(PendingIntent.getActivity(app, NOTIFICATION_ID, open, PendingIntent.FLAG_IMMUTABLE))
                .setCategory(Notification.CATEGORY_REMINDER)
                .setVisibility(Notification.VISIBILITY_SECRET)
                .setLocalOnly(true)
                .setOnlyAlertOnce(true)
                .setAutoCancel(true)
                .build()
            manager.notify(tag(id), NOTIFICATION_ID, notification)
            true
        } catch (_: RuntimeException) {
            // Notification access can be revoked between the check and notify().
            false
        }
    }

    fun cancel(id: String) {
        try {
            app.getSystemService(NotificationManager::class.java)?.cancel(tag(id), NOTIFICATION_ID)
        } catch (_: RuntimeException) {
            // A notification service error must not prevent removing the local reservation.
        }
    }

    private fun tag(id: String) = UUID.nameUUIDFromBytes(id.toByteArray()).toString()

    companion object {
        const val ACTION_OPEN = "com.hongguo.android.OPEN_RESERVATIONS"
    }
}
