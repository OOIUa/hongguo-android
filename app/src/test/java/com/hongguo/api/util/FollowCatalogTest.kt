package com.hongguo.api.util

import com.hongguo.android.DramaCard
import com.hongguo.android.DramaRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File

class FollowCatalogTest {
    private val repository = DramaRepository()

    @Before fun configure() {
        Config.initialize("""{"upstream":{"api_host":"example.invalid"}}""",
            File(System.getProperty("java.io.tmpdir"), "follow-catalog").absolutePath, "1234567890123456")
    }

    @After fun restore() { Http.transportForTest = null }

    private fun card(id: String) = DramaCard(id, "剧集 $id", "", 0, "")

    private fun series(status: Any?, count: Int = 1) = mapOf("video_data" to mapOf(
        "status" to 1,
        "series_status" to status,
        "update_info" to mapOf("show_update_frequency" to "每日18:00更新30集"),
        "video_list" to (1..count).map { mapOf("vid" to it, "vid_index" to it) },
    ))

    private fun response(rows: Map<String, Any>, code: Int = 0) =
        Http.Resp(200, Json.stringify(mapOf("code" to code, "data" to rows)).toByteArray(), emptyMap())

    @Test fun onlyExplicitSeriesStatusIdentifiesRunningAndFinishedShows() = runBlocking {
        Http.transportForTest = Http.TransportFixture {
            response(mapOf("82101" to series(0), "82102" to series("1"),
                "82103" to series(null), "82104" to series(2)))
        }
        val details = repository.refreshedDetails((82101..82104).map { card(it.toString()) })
        assertEquals(true, details.getValue("82101").serializing)
        assertEquals("每日18:00更新30集", details.getValue("82101").updateFrequency)
        assertEquals(false, details.getValue("82102").serializing)
        assertEquals("", details.getValue("82102").updateFrequency)
        assertNull(details.getValue("82103").serializing)
        assertNull(details.getValue("82104").serializing)
    }

    @Test fun refreshReplacesGoodCataloguesOnlyAndNormalPlaybackUsesFreshEpisodes() = runBlocking {
        val cards = (82111..82114).map { card(it.toString()) }
        Http.transportForTest = Http.TransportFixture { response(cards.associate { it.id to series(0, 2) }) }
        cards.forEach { assertEquals(2, repository.details(it).episodes.size) }
        Http.transportForTest = Http.TransportFixture {
            response(mapOf("82111" to series(1, 3), "82112" to series(0, 0), "82113" to series(0, 1)))
        }
        val updated = repository.refreshedDetails(cards)
        assertEquals(setOf("82111"), updated.keys)
        Http.transportForTest = Http.TransportFixture { error("Should use cached details") }
        assertEquals(false, repository.details(cards.first()).serializing)
        assertEquals(listOf(3, 2, 2, 2), cards.map { repository.details(it).episodes.size })
    }

    @Test fun refreshDeduplicatesLimitsBatchSizeAndStopsAfterRateLimit() = runBlocking {
        val ids = (82120..82160).map { it.toString() }
        val requests = mutableListOf<List<String>>()
        Http.transportForTest = Http.TransportFixture { req ->
            val batch = Json.parseObject(req.body.decodeToString()).getValue("series_id").toString().split(',')
            requests.add(batch)
            if (requests.size == 1) response(batch.associateWith { series(0) })
            else response(emptyMap(), 429)
        }
        val updated = repository.refreshedDetails((ids + ids.first() + "" + "invalid").map(::card))
        assertEquals(listOf(ids.take(20), ids.drop(20).take(20)), requests)
        assertEquals(ids.take(20), updated.keys.toList())
        assertTrue(repository.refreshedDetails(emptyList()).isEmpty())
    }
}
