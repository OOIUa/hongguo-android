package com.hongguo.android

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LoadAheadTest {
    private val ready = FeedState(items = listOf(DramaCard("1", "剧", "", 1, "")), hasMore = true, loaded = true)

    @Test fun loadsOnlyWithinTheReadAheadDistance() {
        assertTrue(shouldLoadAhead(ready, LoadAheadItems))
        assertTrue(shouldLoadAhead(ready, 0))
        assertFalse(shouldLoadAhead(ready, LoadAheadItems + 1))
    }

    @Test fun doesNotRequestWhileBusyFinishedEmptyOrFailed() {
        assertFalse(shouldLoadAhead(ready.copy(loadingMore = true), 0))
        assertFalse(shouldLoadAhead(ready.copy(loading = true), 0))
        assertFalse(shouldLoadAhead(ready.copy(hasMore = false), 0))
        assertFalse(shouldLoadAhead(ready.copy(items = emptyList()), 0))
        assertFalse("a failed page waits for the retry button", shouldLoadAhead(ready.copy(error = "失败"), 0))
    }
}
