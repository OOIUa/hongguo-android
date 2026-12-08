// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.playback;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/** Anonymous Android protocol template with per-installation hardware labels for native playback.
 * Protocol fields are aligned with Amor5207/lvguo-core 98e13a6 (core 1.1.9).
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
    public static final Hardware DEFAULT_HARDWARE = new Hardware(MODEL, BRAND, BRAND);
    private static volatile Hardware localHardware;

    /** Configures the runtime local device labels once from Android Application startup. */
    public static void setCurrentHardware(Hardware hardware) {
        localHardware = hardware;
    }

    /** Returns the configured local hardware, or null in headless/JVM test environments. */
    public static Hardware localHardware() {
        return localHardware;
    }

    /** Returns the configured local hardware, falling back to DEFAULT_HARDWARE in tests. */
    public static Hardware currentHardware() {
        Hardware current = localHardware;
        return current != null ? current : DEFAULT_HARDWARE;
    }

    /** Builds the playback User-Agent matching the device_type present in values, or DEFAULT_HARDWARE. */
    public static String userAgent(Map<String, String> values) {
        String model = values == null ? null : values.get("device_type");
        if (model == null || model.trim().isEmpty() || MODEL.equals(model)) return USER_AGENT;
        String safe = Hardware.reportedValue(model);
        return "com.phoenix.read/" + VERSION_CODE + " (Linux; U; Android " + OS_VERSION
                + "; zh_CN_#Hans; " + Hardware.headerModel(safe) + "; Build/" + BUILD + ";tt-ok/3.12.13.20)";
    }

    /** The three Build labels, without hardware serial numbers or Android IDs. */
    public static final class Hardware {
        public final String model;
        public final String brand;
        public final String manufacturer;
        private final String userAgent;

        public Hardware(String model, String brand, String manufacturer) {
            this.model = reportedValue(model);
            this.brand = reportedValue(brand);
            this.manufacturer = reportedValue(manufacturer);
            this.userAgent = "com.phoenix.read/" + VERSION_CODE + " (Linux; U; Android " + OS_VERSION
                    + "; zh_CN_#Hans; " + headerModel(this.model) + "; Build/" + BUILD + ";tt-ok/3.12.13.20)";
        }

        public String userAgent() {
            return userAgent;
        }

        public static String reportedValue(String value) {
            if (value == null || value.trim().isEmpty() || value.length() > 128
                    || value.chars().anyMatch(c -> c < 32 || c == 127)) return "unknown";
            return value;
        }

        public static String headerModel(String value) {
            if (value.chars().allMatch(c -> c < 127)) return value;
            try {
                return URLEncoder.encode(value, StandardCharsets.UTF_8.name()).replace("+", "%20");
            } catch (java.io.UnsupportedEncodingException e) {
                throw new AssertionError(e);
            }
        }

        @Override public boolean equals(Object other) {
            if (!(other instanceof Hardware)) return false;
            Hardware hardware = (Hardware) other;
            return model.equals(hardware.model) && brand.equals(hardware.brand)
                    && manufacturer.equals(hardware.manufacturer);
        }

        @Override public int hashCode() {
            return Objects.hash(model, brand, manufacturer);
        }
    }

    /** Fresh ordered map: callers may append identity without mutating the shared profile. */
    public static LinkedHashMap<String, String> query() {
        return query(DEFAULT_HARDWARE);
    }

    public static LinkedHashMap<String, String> query(Hardware hardware) {
        LinkedHashMap<String, String> q = new LinkedHashMap<>();
        q.put("device_platform", "android"); q.put("os", "android"); q.put("ssmix", "a");
        q.put("channel", CHANNEL); q.put("aid", "8662"); q.put("app_name", "novelread");
        q.put("version_code", VERSION_CODE); q.put("version_name", VERSION_NAME);
        q.put("manifest_version_code", VERSION_CODE); q.put("update_version_code", VERSION_CODE);
        q.put("resolution", "1920*1080"); q.put("dpi", String.valueOf(DPI));
        q.put("device_type", hardware.model); q.put("device_brand", hardware.brand); q.put("language", "zh");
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
