// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

/** Issue #6: accounts on the light shelf logic get `data: null` from video/info. */
class CloudFavoritesTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    private val replies = mutableMapOf<String, String>()
    private val credentials = AccountCredentials("sessionid=private-fixture", "7100000000000000001", "7200000000000000001")

    @Before fun start() {
        server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) =
                MockResponse().setBody(replies[request.requestUrl!!.encodedPath] ?: """{"code":0,"data":null}""")
        }
        server.start()
    }
    @After fun stop() { server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll() }

    private fun client() = CloudAccountClient(http, server.url("/"), server.url("/service/2/device_register/"))
    private fun paths() = (0 until server.requestCount).map { server.takeRequest().requestUrl!!.encodedPath }

    @Test fun lightListIsReadAndNamedFromTheDetailBatch() {
        replies[LIST] = """{"code":0,"data":{"max_bookshelf_cnt":10000,"video_shelf_info":[
            {"series_id":7702763145030290457,"book_type":2,"collect_time":1762000000},
            {"series_id":"7702000000000000002","book_type":2,"collect_time":1763000000},
            {"series_id":"bad"}]}}"""
        replies[DETAIL] = """{"code":0,"data":[{"book_id":"7702763145030290457","book_name":"万妖图录传","thumb_url":"https://p.example.invalid/a.jpg","episode_cnt":80}]}"""
        val rows = client().favorites(credentials)
        assertEquals(listOf("7702000000000000002", "7702763145030290457"), rows.map { it.series.id })
        assertEquals(1763000000000L, rows[0].collectedAt)
        assertEquals("剧集 7702000000000000002", rows[0].series.title)
        assertEquals("万妖图录传", rows[1].series.title)
        assertEquals("全 80 集", rows[1].series.badge)
        assertEquals(listOf(LIST, DETAIL), paths())
    }

    @Test fun favoritesUsePublishedChaptersEvenWhenDeclaredTotalsAreHigher() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":"701","collect_time":30},{"series_id":"702","collect_time":20},{"series_id":"703","collect_time":10}]}}"""
        replies[DETAIL] = """{"code":0,"data":[
            {"book_id":"701","chapter_number":51,"drama_chapter_number":300,"final_chapter_number":300},
            {"book_id":"702","chapter_number":"167","drama_chapter_number":300,"episode_cnt":300},
            {"book_id":"703","chapter_number":86,"drama_chapter_number":89,"serial_count":90,"final_chapter_number":90}]}"""
        val rows = client().favorites(credentials)
        assertEquals(listOf("全 51 集", "全 167 集", "全 86 集"), rows.map { it.series.badge })
        assertEquals(listOf(LIST, DETAIL), paths())
    }

    @Test fun invalidChapterCountsFallBackToEpisodeCountsButNotPlannedTotals() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":"701"},{"series_id":"702"},{"series_id":"703"},{"series_id":"704"}]}}"""
        replies[DETAIL] = """{"code":0,"data":[
            {"book_id":"701","chapter_number":0,"episode_count":"38"},
            {"book_id":"702","chapter_number":"invalid","episode_cnt":42},
            {"book_id":"703","chapter_number":-1,"drama_chapter_number":300},
            {"book_id":"704","drama_chapter_number":300}]}"""
        assertEquals(listOf("全 38 集", "全 42 集", "", ""), client().favorites(credentials).map { it.series.badge })
    }

    @Test fun legacyFavoritesReadPublishedChaptersFromTheVideoOrOuterRow() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[]}}"""
        replies[INFO] = """{"code":0,"data":{"video_shelf_info":[
            {"video_data":{"series_id":"701","title":"甲","cover":"https://p.example.invalid/a","chapter_number":"51","episode_count":300}},
            {"video_data":{"series_id":"702","title":"乙","cover":"https://p.example.invalid/b","episode_cnt":300},"chapter_number":115}]}}"""
        assertEquals(listOf("全 51 集", "全 115 集"), client().favorites(credentials).map { it.series.badge })
        assertEquals(listOf(LIST, INFO), paths())
    }

    @Test fun emptyLightListTrustsANullLegacyShelfAsEmpty() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[],"max_bookshelf_cnt":10000}}"""
        assertTrue(client().favorites(credentials).isEmpty())
        assertEquals(listOf(LIST, INFO), paths())
    }

    @Test fun emptyLightListCannotConfirmRemovalAfterALegacyReadFailure() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[]}}"""
        for (reply in listOf("""{"code":4}""", """{"code":0,"data":{}}""")) {
            replies[INFO] = reply
            assertThrows(java.io.IOException::class.java) { client().favoriteShelf(credentials) }
        }
    }

    @Test fun emptyLightListStillShowsAnOldLogicShelf() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":null}}"""
        replies[INFO] = """{"code":0,"data":{"video_shelf_info":[{"video_data":{"series_id":"701","title":"甲"},"collect_time":5}]}}"""
        assertEquals(listOf("701"), client().favorites(credentials).map { it.series.id })
    }

    @Test fun failedLightListFallsBackToTheLegacyShelf() {
        replies[LIST] = """{"code":4,"message":"unknown"}"""
        replies[INFO] = """{"code":0,"data":{"video_shelf_info":[{"video_data":{"series_id":"701","title":"甲"},"collect_time":5}]}}"""
        assertEquals(listOf("701"), client().favorites(credentials).map { it.series.id })
        // Without a light answer a null legacy shelf is still a format error, so the cached shelf is kept.
        replies[INFO] = """{"code":0,"data":null}"""
        assertThrows(java.io.IOException::class.java) { client().favorites(credentials) }
    }

    @Test fun expiredSessionOnTheLightListIsNotMaskedByTheFallback() {
        replies[LIST] = """{"code":1003}"""
        val error = assertThrows(AccountProtocolException::class.java) { client().favorites(credentials) }
        assertTrue(error.requiresLogin)
        assertEquals(listOf(LIST), paths())
    }

    @Test fun failedDetailBatchSplitsAndRecoversMetadata() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":"7700000000000000001","book_type":2,"collect_time":1762000001},
            {"series_id":"7700000000000000002","book_type":2,"collect_time":1762000002},
            {"series_id":"7700000000000000003","book_type":2,"collect_time":1762000003},
            {"series_id":"7700000000000000004","book_type":2,"collect_time":1762000004}]}}"""
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.requestUrl!!.encodedPath == LIST) return MockResponse().setBody(replies[LIST]!!)
                val ids = request.requestUrl!!.queryParameter("book_id").orEmpty().split(',').filter { it.isNotBlank() }
                // Full 4-item batch fails with a server refusal; split 2-item batches succeed.
                if (ids.size >= 4) return MockResponse().setBody("""{"code":4,"message":"too large"}""")
                val items = ids.joinToString(",") { id ->
                    """{"book_id":"$id","book_name":"短剧$id","thumb_url":"https://p.example.invalid/$id.jpg","episode_cnt":60}"""
                }
                return MockResponse().setBody("""{"code":0,"data":[$items]}""")
            }
        }
        val rows = client().favorites(credentials)
        assertEquals(4, rows.size)
        assertTrue(rows.all { it.series.title.startsWith("短剧") && it.series.cover.startsWith("https://") })
    }

    @Test fun favoriteShelfSkipsMultiDetailRequests() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":"7700000000000000001","book_type":2,"collect_time":1762000001}]}}"""
        val rows = client().favoriteShelf(credentials)
        assertEquals(listOf("7700000000000000001"), rows.map { it.series.id })
        assertEquals(listOf(LIST), paths())
    }

    @Test fun lightShelfKeepsTheAlbumWhenSeriesIdIsZero() {
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":0,"book_id_str":"7716889263073135641","collect_time":20},
            {"series_id":"701","collect_time":10}]}}"""
        assertEquals(listOf("7716889263073135641", "701"), client().favoriteShelf(credentials).map { it.series.id })
    }

    @Test fun legacyAlbumKeepsParentInsteadOfPreviewAndRetainsUntitledRows() {
        replies[LIST] = """{"code":0,"data":null}"""
        replies[INFO] = """{"code":0,"data":{"video_shelf_info":[
            {"book_id":"800","video_data":{"content_type":1003,"series_id":"801","album_info":{"album_id":"800"},"title":"合集"}},
            {"series_id_str":"702"},
            {"series_id":"703","video_data":{"content_type":1001,"series_id":"703","album_info":{"album_id":"704"},"title":"单条"}}]}}"""
        assertEquals(listOf("800", "702", "703"), client().favoriteShelf(credentials).map { it.series.id })
    }

    @Test fun albumRemovalUsesOnlyTheParentAndTheActualShelfType() {
        // A synthetic book_type checks round-tripping. It is independent of content_type.
        val id = "7716889263073135641"
        replies[LIST] = """{"code":0,"data":{"video_shelf_info":[
            {"series_id":0,"book_id_str":"$id","book_type":"7",
             "video_data":{"content_type":1003,"series_id":"801","album_info":{"album_id":"$id"}}}]}}"""
        val client = client()
        val album = requireNotNull(client.favoriteShelf(credentials).checkedItem(id))
        client.setFavorite(credentials, album.series.id, add = false, bookType = requireNotNull(album.bookType))
        assertEquals(LIST, server.takeRequest().requestUrl!!.encodedPath)
        val write = server.takeRequest().readGzipWrite("/reading/bookapi/bookshelf/video/update/v")
        val entries = write.getJSONArray("update_bookshelf_video_list")
        assertEquals(1, entries.length())
        val entry = entries.getJSONObject(0)
        assertEquals(id, entry.get("book_id"))
        assertEquals(7, entry.get("book_type"))
        assertEquals(1, entry.get("video_shelf_operate_type"))
        assertEquals("", entry.get("group_name"))
        assertEquals(2, server.requestCount)
    }

    @Test fun incompleteOrConflictingShelfCannotConfirmRemoval() {
        val client = client()
        for (data in listOf(
            """{"has_more":true,"video_shelf_info":[]}""",
            """{"video_shelf_info":[{"series_id":"702"},{"series_id":false}]}""",
            """{"video_shelf_info":[{"series_id":"701","book_id":"702"}]}""",
            """{"video_shelf_info":[{"series_id":"702","series_id_str":"701"}]}""",
            """{"video_shelf_info":[{"series_id":"701","book_type":true}]}""",
            """{"video_shelf_info":[{"series_id":"701","book_type":2},{"series_id":"701","book_type":7}]}""",
            """{"video_shelf_info":[{"series_id":"702","book_type":2},{"series_id":"702","book_type":7}]}""",
        )) {
            replies[LIST] = """{"code":0,"data":$data}"""
            val shelf = client.favoriteShelf(credentials)
            assertFalse(shelf.complete)
            assertThrows(java.io.IOException::class.java) { shelf.checkedItem("701") }
        }
        assertTrue(paths().all { it == LIST })
    }

    private companion object {
        const val LIST = "/reading/bookapi/bookshelf/video/list/v1/"
        const val INFO = "/reading/bookapi/bookshelf/video/info/v1/"
        const val DETAIL = "/reading/bookapi/multi-detail/v1/"
    }
}
