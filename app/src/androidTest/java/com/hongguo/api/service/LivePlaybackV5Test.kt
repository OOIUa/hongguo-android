// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.api.service

import android.os.SystemClock
import android.view.SurfaceView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.media3.common.Player
import androidx.media3.common.PlaybackException
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.ActivityTestRule
import com.hongguo.android.DramaRepository
import com.hongguo.android.PlaybackProbeActivity
import com.hongguo.android.PreparedVideo
import com.hongguo.android.videoSourceHandleFor
import com.hongguo.api.playback.AndroidPlaybackProfile
import com.hongguo.api.playback.UpstreamVideoTab
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Explicit anonymous live acceptance: production stream, range decryptor and Media3 renderer. */
@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class LivePlaybackV5Test {
    @get:Rule val activity = ActivityTestRule(PlaybackProbeActivity::class.java)

    @Test fun realEpisodesRenderSeekAndContinue() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("playbackLiveProbe") == "true")
        // The reported ByteVC2-only title, both opening episodes; plus a separate previously working title.
        render(listOf("7703065456646556696", "7703065456650767384", "7674087321058167832"))
    }

    @Test fun nativePlaybackOnPublicOpeningEpisodes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("playbackLiveProbe") == "true")
        // 铁血信使 1、2 集。不给官网备用线路传剧号，也不读整集缓存。
        render(listOf("7696085244503411774", "7696085113104239678"))
    }

    @Test fun upstreamTabBuildsOffline() {
        assumeTrue(android.os.Build.VERSION.SDK_INT >= 28)
        val request = UpstreamVideoTab.request("1234", "123456789", "987654321", "00000000-0000-4000-8000-000000000000",
            System.nanoTime() + TimeUnit.SECONDS.toNanos(5))
        assertNotNull("Bundled batch builder unavailable", request)
    }

    /** No model fallback or application cache. Both samples share one anonymous session. */
    @Test fun upstreamTabOnlyRenders() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("upstreamTabProbe") == "--live")
        val previous = androidx.media3.common.util.Log.getLogLevel()
        androidx.media3.common.util.Log.setLogLevel(androidx.media3.common.util.Log.LOG_LEVEL_OFF)
        var stage = "stage=registration"
        var emptyResponses = 0
        try {
            val identity = PlaybackDevice.freshWithHardware(AndroidPlaybackProfile.currentHardware())
            // 铁血信使 1、万妖图录传第九季 46。
            for ((index, id) in listOf("7696085244503411774", "7663320678182947865").withIndex()) {
                val label = "source=upstreamTab sample=${index + 1}"
                stage = "$label stage=model"
                val started = SystemClock.elapsedRealtime()
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(AppSource.PLAYBACK_BUDGET_MS)
                val track = try {
                    AppSource.fetchUpstreamTabV5(id, "best", identity, deadline)
                } catch (_: AppSource.EmptyPlaybackResponseException) {
                    android.util.Log.i("PlaybackQA", "$label empty=true elapsedMs=${SystemClock.elapsedRealtime() - started}")
                    emptyResponses++
                    continue
                }
                if (track == null) {
                    stage = "$label stage=builder"
                    throw IllegalStateException()
                }
                android.util.Log.i("PlaybackQA", "$label model=ok elapsedMs=${SystemClock.elapsedRealtime() - started}")
                stage = "$label stage=render"
                render(listOf(id), suppliedTrack = track, suppliedLabel = label)
            }
        } catch (error: Throwable) {
            val rejected = generateSequence(error) { it.cause }.take(6).any { it is AppSource.PlaybackRejectedException }
            val kind = if (rejected) "rejected" else error.javaClass.simpleName
            android.util.Log.i("PlaybackQA", "$stage error=$kind")
            throw AssertionError("$stage error=$kind")
        } finally {
            androidx.media3.common.util.Log.setLogLevel(previous)
        }
        assertEquals("Empty upstream responses", 0, emptyResponses)
    }

    /** Only this model route may supply the episode. Report stages, never the request or media URL. */
    @Test fun preloadOnlyRenders() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue(args.getString("playbackLiveProbe") == "true" && args.getString("preloadLiveProbe") == "true")
        val episode = args.getString("preloadEpisodeId") ?: "7696085244503411774"
        require(episode.matches(Regex("[1-9][0-9]{0,29}")))
        val started = SystemClock.elapsedRealtime()
        val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(AppSource.PLAYBACK_BUDGET_MS)
        var stage = "registration"
        try {
            val identity = PlaybackDevice.freshWithHardware(AndroidPlaybackProfile.currentHardware())
            stage = "model"
            val track = AppSource.fetchPreloadV5(episode, "best", identity, deadline)
            android.util.Log.i("PlaybackQA", "source=preload model=ok elapsedMs=${SystemClock.elapsedRealtime() - started}")
            stage = "render"
            render(listOf(episode), suppliedTrack = track, suppliedLabel = "source=preload")
        } catch (error: Exception) {
            throw AssertionError("source=preload stage=$stage error=${error.javaClass.simpleName}")
        }
    }

    /** Both reports require a full creator catalogue and a typed child, not a share-page preview. */
    @Test fun creatorAlbumOpeningEpisodes() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("albumProbe") == "--live")
        val samples = listOf("被裁掉的女孩 第二季" to "7683497947308231704", "我想当只普通狼" to "7716889263073135641")
        val repository = DramaRepository()
        for ((query, parent) in samples) {
            var stage = "search"
            try {
                val detail = runBlocking {
                    val card = repository.search(query, 0).items.single { it.id == parent }
                    stage = "detail"
                    repository.details(card)
                }
                assertEquals(parent, detail.id)
                assertTrue(detail.episodes.size > 1)
                assertTrue(detail.episodes.all { it.albumId == parent && it.id != parent })
                assertEquals((1..detail.episodes.size).toList(), detail.episodes.map { it.index })
                val child = detail.episodes.first()
                stage = "source"
                val track = child.fetchTrack(detail.id, "best")
                stage = "render"
                val label = "album=$parent count=${detail.episodes.size} quality=${track.definition}"
                render(listOf(child.id), suppliedTrack = track, suppliedLabel = label, videoOnly = true)
            } catch (error: Exception) {
                throw AssertionError("album=$parent stage=$stage error=${error.javaClass.simpleName}")
            }
        }
    }

    @Test fun issue40ReportedEpisodeAndNext() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("playbackLiveProbe") == "true")
        val detail = runBlocking {
            val repository = DramaRepository()
            val card = repository.search("万妖图录传第九季", 0).items.first {
                it.title.contains("万妖图录") && (it.title.contains("第九季") || it.title.contains("第9季"))
            }
            repository.details(card)
        }
        val args = InstrumentationRegistry.getArguments()
        val first = if (args.getString("playbackFromPrevious") == "true") 45 else 46
        val episodes = (first..47).map { index -> detail.episodes.single { it.index == index }.id }
        val throughEnd = if (args.getString("playbackThroughEnd") == "true") episodes[46 - first] else null
        android.util.Log.i("PlaybackQA", "${detail.title} count=${detail.episodes.size} episodes=$first..47")
        render(episodes, "1080p", detail.id, throughEnd)
    }

    private fun render(ids: List<String>, quality: String = "best", seriesId: String? = null, throughEnd: String? = null,
                       suppliedTrack: Stream.VideoTrack? = null, suppliedLabel: String? = null, videoOnly: Boolean = false) {
        require(suppliedTrack == null || ids.size == 1)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        for (id in ids) {
            val track = suppliedTrack ?: AppSource.fetch(id, quality, seriesId)
            assertNull("Only the website fallback resolved", track.publicDurationSeconds)
            val session = ProgressiveMedia.open(track, null)
            val source = videoSourceHandleFor(PreparedVideo(id, "", 1, session))
            val first = CountDownLatch(1)
            val ended = CountDownLatch(1)
            val failure = AtomicReference<PlaybackException?>()
            lateinit var player: ExoPlayer
            lateinit var surface: SurfaceView
            try {
                instrumentation.runOnMainSync {
                    surface = SurfaceView(activity.activity)
                    (activity.activity.window.decorView as ViewGroup).addView(surface, FrameLayout.LayoutParams(360,640))
                    player = ExoPlayer.Builder(activity.activity).build()
                    if (videoOnly) {
                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_AUDIO, true).build()
                    }
                    player.volume = 0f
                    player.setVideoSurfaceView(surface)
                    player.addListener(object : Player.Listener {
                        override fun onRenderedFirstFrame() { first.countDown() }
                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) ended.countDown()
                        }
                        override fun onPlayerError(error: PlaybackException) {
                            failure.set(error)
                            first.countDown()
                            ended.countDown()
                        }
                    })
                    player.setMediaSource(source.mediaSource); player.prepare(); player.playWhenReady = true
                }
                assertTrue("Real first frame did not arrive", first.await(45, TimeUnit.SECONDS))
                assertNull("Decoder error code=${failure.get()?.errorCode}", failure.get())
                fun awaitPosition(minimum: Long) {
                    val deadline = SystemClock.elapsedRealtime() + 20000
                    while (SystemClock.elapsedRealtime() < deadline) {
                        var position = 0L
                        instrumentation.runOnMainSync { position = player.currentPosition }
                        if (position >= minimum) return
                        assertNull("Decoder error", failure.get()); SystemClock.sleep(200)
                    }
                    fail("Real playback did not advance")
                }
                awaitPosition(3000)
                if (id == throughEnd) {
                    var duration = 0L
                    instrumentation.runOnMainSync { duration = player.duration }
                    assertTrue("No episode duration", duration > 0)
                    android.util.Log.i("PlaybackQA", "episode=$id full_play durationMs=$duration")
                    assertTrue("Episode did not finish", ended.await(duration + 30000, TimeUnit.MILLISECONDS))
                    assertNull("Full playback failed", failure.get())
                    instrumentation.runOnMainSync {
                        assertEquals(Player.STATE_ENDED, player.playbackState)
                        android.util.Log.i("PlaybackQA", "episode=$id ended positionMs=${player.currentPosition} " +
                            "frames=${player.videoDecoderCounters?.renderedOutputBufferCount}")
                    }
                }
                instrumentation.runOnMainSync { player.seekTo(15000) }
                awaitPosition(18000)
                instrumentation.runOnMainSync { player.pause() }
                SystemClock.sleep(300)
                instrumentation.runOnMainSync { assertFalse(player.isPlaying); player.play() }
                awaitPosition(19000)
                instrumentation.runOnMainSync {
                    val size = player.videoSize
                    assertTrue("No video size", size.width > 0 && size.height > 0)
                    val label = suppliedLabel ?: "episode=$id quality=${track.definition}"
                    android.util.Log.i("PlaybackQA", "$label " +
                        "size=${size.width}x${size.height} frames=${player.videoDecoderCounters?.renderedOutputBufferCount} " +
                        "audioBuffers=${player.audioDecoderCounters?.renderedOutputBufferCount} " +
                        "first_frame=true seek=true resume=true positionMs=${player.currentPosition}")
                }
            } finally {
                instrumentation.runOnMainSync { player.release(); (surface.parent as? ViewGroup)?.removeView(surface) }
                source.cancelActiveReads(); session.close()
            }
        }
    }
}
