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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HomeStartupPaginationTest {
    @get:Rule val temp = TemporaryFolder(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir)

    @Test fun cachedCardCannotTriggerPaginationOrAnotherInitialLoad() = runBlocking {
        val target = InstrumentationRegistry.getInstrumentation().targetContext
        // Use an empty account store and a private recommendation cache so the test cannot change a real feed.
        val files = temp.newFolder()
        val context = object : ContextWrapper(target) {
            override fun getApplicationContext(): Context = this
            override fun getFilesDir(): File = files
            override fun getNoBackupFilesDir(): File = files
        }
        val app = Instrumentation.newApplication(HongguoApplication::class.java, context) as HongguoApplication
        val card = DramaCard("7300000000000000011", "启动首卡", "", 4, "")
        val history = RecommendationHistory(files.resolve("recommendations"))
        history.rememberHomeCards("anonymous", listOf(card))
        withContext(Dispatchers.Main.immediate) {
            val model = HongguoViewModel(app)
            try {
                val first = withTimeout(10_000L) { model.state.first { it.home.items.isNotEmpty() }.home }
                assertEquals(listOf(card), first.items)
                assertTrue(first.loading)
                assertFalse(first.hasMore)
                model.loadMoreHome()
                model.selectTab(AppTab.MINE)
                model.selectTab(AppTab.HOME)
                model.selectHomeFeed(HomeFeed.GUESS)
                assertEquals(first, model.state.value.home)
            } finally {
                model.viewModelScope.cancel()
            }
        }
    }
}
