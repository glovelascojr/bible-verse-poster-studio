package com.catholicstudio.bibleverseposter

import android.content.Context
import android.net.Uri
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AutoDesignFinalQaWorkflowAndExportTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var draftRepository: LocalDraftRepository
    private lateinit var posterRepository: LocalPosterRepository
    private lateinit var storageManager: PosterStorageManager

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .setTransactionExecutor { it.run() }
            .build()
        draftRepository = LocalDraftRepository(database.posterDraftDao())
        posterRepository = LocalPosterRepository(database.posterDao())
        storageManager = PosterStorageManager(
            context = context,
            exportRenderer = PosterExportRenderer(context, StockTempFileManager(context))
        )
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `complete 12 step workflow open inspect confirm apply edit undo redo save reopen and export preserves exact scripture and room v5`() = runTest(testDispatcher) {
        val exactVerse = "“Be strong and steadfast; do not fear or be dismayed,\nfor the LORD your God is with you wherever you go.”"
        val exactRef = "Joshua 1:9"
        val exactReflection = "Courage in daily vocation"
        val exactSignature = "@st.jude.studio"
        val bg = BuiltInBackgroundCatalog.all[5]
        val initialEditorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
            aspectRatio = AspectRatioPreset.RATIO_4_5
        )
        val draft = PosterDraft(
            id = "qa-workflow-12-step",
            verseText = exactVerse,
            reference = exactRef,
            language = "English",
            reflection = exactReflection,
            signature = exactSignature,
            selectedBackgroundId = bg.id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = initialEditorState
        )
        draftRepository.saveDraft(draft).getOrThrow()

        // Step 1: Open existing poster draft
        val editorVm = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            autoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()
        assertEquals(initialEditorState, editorVm.uiState.value.editorState)

        // Steps 2–4: Open Preview 5 Auto-Design Variations, generate 5, inspect each
        editorVm.openAutoDesignPreviews()
        advanceUntilIdle()
        val genResult = editorVm.uiState.value.autoDesignPreviewState.generationResult
        assertTrue(genResult is AutoDesignGenerationResult.Success)
        assertEquals(5, genResult!!.validVariationsOrEmpty().size)

        AutoDesignVariationType.entries.forEach { variationType ->
            editorVm.selectAutoDesignPreview(variationType)
            assertEquals(variationType, editorVm.uiState.value.autoDesignPreviewState.selectedVariationType)
        }

        // Steps 5–7: Select one (EDITORIAL), confirm, and apply to editor
        editorVm.selectAutoDesignPreview(AutoDesignVariationType.EDITORIAL)
        editorVm.requestApplySelectedAutoDesign()
        assertTrue(editorVm.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        editorVm.confirmApplySelectedAutoDesign()

        val appliedEditorialState = editorVm.uiState.value.editorState
        assertFalse(editorVm.uiState.value.autoDesignPreviewState.isVisible)
        assertNotEquals(initialEditorState, appliedEditorialState)
        assertTrue(editorVm.uiState.value.canUndo)

        // Step 8: Continue editing (typography, effects, and decoration controls remain functional)
        editorVm.onFontFamilySelected(PosterFontFamily.CINZEL)
        editorVm.onFontSizeChanged(28f)
        editorVm.onDecorativeElementsChanged { it.copy(showCornerAccents = true) }
        val editedAfterApply = editorVm.uiState.value.editorState
        assertEquals(PosterFontFamily.CINZEL, editedAfterApply.verseBlock.fontFamily)
        assertEquals(28f, editedAfterApply.verseBlock.fontSizeSp, 0.01f)
        assertTrue(editedAfterApply.decorativeElements.showCornerAccents)

        // Step 9 & 10: Verify history ordering back through edits & Undo/Redo of Apply itself
        editorVm.undo() // undo corner accent
        editorVm.undo() // undo font size
        editorVm.undo() // undo font family -> back to exact appliedEditorialState
        assertEquals(appliedEditorialState, editorVm.uiState.value.editorState)

        editorVm.undo() // single-step undo of Auto-Design Apply -> exact initialEditorState
        assertEquals(initialEditorState, editorVm.uiState.value.editorState)
        assertFalse(editorVm.uiState.value.canUndo)
        assertTrue(editorVm.uiState.value.canRedo)

        editorVm.redo() // redo restores exact appliedEditorialState
        assertEquals(appliedEditorialState, editorVm.uiState.value.editorState)

        // Re-apply an edit before manual save to confirm combined workflow persists cleanly
        editorVm.onBoldToggled(true)
        val finalBeforeSave = editorVm.uiState.value.editorState

        // Step 11: Save manually via existing Library save workflow
        editorVm.onRequestSaveToLibrary()
        editorVm.onSavePosterTitleChanged("Joshua 1:9 Editorial QA")
        editorVm.onConfirmSavePoster()
        advanceUntilIdle()

        val savedId = editorVm.uiState.value.lastSavedPosterId
        assertNotNull(savedId)
        assertEquals(1, posterRepository.observePosterCount().first())

        // Step 12: Reopen the saved poster in a fresh PosterEditorViewModel and verify applied design & PNG export
        val reopenedVm = PosterEditorViewModel(
            draftId = "",
            savedPosterId = savedId,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            autoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        val reopenedState = reopenedVm.uiState.value
        assertEquals("Joshua 1:9 Editorial QA", reopenedState.editingSavedPosterTitle)
        assertEquals(finalBeforeSave, reopenedState.editorState)
        assertEquals(exactVerse, reopenedState.draft?.verseText)
        assertEquals(exactRef, reopenedState.draft?.reference)
        assertEquals(exactReflection, reopenedState.draft?.reflection)
        assertEquals(exactSignature, reopenedState.draft?.signature)
        assertEquals(bg.id, reopenedState.selectedBackground?.id)

        // Export PNG from the reopened saved poster and check non-empty valid PNG file on disk
        val dimensions = SavedPoster.resolveExportDimensions(reopenedState.editorState)
        val renderedFile: File = storageManager.renderManagedPng(
            draft = reopenedState.draft!!,
            backgroundItem = reopenedState.selectedBackground,
            editorState = reopenedState.editorState,
            dimensions = dimensions,
            forTemporaryShareCache = false
        )
        assertTrue(renderedFile.exists())
        assertTrue(renderedFile.length() > 1000L)
        renderedFile.delete()

        // Confirm Room v5 intact and all 36 built-in backgrounds untouched
        assertEquals(5, database.openHelper.readableDatabase.version)
        assertEquals(36, BuiltInBackgroundCatalog.all.size)
    }

    private class FakeBackgroundRepository : BackgroundRepository {
        override fun getBuiltInBackgrounds(): List<BuiltInBackgroundDesign> = BuiltInBackgroundCatalog.all
        override fun observeImportedBackgrounds(): Flow<List<ImportedBackground>> = MutableStateFlow(emptyList())
        override suspend fun findBackgroundById(id: String?): PosterBackgroundItem? {
            return BuiltInBackgroundCatalog.findById(id)?.let { PosterBackgroundItem.BuiltIn(it) }
        }
        override suspend fun importFromGalleryUri(uri: Uri, suggestedName: String?) =
            Result.failure<ImportedBackground>(UnsupportedOperationException())
        override suspend fun renameImportedBackground(id: String, newName: String) = Result.success(Unit)
        override suspend fun checkImportedBackgroundUsage(id: String) = Result.success(BackgroundUsageCheck(0, 0))
        override suspend fun deleteImportedBackground(id: String) = Result.success(Unit)
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val flow = MutableStateFlow(StudioPreferences())
        override fun observePreferences(): Flow<StudioPreferences> = flow
        override suspend fun setThemeMode(themeMode: AppThemeMode) { flow.value = flow.value.copy(themeMode = themeMode) }
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) { flow.value = flow.value.copy(defaultAspectRatio = aspectRatio) }
        override suspend fun setDefaultLanguage(language: String) { flow.value = flow.value.copy(defaultLanguage = language) }
    }
}
