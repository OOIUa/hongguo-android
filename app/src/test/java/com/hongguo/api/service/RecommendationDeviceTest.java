package com.hongguo.api.service;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

public class RecommendationDeviceTest {
    @Rule public final TemporaryFolder directory = new TemporaryFolder();

    private static final long HOUR = TimeUnit.HOURS.toMillis(1);
    private static final PlaybackDevice.Identity ORIGINAL =
            new PlaybackDevice.Identity("101", "201", "fixture-device", "");
    private static final PlaybackDevice.Identity RENEWED =
            new PlaybackDevice.Identity("101", "201", "fixture-device", "ttreq=fixture");
    private final List<PlaybackDevice.Identity> requests = new ArrayList<>();
    private long now = TimeUnit.DAYS.toMillis(1);

    private RecommendationDevice open(File storage) {
        return new RecommendationDevice(storage, () -> now, previous -> {
            requests.add(previous);
            return previous == null ? ORIGINAL : RENEWED;
        }, null);
    }

    @Test public void coldStartReusesPersistedIdentityAndRenewsAtSixForegroundHours() throws Exception {
        File storage = directory.newFolder();
        assertSame(ORIGINAL, open(storage).get());
        assertNull(requests.get(0));

        now += 6 * HOUR - 1;
        RecommendationDevice resumed = open(storage);
        resumed.setForeground(true);
        PlaybackDevice.Identity cached = resumed.get();
        resumed.renewWhenDue();
        assertEquals(ORIGINAL.deviceId, cached.deviceId);
        assertEquals(ORIGINAL.iid, cached.iid);
        assertEquals(1, requests.size());

        now++;
        resumed.renewWhenDue();
        assertSame(cached, requests.get(1));
        assertEquals(RENEWED.cookie, open(storage).get().cookie);

        now += 6 * HOUR - 1;
        resumed.renewWhenDue();
        assertEquals(2, requests.size());
    }

    @Test public void backgroundUsesTwelveHoursAndReturningToForegroundUsesSix() throws Exception {
        RecommendationDevice device = open(directory.newFolder());
        device.get();

        now += 11 * HOUR;
        device.renewWhenDue();
        assertEquals(1, requests.size());

        device.setForeground(true);
        device.renewWhenDue();
        assertEquals(2, requests.size());

        device.setForeground(false);
        now += 12 * HOUR - 1;
        device.renewWhenDue();
        assertEquals(2, requests.size());

        now++;
        device.renewWhenDue();
        assertEquals(3, requests.size());
    }

    @Test public void failedRenewalRetainsOldIdentityAndLastSuccessTime() throws Exception {
        File storage = directory.newFolder();
        open(storage).get();
        now += 12 * HOUR;
        RecommendationDevice device = new RecommendationDevice(storage, () -> now,
                previous -> { requests.add(previous); throw new IOException("offline"); }, null);
        PlaybackDevice.Identity cached = device.get();
        device.renewWhenDue();
        device.renewWhenDue();
        assertEquals(2, requests.size());
        assertSame(cached, device.get());

        RecommendationDevice afterRestart = open(storage);
        assertEquals(ORIGINAL.iid, afterRestart.get().iid);
        afterRestart.renewWhenDue();
        assertEquals(3, requests.size());
    }

    @Test public void forgettingTheSavedIdentityRemovesItAcrossRestarts() throws Exception {
        File storage = directory.newFolder();
        RecommendationDevice device = open(storage);
        device.forget(device.get());
        open(storage).get();
        assertEquals(2, requests.size());
        assertNull(requests.get(1));
    }

    @Test public void existingPersistedIdentityKeepsItsOriginalHardwareWhileNewRegistrationUsesLocalHardware() throws Exception {
        File storage = directory.newFolder();
        // Simulate an older persisted recommendation identity registered as DEFAULT_HARDWARE.
        open(storage).get();

        com.hongguo.api.playback.AndroidPlaybackProfile.Hardware local =
                new com.hongguo.api.playback.AndroidPlaybackProfile.Hardware("PCGM00", "OPPO", "OPPO");
        List<com.hongguo.api.playback.AndroidPlaybackProfile.Hardware> registeredHardware = new ArrayList<>();
        RecommendationDevice upgraded = new RecommendationDevice(storage, local, () -> now, previous -> {
            com.hongguo.api.playback.AndroidPlaybackProfile.Hardware target =
                    previous != null ? previous.hardware : local;
            registeredHardware.add(target);
            return new PlaybackDevice.Identity("901", "902", "fresh-cdid", "", "", target);
        }, null);

        // Existing saved identity is preserved with its original hardware.
        PlaybackDevice.Identity preserved = upgraded.get();
        assertEquals(ORIGINAL.deviceId, preserved.deviceId);
        assertEquals(com.hongguo.api.playback.AndroidPlaybackProfile.DEFAULT_HARDWARE, preserved.hardware);
        assertEquals(0, registeredHardware.size());

        // After forgetting the old identity, a newly registered device uses local hardware.
        upgraded.forget(preserved);
        PlaybackDevice.Identity fresh = upgraded.get();
        assertEquals("901", fresh.deviceId);
        assertEquals(local, fresh.hardware);
        assertEquals(1, registeredHardware.size());
        assertEquals(local, registeredHardware.get(0));
    }
}
