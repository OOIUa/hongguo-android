package com.hongguo.account.protocol

import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class ReservationRequestTest {
    @Test fun rejectionKeepsItsBusinessCodeAndDoesNotReplayTheAuthenticatedWrite() {
        val server = MockWebServer(); server.start()
        val http = OkHttpClient()
        try {
            server.enqueue(MockResponse().setBody("""{"code":101144,"message":"HIT_SHARK_RULE"}"""))
            val credentials = AccountCredentials("sessionid=fixture; install_id=stale", "7100000000000000001", "7200000000000000001")
            val client = CloudAccountClient(http, server.url("/"), server.url("/register/"))
            val work = RelatedWork(Series("7300000000000000001", "预约测试"), "第2季", true)
            val error = assertThrows(AccountProtocolException::class.java) { client.reserve(credentials, work) }
            assertEquals(101144, error.errorCode)
            assertTrue(error.businessRefusal)
            assertFalse(error.requiresLogin)
            assertEquals(1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("POST", request.method)
            assertEquals("/reading/bookapi/search/uncover_subscribe/v1/", request.requestUrl!!.encodedPath)
            assertEquals(credentials.deviceId, request.requestUrl!!.queryParameter("device_id"))
            assertEquals(credentials.installId, request.requestUrl!!.queryParameter("iid"))
            assertEquals(appRequestCookie(credentials), request.getHeader("Cookie"))
            assertEquals("gzip", request.getHeader("Content-Encoding"))
            val wire = request.body.readByteArray()
            val digest = MessageDigest.getInstance("MD5").digest(wire).joinToString("") { "%02X".format(it.toInt() and 255) }
            assertEquals(digest, request.getHeader("x-ss-stub"))
            val body = JSONObject(GZIPInputStream(ByteArrayInputStream(wire)).bufferedReader().use { it.readText() })
            assertEquals(work.series.id, body.get("item_id").toString())
            assertEquals(3, body.getInt("item_type"))
            assertEquals(1, body.getInt("op_type"))
            assertEquals(0, body.getInt("subscribe_source"))
        } finally {
            server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll()
        }
    }

    @Test fun cancellationPostsTheListItemIdAsAStringAndHonorsAnIndividualRefusal() = withClient { server, client, credentials ->
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"del_fail_list":[1]}}"""))
        val itemId = "7512345678901234567"
        val reservation = CloudReservation(Series("7300000000000000001", "预约测试"), true, 0, itemId = itemId)

        val refusal = assertThrows(AccountProtocolException::class.java) { client.cancelReservation(credentials, reservation) }

        assertTrue(refusal.businessRefusal)
        assertEquals(1, server.requestCount)
        val request = server.takeRequest()
        assertEquals("POST", request.method)
        assertEquals("/reading/user/subscribe/delete/v0/", request.requestUrl!!.encodedPath)
        assertEquals(appRequestCookie(credentials), request.getHeader("Cookie"))
        assertNull(request.getHeader("Content-Encoding"))
        val body = JSONObject(request.body.readUtf8())
        assertTrue(body.getBoolean("is_online"))
        assertFalse(body.getBoolean("all_select"))
        assertEquals(13, body.getInt("tab_type"))
        assertEquals(itemId, body.getJSONArray("item_id").get(0))
        assertEquals(0, body.getJSONArray("not_del_item_id").length())
    }

    @Test fun strictReservationReadFollowsADeclaredContinuationEvenOnAShortPage() = withClient { server, client, credentials ->
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"has_more":true,"next_offset":27,"session_id":"page-session","subscribe_items":[{"item_id":"7500000000000000001","name":"第一条","publish_time":1700000000}]}}"""))
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"has_more":false,"subscribe_items":[{"item_id":"7500000000000000002","name":"第二条","publish_time":1700000001}]}}"""))

        val rows = client.reservations(credentials, online = false, requireComplete = true)

        assertEquals(listOf("7500000000000000001", "7500000000000000002"), rows.map { it.itemId })
        assertEquals("reservation:7500000000000000001", rows.first().series.id)
        server.takeRequest()
        val next = server.takeRequest().requestUrl!!
        assertEquals("27", next.queryParameter("offset"))
        assertEquals("page-session", next.queryParameter("session_id"))
    }

    @Test fun strictReservationReadDoesNotReturnAnIncompleteShelf() = withClient { server, client, credentials ->
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"has_more":true,"next_offset":1,"subscribe_items":[{"item_id":"7500000000000000001","name":"第一条","publish_time":1700000000}]}}"""))
        server.enqueue(MockResponse().setResponseCode(502))

        assertThrows(IOException::class.java) { client.reservations(credentials, online = false, requireComplete = true) }
        assertEquals(2, server.requestCount)
    }

    private fun withClient(test: (MockWebServer, CloudAccountClient, AccountCredentials) -> Unit) {
        val http = OkHttpClient()
        try {
            MockWebServer().use { server ->
                server.start()
                test(server, CloudAccountClient(http, server.url("/"), server.url("/register/")),
                    AccountCredentials("sessionid=fixture", "7100000000000000001", "7200000000000000001"))
            }
        } finally {
            http.dispatcher.executorService.shutdownNow()
            http.connectionPool.evictAll()
        }
    }
}
