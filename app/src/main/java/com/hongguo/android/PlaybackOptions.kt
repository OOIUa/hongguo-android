// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.content.SharedPreferences
import androidx.core.content.edit

data class PlaybackOptions(
    val alongsideApps: Boolean = false,
) {
    internal fun save(prefs: SharedPreferences) {
        prefs.edit {
            putBoolean("play_alongside_apps", alongsideApps)
        }
    }

    companion object {
        internal fun read(prefs: SharedPreferences): PlaybackOptions {
            return PlaybackOptions(
                prefs.getBoolean("play_alongside_apps", false),
            )
        }
    }
}
