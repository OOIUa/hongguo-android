package com.hongguo.android

import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.pm.PackageManager
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.api.core.Safeguards
import com.hongguo.api.util.Config
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class BackgroundAutoAdvanceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    @Test @SdkSuppress(minSdkVersion = 26)
    fun resumingFromPictureInPictureActionKeepsNextEpisodePlaying() {
        val context = instrumentation.targetContext
        assumeTrue(context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
        withPlayback(autoPlayNext = true, preloadNext = true) { scenario, model, player ->
            lateinit var activity: MainActivity
            scenario.onActivity {
                activity = it
                model.setBackgroundPlayback(false)
                val video = requireNotNull(model.state.value.video)
                model.onFirstFrame(video.episodeId, video.requestId)
            }
            val queued = awaitQueuedEpisode(model, player)
            try {
                scenario.onActivity { it.enterPictureInPictureMode(PictureInPictureParams.Builder().build()) }
                await("Player did not enter PiP") { activity.isInPictureInPictureMode }
                // Simulate an interruption outside the app controls, then send the real PiP Play action.
                instrumentation.runOnMainSync { player.pause() }
                await("PiP did not pause") { !player.playWhenReady && !player.isPlaying }
                val action = Intent("com.hongguo.android.action.PIP_TOGGLE").setPackage(context.packageName)
                requireNotNull(PendingIntent.getBroadcast(context, 0, action,
                    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE)).send()
                await("Could not resume from PiP") { player.isPlaying }
                seekToEnd(player, expectedMediaItems = 2)
                awaitNextEpisode(model, player, nextPosition = 1, expectedRequestId = queued)
                instrumentation.runOnMainSync { assertTrue(activity.isInPictureInPictureMode) }
            } finally {
                shell("am start --activity-reorder-to-front -n ${activity.componentName.flattenToShortString()}")
                await("Activity did not exit PiP") { !activity.isInPictureInPictureMode }
            }
        }
    }

    @Test fun leavingForHomePlaysTwoNextEpisodesWithoutPreloading() {
        withPlayback(autoPlayNext = true) { scenario, model, player ->
            awaitPlaybackNotification(episode = 1)
            whileOnHome(scenario) {
                for (nextPosition in 1..2) {
                    seekToEnd(player)
                    awaitNextEpisode(model, player, nextPosition)
                    awaitPlaybackNotification(episode = nextPosition + 1)
                    assertEquals(Lifecycle.State.CREATED, scenario.state)
                }
            }

            scenario.onActivity { activity ->
                val requestId = requireNotNull(model.state.value.video).requestId.toString()
                assertSame(player, findPlayer(activity.window.decorView, requestId))
            }
        }
    }

    @Test fun stoppedPlayerKeepsSpeedLockForNextEpisodeAndResetsItForNewSeries() {
        withPlayback(autoPlayNext = true) { scenario, model, player ->
            val original = model.state.value
            val series = requireNotNull(original.detail)
            // Reuse the third local audio file as the first episode of a different series.
            val next = DramaCard(System.nanoTime().toULong().toString(), "后台换剧回归", "", 1, "")
            val nextVideoId = series.episodes.last().id
            Safeguards.cacheSet(Safeguards.cacheKey("episodes", next.id), mapOf(
                "meta" to mapOf("title" to next.title),
                "episodes" to listOf(mapOf("vid" to nextVideoId, "index" to 1, "title" to "第 1 集")),
            ), 120)
            try {
                scenario.onActivity {
                    val video = requireNotNull(model.state.value.video)
                    model.onFirstFrame(video.episodeId, video.requestId)
                    model.setPlaybackSpeed(1.25f)
                    model.togglePlaybackSpeedLock(video.requestId)
                }
                await("Speed lock did not reach the player") { player.playbackParameters.speed == 2f }
                whileOnHome(scenario) {
                    seekToEnd(player)
                    awaitNextEpisode(model, player, nextPosition = 1)
                    instrumentation.runOnMainSync {
                        assertEquals(2f, model.state.value.effectivePlaybackSpeed, .001f)
                        assertEquals(2f, player.playbackParameters.speed, .001f)
                        // The same path is used when auto-play opens the next season.
                        model.playDrama(next)
                    }
                    await("The new series inherited the old series' speed lock") {
                        val state = model.state.value
                        val video = state.video ?: return@await false
                        state.detail?.id == next.id && video.episodeId == nextVideoId &&
                            player.currentMediaItem?.mediaId == video.requestId.toString() &&
                            state.sessionPlaybackSpeed == null && player.isPlaying && player.playbackParameters.speed == 1.25f
                    }
                    assertEquals(Lifecycle.State.CREATED, scenario.state)
                }
            } finally {
                instrumentation.runOnMainSync {
                    model.setPlaybackSpeed(original.playbackSpeed)
                    model.removeHistory(series.id)
                    model.removeHistory(next.id)
                }
            }
        }
    }

    @Test fun stoppedActivityFinishesCurrentEpisodeWhenAutoAdvanceIsOff() {
        withPlayback(autoPlayNext = false) { scenario, model, player ->
            whileOnHome(scenario) {
                seekToEnd(player)
                await("The current episode did not finish while the Activity was stopped") {
                    player.playbackState == Player.STATE_ENDED
                }
                assertEquals(Lifecycle.State.CREATED, scenario.state)
                assertEquals(0, model.state.value.episodePosition)
            }
        }
    }

    @Test fun stoppingAfterThisEpisodeStillOverridesAutoAdvanceInBackground() {
        withPlayback(autoPlayNext = true) { scenario, model, player ->
            scenario.onActivity { model.setSleepTimerEndOfEpisode() }
            whileOnHome(scenario) {
                seekToEnd(player)
                await("The end-of-episode timer did not pause playback") {
                    player.playbackState == Player.STATE_ENDED && !player.playWhenReady
                }
                assertEquals(0, model.state.value.episodePosition)
            }
        }
    }

    @Test fun screenSleepKeepsPlayingIntoTheNextEpisode() {
        withPlayback(autoPlayNext = true) { scenario, model, player ->
            val context = instrumentation.targetContext
            val power = requireNotNull(context.getSystemService(PowerManager::class.java))
            val keyguard = requireNotNull(context.getSystemService(KeyguardManager::class.java))
            val wasLocked = keyguard.isKeyguardLocked
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }

            try {
                shell("input keyevent ${KeyEvent.KEYCODE_SLEEP}")
                await("The screen did not sleep and stop the Activity") {
                    !power.isInteractive && activity.lifecycle.currentState == Lifecycle.State.CREATED
                }
                seekToEnd(player)
                awaitNextEpisode(model, player, nextPosition = 1)
                assertFalse("Playback advanced only after the screen woke", power.isInteractive)
                assertEquals(Lifecycle.State.CREATED, scenario.state)
            } finally {
                shell("input keyevent ${KeyEvent.KEYCODE_WAKEUP}")
                await("The screen did not wake after playback verification") { power.isInteractive }
                if (!wasLocked) shell("wm dismiss-keyguard")
            }
        }
    }

    @Test fun manualSwipeReusesThePreloadWithoutEnablingAutoplay() {
        withPlayback(autoPlayNext = false, preloadNext = true) { scenario, model, player ->
            scenario.onActivity {
                val video = requireNotNull(model.state.value.video)
                model.onFirstFrame(video.episodeId, video.requestId)
                model.onPlaybackBuffered(video.episodeId, video.requestId, 6_000L)
            }
            await("Manual playback did not prepare the next episode") {
                model.state.value.queuedNextVideo != null
            }
            scenario.onActivity {
                val target = requireNotNull(model.state.value.queuedNextVideo)
                assertEquals(1, player.mediaItemCount)
                model.nextEpisode()
                assertEquals(target.requestId, model.state.value.video?.requestId)
                assertFalse(model.state.value.preparing)
                assertFalse(model.state.value.autoPlayNext)
            }
            await("The manually selected source did not start") {
                player.currentMediaItem?.mediaId == model.state.value.video?.requestId.toString() && player.isPlaying
            }
            seekToEnd(player)
            await("Playback continued despite autoplay being disabled") { player.playbackState == Player.STATE_ENDED }
            assertEquals(1, model.state.value.episodePosition)
        }
    }

    @Test fun queuedEpisodePlaysAndTheFollowingEpisodePreloadsWhileStopped() {
        withPlayback(autoPlayNext = true, preloadNext = true) { scenario, model, player ->
            instrumentation.runOnMainSync {
                val video = requireNotNull(model.state.value.video)
                // The cached WAV exercises the player without a video frame to report to the view model.
                model.onFirstFrame(video.episodeId, video.requestId)
            }
            val secondRequestId = awaitQueuedEpisode(model, player)

            whileOnHome(scenario) {
                seekToEnd(player, expectedMediaItems = 2)
                awaitNextEpisode(model, player, nextPosition = 1, expectedRequestId = secondRequestId)
                val thirdRequestId = awaitQueuedEpisode(model, player)

                seekToEnd(player, expectedMediaItems = 2)
                awaitNextEpisode(model, player, nextPosition = 2, expectedRequestId = thirdRequestId)
                assertEquals(Lifecycle.State.CREATED, scenario.state)
            }
        }
    }

    private fun withPlayback(
        autoPlayNext: Boolean,
        preloadNext: Boolean = false,
        verify: (ActivityScenario<MainActivity>, HongguoViewModel, Player) -> Unit,
    ) {
        val fixtureId = System.nanoTime().toULong().toString()
        val episodes = (1..3).map { Episode("$fixtureId$it", it, "第 $it 集") }
        val card = DramaCard("offline-$fixtureId", "后台连播回归", "", episodes.size, "")
        val detail = DramaDetail(card.id, card.title, "", "", episodes)
        val cache = File(requireNotNull(Config.str("runtime.data_dir", null)), "stream-cache")
        cache.mkdirs()

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            lateinit var model: HongguoViewModel
            lateinit var previous: HongguoUiState
            scenario.onActivity {
                activity = it
                model = ViewModelProvider(it)[HongguoViewModel::class.java]
                previous = model.state.value
            }
            val cacheQuality = previous.playbackQuality.ifEmpty { "best" }.let {
                if (it == "best") "best.resolution" else "$it.exact"
            }
            val sources = episodes.map { File(cache, "${it.id}_$cacheQuality.play.mp4") }

            try {
                // The normal playback repository finds these files in its cache before requesting a source.
                sources.forEach(::writeSilentAudio)
                scenario.onActivity {
                    model.setBackgroundPlayback(true)
                    model.setAutoPlayNext(autoPlayNext)
                    model.setPreloadNext(preloadNext)
                    model.playFromPreview(card, episodes.first(), 0L, preloadedDetail = detail)
                }

                lateinit var player: Player
                await("The first cached episode did not start") {
                    val requestId = model.state.value.video?.requestId ?: return@await false
                    val attached = findPlayer(activity.window.decorView, requestId.toString()) ?: return@await false
                    if (!attached.isPlaying) return@await false
                    player = attached
                    true
                }
                verify(scenario, model, player)
            } finally {
                instrumentation.runOnMainSync {
                    model.closePlayer()
                    model.setBackgroundPlayback(previous.backgroundPlayback)
                    model.setAutoPlayNext(previous.autoPlayNext)
                    model.setPreloadNext(previous.preloadNext)
                }
                sources.forEach { it.delete() }
            }
        }
    }

    private fun seekToEnd(player: Player, expectedMediaItems: Int = 1) {
        instrumentation.runOnMainSync {
            assertEquals(expectedMediaItems, player.mediaItemCount)
            player.seekTo(player.duration - 600)
        }
    }

    private fun awaitNextEpisode(
        model: HongguoViewModel,
        player: Player,
        nextPosition: Int,
        expectedRequestId: Long? = null,
    ) = await("Episode ${nextPosition + 1} did not start outside the full-screen player") {
        val state = model.state.value
        val video = state.video ?: return@await false
        state.episodePosition == nextPosition && state.lastTransitionAutomatic &&
            (expectedRequestId == null || video.requestId == expectedRequestId) &&
            player.currentMediaItem?.mediaId == video.requestId.toString() &&
            player.isPlaying && player.currentPosition > 200
    }

    private fun awaitQueuedEpisode(model: HongguoViewModel, player: Player): Long {
        var requestId: Long? = null
        await("The preloaded episode was not added to the player queue") {
            val queued = model.state.value.queuedNextVideo ?: return@await false
            if (player.mediaItemCount != 2 || player.getMediaItemAt(1).mediaId != queued.requestId.toString()) {
                return@await false
            }
            requestId = queued.requestId
            true
        }
        return requireNotNull(requestId)
    }

    private fun awaitPlaybackNotification(episode: Int) {
        val manager = requireNotNull(instrumentation.targetContext.getSystemService(NotificationManager::class.java))
        await("The background playback notification did not show episode $episode") {
            manager.activeNotifications.any {
                it.notification.channelId == "hongguo_background_playback" &&
                    it.notification.extras.getCharSequence(Notification.EXTRA_TEXT) == "第 $episode 集 / 共 3 集"
            }
        }
    }

    private fun whileOnHome(scenario: ActivityScenario<MainActivity>, verify: () -> Unit) {
        lateinit var activity: MainActivity
        scenario.onActivity { activity = it }
        try {
            shell("input keyevent ${KeyEvent.KEYCODE_HOME}")
            await("The Home key did not stop the Activity") { activity.lifecycle.currentState == Lifecycle.State.CREATED }
            verify()
        } finally {
            shell("am start --activity-reorder-to-front -n ${activity.componentName.flattenToShortString()}")
            await("The original Activity did not return to the foreground") {
                activity.lifecycle.currentState == Lifecycle.State.RESUMED
            }
        }
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use {
            it.readBytes()
        }
    }

    private fun await(failure: String, predicate: () -> Boolean) {
        val deadline = SystemClock.elapsedRealtime() + 10_000
        do {
            var ready = false
            instrumentation.runOnMainSync { ready = predicate() }
            if (ready) return
            SystemClock.sleep(40)
        } while (SystemClock.elapsedRealtime() < deadline)
        fail(failure)
    }

    private fun findPlayer(view: View, requestId: String): Player? {
        if (view is PlayerView) return view.player?.takeIf { it.currentMediaItem?.mediaId == requestId }
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findPlayer(view.getChildAt(index), requestId)?.let { return it }
            }
        }
        return null
    }

    private fun writeSilentAudio(file: File) {
        val sampleRate = 8_000
        val dataBytes = sampleRate * 2 * 30
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray())
            putInt(36 + dataBytes)
            put("WAVEfmt ".toByteArray())
            putInt(16)
            putShort(1)
            putShort(1)
            putInt(sampleRate)
            putInt(sampleRate * 2)
            putShort(2)
            putShort(16)
            put("data".toByteArray())
            putInt(dataBytes)
        }
        RandomAccessFile(file, "rw").use {
            it.write(header.array())
            it.setLength(44L + dataBytes)
        }
    }
}
