// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.account.protocol

import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

class RelatedWorksTest {
    private lateinit var server: MockWebServer
    private val http = OkHttpClient()
    @Before fun start() { server = MockWebServer(); server.start() }
    @After fun stop() { server.shutdown(); http.dispatcher.executorService.shutdownNow(); http.connectionPool.evictAll() }

    private fun row(id: String, type: Int, tag: String, episodes: Int = 80, extra: String = "") =
        """{"series_id":"$id","title":"作品$id","content_type":$type,"episode_cnt":$episodes,"cover":"https:\\/\\/p.example.invalid\\/$id.jpg","video_desc":"简介","tag_info":{"text":"$tag"}$extra}"""
    private fun plan(vararg rows: String) = """{"code":0,"data":[{"cell_name":"相关作品","show_type":547,"video_data":[${rows.joinToString(",")}]},
        {"cell_name":"猜你喜欢","show_type":506,"video_data":[${row("9", 1004, "")}]}]}"""
    private fun work(n: Int, upcoming: Boolean = false, id: String = "7$n") = RelatedWork(Series(id, "第$n", "", "", ""), "第${n}季", upcoming, n)

    @Test fun parseKeepsThePlayableRelatedCellOnly() {
        val works = RelatedWorks.parse(JSONObject(plan(row("1", 1004, "第1季"), row("2", 1, "第2季"), row("3", 1007, "第4季", 0), row("4", 1002, "第5季", 0),
            row("5", 1004, "同IP"), row("100", 1004, "第3季"), row("6", 5, "小说"), row("7", 1004, "第6季", 0), row("8", 1004, "第7季", 10, ",\"disable_play\":true"))), "100")
        assertEquals(listOf("1", "2", "3", "4", "5"), works.map { it.series.id })
        assertEquals("https://p.example.invalid/1.jpg", works[0].series.cover)
        assertEquals(listOf(1, 2, 4, 5, 0), works.map { it.seasonNumber })
        assertEquals(listOf(false, false, true, true, false), works.map { it.upcoming })
        assertEquals(80, works[0].episodeCount)
    }

    @Test fun parseRejectsAFailedReply() {
        assertThrows(AccountProtocolException::class.java) { RelatedWorks.parse(JSONObject("""{"code":1}"""), "1") }
        assertThrows(AccountProtocolException::class.java) { RelatedWorks.parse(JSONObject("""{"code":0}"""), "1") }
    }

    @Test fun nextSeasonIsTheOneAfterTheGap() {
        assertEquals(3, RelatedWorks.nextSeason(listOf(work(1), work(3), work(4)))!!.seasonNumber)
        assertEquals(2, RelatedWorks.nextSeason(listOf(work(2)))!!.seasonNumber)
        assertTrue(RelatedWorks.nextSeason(listOf(work(1), work(2), work(3, upcoming = true), work(5)))!!.seasonNumber == 5)
    }

    @Test fun nextSeasonIsNullWhenCurrentIsNewestOrAmbiguous() {
        assertNull("没有缺口说明当前已是最新一季", RelatedWorks.nextSeason(listOf(work(1), work(2))))
        assertNull("多个缺口无法判断", RelatedWorks.nextSeason(listOf(work(1), work(4))))
        assertNull(RelatedWorks.nextSeason(emptyList()))
        assertNull("同IP 不算季", RelatedWorks.nextSeason(listOf(RelatedWork(Series("1", "a"), "同IP", false))))
    }

    @Test fun seasonChoicesInferTheFirstMiddleAndLatestSeason() {
        val first = work(1)
        val second = work(2)
        val third = work(3, upcoming = true).copy(releaseText = "预计12月30日上线")
        assertEquals(listOf(SeasonChoice(1, null), SeasonChoice(2, second)),
            RelatedWorks.seasonChoices("99", "作品", listOf(second)))
        assertEquals(listOf(SeasonChoice(1, first), SeasonChoice(2, null)),
            RelatedWorks.seasonChoices("99", "作品", listOf(first)))
        assertEquals(listOf(SeasonChoice(1, first), SeasonChoice(2, null), SeasonChoice(3, third)),
            RelatedWorks.seasonChoices("99", "作品", listOf(third, first)))
        assertEquals(SeasonChoice(3, null), RelatedWorks.seasonChoices("99", "作品", listOf(second, first)).last())
    }

    @Test fun explicitCurrentTitleKeepsOnlyKnownSeasonsInAnIncompletePlan() {
        val first = work(1)
        val fifth = work(5)
        val mixed = listOf(fifth, first)
        assertTrue(RelatedWorks.seasonChoices("99", "作品", mixed).isEmpty())
        assertEquals(listOf(SeasonChoice(1, first), SeasonChoice(3, null), SeasonChoice(5, fifth)),
            RelatedWorks.seasonChoices("99", "作品第三部", mixed))
        assertEquals(listOf(SeasonChoice(1, first), SeasonChoice(4, null)),
            RelatedWorks.seasonChoices("99", "作品第4季", listOf(first)))
    }

    @Test fun seasonChoicesSkipTheCurrentIdDuplicatesAndUnrelatedCards() {
        val second = work(2)
        val works = listOf(work(1, id = "99"), second, second.copy(releaseText = "重复"),
            work(4).copy(season = "同 IP"), work(0), work(-1), work(1000), work(Int.MAX_VALUE))
        assertEquals(listOf(SeasonChoice(1, null), SeasonChoice(2, second)),
            RelatedWorks.seasonChoices("99", "作品", works))
        assertTrue(RelatedWorks.seasonChoices("99", "作品第一季", emptyList()).isEmpty())
        assertTrue(RelatedWorks.seasonChoices("99", "作品", listOf(work(1, id = "99"), work(0))).isEmpty())
    }

    @Test fun contradictorySeasonNumbersCannotIdentifyACurrentSeason() {
        val second = work(2)
        for (title in listOf("作品第二季", "第一季与第三季", "作品第0季", "作品第2147483647季")) {
            assertTrue(title, RelatedWorks.seasonChoices("99", title, listOf(second)).isEmpty())
        }
        val conflicting = listOf(
            listOf(second, work(2, id = "82")),
            listOf(second, work(3, id = second.series.id)),
            listOf(second.copy(season = "第3季")),
            listOf(second.copy(series = second.series.copy(title = "作品第一季"))),
        )
        for (works in conflicting) assertTrue(RelatedWorks.seasonChoices("99", "作品", works).isEmpty())
    }

    @Test fun extremeSeasonIndexesNeitherWrapNorExpandTheGapSearch() {
        val works = RelatedWorks.parse(JSONObject(plan(
            row("1", 1004, "热播", extra = ",\"season_index\":4294967298"),
            row("2", 1004, "热播", extra = ",\"season_index\":2147483647"),
            row("3", 1004, "热播", extra = ",\"season_index\":\"2\""),
        )), "99")
        assertEquals(listOf(0, 0, 2), works.map { it.seasonNumber })
        assertEquals(listOf(1, 2), RelatedWorks.seasonChoices("99", "作品", works).map { it.number })
        assertNull(RelatedWorks.nextSeason(listOf(work(2), work(Int.MAX_VALUE))))
    }

    @Test fun parseSupportsChineseNumeralsPartsAndSeasonIndexFallback() {
        val works = RelatedWorks.parse(JSONObject(plan(
            row("1", 1004, "第一季"),
            row("2", 1004, "第二部"),
            row("3", 1004, "热播", extra = ",\"season_index\":3"),
            """{"series_id":"4","title":"某剧第4部","content_type":1004,"episode_cnt":60,"cover":"https:\/\/p.example.invalid\/4.jpg","video_desc":"简介","tag_info":{"text":""}}""",
            """{"series_id":"5","title":"某剧第二季","content_type":1004,"episode_cnt":60,"cover":"https:\/\/p.example.invalid\/5.jpg","video_desc":"简介","tag_info":{"text":"同IP"}}""",
            row("6", 1004, "第十二季"),
        )), "99")
        assertEquals(listOf(1, 2, 3, 4, 0, 12), works.map { it.seasonNumber })
    }

    @Test fun likesAndWatchRecordsParse() {
        val likes = CloudAccountClient.parseLikes(JSONObject("""{"data":{"mixed_data_list":[
            {"data_type":1,"video_data":{"series_id":"701","title":"甲","cover":"https:\\/\\/p\\/1.jpg","episode_cnt":80,"user_digg_timestamp_ms":2000}},
            {"video_data":{"series_id":"702","title":"乙","create_time":3}},{"video_data":{"series_id":"bad","title":"无效"}},{"other":1}]}}"""))
        assertEquals(listOf("702", "701"), likes.map { it.series.id })
        assertEquals("全 80 集", likes[1].series.badge)
        val records = CloudAccountClient.parseReadHistory(JSONObject("""{"data":{"data_list":[
            {"book_id":"701","vid":"801","vid_index":3,"series_title":"甲","current_play_position":5000,"duration":60000,"read_timestamp_ms":1700000000000,"episode_cnt":80},
            {"book_id":"701","vid":"800","vid_index":2,"series_title":"甲","read_timestamp_ms":1600000000000},
            {"series_id":"702","item_id":"802","vid_index":1,"last_watch_time":1700000001},
            {"book_id":"703","vid":"803","is_delete":true},{"book_id":"bad","vid":"804"}]}}"""))
        assertEquals(listOf("702", "701"), records.map { it.series.id })
        assertEquals("801", records[1].episodeId)
        assertEquals(2, records[1].episodeIndex)
        assertEquals(1700000001000, records[0].updatedAt)
        assertEquals("剧集 702", records[0].series.title)
        assertThrows(AccountProtocolException::class.java) { CloudAccountClient.parseReadHistory(JSONObject("{}")) }
    }

    @Test fun requestIsSignedAnonymousAndKeepsTheVersionPlaceholder() {
        server.enqueue(MockResponse().setBody(plan(row("1", 1004, "第1季"))))
        val works = RelatedWorksClient(http, listOf(server.url("/"))).related("123")
        assertEquals(1, works.size)
        val request = server.takeRequest()
        assertTrue(request.path!!.startsWith("/reading/bookapi/plan/v:version/?"))
        assertEquals("123", request.requestUrl!!.queryParameter("book_id"))
        assertEquals("10", request.requestUrl!!.queryParameter("scene"))
        assertNull(request.getHeader("Cookie"))
        assertNotNull(request.getHeader("x-gorgon"))
    }

    @Test fun failedHostMovesToTheNext() {
        val backup = MockWebServer(); backup.start()
        try {
            server.enqueue(MockResponse().setBody(""))
            backup.enqueue(MockResponse().setBody(plan(row("1", 1004, "第1季"))))
            assertEquals(1, RelatedWorksClient(http, listOf(server.url("/"), backup.url("/"))).related("123").size)
        } finally { backup.shutdown() }
    }

    @Test fun invalidIdIsRejectedBeforeAnyRequest() {
        assertThrows(IllegalArgumentException::class.java) { RelatedWorksClient(http, listOf(server.url("/"))).related("../x") }
        assertEquals(0, server.requestCount)
    }
}
