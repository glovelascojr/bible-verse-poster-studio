package com.catholicstudio.bibleverseposter

import android.content.Context
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.components.PosterGeometryCalculator
import com.catholicstudio.bibleverseposter.ui.screens.editor.EditorHistoryManager
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PosterEditorTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var draftRepository: LocalDraftRepository
    private lateinit var posterRepository: LocalPosterRepository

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
    }

    @After
    fun tearDown() {
        database.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `all 5 layout presets are distinct and customizable without altering verse text`() = runTest(testDispatcher) {
        val exactVerse = "  “Be still,\nand know that I am God!” — † ñ  "
        val draft = PosterDraft(
            id = "editor-draft-1",
            verseText = exactVerse,
            reference = "Psalm 46:10",
            language = "English",
            reflection = "A quiet evening prayer",
            signature = "@parish.studio"
        )
        draftRepository.saveDraft(draft)

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository()
        )
        advanceUntilIdle()

        // Verify all 5 presets produce distinct configurations
        val presetConfigs = EditorLayoutPreset.entries.map { preset ->
            viewModel.applyLayoutPreset(preset)
            advanceTimeBy(300L)
            advanceUntilIdle()
            viewModel.uiState.value.editorState
        }
        assertEquals(5, presetConfigs.map { it.layoutPreset }.distinct().size)
        assertEquals(5, presetConfigs.distinct().size)

        // Customize after applying EDITORIAL preset
        viewModel.applyLayoutPreset(EditorLayoutPreset.EDITORIAL)
        viewModel.onSelectTextBlock(PosterTextBlockTarget.VERSE)
        viewModel.onFontFamilySelected(PosterFontFamily.CINZEL)
        viewModel.onFontSizeChanged(30f)
        viewModel.onBoldToggled(true)
        viewModel.onItalicToggled(true)
        viewModel.onTextAlignSelected(PosterTextAlign.RIGHT)
        viewModel.onTextColorSelected(0xFFF2CF77)
        viewModel.onLineSpacingChanged(1.55f)
        viewModel.onLetterSpacingChanged(0.08f)
        viewModel.onTextOpacityChanged(0.88f)
        advanceTimeBy(300L)
        advanceUntilIdle()

        val restored = draftRepository.getDraftById(draft.id).getOrNull()!!
        assertEquals(exactVerse, restored.verseText)
        assertEquals("Psalm 46:10", restored.reference)
        assertEquals(EditorLayoutPreset.EDITORIAL, restored.editorState.layoutPreset)
        assertEquals(PosterFontFamily.CINZEL, restored.editorState.verseBlock.fontFamily)
        assertEquals(30f, restored.editorState.verseBlock.fontSizeSp, 0.01f)
        assertTrue(restored.editorState.verseBlock.isBold)
        assertTrue(restored.editorState.verseBlock.isItalic)
        assertEquals(PosterTextAlign.RIGHT, restored.editorState.verseBlock.textAlign)
        assertEquals(0xFFF2CF77, restored.editorState.verseBlock.colorArgb)
        assertEquals(1.55f, restored.editorState.verseBlock.lineSpacingMultiplier, 0.01f)
        assertEquals(0.08f, restored.editorState.verseBlock.letterSpacingEm, 0.01f)
        assertEquals(0.88f, restored.editorState.verseBlock.opacity, 0.01f)
    }

    @Test
    fun `aspect ratios including custom calculate and persist accurately`() = runTest(testDispatcher) {
        assertEquals(0.8f, AspectRatioPreset.RATIO_4_5.resolveAspectRatio(), 0.001f)
        assertEquals(1.0f, AspectRatioPreset.RATIO_1_1.resolveAspectRatio(), 0.001f)
        assertEquals(9f / 16f, AspectRatioPreset.RATIO_9_16.resolveAspectRatio(), 0.001f)
        assertEquals(16f / 9f, AspectRatioPreset.RATIO_16_9.resolveAspectRatio(), 0.001f)
        assertEquals(0.75f, AspectRatioPreset.CUSTOM.resolveAspectRatio(3f, 4f), 0.001f)
        // Custom clamping protects extreme values
        assertEquals(AspectRatioPreset.MIN_CUSTOM_ASPECT, AspectRatioPreset.CUSTOM.resolveAspectRatio(1f, 32f), 0.001f)
        assertEquals(AspectRatioPreset.MAX_CUSTOM_ASPECT, AspectRatioPreset.CUSTOM.resolveAspectRatio(32f, 1f), 0.001f)

        val draft = PosterDraft(id = "ratio-draft", verseText = "Amen", reference = "Rev 22:21")
        draftRepository.saveDraft(draft)

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository()
        )
        advanceUntilIdle()

        viewModel.onCustomAspectRatioChanged(5f, 7f)
        advanceTimeBy(300L)
        advanceUntilIdle()

        val persisted = draftRepository.getDraftById(draft.id).getOrNull()!!
        assertEquals(AspectRatioPreset.CUSTOM, persisted.editorState.aspectRatio)
        assertEquals(5f / 7f, persisted.editorState.resolveAspectRatioValue(), 0.001f)
    }

    @Test
    fun `geometry calculator clamps text inside canvas bounds and snaps to center`() {
        val outOfBoundsBlock = TextBlockConfig(
            fontFamily = PosterFontFamily.PLAYFAIR_DISPLAY,
            fontSizeSp = 24f,
            isBold = false,
            isItalic = false,
            colorArgb = 0xFFFFFFFF,
            textAlign = PosterTextAlign.CENTER,
            lineSpacingMultiplier = 1.2f,
            letterSpacingEm = 0f,
            opacity = 1f,
            centerXFraction = 0.99f,
            centerYFraction = 0.01f,
            widthFraction = 0.70f
        )
        val rect = PosterGeometryCalculator.computeBlockRect(
            config = outOfBoundsBlock,
            measuredHeightPx = 180f,
            canvasWidthPx = 1000f,
            canvasHeightPx = 1250f
        )
        assertTrue(rect.left >= 40f)
        assertTrue(rect.right <= 960f)
        assertTrue(rect.top >= 50f)
        assertTrue(rect.bottom <= 1200f)

        val editorState = PosterLayoutPresetDefinitions.classicCatholic()
        val snap = PosterGeometryCalculator.computeSnappedDragPosition(
            target = PosterTextBlockTarget.VERSE,
            rawCenterXFraction = 0.512f,
            rawCenterYFraction = 0.495f,
            editorState = editorState
        )
        assertTrue(snap.snapVerticalCenter)
        assertTrue(snap.snapHorizontalCenter)
        assertEquals(0.50f, snap.centerXFraction, 0.0001f)
        assertEquals(0.50f, snap.centerYFraction, 0.0001f)

        val hit = PosterGeometryCalculator.findHitBlock(
            tapOffset = Offset(500f, 800f),
            blockRects = mapOf(
                PosterTextBlockTarget.VERSE to Rect(100f, 200f, 900f, 600f),
                PosterTextBlockTarget.REFERENCE to Rect(200f, 760f, 800f, 840f)
            )
        )
        assertEquals(PosterTextBlockTarget.REFERENCE, hit)
    }

    @Test
    fun `text effects decorative elements and background adjustments persist cleanly via codec and room`() = runTest(testDispatcher) {
        val draft = PosterDraft(id = "effects-draft", verseText = "Grace & Peace", reference = "Rom 1:7")
        draftRepository.saveDraft(draft)

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository()
        )
        advanceUntilIdle()

        viewModel.onTextEffectsChanged {
            TextEffectsConfig(
                shadowEnabled = true,
                shadowRadiusDp = 12f,
                shadowColorArgb = 0xCC000000,
                outlineEnabled = true,
                outlineWidthDp = 2.5f,
                outlineColorArgb = 0xFF4A1320,
                panelEnabled = true,
                panelColorArgb = 0xFF28322B,
                panelOpacity = 0.65f,
                panelCornerRadiusDp = 28f,
                contrastOverlayAlpha = 0.35f
            )
        }
        viewModel.onDecorativeElementsChanged {
            DecorativeElementsConfig(
                showCrossDivider = false,
                crossDividerColorArgb = 0xFFFCE4A6,
                showGoldLines = true,
                showBorderFrame = false,
                borderColorArgb = 0xFFFCE4A6,
                borderThicknessDp = 4f,
                showCornerAccents = true,
                vignetteStrength = 0.45f
            )
        }
        viewModel.onBackgroundAdjustmentsChanged {
            BackgroundAdjustmentsConfig(
                brightness = -0.22f,
                blurRadiusDp = 14f,
                darkenOverlayAlpha = 0.30f,
                lightenOverlayAlpha = 0.10f,
                scale = 1.65f,
                offsetXFraction = 0.15f,
                offsetYFraction = -0.10f
            )
        }
        advanceTimeBy(300L)
        advanceUntilIdle()

        val persisted = draftRepository.getDraftById(draft.id).getOrNull()!!.editorState
        assertTrue(persisted.textEffects.outlineEnabled)
        assertEquals(2.5f, persisted.textEffects.outlineWidthDp, 0.01f)
        assertTrue(persisted.textEffects.panelEnabled)
        assertEquals(0.65f, persisted.textEffects.panelOpacity, 0.01f)
        assertFalse(persisted.decorativeElements.showCrossDivider)
        assertEquals(0.45f, persisted.decorativeElements.vignetteStrength, 0.01f)
        assertEquals(-0.22f, persisted.backgroundAdjustments.brightness, 0.01f)
        assertEquals(14f, persisted.backgroundAdjustments.blurRadiusDp, 0.01f)
        assertEquals(1.65f, persisted.backgroundAdjustments.scale, 0.01f)

        // Malformed codec string falls back safely
        val fallback = PosterEditorStateCodec.decodeOrDefault("{invalid json")
        assertEquals(PosterEditorState().layoutPreset, fallback.layoutPreset)
    }

    @Test
    fun `bounded undo redo history caps at 25 steps and resets preserve exact verse text`() = runTest(testDispatcher) {
        val history = EditorHistoryManager(maxHistorySize = 25)
        var state = PosterLayoutPresetDefinitions.classicCatholic()
        for (i in 1..30) {
            history.recordSnapshot(state)
            state = state.updateBlock(PosterTextBlockTarget.VERSE) { it.copy(fontSizeSp = (14 + i).toFloat()) }
        }
        assertEquals(25, history.undoCount)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        val undone = history.undo(state)
        assertNotNull(undone)
        assertTrue(history.canRedo)
        val redone = history.redo(undone!!)
        assertEquals(state, redone)

        // Verify ViewModel Undo/Redo + Reset actions keep exact verse intact
        val exactVerse = "“Gloria in excelsis Deo”\n— Lucas 2:14"
        val draft = PosterDraft(id = "undo-vm", verseText = exactVerse, reference = "Luke 2:14")
        draftRepository.saveDraft(draft)

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository()
        )
        advanceUntilIdle()

        viewModel.onFontSizeChanged(36f)
        viewModel.onBlockPositionChanged(centerXFraction = 0.35f, centerYFraction = 0.25f, widthFraction = 0.50f)
        assertTrue(viewModel.uiState.value.canUndo)

        viewModel.undo()
        assertEquals(36f, viewModel.uiState.value.editorState.verseBlock.fontSizeSp, 0.01f)
        assertEquals(0.50f, viewModel.uiState.value.editorState.verseBlock.centerXFraction, 0.01f)

        viewModel.redo()
        assertEquals(0.35f, viewModel.uiState.value.editorState.verseBlock.centerXFraction, 0.01f)

        // Reset block position keeps custom font size
        viewModel.resetCurrentBlockPosition()
        assertEquals(0.50f, viewModel.uiState.value.editorState.verseBlock.centerXFraction, 0.01f)
        assertEquals(36f, viewModel.uiState.value.editorState.verseBlock.fontSizeSp, 0.01f)

        // Reset block style restores preset font size
        viewModel.resetCurrentBlockStyle()
        assertNotEquals(36f, viewModel.uiState.value.editorState.verseBlock.fontSizeSp)

        // Reset background adjustments & full preset reset
        viewModel.onBackgroundAdjustmentsChanged { it.copy(brightness = 0.3f, scale = 2.0f) }
        viewModel.resetBackgroundAdjustments()
        assertEquals(BackgroundAdjustmentsConfig(), viewModel.uiState.value.editorState.backgroundAdjustments)

        viewModel.onTextEffectsChanged { it.copy(outlineEnabled = true) }
        viewModel.confirmResetDesignToSelectedPreset()
        assertFalse(viewModel.uiState.value.editorState.textEffects.outlineEnabled)
        assertEquals(exactVerse, viewModel.uiState.value.draft?.verseText)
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
