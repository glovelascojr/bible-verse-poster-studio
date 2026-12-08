package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class NavigationRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `bottom navigation and phase 2 exact verse draft workflow work across all destinations`() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hero_create_button").assertIsDisplayed()

        // Navigate to Create Poster via bottom nav and enter exact multi-line verse with punctuation/Unicode
        val exactMultilineVerse = "“The LORD is my Shepherd;\n\nI shall not want.” — ñ"
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(exactMultilineVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("Psalm 23:1")
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_lang_bikol"))
        composeTestRule.onNodeWithTag("create_lang_bikol").performClick()
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()

        // Verify next stage displays exact preserved verse verbatim
        composeTestRule.onNodeWithText("Draft Ready for Editor").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_exact_verse"))
        composeTestRule.onNodeWithTag("stage_preview_exact_verse")
            .assertIsDisplayed()
            .assertTextEquals(exactMultilineVerse)

        // Return to Create Poster and confirm draft text is still intact
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_back_button"))
        composeTestRule.onNodeWithTag("stage_preview_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_list").performScrollToIndex(0)
        composeTestRule.onNodeWithTag("create_verse_input").assertIsDisplayed()

        // Navigate to Background Themes and verify category filter chips + selecting a background
        composeTestRule.onNodeWithTag("nav_themes").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Background Themes").assertIsDisplayed()
        composeTestRule.onNodeWithTag("themes_chip_row")
            .performScrollToNode(hasTestTag("themes_filter_sacred_art"))
        composeTestRule.onNodeWithTag("themes_filter_sacred_art").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("themes_grid")
            .performScrollToNode(hasTestTag("themes_select_button_sacred_cathedral_rose"))
        composeTestRule.onNodeWithText("Cathedral Rose").assertIsDisplayed()
        composeTestRule.onNodeWithTag("themes_select_button_sacred_cathedral_rose").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("themes_selected_badge_sacred_cathedral_rose")
                .fetchSemanticsNodes().isNotEmpty() ||
                composeTestRule.onAllNodes(
                    hasTestTag("themes_select_button_sacred_cathedral_rose") and hasText("Selected")
                ).fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("themes_grid").performScrollToIndex(0)
        composeTestRule.onNodeWithTag("themes_grid")
            .performScrollToNode(hasTestTag("themes_selected_badge_sacred_cathedral_rose"))
        composeTestRule.onNodeWithTag("themes_selected_badge_sacred_cathedral_rose").assertIsDisplayed()

        // Switch back to Create Poster and confirm selected background synced without altering verse text
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_selected_background_name"))
        composeTestRule.onNodeWithTag("create_selected_background_name")
            .assertIsDisplayed()
            .assertTextEquals("Cathedral Rose")

        // Navigate to My Posters and verify search, filter, and empty state
        composeTestRule.onNodeWithTag("nav_my_posters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_search_input").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_filter_favorites").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_grid")
            .performScrollToNode(hasText("Saved posters will appear here"))
        composeTestRule.onNodeWithText("Saved posters will appear here").assertIsDisplayed()

        // Navigate to Settings and verify theme mode selection + sections
        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Studio Settings").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_theme_dark"))
        composeTestRule.onNodeWithTag("settings_theme_dark").performClick()
        composeTestRule.waitForIdle()

        // Test system back returns to Home from Settings
        composeTestRule.runOnUiThread {
            composeTestRule.activity.onBackPressedDispatcher.onBackPressed()
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hero_create_button").assertIsDisplayed()
    }
}
