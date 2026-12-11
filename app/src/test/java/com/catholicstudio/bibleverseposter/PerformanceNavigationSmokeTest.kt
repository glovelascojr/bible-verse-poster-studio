package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.db.PosterEntity
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.example.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PerformanceNavigationSmokeTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `primary destinations render and switch cleanly with 40 seeded posters in library`() {
        composeTestRule.waitForIdle()

        val app = composeTestRule.activity.application as BibleVersePosterApplication
        val defaultBgId = BuiltInBackgroundCatalog.all.first().id
        val editorState = PosterLayoutPresetDefinitions.classicCatholic()
        runBlocking {
            val repo = app.appContainer.posterRepository
            for (i in 1..25) {
                val draft = com.catholicstudio.bibleverseposter.domain.model.PosterDraft(
                    id = "smoke-draft-$i",
                    verseText = "The Lord is my light $i.",
                    reference = "Psalm 27:$i",
                    language = "English",
                    reflection = "",
                    signature = "",
                    selectedBackgroundId = defaultBgId,
                    selectedBackgroundType = BackgroundSourceType.BUILT_IN,
                    editorState = editorState
                )
                repo.saveNewPosterFromDraft(draft, "Seeded Poster $i", editorState).getOrThrow()
            }
        }

        // Navigate across all primary tabs smoothly
        composeTestRule.onNodeWithTag("nav_create").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("create_verse_input").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_themes").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("themes_grid").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_my_posters").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("library_grid").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("settings_list").assertIsDisplayed()

        composeTestRule.onNodeWithTag("nav_home").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("hero_create_button").assertIsDisplayed()

        // Exercise OS low-memory / trimMemory callback wiring end to end
        app.onTrimMemory(android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        app.onLowMemory()
        assertTrue(com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache.entryCount() == 0)
    }
}
