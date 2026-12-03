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
}
