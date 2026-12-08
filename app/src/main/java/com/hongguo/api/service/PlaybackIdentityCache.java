package com.hongguo.api.service;

import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.util.Json;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Map;

/** App-private storage for a single anonymous device identity. */
final class PlaybackIdentityCache {
    static final String FILE_NAME = "playback-identity-v2.json";
    private static final int MAX_BYTES = 16 * 1024;

    private final Path file;
    final AndroidPlaybackProfile.Hardware hardware;
    private final boolean preserveStoredHardware;
    private PlaybackDevice.Identity current;
    private boolean loaded;
    private boolean persisted;
    private long generation;
    private long registeredAtMillis;

    PlaybackIdentityCache(File directory, AndroidPlaybackProfile.Hardware hardware) {
        this(directory, FILE_NAME, hardware, false);
    }

    PlaybackIdentityCache(File directory, String fileName, AndroidPlaybackProfile.Hardware hardware) {
        this(directory, fileName, hardware, false);
    }

    PlaybackIdentityCache(File directory, String fileName, AndroidPlaybackProfile.Hardware hardware,
            boolean preserveStoredHardware) {
        file = directory == null ? null : directory.toPath().resolve(fileName);
        this.hardware = hardware;
        this.preserveStoredHardware = preserveStoredHardware;
    }

    synchronized Snapshot snapshot() {
        if (!loaded) {
            loaded = true;
            current = load();
            persisted = current != null;
        }
        return new Snapshot(current, generation, registeredAtMillis);
    }

    final class Snapshot {
        final PlaybackDevice.Identity identity;
        final long registeredAtMillis;
        private final long generation;

        private Snapshot(PlaybackDevice.Identity identity, long generation, long registeredAtMillis) {
            this.identity = identity;
            this.generation = generation;
            this.registeredAtMillis = registeredAtMillis;
        }

        void remember(PlaybackDevice.Identity resolved) {
            PlaybackIdentityCache.this.remember(generation, resolved);
        }

        void forget(PlaybackDevice.Identity rejected) {
            PlaybackIdentityCache.this.forget(rejected);
        }

        void register(PlaybackDevice.Identity registered, long registeredAtMillis) {
            PlaybackIdentityCache.this.register(generation, registered, registeredAtMillis);
        }
    }

    private synchronized void remember(long started, PlaybackDevice.Identity resolved) {
        // A late success must not restore a rejected identity or overwrite one already proved by a peer.
        if (generation != started || (!preserveStoredHardware && !hardware.equals(resolved.hardware))
                || (current != null && current != resolved)) return;
        current = resolved;
        if (!persisted) persisted = save(resolved);
    }

    private synchronized void register(long started, PlaybackDevice.Identity registered, long timestamp) {
        if (generation != started || (!preserveStoredHardware && !hardware.equals(registered.hardware))) return;
        current = registered;
        registeredAtMillis = timestamp;
        generation++;
        persisted = save(registered);
    }

    private synchronized void forget(PlaybackDevice.Identity rejected) {
        if (current != rejected) return;
        current = null;
        persisted = false;
        registeredAtMillis = 0;
        generation++;
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException | SecurityException ignored) {
                // The identity remains invalid in this process even if local storage is inaccessible.
            }
        }
    }

    private PlaybackDevice.Identity load() {
        if (file == null) return null;
        try {
            if (Files.size(file) > MAX_BYTES) return null;
            Map<String, Object> fields = Json.parseObject(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
            if (Json.optInt(fields.get("version"), 0) != 2) return null;
            String model = text(fields, "model");
            String brand = text(fields, "brand");
            String manufacturer = text(fields, "manufacturer");
            AndroidPlaybackProfile.Hardware storedHardware;
            if (preserveStoredHardware) {
                if (model == null || model.trim().isEmpty() || brand == null || brand.trim().isEmpty()
                        || manufacturer == null || manufacturer.trim().isEmpty()) return null;
                storedHardware = new AndroidPlaybackProfile.Hardware(model, brand, manufacturer);
            } else {
                if (!hardware.model.equals(model) || !hardware.brand.equals(brand)
                        || !hardware.manufacturer.equals(manufacturer)) return null;
                storedHardware = hardware;
            }
            PlaybackDevice.Identity stored = new PlaybackDevice.Identity(
                    PlaybackDevice.responseId(fields, "device_id"), PlaybackDevice.responseId(fields, "install_id"),
                    text(fields, "cdid"), text(fields, "cookie"), text(fields, "egdi"), storedHardware);
            if (!isValid(stored)) return null;
            registeredAtMillis = Json.optLong(fields.get("registered_at_ms"), 0);
            return stored;
        } catch (IOException | RuntimeException ignored) {
            return null;
        }
    }

    private boolean save(PlaybackDevice.Identity identity) {
        if (file == null || !isValid(identity)) return false;
        Path temporary = null;
        try {
            Map<String, Object> fields = Json.obj();
            fields.put("version", 2);
            fields.put("model", identity.hardware.model);
            fields.put("brand", identity.hardware.brand);
            fields.put("manufacturer", identity.hardware.manufacturer);
            fields.put("device_id", identity.deviceId);
            fields.put("install_id", identity.iid);
            fields.put("cdid", identity.cdid);
            fields.put("cookie", identity.cookie);
            fields.put("egdi", identity.egdi);
            if (registeredAtMillis > 0) fields.put("registered_at_ms", registeredAtMillis);
            byte[] encoded = Json.stringify(fields).getBytes(StandardCharsets.UTF_8);
            if (encoded.length > MAX_BYTES) return false;
            temporary = Files.createTempFile(file.getParent(), "playback-identity-", ".tmp");
            try (FileOutputStream output = new FileOutputStream(temporary.toFile())) {
                output.write(encoded);
                output.getFD().sync();
            }
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | SecurityException ignored) {
            return false;
        } finally {
            if (temporary != null) {
                try {
                    Files.deleteIfExists(temporary);
                } catch (IOException | SecurityException ignored) { }
            }
        }
    }

    private static String text(Map<String, Object> fields, String name) {
        Object value = fields.get(name);
        return value instanceof String ? (String) value : null;
    }

    private static boolean isValid(PlaybackDevice.Identity identity) {
        if (!validId(identity.deviceId) || !validId(identity.iid)
                || identity.cdid == null || !identity.cdid.matches("[a-zA-Z0-9-]{1,128}")
                || !safeText(identity.cookie) || !safeText(identity.egdi)) return false;
        return identity.cookie.equals(PlaybackDevice.cookieHeader(Arrays.asList(identity.cookie.split(";"))));
    }

    private static boolean validId(String value) {
        return value != null && value.matches("[0-9]{1,30}") && value.chars().anyMatch(digit -> digit != '0');
    }

    private static boolean safeText(String value) {
        return value != null && value.length() <= MAX_BYTES && value.chars().noneMatch(c -> c < 32 || c == 127);
    }
}
