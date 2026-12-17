// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import com.hongguo.api.core.Safeguards
import com.hongguo.api.service.Client
import com.hongguo.api.util.Config
import com.hongguo.api.util.Json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.UnknownHostException

class ReservationLookupTest {
    companion object {
        @JvmStatic @BeforeClass fun initialize() {
            Config.initialize("""{"upstream":{"api_host":"example.invalid"}}""",
                File(System.getProperty("java.io.tmpdir"), "hongguo-reservation-test").absolutePath, "1234567890123456")
        }
    }

    private val id = "7512345678901234567"
    private val series = "7512345678901234589"
    private val item = LocalReservation(
        id = id,
        card = DramaCard(id, "同名短剧", "旧封面", 40, "原简介"),
        releaseText = "预计11月21日上线",
        publishAt = 1_795_190_400_000L,
        checkedAt = 123L,
    )
    private fun search(vararg rows: String) = Client.parseUpcomingRelease(Json.parseObject("""
        {"search_tabs":[{"data":[{"subscribe_items":[${rows.joinToString()}]}]}]}
    """.trimIndent()), id)

    private fun detail(key: String) = DramaDetail(
        key, "同名短剧", "新封面", "", listOf(Episode("202", 2, ""), Episode("101", 1, "")),
    )

    @Test fun pendingMappingSurvivesTheDisappearanceOfTheReservationCard() = runTest {
        val expected = search(
            """{"item_id_str":"999","name":"同名短剧","series_id":999,"sub_info":"已上线"}""",
            """{"item_id_str":"$id","item_id":7512345678901235000,"subscribe_data":{"series_id":"$series"},
                "sub_info":" 预计12月30日上线 ","schedule_publish_time":1798560000}""",
        )
        var searches = 0
        var lookups = 0
        val lookup = ReservationLookup(
            release = { queryId, title ->
                assertEquals(id, queryId)
                assertEquals(item.card.title, title)
                if (searches++ == 0) expected else null
            },
            details = { cards ->
                assertEquals(series, cards.single().id)
                if (lookups++ == 0) emptyMap() else mapOf(series to detail(series))
            },
        )
        val pending = lookup.check(item)
        assertEquals(item.copy(card = item.card.copy(id = series), releaseText = "预计12月30日上线",
            publishAt = 1_798_560_000_000L), pending)
        val online = lookup.check(pending)
        assertTrue(online.online)
        assertEquals(id, online.id)
        assertEquals(DramaCard(series, "同名短剧", "新封面", 2, "原简介", firstEpisodeVid = "101"), online.card)
        assertEquals(item.checkedAt, online.checkedAt)
        assertEquals(online, lookup.check(online))
        assertEquals(2, searches)
        assertEquals(2, lookups)
    }

    @Test fun sameNameAndElapsedDateAreNeverEnough() = runTest {
        val other = search("""{"item_id_str":"999","item_id":$id,"series_id":"$series",
            "name":"同名短剧","schedule_publish_time":1,"sub_info":"已上线"}""")
        assertNull(other)
        val expired = item.copy(publishAt = 1L)
        for (details in listOf(emptyMap(), mapOf(series to detail(series)), mapOf(id to detail(series)))) {
            val lookup = ReservationLookup({ _, _ -> other }) { cards ->
                assertEquals(id, cards.single().id)
                details
            }
            assertEquals(expired, lookup.check(expired))
        }
    }

    @Test fun announcementAndEpisodeCountCannotReplaceRealEpisodes() = runTest {
        val info = search("""{"item_id":"$id","series_id":$series}""")
        val linked = item.copy(card = item.card.copy(id = series))
        for (episodes in listOf(emptyList(), listOf(
            Episode("0", 1, ""), Episode("invalid", 2, ""), Episode("123", 0, ""),
            Episode("111", 1, " 预告 "), Episode("222", 2, "预告片"),
        ))) {
            val lookup = ReservationLookup({ _, _ -> info }) {
                mapOf(series to detail(series).copy(episodes = episodes), id to detail(id))
            }
            assertEquals(linked, lookup.check(item))
        }
    }

    @Test fun directSeriesIdCanConfirmEvenWhenThereIsNoSearchResult() = runTest {
        val lookup = ReservationLookup({ _, _ -> null }) {
            mapOf(id to detail(id).copy(title = id, cover = "", episodes = listOf(Episode("456", 1, ""))))
        }
        assertEquals(item.copy(online = true, card = item.card.copy(episodeCount = 1, firstEpisodeVid = "456")),
            lookup.check(item))
    }

    @Test fun aSearchFailureStillAllowsOneFreshCheckOfTheSavedSeries() = runTest {
        val linked = item.copy(card = item.card.copy(id = series))
        for (error in listOf(IOException("search timed out"), Safeguards.UpstreamResponseError("bad search page"))) {
            var calls = 0
            val lookup = ReservationLookup({ _, _ -> throw error }) { cards ->
                calls++
                assertEquals(linked.card, cards.single())
                mapOf(series to detail(series))
            }
            val result = lookup.check(linked)
            assertTrue(result.online)
            assertEquals(series, result.card.id)
            assertEquals(item.id, result.id)
            assertEquals(item.releaseText, result.releaseText)
            assertEquals(item.publishAt, result.publishAt)
            assertEquals(1, calls)
        }
    }

    @Test fun successfulEmptyCataloguePreservesTheScheduleAndMapping() = runTest {
        val linked = item.copy(card = item.card.copy(id = series))
        val lookup = ReservationLookup({ _, _ -> throw IOException("unavailable search") }) { emptyMap() }
        assertEquals(linked, lookup.check(linked))
    }

    @Test fun aNewMappingSurvivesAConnectionLossWhileLoadingEpisodes() = runTest {
        val lookup = ReservationLookup({ _, _ -> mapOf("series_id" to series) }) { throw IOException() }
        assertEquals(item.copy(card = item.card.copy(id = series), checkFailed = true), lookup.check(item))
    }

    @Test fun catalogueConnectionFailuresPropagateToTheRetryController() = runTest {
        for (error in listOf(IOException("connection lost"), Safeguards.UpstreamResponseError("empty response"))) {
            val lookup = ReservationLookup({ _, _ -> null }) { throw error }
            assertSame(error, runCatching { lookup.check(item) }.exceptionOrNull())
        }
    }

    @Test fun unavailableHostRateLimitsAndCancellationStopBeforeTheSecondRequest() = runTest {
        for (failure in listOf(UnknownHostException(), Safeguards.RiskControlError("limited"), CancellationException())) {
            val lookup = ReservationLookup({ _, _ -> throw failure }) { error("Unexpected second request") }
            assertSame(failure, runCatching { lookup.check(item) }.exceptionOrNull())
        }
    }

    @Test fun conflictingMappingsCannotPromoteEitherSeriesOrDropAnUpdatedDate() = runTest {
        val info = search(
            """{"item_id_str":"$id","series_id":"$series","schedule_publish_time":1798560000000}""",
            """{"item_id":"$id","video_data":{"series_id":"777"}}""",
        )
        val lookup = ReservationLookup({ _, _ -> info }) { error("Conflicting links must not be followed") }
        assertEquals(item.copy(publishAt = 1_798_560_000_000L, releaseText = ""), lookup.check(item))
    }

    @Test fun invalidReservationIdsDoNotQueryTheCatalogue() = runTest {
        val lookup = ReservationLookup({ _, _ -> error("Unexpected search") }) { error("Unexpected catalogue lookup") }
        for (key in listOf("", "0", "-1", "1.0", "reservation:$id", "8".repeat(31))) {
            val invalid = item.copy(id = key)
            assertEquals(invalid, lookup.check(invalid))
        }
    }
}
