// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CancellationException

class FollowingProtocolTest {
    private val id = "7702763145030290457"
    private val credentials = AccountCredentials("sessionid=fixture; passport_csrf_token=test",
        "7100000000000000001", "7200000000000000001", appDeviceCookie = "store-region=cn; store-region-src=uid")
    private val direct = """{"video":{"video_id":"$id"}}"""
    private val album = """{"album":{"album_id":"8000000000000000000","album_video_list":[{"expand":{"series_id":"$id"}}]}}"""
    private fun page(rows: String, next: String = "") =
        """{"code":0,"data":{"mix_data":[$rows],"comment_list_info":{"has_more":${next.isNotEmpty()},"cursor":"$next"}}}"""

    // Intercept every call before the network, retaining the production origins for inspection.
    private fun client(response: (Request) -> String): CloudAccountClient =
        CloudAccountClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(response(request).toResponseBody()).build()
        }.build())

    @Test fun listFollowsOpaqueCursorAndNeverTreatsAlbumChildrenAsDirectFollows() {
        var checked = 0
        val client = client { request ->
            assertEquals("GET", request.method)
            assertEquals("api5-normal-sinfonlineb.fqnovel.com", request.url.host)
            assertEquals("/novel/articleapi/relation/get_user_action/v1/", request.url.encodedPath)
            assertEquals("9", request.url.queryParameter("action_channel"))
            assertEquals("20", request.url.queryParameter("count"))
            assertEquals("72232", request.url.queryParameter("version_code"))
            assertEquals(appRequestCookie(credentials), request.header("Cookie"))
            when (request.url.queryParameter("cursor_str")) {
                "0" -> page(album, "next+/=")
                "next+/=" -> page(direct)
                else -> error("unexpected cursor")
            }
        }
        assertTrue(client.isFollowing(credentials, id) { checked++ })
        assertEquals(2, checked)
        assertFalse(client { page(album) }.isFollowing(credentials, id) {})
        assertFalse(client { page("") }.isFollowing(credentials, id) {})
    }

    @Test fun accountActionUsesOneShotPlainJsonAndTheVerifiedAccountDevice() {
        for (add in listOf(true, false)) {
            var calls = 0
            val client = client { request ->
                calls++
                assertEquals("POST", request.method)
                assertEquals("api5-normal-lq.fqnovel.com", request.url.host)
                assertEquals("/novel/articleapi/do_action/v1/", request.url.encodedPath)
                assertEquals(credentials.deviceId, request.url.queryParameter("device_id"))
                assertEquals(credentials.installId, request.url.queryParameter("iid"))
                assertEquals("72232", request.url.queryParameter("version_code"))
                assertEquals(appRequestCookie(credentials), request.header("Cookie"))
                assertEquals("test", request.header("X-TT-Passport-Csrf-Token"))
                assertEquals("cn", request.header("X-TT-Store-Region"))
                assertEquals("uid", request.header("X-TT-Store-Region-Src"))
                assertNull(request.header("Content-Encoding"))
                val body = requireNotNull(request.body)
                assertTrue(body.isOneShot())
                val payload = JSONObject(Buffer().also(body::writeTo).readUtf8())
                assertEquals(id, payload.get("object_id"))
                assertEquals(10, payload.getInt("object_type"))
                assertEquals(if (add) 34 else 35, payload.getInt("action_type"))
                val business = payload.getJSONObject("business_param")
                assertEquals(0, business.getInt("book_id"))
                assertFalse(business.getBoolean("has_aigc_content"))
                assertEquals("MainFragmentActivity", business.getJSONObject("shark_param").getString("enter_from"))
                """{"code":0}"""
            }
            client.setFollowing(credentials, id, add) {}
            assertEquals(1, calls)
        }
    }

    @Test fun invalidOrIncompleteScansCannotConfirmAnAbsence() {
        val invalidPages = listOf(page(album, "0"), page("", "next"), page("$direct,$direct"),
            page("{}"), page("""{"video":{"video_id":"placeholder"}}"""),
            page("").replace("false", "0"), """{"code":0,"data":{}}""")
        for (invalid in invalidPages) {
            assertThrows(AccountProtocolException::class.java) { client { invalid }.isFollowing(credentials, id) {} }
        }
        var pages = 0
        assertThrows(AccountProtocolException::class.java) {
            client {
                pages++
                page("""{"video":{"video_id":"7100000000000$pages"}}""", "next$pages")
            }.isFollowing(credentials, id) {}
        }
        assertEquals(10, pages)
    }

    @Test fun unknownWriteIsDistinctFromRefusalAndOwnerIsCheckedBeforeDispatch() {
        for (raw in listOf("{}", """{"code":false}""", """{"code":"unknown"}""")) {
            val error = assertThrows(AccountProtocolException::class.java) {
                client { raw }.setFollowing(credentials, id, true) {}
            }
            assertFalse(error.businessRefusal)
        }
        val refusal = assertThrows(AccountProtocolException::class.java) {
            client { """{"code":0,"data":{"error_code":101144}}""" }.setFollowing(credentials, id, true) {}
        }
        assertTrue(refusal.businessRefusal)
        assertEquals(101144, refusal.errorCode)
        val disabled = client { error("unexpected call") }
        assertThrows(CancellationException::class.java) {
            disabled.setFollowing(credentials, id, false) { throw CancellationException("closed") }
        }
        assertThrows(IllegalArgumentException::class.java) {
            disabled.setFollowing(credentials, "9223372036854775808", true) {}
        }
    }
}
