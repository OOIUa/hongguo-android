package com.hongguo.android

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NewDramaCalendarGenresTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun latestShowsTheActualTimeRangeAndKeepsTheFourteenDayGenreIndependent() {
        compose.runOnIdle {
            ViewModelProvider(compose.activity)[HongguoViewModel::class.java].openNewDramaCalendar()
        }
        val shortDrama = compose.onNodeWithTag("calendar_genre_short_play")
        val comicDrama = compose.onNodeWithTag("calendar_genre_comic_series")
        val aiDrama = compose.onNodeWithTag("calendar_genre_ai_series")
        val latest = compose.onNodeWithTag("calendar_tab_today")
        val recent = compose.onNodeWithTag("calendar_tab_recent_14")

        shortDrama.assertIsSelected()
        compose.onNodeWithText("今日上新").assertIsDisplayed()
        comicDrama.performClick()
        comicDrama.assertIsSelected()
        compose.onNodeWithText("近 7 天上新").assertIsDisplayed()
        compose.onNodeWithText("今日上新").assertDoesNotExist()
        aiDrama.performClick()
        aiDrama.assertIsSelected()
        compose.onNodeWithText("近 7 天上新").assertIsDisplayed()

        recent.performClick()
        shortDrama.assertIsSelected()
        comicDrama.performClick()
        latest.performClick()
        aiDrama.assertIsSelected()
        shortDrama.performClick()
        compose.onNodeWithText("今日上新").assertIsDisplayed()
        recent.performClick()
        comicDrama.assertIsSelected()
    }
}
