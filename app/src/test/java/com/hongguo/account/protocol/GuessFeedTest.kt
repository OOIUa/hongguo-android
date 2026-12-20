// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import com.hongguo.api.service.PlaybackDevice
import com.hongguo.api.util.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Single-column home feeds against a loopback server. */
class GuessFeedTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val credentials = AccountCredentials("sessionid=offline-test", "9999999999999999999", "9999999999999999998",
        device = mapOf("device_type" to "OfflinePhone", "cdid" to "not-forwarded"), appDeviceCookie = "ttreq=offline")

    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll() }
    /** Unsigned unless a registered identity is given; never registers over the network. */
    private fun client(vararg hosts: okhttp3.HttpUrl = arrayOf(server.url("/")), identity: () -> PlaybackDevice.Identity? = { null },
        forget: (PlaybackDevice.Identity) -> Unit = {}) = GuessFeedClient(http, hosts.toList(), identity, forget)
    private fun cursor(session: String = "", offset: Int = 0) = GuessCursor().also { it.session = session; it.offset = offset }
    private val registered = PlaybackDevice.Identity("3333333333333333", "4444444444444444", "cdid-test", "install_id=4444444444444444")
    private fun feed(session: String = "srv-session") = MockResponse().setHeader("Content-Type", "application/json").setBody("""
        {"code":0,"message":"SUCCESS","data":{"tab_item":[{"tab_type":3,"cell_data":[]},{"tab_type":16,"session_id":"$session",
         "cell_data":[{"cell_name":"猜你喜欢","use_recommend":true,"cell_data":[{"video_data":[
           {"video_detail":{"series_id":"7698294694886788121","series_title":"测试短剧甲","series_cover":"https:\/\/p3.example.invalid\/a.jpg","series_intro":"简介甲","episode_cnt":80}},
           {"book_id":"7697622096326708286","book_name":"测试短剧乙","cover":"https://p3.example.invalid/b.jpg","episode_cnt":100},
           {"series_id":"7698294694886788121","series_title":"重复"},
           {"series_id":"not-a-number","series_title":"无效"}]}]}]}]}}""")

    @Test fun signedInRequestCarriesOnlyTheAccountCookie() {
        server.enqueue(feed())
        val batch = client().page(credentials, cursor())
        assertEquals(listOf("7698294694886788121", "7697622096326708286"), batch.items.map { it.series.id })
        assertEquals("https://p3.example.invalid/a.jpg", batch.items[0].series.cover)
        assertEquals(80, batch.items[0].episodeCount)
        assertEquals("srv-session", batch.session)
        assertEquals("offset 按服务端下发条数推进，不按过滤后条数", 4, batch.served)
        val request = server.takeRequest()
        val url = request.requestUrl!!
        assertEquals(GuessFeedClient.PATH, url.encodedPath)
        assertEquals("16", url.queryParameter("tab_type"))
        assertEquals("1", url.queryParameter("client_req_type"))
        assertNull(url.queryParameter("session_id"))
        assertNull("账号态带 device_id 会被判 110", url.queryParameter("device_id"))
        assertNull("账号态带 iid 会被判 110", url.queryParameter("iid"))
        assertEquals("OfflinePhone", url.queryParameter("device_type"))
        assertNull("只转发白名单设备字段", url.queryParameter("cdid"))
        assertEquals("sessionid=offline-test", request.getHeader("Cookie"))
        assertNull(request.getHeader("X-Gorgon"))
    }

    @Test fun anonymousRequestHasNoCookieOrAccountDevice() {
        server.enqueue(feed())
        client().page(null, cursor("srv-session", 2))
        val request = server.takeRequest()
        assertNull(request.getHeader("Cookie"))
        assertNull(request.requestUrl!!.queryParameter("device_id"))
        assertEquals("srv-session", request.requestUrl!!.queryParameter("session_id"))
        assertEquals("2", request.requestUrl!!.queryParameter("client_req_type"))
        assertEquals("2", request.requestUrl!!.queryParameter("offset"))
    }

    @Test fun officialChannelEntryUsesTheCurrentVersionlessEndpointAndRequestType() {
        for (tab in listOf(GuessTab.LIVE_ACTION, GuessTab.COMIC)) {
            server.enqueue(feed().withJson { reply ->
                val item = reply.getJSONObject("data").getJSONArray("tab_item").getJSONObject(1)
                item.put("tab_type", tab.value)
            })
            client().page(null, GuessCursor(tab))
            val request = server.takeRequest()
            assertEquals(GuessFeedClient.PATH, request.requestUrl!!.encodedPath)
            assertEquals(tab.value, request.requestUrl!!.queryParameter("tab_type"))
            assertEquals("4", request.requestUrl!!.queryParameter("client_req_type"))
            assertNull(request.requestUrl!!.queryParameter("client_template"))
        }
    }

    @Test fun redirectIsNotFollowedWithTheAccountCookie() {
        val other = MockWebServer(); other.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/steal")))
            assertThrows(AccountProtocolException::class.java) { client().page(credentials, cursor()) }
            assertEquals(0, other.requestCount)
        } finally { other.shutdown() }
    }

    @Test fun accountWithoutRegisteredDeviceStillGetsTheFeed() {
        server.enqueue(feed())
        assertEquals(2, client().page(AccountCredentials("sessionid=offline-test"), cursor()).items.size)
    }

    @Test fun nonZeroCodeRetriesTheNextHostFromTheStart() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody("""{"code":110,"message":"ILLEGAL_ACCESS"}"""))
            backup.enqueue(feed("new-session"))
            val batch = client(server.url("/"), backup.url("/")).page(credentials, cursor("stale", 3))
            assertTrue(batch.restarted)
            assertEquals("new-session", batch.session)
            assertEquals(2, batch.items.size)
            val first = server.takeRequest().requestUrl!!
            assertEquals("stale", first.queryParameter("session_id"))
            assertEquals("3", first.queryParameter("offset"))
            val retry = backup.takeRequest()
            assertNull(retry.requestUrl!!.queryParameter("session_id"))
            assertEquals("0", retry.requestUrl!!.queryParameter("offset"))
            assertEquals("1", retry.requestUrl!!.queryParameter("client_req_type"))
            assertEquals("sessionid=offline-test", retry.getHeader("Cookie"))
        } finally { backup.shutdown() }
    }

    @Test fun sameSessionContinuationDoesNotRotateHostsAfterRejection() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody("""{"code":110}"""))
            backup.enqueue(feed("backup-session"))
            val c = cursor("current-session", 6).apply {
                identity = registered
                continueSessionOnly = true
            }
            val client = client(server.url("/"), backup.url("/"), identity = { registered })

            val error = assertThrows(AccountProtocolException::class.java) { client.page(credentials, c) }
            assertEquals(110, error.errorCode)
            val attempted = server.takeRequest().requestUrl!!
            assertEquals("current-session", attempted.queryParameter("session_id"))
            assertEquals("6", attempted.queryParameter("offset"))
            assertEquals(0, backup.requestCount)
            assertEquals("current-session", c.session)
            assertEquals(6, c.offset)
            assertFalse(c.unsigned)
        } finally { backup.shutdown() }
    }

    @Test fun sameSessionContinuationStopsBeforeRequestingOnAChangedDevice() {
        server.enqueue(feed("replacement-session"))
        val c = cursor("current-session", 6).apply {
            identity = registered
            continueSessionOnly = true
        }
        val client = client(identity = { null })

        assertThrows(AccountProtocolException::class.java) { client.page(credentials, c) }
        assertEquals(0, server.requestCount)
        assertEquals("current-session", c.session)
        assertEquals(6, c.offset)
        assertSame(registered, c.identity)
    }

    @Test fun nonZeroCodeOnEveryHostIsReported() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody("""{"code":110}"""))
            backup.enqueue(MockResponse().setBody("""{"code":110}"""))
            val error = assertThrows(AccountProtocolException::class.java) {
                client(server.url("/"), backup.url("/")).page(null, cursor())
            }
            assertEquals(110, error.errorCode)
            assertEquals(1, backup.requestCount)
        } finally { backup.shutdown() }
    }

    @Test fun httpFailureDoesNotRotateHosts() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setResponseCode(500))
            assertThrows(AccountProtocolException::class.java) {
                client(server.url("/"), backup.url("/")).page(credentials, cursor())
            }
            assertEquals(0, backup.requestCount)
        } finally { backup.shutdown() }
    }

    @Test fun parseRejectsErrorsAndHeaderInjectionInSession() {
        assertThrows(AccountProtocolException::class.java) { GuessFeedClient.parse(JSONObject("""{"code":1}""")) }
        assertThrows(AccountProtocolException::class.java) { GuessFeedClient.parse(JSONObject("""{"code":0,"data":{"tab_item":[]}}""")) }
        assertThrows(AccountProtocolException::class.java) {
            GuessFeedClient.parse(JSONObject("""{"code":0,"data":{"tab_item":[{"tab_type":16,"session_id":"a\nb"}]}}"""))
        }
        assertTrue(GuessFeedClient.parse(JSONObject("""{"code":0,"data":{"tab_item":[{"tab_type":16}]}}""")).items.isEmpty())
    }

    @Test fun largeFeedResponseIsAccepted() {
        server.enqueue(feed().setBody(feed().getBody()!!.readUtf8().replace("\"简介甲\"", "\"${"简".repeat(1_200_000)}\"")))
        assertEquals(2, client().page(null, cursor()).items.size)
    }

    private fun infiniteFeed(session: String = "srv-session") = feed(session).setBody(feed(session).getBody()!!.readUtf8()
        .replace("\"tab_type\":16,", "\"tab_type\":16,\"bottom_unlimited\":true,\"client_template\":7,\"bookstore_id\":\"8001\",\"version_tag\":\"fixture-v7\",")
        .replace("\"cell_name\":\"猜你喜欢\"", "\"cell_id\":\"9001\",\"cell_name\":\"猜你喜欢\""))

    private fun cellReply(id: String, nextOffset: Int, session: String = "cell-session") = MockResponse().setBody("""
        {"code":0,"data":{"next_offset":$nextOffset,"session_id":"$session","has_more":false,
         "cell_view":{"cell_data":[{"video_data":[{"series_id":"$id","series_title":"续刷$id","episode_cnt":20}]}]}}}""")

    private fun MockResponse.withJson(update: (JSONObject) -> Unit): MockResponse {
        val json = JSONObject(getBody()!!.readUtf8())
        update(json)
        return setBody(json.toString())
    }

    private fun recFilter(group: Long) = JSONObject("""
        {"rec_group_id":$group,"filter_id_map":{"series":${group + 1}},"extra":{"keep":[true,"短剧"]}}
        """.trimIndent())

    @Test fun liveAndComicUseTheSelectedTabsVideoCellAndOnlyItsFilterRecords() {
        val client = client()
        for ((tab, code) in listOf(GuessTab.LIVE_ACTION to "39", GuessTab.COMIC to "36")) {
            val group = 7600000000000000000L + code.toLong()
            val record = recFilter(group)
            server.enqueue(infiniteFeed().withJson { reply ->
                val tabs = reply.getJSONObject("data").getJSONArray("tab_item")
                tabs.getJSONObject(1).put("rec_filter_info", recFilter(999))
                tabs.put(JSONObject("""
                    {"tab_type":$code,"session_id":"session-$code","bookstore_id":80$code,"version_tag":"v-$code",
                     "cell_data":[{"cell_id":123,"cell_data":[{"banner_data":{}}]},
                       {"cell_id_str":"90$code","cell_id":456,"cell_data":[
                         {"cell_extra_data":{"rec_filter_info":$record},
                          "video_data":{"series_id":"10$code","video_detail":{"series_title":"首屏"}}}]}]}
                """.trimIndent()))
            })
            server.enqueue(cellReply("11$code", 6).withJson { reply ->
                reply.getJSONObject("data").getJSONObject("cell_view").put("tab_type", code)
            })
            val c = GuessCursor(tab).apply {
                pullRefresh = true
                filterIds = listOf("77")
                recentImprGids = listOf("66")
            }
            val first = client.page(null, c).items.single()
            assertEquals("10$code", first.series.id)
            assertEquals(group.toString(), first.impression?.groupId)
            assertEquals(Json.parseObject(record.toString()), Json.parseObject(checkNotNull(first.filterInfo)))
            assertEquals(GuessFlow("90$code", "80$code", "v-$code"), c.flow)
            assertEquals(0, c.offset)
            val entry = server.takeRequest()
            assertEquals("GET", entry.method)
            val entryUrl = entry.requestUrl!!
            assertEquals(GuessFeedClient.PATH, entryUrl.encodedPath)
            assertEquals(code, entryUrl.queryParameter("tab_type"))
            assertEquals("1026", entryUrl.queryParameter("client_req_type"))
            assertEquals("77", entryUrl.queryParameter("filter_ids"))
            assertEquals("66", entryUrl.queryParameter("recent_impr_gid"))

            c.filterIds = listOf(group.toString())
            val next = client.page(null, c).items.single()
            assertEquals("11$code", next.series.id)
            assertNull(next.impression)
            assertEquals(6, c.offset)
            val continuation = server.takeRequest()
            assertEquals("GET", continuation.method)
            val url = continuation.requestUrl!!
            assertEquals(GuessFeedClient.CELL_PATH, url.encodedPath)
            assertEquals(code, url.queryParameter("tab_type"))
            assertEquals("90$code", url.queryParameter("cell_id"))
            assertEquals("80$code", url.queryParameter("plan_id"))
            assertEquals("session-$code", url.queryParameter("session_id"))
            assertEquals("2", url.queryParameter("client_req_type"))
            assertEquals(group.toString(), url.queryParameter("filter_ids"))
            assertEquals(Json.parse("[$record]"), Json.parse(url.queryParameter("rec_filter_info_list")!!))
        }
        assertEquals(4, server.requestCount)
    }

    @Test fun channelGroupsUseVideoThenDetailThenFilterAndNeverInventAGroupFromTheWorkId() {
        val reply = JSONObject("""
            {"code":0,"data":{"cell_view":{"cell_data":[
                {"rec_filter_info":{"rec_group_id":33},"video_data":[
                    {"series_id":"1","series_title":"同名","recommend_group_id":11,"video_detail":{"recommend_group_id":22}},
                    {"series_id":"2","series_title":"同名","recommend_group_id":0,"video_detail":{"recommend_group_id":"22"}},
                    {"series_id":"3","series_title":"第三部","recommend_group_id":"invalid"},
                    {"series_id":"3","series_title":"第三部重复","recommend_group_id":44}]},
                {"video_data":[{"series_id":"4","series_title":"无分组","rec_filter_info":{"rec_group_id":0}},
                    {"series_id":"5","series_title":"视频级记录","video_detail":{"rec_filter_info":{"rec_group_id":55}}}]}
            ]}}}
        """.trimIndent())
        for (tab in listOf(GuessTab.LIVE_ACTION, GuessTab.COMIC)) {
            val batch = GuessFeedClient.parseCell(reply, tab)
            assertEquals(6, batch.served)
            assertEquals(listOf("1", "2", "3", "4", "5"), batch.items.map { it.series.id })
            assertEquals(listOf("11", "22", "33", null, "55"), batch.items.map { it.impression?.groupId })
            assertEquals(55, JSONObject(checkNotNull(batch.items.last().filterInfo)).getInt("rec_group_id"))
        }
        assertEquals("4", GuessFeedClient.parseCell(reply).items[3].impression?.groupId)
    }

    @Test fun wrongChannelOrErrorDoesNotAdvanceCursorOrConsumePendingRecords() {
        val c = GuessCursor(GuessTab.COMIC)
        val client = client()
        server.enqueue(infiniteFeed())
        assertThrows(AccountProtocolException::class.java) { client.page(null, c) }
        assertFalse(c.hasProgress)
        c.flow = GuessFlow("123", "456", "v")
        c.session = "original"
        c.offset = 6
        c.pendingRecFilterInfo.add(recFilter(789).toString())
        val before = c.checkpoint()
        server.enqueue(cellReply("111", 12).withJson { it.getJSONObject("data").put("tab_type", 39) })
        server.enqueue(cellReply("222", 12).withJson {
            it.getJSONObject("data").getJSONObject("cell_view").put("tab_type", 16)
        })
        server.enqueue(MockResponse().setBody("""{"code":99}"""))
        repeat(3) {
            assertThrows(AccountProtocolException::class.java) { client.page(null, c) }
            assertEquals(before, c.checkpoint())
        }
    }

    private fun assertRecFilters(vararg expected: JSONObject, session: String = "cell-session") {
        val url = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.CELL_PATH, url.encodedPath)
        assertEquals(session, url.queryParameter("session_id"))
        val encoded = url.queryParameter("rec_filter_info_list")
        if (expected.isEmpty()) {
            assertNull(encoded)
            return
        }
        assertNotNull(encoded)
        val records = JSONArray(encoded!!)
        assertEquals(expected.size, records.length())
        val actual = (0 until records.length()).map { Json.parseObject(records.getJSONObject(it).toString()) }.toSet()
        assertEquals("The full record must be preserved", expected.map { Json.parseObject(it.toString()) }.toSet(), actual)
    }

    @Test fun largeBatchKeepsWorksAfterTheThirtieth() {
        val rows = (0 until 45).joinToString(",") { """{"series_id":"${7600000000000000000L + it}","series_title":"作品$it"}""" }
        server.enqueue(MockResponse().setBody("""{"code":0,"data":{"tab_item":[{"tab_type":16,"cell_data":[{"cell_data":[{"video_data":[$rows]}]}]}]}}"""))
        val batch = client().page(null, cursor())
        assertEquals(45, batch.items.size)
        assertEquals(45, batch.served)
    }

    @Test fun signedRequestUsesTheRegisteredIdentityAndItsCookie() {
        server.enqueue(feed())
        val c = cursor()
        client(identity = { registered }).page(null, c)
        val request = server.takeRequest()
        val url = request.requestUrl!!
        assertNotNull(request.getHeader("x-medusa"))
        assertNotNull(request.getHeader("x-gorgon"))
        assertEquals("3333333333333333", url.queryParameter("device_id"))
        assertEquals("4444444444444444", url.queryParameter("iid"))
        assertEquals("74332", url.queryParameter("version_code"))
        assertEquals("7.4.3.32", url.queryParameter("version_name"))
        assertEquals("74332", url.queryParameter("pv_player"))
        assertEquals(1, url.queryParameterValues("_rticket").size)
        assertTrue(request.getHeader("User-Agent")!!.startsWith("com.phoenix.read/74332"))
        assertEquals("install_id=4444444444444444", request.getHeader("Cookie"))
        assertEquals("entry offset advances by rows served", 4, c.offset)
    }

    @Test fun signedInSignedRequestCarriesTheAccountCookieAndFallsBackOnExplicit110() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody("""{"code":110,"message":"ILLEGAL_ACCESS"}"""))
            backup.enqueue(feed())
            val c = cursor()
            val batch = client(server.url("/"), backup.url("/"), identity = { registered }).page(credentials, c)
            assertEquals(2, batch.items.size)
            assertTrue(c.unsigned)
            val signed = server.takeRequest()
            assertEquals("sessionid=offline-test", signed.getHeader("Cookie"))
            assertEquals("3333333333333333", signed.requestUrl!!.queryParameter("device_id"))
            assertNotNull(signed.getHeader("x-medusa"))
            val fallback = backup.takeRequest()
            assertNull(fallback.getHeader("x-medusa"))
            assertNull(fallback.requestUrl!!.queryParameter("device_id"))
            assertEquals("73532", fallback.requestUrl!!.queryParameter("version_code"))
            assertEquals("sessionid=offline-test", fallback.getHeader("Cookie"))
        } finally { backup.shutdown() }
    }

    @Test fun emptySignedReplyDropsTheRecommendationIdentity() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody(""))
            backup.enqueue(feed())
            val forgotten = mutableListOf<PlaybackDevice.Identity>()
            val batch = client(server.url("/"), backup.url("/"), identity = { registered }, forget = { forgotten += it })
                .page(null, cursor("stale", 3))
            assertTrue(batch.restarted)
            assertEquals(listOf(registered), forgotten)
            assertEquals("0", backup.takeRequest().requestUrl!!.queryParameter("offset"))
        } finally { backup.shutdown() }
    }

    @Test fun unlimitedEntrySwitchesToCellContinuationWithTheServerCursor() {
        server.enqueue(infiniteFeed())
        server.enqueue(cellReply("7600000000000000102", 6))
        server.enqueue(cellReply("7600000000000000103", 12))
        val c = cursor()
        val client = client()
        client.page(null, c)
        assertEquals(GuessFlow("9001", "8001", "fixture-v7"), c.flow)
        assertEquals(0, c.offset)
        c.filterIds = listOf("7698294694886788121", "7697622096326708286")
        assertEquals("7600000000000000102", client.page(null, c).items.single().series.id)
        assertEquals(6, c.offset)
        assertEquals("cell-session", c.session)
        client.page(null, c)
        assertEquals(12, c.offset)
        val entry = server.takeRequest().requestUrl!!
        val first = server.takeRequest().requestUrl!!
        val second = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.PATH, entry.encodedPath)
        assertEquals(GuessFeedClient.CELL_PATH, first.encodedPath)
        assertEquals("0", first.queryParameter("offset"))
        assertEquals("9001", first.queryParameter("cell_id"))
        assertEquals("8001", first.queryParameter("plan_id"))
        assertEquals("fixture-v7", first.queryParameter("version_tag"))
        assertEquals("7", first.queryParameter("client_template"))
        assertEquals("0", first.queryParameter("change_type"))
        assertEquals("2", first.queryParameter("client_req_type"))
        assertEquals("7698294694886788121,7697622096326708286", first.queryParameter("filter_ids"))
        assertEquals("6", second.queryParameter("offset"))
        assertEquals("cell-session", second.queryParameter("session_id"))
    }

    @Test fun sameSessionSendsWholeFiltersAndRetainsThemAcrossAnEmptyPage() {
        val cellExtra = recFilter(7600000000000000001L)
        val wrappedVideo = recFilter(7600000000000000011L)
        val directVideo = recFilter(7600000000000000021L)
        val continuation = recFilter(7600000000000000031L)
        val otherTabRecord = recFilter(7600000000000000041L)
        server.enqueue(infiniteFeed("cell-session").withJson { json ->
            val tabs = json.getJSONObject("data").getJSONArray("tab_item")
            tabs.getJSONObject(0).put("rec_filter_info", otherTabRecord)
            val cell = tabs.getJSONObject(1).getJSONArray("cell_data").getJSONObject(0)
            cell.put("cell_extra_data", JSONObject().put("rec_filter_info", cellExtra))
            val videos = cell.getJSONArray("cell_data").getJSONObject(0).getJSONArray("video_data")
            videos.getJSONObject(0).getJSONObject("video_detail").put("rec_filter_info", wrappedVideo)
            videos.getJSONObject(1).put("rec_filter_info", directVideo)
        })
        server.enqueue(cellReply("7600000000000000101", 6).withJson { json ->
            json.getJSONObject("data").getJSONObject("cell_view").put("cell_data", JSONArray())
        })
        server.enqueue(cellReply("7600000000000000102", 12).withJson { json ->
            val view = json.getJSONObject("data").getJSONObject("cell_view")
            val cell = view.getJSONArray("cell_data").getJSONObject(0)
            view.remove("cell_data")
            view.put("video_data", cell.getJSONArray("video_data"))
            view.put("rec_filter_info", continuation)
        })
        server.enqueue(cellReply("7600000000000000103", 18))
        server.enqueue(cellReply("7600000000000000104", 24))

        val c = cursor()
        val client = client()
        client.page(null, c)
        val entry = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.PATH, entry.encodedPath)
        assertNull(entry.queryParameter("rec_filter_info_list"))

        assertTrue(client.page(null, c).items.isEmpty())
        assertEquals(6, c.offset)
        assertRecFilters(cellExtra, wrappedVideo, directVideo)
        assertEquals("7600000000000000102", client.page(null, c).items.single().series.id)
        assertRecFilters(cellExtra, wrappedVideo, directVideo)
        client.page(null, c)
        assertRecFilters(continuation)
        client.page(null, c)
        assertRecFilters()
    }

    @Test fun sessionRolloverNeverSendsThePreviousSessionsRecommendationFilters() {
        val oldRecord = recFilter(7600000000000000051L)
        val newRecord = recFilter(7600000000000000061L)
        server.enqueue(infiniteFeed("previous-session").withJson { json ->
            json.getJSONObject("data").getJSONArray("tab_item").getJSONObject(1).put("rec_filter_info", oldRecord)
        })
        server.enqueue(cellReply("7600000000000000102", 6, "new-session").withJson { json ->
            json.getJSONObject("data").getJSONObject("cell_view").put("rec_filter_info", newRecord)
        })
        server.enqueue(cellReply("7600000000000000103", 12, "new-session"))

        val c = cursor()
        val client = client()
        client.page(null, c)
        assertNull(server.takeRequest().requestUrl!!.queryParameter("rec_filter_info_list"))
        client.page(null, c)
        assertRecFilters(oldRecord, session = "previous-session")
        assertEquals("new-session", c.session)
        client.page(null, c)
        assertRecFilters(newRecord, session = "new-session")
    }

    @Test fun sameSessionContinuationIgnoresRolloverBeforeUpdatingPagination() {
        val pending = recFilter(7600000000000000051L)
        server.enqueue(cellReply("7600000000000000103", 12, "new-session").withJson { json ->
            json.getJSONObject("data").getJSONObject("cell_view")
                .put("rec_filter_info", recFilter(7600000000000000061L))
        })
        val c = cursor("cell-session", 6).apply {
            flow = GuessFlow("9001", "8001", "fixture-v7")
            continueSessionOnly = true
            pendingRecFilterInfo.add(pending.toString())
        }

        assertThrows(AccountProtocolException::class.java) { client().page(null, c) }
        assertRecFilters(pending)
        assertEquals("cell-session", c.session)
        assertEquals(6, c.offset)
        assertEquals(setOf(pending.toString()), c.pendingRecFilterInfo)
    }

    @Test fun restartedRoundDropsUnsentRecordsEvenIfTheServerReusesTheSessionId() {
        server.enqueue(infiniteFeed("cell-session").withJson { json ->
            json.getJSONObject("data").getJSONArray("tab_item").getJSONObject(1)
                .put("rec_filter_info", recFilter(7600000000000000071L))
        })
        server.enqueue(infiniteFeed("cell-session"))
        server.enqueue(cellReply("7600000000000000102", 6))

        val c = cursor()
        val client = client()
        client.page(null, c)
        server.takeRequest()
        c.restartServer()

        client.page(null, c)
        val restarted = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.PATH, restarted.encodedPath)
        assertNull(restarted.queryParameter("rec_filter_info_list"))
        client.page(null, c)
        assertRecFilters()
    }

    @Test fun cellContinuationRejectsAStalledCursor() {
        server.enqueue(infiniteFeed())
        server.enqueue(cellReply("7600000000000000102", 0))
        val c = cursor()
        client().page(null, c)
        val error = assertThrows(AccountProtocolException::class.java) { client().page(null, c) }
        assertTrue(error.message!!.contains("游标未前进"))
    }

    @Test fun entryWithoutCompleteContextKeepsTabPaging() {
        server.enqueue(feed().setBody(infiniteFeed().getBody()!!.readUtf8().replace("\"8001\"", "\"not-a-plan\"")))
        val c = cursor()
        client().page(null, c)
        assertNull(c.flow)
        assertEquals(4, c.offset)
    }

    @Test fun changedIdentityRereadsTheEntry() {
        server.enqueue(infiniteFeed())
        server.enqueue(feed("again"))
        val other = PlaybackDevice.Identity("5555555555555555", "6666666666666666", "cdid-2", "")
        var current = registered
        val c = cursor()
        val client = client(identity = { current })
        client.page(null, c)
        current = other
        assertTrue(client.page(null, c).restarted)
        server.takeRequest()
        val reread = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.PATH, reread.encodedPath)
        assertEquals("0", reread.queryParameter("offset"))
        assertEquals("5555555555555555", reread.queryParameter("device_id"))
    }

    @Test fun renewedCredentialsForTheSameDeviceKeepTheContinuation() {
        server.enqueue(infiniteFeed())
        server.enqueue(cellReply("7600000000000000102", 3))
        var current = registered
        val c = cursor()
        val client = client(identity = { current })
        client.page(null, c)
        current = PlaybackDevice.Identity(registered.deviceId, registered.iid, registered.cdid, "ttreq=renewed")

        assertFalse(client.page(null, c).restarted)
        server.takeRequest()
        val continuation = server.takeRequest()
        assertEquals(GuessFeedClient.CELL_PATH, continuation.requestUrl!!.encodedPath)
        assertEquals("ttreq=renewed", continuation.getHeader("Cookie"))
        assertEquals(3, c.offset)
    }

    @Test fun entryCarriesFullFilterIdsTemplateSessionUuidAndPullRefresh() {
        server.enqueue(infiniteFeed())
        val ids = (0 until 540).map { (7600000000000000001L + it).toString() }
        val c = cursor().apply {
            filterIds = ids
            recentImprGids = listOf("7701000000000000001", "7701000000000000002")
            pullRefresh = true
        }
        client().page(null, c)
        val url = server.takeRequest().requestUrl!!
        assertEquals(GuessFeedClient.PATH, url.encodedPath)
        assertEquals("7", url.queryParameter("client_template"))
        assertEquals("1026", url.queryParameter("client_req_type"))
        assertEquals(c.sessionUuid, url.queryParameter("session_uuid"))
        assertEquals("7701000000000000001,7701000000000000002", url.queryParameter("recent_impr_gid"))
        val sentIds = url.queryParameter("filter_ids")!!.split(",")
        assertEquals(540, sentIds.size)
        assertEquals(ids.first(), sentIds.first())
        assertEquals(ids.last(), sentIds.last())
    }

    @Test fun uriTooLongShrinksFilterIdsKeepingHeadAndTail() {
        server.enqueue(MockResponse().setResponseCode(414))
        server.enqueue(feed())
        val ids = (0 until 400).map { (7600000000000000001L + it).toString() }
        val c = cursor().apply { filterIds = ids }
        assertEquals(2, client().page(null, c).items.size)
        val firstIds = server.takeRequest().requestUrl!!.queryParameter("filter_ids")!!.split(",")
        val shrunkIds = server.takeRequest().requestUrl!!.queryParameter("filter_ids")!!.split(",")
        assertEquals(400, firstIds.size)
        assertEquals(GuessFeedClient.FALLBACK_FILTER_LIMIT, shrunkIds.size)
        assertEquals(ids.first(), shrunkIds.first())
        assertEquals(ids.last(), shrunkIds.last())
    }

    @Test fun recordBudgetUsesEncodedBytesAndKeepsNewestWholeRecords() {
        val records = (1L..3L).map { recFilter(it).put("title", "剧".repeat(180)) }
        val oversized = recFilter(4).put("title", "剧".repeat(600))
        val c = cursor().apply {
            pullRefresh = true
            (records + oversized).forEach { pendingRecFilterInfo.add(it.toString()) }
        }
        server.enqueue(feed())
        client().page(null, c)
        val url = server.takeRequest().requestUrl!!
        val encoded = url.encodedQuery!!.substringAfter("rec_filter_info_list=").substringBefore('&')
        assertTrue(encoded.length <= GuessFeedClient.REC_FILTER_QUERY_BYTES)
        val expected = records.takeLast(2).joinToString(",", "[", "]")
        assertEquals(Json.parse(expected), Json.parse(url.queryParameter("rec_filter_info_list")!!))
    }

    @Test fun consecutiveEmptyPagesBoundThePendingRecordsAndRefreshTheirOrder() {
        val c = cursor("cell-session").apply { flow = GuessFlow("9001", "8001", "fixture-v7") }
        val client = client()
        val ids = listOf(1L, 2L, 1L, 3L)
        ids.forEachIndexed { index, id ->
            server.enqueue(cellReply("777", (index + 1) * 6).withJson { reply ->
                reply.getJSONObject("data").getJSONObject("cell_view")
                    .put("cell_data", JSONArray()).put("rec_filter_info", recFilter(id).put("title", "剧".repeat(180)))
            })
            assertTrue(client.page(null, c).items.isEmpty())
            assertTrue(c.pendingRecFilterInfo.size <= 2)
        }
        assertEquals(listOf(1L, 3L), c.pendingRecFilterInfo.map { JSONObject(it).getLong("rec_group_id") })
    }

    @Test fun badOrLongRequestWithFewIdsRetriesOnceWithoutRecordsInTheSameSession() {
        val client = client()
        for (status in listOf(400, 414)) {
            val c = GuessCursor(GuessTab.COMIC).apply {
                session = "cell-session"
                offset = 6
                flow = GuessFlow("9001", "8001", "fixture-v7")
                continueSessionOnly = true
                filterIds = if (status == 400) listOf("99") else emptyList()
                pendingRecFilterInfo.add(recFilter(111).toString())
            }
            server.enqueue(MockResponse().setResponseCode(status))
            server.enqueue(cellReply("777", 12).withJson { reply ->
                reply.getJSONObject("data").getJSONObject("cell_view").put("rec_filter_info", recFilter(222))
            })
            assertFalse(client.page(null, c).restarted)
            val first = server.takeRequest().requestUrl!!
            val retry = server.takeRequest().requestUrl!!
            assertNotNull(first.queryParameter("rec_filter_info_list"))
            assertNull(retry.queryParameter("rec_filter_info_list"))
            assertEquals(GuessFeedClient.CELL_PATH, retry.encodedPath)
            for (key in listOf("tab_type", "session_id", "session_uuid", "cell_id", "plan_id", "offset", "filter_ids")) {
                assertEquals(key, first.queryParameter(key), retry.queryParameter(key))
            }
            assertEquals(12, c.offset)
            assertEquals(222L, JSONObject(c.pendingRecFilterInfo.single()).getLong("rec_group_id"))
        }
        assertEquals(4, server.requestCount)
    }

    @Test fun rejectedShortRetryDoesNotConsumeRecordsOrAdvanceTheCursor() {
        val c = cursor("cell-session", 6).apply {
            flow = GuessFlow("9001", "8001", "fixture-v7")
            filterIds = (1..400).map { it.toString() }
            pendingRecFilterInfo.add(recFilter(333).toString())
        }
        val before = c.checkpoint()
        server.enqueue(MockResponse().setResponseCode(414))
        server.enqueue(MockResponse().setResponseCode(400))
        server.enqueue(cellReply("888", 12))
        val error = assertThrows(AccountProtocolException::class.java) { client().page(null, c) }
        assertEquals(400, error.errorCode)
        assertEquals(2, server.requestCount)
        server.takeRequest()
        val retry = server.takeRequest().requestUrl!!
        assertNull(retry.queryParameter("rec_filter_info_list"))
        assertEquals(GuessFeedClient.FALLBACK_FILTER_LIMIT, retry.queryParameter("filter_ids")!!.split(",").size)
        assertEquals(before, c.checkpoint())
    }

    @Test fun parsesExactImpressionMetadataAndReportsFilterImpressions() {
        server.enqueue(infiniteFeed().withJson { json ->
            val video = json.getJSONObject("data").getJSONArray("tab_item").getJSONObject(1)
                .getJSONArray("cell_data").getJSONObject(0)
                .getJSONArray("cell_data").getJSONObject(0)
            video.put("show_type", 407)
            val row = video.getJSONArray("video_data").getJSONObject(0)
            row.put("recommend_group_id", 7701328426518465561L)
            row.put("recommend_info", """{"request_id":"req-1"}""")
            row.put("content_type", 1004)
        })
        server.enqueue(MockResponse().setBody("""{"code":0,"message":"SUCCESS"}"""))

        val client = client(identity = { registered })
        val batch = client.page(credentials, cursor())
        val impression = checkNotNull(batch.items[0].impression)
        assertEquals("7701328426518465561", impression.groupId)
        assertEquals("""{"request_id":"req-1"}""", impression.recommendInfo)
        assertEquals(1004, impression.contentType)
        assertEquals(407, impression.showType)

        assertTrue(client.reportImpressions(credentials, listOf(impression)))
        server.takeRequest() // feed request
        val report = server.takeRequest()
        assertEquals("POST", report.method)
        assertEquals(GuessFeedClient.REPORT_STAT_PATH, report.requestUrl!!.encodedPath)
        assertNotNull(report.getHeader("x-medusa"))
        assertNotNull(report.getHeader("x-ss-stub"))
        assertEquals("sessionid=offline-test", report.getHeader("Cookie"))
        val body = JSONObject(report.body.readUtf8())
        assertEquals(1, body.getInt("scene"))
        val item = body.getJSONArray("stat_data").getJSONObject(0)
        assertEquals("7701328426518465561", item.getString("group_id"))
        assertEquals("""{"request_id":"req-1"}""", item.getString("recommend_info"))
        assertEquals(9, item.getInt("candidate_data_type"))
        assertEquals(1004, item.getInt("content_type"))
        assertEquals(407, item.getInt("show_type"))
        assertEquals(1, item.getInt("stat_item_type"))
    }

    @Test fun parseWireExtractsFirstEpisodeVidAndCheckpointAllowsZeroOffset() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""
            {"code":0,"data":{"tab_item":[{"tab_type":16,"session_id":"sess-0","bottom_unlimited":true,
            "client_template":7,"bookstore_id":"4567","version_tag":"v1","cell_data":[{"cell_id":"1234",
            "cell_data":[{"video_data":[
                {"vid":"7700000000000000099","video_detail":{"series_id":"7300000000000000001","series_title":"带集表短剧",
                 "episode_cnt":20,"video_list":[{"vid":"7700000000000000002","vid_index":2},{"vid":"7700000000000000001","vid_index":1}]}},
                {"vid":"7700000000000000088","video_detail":{"series_id":"7300000000000000002","series_title":"直出短剧","episode_cnt":10}}
            ]}]}]}]}}
        """.trimIndent()))
        server.start()
        try {
            val client = GuessFeedClient(OkHttpClient(), listOf(server.url("/")), identities = { null })
            val c = GuessCursor()
            val batch = client.page(null, c)
            assertEquals(2, batch.items.size)
            assertEquals("7700000000000000001", batch.items[0].firstEpisodeVid)
            assertEquals("7700000000000000088", batch.items[1].firstEpisodeVid)
            assertEquals(0, c.offset)
            val cp = checkNotNull(c.checkpoint())
            assertEquals("sess-0", cp.session)
            assertEquals(0, cp.offset)
            assertEquals("1234", cp.flow.cellId)
        } finally {
            server.shutdown()
        }
    }
}
