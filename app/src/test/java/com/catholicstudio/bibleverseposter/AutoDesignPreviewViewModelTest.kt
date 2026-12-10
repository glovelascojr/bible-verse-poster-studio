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
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.StockImageProcessingManager
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockBinaryDownloader
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignCandidateOutcome
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignFailureCode
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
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
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class AutoDesignPreviewViewModelTest {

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
    fun `opening selecting and dismissing previews never modifies active draft editorState room v5 or saved posters`() = runTest(testDispatcher) {
        val exactVerse = "“Be strong and courageous.”\n— Joshua 1:9"
        val bg = BuiltInBackgroundCatalog.all.first()
        val initialEditorState = PosterLayoutPresetDefinitions.classicCatholic()
            .copy(aspectRatio = AspectRatioPreset.RATIO_4_5)
        val draft = PosterDraft(
            id = "preview-vm-1",
            verseText = exactVerse,
            reference = "Joshua 1:9",
            language = "English",
            reflection = "Step out in faith",
            signature = "@st.jude",
            selectedBackgroundId = bg.id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = initialEditorState
        )
        draftRepository.saveDraft(draft).getOrThrow()

        val spyEngine = CountingAutoDesignEngine(LocalAutoDesignLayoutEngine())
        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            autoDesignLayoutEngine = spyEngine,
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        val baselineEditorState = viewModel.uiState.value.editorState
        val baselineDraft = viewModel.uiState.value.draft!!

        // 1. Open previews -> loading -> ready
        viewModel.openAutoDesignPreviews()
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.isVisible)
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.isGenerating)

        advanceUntilIdle()
        val previewState = viewModel.uiState.value.autoDesignPreviewState
        assertTrue(previewState.isVisible)
        assertFalse(previewState.isGenerating)
        assertEquals(1, spyEngine.generateCalls)
        assertTrue(previewState.generationResult is AutoDesignGenerationResult.Success)
        assertEquals(5, previewState.generationResult!!.validVariationsOrEmpty().size)

        // Editor state must NOT be auto-applied
        assertEquals(baselineEditorState, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)
        assertFalse(viewModel.uiState.value.canRedo)

        // 2. Inspect different preview choices without touching editor or Room
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.EDITORIAL)
        assertEquals(AutoDesignVariationType.EDITORIAL, viewModel.uiState.value.autoDesignPreviewState.selectedVariationType)
        assertEquals(baselineEditorState, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)

        // 3. Dismiss & reopen unchanged -> deduplicated (still 1 call)
        viewModel.dismissAutoDesignPreviews()
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.isVisible)
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        assertEquals(1, spyEngine.generateCalls)
        assertEquals(AutoDesignVariationType.EDITORIAL, viewModel.uiState.value.autoDesignPreviewState.selectedVariationType)

        // 4. Close, change aspect ratio in editor, reopen -> signature invalidated -> regenerates
        viewModel.dismissAutoDesignPreviews()
        viewModel.onAspectRatioSelected(AspectRatioPreset.RATIO_16_9)
        advanceUntilIdle()

        val updatedBaselineEditorState = viewModel.uiState.value.editorState
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        assertEquals(2, spyEngine.generateCalls)
        assertEquals(updatedBaselineEditorState, viewModel.uiState.value.editorState)

        // Confirm Room remains v5, draft verse/reference/reflection/signature unchanged, 0 saved posters
        assertEquals(5, database.openHelper.readableDatabase.version)
        val persisted = draftRepository.getDraftById(draft.id).getOrNull()!!
        assertEquals(baselineDraft.verseText, persisted.verseText)
        assertEquals(baselineDraft.reference, persisted.reference)
        assertEquals(baselineDraft.reflection, persisted.reflection)
        assertEquals(baselineDraft.signature, persisted.signature)
        assertEquals(0, posterRepository.observePosterCount().first())
    }

    @Test
    fun `dismissing mid-generation cancels coroutine and retry recovers cleanly from failure`() = runTest(testDispatcher) {
        val draft = PosterDraft(
            id = "preview-vm-retry",
            verseText = "The Lord is my light and my salvation.",
            reference = "Psalm 27:1"
        )
        draftRepository.saveDraft(draft).getOrThrow()

        var shouldFail = true
        val flakyEngine = object : AutoDesignLayoutEngine {
            var calls = 0
            override fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult {
                calls++
                return if (shouldFail) {
                    AutoDesignGenerationResult.Failure(
                        reason = "Simulated layout error",
                        failureCode = AutoDesignFailureCode.CONTENT_OVERFLOW
                    )
                } else {
                    LocalAutoDesignLayoutEngine().generateVariations(request)
                }
            }

            override fun generateVariation(
                request: AutoDesignRequest,
                variationType: AutoDesignVariationType
            ): AutoDesignCandidateOutcome {
                return LocalAutoDesignLayoutEngine().generateVariation(request, variationType)
            }
        }

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            autoDesignLayoutEngine = flakyEngine,
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Launch and immediately cancel before coroutine executes -> requestSignatureKey cleared & result stays null
        viewModel.openAutoDesignPreviews()
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.isGenerating)
        viewModel.dismissAutoDesignPreviews()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.isVisible)
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.isGenerating)
        assertNull(viewModel.uiState.value.autoDesignPreviewState.generationResult)
        assertEquals(0, flakyEngine.calls)

        // Open again and let failure complete
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        assertEquals(1, flakyEngine.calls)
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.generationResult is AutoDesignGenerationResult.Failure)
        assertEquals("Simulated layout error", viewModel.uiState.value.autoDesignPreviewState.errorMessage)

        // Retry after fixing -> succeeds with all 5 variations
        shouldFail = false
        viewModel.retryAutoDesignPreviews()
        advanceUntilIdle()
        assertEquals(2, flakyEngine.calls)
        val recovered = viewModel.uiState.value.autoDesignPreviewState.generationResult
        assertTrue(recovered is AutoDesignGenerationResult.Success)
        assertEquals(5, recovered!!.validVariationsOrEmpty().size)
        assertNull(viewModel.uiState.value.autoDesignPreviewState.errorMessage)
    }

    @Test
    fun `previewing five variations with unsplash background triggers zero tracking or network requests`() = runTest(testDispatcher) {
        val recordingClient = object : StockHttpClient {
            override val config = StockNetworkConfig()
            val requests = mutableListOf<StockHttpRequest>()
            override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                requests.add(request)
                return StockHttpResult.Success(StockHttpResponse(200, "{}"))
            }
        }
        val configProvider = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("test-key"))
                )
            )
        )
        val registry = StockBackgroundProviderRegistry(
            listOf(UnsplashProvider(configProvider, recordingClient))
        )
        val processingService = StockImageProcessingManager(
            providerRegistry = registry,
            binaryDownloader = OkHttpStockBinaryDownloader(OkHttpClient()),
            tempFileManager = StockTempFileManager(context)
        )

        val unsplashMeta = StockPosterBackgroundMetadata(
            stableId = "unsplash:un-7b-test",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "un-7b-test",
            title = "Heavenly Light",
            previewUrl = "https://images.unsplash.com/photo-1?w=400",
            regularUrl = "https://images.unsplash.com/photo-1?w=1080",
            downloadUrl = null,
            sourcePageUrl = "https://unsplash.com/photos/un-7b-test?utm_source=bible_verse_poster_studio&utm_medium=referral",
            widthPx = 1080,
            heightPx = 1350,
            photographerName = "Maria",
            photographerProfileUrl = "https://unsplash.com/@maria?utm_source=bible_verse_poster_studio&utm_medium=referral",
            attributionText = "Photo by Maria on Unsplash",
            licenseName = "Unsplash License",
            licenseUrl = "https://unsplash.com/license",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/un-7b-test/download?ixid=abc",
            requiresDownloadTracking = true,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true,
            trackedActionId = "tracked-action-1"
        )
        val editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
            stockBackground = unsplashMeta
        )
        val draft = PosterDraft(
            id = "preview-vm-unsplash",
            verseText = "Rejoice in the Lord always.",
            reference = "Philippians 4:4",
            selectedBackgroundId = unsplashMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = editorState
        )
        draftRepository.saveDraft(draft).getOrThrow()

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            storageManager = PosterStorageManager(context, PosterExportRenderer(context, StockTempFileManager(context))),
            stockImageProcessingService = processingService,
            autoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.ELEGANT_FLORAL)
        viewModel.retryAutoDesignPreviews()
        advanceUntilIdle()
        viewModel.dismissAutoDesignPreviews()

        assertEquals(0, recordingClient.requests.size)
        assertNotNull(viewModel.uiState.value.editorState.stockBackground)
    }

    private class CountingAutoDesignEngine(
        private val delegate: AutoDesignLayoutEngine
    ) : AutoDesignLayoutEngine {
        var generateCalls = 0
        override fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult {
            generateCalls++
            return delegate.generateVariations(request)
        }

        override fun generateVariation(
            request: AutoDesignRequest,
            variationType: AutoDesignVariationType
        ): AutoDesignCandidateOutcome {
            return delegate.generateVariation(request, variationType)
        }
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
