// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountViewModel
import com.hongguo.account.protocol.RelatedWork
import com.hongguo.account.protocol.Series
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalReservationFlowTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun guestCanReserveAndRemoveRelatedWorkAcrossStorageReads() {
        val provider = ViewModelProvider(compose.activity)
        val activity = compose.activity
        val path = kotlin.io.path.createTempFile(activity.cacheDir.toPath(), "reservation", ".json").toFile()
        path.delete()
        val file = LocalReservationFile(path)
        val local = LocalReservationController(CoroutineScope(activity.lifecycleScope.coroutineContext + Dispatchers.IO),
            file, { it }, { _, _ -> error("Unexpected notification") }, {})
        val factory = viewModelFactory { initializer { AccountViewModel(activity.application, local) } }
        val account = compose.runOnIdle { ViewModelProvider(activity, factory)[AccountViewModel::class.java] }
        val model = compose.runOnIdle { provider[HongguoViewModel::class.java] }
        assumeTrue(account.state.value.sessionStatus == AccountSessionStatus.SIGNED_OUT)
        account.checkLocalReservations()
        compose.waitUntil(5_000) { account.localState.value.ready }
        val id = "98765432101029011"
        val item = RelatedWork(Series(id, "本机预约测试"), "", true, releaseText = "预计12月30日上线")
        val session = account.sessionKey
        compose.setContent {
            HongguoTheme(applyToWindow = false) {
                RelatedWorksSection(HongguoUiState(related = listOf(item)), model, account)
            }
        }
        val reserve = compose.onNodeWithTag("related_reserve_$id")
        try {
            reserve.assertTextContains("本机预约").performClick()
            compose.onNodeWithText("在本机预约？").assertExists()
            compose.onNodeWithTag("related_reserve_confirm").performClick()
            compose.waitUntil(5_000) { account.reservationState.value.localReservationIds.values.contains(id) }
            val saved = file.read().entries.single()
            assertEquals(id, saved.id)
            assertEquals(item.releaseText, saved.releaseText)
            assertTrue(account.state.value.reservations.isEmpty())
            reserve.assertTextContains("取消预约").performClick()
            compose.onNodeWithTag("reservation_cancel_local_confirm").performClick()
            compose.waitUntil(5_000) { account.reservationState.value.reservations.isEmpty() }
            assertTrue(file.read().entries.isEmpty())
            reserve.assertTextContains("本机预约")
        } finally {
            if (account.localState.value.entries.isNotEmpty()) account.cancelLocalReservation(id, session)
            compose.waitUntil(5_000) { account.localState.value.entries.isEmpty() }
            path.delete()
        }
    }
}
