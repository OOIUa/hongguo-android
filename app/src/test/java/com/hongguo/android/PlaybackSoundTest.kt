// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackSoundTest {
    private val home = HongguoUiState(defaultMuted = true,
        home = FeedState(items = listOf(DramaCard("1", "示例", "", 8, ""))))

    @Test fun openingSoundFollowsThePlayerAcrossEpisodesWithoutChangingTheStartupPreference() {
        assertTrue(home.playbackMuted)
        val playing = home.copy(sessionSoundEnabled = true, playerOpen = true, episodePosition = 1)
        assertTrue(playing.defaultMuted)
        assertFalse(playing.playbackMuted)
        assertFalse(playing.copy(episodePosition = 2).playbackMuted)
        assertTrue(playing.copy(sessionSoundEnabled = false).playbackMuted)
        assertFalse(home.copy(defaultMuted = false).playbackMuted)
    }

    @Test fun volumeUpOnlyChangesAppMuteOnAnActiveVideoScreen() {
        assertTrue(home.canUnmuteWithVolumeUp)
        assertTrue(home.copy(tab = AppTab.SEARCH, playerOpen = true).canUnmuteWithVolumeUp)
        assertFalse(home.copy(tab = AppTab.SETTINGS).canUnmuteWithVolumeUp)
        assertFalse(home.copy(home = FeedState()).canUnmuteWithVolumeUp)
        assertFalse(home.copy(selectedCard = home.home.items.first()).canUnmuteWithVolumeUp)
        assertFalse(home.copy(sessionSoundEnabled = true).canUnmuteWithVolumeUp)
    }
}
