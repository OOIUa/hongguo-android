package com.hongguo.api.util;

import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.playback.MobilePlayerV5;
import com.hongguo.api.playback.UpstreamVideoTab;
import com.hongguo.api.service.AppSource;
import java.io.InterruptedIOException;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.junit.After;
import org.junit.Test;

import static org.junit.Assert.*;

public class NativePlaybackRequestsTest {
    private static final String PRELOAD_REPLY = "{\"code\":0,\"data\":{\"1004\":{\"1234\":{\"video_model\":{"
            + "\"video_list\":[{\"codec_type\":\"h264\",\"encrypt_info\":{\"encrypt\":false},"
            + "\"main_url\":\"https://v1.qznovelvod.com/fixture.mp4\"}]}}}}}";

    private static List<String> afterEmptySingles(Http.TransportFixture batches) {
        AppSource.initializePlaybackIdentityStorage(null);
        List<String> models = new ArrayList<>();
        Http.transportForTest = request -> {
            URI uri = URI.create(request.url);
            if (uri.getPath().equals("/service/2/device_register/")) {
                assertTrue("A fallback must not register another identity", models.isEmpty());
                return json("{\"device_id\":\"123456789\",\"install_id\":\"987654321\"}");
            }
            if (uri.getPath().equals("/service/2/app_alert_check/")) return json("{}");
            String endpoint = request.url.split("\\?", 2)[0];
            models.add(endpoint);
            assertEquals("123456789", AndroidPlaybackProfile.queryValue(uri.getRawQuery(), "device_id"));
            assertEquals("987654321", AndroidPlaybackProfile.queryValue(uri.getRawQuery(), "iid"));
            if (endpoint.equals(MobilePlayerV5.SINGLE_TAB_ENDPOINT) || endpoint.equals(MobilePlayerV5.SINGLE_ENDPOINT))
                return json("");
            if (endpoint.equals(MobilePlayerV5.TAB_ENDPOINT)) {
                assertEquals("GET", request.method);
                assertNull(request.body);
                assertFalse(request.followRedirect);
                return batches.send(request);
            }
            assertEquals("POST", request.method);
            assertFalse(request.followRedirect);
            assertEquals("gzip", request.headers.get("Content-Encoding"));
            assertNotNull(request.headers.get("x-medusa"));
            return batches.send(request);
        };
        return models;
    }

    private static final List<String> THROUGH_TAB = Arrays.asList(
            MobilePlayerV5.SINGLE_TAB_ENDPOINT, MobilePlayerV5.SINGLE_ENDPOINT, MobilePlayerV5.PRELOAD_ENDPOINT,
            MobilePlayerV5.ENDPOINT, MobilePlayerV5.LEGACY_ENDPOINT, MobilePlayerV5.TAB_ENDPOINT);

    private static List<String> afterEmptyBatches(Http.TransportFixture tab) {
        return afterEmptySingles(request -> request.url.startsWith(MobilePlayerV5.TAB_ENDPOINT + "?")
                ? tab.send(request) : json(""));
    }

    private static String buildTab(String args, long deadline) {
        List<?> values = (List<?>) Json.parse(args);
        assertEquals(Arrays.asList("1234", "123456789", "987654321"), values.subList(0, 3));
        assertTrue(deadline > System.nanoTime());
        String url = MobilePlayerV5.TAB_ENDPOINT + "?video_id=1234&device_id=123456789&iid=987654321&cdid=" + values.get(3);
        return "{\"url\":" + Json.stringify(url) + ",\"headers\":{\"User-Agent\":\"fixture\",\"Accept\":\"application/json\","
                + "\"x-khronos\":\"a\",\"x-helios\":\"b\",\"x-medusa\":\"c\"}}";
    }

    @Test public void upstreamOnlyBuildsTheBatchGetAndKeepsTheSameIdentityAndParser() throws Exception {
        int[] calls = {0};
        UpstreamVideoTab.INSTANCE.setEngine((args, deadline) -> {
            calls[0]++;
            return buildTab(args, deadline);
        });
        List<String> routes = afterEmptyBatches(request -> {
            assertEquals("fixture", request.headers.get("User-Agent"));
            return json(PRELOAD_REPLY.replace("\"1004\"", "\"video_model_data\""));
        });
        assertEquals("https://v1.qznovelvod.com/fixture.mp4", AppSource.fetch("1234", "auto", "99").url);
        assertEquals(THROUGH_TAB, routes);
        assertEquals(1, calls[0]);
    }

    @Test public void localBuilderFailureUsesNativeOnceWithoutSendingTheInvalidRequest() throws Exception {
        UpstreamVideoTab.INSTANCE.setEngine((args, deadline) -> buildTab(args, deadline).replace("video_id=1234", "video_id=4321"));
        List<String> routes = afterEmptyBatches(request -> {
            assertNotEquals("fixture", request.headers.get("User-Agent"));
            assertEquals("1234", AndroidPlaybackProfile.queryValue(URI.create(request.url).getRawQuery(), "video_id"));
            return json(PRELOAD_REPLY.replace("\"1004\"", "\"video_model_data\""));
        });
        assertNotNull(AppSource.fetch("1234", "auto", "99"));
        assertEquals(THROUGH_TAB, routes);
    }

    @Test public void upstreamRefusalAndRateLimitStopTheEntireChain() {
        UpstreamVideoTab.INSTANCE.setEngine(NativePlaybackRequestsTest::buildTab);
        for (Http.Resp refusal : Arrays.asList(
                json("{\"code\":0,\"data\":{\"video_model_data\":{\"1234\":{\"can_play\":false}}}}"),
                new Http.Resp(403, new byte[0], Collections.emptyMap()),
                new Http.Resp(429, new byte[0], Collections.emptyMap()),
                new Http.Resp(200, new byte[0], Collections.singletonMap("Retry-After", Collections.singletonList("30"))))) {
            List<String> routes = afterEmptyBatches(request -> {
                assertEquals("fixture", request.headers.get("User-Agent"));
                return refusal;
            });
            assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("1234", "auto", "99"));
            assertEquals(THROUGH_TAB, routes);
        }
    }

    @Test public void upstreamCancellationDoesNotSendAndDisconnectDoesNotReplay() {
        UpstreamVideoTab.INSTANCE.setEngine((args, deadline) -> {
            Thread.currentThread().interrupt();
            return null;
        });
        List<String> before = afterEmptyBatches(request -> { throw new AssertionError("Cancelled"); });
        try {
            assertThrows(InterruptedIOException.class, () -> AppSource.fetch("1234", "auto", "99"));
            assertEquals(THROUGH_TAB.subList(0, 5), before);
        } finally {
            Thread.interrupted();
        }
        UpstreamVideoTab.INSTANCE.setEngine(NativePlaybackRequestsTest::buildTab);
        List<String> after = afterEmptyBatches(request -> { throw new SocketException("Connection reset"); });
        // Stop on the next, unrelated route. The failed batch GET must not be replayed.
        Http.TransportFixture fixture = Http.transportForTest;
        Http.transportForTest = request -> after.size() >= 6 && !request.url.startsWith(MobilePlayerV5.TAB_ENDPOINT + "?")
                ? new Http.Resp(429, new byte[0], Collections.emptyMap()) : fixture.send(request);
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("1234", "auto", "99"));
        assertEquals(THROUGH_TAB, after);
    }

    @Test public void emptySinglesReachPreloadBeforeOtherBatchesInOneSession() throws Exception {
        List<String> routes = afterEmptySingles(request -> json(PRELOAD_REPLY));
        assertEquals("https://v1.qznovelvod.com/fixture.mp4", AppSource.fetch("1234", "auto", "99").url);
        assertEquals(Arrays.asList(MobilePlayerV5.SINGLE_TAB_ENDPOINT, MobilePlayerV5.SINGLE_ENDPOINT,
                MobilePlayerV5.PRELOAD_ENDPOINT), routes);
    }

    @Test public void emptyPreloadContinuesToTheExistingPlayerBatch() throws Exception {
        List<String> routes = afterEmptySingles(request -> request.url.startsWith(MobilePlayerV5.PRELOAD_ENDPOINT + "?")
                ? json("") : json(PRELOAD_REPLY));
        assertEquals("https://v1.qznovelvod.com/fixture.mp4", AppSource.fetch("1234", "auto", "99").url);
        assertEquals(Arrays.asList(MobilePlayerV5.SINGLE_TAB_ENDPOINT, MobilePlayerV5.SINGLE_ENDPOINT,
                MobilePlayerV5.PRELOAD_ENDPOINT, MobilePlayerV5.ENDPOINT), routes);
    }

    @Test public void preloadRefusalBackoffAndCancellationStopAllFallbacks() {
        for (Http.TransportFixture terminal : new Http.TransportFixture[]{
                request -> json("{\"code\":0,\"data\":{\"1004\":{\"1234\":{\"can_play\":false}}}}"),
                request -> new Http.Resp(429, new byte[0], Collections.emptyMap()),
                request -> new Http.Resp(200, new byte[0], Collections.singletonMap("Retry-After", Collections.singletonList("60")))}) {
            List<String> routes = afterEmptySingles(terminal);
            assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("1234", "auto", "99"));
            assertEquals(3, routes.size());
            assertEquals(MobilePlayerV5.PRELOAD_ENDPOINT, routes.get(2));
        }
        List<String> routes = afterEmptySingles(request -> { throw new InterruptedIOException("cancelled"); });
        assertThrows(InterruptedIOException.class, () -> AppSource.fetch("1234", "auto", "99"));
        assertEquals(3, routes.size());
        assertEquals(MobilePlayerV5.PRELOAD_ENDPOINT, routes.get(2));
    }

    @After public void reset() {
        UpstreamVideoTab.INSTANCE.setEngine(null);
        Http.transportForTest = null;
        AppSource.initializePlaybackIdentityStorage(null);
    }

    @Test public void nativeFallbackKeepsTheRegisteredHardwareUserAgentAndSignedUrl() throws Exception {
        AndroidPlaybackProfile.Hardware hardware = new AndroidPlaybackProfile.Hardware("Model One", "Sample", "Manufacturer");
        AppSource.initializePlaybackIdentityStorage(null, hardware);
        List<String> routes = new ArrayList<>();
        Http.transportForTest = request -> {
            URI url = URI.create(request.url);
            routes.add(url.getPath());
            assertEquals(hardware.userAgent(), request.headers.get("User-Agent"));
            switch (url.getPath()) {
                case "/service/2/device_register/":
                    return json("{\"device_id\":\"123456789\",\"install_id\":\"987654321\"}");
                case "/service/2/app_alert_check/":
                    return json("{}");
                case "/reading/bookapi/video_tab/video_model/v1/":
                    assertEquals(hardware.model, AndroidPlaybackProfile.queryValue(url.getRawQuery(), "device_type"));
                    assertEquals(hardware.brand, AndroidPlaybackProfile.queryValue(url.getRawQuery(), "device_brand"));
                    assertNotNull(request.headers.get("x-medusa"));
                    return json("{\"code\":0,\"data\":{\"video_model\":{"
                            + "\"fallback_api\":\"https://vod.snssdk.com/video/fallback?sig=a%2Bb\"}}}");
                case "/video/fallback":
                    assertEquals("sig=a%2Bb", url.getRawQuery());
                    assertFalse(request.headers.containsKey("x-medusa"));
                    return json("{\"video_info\":{\"data\":{\"video_list\":[{\"codec_type\":\"h264\","
                            + "\"definition\":\"720p\",\"vwidth\":720,\"vheight\":1280,"
                            + "\"main_url\":\"https://v1.qznovelvod.com/fixture.mp4\"}]}}}");
                default:
                    throw new AssertionError("Unexpected fixture route");
            }
        };
        assertEquals("https://v1.qznovelvod.com/fixture.mp4", AppSource.fetch("1234", "auto").url);
        assertEquals(Arrays.asList("/service/2/device_register/", "/service/2/app_alert_check/",
                "/reading/bookapi/video_tab/video_model/v1/", "/video/fallback"), routes);
    }

    private static Http.Resp json(String body) {
        return new Http.Resp(200, body.getBytes(StandardCharsets.UTF_8), Collections.emptyMap());
    }
}
