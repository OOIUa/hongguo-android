// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.hongguo.account.AccountState
import com.hongguo.account.AccountViewModel
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AccountPhoneInputTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun pasteSelectsTheRegionAndManualSelectionNeverTruncatesTheDraft() {
        val model = compose.runOnIdle { ViewModelProvider(compose.activity)[AccountViewModel::class.java] }
        compose.setContent {
            HongguoTheme(applyToWindow = false) { AccountLoginMethods(AccountState(), model) }
        }
        val phone = compose.onNodeWithTag("account_phone")
        val send = compose.onNodeWithTag("account_sms_send")
        phone.performTextReplacement("+886 0912-345-678")
        compose.onNodeWithText("+886", useUnmergedTree = true).assertExists()
        phone.assertTextContains("0912345678")
        send.assertIsEnabled()

        compose.onNodeWithTag("account_phone_region", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("account_phone_region_852").performScrollTo().performClick()
        phone.assertTextContains("0912345678")
        send.assertIsNotEnabled()

        phone.performTextReplacement("00886 912 345 678")
        compose.onNodeWithText("+886", useUnmergedTree = true).assertExists()
        phone.assertTextContains("912345678")
        send.assertIsEnabled()

        phone.performTextReplacement("+86 13800138000")
        send.assertIsEnabled()
        compose.onNodeWithTag("account_phone_region", useUnmergedTree = true).performClick()
        compose.onNodeWithTag("account_phone_region_1").performScrollTo().performClick()
        phone.assertTextContains("13800138000")
        send.assertIsNotEnabled()
    }
}
