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
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PexelsProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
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
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.BuiltInBackgroundDesign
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
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.ui.screens.editor.EditorSaveStatus
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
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
class AutoDesignApplyViewModelTest {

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
    fun `explicit selection required and applying each of the five variations updates editor state while preserving exact scripture background and aspect ratios`() = runTest(testDispatcher) {
        val exactVerse = "“For I know well the plans I have in mind for you—\noracle of the LORD—plans for your welfare.”"
        val exactReference = "Jeremiah 29:11"
        val exactReflection = "Anchored in hope"
        val exactSignature = "@st.philip.neri"
        val bg = BuiltInBackgroundCatalog.all[3]
        val adjustments = BackgroundAdjustmentsConfig(
            brightness = -0.10f,
            blurRadiusDp = 3f,
            darkenOverlayAlpha = 0.25f,
            scale = 1.15f
        )
        val initialEditorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
            aspectRatio = AspectRatioPreset.CUSTOM,
            customAspectWidth = 5f,
            customAspectHeight = 7f,
            backgroundAdjustments = adjustments
        )
        val draft = PosterDraft(
            id = "apply-vm-all-5",
            verseText = exactVerse,
            reference = exactReference,
            language = "English",
            reflection = exactReflection,
            signature = exactSignature,
            selectedBackgroundId = bg.id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = initialEditorState
        )
        draftRepository.saveDraft(draft).getOrThrow()

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            autoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // 1. Opening previews must NOT auto-select or allow Apply without explicit selection
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        assertNull(viewModel.uiState.value.autoDesignPreviewState.selectedVariationType)

        viewModel.requestApplySelectedAutoDesign()
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        assertNotNull(viewModel.uiState.value.autoDesignPreviewState.applyErrorMessage)
        assertEquals(initialEditorState, viewModel.uiState.value.editorState)

        // 2. Explicitly select & apply each of the 5 variations individually
        val allTypes = AutoDesignVariationType.entries
        allTypes.forEach { targetType ->
            viewModel.openAutoDesignPreviews()
            advanceUntilIdle()
            viewModel.selectAutoDesignPreview(targetType)
            assertEquals(targetType, viewModel.uiState.value.autoDesignPreviewState.selectedVariationType)

            viewModel.requestApplySelectedAutoDesign()
            assertTrue(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)

            viewModel.confirmApplySelectedAutoDesign()

            val afterState = viewModel.uiState.value
            assertFalse(afterState.autoDesignPreviewState.isVisible)
            assertFalse(afterState.autoDesignPreviewState.showApplyConfirmDialog)
            assertTrue(afterState.appliedAutoDesignBannerMessage?.contains(targetType.displayName) == true)

            val expectedVariation = afterState.autoDesignPreviewState.generationResult!!
                .validVariationsOrEmpty()
                .first { it.variationType == targetType }
            val expectedAppliedEditorState = expectedVariation.editorState.copy(
                aspectRatio = AspectRatioPreset.CUSTOM,
                customAspectWidth = 5f,
                customAspectHeight = 7f,
                backgroundAdjustments = adjustments,
                stockBackground = null
            )

            assertEquals(expectedAppliedEditorState, afterState.editorState)
            assertEquals(AspectRatioPreset.CUSTOM, afterState.editorState.aspectRatio)
            assertEquals(5f, afterState.editorState.customAspectWidth, 0.001f)
            assertEquals(7f, afterState.editorState.customAspectHeight, 0.001f)
            assertEquals(adjustments, afterState.editorState.backgroundAdjustments)

            // Exact Scripture & background never modified
            assertEquals(exactVerse, afterState.draft?.verseText)
            assertEquals(exactReference, afterState.draft?.reference)
            assertEquals(exactReflection, afterState.draft?.reflection)
            assertEquals(exactSignature, afterState.draft?.signature)
            assertEquals(bg.id, afterState.selectedBackground?.id)
        }
    }

    @Test
    fun `atomic single step undo redo and canceling dialog or preview preserves editor state without automatic room write`() = runTest(testDispatcher) {
        val bg = BuiltInBackgroundCatalog.all.first()
        val baselineState = PosterLayoutPresetDefinitions.classicCatholic().copy(
            aspectRatio = AspectRatioPreset.RATIO_4_5
        )
        val draft = PosterDraft(
            id = "apply-vm-undo-room",
            verseText = "The Lord is my strength and my shield.",
            reference = "Psalm 28:7",
            reflection = "Daily trust",
            signature = "@catholic.studio",
            selectedBackgroundId = bg.id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = baselineState
        )
        draftRepository.saveDraft(draft).getOrThrow()

        val viewModel = PosterEditorViewModel(
            draftId = draft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = FakeBackgroundRepository(),
            preferencesRepository = FakePreferencesRepository(),
            autoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()

        // Open, select Editorial, open confirmation, CANCEL confirmation -> nothing changed
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.EDITORIAL)
        viewModel.requestApplySelectedAutoDesign()
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        viewModel.dismissApplyAutoDesignConfirmation()
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.isVisible)
        assertEquals(baselineState, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)

        // Dismiss preview -> still unchanged
        viewModel.dismissAutoDesignPreviews()
        assertEquals(baselineState, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)

        // Reopen, select Cinematic Heavenly, confirm Apply -> atomic single-step state change & NO auto Room write
        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.CINEMATIC_HEAVENLY)
        viewModel.requestApplySelectedAutoDesign()
        viewModel.confirmApplySelectedAutoDesign()

        val appliedState = viewModel.uiState.value.editorState
        assertNotEquals(baselineState, appliedState)
        assertTrue(viewModel.uiState.value.canUndo)
        assertFalse(viewModel.uiState.value.canRedo)
        assertEquals(EditorSaveStatus.IDLE, viewModel.uiState.value.saveStatus)

        // Wait past debounce window: Room must STILL hold baselineState (no auto-write on Apply)
        advanceTimeBy(1000L)
        advanceUntilIdle()
        val persistedBeforeManualEdit = draftRepository.getDraftById(draft.id).getOrNull()!!
        assertEquals(baselineState, persistedBeforeManualEdit.editorState)
        assertEquals(0, posterRepository.observePosterCount().first())

        // Single Undo must revert EVERYTHING in one step
        viewModel.undo()
        assertEquals(baselineState, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)
        assertTrue(viewModel.uiState.value.canRedo)

        // Single Redo must restore Cinematic Heavenly cleanly
        viewModel.redo()
        assertEquals(appliedState, viewModel.uiState.value.editorState)
        assertTrue(viewModel.uiState.value.canUndo)
        assertFalse(viewModel.uiState.value.canRedo)

        // Explicit flushSave commits applied design cleanly when user leaves/saves; Room stays v5
        viewModel.flushSave()
        advanceUntilIdle()
        assertEquals(appliedState, draftRepository.getDraftById(draft.id).getOrNull()!!.editorState)
        assertEquals(5, database.openHelper.readableDatabase.version)
    }

    @Test
    fun `unavailable failed or unverified candidate cannot be applied and stale preview rejects apply until retried`() = runTest(testDispatcher) {
        val draft = PosterDraft(
            id = "apply-vm-partial-stale",
            verseText = "Walk in the light of the Lord.",
            reference = "Isaiah 2:5"
        )
        draftRepository.saveDraft(draft).getOrThrow()

        val partialEngine = object : AutoDesignLayoutEngine {
            override fun generateVariations(request: AutoDesignRequest): AutoDesignGenerationResult {
                val all = (LocalAutoDesignLayoutEngine().generateVariations(request) as AutoDesignGenerationResult.Success)
                    .variations
                return AutoDesignGenerationResult.PartialSuccess(
                    variations = all.filter { it.variationType != AutoDesignVariationType.EDITORIAL },
                    failures = listOf(
                        AutoDesignCandidateOutcome.Failed(
                            variationType = AutoDesignVariationType.EDITORIAL,
                            reason = "Editorial column overflowed",
                            failureCode = AutoDesignFailureCode.CONTENT_OVERFLOW
                        )
                    )
                )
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
            autoDesignLayoutEngine = partialEngine,
            autoDesignDispatcher = testDispatcher
        )
        advanceUntilIdle()
        val baseline = viewModel.uiState.value.editorState

        viewModel.openAutoDesignPreviews()
        advanceUntilIdle()

        // Selecting failed Editorial candidate is rejected
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.EDITORIAL)
        assertNull(viewModel.uiState.value.autoDesignPreviewState.selectedVariationType)
        assertTrue(
            viewModel.uiState.value.autoDesignPreviewState.applyErrorMessage?.contains("unavailable") == true
        )

        // Confirming Apply when render safety fails (isRenderSafe = false) is rejected
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.MINIMALIST)
        viewModel.requestApplySelectedAutoDesign(isRenderSafe = false)
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        viewModel.confirmApplySelectedAutoDesign(isRenderSafe = false)
        assertEquals(baseline, viewModel.uiState.value.editorState)
        assertFalse(viewModel.uiState.value.canUndo)

        // Mutate aspect ratio underneath (making existing preview stale) -> Apply rejected cleanly
        viewModel.onAspectRatioSelected(AspectRatioPreset.RATIO_16_9)
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.isPreviewStale)
        viewModel.requestApplySelectedAutoDesign(isRenderSafe = true)
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        viewModel.confirmApplySelectedAutoDesign(isRenderSafe = true)
        assertEquals(AspectRatioPreset.RATIO_16_9, viewModel.uiState.value.editorState.aspectRatio)

        // Retry regenerates fresh previews for 16:9 and then Apply succeeds cleanly
        viewModel.retryAutoDesignPreviews()
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.autoDesignPreviewState.isPreviewStale)
        viewModel.selectAutoDesignPreview(AutoDesignVariationType.MINIMALIST)
        viewModel.requestApplySelectedAutoDesign(isRenderSafe = true)
        assertTrue(viewModel.uiState.value.autoDesignPreviewState.showApplyConfirmDialog)
        viewModel.confirmApplySelectedAutoDesign(isRenderSafe = true)
        assertEquals(AspectRatioPreset.RATIO_16_9, viewModel.uiState.value.editorState.aspectRatio)
    }

    @Test
    fun `applying design with unsplash pexels or pixabay preserves compliance metadata and triggers zero tracking or fetches`() = runTest(testDispatcher) {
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
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("test-unsplash"))
                ),
                StockImageProvider.PEXELS to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PEXELS,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("test-pexels"))
                )
            )
        )
        val registry = StockBackgroundProviderRegistry(
            listOf(
                UnsplashProvider(configProvider, recordingClient),
                PexelsProvider(configProvider, recordingClient),
                PixabayProvider(configProvider, recordingClient)
            )
        )
        val processingService = StockImageProcessingManager(
            providerRegistry = registry,
            binaryDownloader = OkHttpStockBinaryDownloader(OkHttpClient()),
            tempFileManager = StockTempFileManager(context)
        )

        val unsplashMeta = StockPosterBackgroundMetadata(
            stableId = "unsplash:un-7c-1",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "un-7c-1",
            title = "Cathedral Rose Window",
            previewUrl = "https://images.unsplash.com/photo-7c?w=400",
            regularUrl = "https://images.unsplash.com/photo-7c?w=1080",
            downloadUrl = null,
            sourcePageUrl = "https://unsplash.com/photos/un-7c-1?utm_source=bible_verse_poster_studio&utm_medium=referral",
            widthPx = 1080,
            heightPx = 1350,
            photographerName = "Clara",
            photographerProfileUrl = "https://unsplash.com/@clara?utm_source=bible_verse_poster_studio&utm_medium=referral",
            attributionText = "Photo by Clara on Unsplash",
            licenseName = "Unsplash License",
            licenseUrl = "https://unsplash.com/license",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/un-7c-1/download?ixid=7c",
            requiresDownloadTracking = true,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true,
            trackedActionId = "confirmed-insert-action-7c"
        )
        val draft = PosterDraft(
            id = "apply-vm-unsplash",
            verseText = "Grace and peace to you from God our Father.",
            reference = "Romans 1:7",
            selectedBackgroundId = unsplashMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(
                stockBackground = unsplashMeta
            )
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
        viewModel.requestApplySelectedAutoDesign()
        viewModel.confirmApplySelectedAutoDesign()

        // Zero tracking or search requests triggered
        assertEquals(0, recordingClient.requests.size)

        val preservedMeta = viewModel.uiState.value.editorState.stockBackground
        assertNotNull(preservedMeta)
        assertEquals(unsplashMeta, preservedMeta)
        assertTrue(preservedMeta!!.shouldRenderVisibleCredit)
        assertEquals("confirmed-insert-action-7c", preservedMeta.trackedActionId)

        // Confirm Pixabay remains non-exportable and Pexels keeps visible attribution requirement
        assertFalse(StockProviderCompliancePolicy.forProvider(StockImageProvider.PIXABAY).capabilities.allowsExportEmbedding)
        assertFalse(StockProviderCompliancePolicy.forProvider(StockImageProvider.PIXABAY).capabilities.allowsImageByteFetch)
        assertTrue(StockProviderCompliancePolicy.forProvider(StockImageProvider.PEXELS).capabilities.requiresAttribution)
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
