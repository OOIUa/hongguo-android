package com.hongguo.api.service;

import com.hongguo.api.playback.AndroidPlaybackProfile;
import com.hongguo.api.util.Config;
import com.hongguo.api.util.Json;

import java.io.File;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import static org.junit.Assert.*;

public class PlaybackIdentityPersistenceTest {
    @Rule public final TemporaryFolder temporary = new TemporaryFolder();

    private final AtomicInteger registrations = new AtomicInteger();
    private final Stream.VideoTrack track = new Stream.VideoTrack();
    private File directory;
    private File file;

    @Before public void setUp() throws Exception {
        directory = temporary.newFolder("no-backup");
        file = new File(directory, PlaybackIdentityCache.FILE_NAME);
        Config.initialize("{}", temporary.getRoot().getPath(), "1234567890123456");
        track.url = "https://v1.qznovelvod.com/playback-identity-fixture.mp4";
        PlaybackDevice.resetForTest((url, headers, body) -> {
            int n = registrations.incrementAndGet();
            String installId = "720000000000000000" + n;
            PlaybackDevice.Reply reply = new PlaybackDevice.Reply(200,
                    "{\"device_id\":\"710000000000000000" + n + "\",\"install_id\":\""
                            + installId + "\",\"klink_egdi\":\"egdi-fixture-" + n + "\"}",
                    Arrays.asList("install_id=" + installId + "; Path=/", "ttreq=fixture-" + n + "; Path=/",
                            "sessionid=must-not-persist; Path=/"));
            return reply;
        });
        AppSource.setSinglePlaybackForTest((vid, quality, identity, deadline) -> {
            throw new AppSource.EmptyPlaybackResponseException();
        });
        AppSource.setPlaybackTabForTest((vid, identity, deadline) -> {
            throw new AppSource.EmptyPlaybackResponseException();
        });
        AppSource.setPlaybackPostForTest((body, identity, host, deadline) -> {
            throw new AppSource.EmptyPlaybackResponseException();
        });
        restart();
    }

    @After public void tearDown() {
        AppSource.setSinglePlaybackForTest(null);
        AppSource.setPlaybackTabForTest(null);
        AppSource.setPlaybackPostForTest(null);
        PlaybackDevice.resetForTest(null);
    }

    private void restart() {
        AppSource.initializePlaybackIdentityStorage(directory);
    }

    @Test public void nativeTrackProvesAndReusesTheCompleteDeviceAfterRestart() throws Exception {
        AndroidPlaybackProfile.Hardware hardware = new AndroidPlaybackProfile.Hardware("PCGM00", "OPPO", "OPPO");
        AppSource.initializePlaybackIdentityStorage(directory, hardware);
        AtomicReference<PlaybackDevice.Identity> used = new AtomicReference<>();
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("1")) assertFalse(file.exists());
            used.set(identity);
            return track;
        }, null);
        AppSource.fetch("1", "auto");
        PlaybackDevice.Identity first = used.get();
        assertTrue(file.isFile());
        assertFalse(new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).contains("must-not-persist"));
        AppSource.initializePlaybackIdentityStorage(directory, hardware);
        assertSame(track, AppSource.fetch("2", "auto"));
        PlaybackDevice.Identity restored = used.get();
        assertNotSame(first, restored);
        assertEquals(first.deviceId, restored.deviceId);
        assertEquals(first.iid, restored.iid);
        assertEquals(first.cdid, restored.cdid);
        assertEquals(first.cookie, restored.cookie);
        assertEquals(first.egdi, restored.egdi);
        assertEquals(hardware, restored.hardware);
        assertEquals(1, registrations.get());
    }

    @Test public void oldAndMismatchedHardwareCachesNeverSupplyTheNextRequest() throws Exception {
        File legacy = new File(directory, "playback-identity-v1.json");
        Files.write(legacy.toPath(), ("{\"version\":1,\"device_id\":\"11\",\"install_id\":\"22\","
                + "\"cdid\":\"legacy\",\"cookie\":\"\",\"egdi\":\"\"}").getBytes(StandardCharsets.UTF_8));
        AndroidPlaybackProfile.Hardware local = new AndroidPlaybackProfile.Hardware("PCGM00", "OPPO", "OPPO");
        AndroidPlaybackProfile.Hardware changed = new AndroidPlaybackProfile.Hardware("PCGM00", "OPPO", "Other");
        AtomicReference<PlaybackDevice.Identity> used = new AtomicReference<>();
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            used.set(identity);
            return track;
        }, null);
        AppSource.initializePlaybackIdentityStorage(directory, local);
        AppSource.fetch("1", "auto");
        assertEquals(local, used.get().hardware);
        assertEquals(1, registrations.get());
        assertNotEquals("11", used.get().deviceId);
        String first = used.get().deviceId;

        AppSource.initializePlaybackIdentityStorage(directory, changed);
        AppSource.fetch("2", "auto");
        assertEquals(changed, used.get().hardware);
        assertEquals(2, registrations.get());
        assertNotEquals(first, used.get().deviceId);
        String replacement = used.get().deviceId;

        AppSource.initializePlaybackIdentityStorage(directory, changed);
        AppSource.fetch("3", "auto");
        assertEquals(replacement, used.get().deviceId);
        assertEquals(2, registrations.get());
    }

    @Test public void explicitHttpAndBusinessRefusalClearTheSavedDevice() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) throw new AppSource.PlaybackHttpException(403);
            if (vid.equals("4")) AppSource.checkPlaybackBusinessRejection(Json.parseObject("{\"code\":1003}"));
            return track;
        }, null);
        AppSource.fetch("1", "auto");
        restart();
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("2", "auto"));
        assertEquals(1, registrations.get());
        assertFalse(file.exists());
        restart();
        AppSource.fetch("3", "auto");
        assertEquals(2, registrations.get());
        assertTrue(file.exists());
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("4", "auto"));
        assertEquals(2, registrations.get());
        assertFalse(file.exists());
    }

    @Test public void timeoutAndBackoffKeepTheSavedDevice() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) throw new SocketTimeoutException();
            if (vid.equals("3")) throw new AppSource.PlaybackRejectedException("retry later", true);
            if (vid.equals("4")) throw new UnknownHostException();
            if (vid.equals("5")) throw new InterruptedIOException();
            return track;
        }, null);
        AppSource.fetch("1", "auto");
        byte[] saved = Files.readAllBytes(file.toPath());
        assertThrows(SocketTimeoutException.class, () -> AppSource.fetch("2", "auto"));
        assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("3", "auto"));
        assertThrows(UnknownHostException.class, () -> AppSource.fetch("4", "auto"));
        assertThrows(InterruptedIOException.class, () -> AppSource.fetch("5", "auto"));
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
        restart();
        AppSource.fetch("6", "auto");
        assertEquals(1, registrations.get());
    }

    @Test public void terminalEmptyResponseRegistersAgainOnTheNextFetch() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) throw new AppSource.EmptyPlaybackResponseException();
            return track;
        }, null);
        AppSource.fetch("1", "auto");
        assertTrue(file.isFile());

        assertThrows(AppSource.EmptyPlaybackResponseException.class, () -> AppSource.fetch("2", "auto"));
        assertFalse(file.exists());
        assertEquals(1, registrations.get());

        restart();
        assertSame(track, AppSource.fetch("3", "auto"));
        assertTrue(file.isFile());
        assertEquals(2, registrations.get());
    }

    @Test public void terminalInvalidModelClearsTheSavedDeviceButNativeFallbackRecovers() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (!vid.equals("1")) AppSource.parseMobileResponse(vid, "{}");
            return track;
        }, (vid, quality, identity, deadline) -> {
            if (vid.equals("2")) return track;
            throw new AppSource.EmptyPlaybackResponseException();
        });
        AppSource.fetch("1", "auto");
        byte[] saved = Files.readAllBytes(file.toPath());
        assertSame(track, AppSource.fetch("2", "auto"));
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));

        assertThrows(IllegalStateException.class, () -> AppSource.fetch("3", "auto", "99"));
        assertFalse(file.exists());
        assertEquals(1, registrations.get());
    }

    @Test public void malformedCompatibilityResponseClearsTheSavedDevice() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) throw new AppSource.EmptyPlaybackResponseException();
            return track;
        }, null);
        AppSource.setPlaybackPostForTest((body, identity, host, deadline) -> AppSource.parsePlaybackResponse("{"));
        AppSource.fetch("1", "auto");

        assertThrows(IllegalStateException.class, () -> AppSource.fetch("2", "auto"));
        assertFalse(file.exists());
        assertEquals(1, registrations.get());
    }

    @Test public void websiteFallbackDoesNotProveANativeDevice() throws Exception {
        AppSource.setAdditionalPlaybackForTest(null, null, (series, vid, deadline) -> track);
        assertSame(track, AppSource.fetch("1", "auto", "99"));
        assertFalse(file.exists());
        assertEquals(1, registrations.get());
        restart();
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> track, null);
        AppSource.fetch("2", "auto");
        assertTrue(file.exists());
        assertEquals(2, registrations.get());
    }

    @Test public void successfulWebsiteFallbackKeepsTheAlreadySavedDevice() throws Exception {
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) throw new AppSource.EmptyPlaybackResponseException();
            return track;
        }, null);
        AppSource.setAdditionalPlaybackForTest(null, null, (series, vid, deadline) -> track);
        AppSource.fetch("1", "auto");
        byte[] saved = Files.readAllBytes(file.toPath());

        assertSame(track, AppSource.fetch("2", "auto", "99"));
        assertArrayEquals(saved, Files.readAllBytes(file.toPath()));
        assertEquals(1, registrations.get());
    }

    @Test public void corruptCacheIsReplacedOnlyAfterNewNativeSuccess() throws Exception {
        byte[] corrupt = "{malformed".getBytes(StandardCharsets.UTF_8);
        Files.write(file.toPath(), corrupt);
        assertThrows(AppSource.EmptyPlaybackResponseException.class, () -> AppSource.fetch("1", "auto"));
        assertArrayEquals(corrupt, Files.readAllBytes(file.toPath()));
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> track, null);
        AppSource.fetch("2", "auto");
        restart();
        AppSource.fetch("3", "auto");
        assertEquals(2, registrations.get());
    }

    @Test public void inaccessibleStorageDoesNotBlockPlaybackOrInMemoryReuse() throws Exception {
        File inaccessible = temporary.newFile("not-a-directory");
        AppSource.initializePlaybackIdentityStorage(inaccessible);
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> track, null);
        assertSame(track, AppSource.fetch("1", "auto"));
        assertSame(track, AppSource.fetch("2", "auto"));
        assertEquals(1, registrations.get());
    }

    @Test public void oldSuccessCannotRestoreRejectedDeviceAndOldRejectionCannotEraseItsReplacement() throws Exception {
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CountDownLatch started = new CountDownLatch(2);
        CountDownLatch finishSuccess = new CountDownLatch(1);
        CountDownLatch finishRejection = new CountDownLatch(1);
        AppSource.setCorePlaybackForTest((vid, quality, identity, deadline) -> {
            if (vid.equals("2")) {
                started.countDown();
                assertTrue(finishSuccess.await(5, TimeUnit.SECONDS));
            }
            if (vid.equals("3")) {
                started.countDown();
                assertTrue(finishRejection.await(5, TimeUnit.SECONDS));
                throw new AppSource.PlaybackRejectedException("old refusal");
            }
            if (vid.equals("4")) throw new AppSource.PlaybackRejectedException("current refusal");
            return track;
        }, null);
        try {
            AppSource.fetch("1", "auto");
            Future<Stream.VideoTrack> lateSuccess = workers.submit(() -> AppSource.fetch("2", "auto"));
            Future<?> lateFailure = workers.submit(() -> assertThrows(
                    AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("3", "auto")));
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertThrows(AppSource.PlaybackRejectedException.class, () -> AppSource.fetch("4", "auto"));
            assertFalse(file.exists());
            finishSuccess.countDown();
            assertSame(track, lateSuccess.get(5, TimeUnit.SECONDS));
            assertFalse(file.exists());
            AppSource.fetch("5", "auto");
            byte[] replacement = Files.readAllBytes(file.toPath());
            finishRejection.countDown();
            lateFailure.get(5, TimeUnit.SECONDS);
            assertArrayEquals(replacement, Files.readAllBytes(file.toPath()));
            restart();
            AppSource.fetch("6", "auto");
            assertEquals(2, registrations.get());
        } finally {
            finishSuccess.countDown();
            finishRejection.countDown();
            workers.shutdownNow();
        }
    }
}
