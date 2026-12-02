package com.hongguo.api.core;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 固定输入与 GPL 上游（LiuWQ0809/hongguo-android e73ed41）的播放器签名逐字节对照。 */
public class PlayerSignTest {
    @Test public void matchesReferenceSignature() {
        String query = "aid=8662&device_id=123456789";
        byte[] body = "{\"video_id\":\"123\"}".getBytes(StandardCharsets.UTF_8);
        byte[] nonce = new byte[]{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10};
        assertEquals("8404401c0000f27a76e6957ca1b97022103fad22c9d970977ebb",
                PlayerSign.gorgon(query, body, 1700000000L));
        assertEquals("AgMEBVbVr6bCGXEl3RbL1aAkpFHJpdxRfjTl94yWLoz6K/SQ",
                PlayerSign.ladon(1700000000L, Arrays.copyOfRange(nonce, 2, 6)));
        // Argus profile sensitivity only; exact historical vectors above cover Gorgon and Ladon.
        String historical = query + "&device_type=25053RT47C&os_version=16&channel=update_64&version_name=7.3.5.32";
        String modern = query + "&device_type=PGT-AN10&os_version=12&channel=vivo_8662_64&version_name=7.4.3.32";
        assertTrue(!PlayerSign.argus(historical, body, 1700000000L, "123456789", nonce).equals(
                PlayerSign.argus(modern, body, 1700000000L, "123456789", nonce)));

    }

    @Test public void legacySignaturePlaintextsFollowFinalQueryRatherThanHardcodedHardware() throws Exception {
        String query = "device_type=FixturePhone&device_brand=FixtureBrand&os_version=13&os_api=33"
                + "&channel=fixture_channel&version_name=8.1.2.3";
        byte[] message = PlayerSign.argusMessage(query, new byte[0], 1700000000L, "123", new byte[11]);
        String argus = new String(message, StandardCharsets.ISO_8859_1);
        assertTrue(argus.contains("FixturePhone"));
        assertTrue(argus.contains("fixture_channel"));
        assertTrue(argus.contains("8.1.2.3"));
        assertTrue(!argus.contains("25053RT47C"));
        java.lang.reflect.Method proto = PureSign.class.getDeclaredMethod("deviceProto", String.class, String.class);
        proto.setAccessible(true);
        String device = new String((byte[]) proto.invoke(null, "123", query), StandardCharsets.ISO_8859_1);
        assertTrue(device.contains("FixturePhone"));
        assertTrue(device.contains("FixtureBrand"));
        assertTrue(!device.contains("Redmi"));
        assertTrue(!device.contains("Xiaomi"));
    }

    @Test public void headersCarryTimestampAndStub() {
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        Map<String, String> h = PlayerSign.headers("a=1", body, 1700000000123L, "42");
        assertEquals("1700000000", h.get("x-khronos"));
        assertEquals("1700000000123", h.get("x-ss-req-ticket"));
        assertEquals(32, h.get("x-ss-stub").length());
        assertTrue(h.get("x-gorgon").startsWith("8404401c0000"));
        assertTrue(h.containsKey("x-argus") && h.containsKey("x-ladon"));
    }

    @Test(expected = IllegalArgumentException.class) public void rejectsNonNumericDevice() {
        PlayerSign.headers("a=1", new byte[0], 1700000000123L, "abc");
    }
}
