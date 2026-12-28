package com.hongguo.android

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.account.AccountDisk
import com.hongguo.account.AccountReadFailure
import com.hongguo.account.AccountReadStage
import com.hongguo.account.AccountStore
import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.account.protocol.DeviceRegister
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(AndroidJUnit4::class)
class AccountSecurityDeviceTest {
    @Test fun crossProcessLoginResultIsOneUseAndHasNoCookieExtra() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        ActivityScenario.launch<AccountHandoffHostActivity>(Intent(context, AccountHandoffHostActivity::class.java)).use { scenario ->
            lateinit var completed: CountDownLatch
            scenario.onActivity { completed = it.completed }
            assertTrue("Cross-process result must arrive", completed.await(15, TimeUnit.SECONDS))
            scenario.onActivity { activity ->
                val data = activity.handoffResult
                assertNotNull(data)
                assertFalse(data!!.extras!!.keySet().any { data.extras?.get(it) is String })
                assertEquals("sessionid=synthetic-device-test", OfficialLoginActivity.consumeCookie(data))
                assertNull(OfficialLoginActivity.consumeCookie(data))
            }
        }
    }

    private fun withTestStore(test: (Context, String, KeyStore) -> Unit) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "hongguo.test.${UUID.randomUUID()}"
        val directory = File(context.cacheDir, alias).apply { check(mkdirs()) }
        val isolated = object : ContextWrapper(context) {
            override fun getApplicationContext() = this
            override fun getNoBackupFilesDir() = directory
        }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            test(isolated, alias, keys)
        } finally {
            directory.deleteRecursively()
            for (name in listOf(alias, "$alias.account", "$alias.missing", "$alias.missing.account")) {
                if (keys.containsAlias(name)) keys.deleteEntry(name)
            }
        }
    }

    @Test fun keystoreSnapshotHasNoPlaintextAndRejectsTampering() = withTestStore { context, alias, _ ->
        val store = AccountStore(context, alias)
        val disk = AccountDisk(AccountCredentials("sessionid=synthetic-encryption-test", "123456789", "987654321",
            appDeviceCookie = "store-region=synthetic-device-cookie"),
            CloudProfile("Hg_Test:#opaque/+001=", "加密验证账号"),
            accounts = mapOf("Hg_Test:#opaque/+001=" to com.hongguo.account.AccountCache()))
        store.save(disk)
        assertEquals(disk.credentials, store.load().credentials)
        assertEquals(disk.profile, store.load().profile)
        val encrypted = File(context.noBackupFilesDir, "hongguo-account.enc")
        val original = encrypted.readBytes()
        assertFalse(String(original, Charsets.ISO_8859_1).contains("synthetic-encryption-test"))
        assertFalse(String(original, Charsets.ISO_8859_1).contains("synthetic-device-cookie"))
        val corrupted = original.clone().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        encrypted.writeBytes(corrupted)
        assertThrows(IOException::class.java) { store.load() }
        assertThrows(IOException::class.java) { store.save(AccountDisk()) }
        assertArrayEquals(corrupted, encrypted.readBytes())
        encrypted.writeBytes(original)
        assertEquals(disk, store.load())
        store.save(disk.copy(smsRetryAt = 123))
        assertEquals(123L, store.load().smsRetryAt)
    }

    @Test fun legacyBackupAndTemporarilyMissingKeyPreserveTheAccount() = withTestStore { context, alias, keys ->
        val disk = AccountDisk(AccountCredentials("sessionid=synthetic-qr", "123456789", "987654321"),
            CloudProfile("42", "测试账号"))
        val file = File(context.noBackupFilesDir, "hongguo-account.enc")
        AccountStore(context, alias).save(disk)
        val original = file.readBytes()
        assertTrue(file.renameTo(File(file.path + ".bak")))
        // Use an unknown test alias to simulate an unavailable key without deleting the real test key.
        val absent = "$alias.missing"
        assertThrows(IOException::class.java) { AccountStore(context, absent).load() }
        assertThrows(IOException::class.java) { AccountStore(context, absent).save(AccountDisk()) }
        assertFalse(keys.containsAlias(absent))
        assertFalse(keys.containsAlias("$absent.account"))
        assertArrayEquals(original, file.readBytes())
        assertEquals(disk, AccountStore(context, alias).load())
    }

    @Test fun clearingOnlyTheAccountPreservesSmsAndAllowsLoginAgain() = withTestStore { context, alias, keys ->
        val store = AccountStore(context, alias)
        val registration = DeviceRegister.Registered("123456789", "987654321",
            device = mapOf("cdid" to "fixture-c", "openudid" to "fixture-o", "clientudid" to "fixture-u"))
        assertEquals(registration, store.smsDeviceRegistration { registration }.obtain())
        val sms = File(context.noBackupFilesDir, "hongguo-sms-device.enc")
        val original = sms.readBytes()
        val disk = AccountDisk(AccountCredentials("sessionid=synthetic-qr", "123456789", "987654321"),
            CloudProfile("42", "测试账号"))
        store.save(disk)
        store.erase()
        assertEquals(AccountDisk(), store.load())
        assertEquals(registration, AccountStore(context, alias).smsDeviceRegistration { error("Unexpected registration") }.obtain())

        // Simulate a permanently lost installation key, scoped to this test's unique alias.
        store.save(disk)
        keys.deleteEntry(alias)
        assertThrows(IOException::class.java) { store.load() }
        assertFalse(keys.containsAlias(alias))
        store.erase()
        store.save(disk)
        assertEquals(disk, AccountStore(context, alias).load())
        assertFalse(keys.containsAlias(alias))
        assertArrayEquals(original, sms.readBytes())
    }

    @Test fun existingButUnusableKeyIsNotReplacedWhenSavingANewAccount() = withTestStore { context, alias, keys ->
        // An isolated decrypt-only key simulates an installation key that cannot encrypt a new snapshot.
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        val disk = AccountDisk(AccountCredentials("sessionid=synthetic-qr", "123456789", "987654321"),
            CloudProfile("42", "测试账号"))
        AccountStore(context, alias).save(disk)
        assertTrue(keys.containsAlias(alias))
        assertTrue(keys.containsAlias("$alias.account"))
        assertEquals(disk, AccountStore(context, alias).load())
    }

    @Test fun originalAccountKeyStillAuthenticatesWhenSeparateAliasBecomesVisible() = withTestStore { context, alias, keys ->
        val disk = AccountDisk(AccountCredentials("sessionid=synthetic-qr", "123456789", "987654321"),
            CloudProfile("42", "测试账号"))
        val file = File(context.noBackupFilesDir, "hongguo-account.enc")
        AccountStore(context, alias).save(disk)
        val original = file.readBytes()
        // Model a v1 write made while only the shared installation alias was visible.
        KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder("$alias.account", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
        val reader = AccountStore(context, alias)
        assertEquals(disk, reader.load())
        assertArrayEquals(original, file.readBytes())

        val corrupted = original.clone().also { it[it.lastIndex] = (it.last().toInt() xor 1).toByte() }
        file.writeBytes(corrupted)
        assertEquals(AccountReadStage.INTEGRITY, assertThrows(AccountReadFailure::class.java) { reader.load() }.stage)
        assertThrows(IOException::class.java) { reader.save(AccountDisk()) }
        assertArrayEquals(corrupted, file.readBytes())

        file.writeBytes(original)
        assertEquals(disk, reader.load())
        reader.save(disk.copy(smsRetryAt = 456))
        keys.deleteEntry(alias)
        assertEquals(disk.copy(smsRetryAt = 456), AccountStore(context, alias).load())
    }

    @Test fun officialLoginNavigationKeepsAnExactHttpsOrigin() {
        assertTrue(OfficialLoginActivity.isOfficialNavigation(Uri.parse("https://hongguoduanju.com/")))
        listOf("http://hongguoduanju.com/", "https://hongguoduanju.com.example.com/",
            "https://hongguoduanju.com@evil.example/", "https://hongguoduanju.com:8443/",
            "file:///data/data/com.hongguo.android/", "javascript:alert(1)").forEach {
            assertFalse(it, OfficialLoginActivity.isOfficialNavigation(Uri.parse(it)))
        }
        assertTrue(OfficialLoginActivity.isAllowedFrameNavigation(Uri.parse("https://verify.example/challenge"), false))
        assertFalse(OfficialLoginActivity.isAllowedFrameNavigation(Uri.parse("https://verify.example/challenge"), true))
        assertFalse(OfficialLoginActivity.isAllowedFrameNavigation(Uri.parse("http://verify.example/challenge"), false))
    }
}
