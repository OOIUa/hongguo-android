// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.hongguo.account.protocol.GuessBatch
import com.hongguo.account.protocol.GuessCard
import com.hongguo.account.protocol.GuessCursor
import com.hongguo.account.protocol.GuessTab
import com.hongguo.account.protocol.Series
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeChannelRefreshTest {
    @get:Rule val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    private fun application(files: File = temp.newFolder()): HongguoApplication {
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
            override fun getNoBackupFilesDir(): File = files
        }
        return Instrumentation.newApplication(HongguoApplication::class.java, context) as HongguoApplication
    }

    private fun batch(cursor: GuessCursor, start: Int): GuessBatch {
        cursor.session = "session-${cursor.tab}"
        cursor.offset += 6
        val cards = (start until start + 6).map { GuessCard(Series(it.toString(), "剧$it"), 10) }
        return GuessBatch(cards, cursor.session, served = cards.size)
    }

    private suspend fun HongguoViewModel.readyPage(): FeedState = withTimeout(10_000L) {
        state.first { it.home.loaded && !it.home.loading && !it.home.loadingMore }.home.also {
            assertNull(it.error)
            assertTrue(it.items.isNotEmpty())
        }
    }

    @Test fun returningRestoresEachListAndContinuesItsCursorWithoutRefreshing() = runBlocking {
        withContext(Dispatchers.Main.immediate) {
            val calls = mutableListOf<Pair<GuessTab, Int>>()
            val model = HongguoViewModel(application(), null) { _, cursor ->
                calls += cursor.tab to cursor.offset
                batch(cursor, calls.size * 10)
            }
            try {
                val guess = model.readyPage()
                model.selectHomeFeed(HomeFeed.LIVE_ACTION)
                model.readyPage()
                model.loadMoreHome()
                val live = model.readyPage()
                assertEquals(12, live.items.size)
                model.selectHomeFeed(HomeFeed.COMIC)
                val comic = model.readyPage()
                model.selectHomeFeed(HomeFeed.GUESS)
                assertSame(guess, model.state.value.home)
                model.selectHomeFeed(HomeFeed.COMIC)
                assertSame(comic, model.state.value.home)
                model.selectHomeFeed(HomeFeed.LIVE_ACTION)
                assertSame(live, model.state.value.home)
                assertEquals(4, calls.size)
                model.loadMoreHome()
                val more = model.readyPage()
                assertEquals(live.items, more.items.take(12))
                assertEquals(18, more.items.size)
                assertEquals(GuessTab.LIVE_ACTION to 12, calls.last())
                model.refreshHome()
                val fresh = model.readyPage()
                assertEquals(GuessTab.LIVE_ACTION to 0, calls.last())
                assertTrue(fresh.items.none { it in more.items })
                model.selectHomeFeed(HomeFeed.GUESS)
                assertSame(guess, model.state.value.home)
                assertEquals(6, calls.size)
            } finally {
                model.viewModelScope.cancel()
            }
        }
    }

    @Test fun switchingDuringFirstLoadAndPaginationKeepsOnlyOneRequestPerChannel() = runBlocking {
        withContext(Dispatchers.Main.immediate) {
            val entered = CompletableDeferred<Unit>()
            val finish = CompletableDeferred<Unit>()
            val appending = CompletableDeferred<Unit>()
            val finishAppend = CompletableDeferred<Unit>()
            var calls = 0
            val model = HongguoViewModel(application(), null) { _, cursor ->
                val start = ++calls * 10
                if (cursor.tab == GuessTab.RECOMMEND) {
                    if (cursor.offset == 0) {
                        entered.complete(Unit)
                        finish.await()
                    } else {
                        appending.complete(Unit)
                        finishAppend.await()
                    }
                }
                batch(cursor, start)
            }
            try {
                withTimeout(10_000L) { entered.await() }
                model.selectHomeFeed(HomeFeed.COMIC)
                val comic = model.readyPage()
                model.selectHomeFeed(HomeFeed.GUESS)
                assertTrue(model.state.value.home.loading)
                finish.complete(Unit)
                val first = model.readyPage()
                assertEquals("10", first.items.first().id)
                model.loadMoreHome()
                withTimeout(10_000L) { appending.await() }
                model.selectHomeFeed(HomeFeed.COMIC)
                finishAppend.complete(Unit)
                model.selectHomeFeed(HomeFeed.LIVE_ACTION)
                model.readyPage()
                model.selectHomeFeed(HomeFeed.COMIC)
                assertSame(comic, model.state.value.home)
                model.selectHomeFeed(HomeFeed.GUESS)
                val more = model.readyPage()
                assertEquals(first.items, more.items.take(6))
                assertEquals(12, more.items.size)
                assertEquals(4, calls)
            } finally {
                model.viewModelScope.cancel()
            }
        }
    }

    @Test fun freshFirstPagesSurviveRefreshChannelSwitchAndRecreation() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val files = temp.newFolder()
        val feeds = listOf(HomeFeed.LIVE_ACTION, HomeFeed.COMIC)
        val seen = feeds.associateWith { mutableSetOf<String>() }

        suspend fun HongguoViewModel.checkPage(feed: HomeFeed, step: String) {
            val page = withTimeout(45_000L) {
                state.first { it.homeFeed == feed && it.home.loaded && !it.home.loading }.home
            }
            val label = "$feed $step"
            assertNull(label, page.error)
            assertTrue("$label did not use the single-column feed", activeSingleColumn(feed))
            val ids = page.items.map { it.id }
            assertTrue("$label returned no cards", ids.isNotEmpty())
            assertEquals("$label duplicates within page", ids.size, ids.toSet().size)
            val history = seen.getValue(feed)
            assertEquals("$label repeated series", emptySet<String>(), ids.intersect(history))
            history.addAll(ids)
        }

        suspend fun withFreshModel(block: suspend HongguoViewModel.() -> Unit) = withContext(Dispatchers.Main.immediate) {
            val model = HongguoViewModel(application(files))
            try {
                model.block()
            } finally {
                model.viewModelScope.cancel()
            }
        }

        withFreshModel {
            val refreshed = mutableMapOf<HomeFeed, FeedState>()
            for (feed in feeds) {
                selectHomeFeed(feed)
                checkPage(feed, "initial")
                refreshHome()
                checkPage(feed, "refresh")
                refreshed[feed] = state.value.home
            }
            for (feed in feeds) {
                selectHomeFeed(feed)
                assertSame(refreshed.getValue(feed), state.value.home)
            }
        }
        // Start again with the same temporary history directory and empty account store.
        withFreshModel {
            for (feed in feeds) {
                selectHomeFeed(feed)
                checkPage(feed, "recreated")
            }
        }
    }
}
