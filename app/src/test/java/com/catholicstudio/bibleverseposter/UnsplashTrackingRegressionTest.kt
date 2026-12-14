package com.catholicstudio.bibleverseposter

import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.BuiltInBackgroundCatalog
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.StockImageProcessingManager
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockBinaryDownloader
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.repository.LocalBackgroundRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalDraftRepository
import com.catholicstudio.bibleverseposter.data.repository.LocalPosterRepository
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProcessingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.library.PosterDetailViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockProviderFilter
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel
import com.catholicstudio.bibleverseposter.ui.screens.themes.StockProcessingUiState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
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
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

/**
 * Phase 6G-C regression suite verifying that Unsplash `download_location` tracking is
 * strictly tied to confirmed background insertion/use actions, safely retries failures,
 * allows genuinely new insertions, and never retriggers on search, preview, save,
 * repeated exports, share, typography changes, or reopening the editor.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnsplashTrackingRegressionTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase
    private lateinit var draftRepository: LocalDraftRepository
    private lateinit var backgroundRepository: LocalBackgroundRepository
    private lateinit var storageManager: PosterStorageManager
    private lateinit var shareHelper: PosterShareHelper
    private lateinit var posterRepository: LocalPosterRepository
    private lateinit var tempFileManager: StockTempFileManager

    private class FakePreferencesRepository : PreferencesRepository {
        private val prefs = MutableStateFlow(StudioPreferences())
        override fun observePreferences(): Flow<StudioPreferences> = prefs
        override suspend fun setThemeMode(themeMode: AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
    }

    private class RecordingStockHttpClient(
        private val handler: suspend (StockHttpRequest) -> StockHttpResult
    ) : StockHttpClient {
        override val config = StockNetworkConfig()
        val searchRequests = mutableListOf<StockHttpRequest>()
        val trackingRequests = mutableListOf<StockHttpRequest>()

        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            if (request.url.contains("/download")) {
                trackingRequests.add(request)
            } else {
                searchRequests.add(request)
            }
            return handler(request)
        }
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BackgroundBitmapCache.clearStockEntries()
        tempFileManager = StockTempFileManager(context)
        File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).deleteRecursively()
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        draftRepository = LocalDraftRepository(database.posterDraftDao())
        backgroundRepository = LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = ImportedBackgroundStorageManager(context)
        )
        storageManager = PosterStorageManager(context, PosterExportRenderer(context, tempFileManager))
        shareHelper = PosterShareHelper(context)
        posterRepository = LocalPosterRepository(database.posterDao(), backgroundRepository, storageManager)
    }

    @After
    fun tearDown() {
        BackgroundBitmapCache.clearStockEntries()
        File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).deleteRecursively()
        database.close()
    }

    @Test
    fun `unsplash tracking lifecycle honors confirmed insertion retry and new insertion without retriggering on search preview save export share or reopen`() = runBlocking {
        val exactVerse = "“The Lord is my shepherd; I shall not want.”\n— Psalm 23:1"
        draftRepository.saveDraft(
            PosterDraft(
                id = "draft-un-regression",
                verseText = exactVerse,
                reference = "Psalm 23:1",
                language = "English",
                selectedBackgroundId = BuiltInBackgroundCatalog.all.first().id,
                selectedBackgroundType = BackgroundSourceType.BUILT_IN,
                editorState = PosterLayoutPresetDefinitions.classicCatholic()
            )
        ).getOrThrow()

        var failTracking = true
        var successfulTrackingCount = 0
        val httpClient = RecordingStockHttpClient { req ->
            if (req.url.contains("/download")) {
                if (failTracking) {
                    StockHttpResult.Failure(StockHttpError.ServerError(500, "Upstream error"))
                } else {
                    successfulTrackingCount += 1
                    StockHttpResult.Success(StockHttpResponse(200, """{"url":"https://images.unsplash.com/photo-reg-1"}"""))
                }
            } else {
                StockHttpResult.Success(
                    StockHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "total": 1,
                              "total_pages": 1,
                              "results": [
                                {
                                  "id": "reg-un-1",
                                  "width": 1200,
                                  "height": 1800,
                                  "color": "#334455",
                                  "alt_description": "Cathedral nave sunlight",
                                  "urls": {
                                    "small": "https://images.unsplash.com/photo-reg-1?w=400",
                                    "regular": "https://images.unsplash.com/photo-reg-1?w=1080",
                                    "full": "https://images.unsplash.com/photo-reg-1?q=85"
                                  },
                                  "links": {
                                    "html": "https://unsplash.com/photos/reg-un-1",
                                    "download_location": "https://api.unsplash.com/photos/reg-un-1/download?ixid=reg99"
                                  },
                                  "user": {
                                    "name": "Caleb Vance",
                                    "links": { "html": "https://unsplash.com/@caleb" }
                                  }
                                }
                              ]
                            }
                        """.trimIndent()
                    )
                )
            }
        }

        val configProvider = configuredUnsplashOnly()
        var currentClockMs = 1_000_000L
        val unsplashProvider = UnsplashProvider(
            configProvider = configProvider,
            httpClient = httpClient,
            clockMs = { currentClockMs }
        )
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                unsplashProvider
            )
        )
        val processingManager = StockImageProcessingManager(
            providerRegistry = registry,
            binaryDownloader = OkHttpStockBinaryDownloader(OkHttpClient()),
            tempFileManager = tempFileManager
        )
        val handoffStore = StockSelectionHandoffStore()
        val browserVm = StockBrowserViewModel(registry, handoffStore)

        // 1. Search does NOT trigger tracking
        browserVm.onProviderFilterSelected(StockProviderFilter.UNSPLASH)
        browserVm.onQueryInputChanged("cathedral")
        browserVm.onSubmitSearch()
        awaitLooperCondition { browserVm.uiState.value.items.size == 1 && !browserVm.uiState.value.isLoading }
        assertEquals(1, httpClient.searchRequests.size)
        assertEquals(0, httpClient.trackingRequests.size)

        // 2. Preview open/dismiss does NOT trigger tracking
        val searchResultImage = browserVm.uiState.value.items.single()
        browserVm.onOpenPreview(searchResultImage)
        awaitLooperCondition { browserVm.uiState.value.previewImage != null }
        browserVm.onDismissPreview()
        awaitLooperCondition { browserVm.uiState.value.previewImage == null }
        assertEquals(0, httpClient.trackingRequests.size)

        // 3. Tapping "Continue to Use Background" creates typed handoff without premature tracking
        browserVm.onOpenPreview(searchResultImage)
        browserVm.onContinueToUseBackground(searchResultImage)
        awaitLooperCondition { handoffStore.pendingSelection.value != null }
        val firstHandoff = handoffStore.pendingSelection.value!!
        assertEquals(0, httpClient.trackingRequests.size)

        // 4. Failed tracking during confirmed insertion fails cleanly, preserves prior background, and is retryable
        val themesVm = BackgroundThemesViewModel(
            backgroundRepository = backgroundRepository,
            draftRepository = draftRepository,
            preferencesRepository = FakePreferencesRepository(),
            stockImageProcessingService = processingManager
        )
        themesVm.onProcessStockHandoff(firstHandoff) { handoffStore.clearPendingSelection() }
        awaitLooperCondition { themesVm.uiState.value.stockProcessing is StockProcessingUiState.Error }
        val errorState = themesVm.uiState.value.stockProcessing as StockProcessingUiState.Error
        assertTrue(errorState.isTrackingFailure)
        assertEquals(1, httpClient.trackingRequests.size)
        assertEquals(0, successfulTrackingCount)
        assertNotNull(handoffStore.pendingSelection.value)
        assertEquals(
            BackgroundSourceType.BUILT_IN,
            draftRepository.getActiveDraft().getOrThrow()!!.selectedBackgroundType
        )

        // Recomposition calling onProcessStockHandoff again with the same key must NOT auto-retry/loop
        themesVm.onProcessStockHandoff(firstHandoff) { handoffStore.clearPendingSelection() }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertEquals(1, httpClient.trackingRequests.size)

        // Retry after endpoint recovery -> succeeds once & inserts Unsplash background into draft
        failTracking = false
        themesVm.onRetryStockHandoff { handoffStore.clearPendingSelection() }
        awaitLooperCondition {
            handoffStore.pendingSelection.value == null &&
                themesVm.uiState.value.stockProcessing is StockProcessingUiState.Idle
        }
        assertEquals(2, httpClient.trackingRequests.size)
        assertEquals(1, successfulTrackingCount)

        val insertedDraft = draftRepository.getActiveDraft().getOrThrow()!!
        assertEquals(BackgroundSourceType.STOCK, insertedDraft.selectedBackgroundType)
        assertEquals("unsplash:reg-un-1", insertedDraft.selectedBackgroundId)
        assertEquals(exactVerse, insertedDraft.verseText)
        val trackedMeta = insertedDraft.editorState.stockBackground!!
        assertEquals(firstHandoff.selectionActionId, trackedMeta.trackedActionId)
        assertTrue(trackedMeta.isDownloadTracked)

        // Re-running retry or reprocessing the exact same handoff NEVER triggers a duplicate successful event
        themesVm.onRetryStockHandoff { handoffStore.clearPendingSelection() }
        assertTrue(processingManager.processConfirmedSelection(firstHandoff) is StockProcessingResult.Success)
        assertEquals(1, successfulTrackingCount)

        // 5. Typography edits, layout changes, saving to library, and re-saving same poster do NOT retrigger tracking
        val editorVm = PosterEditorViewModel(
            draftId = insertedDraft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = processingManager
        )
        awaitLooperCondition { editorVm.uiState.value.draft != null }

        editorVm.onFontFamilySelected(PosterFontFamily.PLUS_JAKARTA_SANS)
        editorVm.onFontSizeChanged(34f)
        editorVm.onBoldToggled(true)
        editorVm.onTextColorSelected(0xFFFDF5E6L)
        editorVm.applyLayoutPreset(EditorLayoutPreset.EDITORIAL)
        editorVm.onRetryLoadStockBackground()
        editorVm.flushSave()
        awaitLooperCondition { editorVm.uiState.value.editorState.layoutPreset == EditorLayoutPreset.EDITORIAL }
        assertEquals(1, successfulTrackingCount)

        // Save to library twice (even past dedup TTL clock advance)
        currentClockMs += 60L * 60L * 1000L // +1 hour past 15-min dedup TTL
        editorVm.onRequestSaveToLibrary()
        editorVm.onSavePosterTitleChanged("Psalm 23 Cathedral")
        editorVm.onConfirmSavePoster()
        awaitLooperCondition { editorVm.uiState.value.lastSavedPosterId != null && !editorVm.uiState.value.isSavingToLibrary }
        assertNull(editorVm.uiState.value.savePosterError)
        assertEquals(1, successfulTrackingCount)

        val savedPosterId = editorVm.uiState.value.lastSavedPosterId!!
        // Save another copy from the same draft
        editorVm.onRequestSaveToLibrary()
        editorVm.onSavePosterTitleChanged("Psalm 23 Cathedral Copy")
        editorVm.onConfirmSavePoster()
        awaitLooperCondition {
            editorVm.uiState.value.librarySaveBannerMessage?.contains("Copy") == true &&
                !editorVm.uiState.value.isSavingToLibrary
        }
        assertEquals(1, successfulTrackingCount)

        // 6. Repeated exports and sharing in Editor & Detail do NOT retrigger tracking (and stay blocked for static PNG)
        repeat(2) {
            editorVm.onExportToPictures()
            awaitLooperCondition { editorVm.uiState.value.exportSheetState.errorMessage != null }
            assertEquals(1, successfulTrackingCount)

            editorVm.onExportToDocumentUri(Uri.parse("content://example/tree/doc1"))
            awaitLooperCondition { !editorVm.uiState.value.exportSheetState.isExporting }
            assertEquals(1, successfulTrackingCount)

            editorVm.onSharePoster()
            awaitLooperCondition { !editorVm.uiState.value.exportSheetState.isSharing }
            assertEquals(1, successfulTrackingCount)
        }

        // 7. Reopening Editor on both draftId and savedPosterId, re-saving saved poster, and Detail export/share do NOT retrigger
        val reopenedDraftEditor = PosterEditorViewModel(
            draftId = insertedDraft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = processingManager
        )
        awaitLooperCondition { reopenedDraftEditor.uiState.value.draft != null }

        val reopenedSavedEditor = PosterEditorViewModel(
            draftId = "",
            savedPosterId = savedPosterId,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = processingManager
        )
        awaitLooperCondition { reopenedSavedEditor.uiState.value.draft != null }
        reopenedSavedEditor.onFontSizeChanged(36f)
        reopenedSavedEditor.onRequestSaveToLibrary()
        reopenedSavedEditor.flushSave()
        assertEquals(1, successfulTrackingCount)

        val detailVm = PosterDetailViewModel(
            posterId = savedPosterId,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = processingManager
        )
        awaitLooperCondition { detailVm.uiState.value.poster != null }
        detailVm.onExportToPictures()
        awaitLooperCondition { detailVm.uiState.value.exportSheetState.errorMessage != null }
        detailVm.onSharePoster()
        awaitLooperCondition { !detailVm.uiState.value.exportSheetState.isSharing }
        assertEquals(1, successfulTrackingCount)

        // 8. A genuinely NEW qualifying insertion of the same photo triggers a new tracking event
        browserVm.onOpenPreview(searchResultImage)
        browserVm.onContinueToUseBackground(searchResultImage)
        awaitLooperCondition { handoffStore.pendingSelection.value != null }
        val secondHandoff = handoffStore.pendingSelection.value!!
        assertNotEquals(firstHandoff.selectionActionId, secondHandoff.selectionActionId)
        assertEquals(1, successfulTrackingCount) // Still 1 until confirmed insertion executes

        themesVm.onProcessStockHandoff(secondHandoff) { handoffStore.clearPendingSelection() }
        awaitLooperCondition {
            handoffStore.pendingSelection.value == null &&
                themesVm.uiState.value.stockProcessing is StockProcessingUiState.Idle
        }
        assertEquals(2, successfulTrackingCount)
        assertEquals(3, httpClient.trackingRequests.size)
        val draftAfterSecondInsertion = draftRepository.getActiveDraft().getOrThrow()!!
        assertEquals(
            secondHandoff.selectionActionId,
            draftAfterSecondInsertion.editorState.stockBackground!!.trackedActionId
        )
        assertEquals(5, database.openHelper.readableDatabase.version)
    }

    @Test
    fun `save export and share cannot independently trigger download tracking on untracked Unsplash metadata`() = runBlocking {
        val httpClient = RecordingStockHttpClient {
            StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
        }
        val configProvider = configuredUnsplashOnly()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                UnsplashProvider(configProvider, httpClient)
            )
        )
        val processingManager = StockImageProcessingManager(
            providerRegistry = registry,
            binaryDownloader = OkHttpStockBinaryDownloader(OkHttpClient()),
            tempFileManager = tempFileManager
        )

        val untrackedMeta = StockPosterBackgroundMetadata(
            stableId = "unsplash:untracked-1",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "untracked-1",
            title = "Untracked Unsplash",
            previewUrl = "https://images.unsplash.com/photo-untracked?w=400",
            regularUrl = "https://images.unsplash.com/photo-untracked?w=1080",
            downloadUrl = "https://images.unsplash.com/photo-untracked?q=85",
            sourcePageUrl = "https://unsplash.com/photos/untracked-1",
            widthPx = 1080,
            heightPx = 1620,
            photographerName = "Caleb Vance",
            photographerProfileUrl = "https://unsplash.com/@caleb",
            attributionText = "Photo by Caleb Vance on Unsplash",
            licenseName = "Unsplash License",
            licenseUrl = "https://unsplash.com/license",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/untracked-1/download?ixid=test",
            requiresDownloadTracking = true,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true,
            trackedActionId = null
        )
        assertFalse(untrackedMeta.isDownloadTracked)

        // Direct guard call must reject rather than hitting /download
        val guardResult = processingManager.ensureTrackingForExportOrSave(untrackedMeta)
        assertTrue(guardResult is StockDownloadTrackingResult.ValidationError)
        assertEquals(0, httpClient.trackingRequests.size)

        // Saving draft with untracked Unsplash metadata must fail validation without firing /download
        val untrackedDraft = PosterDraft(
            id = "draft-untracked",
            verseText = "Walk by faith.",
            reference = "2 Corinthians 5:7",
            selectedBackgroundId = untrackedMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = untrackedMeta)
        )
        draftRepository.saveDraft(untrackedDraft).getOrThrow()

        val editorVm = PosterEditorViewModel(
            draftId = untrackedDraft.id,
            draftRepository = draftRepository,
            posterRepository = posterRepository,
            backgroundRepository = backgroundRepository,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = processingManager
        )
        awaitLooperCondition { editorVm.uiState.value.draft != null }

        editorVm.onRequestSaveToLibrary()
        editorVm.onSavePosterTitleChanged("Should Not Fire Tracking")
        editorVm.onConfirmSavePoster()
        awaitLooperCondition { editorVm.uiState.value.savePosterError != null }
        assertNull(editorVm.uiState.value.lastSavedPosterId)

        editorVm.onExportToPictures()
        awaitLooperCondition { editorVm.uiState.value.exportSheetState.errorMessage != null }
        editorVm.onSharePoster()
        awaitLooperCondition { !editorVm.uiState.value.exportSheetState.isSharing }

        assertEquals(0, httpClient.trackingRequests.size)
    }

    private fun configuredUnsplashOnly(): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = false,
                    authMode = StockProviderAuthMode.Unconfigured
                ),
                StockImageProvider.OPENVERSE to StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = false,
                    authMode = StockProviderAuthMode.Unconfigured
                ),
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dev-unsplash-key"))
                )
            )
        )
    }

    private fun awaitLooperCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting for condition", predicate())
    }
}
