package com.hongguo.api.util;

import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.service.AppSource;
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
    @After public void reset() {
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
