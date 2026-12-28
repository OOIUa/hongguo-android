// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.danmaku

import com.hongguo.api.playback.Signer
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class DanmakuRepositoryTest {
    private var now = 0L
    private val sleeps = mutableListOf<Long>()

    private fun windowJson(start: Long, next: Long, comments: List<Triple<String, Long, String>>,
                           hasMore: Boolean = false, cursor: String = ""): String {
        val list = JSONArray()
        comments.forEach { (id, offset, text) ->
            list.put(JSONObject().put("comment", JSONObject()
                .put("comment_id", id)
                .put("common", JSONObject().put("content", JSONObject().put("text", text)))
                .put("expand", JSONObject().put("offset_time", offset))
                .put("stat", JSONObject().put("digg_count", 7))))
        }
        return JSONObject().put("code", 0).put("data", JSONObject()
            .put("data_list", list)
            .put("common_list_info", JSONObject().put("cursor", cursor).put("has_more", hasMore))
            .put("extra", JSONObject().put("next_query_danmaku_list_time", next))).toString()
    }

    /**
     * 身份择优测试用仓库：记录每次请求使用的 iid，并按 iid 决定返回多少条。
     * 候选身份依次从 [candidates] 取。
     */
    private fun pickerRepository(
        seen: MutableList<String>,
        candidates: List<String>,
        respond: (start: Long, iid: String) -> String,
    ): DanmakuRepository {
        now = 0L; sleeps.clear()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val iid = request.url.queryParameter("iid").orEmpty()
            seen += iid
            val buffer = okio.Buffer()
            request.body?.writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            val start = payload.getJSONObject("business_param").getLong("start_offset_time")
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(respond(start, iid).toResponseBody()).build()
        }.build()
        var next = 0
        fun identity(iid: String) = com.hongguo.api.playback.VendorConstants.device + mapOf(
            "iid" to iid, "device_id" to "1000000000000099",
        )
        val primary = identity("1000000000000001")
        return DanmakuRepository(
            http = http,
            device = primary,
            signer = Signer(device = primary, clock = { 1_792_016_000_000L }, random = { 0.0 }),
            identityCandidates = { identity(candidates[next++]) },
            clock = { now }, sleep = { sleeps += it }, random = { 0.0 },
        )
    }

    private fun comments(count: Int, start: Long) =
        (0 until count).map { Triple("c$it", start + it, "弹幕$it") }

    @Test fun `richer candidate identity is adopted for the window and later windows`() {
        val seen = mutableListOf<String>()
        val repo = pickerRepository(seen, listOf("2000000000000002")) { start, iid ->
            // 当前身份只有 2 条，候选身份有 5 条。
            val count = if (iid == "2000000000000002") 5 else 2
            windowJson(start, start + 30_000, comments(count, start))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(5, window.comments.size)
        assertEquals(listOf("1000000000000001", "2000000000000002"), seen)

        // 之后的窗口直接使用胜出的身份，不再比较。
        repo.window("123", "999", 120_000, 30_000)
        assertEquals("2000000000000002", seen.last())
    }

    @Test fun `sparser candidate is discarded and the original identity stays`() {
        val seen = mutableListOf<String>()
        val repo = pickerRepository(seen, listOf("2000000000000002")) { start, iid ->
            val count = if (iid == "2000000000000002") 1 else 4
            windowJson(start, start + 30_000, comments(count, start))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(4, window.comments.size)

        repo.window("123", "999", 120_000, 30_000)
        assertEquals("1000000000000001", seen.last())
    }

    @Test fun `empty window does not compare and waits for a window with comments`() {
        val seen = mutableListOf<String>()
        val repo = pickerRepository(seen, listOf("2000000000000002")) { start, iid ->
            val count = when {
                start == 0L -> 0
                iid == "2000000000000002" -> 6
                else -> 2
            }
            windowJson(start, start + 30_000, comments(count, start))
        }
        repo.window("123", "999", 120_000, 0)
        assertEquals(1, seen.size)          // 0 条不比较

        val second = repo.window("123", "999", 120_000, 30_000)
        assertEquals(6, second.comments.size)
        assertEquals(3, seen.size)          // 有弹幕的窗口才比较一次
    }

    @Test fun `dense window skips the comparison entirely`() {
        val seen = mutableListOf<String>()
        val repo = pickerRepository(seen, listOf("2000000000000002")) { start, _ ->
            windowJson(start, start + 30_000, comments(25, start))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(25, window.comments.size)
        assertEquals(1, seen.size)          // 已经够密，不浪费请求

        repo.window("123", "999", 120_000, 30_000)
        assertEquals("1000000000000001", seen.last())
    }

    private fun repository(respond: (Long, String) -> String): DanmakuRepository {
        now = 0L; sleeps.clear()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val buffer = okio.Buffer()
            request.body?.writeTo(buffer)
            val payload = JSONObject(buffer.readUtf8())
            val start = payload.getJSONObject("business_param").getLong("start_offset_time")
            assertEquals("601", request.header("comment-source"))
            assertEquals("1000", request.header("server-channel"))
            assertTrue(request.url.encodedPath.endsWith("/novel/commentapi/comment/list/999/v1/"))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(respond(start, payload.optString("cursor")).toResponseBody()).build()
        }.build()
        return DanmakuRepository(http, signer = Signer(clock = { 1_792_016_000_000L }, random = { 0.0 }),
            clock = { now }, sleep = { sleeps += it }, random = { 0.0 })
    }

    @Test fun windowParsesAnchoredCommentsAndNextStart() {
        val repo = repository { start, _ ->
            assertEquals(0L, start)
            windowJson(start, 30_000, listOf(Triple("a", 1200, "前排"), Triple("b", 45_000, "后续")))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(30_000, window.nextStartMs)
        assertEquals(listOf(Danmaku("a", 1200, "前排", 7), Danmaku("b", 45_000, "后续", 7)), window.comments)
    }

    @Test fun blankGatewayReplyFailsWithoutClaimingTheWindowWasLoaded() {
        val repo = repository { _, _ -> "" }
        assertThrows(IOException::class.java) { repo.window("123", "999", 120_000, 60_000) }
    }

    @Test fun emptyReplyRotatesToAnotherHostAndRecovers() {
        val hosts = mutableListOf<String>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            hosts += request.url.host
            val buffer = okio.Buffer()
            request.body?.writeTo(buffer)
            val start = JSONObject(buffer.readUtf8()).getJSONObject("business_param").getLong("start_offset_time")
            // 第一个主机回空正文（网关软拦截的固定表现），换主机后正常返回。
            val body = if (hosts.size == 1) "" else windowJson(start, start + 30_000, listOf(Triple("x", start, "换域后")))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody()).build()
        }.build()
        val repo = DanmakuRepository(http, signer = Signer(clock = { 1_792_016_000_000L }, random = { 0.0 }),
            clock = { now }, sleep = { }, random = { 0.0 })
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(listOf("换域后"), window.comments.map { it.text })
        assertEquals(2, hosts.size)
        assertNotEquals(hosts[0], hosts[1])
    }

    @Test fun nonJsonOrMissingPayloadIsNotAValidEmptyList() {
        for (body in listOf("<html>blocked</html>", "{}", """{"code":0,"data":null}""",
                """{"code":0,"data":{}}""", """{"code":0,"data":{"data_list":"unknown"}}""")) {
            val repo = repository { _, _ -> body }
            assertThrows(IOException::class.java) { repo.window("123", "999", 120_000, 0) }
        }
    }

    @Test fun serverCooldownIsHonoredBeforeRetrying() {
        var calls = 0
        val repo = repository { start, _ ->
            calls++
            if (calls == 1) JSONObject().put("code", 8).put("message", """{"min_ban_time":3,"max_ban_time":5}""").toString()
            else windowJson(start, 30_000, listOf(Triple("a", 100, "来了")))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(2, calls)
        assertEquals(listOf(3_000L), sleeps.filter { it >= 1_000 })
        assertEquals(1, window.comments.size)
    }

    @Test fun persistentCooldownEventuallyFails() {
        val repo = repository { _, _ -> JSONObject().put("code", 8).put("message", """{"min_ban_time":2}""").toString() }
        assertThrows(IOException::class.java) { repo.window("123", "999", 120_000, 0) }
        assertEquals(listOf(2_000L, 2_000L), sleeps.filter { it >= 1_000 })
    }

    @Test fun plainErrorCodeWithoutCooldownFailsImmediately() {
        val repo = repository { _, _ -> JSONObject().put("code", 1001).put("message", "bad request").toString() }
        assertThrows(IOException::class.java) { repo.window("123", "999", 120_000, 0) }
    }

    @Test fun nextStartNeverMovesBackwards() {
        val repo = repository { start, _ -> windowJson(start, start, emptyList()) }
        assertEquals(30_000, repo.window("123", "999", 120_000, 0).nextStartMs)
    }

    @Test fun inWindowPaginationFollowsCursorAndDeduplicates() {
        val repo = repository { start, cursor ->
            if (cursor.isEmpty()) windowJson(start, 30_000, listOf(Triple("a", 100, "一"), Triple("b", 200, "二")),
                hasMore = true, cursor = "p2")
            else windowJson(start, 30_000, listOf(Triple("b", 200, "二"), Triple("c", 300, "三")))
        }
        val window = repo.window("123", "999", 120_000, 0)
        assertEquals(listOf("a", "b", "c"), window.comments.map { it.id })
        assertEquals(30_000, window.nextStartMs)
    }

    @Test fun pageTwoFailureKeepsFirstPageVisibleAndRetryDoesNotRepeatIt() {
        val cursors = mutableListOf<String>()
        val repo = repository { start, cursor ->
            cursors += cursor
            when {
                cursor.isEmpty() -> windowJson(start, 30_000, listOf(Triple("a", 500, "第一条")), true, "p2")
                cursors.size == 2 -> "invalid"
                else -> windowJson(start, 30_000, listOf(Triple("b", 1_600, "第二条")))
            }
        }
        val loader = DanmakuLoader(repo, "123", "999", 30_000, clock = { now })
        loader.loadUpTo(0)
        assertEquals("第一条", loader.between(0, 1_000).single().text)
        now += 1_000
        loader.loadUpTo(1_000)
        loader.loadUpTo(2_000)
        assertEquals(listOf("", "p2", "", "p2"), cursors)
        assertEquals(listOf("第一条", "第二条"), loader.between(0, 2_000).map { it.text })
    }

    @Test fun consecutiveRequestsAreThrottled() {
        val repo = repository { start, _ -> windowJson(start, start + 30_000, emptyList()) }
        repo.window("123", "999", 120_000, 0)
        repo.window("123", "999", 120_000, 30_000)
        assertEquals(listOf(180L), sleeps)
    }

    @Test fun firstRequestAtRealEpochDoesNotSleep() {
        val repo = repository { start, _ -> windowJson(start, start + 30_000, emptyList()) }
        now = 1_792_016_000_000L
        repo.window("123", "999", 120_000, 0)
        assertTrue(sleeps.isEmpty())
    }

    @Test fun cooldownMessageParsing() {
        assertEquals(3_000, DanmakuRepository.cooldownMs("""{"min_ban_time":3,"max_ban_time":5}"""))
        assertEquals(5_000, DanmakuRepository.cooldownMs("""{"max_ban_time":5}"""))
        assertEquals(0, DanmakuRepository.cooldownMs("not json"))
        assertEquals(0, DanmakuRepository.cooldownMs(""))
    }

    @Test fun dedupeSortsByOffsetAndPrefersIds() {
        val rows = listOf(
            Danmaku("b", 200, "二", 0), Danmaku("a", 100, "一", 0), Danmaku("b", 200, "二-改", 0),
            Danmaku("", 150, "匿名", 0), Danmaku("", 150, "匿名", 0),
        )
        val result = DanmakuRepository.dedupe(rows)
        assertEquals(listOf(Danmaku("a", 100, "一", 0), Danmaku("", 150, "匿名", 0), Danmaku("b", 200, "二-改", 0)), result)
    }
}

class DanmakuLoaderTest {
    private var now = 0L

    private fun windowJson(start: Long, next: Long, texts: List<String>): String {
        val list = JSONArray()
        texts.forEachIndexed { index, text ->
            list.put(JSONObject().put("comment", JSONObject()
                .put("comment_id", "$start-$index")
                .put("common", JSONObject().put("content", JSONObject().put("text", text)))
                .put("expand", JSONObject().put("offset_time", start + index * 1000))))
        }
        return JSONObject().put("code", 0).put("data", JSONObject()
            .put("data_list", list)
            .put("common_list_info", JSONObject().put("cursor", "").put("has_more", false))
            .put("extra", JSONObject().put("next_query_danmaku_list_time", next))).toString()
    }

    private fun loader(durationMs: Long, leadMs: Long = 60_000, respond: (Long) -> String): Pair<DanmakuLoader, MutableList<Long>> {
        now = 0L
        val requested = mutableListOf<Long>()
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            val buffer = okio.Buffer()
            chain.request().body?.writeTo(buffer)
            val start = JSONObject(buffer.readUtf8()).getJSONObject("business_param").getLong("start_offset_time")
            requested += start
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(respond(start).toResponseBody()).build()
        }.build()
        val repo = DanmakuRepository(http, signer = Signer(clock = { 1_792_016_000_000L }, random = { 0.0 }),
            clock = { now }, sleep = { }, random = { 0.0 })
        return DanmakuLoader(repo, "123", "999", durationMs, leadMs, { now }) to requested
    }

    @Test fun buffersWindowsAheadOfPlayback() {
        val (loader, requested) = loader(180_000) { start -> windowJson(start, start + 30_000, listOf("弹幕$start")) }
        loader.loadUpTo(0)
        assertEquals(listOf(0L, 30_000L, 60_000L), requested)
        assertEquals(3, loader.buffered)
        assertEquals(listOf("弹幕0"), loader.between(0, 1_000).map { it.text })
        assertEquals(listOf("弹幕30000"), loader.between(1_000, 31_000).map { it.text })
    }

    @Test fun mergesOnlyDistinctCommentsAcrossWindowsWithoutReloadingOnToggle() {
        val (loader, requested) = loader(60_000, leadMs = 0) { start ->
            if (start == 0L) windowJson(29_000L, 30_000L, listOf("好看"))
            else windowJson(29_000L, 60_000L, listOf("好看", "好看", "好看"))
        }
        loader.loadUpTo(0)
        assertEquals("好看", loader.between(29_000, 30_000).single().text)
        loader.loadUpTo(30_000)
        assertEquals(3, loader.buffered)
        assertEquals("好看 ×3", loader.between(29_000, 30_000, true).single().text)
        assertTrue(loader.between(30_000, 32_000, true).isEmpty())
        assertEquals(listOf("好看", "好看", "好看"), loader.between(29_000, 32_000, false).map { it.text })
        assertEquals("好看 ×3", loader.between(29_000, 32_000, true).single().text)
        assertEquals(listOf(0L, 30_000L), requested)
    }

    @Test fun forwardSeekSkipsUnwatchedWindows() {
        val (loader, requested) = loader(600_000) { start -> windowJson(start, start + 30_000, emptyList()) }
        loader.loadUpTo(0)
        requested.clear()
        loader.loadUpTo(300_000)
        assertEquals(listOf(300_000L, 330_000L, 360_000L), requested)
    }

    @Test fun resumeNearEndThenRewindFillsOnlyTheUnwatchedGap() {
        val (loader, requested) = loader(120_000) { start ->
            windowJson(start, start + 30_000, listOf("弹幕$start"))
        }
        loader.loadUpTo(95_000)
        loader.loadUpTo(36_000)
        loader.loadUpTo(0)
        loader.loadUpTo(95_000)
        assertEquals(listOf(90_000L, 30_000L, 60_000L, 0L), requested)
        assertEquals(4, loader.buffered)
    }

    @Test fun remembersServerWindowBoundariesAndPicksUpLongerDuration() {
        val (loader, requested) = loader(35_000) { start -> windowJson(start, start + 20_000, emptyList()) }
        loader.loadUpTo(0)
        loader.durationMs = 100_000
        loader.loadUpTo(37_000)
        loader.loadUpTo(38_000)
        assertEquals(listOf(0L, 20_000L, 40_000L, 60_000L, 80_000L), requested)
    }

    @Test fun invalidWindowRetriesWithBackoffButSuccessfulEmptyListIsCached() {
        var offline = true
        val (loader, requested) = loader(60_000) { start ->
            if (offline) "" else windowJson(start, start + 30_000, if (start == 0L) listOf("到了") else emptyList())
        }
        loader.loadUpTo(0)
        offline = false
        loader.loadUpTo(500)
        assertEquals(listOf(0L, 0L), requested)
        now += 1_000
        loader.loadUpTo(1_000)
        loader.loadUpTo(2_000)
        assertEquals(listOf(0L, 0L, 0L, 30_000L), requested)
        assertEquals("到了", loader.between(0, 2_000).single().text)
    }

    @Test fun stopsRequestingOnceEpisodeFullyBuffered() {
        val (loader, requested) = loader(60_000) { start -> windowJson(start, start + 30_000, emptyList()) }
        loader.loadUpTo(0)
        val count = requested.size
        loader.loadUpTo(50_000)
        assertEquals(count, requested.size)
    }

    @Test fun failuresBackOffAndStopAfterTenFailedWindows() {
        val (loader, requested) = loader(600_000) { throw IOException("offline") }
        loader.loadUpTo(0)
        // 一次窗口请求在失败时会轮换主机／签名形态再试一次（最多两次），然后进入退避。
        assertEquals(2, requested.size)
        // A second call inside the backoff window does not hit the network.
        loader.loadUpTo(0)
        assertEquals(2, requested.size)
        now += 1_000
        loader.loadUpTo(0)
        assertEquals(4, requested.size)
        now += 4_000
        loader.loadUpTo(0)
        assertEquals(6, requested.size)
        now += 15_000
        loader.loadUpTo(0)
        assertEquals(8, requested.size)
        repeat(10) {
            now += 15_000
            loader.loadUpTo(0)
        }
        assertEquals(20, requested.size)
        assertEquals(1_000L, DanmakuLoader.backoffMs(1))
        assertEquals(4_000L, DanmakuLoader.backoffMs(2))
        assertEquals(15_000L, DanmakuLoader.backoffMs(7))
    }

    @Test fun betweenFiltersByOffsetRange() {
        val (loader, _) = loader(120_000) { start -> windowJson(start, start + 30_000, listOf("a", "b", "c")) }
        loader.loadUpTo(0)
        assertEquals(listOf("a", "b"), loader.between(0, 2_000).map { it.text })
        assertTrue(loader.between(5_000, 5_000).isEmpty())
    }

    @Test fun unknownDurationWaitsForMetadata() {
        val (loader, requested) = loader(0) { start -> windowJson(start, start + 30_000, emptyList()) }
        loader.loadUpTo(0)
        assertTrue(requested.isEmpty())
        loader.durationMs = 120_000
        loader.loadUpTo(0)
        assertFalse(requested.isEmpty())
    }
}
