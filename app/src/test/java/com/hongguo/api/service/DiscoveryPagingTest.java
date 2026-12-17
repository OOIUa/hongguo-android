package com.hongguo.api.service;

import com.hongguo.api.util.Config;
import com.hongguo.api.util.Json;
import com.hongguo.api.core.Safeguards;
import org.junit.BeforeClass;
import org.junit.Test;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static org.junit.Assert.*;

public class DiscoveryPagingTest {
    @BeforeClass public static void initialize() {
        Config.initialize("{\"upstream\":{\"api_host\":\"example.invalid\"}}",
                new File(System.getProperty("java.io.tmpdir"), "hongguo-discovery-test").getAbsolutePath(), "1234567890123456");
    }

    private static Map<String, Object> data(boolean more, int next, String... ids) {
        List<Object> items = new ArrayList<>();
        for (String id : ids) {
            Map<String, Object> item = Json.obj();
            item.put("series_id", id);
            item.put("title", "示例内容");
            item.put("episode_cnt", 20);
            items.add(item);
        }
        Map<String, Object> data = Json.obj();
        data.put("video_data", items);
        data.put("has_more", more);
        data.put("next_offset", next);
        return data;
    }

    private static List<String> ids(Client.Page page) {
        List<String> result = new ArrayList<>();
        for (Object value : page.items) result.add(Json.optStr(Json.optObj(value).get("series_id"), ""));
        return result;
    }

    @Test public void oversizedProviderPageResumesAtFirstUnconsumedRecord() {
        Client.DiscoveryAccumulator first = new Client.DiscoveryAccumulator(0, 2, null, false);
        assertFalse(first.consume(data(false, 5, "1", "2", "3", "4", "5")));
        assertEquals(Arrays.asList("1", "2"), ids(first.result()));
        assertEquals(2, first.result().nextSkip);
        assertTrue(first.result().hasMore);
        Client.DiscoveryAccumulator second = new Client.DiscoveryAccumulator(2, 2, Arrays.asList("1", "2"), false);
        second.consume(data(false, 5, "3", "4", "5"));
        assertEquals(Arrays.asList("3", "4"), ids(second.result()));
        assertEquals(4, second.result().nextSkip);
        assertTrue(second.result().hasMore);
        Client.DiscoveryAccumulator last = new Client.DiscoveryAccumulator(4, 2, Arrays.asList("1", "2", "3", "4"), false);
        last.consume(data(false, 5, "5"));
        assertEquals(Collections.singletonList("5"), ids(last.result()));
        assertEquals(5, last.result().nextSkip);
        assertFalse(last.result().hasMore);
    }

    @Test public void cursorCountsRawRecordsAndKeepsProviderContinuationOnShortPages() {
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 18, Arrays.asList("1", "2"), false);
        assertTrue(page.consume(data(true, 36, "1", "2", "3")));
        assertEquals(Collections.singletonList("3"), ids(page.result()));
        assertEquals(36, page.result().nextSkip);
        assertTrue(page.result().hasMore);
    }

    @Test public void invalidRecordsAndDuplicateOnlyPagesCannotLoopForever() {
        Client.DiscoveryAccumulator invalid = new Client.DiscoveryAccumulator(0, 18, null, false);
        invalid.consume(data(false, 4, "", "null", "not-an-id", "18446744073709551615"));
        assertEquals(Collections.singletonList("18446744073709551615"), ids(invalid.result()));
        assertEquals(4, invalid.result().nextSkip);
        Client.DiscoveryAccumulator duplicate = new Client.DiscoveryAccumulator(0, 18, Arrays.asList("1", "2"), false);
        duplicate.consume(data(true, 2, "1", "2"));
        assertTrue(duplicate.result().items.isEmpty());
        assertFalse(duplicate.result().hasMore);
        assertEquals(2, duplicate.result().nextSkip);
    }

    @Test public void emptyTailPreservesCardsAndStopsContinuation() {
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(0, 18, null, false);
        assertTrue(page.consume(data(true, 2, "1", "2")));
        assertFalse(page.consume(data(true, 2)));
        assertEquals(2, page.result().items.size());
        assertEquals(2, page.result().nextSkip);
        assertFalse(page.result().hasMore);
    }

    @Test public void calendarContinuesPastDuplicateAndEmptyPagesWithForwardCursors() {
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 1, List.of("1"), false, true);
        assertTrue(page.consume(data(true, 36, "1")));
        assertTrue(page.consume(data(true, 54)));
        assertFalse(page.consume(data(true, 72, "2")));
        assertEquals(List.of("2"), ids(page.result()));
        assertEquals(72, page.result().nextSkip);
        assertTrue(page.result().hasMore);
        assertFalse(page.result().retryNeeded);
    }

    @Test public void calendarTreatsUnconfirmedEmptyOrDuplicateTailAsRetryable() {
        for (Map<String, Object> response : List.of(data(true, 18), data(true, 18, "1"))) {
            Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 18, List.of("1"), false, true);
            assertFalse(page.consume(response));
            assertEquals(18, page.result().nextSkip);
            assertFalse(page.result().hasMore);
            assertTrue(page.result().retryNeeded);
        }
    }

    @Test public void calendarStopsAtAnExplicitEndAndKeepsCardsFromThePreviousBatch() {
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 18, List.of("1"), false, true);
        assertTrue(page.consume(data(true, 36, "2")));
        assertFalse(page.consume(data(false, 36)));
        assertEquals(List.of("2"), ids(page.result()));
        assertEquals(36, page.result().nextSkip);
        assertFalse(page.result().hasMore);
        assertFalse(page.result().retryNeeded);
    }

    @Test public void calendarOffersExplicitRetryAtTheAdvancedCursorAfterFourDuplicateBatches() {
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 18, List.of("1"), false, true);
        for (int cursor = 36; cursor <= 90; cursor += 18) {
            assertTrue(page.consume(data(true, cursor, "1")));
        }
        assertTrue(page.result().items.isEmpty());
        assertEquals(90, page.result().nextSkip);
        assertFalse(page.result().hasMore);
        assertTrue(page.result().retryNeeded);
    }

    @Test public void seenFilterKeepsBoundedNewestUniqueIds() {
        List<String> ids = new ArrayList<>();
        for (int i = 1; i <= 200; i++) ids.add(String.valueOf(i));
        ids.add("1");
        ids.add("invalid");
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(0, 18, ids, false);
        assertEquals(180, page.shown.size());
        assertEquals("22", page.shown.get(0));
        assertEquals("1", page.shown.get(179));
    }

    private static List<String> channelHistory() {
        List<String> history = new ArrayList<>();
        for (int i = 1; i <= 540; i++) history.add(String.valueOf(i));
        history.addAll(Arrays.asList("1", "invalid", null));
        return history;
    }

    @Test public void liveActionHintsPrioritizeCurrentRoundAndKeepHistoricalRowsForFallback() {
        List<String> history = channelHistory();
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(18, 18, List.of("400", "900"), false);
        List<String> filters = page.filters(history);
        assertEquals(180, filters.size());
        assertEquals("363", filters.get(0));
        assertEquals(List.of("540", "1", "400", "900"), filters.subList(176, 180));
        assertEquals(1, Collections.frequency(filters, "400"));

        // Upstream ignored the hints. Reject current-round duplicates but return older titles to the pager.
        assertTrue(page.consume(data(true, 23, "400", "1", "900", "1", "541")));
        assertEquals(List.of("1", "541"), ids(page.result()));
        assertEquals(List.of("400", "900", "1", "541"), page.filters(history).subList(176, 180));
        assertEquals(List.of("400", "900", "1", "541"), page.filters(null));
    }

    @Test public void comicHistoryHintsStayWithOneRoundAndNeverSuppressFallbackRows() throws Exception {
        Client.RankRound round = new Client.RankRound(channelHistory());
        Client.RankPage first = round.page(0, 2, filters -> {
            assertEquals(200, filters.size());
            assertEquals("342", filters.get(0));
            assertEquals(List.of("540", "1"), filters.subList(198, 200));
            return Json.parseObject("{\"has_more\":true,\"cell_data\":[{\"video_data\":{\"series_id\":\"400\"}},"
                    + "{\"video_data\":{\"series_id\":\"900\"}}]}");
        });
        assertEquals(2, first.items.size());
        assertEquals("400", Json.optObj(first.items.get(0)).get("series_id"));
        Client.RankPage second = round.page(first.nextOffset, 2, filters -> {
            assertEquals(200, filters.size());
            assertEquals(List.of("540", "1", "400", "900"), filters.subList(196, 200));
            assertEquals(1, Collections.frequency(filters, "400"));
            return Json.parseObject("{\"has_more\":false,\"cell_data\":[{\"video_data\":{\"series_id\":\"400\"}},"
                    + "{\"video_data\":{\"series_id\":\"1\"}}]}");
        });
        assertEquals(1, second.items.size());
        assertEquals("1", Json.optObj(second.items.get(0)).get("series_id"));
        new Client.RankRound(List.of()).page(0, 2, filters -> {
            assertTrue(filters.isEmpty());
            return Json.obj();
        });
    }

    @Test public void firstPageCacheKeepsItsRealContinuationAndTerminalFlag() throws Exception {
        List<Object> rows = Json.optArr(data(false, 77, "1", "2").get("video_data"));
        String key = Safeguards.cacheKey("latest-v2", "short_play", "false", "18");
        Safeguards.cacheSet(key, new Object[]{rows, false, 77}, 600);
        Client.Page cached = Client.latestPage("short_play", false, 18, false, null, 0);
        assertEquals(77, cached.nextSkip);
        assertFalse(cached.hasMore);
        assertEquals(2, cached.items.size());
    }

    @Test public void fallbackCursorNeverMovesBackwardOrOverflows() {
        assertEquals(23, Client.discoveryNextCursor(20, 3, 0));
        assertEquals(20, Client.discoveryNextCursor(20, 0, 100));
        assertEquals(100, Client.discoveryNextCursor(20, 3, "100"));
        assertEquals(Integer.MAX_VALUE, Client.discoveryNextCursor(Integer.MAX_VALUE - 1, 18, null));
    }

    @Test public void comicRankingNormalizesListPayloadsWithoutLosingRawCellPositions() {
        Map<String, Object> cells = Json.parseObject("{\"has_more\":false,\"next_offset\":3,\"cell_data\":[null,"
                + "{\"video_data\":[{\"series_id\":18446744073709551615,\"title\":\"漫剧\"}]},"
                + "{\"video_data\":{\"series_id\":\"2\"}}]}");
        Client.DiscoveryAccumulator page = new Client.DiscoveryAccumulator(0, 1, null, false);
        page.consume(Client.rankData(cells));
        assertEquals(Collections.singletonList("18446744073709551615"), ids(page.result()));
        assertEquals(2, page.result().nextSkip);
        assertTrue(page.result().hasMore);
    }

    @Test public void listingRequestsAreSignedByDefaultAndDisableRequiresExplicitDebugValue() {
        assertTrue(Client.signedListsEnabled(null));
        assertTrue(Client.signedListsEnabled(""));
        assertTrue(Client.signedListsEnabled("true"));
        assertTrue(Client.signedListsEnabled("invalid-value"));
        assertFalse(Client.signedListsEnabled("false"));
        assertFalse(Client.signedListsEnabled(" OFF "));
    }

    @Test public void comicRoundUsesFiltersAndDoesNotSkipOrRepeatRowsBetweenPages() throws Exception {
        Client.RankRound round = new Client.RankRound();
        Client.RankFetch provider = filters -> {
            List<Object> cells = new ArrayList<>();
            int remaining = 0;
            for (int id = 1; id <= 40; id++) {
                if (filters.contains(String.valueOf(id))) continue;
                remaining++;
                if (cells.size() >= 10) continue;
                Map<String, Object> cell = Json.obj();
                cell.put("video_data", Json.optArr(data(true, 0, String.valueOf(id)).get("video_data")));
                cells.add(cell);
            }
            if (!cells.isEmpty()) cells.add(cells.get(0)); // The provider also repeats a row inside a batch.
            Map<String, Object> result = Json.obj();
            result.put("cell_data", cells); result.put("has_more", remaining > 10);
            result.put("next_offset", 0); // Upstream offsets are unusable.
            return result;
        };
        Client.RankPage first = round.page(0, 18, provider);
        Client.RankPage next = round.page(first.nextOffset, 18, provider);
        Client.RankPage last = round.page(next.nextOffset, 18, provider);
        List<Object> all = new ArrayList<>(first.items); all.addAll(next.items); all.addAll(last.items);
        assertEquals(18, first.items.size()); assertEquals(18, next.items.size()); assertEquals(4, last.items.size());
        assertFalse(last.hasMore);
        for (int i = 0; i < 40; i++) {
            assertEquals(String.valueOf(i + 1), Json.optObj(all.get(i)).get("series_id"));
            assertEquals(i + 1, Json.optObj(all.get(i)).get("rank"));
        }
    }

    @Test public void emptyHttpSuccessMustNotMasqueradeAsEmptyCatalogue() {
        for (String body : Arrays.asList("", "  ", "{}", "null")) {
            try {
                Client.parseApiResponse(body, 200);
                fail("An empty upstream response must fail");
            } catch (Safeguards.UpstreamResponseError error) {
                assertEquals("上游未返回数据", error.getMessage());
            }
        }
        Map<String, Object> genuineEmpty = Client.parseApiResponse("{\"code\":0,\"data\":{\"video_data\":[],\"has_more\":false}}", 200);
        assertTrue(Json.optArr(Json.optObj(genuineEmpty.get("data")).get("video_data")).isEmpty());
    }

    /** 2026-11-10 实测：按完整标题搜索待上线作品，综合结果的预约卡片带官方文案与秒级时间。 */
    @Test public void upcomingReleaseComesFromTheMatchingSearchReservationCard() {
        String other = "{\"item_id_str\":\"7704905932207049999\",\"sub_info\":\"预计12月1日上线\",\"schedule_publish_time\":1796054400}";
        String match = "{\"item_id\":7704905932207049752,\"item_id_str\":\"7704905932207049752\",\"sub_info\":\" 预计11月21日上线 \",\"schedule_publish_time\":1795190400}";
        Map<String, Object> response = Json.parseObject("{\"search_tabs\":[{\"data\":[{\"video_data\":[{}]},{\"subscribe_items\":["
                + other + "," + match + "]}]}]}");
        Map<String, Object> release = Client.parseUpcomingRelease(response, "7704905932207049752");
        assertEquals("预计11月21日上线", release.get("text"));
        assertEquals(1795190400000L, release.get("publish_at"));
        assertNull("只认编号相同的卡片", Client.parseUpcomingRelease(response, "7704905932207040000"));

        Map<String, Object> onlyTime = Json.parseObject("{\"search_tabs\":[{\"data\":[{\"subscribe_items\":[{\"item_id\":7704905932207049752,"
                + "\"schedule_publish_time\":1795190400000}]}]}]}");
        assertEquals("", Client.parseUpcomingRelease(onlyTime, "7704905932207049752").get("text"));
        assertEquals(1795190400000L, Client.parseUpcomingRelease(onlyTime, "7704905932207049752").get("publish_at"));
        Map<String, Object> nothing = Json.parseObject("{\"search_tabs\":[{\"data\":[{\"subscribe_items\":[{\"item_id\":7704905932207049752}]}]}]}");
        assertNull(Client.parseUpcomingRelease(nothing, "7704905932207049752"));
        assertNull(Client.parseUpcomingRelease(null, "7704905932207049752"));
    }
}
