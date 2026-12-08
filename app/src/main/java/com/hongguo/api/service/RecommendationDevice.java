package com.hongguo.api.service;

import com.hongguo.api.playback.AndroidPlaybackProfile;

import java.io.File;
import java.io.IOException;
import java.io.InterruptedIOException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.LongSupplier;

/** Persists the recommendation identity and renews it independently of playback. */
final class RecommendationDevice {
    private static final String FILE_NAME = "recommendation-identity-v1.json";
    private static final long FOREGROUND_INTERVAL = TimeUnit.HOURS.toMillis(6);
    private static final long BACKGROUND_INTERVAL = TimeUnit.HOURS.toMillis(12);
    private static final long RETRY_INTERVAL = TimeUnit.MINUTES.toMillis(3);

    @FunctionalInterface
    interface Registrar {
        PlaybackDevice.Identity register(PlaybackDevice.Identity existing) throws IOException;
    }

    private final PlaybackIdentityCache identities;
    private final LongSupplier clock;
    private final Registrar registrar;
    private final ScheduledThreadPoolExecutor worker;
    private final ReentrantLock registration = new ReentrantLock();
    private final AtomicBoolean started = new AtomicBoolean();
    private volatile boolean foreground;
    // Accessed on the renewal worker.
    private ScheduledFuture<?> scheduled;
    private long retryAt;

    RecommendationDevice(File directory, LongSupplier clock, Registrar registrar,
            ScheduledThreadPoolExecutor worker) {
        this(directory, AndroidPlaybackProfile.DEFAULT_HARDWARE, clock, registrar, worker);
    }

    RecommendationDevice(File directory, AndroidPlaybackProfile.Hardware hardware, LongSupplier clock,
            Registrar registrar, ScheduledThreadPoolExecutor worker) {
        identities = new PlaybackIdentityCache(directory, FILE_NAME, hardware, true);
        this.clock = clock;
        this.registrar = registrar;
        this.worker = worker;
    }

    PlaybackDevice.Identity get() throws InterruptedIOException {
        PlaybackIdentityCache.Snapshot saved = identities.snapshot();
        if (saved.identity != null) {
            if (started.compareAndSet(false, true)) scheduleAsync();
            return saved.identity;
        }
        try {
            registration.lockInterruptibly();
            try {
                saved = identities.snapshot();
                if (saved.identity != null) return saved.identity;
                PlaybackDevice.Identity identity = register(saved);
                started.set(true);
                scheduleAsync();
                return identity;
            } finally {
                registration.unlock();
            }
        } catch (InterruptedException cancelled) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("推荐请求已取消");
        } catch (InterruptedIOException cancelled) {
            throw cancelled;
        } catch (IOException failure) {
            return null;
        }
    }

    void setForeground(boolean foreground) {
        if (this.foreground == foreground) return;
        this.foreground = foreground;
        if (started.get()) scheduleAsync();
    }

    void forget(PlaybackDevice.Identity rejected) {
        identities.snapshot().forget(rejected);
        scheduleAsync();
    }

    private PlaybackDevice.Identity register(PlaybackIdentityCache.Snapshot saved) throws IOException {
        PlaybackDevice.Identity registered = registrar.register(saved.identity);
        saved.register(registered, clock.getAsLong());
        return registered;
    }

    private void scheduleAsync() {
        if (worker != null) worker.execute(this::schedule);
    }

    private void schedule() {
        if (scheduled != null) scheduled.cancel(false);
        PlaybackIdentityCache.Snapshot saved = identities.snapshot();
        if (saved.identity == null) return;
        scheduled = worker.schedule(() -> {
            renewWhenDue();
            schedule();
        }, delayMillis(saved), TimeUnit.MILLISECONDS);
    }

    private long delayMillis(PlaybackIdentityCache.Snapshot saved) {
        long now = clock.getAsLong();
        long elapsed = Math.max(0, now - saved.registeredAtMillis);
        long interval = foreground ? FOREGROUND_INTERVAL : BACKGROUND_INTERVAL;
        return Math.max(Math.max(0, interval - elapsed), retryAt - now);
    }

    void renewWhenDue() {
        // The feed can keep using the saved identity while this request is in flight.
        registration.lock();
        try {
            PlaybackIdentityCache.Snapshot saved = identities.snapshot();
            if (saved.identity == null || delayMillis(saved) > 0) return;
            register(saved);
            retryAt = 0;
        } catch (AppSource.PlaybackRejectedException rejected) {
            retryAt = clock.getAsLong() + BACKGROUND_INTERVAL;
        } catch (IOException failure) {
            retryAt = clock.getAsLong() + RETRY_INTERVAL;
        } finally {
            registration.unlock();
        }
    }
}
