package com.catholicstudio.bibleverseposter

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase10AReleasePreconditionTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `rc01 and rc03 manifest removes portrait orientation lock and preserves package and version identity`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val pm = context.packageManager

        val activityInfo = pm.getActivityInfo(
            ComponentName(context, MainActivity::class.java),
            PackageManager.GET_META_DATA
        )
        assertEquals(
            "MainActivity must support adaptive orientation without global portrait lock",
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
            activityInfo.screenOrientation
        )

        val packageInfo = pm.getPackageInfo(context.packageName, 0)
        assertEquals("com.catholicstudio.bibleverseposter", BuildConfig.APPLICATION_ID)
        assertEquals(BuildConfig.APPLICATION_ID, context.packageName)
        assertEquals("1.0", BuildConfig.VERSION_NAME)
        assertEquals(1, BuildConfig.VERSION_CODE)
        assertEquals(BuildConfig.VERSION_NAME, packageInfo.versionName)
        assertEquals(BuildConfig.VERSION_CODE.toLong(), packageInfo.longVersionCode)
    }

    @Test
    fun `rc04 all string resources resolve in english and tagalog with safe formatting and version parity`() {
        val baseContext: Context = ApplicationProvider.getApplicationContext()

        fun localizedContext(locale: Locale): Context {
            val config = Configuration(baseContext.resources.configuration)
            config.setLocale(locale)
            return baseContext.createConfigurationContext(config)
        }

        val enContext = localizedContext(Locale.ENGLISH)
        val tlContext = localizedContext(Locale.forLanguageTag("tl"))

        val stringFields = R.string::class.java.fields.filter { it.type == Int::class.javaPrimitiveType }
        assertTrue("Expected full studio string catalog", stringFields.size >= 470)

        for (field in stringFields) {
            val resId = field.getInt(null)
            val enText = enContext.getString(resId)
            val tlText = tlContext.getString(resId)

            assertTrue("English string ${field.name} must not be blank", enText.isNotBlank())
            assertTrue("Tagalog string ${field.name} must not be blank", tlText.isNotBlank())
            assertFalse("Phase leak in EN ${field.name}: $enText", enText.contains("Phase ", ignoreCase = true))
            assertFalse("Phase leak in TL ${field.name}: $tlText", tlText.contains("Phase ", ignoreCase = true))
        }

        assertTrue(enContext.getString(R.string.app_name).length <= 30)
        assertTrue(tlContext.getString(R.string.app_name).length <= 30)

        assertEquals(BuildConfig.VERSION_NAME, enContext.getString(R.string.settings_version_value))
        assertEquals(BuildConfig.VERSION_NAME, tlContext.getString(R.string.settings_version_value))

        // Key UI strings must actually be localized in Tagalog (not left in English fallback)
        val localizedChecks = listOf(
            R.string.nav_home to "Tahanan",
            R.string.nav_create to "Lumikha",
            R.string.nav_themes to "Mga Tema",
            R.string.nav_my_posters to "Aking mga Poster",
            R.string.nav_settings to "Mga Setting",
            R.string.settings_screen_title to "Mga Setting ng Estudyo",
            R.string.editor_auto_design_quick_label to "5 Preview",
            R.string.backup_create_button to "Gumawa ng Backup"
        )
        localizedChecks.forEach { (resId, expectedTl) ->
            val en = enContext.getString(resId)
            val tl = tlContext.getString(resId)
            assertEquals(expectedTl, tl)
            assertNotEquals("Expected Tagalog translation for $resId", en, tl)
        }

        // Format strings with positional arguments must format cleanly in both locales
        listOf(enContext, tlContext).forEach { ctx ->
            assertTrue(ctx.getString(R.string.create_verse_char_count, 42).contains("42"))
            assertTrue(ctx.getString(R.string.themes_badge, 36).contains("36"))
            assertTrue(ctx.getString(R.string.themes_filter_imported, 2).contains("2"))
            assertTrue(ctx.getString(R.string.themes_delete_body, "Altar").contains("Altar"))
            assertTrue(ctx.getString(R.string.themes_delete_referenced_warning, 1, 3).contains("3"))
            assertTrue(ctx.getString(R.string.themes_selection_saved_feedback, "Gold").contains("Gold"))
            assertTrue(ctx.getString(R.string.themes_import_success_feedback, "Rose").contains("Rose"))
            assertTrue(ctx.getString(R.string.library_badge, 7).contains("7"))
            assertTrue(ctx.getString(R.string.library_card_more_cd, "Psalm 23").contains("Psalm 23"))
            assertTrue(ctx.getString(R.string.library_delete_dialog_body, "Psalm 23").contains("Psalm 23"))
            assertTrue(ctx.getString(R.string.export_resolution_badge, "1080x1350").contains("1080x1350"))
            assertTrue(ctx.getString(R.string.themes_stock_handoff_banner, "Sky", "Openverse").contains("Openverse"))
            assertTrue(ctx.getString(R.string.themes_stock_processing_body, "Sky", "Openverse").contains("Sky"))
            assertTrue(ctx.getString(R.string.editor_stock_credit_required_note, "Unsplash").contains("Unsplash"))
            assertTrue(ctx.getString(R.string.editor_stock_unavailable_banner, "Openverse").contains("Openverse"))
            assertTrue(ctx.getString(R.string.export_stock_attribution_label, "Jane").contains("Jane"))
            assertTrue(ctx.getString(R.string.stock_results_count, 12).contains("12"))
            assertTrue(ctx.getString(R.string.stock_results_showing, 8).contains("8"))
            assertTrue(ctx.getString(R.string.stock_preview_open_source, "Openverse").contains("Openverse"))
            assertTrue(ctx.getString(R.string.auto_design_preview_partial_banner, 4, 1).contains("4"))
            assertTrue(ctx.getString(R.string.auto_design_preview_inspecting_footer, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.auto_design_preview_selected_for_apply, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.auto_design_apply_confirm_title, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.auto_design_apply_confirm_body, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.editor_auto_design_applied_banner, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.auto_design_apply_error_unavailable, "Editorial").contains("Editorial"))
            assertTrue(ctx.getString(R.string.settings_backup_badge, 1).contains("1"))
            assertTrue(ctx.getString(R.string.backup_summary_format_value, 1).contains("1"))
            assertTrue(ctx.getString(R.string.backup_recovery_resumed_body, 1, 2, 3).contains("3"))
            assertTrue(ctx.getString(R.string.backup_progress_inspect_assets, 1, 4).contains("4"))
            assertTrue(ctx.getString(R.string.backup_progress_restore_assets, 2, 4).contains("4"))
            assertTrue(ctx.getString(R.string.backup_export_success_body, 1, 2, 3, 4, "12 KB").contains("12 KB"))
            assertTrue(ctx.getString(R.string.backup_restore_success_body, 1, 2, 3, 4, 5).contains("5"))
            assertTrue(ctx.getString(R.string.backup_preview_meta_version, 1).contains("1"))
            assertTrue(ctx.getString(R.string.backup_preview_meta_app_version, "1.0").contains("1.0"))
            assertTrue(ctx.getString(R.string.backup_preview_meta_created, "Today").contains("Today"))
            assertTrue(ctx.getString(R.string.backup_preview_row_posters, 1, 2, 3).contains("3"))
            assertTrue(ctx.getString(R.string.backup_preview_row_drafts, 1, 2, 3).contains("3"))
            assertTrue(ctx.getString(R.string.backup_preview_row_backgrounds, 1, 2, 3).contains("3"))
            assertTrue(ctx.getString(R.string.backup_preview_prefs_summary, "Dark", "4:5", "English").contains("Dark"))
            assertTrue(ctx.getString(R.string.backup_confirm_dialog_body, 1, 2, 3).contains("3"))
            assertTrue(ctx.getString(R.string.backup_confirm_dialog_remapped_note, 2).contains("2"))
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h891dp-xhdpi")
    fun `rc03 settings about card renders dynamic BuildConfig version and package id in portrait`() {
        composeTestRule.waitForIdle()

        // Verify bottom navigation bar orientation on compact width (items side-by-side horizontally)
        val homeBounds = composeTestRule.onNodeWithTag("nav_home").getBoundsInRoot()
        val settingsNavBounds = composeTestRule.onNodeWithTag("nav_settings").getBoundsInRoot()
        assertTrue("Expected horizontal NavigationBar on compact width", homeBounds.left < settingsNavBounds.left)
        assertEquals(homeBounds.top, settingsNavBounds.top)

        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_version_value"))
        composeTestRule.onNodeWithTag("settings_version_value")
            .assertIsDisplayed()
            .assertTextEquals(BuildConfig.VERSION_NAME)

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_package_value"))
        composeTestRule.onNodeWithTag("settings_package_value")
            .assertIsDisplayed()
            .assertTextEquals(BuildConfig.APPLICATION_ID)
    }

    @Test
    @Config(qualifiers = "w891dp-h411dp-xhdpi")
    fun `rc01 phone landscape switches to scrollable navigation rail and split-pane editor without clipping`() {
        composeTestRule.waitForIdle()

        // Width >= 600dp renders vertical NavigationRail; scrolling reaches Settings even on 411dp height
        val homeBounds = composeTestRule.onNodeWithTag("nav_home").getBoundsInRoot()
        composeTestRule.onNodeWithTag("nav_settings").performScrollTo()
        val settingsBounds = composeTestRule.onNodeWithTag("nav_settings").getBoundsInRoot()
        assertTrue("Expected vertical NavigationRail on landscape phone", homeBounds.top < settingsBounds.top)

        // Verify all 5 top-level destinations can be navigated in landscape without clipping
        composeTestRule.onNodeWithTag("nav_themes").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("themes_grid").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_my_posters").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_grid").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_settings").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").assertIsDisplayed()

        // Launch Poster Editor from Create -> Stage Preview and verify side-by-side split pane
        val landscapeVerse = "“Be still and know\nthat I am God.”"
        composeTestRule.onNodeWithTag("nav_create").performScrollTo().performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(landscapeVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("Psalm 46:10")
        composeTestRule.onNodeWithTag("create_list").performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("stage_preview_list")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("poster_canvas_surface").fetchSemanticsNodes().isNotEmpty()
        }
        val canvasBounds = composeTestRule.onNodeWithTag("poster_canvas_surface").getBoundsInRoot()
        val tabsBounds = composeTestRule.onNodeWithTag("editor_tabs_row").getBoundsInRoot()
        assertTrue(
            "Expected side-by-side split pane in landscape editor (canvas right=${canvasBounds.right}, tabs left=${tabsBounds.left})",
            canvasBounds.right <= tabsBounds.left
        )
        composeTestRule.onNodeWithTag("editor_auto_design_toolbar_button")
            .assertIsDisplayed()
            .performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("auto_design_preview_overlay").assertIsDisplayed()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("auto_design_list").fetchSemanticsNodes().isNotEmpty()
        }
        composeTestRule.onNodeWithTag("auto_design_list").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "w1024dp-h768dp-xhdpi")
    fun `rc01 expanded tablet layout displays navigation rail and side-by-side editor cleanly`() {
        composeTestRule.waitForIdle()

        val homeBounds = composeTestRule.onNodeWithTag("nav_home").getBoundsInRoot()
        val settingsBounds = composeTestRule.onNodeWithTag("nav_settings").getBoundsInRoot()
        assertTrue("Expected vertical NavigationRail on expanded tablet", homeBounds.top < settingsBounds.top)
        composeTestRule.onNodeWithTag("nav_settings").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").performTextInput("“The Lord is my light.”")
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("Psalm 27:1")
        composeTestRule.onNodeWithTag("create_list").performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("poster_canvas_surface").fetchSemanticsNodes().isNotEmpty()
        }
        val canvasBounds = composeTestRule.onNodeWithTag("poster_canvas_surface").getBoundsInRoot()
        val tabsBounds = composeTestRule.onNodeWithTag("editor_tabs_row").getBoundsInRoot()
        assertTrue(canvasBounds.right <= tabsBounds.left)
        composeTestRule.onNodeWithText("5 Previews").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = "tl-w411dp-h891dp-xhdpi")
    fun `rc04 tagalog locale renders translated UI across studio while preserving exact entered scripture`() {
        composeTestRule.waitForIdle()

        // Home in Tagalog
        composeTestRule.onNodeWithText("Lumikha ng Bagong Poster").assertIsDisplayed()

        // Settings in Tagalog with exact BuildConfig version
        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Mga Setting ng Estudyo").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_version_value"))
        composeTestRule.onNodeWithTag("settings_version_value")
            .assertIsDisplayed()
            .assertTextEquals(BuildConfig.VERSION_NAME)

        // Create -> Stage Preview -> Editor in Tagalog while preserving exact verse
        val tagalogVerse = "“Ang Panginoon ang aking pastol;\nwala akong pagkukulang.” — ñ"
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").performTextInput(tagalogVerse)
        composeTestRule.onNodeWithTag("create_reference_input").performTextInput("Salmo 23:1")
        composeTestRule.onNodeWithTag("create_list").performScrollToNode(hasTestTag("create_continue_button"))
        composeTestRule.onNodeWithText("Magpatuloy").assertIsDisplayed()
        composeTestRule.onNodeWithTag("create_continue_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("stage_preview_list")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithText("Handa na ang Draft para sa Editor").assertIsDisplayed()
        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_exact_verse"))
        composeTestRule.onNodeWithTag("stage_preview_exact_verse")
            .assertIsDisplayed()
            .assertTextEquals(tagalogVerse)

        composeTestRule.onNodeWithTag("stage_preview_list")
            .performScrollToNode(hasTestTag("stage_preview_open_editor_button"))
        composeTestRule.onNodeWithTag("stage_preview_open_editor_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            composeTestRule.onAllNodesWithTag("editor_auto_design_toolbar_button")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

        composeTestRule.onNodeWithTag("editor_auto_design_toolbar_button").assertIsDisplayed()
        composeTestRule.onNodeWithText("5 Preview").assertIsDisplayed()
    }
}
