package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.example.MainActivity
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class AutoDesignApplyUiAndComplianceTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `apply selected automatic design requires selection confirms atomically supports single step undo redo and preserves typography controls`() {
        composeTestRule.waitForIdle()

        val exactVerse = "“I have loved you with an everlasting love;\ntherefore I have continued my faithfulness to you.”"
        val exactReference = "Jeremiah 31:3"
        val exactReflection = "Rest in the love of the Father"
        val exactSignature = "@catholic.studio"

        // Step 1: Enter exact Scripture draft
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(exactVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput(exactReference)
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_reflection_input"))
        composeTestRule.onNodeWithTag("create_reflection_input").performTextInput(exactReflection)
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_signature_input"))
        composeTestRule.onNodeWithTag("create_signature_input").performTextInput(exactSignature)
        composeTestRule.onNodeWithTag("create_list")
            .performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()

        // Step 2: Open Poster Editor
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("poster_editor_screen").assertIsDisplayed()
        composeTestRule.waitUntil(timeoutMillis = 5000L) {
            composeTestRule.onAllNodesWithTag("editor_open_auto_design_previews_button")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("editor_redo_button").assertIsNotEnabled()

        // Step 3: Open 5 Auto-Design Previews -> Apply MUST be disabled without explicit selection
        composeTestRule.onNodeWithTag("editor_open_auto_design_previews_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000L) {
            composeTestRule.onAllNodesWithTag("auto_design_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_apply_button")
            .assertIsDisplayed()
            .assertIsNotEnabled()
        assertTrue(
            composeTestRule.onAllNodesWithTag("auto_design_selected_badge", useUnmergedTree = true)
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Step 4: Select Minimalist -> footer updates & Apply becomes enabled
        composeTestRule.onNodeWithTag("auto_design_list")
            .performScrollToNode(hasTestTag("auto_design_card_minimalist"))
        composeTestRule.onNodeWithTag("auto_design_card_minimalist").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_selected_name_label")
            .assertIsDisplayed()
            .assertTextContains("Selected: Minimalist")
        composeTestRule.onNodeWithTag("auto_design_apply_button").assertIsEnabled()

        // Step 5: Tap Apply -> Confirmation dialog appears -> Cancel keeps overlay open & editor untouched
        composeTestRule.onNodeWithTag("auto_design_apply_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_design_apply_confirm_dialog").assertIsDisplayed()
        composeTestRule.onNodeWithText("Apply “Minimalist”?").assertIsDisplayed()

        composeTestRule.onNodeWithTag("auto_design_cancel_apply_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithTag("auto_design_apply_confirm_dialog")
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeTestRule.onNodeWithTag("auto_design_preview_overlay").assertIsDisplayed()

        // Step 6: Tap Apply -> Confirm -> overlay closes, applied banner shown, 1-step undo enabled
        composeTestRule.onNodeWithTag("auto_design_apply_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("auto_design_confirm_apply_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithTag("auto_design_preview_overlay")
                .fetchSemanticsNodes()
                .isEmpty()
        )
        composeTestRule.onNodeWithTag("poster_editor_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_auto_design_applied_banner")
            .assertIsDisplayed()
        composeTestRule.onNodeWithText("Applied “Minimalist” layout design").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("editor_redo_button").assertIsNotEnabled()

        // Dismiss banner
        composeTestRule.onNodeWithTag("editor_dismiss_applied_auto_design_banner").performClick()
        composeTestRule.waitForIdle()
        assertTrue(
            composeTestRule.onAllNodesWithTag("editor_auto_design_applied_banner")
                .fetchSemanticsNodes()
                .isEmpty()
        )

        // Step 7: Single-step Undo & Redo restores cleanly
        composeTestRule.onNodeWithTag("editor_undo_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsNotEnabled()
        composeTestRule.onNodeWithTag("editor_redo_button").assertIsEnabled()

        composeTestRule.onNodeWithTag("editor_redo_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsEnabled()
        composeTestRule.onNodeWithTag("editor_redo_button").assertIsNotEnabled()

        // Step 8: Existing editor controls (typography) remain functional after apply
        composeTestRule.onNodeWithTag("editor_tabs_row")
            .performScrollToNode(hasTestTag("editor_tab_typography"))
        composeTestRule.onNodeWithTag("editor_tab_typography").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_bold_toggle").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsEnabled()

        // Step 9: Back out to stage preview and verify exact verse text was never altered
        composeTestRule.onNodeWithTag("editor_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_exact_verse"))
        composeTestRule.onNodeWithTag("stage_preview_exact_verse")
            .assertIsDisplayed()
            .assertTextEquals(exactVerse)
    }
}
