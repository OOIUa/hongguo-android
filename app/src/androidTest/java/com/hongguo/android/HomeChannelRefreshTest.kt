// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import android.app.Instrumentation
import android.content.Context
import android.content.ContextWrapper
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeChannelRefreshTest {
    @get:Rule val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test fun freshFirstPagesSurviveRefreshChannelSwitchAndRecreation() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("live") == "true")
        val files = temp.newFolder()
        val context = object : ContextWrapper(InstrumentationRegistry.getInstrumentation().targetContext) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
            override fun getNoBackupFilesDir(): File = files
        }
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
            val app = Instrumentation.newApplication(HongguoApplication::class.java, context)
            val model = HongguoViewModel(app)
            try {
                model.block()
            } finally {
                model.viewModelScope.cancel()
            }
        }

        withFreshModel {
            for (feed in feeds) {
                selectHomeFeed(feed)
                checkPage(feed, "initial")
                refreshHome()
                checkPage(feed, "refresh")
            }
            for (feed in feeds) {
                selectHomeFeed(feed)
                checkPage(feed, "return")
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
