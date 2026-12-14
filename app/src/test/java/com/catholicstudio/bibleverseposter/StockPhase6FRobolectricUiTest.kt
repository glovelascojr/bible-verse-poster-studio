package com.catholicstudio.bibleverseposter

import android.content.Context
import android.os.Looper
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.core.theme.BibleVersePosterTheme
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
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorScreen
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockImagePreviewSheet
import com.catholicstudio.bibleverseposter.ui.screens.stock.rememberEphemeralStockImageLoader
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesScreen
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class StockPhase6FRobolectricUiTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var context: Context
    private lateinit var database: PosterDatabase

    private class FakeStockHttpClient : StockHttpClient {
        override val config = StockNetworkConfig()
        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            return StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
        }
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val prefs = MutableStateFlow(StudioPreferences())
        override fun observePreferences(): Flow<StudioPreferences> = prefs
        override suspend fun setThemeMode(themeMode: AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BackgroundBitmapCache.clearStockEntries()
        File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).deleteRecursively()
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        BackgroundBitmapCache.clearStockEntries()
        File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).deleteRecursively()
        database.close()
    }

    @Test
    fun `BackgroundThemesScreen shows processing error dialog and retries cleanly into Editor draft`() {
        val exactVerse = "“Be still, and know that I am God.”\n— Psalm 46:10"
        val draftRepo = LocalDraftRepository(database.posterDraftDao())
        val bgRepo = LocalBackgroundRepository(
            database.importedBackgroundDao(),
            database.posterDraftDao(),
            database.posterDao(),
            ImportedBackgroundStorageManager(context)
        )
        runBlocking {
            draftRepo.saveDraft(
                PosterDraft(
                    id = "themes-stock-draft",
                    verseText = exactVerse,
                    reference = "Psalm 46:10",
                    selectedBackgroundId = BuiltInBackgroundCatalog.all.first().id,
                    selectedBackgroundType = BackgroundSourceType.BUILT_IN
                )
            ).getOrThrow()
        }

        var failBinary = true
        val pngBytes = createPngBytes(480, 640)
        val binaryClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (failBinary) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(502)
                        .message("Bad Gateway")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(pngBytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            }
            .build()
        val configProvider = configuredProviders()
        val fakeHttp = FakeStockHttpClient()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, fakeHttp),
                OpenverseProvider(configProvider, fakeHttp),
                UnsplashProvider(configProvider, fakeHttp)
            )
        )
        val manager = StockImageProcessingManager(
            registry,
            OkHttpStockBinaryDownloader(binaryClient),
            StockTempFileManager(context)
        )
        val themesVm = BackgroundThemesViewModel(
            backgroundRepository = bgRepo,
            draftRepository = draftRepo,
            preferencesRepository = FakePreferencesRepository(),
            stockImageProcessingService = manager
        )
        val handoffStore = StockSelectionHandoffStore()
        val handoff = StockImageSelectionHandoff(
            stockImage = StockImage.createValidated(
                provider = StockImageProvider.OPENVERSE,
                providerImageId = "ui-retry-1",
                title = "Peaceful Chapel",
                previewUrl = "https://cdn.example.org/openverse/chapel_640.png",
                regularUrl = "https://cdn.example.org/openverse/chapel_1280.png",
                downloadUrl = "https://cdn.example.org/openverse/chapel_orig.png",
                sourcePageUrl = "https://openverse.org/image/ui-retry-1",
                widthPx = 1080,
                heightPx = 1440,
                dominantColorHex = "#332211",
                tags = listOf("chapel"),
                attribution = StockImageAttribution.createSafe(
                    StockImageProvider.OPENVERSE,
                    "Lucia",
                    "https://commons.example.org/@lucia",
                    "https://openverse.org/image/ui-retry-1"
                ),
                licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo(
                    rawLicense = "by",
                    rawLicenseVersion = "4.0",
                    rawLicenseUrl = "https://creativecommons.org/licenses/by/4.0/"
                )
            ).getOrThrow(),
            resolvedDownloadUrl = "https://cdn.example.org/openverse/chapel_1280.png",
            targetMaxEdgePx = 1080,
            requiresDownloadTracking = false,
            downloadTrackingEndpoint = null,
            attributionText = "Image by Lucia (CC BY 4.0) via Openverse"
        )
        handoffStore.setPendingSelection(handoff)

        val openedDraftIds = mutableListOf<String>()

        composeTestRule.setContent {
            BibleVersePosterTheme {
                val uiState by themesVm.uiState.collectAsStateWithLifecycle()
                val pending by handoffStore.pendingSelection.collectAsStateWithLifecycle()
                LaunchedEffect(themesVm) {
                    themesVm.openEditorForDraftEvents.collect { openedDraftIds.add(it) }
                }
                BackgroundThemesScreen(
                    uiState = uiState,
                    onFilterSelected = themesVm::onFilterSelected,
                    onSearchQueryChanged = themesVm::onSearchQueryChanged,
                    onPreviewItem = themesVm::onPreviewItem,
                    onDismissPreview = themesVm::onDismissPreview,
                    onSelectBackground = themesVm::onSelectBackground,
                    onImportUriSelected = themesVm::onImportUriSelected,
                    onRequestRename = themesVm::onRequestRename,
                    onRenameInputChanged = themesVm::onRenameInputChanged,
                    onConfirmRename = themesVm::onConfirmRename,
                    onDismissRename = themesVm::onDismissRename,
                    onRequestDelete = themesVm::onRequestDelete,
                    onConfirmDelete = themesVm::onConfirmDelete,
                    onDismissDelete = themesVm::onDismissDelete,
                    onDismissFeedback = themesVm::onDismissFeedback,
                    pendingStockHandoff = pending,
                    onDismissStockHandoff = handoffStore::clearPendingSelection,
                    onProcessStockHandoff = themesVm::onProcessStockHandoff,
                    onRetryStockHandoff = { themesVm.onRetryStockHandoff(handoffStore::clearPendingSelection) },
                    onCancelStockHandoff = { themesVm.onCancelStockHandoff(handoffStore::clearPendingSelection) }
                )
            }
        }

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runCatching {
                composeTestRule.onNodeWithTag("themes_stock_error_card").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // Flip network recovery and retry
        failBinary = false
        composeTestRule.onNodeWithTag("themes_stock_retry_button").performClick()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            openedDraftIds.isNotEmpty()
        }

        assertEquals(listOf("themes-stock-draft"), openedDraftIds)
        assertNull(handoffStore.pendingSelection.value)
        val saved = runBlocking { draftRepo.getActiveDraft().getOrThrow()!! }
        assertEquals(exactVerse, saved.verseText)
        assertEquals(BackgroundSourceType.STOCK, saved.selectedBackgroundType)
        assertEquals("openverse:ui-retry-1", saved.selectedBackgroundId)
    }

    @Test
    fun `StockImagePreviewSheet disables editor continue for Pixabay preview-only and enables for Unsplash`() {
        val pixabayImage = StockImage.createValidated(
            provider = StockImageProvider.PIXABAY,
            providerImageId = "px-sheet-1",
            title = "Amber Sky",
            previewUrl = "https://cdn.pixabay.com/photo/amber_640.png",
            regularUrl = "https://cdn.pixabay.com/photo/amber_1280.png",
            downloadUrl = null,
            sourcePageUrl = "https://pixabay.com/photos/amber-1/",
            widthPx = 1080,
            heightPx = 1440,
            dominantColorHex = "#332211",
            tags = listOf("sky"),
            attribution = StockImageAttribution.createSafe(
                StockImageProvider.PIXABAY,
                "Teresa",
                null,
                "https://pixabay.com/photos/amber-1/"
            ),
            licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo()
        ).getOrThrow()
        val unsplashImage = StockImage.createValidated(
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "un-sheet-2",
            title = "Quiet Valley",
            previewUrl = "https://images.unsplash.com/photo-un2?w=400",
            regularUrl = "https://images.unsplash.com/photo-un2?w=1080",
            downloadUrl = "https://images.unsplash.com/photo-un2?q=85",
            sourcePageUrl = "https://unsplash.com/photos/un-sheet-2",
            widthPx = 1080,
            heightPx = 1440,
            dominantColorHex = "#223344",
            tags = listOf("valley"),
            attribution = StockImageAttribution.createSafe(
                StockImageProvider.UNSPLASH,
                "Thomas Merton",
                "https://unsplash.com/@tmerton",
                "https://unsplash.com/photos/un-sheet-2"
            ),
            licenseInfo = UnsplashCompliancePolicy.defaultLicenseInfo(),
            downloadTrackingToken = "https://api.unsplash.com/photos/un-sheet-2/download?ixid=xyz"
        ).getOrThrow()

        val activeImage = androidx.compose.runtime.mutableStateOf(pixabayImage)
        composeTestRule.setContent {
            BibleVersePosterTheme {
                val loader = rememberEphemeralStockImageLoader()
                StockImagePreviewSheet(
                    image = activeImage.value,
                    imageLoader = loader,
                    onDismiss = {},
                    onContinueToUseBackground = {}
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_preview_policy_restriction_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .assertIsNotEnabled()

        activeImage.value = unsplashImage
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("stock_preview_policy_restriction_notice").assertDoesNotExist()
        composeTestRule.onNodeWithTag("stock_preview_unsplash_notice")
            .performScrollTo()
            .assertIsDisplayed()
        composeTestRule.onNodeWithTag("stock_preview_continue_button")
            .performScrollTo()
            .assertIsEnabled()
    }

    @Test
    fun `PosterEditorScreen enforces Openverse reload recovery and locked credit while Unsplash hotlinks without caching bytes and blocks static export`() {
        val draftRepo = LocalDraftRepository(database.posterDraftDao())
        val bgRepo = LocalBackgroundRepository(
            database.importedBackgroundDao(),
            database.posterDraftDao(),
            database.posterDao(),
            ImportedBackgroundStorageManager(context)
        )
        val tempManager = StockTempFileManager(context)
        val renderer = PosterExportRenderer(context, tempManager)
        val storageManager = PosterStorageManager(context, renderer)
        val shareHelper = PosterShareHelper(context)
        val posterRepo = LocalPosterRepository(database.posterDao(), bgRepo, storageManager)

        var allowReloadSuccess = false
        val pngBytes = createPngBytes(480, 640)
        val binaryClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (!allowReloadSuccess) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Offline")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(pngBytes.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            }
            .build()
        val configProvider = configuredProviders()
        val fakeHttp = FakeStockHttpClient()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, fakeHttp),
                OpenverseProvider(configProvider, fakeHttp),
                UnsplashProvider(configProvider, fakeHttp)
            )
        )
        val manager = StockImageProcessingManager(
            registry,
            OkHttpStockBinaryDownloader(binaryClient),
            tempManager
        )

        val openverseMeta = StockPosterBackgroundMetadata(
            stableId = "openverse:ov-editor-1",
            provider = StockImageProvider.OPENVERSE,
            providerImageId = "ov-editor-1",
            title = "Amber Sky",
            previewUrl = "https://cdn.example.org/openverse/amber_640.png",
            regularUrl = "https://cdn.example.org/openverse/amber_1280.png",
            downloadUrl = "https://cdn.example.org/openverse/amber_orig.png",
            sourcePageUrl = "https://openverse.org/image/ov-editor-1",
            widthPx = 1080,
            heightPx = 1440,
            photographerName = "Teresa",
            photographerProfileUrl = "https://commons.example.org/@teresa",
            attributionText = "Image by Teresa (CC BY 4.0) via Openverse",
            licenseName = "CC BY 4.0",
            licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
            downloadTrackingEndpoint = null,
            requiresDownloadTracking = false,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true
        )
        val openverseDraft = PosterDraft(
            id = "editor-openverse",
            verseText = "The Lord is my light.",
            reference = "Psalm 27:1",
            selectedBackgroundId = openverseMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = openverseMeta)
        )
        runBlocking { draftRepo.saveDraft(openverseDraft).getOrThrow() }

        val openverseVm = PosterEditorViewModel(
            draftId = openverseDraft.id,
            draftRepository = draftRepo,
            posterRepository = posterRepo,
            backgroundRepository = bgRepo,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = manager
        )

        val invalidUnsplashMeta = StockPosterBackgroundMetadata(
            stableId = "unsplash:invalid-local",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "invalid-local",
            title = "Local Disallowed",
            previewUrl = "file:///sdcard/local_copy.jpg",
            regularUrl = null,
            downloadUrl = null,
            sourcePageUrl = "https://unsplash.com/photos/invalid-local",
            widthPx = 1080,
            heightPx = 1440,
            photographerName = "Thomas Merton",
            photographerProfileUrl = null,
            attributionText = "Photo by Thomas Merton on Unsplash",
            licenseName = "Unsplash License",
            licenseUrl = "https://unsplash.com/license",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/invalid-local/download?ixid=xyz",
            requiresDownloadTracking = true,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true,
            trackedActionId = "tracked-invalid-1"
        )
        val invalidUnsplashDraft = PosterDraft(
            id = "editor-unsplash-invalid",
            verseText = "Walk in the light.",
            reference = "1 John 1:7",
            selectedBackgroundId = invalidUnsplashMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = invalidUnsplashMeta)
        )
        val validUnsplashMeta = invalidUnsplashMeta.copy(
            stableId = "unsplash:un-editor-2",
            providerImageId = "un-editor-2",
            title = "Quiet Valley",
            previewUrl = "https://images.unsplash.com/photo-un2?w=400",
            regularUrl = "https://images.unsplash.com/photo-un2?w=1080",
            downloadUrl = "https://images.unsplash.com/photo-un2?q=85",
            sourcePageUrl = "https://unsplash.com/photos/un-editor-2",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/un-editor-2/download?ixid=xyz",
            trackedActionId = "tracked-valid-2"
        )
        val validUnsplashDraft = invalidUnsplashDraft.copy(
            id = "editor-unsplash-valid",
            selectedBackgroundId = validUnsplashMeta.stableId,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = validUnsplashMeta)
        )
        runBlocking {
            draftRepo.saveDraft(invalidUnsplashDraft).getOrThrow()
            draftRepo.saveDraft(validUnsplashDraft).getOrThrow()
        }

        val invalidUnsplashVm = PosterEditorViewModel(
            draftId = invalidUnsplashDraft.id,
            draftRepository = draftRepo,
            posterRepository = posterRepo,
            backgroundRepository = bgRepo,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = manager
        )
        val validUnsplashVm = PosterEditorViewModel(
            draftId = validUnsplashDraft.id,
            draftRepository = draftRepo,
            posterRepository = posterRepo,
            backgroundRepository = bgRepo,
            preferencesRepository = FakePreferencesRepository(),
            storageManager = storageManager,
            shareHelper = shareHelper,
            stockImageProcessingService = manager
        )

        val activeVmState = androidx.compose.runtime.mutableStateOf(openverseVm)

        composeTestRule.setContent {
            val currentVm = activeVmState.value
            val uiState by currentVm.uiState.collectAsStateWithLifecycle()
            BibleVersePosterTheme {
                PosterEditorScreen(
                    uiState = uiState,
                    onBackClick = {},
                    onBrowseThemesClick = {},
                    onUndo = currentVm::undo,
                    onRedo = currentVm::redo,
                    onRequestResetPreset = currentVm::onRequestResetToPreset,
                    onDismissResetPreset = currentVm::onDismissResetToPreset,
                    onConfirmResetPreset = currentVm::confirmResetDesignToSelectedPreset,
                    onRequestSaveToLibrary = currentVm::onRequestSaveToLibrary,
                    onSavePosterTitleChanged = currentVm::onSavePosterTitleChanged,
                    onDismissSavePosterDialog = currentVm::onDismissSavePosterDialog,
                    onConfirmSavePoster = currentVm::onConfirmSavePoster,
                    onDismissLibraryBanner = currentVm::onDismissLibraryBanner,
                    onOpenSavedPosterDetail = {},
                    onOpenExportSheet = currentVm::onOpenExportSheet,
                    onDismissExportSheet = currentVm::onDismissExportSheet,
                    onExportToPictures = currentVm::onExportToPictures,
                    onExportToDocumentUri = currentVm::onExportToDocumentUri,
                    onSharePoster = currentVm::onSharePoster,
                    onDocumentPickerLaunched = currentVm::onDocumentPickerLaunched,
                    onShareIntentConsumed = currentVm::onShareIntentConsumed,
                    onReportExportError = currentVm::onReportExportError,
                    onTabSelected = currentVm::onControlTabSelected,
                    onBlockSelected = currentVm::onSelectTextBlock,
                    onDragTransformStart = currentVm::onBeginInteractiveTransform,
                    onDragBlock = currentVm::onDragBlock,
                    onResizeBlock = currentVm::onResizeBlock,
                    onDragTransformEnd = currentVm::onEndInteractiveTransform,
                    onPresetSelected = currentVm::applyLayoutPreset,
                    onFontSelected = currentVm::onFontFamilySelected,
                    onFontSizeChanged = currentVm::onFontSizeChanged,
                    onBoldToggled = currentVm::onBoldToggled,
                    onItalicToggled = currentVm::onItalicToggled,
                    onTextAlignSelected = currentVm::onTextAlignSelected,
                    onTextColorSelected = currentVm::onTextColorSelected,
                    onLineSpacingChanged = currentVm::onLineSpacingChanged,
                    onLetterSpacingChanged = currentVm::onLetterSpacingChanged,
                    onTextOpacityChanged = currentVm::onTextOpacityChanged,
                    onBlockPositionChanged = currentVm::onBlockPositionChanged,
                    onCenterBlockHorizontally = {},
                    onTextEffectsChanged = currentVm::onTextEffectsChanged,
                    onDecorChanged = currentVm::onDecorativeElementsChanged,
                    onBackgroundAdjustmentsChanged = currentVm::onBackgroundAdjustmentsChanged,
                    onAspectRatioSelected = currentVm::onAspectRatioSelected,
                    onCustomAspectRatioChanged = currentVm::onCustomAspectRatioChanged,
                    onResetBlockStyle = currentVm::resetCurrentBlockStyle,
                    onResetBlockPosition = currentVm::resetCurrentBlockPosition,
                    onResetBackgroundAdjustments = currentVm::resetBackgroundAdjustments,
                    onToggleStockCreditVisibility = currentVm::onToggleStockCreditVisibility,
                    onRetryLoadStockBackground = currentVm::onRetryLoadStockBackground
                )
            }
        }

        // 1. Openverse offline -> unavailable banner + locked credit note + reload recovery
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runCatching {
                composeTestRule.onNodeWithTag("editor_stock_unavailable_banner").assertIsDisplayed()
                composeTestRule.onNodeWithTag("poster_stock_unavailable_overlay").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }
        composeTestRule.onNodeWithTag("editor_tabs_row")
            .performScrollToNode(hasTestTag("editor_tab_background"))
        composeTestRule.onNodeWithTag("editor_tab_background").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_stock_attribution_card").assertIsDisplayed()
        composeTestRule.onNodeWithText("Image by Teresa (CC BY 4.0) via Openverse").assertIsDisplayed()
        composeTestRule.onNodeWithTag("editor_stock_credit_toggle").assertDoesNotExist()
        composeTestRule.onNodeWithTag("editor_stock_credit_required_note")
            .performScrollTo()
            .assertIsDisplayed()

        allowReloadSuccess = true
        composeTestRule.onNodeWithTag("editor_stock_reload_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            openverseVm.uiState.value.stockBackgroundAvailable &&
                !openverseVm.uiState.value.isReloadingStockBackground
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("editor_stock_unavailable_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("poster_stock_unavailable_overlay").assertDoesNotExist()

        // 2. Unsplash with non-Unsplash file:// URL -> rejected for hotlinking, unavailable banner + overlay shown
        activeVmState.value = invalidUnsplashVm
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            runCatching {
                composeTestRule.onNodeWithTag("editor_stock_unavailable_banner").assertIsDisplayed()
                composeTestRule.onNodeWithTag("poster_stock_unavailable_overlay").assertIsDisplayed()
                true
            }.getOrDefault(false)
        }

        // 3. Unsplash with valid Unsplash HTTPS URL -> renders via hotlinked Coil surface without local raster cache, and blocks PNG export
        activeVmState.value = validUnsplashVm
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            validUnsplashVm.uiState.value.draft?.id == validUnsplashDraft.id &&
                validUnsplashVm.uiState.value.stockBackgroundAvailable
        }
        composeTestRule.waitForIdle()
        assertNull(BackgroundBitmapCache.getCachedStockImageBitmap(validUnsplashMeta.stableId, 720))
        composeTestRule.onNodeWithTag("editor_stock_unavailable_banner").assertDoesNotExist()
        composeTestRule.onNodeWithTag("poster_stock_hotlinked_image").assertIsDisplayed()

        composeTestRule.onNodeWithTag("editor_export_share_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("export_stock_attribution_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("Attribution: Photo by Thomas Merton on Unsplash")
            .assertIsDisplayed()

        composeTestRule.onNodeWithTag("export_save_pictures_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            validUnsplashVm.uiState.value.exportSheetState.errorMessage != null
        }
        composeTestRule.onNodeWithText(
            "Unsplash terms do not allow exporting this image into a static PNG file."
        ).assertIsDisplayed()
    }

    private fun configuredProviders(): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dev-px"))
                ),
                StockImageProvider.OPENVERSE to StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = true,
                    authMode = StockProviderAuthMode.PublicAnonymous
                ),
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dev-un"))
                )
            )
        )
    }

    private fun createPngBytes(width: Int, height: Int): ByteArray {
        val image = java.awt.image.BufferedImage(
            width,
            height,
            java.awt.image.BufferedImage.TYPE_INT_RGB
        )
        val graphics = image.createGraphics()
        graphics.color = java.awt.Color(48, 24, 34)
        graphics.fillRect(0, 0, width, height)
        graphics.dispose()
        val out = ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", out)
        return out.toByteArray()
    }
}
