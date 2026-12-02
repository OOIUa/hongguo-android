// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** Anonymous Android profile shared by registration, official playback and signer inputs.
 * Aligned with Amor5207/lvguo-core 98e13a6 (core 1.1.9). No real hardware identifiers.
 */
public final class AndroidPlaybackProfile {
    private AndroidPlaybackProfile() {}
    public static final String VERSION_CODE = "74332";
    public static final String VERSION_NAME = "7.4.3.32";
    public static final String CHANNEL = "vivo_8662_64";
    public static final String MODEL = "PGT-AN10";
    public static final String BRAND = "HONOR";
    public static final String OS_VERSION = "12";
    public static final int OS_API = 31;
    public static final int DPI = 280;
    public static final String BUILD = "V417IR";
    public static final String ROM_VERSION = BUILD + "+release-keys";
    public static final String USER_AGENT = "com.phoenix.read/" + VERSION_CODE
            + " (Linux; U; Android " + OS_VERSION + "; zh_CN_#Hans; " + MODEL
            + "; Build/" + BUILD + ";tt-ok/3.12.13.20)";

    /** Fresh ordered map: callers may append identity without mutating the shared profile. */
    public static LinkedHashMap<String, String> query() {
        LinkedHashMap<String, String> q = new LinkedHashMap<>();
        q.put("device_platform", "android"); q.put("os", "android"); q.put("ssmix", "a");
        q.put("channel", CHANNEL); q.put("aid", "8662"); q.put("app_name", "novelread");
        q.put("version_code", VERSION_CODE); q.put("version_name", VERSION_NAME);
        q.put("manifest_version_code", VERSION_CODE); q.put("update_version_code", VERSION_CODE);
        q.put("resolution", "1920*1080"); q.put("dpi", String.valueOf(DPI));
        q.put("device_type", MODEL); q.put("device_brand", BRAND); q.put("language", "zh");
        q.put("os_api", String.valueOf(OS_API)); q.put("os_version", OS_VERSION); q.put("ac", "wifi");
        q.put("host_abi", "arm64-v8a"); q.put("dragon_device_type", "phone"); q.put("pv_player", VERSION_CODE);
        q.put("compliance_status", "0"); q.put("need_personal_recommend", "1"); q.put("player_so_load", "1");
        q.put("is_android_pad_screen", "0"); q.put("rom_version", ROM_VERSION);
        return q;
    }

    /** Read the final encoded query used by legacy signers; absent fields use the shared profile. */
    public static String queryValue(String query, String name) {
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq >= 0 && part.substring(0, eq).equals(name)) {
                try { return URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8.name()); }
                catch (java.io.UnsupportedEncodingException e) { throw new AssertionError(e); }
            }
        }
        return query().getOrDefault(name, "");
    }
}
