package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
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
class AutoDesignPreviewUiAndAccuracyTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `end to end editor preview inspects all 5 named designs and cancels cleanly without mutating draft or undo history`() {
        composeTestRule.waitForIdle()

        val exactVerse = "“Ask and it will be given to you;\nseek and you will find.”"
        val exactRef = "Matthew 7:7"
        val exactReflection = "Trust in the Father’s providence"
        val exactSignature = "@sacred.studio"

        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(exactVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput(exactRef)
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

        // Launch 5 Auto-Design Variations Preview UI
        composeTestRule.onNodeWithTag("editor_open_auto_design_previews_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5000L) {
            composeTestRule.onAllNodesWithTag("auto_design_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_preview_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("auto_design_focused_preview").assertIsDisplayed()

        // Confirm all 5 variation cards exist by proper name & order
        val expectedCards = listOf(
            "auto_design_card_classic_catholic" to "1. Classic Catholic",
            "auto_design_card_cinematic_heavenly" to "2. Cinematic Heavenly",
            "auto_design_card_minimalist" to "3. Minimalist",
            "auto_design_card_editorial" to "4. Editorial",
            "auto_design_card_elegant_floral" to "5. Elegant Floral"
        )
        expectedCards.forEach { (tag, label) ->
            composeTestRule.onNodeWithTag("auto_design_list")
                .performScrollToNode(hasTestTag(tag))
            composeTestRule.onNodeWithTag(tag).assertIsDisplayed()
            composeTestRule.onNodeWithText(label).assertIsDisplayed()
        }

        // Verify verbatim Scripture & optional fields appear intact
        composeTestRule.onNodeWithTag("auto_design_list")
            .performScrollToNode(hasTestTag("auto_design_verbatim_summary"))
        composeTestRule.onNodeWithText(exactVerse).assertIsDisplayed()
        composeTestRule.onNodeWithText(exactRef).assertIsDisplayed()
        composeTestRule.onNodeWithText(exactReflection).assertIsDisplayed()
        composeTestRule.onNodeWithText(exactSignature).assertIsDisplayed()

        // Inspect Minimalist variation without applying
        composeTestRule.onNodeWithTag("auto_design_list")
            .performScrollToNode(hasTestTag("auto_design_card_minimalist"))
        composeTestRule.onNodeWithTag("auto_design_card_minimalist").performClick()
        composeTestRule.waitForIdle()

        // Cancel / return to editor
        composeTestRule.onNodeWithTag("auto_design_cancel_button").performClick()
        composeTestRule.waitForIdle()

        assertTrue(
            composeTestRule.onAllNodesWithTag("auto_design_preview_overlay").fetchSemanticsNodes().isEmpty()
        )
        composeTestRule.onNodeWithTag("poster_editor_screen").assertIsDisplayed()
        // Nothing was applied or recorded into Undo stack
        composeTestRule.onNodeWithTag("editor_undo_button").assertIsNotEnabled()

        // Back out to stage preview and assert exact verse remained untouched
        composeTestRule.onNodeWithTag("editor_back_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_exact_verse"))
        composeTestRule.onNodeWithTag("stage_preview_exact_verse")
            .assertIsDisplayed()
            .assertTextEquals(exactVerse)
    }
}
