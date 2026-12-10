package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SavedPostersFlowRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `save poster from editor, view in detail screen, favorite rename duplicate and delete in library`() {
        composeTestRule.waitForIdle()

        val exactVerse = "“The Lord is my shepherd;\nthere is nothing I shall want.”"
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(exactVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("Psalm 23:1")
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()

        // Open Poster Editor
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("poster_canvas_surface")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Save to My Posters from Editor Toolbar
        composeTestRule.onNodeWithTag("editor_save_poster_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("save_poster_title_input")
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("save_poster_title_input").performTextClearance()
        composeTestRule.onNodeWithTag("save_poster_title_input").performTextInput("Psalm 23 Classic")
        composeTestRule.onNodeWithTag("confirm_save_poster_button").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodesWithTag("editor_view_saved_poster_button")
                .fetchSemanticsNodes().isNotEmpty()
        }

        // Open Poster Detail screen via "View" action
        composeTestRule.onNodeWithTag("editor_view_saved_poster_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("poster_detail_screen").assertIsDisplayed()
        composeTestRule.onNodeWithText("Psalm 23 Classic").assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_edit_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_export_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("detail_share_button").performScrollTo().assertIsDisplayed()

        // Open Export & Share sheet and close it cleanly
        composeTestRule.onNodeWithTag("detail_export_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("export_save_pictures_button").performScrollTo().assertIsDisplayed()
        composeTestRule.onNodeWithTag("export_share_button").performScrollTo().assertIsDisplayed()

        // Dismiss Export & Share sheet cleanly, then test favorite, rename, duplicate, and delete
        composeTestRule.onNodeWithTag("export_sheet_close_button").performClick()
        composeTestRule.waitForIdle()

        // Toggle favorite on Detail screen
        composeTestRule.onNodeWithTag("detail_favorite_button").performClick()
        composeTestRule.waitForIdle()

        // Navigate to My Posters tab -> confirm card is visible and appears under Favorites
        composeTestRule.onNodeWithTag("nav_my_posters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_grid").performScrollToNode(hasTestTag("library_filter_favorites"))
        composeTestRule.onNodeWithTag("library_filter_favorites").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Psalm 23 Classic").assertIsDisplayed()

        // Switch back to All, open Detail screen to rename, duplicate, and delete
        composeTestRule.onNodeWithTag("library_filter_all").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Psalm 23 Classic").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("detail_rename_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_rename_input").performTextClearance()
        composeTestRule.onNodeWithTag("detail_rename_input").performTextInput("Psalm 23 Gold")
        composeTestRule.onNodeWithTag("detail_rename_confirm").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Psalm 23 Gold"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Psalm 23 Gold").assertIsDisplayed()

        composeTestRule.onNodeWithTag("detail_duplicate_button").performScrollTo().performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Psalm 23 Gold (Copy)"))
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithText("Psalm 23 Gold (Copy)").assertIsDisplayed()

        // Delete the duplicated poster and verify pop back to original poster + library state
        composeTestRule.onNodeWithTag("detail_delete_button").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("detail_delete_confirm").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000) {
            composeTestRule.onAllNodes(androidx.compose.ui.test.hasText("Psalm 23 Gold"))
                .fetchSemanticsNodes().isNotEmpty()
        }

        composeTestRule.onNodeWithTag("nav_my_posters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_grid").assertIsDisplayed()
        composeTestRule.onNodeWithTag("library_grid")
            .performScrollToNode(androidx.compose.ui.test.hasText("Psalm 23 Gold"))
        composeTestRule.onNodeWithText("Psalm 23 Gold").assertIsDisplayed()
    }
}
