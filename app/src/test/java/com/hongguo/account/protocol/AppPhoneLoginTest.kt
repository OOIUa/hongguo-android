// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** App passport SMS login against a loopback server; no number, code or session here is real. */
class AppPhoneLoginTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private var now = 1_000_000L
    private val device = DeviceRegister.Registered("7100000000000000001", "7200000000000000001",
        cookies = mapOf("ttreq" to "registration-fixture"),
        device = mapOf("cdid" to "registered-device-fixture", "openudid" to "installation", "clientudid" to "client"))

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll() }
    private fun login() = AppPhoneLogin(http, device, server.url("/")) { now }
    private fun ok(data: String = "{}") = MockResponse().setBody("""{"message":"success","data":$data}""")
    private fun error(code: Int) = MockResponse().setBody("""{"message":"error","data":{"error_code":$code,"description":"raw-secret"}}""")
    private val sentReply get() = ok("""{"mobile":"138******00","retry_time":45,"mobile_ticket":"tk1"}""")
    private fun sentLogin() = login().also { server.enqueue(sentReply); it.send("13800138000"); server.takeRequest() }

    @Test fun sendUsesPassportWithoutDeviceInQueryOrCookies() {
        server.enqueue(sentReply)
        val sent = login().send("138 0013-8000")
        assertEquals("138****8000", sent.maskedMobile)
        assertEquals(45, sent.retrySeconds)
        val request = server.takeRequest()
        val url = request.requestUrl!!
        assertEquals("GET", request.method)
        assertEquals("/passport/mobile/send_code/v1/", url.encodedPath)
        assertEquals("大陆号码不带区号", "13800138000", url.queryParameter("mobile"))
        assertEquals("24", url.queryParameter("type"))
        assertEquals("73932", url.queryParameter("version_code"))
        assertNull(url.queryParameter("device_id"))
        assertNull(url.queryParameter("iid"))
        assertEquals(device.device.getValue("cdid"), url.queryParameter("cdid"))
        assertNull(request.getHeader("Cookie"))
        assertNotNull(request.getHeader("x-gorgon"))
    }

    @Test fun sliderRequestSendsTheUserToTheWebsiteWithoutRawText() {
        server.enqueue(MockResponse().setBody("""{"message":"error","data":{"error_code":1105,"verify_center_decision_conf":"{}","description":"raw-secret"}}"""))
        val failure = assertThrows(PhoneLogin.Failure::class.java) { login().send("13800138000") }
        assertTrue(failure.needsWebsite)
        assertFalse(failure.canRetryCode)
        assertTrue(failure.message!!.contains("滑块"))
        assertFalse(failure.message!!.contains("raw-secret"))
    }

    @Test fun captchaRequestAlsoSendsTheUserToTheWebsite() {
        server.enqueue(MockResponse().setBody("""{"message":"error","data":{"error_code":1101,"captcha":"image-data"}}"""))
        val failure = assertThrows(PhoneLogin.Failure::class.java) { login().send("13800138000") }
        assertTrue(failure.needsWebsite)
        assertFalse(failure.message!!.contains("image-data"))
    }

    @Test fun cooldownBlocksAnEarlyResend() {
        val login = sentLogin()
        assertThrows(IllegalStateException::class.java) { login.send("13800138000") }
        now += 45_000
        server.enqueue(sentReply)
        login.send("13800138000")
    }

    @Test fun smsLoginReturnsCredentialsBoundToTheRegisteredDevice() {
        val login = sentLogin()
        server.enqueue(ok().addHeader("Set-Cookie", "sessionid=abc; Path=/; HttpOnly").addHeader("Set-Cookie", "uid_tt=u; Path=/"))
        val credentials = login.verify("123456")
        assertEquals("sessionid=abc", credentials.cookie)
        assertEquals(device.deviceId, credentials.deviceId)
        assertEquals(device.installId, credentials.installId)
        assertEquals(device.device, credentials.device)
        assertEquals("ttreq=registration-fixture", credentials.appDeviceCookie)
        assertEquals(AccountCredentialSource.APP, credentials.source)
        assertEquals(1, server.requestCount - 1)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/passport/mobile/sms_login/", request.requestUrl!!.encodedPath)
        assertEquals(device.device.getValue("cdid"), request.requestUrl!!.queryParameter("cdid"))
        val form = request.body.readUtf8()
        assertTrue(form.contains("code=123456"))
        assertTrue(form.contains("mobile_ticket=tk1"))
        assertTrue(request.getHeader("Content-Type")!!.startsWith("application/x-www-form-urlencoded"))
        assertNull(request.requestUrl!!.queryParameter("code"))
    }

    @Test fun cookiesFromSendAreNotSentBackOrTreatedAsASession() {
        val login = login()
        server.enqueue(sentReply.addHeader("Set-Cookie", "sessionid=send-only; Path=/"))
        login.send("13800138000")
        server.takeRequest()
        server.enqueue(ok().addHeader("Set-Cookie", "sessionid=abc; Path=/"))
        assertEquals("sessionid=abc", login.verify("123456").cookie)
        assertNull(server.takeRequest().getHeader("Cookie"))
    }

    @Test fun declinedEndpointDoesNotReplayTheCode() {
        val login = sentLogin()
        server.enqueue(MockResponse().setBody("""{"message":"error","data":{"error_code":1,"mobile_ticket":"tk2"}}"""))
        val failure = assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertEquals(1, failure.errorCode)
        assertFalse(failure.canRetryCode)
        val verify = server.takeRequest()
        assertEquals("/passport/mobile/sms_login/", verify.requestUrl!!.encodedPath)
        assertTrue(verify.body.readUtf8().contains("mobile_ticket=tk1"))
        assertEquals(2, server.requestCount)
    }

    @Test fun olderResponseCookieDoesNotMakeAnIncompleteVerificationSucceed() {
        val login = login()
        server.enqueue(sentReply.addHeader("Set-Cookie", "sessionid=send-only; Path=/"))
        login.send("13800138000")
        server.enqueue(ok())
        assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertEquals(2, server.requestCount)
        assertThrows(IllegalStateException::class.java) { login.verify("654321") }
    }

    @Test fun wrongCodeStopsAtOnceAndAllowsOnlyADifferentCode() {
        val login = sentLogin()
        server.enqueue(MockResponse().setBody("""{"message":"error","data":{"error_code":1202,"mobile_ticket":"tk2","description":"raw-secret"}}"""))
        val wrong = assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertTrue(wrong.canRetryCode)
        assertFalse(wrong.message!!.contains("raw-secret"))
        assertEquals("错误的验证码不再换端点提交", 2, server.requestCount)
        val again = assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertTrue(again.message!!.contains("已提交过"))
        assertEquals(2, server.requestCount)
        server.enqueue(ok().addHeader("Set-Cookie", "sessionid=abc; Path=/"))
        assertEquals(AccountCredentialSource.APP, login.verify("654321").source)
        server.takeRequest()
        val corrected = server.takeRequest()
        assertEquals("/passport/mobile/sms_login/", corrected.requestUrl!!.encodedPath)
        assertTrue(corrected.body.readUtf8().contains("mobile_ticket=tk2"))
    }

    @Test fun verificationChallengeStopsEvenWithACookieAndSuccessEnvelope() {
        val login = sentLogin()
        server.enqueue(ok("""{"error_code":1105,"verify_center_decision_conf":"fixture"}""")
            .addHeader("Set-Cookie", "sessionid=challenge-only; Path=/"))
        val failure = assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertEquals(1105, failure.errorCode)
        assertTrue(failure.needsWebsite)
        assertThrows(IllegalStateException::class.java) { login.verify("654321") }
        assertEquals(2, server.requestCount)
    }

    @Test fun signedInFavoriteAddAndRemovalKeepTheRegisteredIdentity() {
        val login = sentLogin()
        server.enqueue(ok().addHeader("Set-Cookie", "sessionid=verified; Path=/"))
        val credentials = login.verify("123456")
        server.takeRequest()
        val cloud = CloudAccountClient(http, server.url("/"), server.url("/register"))
        val series = "7300000000000000001"
        server.enqueue(MockResponse().setBody("""{"code":0}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"video_shelf_info":[{"series_id":"$series"}]}}"""))
        server.enqueue(MockResponse().setBody("""{"code":0}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"video_shelf_info":[]}}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"video_shelf_info":[]}}"""))
        cloud.setFavorite(credentials, series, true)
        assertEquals(3, server.requestCount)
        assertEquals(series, cloud.favoriteShelf(credentials).single().series.id)
        cloud.setFavorite(credentials, series, false)
        assertEquals(5, server.requestCount)
        assertTrue(cloud.favoriteShelf(credentials).isEmpty())
        val add = server.takeRequest()
        val readAdded = server.takeRequest()
        val remove = server.takeRequest()
        val readRemoved = server.takeRequest()
        val fallback = server.takeRequest()
        for (request in listOf(add, readAdded, remove, readRemoved, fallback)) {
            assertEquals(device.deviceId, request.requestUrl!!.queryParameter("device_id"))
            assertEquals(device.installId, request.requestUrl!!.queryParameter("iid"))
            assertEquals(device.device.getValue("cdid"), request.requestUrl!!.queryParameter("cdid"))
            assertEquals("sessionid=verified; ttreq=registration-fixture; install_id=${device.installId}", request.getHeader("Cookie"))
        }
        for ((request, expected) in listOf(add to 0, remove to 1)) {
            val body = request.readGzipWrite("/reading/bookapi/bookshelf/video/update/v")
            assertEquals(false, body.get("is_cancelled"))
            val entries = body.getJSONArray("update_bookshelf_video_list")
            assertEquals(1, entries.length())
            val entry = entries.getJSONObject(0)
            assertEquals(series, entry.get("book_id"))
            assertEquals(2, entry.get("book_type"))
            assertTrue(entry.get("modify_time") is Number)
            assertEquals(13, entry.get("modify_time").toString().length)
            assertEquals(expected, entry.get("video_shelf_operate_type"))
            if (expected == 0) {
                assertFalse(entry.has("group_name"))
                val source = body.getJSONObject("shark_extra")
                for (key in listOf("enter_from", "previous_page", "page_list", "is_active_behavior", "inactive_type")) {
                    assertTrue(key, source.get(key) is String)
                }
            } else {
                assertFalse(body.has("shark_extra"))
                assertEquals("", entry.get("group_name"))
            }
        }
        assertEquals(7, server.requestCount)
    }

    @Test fun tooManyAttemptsEndTheAttempt() {
        val login = sentLogin()
        server.enqueue(error(1203))
        val failure = assertThrows(PhoneLogin.Failure::class.java) { login.verify("123456") }
        assertFalse(failure.canRetryCode)
        assertEquals(1203, failure.errorCode)
        assertThrows(IllegalStateException::class.java) { login.verify("654321") }
    }

    @Test fun redirectIsNotFollowedWithTheCode() {
        val other = MockWebServer(); other.start()
        try {
            val login = sentLogin()
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/steal")))
            assertThrows(AccountProtocolException::class.java) { login.verify("123456") }
            assertEquals(0, other.requestCount)
        } finally { other.shutdown() }
    }

    @Test fun cancelledAttemptCannotSendASms() {
        val login = login()
        login.cancel()
        server.enqueue(sentReply)
        assertThrows(kotlinx.coroutines.CancellationException::class.java) { login.send("13800138000") }
        assertEquals(0, server.requestCount)
    }
}
