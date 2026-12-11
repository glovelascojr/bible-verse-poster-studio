package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import com.example.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class BackupRestoreNavigationTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `navigating to Settings displays Backup and Restore controls and live local counts`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("backup_restore_card"))
        composeRule.onNodeWithTag("backup_restore_card").assertIsDisplayed()
        composeRule.onNodeWithTag("backup_summary_posters_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_summary_drafts_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_summary_backgrounds_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_summary_format_value").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("backup_create_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
        composeRule.onNodeWithTag("backup_import_button").performScrollTo().assertIsDisplayed().assertIsEnabled()
    }
}
