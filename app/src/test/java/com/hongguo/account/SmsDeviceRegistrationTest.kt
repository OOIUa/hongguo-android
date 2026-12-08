package com.hongguo.account

import com.hongguo.account.protocol.AccountProtocolException
import com.hongguo.account.protocol.AccountVerificationStage
import com.hongguo.account.protocol.DeviceRegister
import kotlinx.coroutines.CancellationException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit.SECONDS
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

class SmsDeviceRegistrationTest {
    private val device = DeviceRegister.Registered(
        "9723456789012345601", "9823456789012345601",
        cookies = mapOf("ttreq" to "registered-fixture", "store-region" to "cn", "sessionid" to "ignore-fixture"),
        device = mapOf("cdid" to "opaque-cdid", "openudid" to "opaque-openudid", "clientudid" to "opaque-clientudid",
            "apk_first_install_time" to "1700000000000", "device_type" to "Fixture"),
    )
    private val expected = device.copy(cookies = device.cookies - "sessionid")

    @Test fun installationFileRoundTripsFullDeviceAcrossProviderInstances() {
        var stored: String? = null
        val initial = SmsDeviceRegistration({ stored }, { stored = it }) { device }
        assertEquals(expected, initial.obtain())
        val reopened = SmsDeviceRegistration({ stored }, { error("unexpected write") }) { error("unexpected registration") }
        assertEquals(expected, reopened.obtain())
    }

    @Test fun concurrentAttemptsInDifferentProvidersRegisterAndSaveOnlyOnce() {
        val value = AtomicReference<String?>()
        val registrations = AtomicInteger()
        val writes = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val waiting = CountDownLatch(1)
        val executor = Executors.newFixedThreadPool(2)
        fun provider() = SmsDeviceRegistration(value::get, { value.set(it); writes.incrementAndGet() }) {
            registrations.incrementAndGet()
            entered.countDown()
            assertTrue(release.await(5, SECONDS))
            device
        }
        try {
            val first = executor.submit<DeviceRegister.Registered> { provider().obtain() }
            assertTrue(entered.await(5, SECONDS))
            val second = executor.submit<DeviceRegister.Registered> {
                waiting.countDown()
                provider().obtain()
            }
            assertTrue(waiting.await(5, SECONDS))
            release.countDown()
            assertEquals(expected, first.get(5, SECONDS))
            assertEquals(expected, second.get(5, SECONDS))
            assertEquals(1, registrations.get())
            assertEquals(1, writes.get())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun registrationRejectionAndStorageFailureDoNotRetry() {
        var calls = 0
        val rejected = SmsDeviceRegistration({ null }, { error("unexpected write") }) { calls++; null }
        val refusal = assertThrows(AccountProtocolException::class.java) { rejected.obtain() }
        assertEquals(AccountVerificationStage.DEVICE, refusal.verificationStage)
        assertEquals(1, calls)
        val unsaved = SmsDeviceRegistration({ null }, { throw IOException("private fixture") }) { calls++; device }
        val failure = assertThrows(AccountProtocolException::class.java) { unsaved.obtain() }
        assertEquals(AccountVerificationStage.DEVICE, failure.verificationStage)
        assertEquals("无法保存本机短信设备资料，请检查存储空间后重试", failure.message)
        assertEquals(2, calls)
    }

    @Test fun unreadableDeviceDoesNotRotateOrOverwriteIdentity() {
        var calls = 0
        val stored = SmsDeviceRegistration({ "{malformed" }, { error("unexpected write") }) { calls++; device }
        val failure = assertThrows(AccountProtocolException::class.java) { stored.obtain() }
        assertEquals(AccountVerificationStage.DEVICE, failure.verificationStage)
        assertEquals(0, calls)
    }

    @Test fun interruptedWaiterDoesNotRegisterAnIdentity() {
        val calls = AtomicInteger()
        val result = AtomicReference<Throwable?>()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        val holder = SmsDeviceRegistration({ null }, {}) {
            started.countDown()
            assertTrue(release.await(5, SECONDS))
            null
        }
        try {
            val first = executor.submit<AccountProtocolException> {
                assertThrows(AccountProtocolException::class.java) { holder.obtain() }
            }
            assertTrue(started.await(5, SECONDS))
            val waiting = CountDownLatch(1)
            val finished = CountDownLatch(1)
            val worker = Thread {
                waiting.countDown()
                try {
                    SmsDeviceRegistration({ null }, {}) { calls.incrementAndGet(); device }.obtain()
                } catch (error: Throwable) {
                    result.set(error)
                } finally {
                    finished.countDown()
                }
            }
            worker.start()
            assertTrue(waiting.await(5, SECONDS))
            worker.interrupt()
            release.countDown()
            assertEquals(AccountVerificationStage.DEVICE, first.get(5, SECONDS).verificationStage)
            assertTrue(finished.await(5, SECONDS))
            assertTrue(result.get() is CancellationException)
            assertEquals(0, calls.get())
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }
}
