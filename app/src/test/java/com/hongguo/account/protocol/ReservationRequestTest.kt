package com.hongguo.account.protocol

import java.io.IOException
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
            val work = RelatedWork(Series("7300000000000000001", "预约测试"), "", true,
                reservationOrigin = ReservationOrigin.DRAMA_CALENDAR)
            val error = assertThrows(AccountProtocolException::class.java) { client.reserve(credentials, work) }
            assertEquals(101144, error.errorCode)
            assertTrue(error.businessRefusal)
            assertFalse(error.requiresLogin)
            assertEquals(1, server.requestCount)
            val request = server.takeRequest()
            assertEquals(credentials.deviceId, request.requestUrl!!.queryParameter("device_id"))
            assertEquals(credentials.installId, request.requestUrl!!.queryParameter("iid"))
            assertEquals(appRequestCookie(credentials), request.getHeader("Cookie"))
            assertCalendarWrite(request, work.series.id, op = 1)
        } finally {
            server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll()
        }
    }

    @Test fun relatedWorkWithoutCalendarOriginRetainsItsSubscriptionProtocol() = withClient { server, client, credentials ->
        server.enqueue(MockResponse().setBody("""{"code":0}"""))
        val work = RelatedWork(Series("7300000000000000001", "预约测试"), "第2季", true)

        client.reserve(credentials, work)

        assertEquals(1, server.requestCount)
        val body = server.takeRequest().readGzipWrite("/reading/bookapi/search/uncover_subscribe/v1/")
        assertTrue(body.get("item_id") is Number)
        assertEquals(work.series.id, body.get("item_id").toString())
        assertEquals(3, body.get("item_type"))
        assertEquals(1, body.get("op_type"))
        assertEquals(0, body.get("subscribe_source"))
        assertFalse(body.has("wish_list_all_del"))
        assertFalse(body.has("shark_param"))
    }

    @Test fun reservationRowsPreferTheExactStringIdAndKeepTheReportedItemType() {
        val response = parseObject("""{"data":{"subscribe_items":[
            {"item_id":7512345678901235000,"item_id_str":"7512345678901234567","item_type":1,"name":"精确编号"},
            {"item_id":7512345678901234568,"item_id_str":"","item_type":"3","name":"其他类型"},
            {"item_id":"7512345678901234569","item_id_str":"invalid","name":"未给类型"}
        ]}}""")

        val rows = CloudAccountClient.parseReservations(response, online = false)

        assertEquals(listOf("7512345678901234567", "7512345678901234568", "7512345678901234569"), rows.map { it.itemId })
        assertEquals("reservation:7512345678901234567", rows.first().series.id)
        assertEquals(listOf(1, 3, null), rows.map { it.itemType })
    }

    @Test fun calendarCancellationUsesTheUnpublishedItemIdWithKnownOrMissingDramaType() = withClient { server, client, credentials ->
        val row = CloudReservation(Series("7300000000000000001", "预约测试"), false, 0, itemId = "7512345678901234567")
        for (itemType in listOf(1, null)) {
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            val before = server.requestCount

            client.cancelReservation(credentials, row.copy(itemType = itemType), origin = ReservationOrigin.DRAMA_CALENDAR)

            assertEquals(before + 1, server.requestCount)
            val request = server.takeRequest()
            assertEquals(appRequestCookie(credentials), request.getHeader("Cookie"))
            assertCalendarWrite(request, row.itemId, op = 2)
        }
    }

    @Test fun nonCalendarOrIneligibleRowsKeepTheListDeleteProtocol() = withClient { server, client, credentials ->
        val row = CloudReservation(Series("7300000000000000001", "预约测试"), false, 0,
            itemId = "7512345678901234567", itemType = 1)
        val calendar = ReservationOrigin.DRAMA_CALENDAR
        for ((reservation, origin) in listOf(
            row to null,
            row.copy(online = true) to calendar,
            row.copy(itemType = 3) to calendar,
            row.copy(itemId = "opaque-id") to calendar,
            row.copy(itemId = "0123456789") to calendar,
            row.copy(itemId = "12345678901234567890") to calendar,
        )) {
            server.enqueue(MockResponse().setBody("""{"code":0}"""))
            val before = server.requestCount

            if (origin == null) client.cancelReservation(credentials, reservation)
            else client.cancelReservation(credentials, reservation, origin = origin)

            assertEquals(before + 1, server.requestCount)
            val request = server.takeRequest()
            assertEquals("/reading/user/subscribe/delete/v0/", request.requestUrl!!.encodedPath)
            assertNull(request.getHeader("Content-Encoding"))
            val body = JSONObject(request.body.readUtf8())
            assertEquals(reservation.online, body.get("is_online"))
            assertEquals(reservation.itemId, body.getJSONArray("item_id").get(0))
        }
    }

    private fun assertCalendarWrite(request: RecordedRequest, itemId: String, op: Int) {
        val body = request.readGzipWrite("/reading/bookapi/search/uncover_subscribe/v")
        assertTrue(body.get("item_id") is Number)
        assertEquals(itemId, body.get("item_id").toString())
        assertEquals(1, body.get("item_type"))
        assertEquals(op, body.get("op_type"))
        assertEquals(0, body.get("wish_list_all_del"))
        assertFalse(body.has("subscribe_source"))
        assertFalse(body.has("item_id_str"))
        val source = body.getJSONObject("shark_param")
        assertEquals(3, source.length())
        for (key in listOf("enter_from", "previous_page", "page_list")) {
            assertTrue(key, source.get(key) is String)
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
