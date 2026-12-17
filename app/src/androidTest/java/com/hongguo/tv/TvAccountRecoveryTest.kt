// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.tv

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountSessionStatus
import com.hongguo.account.AccountState
import com.hongguo.android.AccountConfirmationDialogs
import com.hongguo.android.AccountRecoveryActions
import com.hongguo.android.AppThemeStyle
import com.hongguo.android.HongguoTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class TvAccountRecoveryTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun onlyAnIdleSignedOutAccountCanStartAnAutomaticScan() {
        assertTrue(AccountState().canAutoStartTvQr())
        for (status in AccountSessionStatus.entries) {
            if (status != AccountSessionStatus.SIGNED_OUT) {
                assertFalse(AccountState(sessionStatus = status).canAutoStartTvQr())
            }
        }
        assertFalse(AccountState(message = "账号资料保存失败").canAutoStartTvQr())
        assertFalse(AccountState(localClearFailed = true).canAutoStartTvQr())
        assertFalse(AccountState(sessionExpired = true).canAutoStartTvQr())
        assertFalse(AccountState(busy = true).canAutoStartTvQr())
        assertEquals("查看账号状态", AccountState(sessionStatus = AccountSessionStatus.RESTORING).tvAccountAction())
        assertEquals("验证账号", AccountState(sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION).tvAccountAction())
    }

    @Test fun readFailureOffersRetryAndRequiresSeparateConfirmationBeforeClearing() {
        val user = AccountState(sessionStatus = AccountSessionStatus.NEEDS_VERIFICATION, localReadFailed = true)
        assertEquals("恢复本机账号", user.tvAccountAction())
        assertFalse(user.canAutoStartTvQr())
        var retries = 0
        var clears = 0
        var confirming by mutableStateOf(false)
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                Column {
                    AccountRecoveryActions(user, onRetry = { retries++ }) { confirming = true }
                }
                AccountConfirmationDialogs(
                    logoutRequested = confirming, onDismissLogout = { confirming = false },
                    onLogout = {
                        clears++
                        confirming = false
                    },
                    removeTarget = null, onDismissRemove = {}, onRemove = {}, localReset = true,
                )
            }
        }
        compose.onNodeWithText("重新读取本机账号").performClick()
        compose.onNodeWithTag("account_logout_confirm").assertDoesNotExist()
        compose.onNodeWithTag("account_clear_saved").performClick()
        compose.onNodeWithText("取消").performClick()
        compose.runOnIdle {
            assertEquals(1, retries)
            assertEquals(0, clears)
        }
        compose.onNodeWithTag("account_clear_saved").performClick()
        compose.onNodeWithTag("account_logout_confirm").performClick()
        compose.runOnIdle { assertEquals(1, clears) }
    }

    @Test fun expiredSessionShowsTheReasonUntilTheUserRequestsANewCode() {
        var user by mutableStateOf(AccountState(sessionExpired = true, message = "登录信息已过期"))
        var requests = 0
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                TvQrLogin(user, onRequest = { requests++ }, onOther = {}, onBack = {})
            }
        }
        compose.onNodeWithText("登录信息已过期").assertExists()
        compose.runOnIdle { user = user.copy(message = null) }
        compose.onNodeWithText("账号登录已失效").assertExists()
        compose.runOnIdle { assertEquals(0, requests) }
        compose.onNodeWithTag("tv_login_retry_qr").performClick()
        compose.runOnIdle { assertEquals(1, requests) }
    }

    @Test fun remoteCanOptInToProgressSyncWithoutChangingItOnEntry() {
        var enabled by mutableStateOf(false)
        compose.setContent {
            HongguoTheme(AppThemeStyle.IMMERSIVE, dark = true, applyToWindow = false) {
                TvAccountSyncDialog(enabled, pending = 0, onToggle = { enabled = it }, onDismiss = {})
            }
        }
        val toggle = compose.onNodeWithTag("tv_account_toggle_sync")
        toggle.assertTextContains("开启同步")
        compose.onNodeWithTag("tv_account_sync_back").assertIsFocused()
            .performKeyInput { pressKey(Key.DirectionRight) }
        toggle.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { assertTrue(enabled) }
        toggle.assertTextContains("关闭同步").performClick()
        compose.runOnIdle { assertFalse(enabled) }
    }
}
