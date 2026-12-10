package com.hongguo.android

import com.hongguo.account.protocol.GuessCheckpoint
import com.hongguo.account.protocol.GuessFlow
import com.hongguo.api.util.Json
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RecommendationHistoryTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun reloadedHistoryIsBoundedAndOwnersStaySeparate() {
        val directory = temporary.newFolder()
        val history = RecommendationHistory(directory)
        history.remember("account:a", (1..550).map(Int::toString))
        history.remember("anonymous", listOf("900"))
        val restored = RecommendationHistory(directory)
        assertEquals((11..550).map(Int::toString), restored.recent("account:a"))
        assertEquals(listOf("900"), restored.recent("anonymous"))
        assertTrue(restored.recent("account:b").isEmpty())
        assertNull(restored.recentCheckpoint("account:a"))
        val stored = File(directory, "recommendations-v1.json").readText()
        assertFalse(stored.contains("account:a"))
        assertFalse(stored.contains("anonymous"))
    }

    @Test fun reloadedCheckpointKeepsRawRecordOrderAndStaysWithItsOwner() {
        val directory = temporary.newFolder()
        val history = RecommendationHistory(directory) { 1_000_000L }
        val checkpoint = checkpoint()
        history.remember("account:a", listOf("1"), checkpoint)
        history.remember("anonymous", listOf("2"), checkpoint.copy(session = "guest-session", deviceKey = ""))

        val restored = RecommendationHistory(directory) { 1_000_001L }
        assertEquals(checkpoint, restored.recentCheckpoint("account:a"))
        assertEquals("guest-session", restored.recentCheckpoint("anonymous")?.session)
        assertNull(restored.recentCheckpoint("account:b"))

        restored.remember("account:a", listOf("3"))
        val updated = RecommendationHistory(directory) { 1_000_002L }
        assertEquals(listOf("1", "3"), updated.recent("account:a"))
        assertNull(updated.recentCheckpoint("account:a"))
        assertEquals("guest-session", updated.recentCheckpoint("anonymous")?.session)
    }

    @Test fun expiredCheckpointDoesNotExpireTheRecommendationHistory() {
        val directory = temporary.newFolder()
        RecommendationHistory(directory) { 1_000_000L }.remember("anonymous", listOf("1"), checkpoint())

        var time = 1_599_999L
        val restored = RecommendationHistory(directory) { time }
        assertNotNull(restored.recentCheckpoint("anonymous"))
        time++
        assertNull(restored.recentCheckpoint("anonymous"))
        assertEquals(listOf("1"), restored.recent("anonymous"))
    }

    @Test fun clearDropsSeenIdsAndCheckpointForOneOwnerOnly() {
        val directory = temporary.newFolder()
        val history = RecommendationHistory(directory) { 2_000_000L }
        val checkpoint = checkpoint()
        history.remember("account:a", listOf("1", "2"), checkpoint)
        history.remember("anonymous", listOf("3"), checkpoint)

        history.clear("account:a")
        assertTrue(history.recent("account:a").isEmpty())
        assertNull(history.recentCheckpoint("account:a"))
        // 其他 owner 的已看记录与 checkpoint 不受影响。
        assertEquals(listOf("3"), history.recent("anonymous"))
        assertEquals(checkpoint, history.recentCheckpoint("anonymous"))

        // clear 只改内存，下一次 remember 落盘覆盖；重载后 a 是全新一轮，b 原样保留。
        history.remember("account:a", listOf("9"))
        val restored = RecommendationHistory(directory) { 2_000_001L }
        assertEquals(listOf("9"), restored.recent("account:a"))
        assertNull(restored.recentCheckpoint("account:a"))
        assertEquals(listOf("3"), restored.recent("anonymous"))
        assertEquals(checkpoint, restored.recentCheckpoint("anonymous"))
    }

    @Test fun malformedOptionalCheckpointDoesNotDiscardLegacyHistory() {
        val directory = temporary.newFolder()
        val file = File(directory, "recommendations-v1.json")
        RecommendationHistory(directory) { 1_000_000L }.remember("anonymous", listOf("123"), checkpoint())
        val root = Json.parseObject(file.readText())
        val ownerRecord = Json.optObj(root.values.single())
        Json.optObj(ownerRecord["checkpoint"])["rec_filter_info_list"] = listOf("[]")
        file.writeText(Json.stringify(root))

        val restored = RecommendationHistory(directory) { 1_000_001L }
        assertNull(restored.recentCheckpoint("anonymous"))
        assertEquals(listOf("123"), restored.recent("anonymous"))
        restored.remember("anonymous", listOf("456"))
        assertEquals(listOf("123", "456"), RecommendationHistory(directory).recent("anonymous"))
    }

    @Test fun unreadableHistoryIsNotOverwritten() {
        val directory = temporary.newFolder()
        val file = File(directory, "recommendations-v1.json")
        file.writeText("{damaged")
        val history = RecommendationHistory(directory)
        assertTrue(history.recent("anonymous").isEmpty())
        history.remember("anonymous", listOf("1"))
        assertEquals("{damaged", file.readText())
    }

    @Test fun zeroOffsetCheckpointAndHomeCardsCacheRoundtripAndExpire() {
        val directory = temporary.newFolder()
        var time = 1_000_000L
        val history = RecommendationHistory(directory) { time }
        val zeroCp = checkpoint().copy(offset = 0)
        history.remember("account:a", listOf("1"), zeroCp)
        val cards = listOf(
            DramaCard("7300000000000000001", "剧一", "https://example.invalid/1.jpg", 60, "简介一", "7700000000000000001"),
            DramaCard("7300000000000000002", "剧二", "https://example.invalid/2.jpg", 80, "简介二", "7700000000000000002"),
        )
        history.rememberHomeCards("account:a", cards)
        history.rememberHomeCards("anonymous", listOf(DramaCard("7300000000000000003", "游客剧", "", 10, "")))

        val reloaded = RecommendationHistory(directory) { time + 1_000L }
        assertEquals(zeroCp, reloaded.recentCheckpoint("account:a"))
        assertEquals(cards, reloaded.recentHomeCards("account:a"))
        assertEquals("7700000000000000001", reloaded.recentHomeCards("account:a").first().firstEpisodeVid)
        assertEquals(listOf("7300000000000000003"), reloaded.recentHomeCards("anonymous").map { it.id })
        assertTrue(reloaded.recentHomeCards("account:b").isEmpty())

        time += 24 * 60 * 60 * 1000L + 1L
        assertTrue(RecommendationHistory(directory) { time }.recentHomeCards("account:a").isEmpty())
    }

    private fun checkpoint() = GuessCheckpoint("restorable-session", 42, GuessFlow("1234", "4567", "v1"),
        unsigned = false, deviceKey = "a".repeat(64), pendingRecFilterInfo = listOf(
            """{ "id" : 7600000000000000051, "label": "短剧" }""",
            """{"id":7600000000000000049,"nested":{"order":[3,2,1]}}""",
        ))
}
