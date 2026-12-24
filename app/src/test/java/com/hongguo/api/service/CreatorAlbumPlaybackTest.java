// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service;

import com.hongguo.api.playback.MobilePlayerV5;
import com.hongguo.api.playback.MobilePlayerV5.AlbumRoute;
import com.hongguo.api.util.Config;
import com.hongguo.api.util.Json;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.GZIPInputStream;

import static org.junit.Assert.*;

public class CreatorAlbumPlaybackTest {
    private static final String CHILD = "18446744073709551615";
    private static final String MODEL = "{\"video_id\":\"" + CHILD + "\",\"video_list\":[]}";
    private static final String ROW = "{\"content_type\":1001,\"video_model\":" + MODEL + "}";
    private static final String ENTRIES = "{\"" + CHILD + "\":" + ROW + "}";

    @Before public void setup() {
        Config.initialize("{\"upstream\":{\"api_host\":\"example.invalid\"}}",
                new File(System.getProperty("java.io.tmpdir"), "album-playback-test").getPath(), "1234567890123456");
        PlaybackDevice.resetForTest((url, headers, body) -> new PlaybackDevice.Reply(200,
                "{\"device_id\":\"710000000000000001\",\"install_id\":\"720000000000000001\"}"));
        AppSource.setSinglePlaybackForTest((v, q, i, d) -> { throw new AssertionError("ordinary episode"); });
        AppSource.setAdditionalPlaybackForTest(null, null, (s, v, d) -> { throw new AssertionError("website preview"); });
        AppSource.setPlaybackTabForTest((v, i, d) -> { throw new AssertionError("ordinary tab"); });
        AppSource.setPlaybackPostForTest((body, i, host, d) -> { throw new AssertionError("ordinary batch"); });
    }

    @After public void cleanup() {
        AppSource.setSinglePlaybackForTest(null);
        AppSource.setPlaybackTabForTest(null);
        AppSource.setPlaybackPostForTest(null);
        PlaybackDevice.resetForTest(null);
    }

    @Test public void albumOnlySendsThreeTypedRequestsUsingOneDeadline() {
        List<String> endpoints = new ArrayList<>();
        List<Long> deadlines = new ArrayList<>();
        assertThrows(AppSource.EmptyPlaybackResponseException.class, () ->
            AppSource.fetchAlbumChild(CHILD, "720p", "800", (request, deadline) -> {
                String endpoint = request.getUrl().split("\\?")[0];
                endpoints.add(endpoint);
                deadlines.add(deadline);
                JSONObject body;
                try (var gzip = new GZIPInputStream(new ByteArrayInputStream(request.getBody()))) {
                    body = new JSONObject(new String(gzip.readAllBytes(), StandardCharsets.UTF_8));
                }
                if (endpoint.equals(MobilePlayerV5.SINGLE_ENDPOINT)) {
                    assertEquals(CHILD, body.get("video_id"));
                    assertEquals(1001, body.get("content_type"));
                    assertFalse(body.has("mixed_video_id_map"));
                } else {
                    JSONObject groups = body.getJSONObject("mixed_video_id_map");
                    assertEquals(1, groups.length());
                    assertEquals(1, groups.getJSONArray("1001").length());
                    assertEquals(CHILD, groups.getJSONArray("1001").get(0));
                    assertEquals(endpoint.equals(MobilePlayerV5.PRELOAD_ENDPOINT) ? "preload" : "player", body.get("dr_scene"));
                }
                return "";
            }));
        assertEquals(List.of(MobilePlayerV5.PRELOAD_ENDPOINT, MobilePlayerV5.ENDPOINT, MobilePlayerV5.SINGLE_ENDPOINT), endpoints);
        assertEquals(1, deadlines.stream().distinct().count());
    }

    @Test public void denialOrRateLimitStopsWithoutTryingAnotherRoute() {
        for (String response : List.of("{\"code\":429}", "{\"code\":1003}", "{\"code\":0,\"data\":{\"is_private\":true}}",
                "{\"code\":0,\"data\":{\"1001\":{\"" + CHILD + "\":{\"can_play\":false}}}}",
                "{\"code\":0,\"data\":{\"1001\":{\"" + CHILD + "\":{\"video_model\":{\"has_permission\":false}}}}}")) {
            var requests = new AtomicInteger();
            assertThrows(AppSource.PlaybackRejectedException.class, () ->
                AppSource.fetchAlbumChild(CHILD, "auto", "800", (request, deadline) -> {
                    requests.incrementAndGet();
                    return response;
                }));
            assertEquals(1, requests.get());
        }
    }

    @Test public void indexedAndSingleModelsRetainTheExactChildIdentifier() {
        for (String data : List.of("{\"1001\":" + ENTRIES + "}", "{\"video_model_data\":" + ENTRIES + "}", ENTRIES, ROW)) {
            var result = AppSource.parseAlbumResponse(CHILD, data.equals(ROW) ? AlbumRoute.SINGLE : AlbumRoute.PRELOAD,
                    "{\"code\":0,\"data\":" + data + "}");
            var row = Json.optObj(Json.optObj(result.get("data")).get(CHILD));
            assertEquals(Json.parseObject(MODEL), row.get("video_model"));
        }
    }

    @Test public void mismatchedGroupsRowsAndChildIdentifiersAreNeverSubstituted() {
        for (String data : List.of("{\"1004\":" + ENTRIES + "}", "{\"1001\":{},\"video_model_data\":" + ENTRIES + "}",
                ENTRIES.replace(CHILD, "99"), ENTRIES.replace("1001", "1004"),
                ENTRIES.replace("\"content_type\"", "\"series_id_str\":\"99\",\"content_type\""),
                ENTRIES.replace(MODEL, "{\"video_id\":\"99\"}"))) {
            assertThrows(IllegalStateException.class, () ->
                    AppSource.parseAlbumResponse(CHILD, AlbumRoute.PLAYER, "{\"code\":0,\"data\":" + data + "}"));
        }
        for (String id : List.of("800", "0", "0001", "-1", "bad", "1".repeat(31))) {
            assertThrows(IllegalArgumentException.class, () -> AppSource.fetchAlbumChild(id, "", "800",
                    (request, deadline) -> { throw new AssertionError("invalid child requested"); }));
        }
    }
}
