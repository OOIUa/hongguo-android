// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service;

import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.playback.MobilePlayerV5;
import com.hongguo.api.util.Json;
import java.net.URI;
import java.util.Collections;
import java.util.Map;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

/** Offline cross-route contract; no real identity or upstream connection. */
public class AndroidPlaybackProfileTest {
    private final PlaybackDevice.Identity identity = new PlaybackDevice.Identity("123456789", "987654321", "synthetic", "", "test-egdi");
    @After public void reset() { PlaybackDevice.resetForTest(null); }

    private void assertProfile(String url, String ua) {
        String query = URI.create(url).getRawQuery();
        assertEquals(AndroidPlaybackProfile.USER_AGENT, ua);
        for (String key : new String[]{"device_type", "device_brand", "os_version", "os_api", "channel",
                "version_code", "version_name", "manifest_version_code", "update_version_code", "resolution", "dpi", "host_abi", "pv_player", "rom_version"}) {
            assertEquals(key, AndroidPlaybackProfile.query().get(key), AndroidPlaybackProfile.queryValue(query, key));
            assertTrue("missing " + key, query.contains(key + "="));
        }
        assertTrue(query.contains("device_id=" + identity.deviceId));
        assertTrue(query.contains("iid=" + identity.iid));
    }

    @Test public void allOfficialPlaybackRoutesShareRegistrationProfile() throws Exception {
        long now = 1800000000000L;
        Map<String, Object> header = Json.optObj(PlaybackDevice.payload(now, identity.cdid).get("header"));
        assertEquals("PGT-AN10", header.get("device_model"));
        assertEquals("HONOR", header.get("device_brand"));
        assertEquals("HONOR", header.get("device_manufacturer"));
        assertEquals("12", header.get("os_version"));
        assertEquals(31, header.get("os_api"));
        assertEquals(74332, header.get("version_code"));
        assertEquals("7.4.3.32", header.get("app_version"));
        assertEquals("vivo_8662_64", header.get("channel"));
        assertEquals("1920x1080", header.get("resolution"));
        assertEquals(280, header.get("density_dpi"));
        assertEquals(AndroidPlaybackProfile.USER_AGENT, PlaybackDevice.headers(new byte[0], now).get("User-Agent"));
        MobilePlayerV5.Request multi = MobilePlayerV5.request("1234", identity.deviceId, identity.iid, identity.cdid, now, identity.egdi);
        assertProfile(multi.getUrl(), multi.getHeaders().get("User-Agent"));
        MobilePlayerV5.Request single = MobilePlayerV5.requestSingle("1234", identity.deviceId, identity.iid, identity.cdid, now, identity.egdi);
        assertProfile(single.getUrl(), single.getHeaders().get("User-Agent"));
        MobilePlayerV5.TabRequest tab = MobilePlayerV5.requestVideoTab("1234", identity.deviceId, identity.iid, identity.cdid, now, identity.egdi);
        assertProfile(tab.getUrl(), tab.getHeaders().get("User-Agent"));
        AppSource.SignedPlayback legacy = AppSource.signPlayback("https://example.invalid/player", identity, Collections.emptyMap(), new byte[0], now);
        assertProfile(legacy.url, legacy.headers.get("User-Agent"));
        assertProfile(AppSource.singleUrl(identity, now), AppSource.PLAYBACK_UA);
    }

    @Test public void activationUsesTheSameVersionChannelAndUserAgent() {
        final String[] captured = new String[2];
        PlaybackDevice.resetForTest(new PlaybackDevice.Transport() {
            public PlaybackDevice.Reply post(String u, Map<String, String> h, byte[] b) { throw new AssertionError("unexpected POST"); }
            public PlaybackDevice.Reply get(String u, Map<String, String> h) {
                captured[0] = u; captured[1] = h.get("User-Agent"); return new PlaybackDevice.Reply(200, "{}");
            }
        });
        PlaybackDevice.activate(identity);
        assertEquals(AndroidPlaybackProfile.USER_AGENT, captured[1]);
        for (String key : new String[]{"version_code", "version_name", "channel"}) {
            assertTrue(captured[0].contains(key + "=" + AndroidPlaybackProfile.query().get(key)));
        }
    }

    @Test public void signedRecommendationIgnoresOldAccountHardwareDefaults() {
        Map<String, String> params = new java.util.LinkedHashMap<>();
        params.put("device_type", "25053RT47C"); params.put("device_brand", "Redmi");
        params.put("os_version", "16"); params.put("version_code", "73532");
        params.put("channel", "update_64"); params.put("device_id", "999");
        params.put("offset", "18");
        AppSource.SignedPlayback request = AppSource.signRecommendation("https://example.invalid/feed", identity,
                params, "", 1800000000000L);
        assertProfile(request.url, request.headers.get("User-Agent"));
        assertTrue(request.url.contains("offset=18"));
    }

    @Test public void profileMapCannotBePollutedByRequestSpecificChanges() {
        Map<String, String> first = AndroidPlaybackProfile.query(); first.put("device_type", "wrong");
        assertEquals("PGT-AN10", AndroidPlaybackProfile.query().get("device_type"));
    }
}
