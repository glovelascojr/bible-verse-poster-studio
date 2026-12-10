package com.catholicstudio.bibleverseposter

import android.net.Uri
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.ui.screens.create.CreatePosterViewModel
import com.catholicstudio.bibleverseposter.ui.screens.create.DraftSyncStatus
import com.catholicstudio.bibleverseposter.ui.screens.home.HomeViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.MyPostersViewModel
import com.catholicstudio.bibleverseposter.ui.screens.settings.SettingsViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AppModelsAndViewModelsTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `enum stored value parsing falls back safely`() {
        assertEquals(AppThemeMode.DARK, AppThemeMode.fromStoredValue("DARK"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStoredValue("UNKNOWN"))
        assertEquals(AppThemeMode.SYSTEM, AppThemeMode.fromStoredValue(null))

        assertEquals(AspectRatioPreset.RATIO_9_16, AspectRatioPreset.fromStoredValue("RATIO_9_16"))
        assertEquals(AspectRatioPreset.RATIO_4_5, AspectRatioPreset.fromStoredValue("INVALID"))
    }

    @Test
    fun `home and library view models reflect repository posters and filters`() = runTest {
        val samplePosters = listOf(
            PosterDraftSummary(
                id = 1L,
                title = "Psalm 23",
                reference = "Psalm 23:1",
                versePreview = "The Lord is my shepherd",
                isFavorite = true,
                updatedAtEpochMs = 100L
            ),
            PosterDraftSummary(
                id = 2L,
                title = "John 3",
                reference = "John 3:16",
                versePreview = "For God so loved the world",
                isFavorite = false,
                updatedAtEpochMs = 200L
            )
        )
        val fakePosterRepo = FakePosterRepository(samplePosters)
        val homeViewModel = HomeViewModel(fakePosterRepo)
        val libraryViewModel = MyPostersViewModel(fakePosterRepo)

        val homeJob = launch { homeViewModel.uiState.collect {} }
        val libJob = launch { libraryViewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(2, homeViewModel.uiState.value.savedPosterCount)
        assertEquals(2, homeViewModel.uiState.value.recentPosters.size)
        assertEquals(6, homeViewModel.uiState.value.builtInThemeCategories)
        assertEquals(2, libraryViewModel.uiState.value.totalPosterCount)
        assertEquals(2, libraryViewModel.uiState.value.visiblePosters.size)

        libraryViewModel.onFavoritesFilterSelected(true)
        advanceUntilIdle()
        assertEquals(1, libraryViewModel.uiState.value.visiblePosters.size)
        assertEquals("Psalm 23:1", libraryViewModel.uiState.value.visiblePosters.first().reference)

        libraryViewModel.onFavoritesFilterSelected(false)
        libraryViewModel.onSearchQueryChanged("John")
        advanceUntilIdle()
        assertEquals(1, libraryViewModel.uiState.value.visiblePosters.size)
        assertEquals("John 3:16", libraryViewModel.uiState.value.visiblePosters.first().reference)

        homeJob.cancel()
        libJob.cancel()
    }

    @Test
    fun `create poster view model validates required fields and preserves exact verse text`() = runTest {
        val fakeDraftRepo = FakeDraftRepository()
        val fakePrefsRepo = FakePreferencesRepository()
        val fakeBgRepo = FakeBackgroundRepository()
        val viewModel = CreatePosterViewModel(fakeDraftRepo, fakePrefsRepo, fakeBgRepo)
        advanceUntilIdle()

        assertEquals("English", viewModel.uiState.value.draft.language)

        // Blank validation
        viewModel.onVerseChanged("   \n  ")
        viewModel.onContinueClicked()
        assertTrue(viewModel.uiState.value.verseError)
        assertTrue(viewModel.uiState.value.referenceError)

        val exactText = "“Sapagkat gayon na lamang ang pag-ibig ng Diyos\n\nsa sanlibutan…” — 'Amen' ñ"
        viewModel.onVerseChanged(exactText)
        viewModel.onReferenceChanged("Juan 3:16")
        viewModel.onLanguageSelected("Tagalog")
        viewModel.onReflectionChanged("Daily meditation")
        viewModel.onSignatureChanged("@parish")

        val emittedIds = mutableListOf<String>()
        val navJob = launch {
            viewModel.navigateToPreviewEvents.collect { emittedIds.add(it) }
        }

        viewModel.onContinueClicked()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.verseError)
        assertFalse(viewModel.uiState.value.referenceError)
        assertEquals(1, emittedIds.size)
        assertEquals(exactText, fakeDraftRepo.savedDrafts[emittedIds.first()]?.verseText)
        assertEquals(exactText.length, viewModel.uiState.value.verseCharCount)

        navJob.cancel()
    }

    @Test
    fun `create poster view model restores unfinished draft and handles clear and new draft`() = runTest {
        val existingDraft = PosterDraft(
            id = "draft-123",
            verseText = "In principio erat Verbum\n\net Verbum erat apud Deum.",
            reference = "Ioannes 1:1",
            language = "Latin"
        )
        val fakeDraftRepo = FakeDraftRepository(initialActiveDraft = existingDraft)
        val fakePrefsRepo = FakePreferencesRepository()
        val fakeBgRepo = FakeBackgroundRepository()
        val viewModel = CreatePosterViewModel(fakeDraftRepo, fakePrefsRepo, fakeBgRepo)
        advanceUntilIdle()

        assertEquals(DraftSyncStatus.RESTORED, viewModel.uiState.value.syncStatus)
        assertEquals(existingDraft.verseText, viewModel.uiState.value.draft.verseText)
        assertEquals("Latin", viewModel.uiState.value.draft.language)

        // Request clear shows confirmation when content exists
        viewModel.onClearRequested()
        assertTrue(viewModel.uiState.value.showClearConfirmDialog)
        viewModel.onConfirmClear()
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showClearConfirmDialog)
        assertEquals("", viewModel.uiState.value.draft.verseText)
        assertEquals(0, fakeDraftRepo.savedDrafts.size)

        // Typing saves and Start New Draft allocates a fresh draft ID
        viewModel.onVerseChanged("Be still")
        viewModel.onReferenceChanged("Psalm 46:10")
        advanceUntilIdle()
        val firstId = viewModel.uiState.value.draft.id

        viewModel.onStartNewDraftRequested()
        assertTrue(viewModel.uiState.value.showNewDraftConfirmDialog)
        viewModel.onConfirmStartNewDraft()
        advanceUntilIdle()

        assertNotEquals(firstId, viewModel.uiState.value.draft.id)
        assertEquals("", viewModel.uiState.value.draft.verseText)
    }

    @Test
    fun `settings view model updates theme mode, aspect ratio, and language`() = runTest {
        val fakePrefsRepo = FakePreferencesRepository()
        val settingsViewModel = SettingsViewModel(fakePrefsRepo)
        val collectJob = launch { settingsViewModel.uiState.collect {} }
        advanceUntilIdle()

        assertEquals(AppThemeMode.SYSTEM, settingsViewModel.uiState.value.themeMode)

        settingsViewModel.onThemeModeSelected(AppThemeMode.DARK)
        settingsViewModel.onDefaultAspectRatioSelected(AspectRatioPreset.RATIO_9_16)
        settingsViewModel.onDefaultLanguageSelected("Tagalog")
        advanceUntilIdle()

        val stored = fakePrefsRepo.observePreferences().first()
        assertEquals(AppThemeMode.DARK, stored.themeMode)
        assertEquals(AspectRatioPreset.RATIO_9_16, stored.defaultAspectRatio)
        assertEquals("Tagalog", stored.defaultLanguage)
        assertEquals(AppThemeMode.DARK, settingsViewModel.uiState.value.themeMode)

        collectJob.cancel()
    }

    private class FakePosterRepository(initialPosters: List<PosterDraftSummary>) : PosterRepository {
        private val countFlow = MutableStateFlow(initialPosters.size)
        private val postersFlow = MutableStateFlow(initialPosters)

        override fun observePosterCount(): Flow<Int> = countFlow
        override fun observeRecentPosters(): Flow<List<PosterDraftSummary>> = postersFlow
        override fun observePosterById(posterId: Long): Flow<SavedPoster?> = MutableStateFlow(null)
        override suspend fun getPosterById(posterId: Long): Result<SavedPoster?> = Result.success(null)
        override suspend fun saveNewPosterFromDraft(
            draft: PosterDraft,
            title: String,
            editorStateOverride: PosterEditorState?
        ): Result<SavedPoster> = Result.failure(UnsupportedOperationException())

        override suspend fun updatePosterDesign(
            posterId: Long,
            editorState: PosterEditorState,
            backgroundId: String?,
            backgroundType: BackgroundSourceType?
        ): Result<SavedPoster> = Result.failure(UnsupportedOperationException())

        override suspend fun renamePoster(posterId: Long, newTitle: String): Result<Unit> =
            Result.success(Unit)

        override suspend fun duplicatePoster(posterId: Long): Result<SavedPoster> =
            Result.failure(UnsupportedOperationException())

        override suspend fun toggleFavorite(posterId: Long, isFavorite: Boolean): Result<Unit> =
            Result.success(Unit)

        override suspend fun updateExportedImage(
            posterId: Long,
            managedPngPath: String,
            galleryUri: String?
        ): Result<SavedPoster> = Result.failure(UnsupportedOperationException())

        override suspend fun deletePoster(posterId: Long): Result<Unit> = Result.success(Unit)
    }

    private class FakeDraftRepository(initialActiveDraft: PosterDraft? = null) : DraftRepository {
        val savedDrafts = linkedMapOf<String, PosterDraft>()
        private var activeId: String? = initialActiveDraft?.id
        private val activeFlow = MutableStateFlow(initialActiveDraft)

        init {
            if (initialActiveDraft != null) {
                savedDrafts[initialActiveDraft.id] = initialActiveDraft
            }
        }

        override fun observeActiveDraft(): Flow<PosterDraft?> = activeFlow

        override suspend fun getActiveDraft(): Result<PosterDraft?> {
            return Result.success(activeId?.let { savedDrafts[it] })
        }

        override suspend fun getDraftById(draftId: String): Result<PosterDraft?> {
            return Result.success(savedDrafts[draftId])
        }

        override suspend fun saveDraft(draft: PosterDraft): Result<PosterDraft> {
            savedDrafts[draft.id] = draft
            activeId = draft.id
            activeFlow.value = draft
            return Result.success(draft)
        }

        override suspend fun updateSelectedBackground(
            backgroundId: String,
            sourceType: BackgroundSourceType,
            defaultLanguage: String
        ): Result<PosterDraft> {
            val base = activeId?.let { savedDrafts[it] } ?: PosterDraft(language = defaultLanguage)
            val updated = base.copy(
                selectedBackgroundId = backgroundId,
                selectedBackgroundType = sourceType
            )
            savedDrafts[updated.id] = updated
            activeId = updated.id
            activeFlow.value = updated
            return Result.success(updated)
        }

        override suspend fun applyStockBackground(
            metadata: StockPosterBackgroundMetadata,
            defaultLanguage: String
        ): Result<PosterDraft> {
            val base = activeId?.let { savedDrafts[it] } ?: PosterDraft(language = defaultLanguage)
            val updated = base.copy(
                selectedBackgroundId = metadata.stableId,
                selectedBackgroundType = BackgroundSourceType.STOCK,
                editorState = base.editorState.copy(stockBackground = metadata)
            )
            savedDrafts[updated.id] = updated
            activeId = updated.id
            activeFlow.value = updated
            return Result.success(updated)
        }

        override suspend fun updateEditorState(
            draftId: String,
            editorState: com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
        ): Result<PosterDraft> {
            val existing = savedDrafts[draftId] ?: return Result.failure(IllegalStateException("Not found"))
            val updated = existing.copy(editorState = editorState)
            savedDrafts[draftId] = updated
            if (activeId == draftId) {
                activeFlow.value = updated
            }
            return Result.success(updated)
        }

        override suspend fun startNewDraft(defaultLanguage: String): Result<PosterDraft> {
            activeId = null
            activeFlow.value = null
            return Result.success(PosterDraft(language = defaultLanguage))
        }

        override suspend fun clearDraft(draftId: String): Result<Unit> {
            savedDrafts.remove(draftId)
            if (activeId == draftId) {
                activeId = null
                activeFlow.value = null
            }
            return Result.success(Unit)
        }
    }

    private class FakeBackgroundRepository : BackgroundRepository {
        private val importedFlow = MutableStateFlow<List<ImportedBackground>>(emptyList())

        override fun getBuiltInBackgrounds(): List<BuiltInBackgroundDesign> = BuiltInBackgroundCatalog.all

        override fun observeImportedBackgrounds(): Flow<List<ImportedBackground>> = importedFlow

        override suspend fun findBackgroundById(id: String?): PosterBackgroundItem? {
            return BuiltInBackgroundCatalog.findById(id)?.let { PosterBackgroundItem.BuiltIn(it) }
        }

        override suspend fun importFromGalleryUri(uri: Uri, suggestedName: String?): Result<ImportedBackground> {
            return Result.failure(UnsupportedOperationException("Not needed in unit fake"))
        }

        override suspend fun renameImportedBackground(id: String, newName: String): Result<Unit> {
            return Result.success(Unit)
        }

        override suspend fun checkImportedBackgroundUsage(id: String): Result<BackgroundUsageCheck> {
            return Result.success(BackgroundUsageCheck(0, 0))
        }

        override suspend fun deleteImportedBackground(id: String): Result<Unit> {
            return Result.success(Unit)
        }
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val prefsFlow = MutableStateFlow(StudioPreferences())

        override fun observePreferences(): Flow<StudioPreferences> = prefsFlow

        override suspend fun setThemeMode(themeMode: AppThemeMode) {
            prefsFlow.value = prefsFlow.value.copy(themeMode = themeMode)
        }

        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) {
            prefsFlow.value = prefsFlow.value.copy(defaultAspectRatio = aspectRatio)
        }

        override suspend fun setDefaultLanguage(language: String) {
            prefsFlow.value = prefsFlow.value.copy(defaultLanguage = language)
        }
    }
}
