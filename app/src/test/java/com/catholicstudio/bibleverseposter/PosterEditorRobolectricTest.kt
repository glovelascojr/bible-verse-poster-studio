package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class PosterEditorRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `launch poster editor from stage preview, edit preset typography ratio and undo redo while preserving exact verse`() {
        composeTestRule.waitForIdle()

        val exactVerse = "“For God so loved the world,\nthat He gave His only Son.” — ñ"
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(exactVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("John 3:16")
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()

        // Launch Poster Editor from Stage Preview
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitForIdle()

        // Verify Editor Screen and Canvas are displayed, and Undo starts disabled
        composeTestRule.onNodeWithTag("poster_editor_screen").assertIsDisplayed()
        composeTestRule.waitUntil(timeoutMillis = 5000L) {
            composeTestRule.onAllNodesWithTag("poster_canvas_surface")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("poster_canvas_surface").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsNotEnabled()

        // Select Editorial layout preset
        composeTestRule.onNodeWithTag("editor_preset_editorial")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsEnabled()

        // Switch to Typography tab and customize font + bold
        composeTestRule.onNodeWithTag("editor_tab_typography").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_font_cinzel").performClick()
        composeTestRule.onNodeWithTag("editor_bold_toggle")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // Switch to Ratio tab and select 1:1 Square
        composeTestRule.onNodeWithTag("editor_tabs_row")
            .performScrollToNode(hasTestTag("editor_tab_format"))
        composeTestRule.onNodeWithTag("editor_tab_format").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_ratio_ratio_1_1")
            .performScrollTo()
            .performClick()
        composeTestRule.waitForIdle()

        // Test Undo and Redo buttons
        composeTestRule.onNodeWithTag("editor_undo_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_redo_button").assertIsEnabled().performClick()
        composeTestRule.waitForIdle()

        // Navigate Back to Stage Preview and verify exact verse remains intact
        composeTestRule.onNodeWithTag("editor_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Draft Ready for Editor").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_exact_verse"))
        composeTestRule.onNodeWithTag("stage_preview_exact_verse")
            .assertIsDisplayed()
            .assertTextEquals(exactVerse)
    }
}
