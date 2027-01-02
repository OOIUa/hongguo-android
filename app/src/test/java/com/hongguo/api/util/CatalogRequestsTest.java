package com.hongguo.api.util;

import com.hongguo.api.core.Safeguards;
import com.hongguo.api.service.Client;

import org.junit.After;
import org.junit.BeforeClass;
import org.junit.Test;

import java.io.File;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class CatalogRequestsTest {
    @BeforeClass public static void initialize() {
        Config.initialize("{\"upstream\":{\"api_host\":\"example.invalid\"}}",
                new File(System.getProperty("java.io.tmpdir"), "hongguo-catalog-test").getAbsolutePath(),
                "1234567890123456");
    }

    @After public void restoreTransport() {
        Http.transportForTest = null;
    }

    private static Http.Resp json(String body) {
        return new Http.Resp(200, body.getBytes(StandardCharsets.UTF_8), Collections.emptyMap());
    }

    private static void assertDetail(Http.Req request, String ids) {
        assertEquals("POST", request.method);
        assertEquals("/novel/player/multi_video_detail/v1", URI.create(request.url).getPath());
        Map<String, Object> body = Json.parseObject(new String(request.body, StandardCharsets.UTF_8));
        assertEquals(ids, body.get("series_id"));
        assertEquals("preload", body.get("dr_scene"));
    }

    private static String entry(String title) {
        return "{\"video_data\":{\"series_title\":\"" + title + "\",\"video_list\":["
                + "{\"vid\":18446744073709551615,\"vid_index\":1}]}}";
    }

    @Test public void homeRatingsReadOneBatchAndDoNotRequestEpisodesForAlbums() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            calls.incrementAndGet();
            assertDetail(request, "910,911,912,913");
            return json("""
                    {"code":0,"data":{
                      "910":{"video_data":{"series_id":"910","score":"8.0","hot_score":84800000,
                             "secondary_infos":[{"data_type":4,"content":"9.4分"}]}},
                      "911":{"video_data":{"content_type":1003,"score":"8.1"}},
                      "912":{"video_data":{"series_id":"111","secondary_infos":[{"data_type":4,"content":"9.1分"}]}},
                      "913":{"video_data":{"secondary_infos":[{"data_type":27,"content":"9.2分"}]}}
                    }}
                    """);
        };
        Map<String, String> labels = Client.homeRatingLabels(Arrays.asList("910", "911", "912", "910", "913", "invalid"));
        assertEquals(Map.of("910", "9.4分", "911", "", "913", ""), labels);
        assertEquals(1, calls.get());
    }

    @Test public void emptyDetailRecoversAndOnlySuccessfulEpisodesAreCached() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            assertDetail(request, "81001");
            return calls.incrementAndGet() == 1 ? json("{\"code\":0,\"data\":{}}")
                    : json("{\"code\":0,\"data\":{\"81001\":" + entry("单剧") + "}}");
        };
        Map<String, Object> detail = Client.getEpisodes("81001");
        assertEquals(detail, Client.getEpisodes("81001"));
        assertEquals("18446744073709551615", Json.optObj(Json.optArr(detail.get("episodes")).get(0)).get("vid"));
        assertEquals(2, calls.get());
    }

    @Test public void emptyDetailStopsAfterThreeAttemptsWithoutUsingWebsitePreviews() {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            assertDetail(request, "81002");
            calls.incrementAndGet();
            return json("{\"code\":0,\"data\":{}}");
        };
        assertThrows(Safeguards.UpstreamResponseError.class, () -> Client.getEpisodes("81002"));
        assertEquals(3, calls.get());
    }

    @Test public void batchUsesTheSameEndpointAndPopulatesSingleSeriesCache() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            assertDetail(request, "81003,81004");
            calls.incrementAndGet();
            return json("{\"code\":0,\"data\":{\"81004\":" + entry("乙") + ",\"81003\":" + entry("甲") + "}}");
        };
        Object[] batch = Client.getEpisodesBatch(Arrays.asList("81003", "81004"), 20);
        assertTrue(Json.optArr(batch[1]).isEmpty());
        assertEquals("甲", Json.optObj(Json.optObj(batch[0]).get("81003")).get("title"));
        assertEquals("乙", Json.optObj(Client.getEpisodes("81004").get("meta")).get("title"));
        assertEquals(1, calls.get());
    }

    @Test public void emptySearchReturnsNoResultsWithoutRequestingWebsite() throws Exception {
        Http.transportForTest = request -> {
            assertEquals("/reading/bookapi/search/tab/v", URI.create(request.url).getPath());
            return json("{\"code\":0,\"search_tabs\":[]}");
        };
        assertTrue(Client.search("无结果测试", 20).isEmpty());
    }

    @Test public void singleSearchBatchReturnsShortPagesAndPreservesTheProviderCursor() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            URI uri = URI.create(request.url);
            assertEquals("/reading/bookapi/search/tab/v", uri.getPath());
            if (calls.incrementAndGet() == 1) {
                assertTrue(uri.getQuery().contains("offset=0"));
                return json("""
                        {"code":0,"search_tabs":[{"has_more":true,"next_offset":7,"passback":"page-a",
                          "search_id":"session-a","data":[{"book_id":"11","video_data":{"episode_cnt":10,
                          "copyright":"希光传媒"}},{"book_id":"12"}]}]}
                        """);
            }
            assertTrue(uri.getQuery().contains("offset=7"));
            assertTrue(uri.getQuery().contains("passback=page-a"));
            assertTrue(uri.getQuery().contains("search_id=session-a"));
            return json("""
                    {"code":0,"search_tabs":[{"has_more":true,"next_offset":7,
                      "data":[{"book_id":"13","video_data":{"episode_cnt":10}}]}]}
                    """);
        };
        Client.SearchBatch first = Client.searchBatch("希光传媒", 0, "", "");
        assertEquals(1, calls.get());
        assertEquals(1, first.items.size());
        assertEquals("希光传媒", first.items.get(0).get("copyright"));
        assertTrue(first.hasMore);
        Client.SearchBatch second = Client.searchBatch("希光传媒", first.nextOffset, first.passback, first.searchId);
        assertEquals(2, calls.get());
        assertFalse(second.hasMore);
        assertEquals("13", second.items.get(0).get("series_id"));

        // Ordinary search still accumulates both batches without consuming the detail cursor.
        calls.set(0);
        assertEquals(2, Client.search("希光传媒", 2).size());
        assertEquals(2, calls.get());
    }

    @Test public void creatorAlbumUsesItsOwnDetailAndRetainsGoodCacheOnPartialRefresh() throws Exception {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            int number = calls.incrementAndGet();
            if (number == 1 || number == 3) {
                assertDetail(request, number == 1 ? "81005" : "81005,81006");
                return json("""
                        {"code":0,"data":{"81005":{"video_data":{"content_type":1003,"series_id":"81005","video_list":[{"vid":"999"}]}},
                          "81006":{"video_data":{"video_list":[{"vid":"810061"}]}}}}
                        """);
            }
            assertEquals("POST", request.method);
            assertEquals("/novel/player/album_detail/v1/", URI.create(request.url).getPath());
            Map<String, Object> body = Json.parseObject(new String(request.body, StandardCharsets.UTF_8));
            assertEquals("81005", body.get("album_id"));
            assertEquals(Collections.emptyList(), body.get("series_ids"));
            assertEquals(true, body.get("need_video_detail_info"));
            assertEquals(3, Json.optInt(Json.optObj(body.get("biz_param")).get("video_platform"), 0));
            return json("""
                    {"code":0,"data":{"album_data":{"album_id_str":"81005","title":"合集","episode_cnt":%d,
                      "ugc_user_info":{"base_info":{"user_name":"作者"}},
                      "video_detail_list":[{"content_type":1001,"series_id":"810051","video_list":[{"vid":"","vid_index":1}]}]}}}
                    """.formatted(number == 2 ? 1 : 2));
        };
        Map<String, Object> album = Client.getEpisodes("81005");
        assertEquals("作者", Json.optObj(album.get("meta")).get("copyright"));
        assertEquals("810051", Json.optObj(Json.optArr(album.get("episodes")).get(0)).get("vid"));
        assertEquals(Collections.singleton("81006"), Client.refreshEpisodesBatch(Arrays.asList("81005", "81006")).keySet());
        assertEquals(album, Client.getEpisodes("81005"));
        assertEquals(4, calls.get());
    }

    @Test public void disabledCreatorAlbumIsNotRequestedOrRetried() {
        AtomicInteger calls = new AtomicInteger();
        Http.transportForTest = request -> {
            assertDetail(request, "81007");
            calls.incrementAndGet();
            return json("""
                    {"code":0,"data":{"81007":{"video_data":{"content_type":1003,"disable_play":true}}}}
                    """);
        };
        assertThrows(Safeguards.UpstreamResponseError.class, () -> Client.getEpisodes("81007"));
        assertEquals(1, calls.get());
    }
}
