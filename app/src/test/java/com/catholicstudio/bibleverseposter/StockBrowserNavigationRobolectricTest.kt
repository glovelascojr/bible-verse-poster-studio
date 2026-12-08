package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class StockBrowserNavigationRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `navigating from Background Themes to Stock Browser preserves offline themes and back navigation`() {
        composeTestRule.waitForIdle()

        // Navigate to Background Themes via bottom nav
        composeTestRule.onNodeWithTag("nav_themes").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Background Themes").assertIsDisplayed()

        // Confirm offline Browse Free Stock Photos entry button exists alongside offline backgrounds
        composeTestRule.onNodeWithTag("themes_grid")
            .performScrollToNode(hasTestTag("themes_browse_stock_button"))
        composeTestRule.onNodeWithTag("themes_browse_stock_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        // Confirm Stock Browser opens with real NotConfigured statuses and helpful setup state
        composeTestRule.onNodeWithTag("stock_results_grid").assertIsDisplayed()
        composeTestRule.onNodeWithText("Stock Photo Browser").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_not_configured_card"))
        composeTestRule.onNodeWithTag("stock_not_configured_card").assertIsDisplayed()

        // Navigate back via back button and verify offline themes & 36 backgrounds remain intact
        composeTestRule.onNodeWithTag("stock_results_grid")
            .performScrollToNode(hasTestTag("stock_back_button"))
        composeTestRule.onNodeWithTag("stock_back_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithText("Background Themes").assertIsDisplayed()
        composeTestRule.onNodeWithTag("themes_grid")
            .performScrollToNode(hasTestTag("themes_chip_row"))
        composeTestRule.onNodeWithTag("themes_chip_row")
            .performScrollToNode(hasTestTag("themes_filter_sacred_art"))
        composeTestRule.onNodeWithTag("themes_filter_sacred_art").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("themes_grid")
            .performScrollToNode(hasTestTag("themes_select_button_sacred_cathedral_rose"))
        composeTestRule.onNodeWithText("Cathedral Rose").assertIsDisplayed()
    }
}
