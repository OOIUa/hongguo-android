// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.service.notification.StatusBarNotification
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Use an isolated AVD. Grant POST_NOTIFICATIONS before running the posting test on Android 13+. */
@RunWith(AndroidJUnit4::class)
class ReservationReminderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val manager = requireNotNull(context.getSystemService(NotificationManager::class.java))

    @Before
    fun emulatorOnly() {
        assumeTrue("Requires an Android emulator", Build.HARDWARE in setOf("ranchu", "goldfish"))
    }

    @Test
    fun postsPrivateLocalNotificationsAndCancelsOnlyTheRequestedReservation() {
        assumeTrue("Allow app notifications on the test AVD first", manager.areNotificationsEnabled())
        val reminder = ReservationReminder(context)
        val first = testCard()
        val second = testCard()
        try {
            assertTrue(reminder.post(first.id, first))
            await("Missing reservation reminder") { active(first) != null }
            val entry = requireNotNull(active(first))
            val note = entry.notification
            assertEquals("hongguo_reservation_releases", note.channelId)
            assertEquals(Notification.VISIBILITY_SECRET, note.visibility)
            assertTrue(note.flags and Notification.FLAG_LOCAL_ONLY != 0)
            assertTrue(note.flags and Notification.FLAG_AUTO_CANCEL != 0)
            assertTrue(note.flags and Notification.FLAG_ONLY_ALERT_ONCE != 0)
            assertFalse(entry.tag.orEmpty().contains(first.id))

            // Look up the existing action without creating a PendingIntent or starting MainActivity.
            val route = Intent(context, MainActivity::class.java).setAction(ReservationReminder.ACTION_OPEN)
            val expected = PendingIntent.getActivity(
                context, entry.id, route, PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
            )
            assertNotNull(expected)
            assertEquals(expected, note.contentIntent)
            if (Build.VERSION.SDK_INT >= 31) assertTrue(requireNotNull(note.contentIntent).isImmutable)

            assertTrue(reminder.post(second.id, second))
            await("Missing second reservation reminder") { active(second) != null }
            assertNotNull(active(first))
            reminder.cancel(first.id)
            await("Cancelled reminder still present") { active(first) == null }
            assertNotNull(active(second))
            reminder.cancel(second.id)
            await("Second reminder still present") { active(second) == null }
        } finally {
            reminder.cancel(first.id)
            reminder.cancel(second.id)
        }
    }

    @Test
    @SdkSuppress(minSdkVersion = 33)
    fun deniedPermissionDoesNotPostOrThrow() {
        // Revoking the actual permission could kill the instrumentation process.
        val denied = object : ContextWrapper(context) {
            override fun getApplicationContext(): Context = this
            override fun checkSelfPermission(permission: String): Int =
                if (permission == Manifest.permission.POST_NOTIFICATIONS) PackageManager.PERMISSION_DENIED
                else super.checkSelfPermission(permission)
        }
        val reminder = ReservationReminder(denied)
        val card = testCard()
        try {
            assertFalse(reminder.post(card.id, card))
            assertNull(active(card))
        } finally {
            reminder.cancel(card.id)
        }
    }

    private fun testCard(): DramaCard {
        val id = UUID.randomUUID().toString()
        return DramaCard(id, "测试预约${id.take(8)}", "", 1, "")
    }

    private fun active(card: DramaCard): StatusBarNotification? =
        manager.activeNotifications.firstOrNull {
            it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() == "《${card.title}》已上线"
        }

    private fun await(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 5_000
        while (!condition()) {
            if (SystemClock.elapsedRealtime() >= deadline) throw AssertionError(message)
            SystemClock.sleep(40)
        }
    }
}
