// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Notification
import android.content.Context
import android.os.Build

/** Android 7 has no notification channels. Keep download and playback updates silent. */
@Suppress("DEPRECATION")
internal fun Context.notificationBuilder(channel: String, silent: Boolean = false): Notification.Builder =
    if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, channel)
    else Notification.Builder(this).apply {
        if (silent) setPriority(Notification.PRIORITY_LOW).setDefaults(0)
    }
