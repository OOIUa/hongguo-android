// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service;

import com.hongguo.api.util.Json;
import org.junit.Test;
import java.util.Map;
import static org.junit.Assert.*;

public class MobilePlaybackResponseTest {
    @Test public void preloadReadsTheRequestedRowInEachSupportedEnvelope() {
        String entry = "\"1234\":{\"video_model\":" + Json.stringify("{\"video_list\":[{}]}") + "}";
        for (String data : new String[]{"{" + entry + "}", "{\"1004\":{" + entry + "}}",
                "{\"video_model_data\":{" + entry + "}}"}) {
            String reply = "{\"code\":0,\"data\":" + data + "}";
            Map<String,Object> result = AppSource.parsePreloadResponse("1234", reply);
            assertTrue(Json.optObj(result.get("data")).containsKey("1234"));
            assertThrows(IllegalStateException.class, () -> AppSource.parsePreloadResponse("5678", reply));
        }
    }

    @Test public void preloadNeverSubstitutesAnotherGroupOrIgnoresRefusal() {
        String valid = "\"1234\":{\"video_model\":{\"video_list\":[{}]}}";
        String alternatives = ",\"1\":{" + valid + "},\"video_model_data\":{" + valid + "}," + valid;
        for (String group : new String[]{"{}", "{\"5678\":{}}", "{\"1234\":{\"episode_id\":5678,\"video_model\":{\"video_list\":[{}]}}}"}) {
            String reply = "{\"code\":0,\"data\":{\"1004\":" + group + alternatives + "}}";
            assertThrows(IllegalStateException.class, () -> AppSource.parsePreloadResponse("1234", reply));
        }
        String reply = "{\"code\":0,\"data\":{\"1004\":{\"1234\":{\"has_permission\":false}}" + alternatives + "}}";
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.parsePreloadResponse("1234", reply));
    }

    @Test public void acceptsFlatAndContentTypeMapsWithExactEpisode() {
        String entry = "\"1234\":{\"video_model\":{\"video_list\":[]}}";
        for (String data : new String[]{"{" + entry + "}", "{\"1004\":{" + entry + "}}", "{\"1\":{" + entry + "}}"}) {
            Map<String,Object> response = AppSource.parseMobileResponse("1234", "{\"code\":0,\"data\":"+data+"}");
            assertTrue(Json.optObj(response.get("data")).containsKey("1234"));
            try { AppSource.parseMobileResponse("5678", "{\"code\":0,\"data\":"+data+"}"); fail("Wrong episode accepted"); }
            catch (IllegalStateException expected) { }
        }
    }
    @Test public void validatesTheSelectedGroupBeforeConsideringAnySibling() {
        String validGroup = "\"1004\":{\"1234\":{\"video_model\":{\"video_list\":[{}]}}}";
        for (String invalid : new String[]{"\"vid\":\"5678\"", "\"code\":34", "\"Code\":\"invalid\""}) {
            String reply = "{\"code\":0,\"data\":{\"1\":{\"1234\":{" + invalid
                    + ",\"video_model\":{\"video_list\":[{}]}}}," + validGroup + "}}";
            assertThrows(IllegalStateException.class, () -> AppSource.parseMobileResponse("1234", reply));
        }
        String rejected = "{\"code\":0,\"data\":{\"1\":{\"1234\":{\"has_permission\":\"0\"}}," + validGroup + "}}";
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.parseMobileResponse("1234", rejected));
    }
    @Test public void checksStringModelsAndBothResponseCodes() {
        String model = Json.stringify("{\"can_play\":false,\"video_list\":[{}]}");
        String reply = "{\"code\":0,\"data\":{\"1\":{\"1234\":{\"video_model\":" + model + "}}}}";
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.parseMobileResponse("1234", reply));
        assertThrows(AppSource.PlaybackRejectedException.class,
                () -> AppSource.parseMobileResponse("1234", "{\"code\":0,\"Code\":1003}"));
    }
    @Test public void limitsUtf8PayloadBeforeParsing() {
        char[] chars = new char[700_000];
        java.util.Arrays.fill(chars, '剧');
        String reply = "{\"code\":0,\"data\":{\"1234\":{\"video_model\":{\"name\":\"" + new String(chars) + "\"}}}}";
        assertThrows(IllegalStateException.class, () -> AppSource.parseMobileResponse("1234", reply));
    }
    @Test public void explicitRefusalStopsRecovery() {
        try { AppSource.parseMobileResponse("1234", "{\"code\":101144}"); fail("Refusal accepted"); }
        catch (AppSource.PlaybackRejectedException expected) { }
    }
}
