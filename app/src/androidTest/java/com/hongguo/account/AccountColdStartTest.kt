// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account

import android.content.Context
import android.content.ContextWrapper
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.account.protocol.AccountCredentialSource
import com.hongguo.account.protocol.AccountCredentials
import com.hongguo.account.protocol.CloudProfile
import com.hongguo.android.DramaCard
import com.hongguo.android.LibraryEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.security.KeyStore

@RunWith(AndroidJUnit4::class)
class AccountColdStartTest {
    /** Run with -e accountPhase write, force-stop the target, then run with -e accountPhase read. */
    @Test fun encryptedAccountSurvivesProcessRestart() {
        val phase = InstrumentationRegistry.getArguments().getString("accountPhase") ?: "roundtrip"
        require(phase in setOf("roundtrip", "write", "read"))
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = if (phase == "roundtrip") "hongguo.test.account.roundtrip" else "hongguo.test.account.coldstart"
        val directory = File(target.cacheDir, alias)
        check(directory.canonicalFile == File(target.cacheDir.canonicalFile, alias))
        val isolated = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getNoBackupFilesDir(): File = directory
        }
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val marker = File(directory, "writer.pid")
        val snapshot = File(directory, "hongguo-account.enc")
        var keepForReader = false
        try {
            if (phase != "read") {
                cleanup(directory, keys, alias)
                check(directory.mkdirs())
                val writer = AccountStore(isolated, alias)
                assertEquals(AccountDisk(), writer.load())
                writer.save(fixture(Process.myPid()))
                assertTrue(keys.containsAlias(alias))
                assertTrue(snapshot.length() > 128 * 1024)
                assertFalse(snapshot.readText(Charsets.ISO_8859_1).contains("synthetic-cold-start"))
                marker.writeText(Process.myPid().toString())
                if (phase == "write") {
                    keepForReader = true
                    return
                }
            }

            assertTrue("Missing accountPhase=write fixture", marker.isFile)
            val writerPid = marker.readText().toInt()
            if (phase == "read") assertNotEquals(writerPid, Process.myPid())
            assertTrue(keys.containsAlias(alias))
            assertTrue(snapshot.isFile)
            val reader = AccountStore(isolated, alias)
            assertEquals(fixture(writerPid), reader.load())
            reader.erase()
            assertEquals(AccountDisk(), AccountStore(isolated, alias).load())
        } finally {
            if (!keepForReader) cleanup(directory, keys, alias)
        }
    }

    private fun fixture(writerPid: Int): AccountDisk {
        val profile = CloudProfile("7100000000000000001", "冷启动测试账号-$writerPid")
        // Include a real-sized encrypted library so process restart exercises multiple Keystore updates.
        val history = (100 downTo 1).map { index ->
            LibraryEntry(DramaCard(index.toString(), "测试剧$index", "", 12, "内容简介".repeat(120)),
                episodeId = "1", episodeIndex = 1, updatedAt = index.toLong())
        }
        return AccountDisk(
            credentials = AccountCredentials(
                cookie = "sessionid=synthetic-cold-start",
                deviceId = "123456789",
                installId = "987654321",
                appDeviceCookie = "install_id=987654321; ttreq=synthetic-device",
                source = AccountCredentialSource.WEBSITE,
            ),
            profile = profile,
            accounts = mapOf(profile.id to AccountCache(history = history, syncEnabled = true, lastSyncAt = 1_700_000_000_000L)),
        )
    }

    private fun cleanup(directory: File, keys: KeyStore, alias: String) {
        try {
            check(directory.deleteRecursively())
        } finally {
            for (name in listOf(alias, "$alias.account")) {
                if (keys.containsAlias(name)) keys.deleteEntry(name)
                assertFalse(keys.containsAlias(name))
            }
        }
    }
}
