package com.catholicstudio.bibleverseposter

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.local.db.PosterEditorStateCodec
import com.catholicstudio.bibleverseposter.data.local.export.PosterExportRenderer
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.StockImageProcessingManager
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockBinaryDownloader
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockBinaryDownloadResult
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
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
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
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundUnavailableException
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockProcessingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.screens.editor.PosterEditorViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import com.catholicstudio.bibleverseposter.ui.screens.themes.BackgroundThemesViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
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
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class StockPhase6FIntegrationTest {

    private lateinit var context: Context
    private lateinit var database: PosterDatabase

    private class FakeStockHttpClient(
        private val handler: suspend (StockHttpRequest) -> StockHttpResult
    ) : StockHttpClient {
        override val config = StockNetworkConfig()
        val requests = mutableListOf<StockHttpRequest>()

        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            requests.add(request)
            return handler(request)
        }
    }

    private class FakePreferencesRepository : PreferencesRepository {
        private val prefs = MutableStateFlow(StudioPreferences())
        override fun observePreferences(): Flow<StudioPreferences> = prefs
        override suspend fun setThemeMode(themeMode: com.catholicstudio.bibleverseposter.domain.model.AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        BackgroundBitmapCache.clearStockEntries()
        cleanupDirectories()
        database = Room.inMemoryDatabaseBuilder(context, PosterDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun tearDown() {
        BackgroundBitmapCache.clearStockEntries()
        database.close()
        cleanupDirectories()
    }

    private fun cleanupDirectories() {
        File(context.cacheDir, StockTempFileManager.TEMP_DIR_NAME).deleteRecursively()
        File(context.filesDir, "imported_backgrounds").deleteRecursively()
        File(context.filesDir, "saved_posters").deleteRecursively()
        File(context.filesDir, "poster_thumbnails").deleteRecursively()
        File(context.cacheDir, "shared_exports").deleteRecursively()
    }

    @Test
    fun `independent provider capabilities enforce distinct Pixabay Openverse and Unsplash rules`() {
        val pixabay = PixabayCompliancePolicy.capabilities
        val openverse = OpenverseCompliancePolicy.capabilities
        val unsplash = UnsplashCompliancePolicy.capabilities

        assertTrue(pixabay.allowsRemotePreview)
        assertFalse(pixabay.allowsImageByteFetch)
        assertFalse(pixabay.allowsTemporaryProcessing)
        assertFalse(pixabay.allowsBoundedMemoryCache)
        assertFalse(pixabay.allowsTemporaryDiskStorage)
        assertFalse(pixabay.allowsExportEmbedding)
        assertFalse(pixabay.requiresDownloadTracking)
        assertEquals(0L, pixabay.maxTempRetentionMs)

        assertTrue(openverse.allowsRemotePreview)
        assertTrue(openverse.allowsImageByteFetch)
        assertTrue(openverse.allowsTemporaryProcessing)
        assertTrue(openverse.allowsBoundedMemoryCache)
        assertFalse(openverse.allowsTemporaryDiskStorage)
        assertTrue(openverse.allowsExportEmbedding)
        assertFalse(openverse.allowsUserToHideExportCredit)
        assertTrue(openverse.requiresVisibleExportCredit)
        assertFalse(openverse.requiresDownloadTracking)
        assertEquals(0L, openverse.maxTempRetentionMs)

        assertTrue(unsplash.allowsRemotePreview)
        assertFalse(unsplash.allowsImageByteFetch)
        assertFalse(unsplash.allowsTemporaryProcessing)
        assertFalse(unsplash.allowsBoundedMemoryCache)
        assertFalse(unsplash.allowsTemporaryDiskStorage)
        assertFalse(unsplash.allowsExportEmbedding)
        assertFalse(unsplash.allowsUserToHideExportCredit)
        assertTrue(unsplash.requiresVisibleExportCredit)
        assertTrue(unsplash.requiresDownloadTracking)
        assertTrue(unsplash.requiresHotlinkingForRemoteDisplay)
        assertEquals(0L, unsplash.maxTempRetentionMs)

        listOf(pixabay, openverse, unsplash).forEach { cap ->
            assertFalse(cap.allowsPermanentByteStorageInOfflineLibrary)
            assertFalse(cap.allowsPermanentHotlinking)
            assertFalse(cap.allowsStandaloneRedistribution)
        }
    }

    @Test
    fun `binary downloader and bitmap validator reject unsafe URLs redirects invalid MIME oversize payloads bad dimensions and honor cancellation`() = runTest {
        val tinyPng = createPngBytes(32, 32)
        val validPng = createPngBytes(480, 640)
        val oversized = ByteArray(2048) { 0x42 }

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val urlStr = req.url.toString()
                when {
                    urlStr.contains("redirect") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(302)
                        .message("Found")
                        .header("Location", "https://cdn.pixabay.com/other.png")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                    urlStr.contains("html") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "text/html; charset=utf-8")
                        .body("<html>not image</html>".toResponseBody("text/html".toMediaType()))
                        .build()
                    urlStr.contains("masquerade") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/jpeg")
                        .body("<html>fake jpeg</html>".toResponseBody("image/jpeg".toMediaType()))
                        .build()
                    urlStr.contains("oversize") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(oversized.toResponseBody("image/png".toMediaType()))
                        .build()
                    urlStr.contains("tiny") -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(tinyPng.toResponseBody("image/png".toMediaType()))
                        .build()
                    urlStr.contains("slow") -> {
                        Thread.sleep(600L)
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(200)
                            .message("OK")
                            .header("Content-Type", "image/png")
                            .body(validPng.toResponseBody("image/png".toMediaType()))
                            .build()
                    }
                    else -> Response.Builder()
                        .request(req)
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(validPng.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            }
            .followRedirects(false)
            .followSslRedirects(false)
            .build()

        val downloader = OkHttpStockBinaryDownloader(callFactory = client)
        val allowlist = PixabayCompliancePolicy.allowedHostSuffixes

        // Non-HTTPS URL blocked
        val httpBlocked = downloader.downloadImageBytes("http://cdn.pixabay.com/photo.png", allowlist)
        assertTrue(httpBlocked is StockBinaryDownloadResult.Failure)

        // Untrusted host blocked
        val hostBlocked = downloader.downloadImageBytes("https://evil.example.org/photo.png", allowlist)
        assertTrue(hostBlocked is StockBinaryDownloadResult.Failure)

        // HTTP 302 redirect blocked
        val redirectBlocked = downloader.downloadImageBytes("https://cdn.pixabay.com/redirect.png", allowlist)
        assertTrue(redirectBlocked is StockBinaryDownloadResult.Failure)
        assertEquals(302, (redirectBlocked as StockBinaryDownloadResult.Failure).httpStatusCode)

        // Non-image Content-Type blocked
        val mimeBlocked = downloader.downloadImageBytes("https://cdn.pixabay.com/html.png", allowlist)
        assertTrue(mimeBlocked is StockBinaryDownloadResult.Failure)

        // Stream exceeding maxBytes rejected
        val oversizeBlocked = downloader.downloadImageBytes(
            url = "https://cdn.pixabay.com/oversize.png",
            allowedHostSuffixes = allowlist,
            maxBytes = 1024L
        )
        assertTrue(oversizeBlocked is StockBinaryDownloadResult.Failure)

        // Corrupt HTML bytes claiming to be image/jpeg rejected by magic byte sniffer
        val masqueradePayload = downloader.downloadImageBytes("https://cdn.pixabay.com/masquerade.jpg", allowlist)
        assertTrue(masqueradePayload is StockBinaryDownloadResult.Success)
        val decodedMasquerade = BackgroundBitmapCache.decodeValidatedStockBitmap(
            bytes = (masqueradePayload as StockBinaryDownloadResult.Success).payload.bytes
        )
        assertTrue(decodedMasquerade.isFailure)

        // Tiny <64px image rejected by minimum bounds check
        val tinyPayload = downloader.downloadImageBytes("https://cdn.pixabay.com/tiny.png", allowlist)
        assertTrue(tinyPayload is StockBinaryDownloadResult.Success)
        val decodedTiny = BackgroundBitmapCache.decodeValidatedStockBitmap(
            bytes = (tinyPayload as StockBinaryDownloadResult.Success).payload.bytes
        )
        assertTrue(decodedTiny.isFailure)

        // Cancellation interrupts active download cleanly
        val slowJob = async {
            downloader.downloadImageBytes("https://cdn.pixabay.com/slow.png", allowlist)
        }
        delay(60L)
        slowJob.cancel(CancellationException("User cancelled"))
        val thrown = runCatching { slowJob.await() }.exceptionOrNull()
        assertTrue(thrown is CancellationException)
    }

    @Test
    fun `large stock image is downsampled safely within 2048px ceiling`() {
        val largePng = createPngBytes(2600, 2000)
        val result = BackgroundBitmapCache.decodeValidatedStockBitmap(
            bytes = largePng,
            maxEdgePx = BackgroundBitmapCache.MAX_STOCK_SAMPLED_EDGE_PX,
            preferRgb565 = true
        )
        assertTrue(result.isSuccess)
        val decoded = result.getOrThrow()
        assertEquals(2600, decoded.widthPx)
        assertEquals(2000, decoded.heightPx)
        assertTrue(maxOf(decoded.bitmap.width, decoded.bitmap.height) <= 2048)
        decoded.bitmap.recycle()
    }

    @Test
    fun `compliance boundaries forbid disk temp files for all providers enforce Pixabay preview-only Openverse memory-only and Unsplash hotlink-only`() = runTest {
        var currentNowMs = 1_000_000L
        val tempManager = StockTempFileManager(context = context, clockMs = { currentNowMs })
        val validPng = createPngBytes(480, 640)
        val binaryRequestCount = AtomicInteger(0)

        val binaryClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                binaryRequestCount.incrementAndGet()
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .body(validPng.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
        val downloader = OkHttpStockBinaryDownloader(callFactory = binaryClient)
        val trackingUrls = mutableListOf<String>()
        val httpClient = FakeStockHttpClient { req ->
            trackingUrls.add(req.url)
            StockHttpResult.Success(StockHttpResponse(200, """{"url":"https://images.unsplash.com/tracked"}"""))
        }
        val configProvider = configuredAllProviders()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                UnsplashProvider(configProvider, httpClient)
            )
        )
        val manager = StockImageProcessingManager(registry, downloader, tempManager)

        val pixabayImg = createSampleStockImage(StockImageProvider.PIXABAY, "px-1")
        val openverseImg = createSampleStockImage(StockImageProvider.OPENVERSE, "ov-1")
        val unsplashImg = createSampleStockImage(StockImageProvider.UNSPLASH, "un-1")

        // 1. Pixabay -> blocked cleanly as search-preview-only (0 binary downloads, 0 disk files)
        val pxRes = manager.processConfirmedSelection(toHandoff(pixabayImg))
        assertTrue(pxRes is StockProcessingResult.Failure)
        assertEquals(0, binaryRequestCount.get())
        assertEquals(0, tempManager.listStoredFileCount())

        // 2. Openverse (CC BY 4.0) -> downloads/decodes to memory cache only (0 disk temp files)
        val ovRes = manager.processConfirmedSelection(toHandoff(openverseImg))
        assertTrue(ovRes is StockProcessingResult.Success)
        assertEquals(1, binaryRequestCount.get())
        assertEquals(0, tempManager.listStoredFileCount())
        assertNotNull(BackgroundBitmapCache.getCachedStockImageBitmap(openverseImg.stableId, 720))

        // 3. Unsplash -> validates hotlink, triggers download_location, ZERO binary downloads, ZERO cache entries
        val unHandoff = toHandoff(unsplashImg)
        val unRes = manager.processConfirmedSelection(unHandoff)
        assertTrue(unRes is StockProcessingResult.Success)
        val unMeta = (unRes as StockProcessingResult.Success).metadata
        assertEquals(unHandoff.selectionActionId, unMeta.trackedActionId)
        assertTrue(unMeta.isDownloadTracked)
        assertEquals(1, binaryRequestCount.get())
        assertEquals(0, tempManager.listStoredFileCount())
        assertNull(BackgroundBitmapCache.getCachedStockImageBitmap(unsplashImg.stableId, 720))
        assertEquals(1, trackingUrls.size)
        assertEquals(unsplashImg.downloadTrackingToken, trackingUrls.first())

        // Zero files leaked to imported_backgrounds or saved_posters
        assertEquals(0, File(context.filesDir, "imported_backgrounds").listFiles()?.size ?: 0)
        assertEquals(0, File(context.filesDir, "saved_posters").listFiles()?.size ?: 0)
        assertEquals(0, database.importedBackgroundDao().observeAllImportedBackgrounds().first().size)

        // Evict Openverse memory cache -> offline resolve fails cleanly (no raw disk cache), online re-fetches to memory
        BackgroundBitmapCache.clearStockEntries()
        val ovMeta = (ovRes as StockProcessingResult.Success).metadata

        val ovOffline = manager.resolveForRendering(ovMeta, maxEdgePx = 720, allowNetworkFetch = false)
        assertTrue(ovOffline.isFailure)
        assertTrue(ovOffline.exceptionOrNull() is StockBackgroundUnavailableException)

        val ovOnline = manager.resolveForRendering(ovMeta, maxEdgePx = 720, allowNetworkFetch = true)
        assertTrue(ovOnline.isSuccess)
        ovOnline.getOrNull()?.recycle()
        assertEquals(0, tempManager.listStoredFileCount())

        // Unsplash never fetches image bytes via resolveForRendering
        val unResolve = manager.resolveForRendering(unMeta, maxEdgePx = 720, allowNetworkFetch = true)
        assertTrue(unResolve.isFailure)
        assertTrue(unResolve.exceptionOrNull() is StockBackgroundUnavailableException)
        assertEquals(2, binaryRequestCount.get())
    }

    @Test
    fun `Unsplash tracking executes only on confirmation deduplicates supports proxy mode and blocks on failure`() = runTest {
        val validPng = createPngBytes(480, 640)
        val binaryClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .header("Content-Type", "image/png")
                    .body(validPng.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
        val downloader = OkHttpStockBinaryDownloader(callFactory = binaryClient)
        val tempManager = StockTempFileManager(context)

        var shouldFailTracking = true
        val capturedTracking = mutableListOf<StockHttpRequest>()
        val httpClient = FakeStockHttpClient { req ->
            if (req.url.contains("/download") || req.url.contains("/track-download")) {
                capturedTracking.add(req)
                if (shouldFailTracking) {
                    StockHttpResult.Failure(StockHttpError.ServerError(500, "Upstream error"))
                } else {
                    StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
                }
            } else {
                StockHttpResult.Success(
                    StockHttpResponse(
                        200,
                        """{"total":1,"total_pages":1,"results":[{"id":"un-track","width":1080,"height":1620,"urls":{"small":"https://images.unsplash.com/s","regular":"https://images.unsplash.com/r","full":"https://images.unsplash.com/f"},"links":{"html":"https://unsplash.com/photos/un-track","download_location":"https://api.unsplash.com/photos/un-track/download?ixid=keepMe"},"user":{"name":"Caleb Vance","links":{"html":"https://unsplash.com/@caleb"}}}]}"""
                    )
                )
            }
        }

        val configProvider = configuredAllProviders()
        val unsplashProvider = UnsplashProvider(configProvider, httpClient)
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                unsplashProvider
            )
        )

        // Searching & preview handoff creation must NOT call tracking endpoint
        val browserVm = StockBrowserViewModel(registry, StockSelectionHandoffStore())
        browserVm.onQueryInputChanged("light")
        browserVm.onSubmitSearch()
        delay(80L)
        assertTrue(capturedTracking.isEmpty())

        val unsplashImg = createSampleStockImage(StockImageProvider.UNSPLASH, "un-track")
        val manager = StockImageProcessingManager(registry, downloader, tempManager)

        // When tracking fails with HTTP 500, processing fails explicitly with isTrackingFailure = true
        val failedProcessing = manager.processConfirmedSelection(toHandoff(unsplashImg))
        assertTrue(failedProcessing is StockProcessingResult.Failure)
        val fail = failedProcessing as StockProcessingResult.Failure
        assertTrue(fail.isTrackingFailure)
        assertEquals(1, capturedTracking.size)
        assertEquals("https://api.unsplash.com/photos/un-track/download?ixid=keepMe", capturedTracking[0].url)
        assertEquals("Client-ID dev-unsplash-key", capturedTracking[0].headers["Authorization"])

        // Retry after endpoint recovers -> succeeds, and repeat save/export on SAME tracked poster deduplicates
        shouldFailTracking = false
        val firstConfirmedHandoff = toHandoff(unsplashImg)
        val successProcessing = manager.processConfirmedSelection(firstConfirmedHandoff)
        assertTrue(successProcessing is StockProcessingResult.Success)
        assertEquals(2, capturedTracking.size)

        val meta = (successProcessing as StockProcessingResult.Success).metadata
        assertEquals(firstConfirmedHandoff.selectionActionId, meta.trackedActionId)
        val secondTrack = manager.ensureTrackingForExportOrSave(meta)
        assertTrue(secondTrack is StockDownloadTrackingResult.Tracked)
        assertEquals(2, capturedTracking.size) // Same poster action never duplicates tracking!

        // A genuinely NEW qualifying insertion (new selectionActionId) triggers its own tracking event
        val secondNewInsertion = manager.processConfirmedSelection(toHandoff(unsplashImg))
        assertTrue(secondNewInsertion is StockProcessingResult.Success)
        assertEquals(3, capturedTracking.size)

        // BackendProxy mode sends tracking via proxy /track-download with Bearer token
        val proxyConfig = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = "https://proxy.studio.example/unsplash",
                        clientToken = RedactedCredential.fromRaw("proxy-token-77")
                    )
                )
            )
        )
        val proxyUnsplash = UnsplashProvider(proxyConfig, httpClient)
        val proxyTrackRes = proxyUnsplash.trackDownloadIfRequired(unsplashImg)
        assertTrue(proxyTrackRes is StockDownloadTrackingResult.Tracked)
        val lastReq = capturedTracking.last()
        assertEquals("https://proxy.studio.example/unsplash/track-download", lastReq.url)
        assertEquals("Bearer proxy-token-77", lastReq.headers["Authorization"])
        assertEquals(unsplashImg.downloadTrackingToken, lastReq.queryParameters["download_location"])
        assertEquals("un-track", lastReq.queryParameters["photo_id"])
    }

    @Test
    fun `applying stock background preserves exact verse text Room v5 schema and 36 built-in backgrounds while failure preserves prior background`() = runBlocking {
        val exactVerse = "  \n“Lord of Mercy” — Žž  "
        val draftRepo = LocalDraftRepository(database.posterDraftDao())
        val bgRepo = LocalBackgroundRepository(
            importedBackgroundDao = database.importedBackgroundDao(),
            posterDraftDao = database.posterDraftDao(),
            posterDao = database.posterDao(),
            storageManager = ImportedBackgroundStorageManager(context)
        )
        val posterRepo = LocalPosterRepository(database.posterDao(), bgRepo, null)
        val prefsRepo = FakePreferencesRepository()

        val initialDraft = PosterDraft(
            id = "draft-preserve",
            verseText = exactVerse,
            reference = "Psalm 51:1",
            language = "English",
            reflection = "A contrite heart",
            signature = "@choir",
            selectedBackgroundId = bgRepo.getBuiltInBackgrounds().first().id,
            selectedBackgroundType = BackgroundSourceType.BUILT_IN,
            editorState = PosterLayoutPresetDefinitions.forPreset(EditorLayoutPreset.EDITORIAL)
        )
        draftRepo.saveDraft(initialDraft).getOrThrow()

        var failDownload = true
        val validPng = createPngBytes(500, 750)
        val binaryClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                if (failDownload) {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(503)
                        .message("Service Unavailable")
                        .body(ByteArray(0).toResponseBody("text/plain".toMediaType()))
                        .build()
                } else {
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .header("Content-Type", "image/png")
                        .body(validPng.toResponseBody("image/png".toMediaType()))
                        .build()
                }
            }
            .build()
        val downloader = OkHttpStockBinaryDownloader(callFactory = binaryClient)
        val httpClient = FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, "{}")) }
        val configProvider = configuredAllProviders()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                UnsplashProvider(configProvider, httpClient)
            )
        )
        val manager = StockImageProcessingManager(registry, downloader, StockTempFileManager(context))
        val themesVm = BackgroundThemesViewModel(
            backgroundRepository = bgRepo,
            draftRepository = draftRepo,
            preferencesRepository = prefsRepo,
            stockImageProcessingService = manager
        )

        val handoffStore = StockSelectionHandoffStore()
        val openverseHandoff = toHandoff(createSampleStockImage(StockImageProvider.OPENVERSE, "ov-draft-1"))
        handoffStore.setPendingSelection(openverseHandoff)

        // First attempt fails -> pre-existing built-in background & exact verse untouched
        themesVm.onProcessStockHandoff(openverseHandoff) { handoffStore.clearPendingSelection() }
        awaitLooperCondition {
            themesVm.uiState.value.stockProcessing is com.catholicstudio.bibleverseposter.ui.screens.themes.StockProcessingUiState.Error
        }
        val draftAfterFail = draftRepo.getActiveDraft().getOrThrow()!!
        assertEquals(BackgroundSourceType.BUILT_IN, draftAfterFail.selectedBackgroundType)
        assertEquals(exactVerse, draftAfterFail.verseText)

        // Retry succeeds -> draft switches to STOCK, preserves exact verse & custom layout preset
        failDownload = false
        themesVm.onRetryStockHandoff { handoffStore.clearPendingSelection() }
        awaitLooperCondition {
            handoffStore.pendingSelection.value == null &&
                themesVm.uiState.value.stockProcessing is com.catholicstudio.bibleverseposter.ui.screens.themes.StockProcessingUiState.Idle
        }

        val updatedDraft = draftRepo.getActiveDraft().getOrThrow()!!
        assertEquals(BackgroundSourceType.STOCK, updatedDraft.selectedBackgroundType)
        assertEquals("openverse:ov-draft-1", updatedDraft.selectedBackgroundId)
        assertEquals(exactVerse, updatedDraft.verseText)
        assertEquals("Psalm 51:1", updatedDraft.reference)
        assertEquals("A contrite heart", updatedDraft.reflection)
        assertEquals("@choir", updatedDraft.signature)
        assertEquals(EditorLayoutPreset.EDITORIAL, updatedDraft.editorState.layoutPreset)
        assertNotNull(updatedDraft.editorState.stockBackground)
        assertNull(handoffStore.pendingSelection.value)

        // Verify Room v5 database schema intact & encoded JSON has no image byte payloads
        assertEquals(5, database.openHelper.readableDatabase.version)
        val encoded = PosterEditorStateCodec.encode(updatedDraft.editorState)
        assertFalse(encoded.contains("bytes", ignoreCase = true))
        assertEquals(36, bgRepo.getBuiltInBackgrounds().size)

        // Save to My Posters preserves exact verse + stock background
        val savedPoster = posterRepo.saveNewPosterFromDraft(updatedDraft, "Mercy Stock Poster").getOrThrow()
        assertEquals(exactVerse, savedPoster.verseText)
        assertEquals(BackgroundSourceType.STOCK, savedPoster.backgroundType)
        assertEquals("openverse:ov-draft-1", savedPoster.backgroundId)
    }

    @Test
    fun `export enforces Openverse composition and locked credit while blocking Pixabay and Unsplash static PNG export`() = runBlocking {
        val validPng = createPngBytes(600, 800, android.graphics.Color.rgb(30, 50, 90))
        val tempManager = StockTempFileManager(context)
        val renderer = PosterExportRenderer(context, tempManager)
        val storageManager = PosterStorageManager(context, renderer)
        val shareHelper = PosterShareHelper(context)

        val decoded = BackgroundBitmapCache.decodeValidatedStockBitmap(validPng, 1080).getOrThrow().bitmap
        val openverseMeta = StockPosterBackgroundMetadata(
            stableId = "openverse:locked-1",
            provider = StockImageProvider.OPENVERSE,
            providerImageId = "locked-1",
            title = "Quiet Dawn",
            previewUrl = "https://cdn.example.org/openverse/locked-1/small.jpg",
            regularUrl = "https://cdn.example.org/openverse/locked-1/large.jpg",
            downloadUrl = "https://cdn.example.org/openverse/locked-1/orig.jpg",
            sourcePageUrl = "https://openverse.org/image/locked-1",
            widthPx = 600,
            heightPx = 800,
            photographerName = "Lukas",
            photographerProfileUrl = "https://commons.example.org/@lukas",
            attributionText = "Image by Lukas (CC BY 4.0) via Openverse",
            licenseName = "CC BY 4.0",
            licenseUrl = "https://creativecommons.org/licenses/by/4.0/",
            downloadTrackingEndpoint = null,
            requiresDownloadTracking = false,
            requiresVisibleExportCredit = true,
            showCreditOnPoster = true
        )
        val openverseDraft = PosterDraft(
            id = "openverse-draft",
            verseText = "Peace be with you.",
            reference = "John 20:19",
            selectedBackgroundId = openverseMeta.stableId,
            selectedBackgroundType = BackgroundSourceType.STOCK,
            editorState = PosterLayoutPresetDefinitions.classicCatholic().copy(stockBackground = openverseMeta)
        )

        // Openverse transformative composition (visible Scripture + locked credit) renders PNG cleanly
        val pngWithCredit = renderer.renderPosterBitmap(
            draft = openverseDraft,
            backgroundItem = PosterBackgroundItem.Stock(openverseMeta),
            editorState = openverseDraft.editorState,
            targetWidthPx = 720,
            targetHeightPx = 900,
            preResolvedStockBitmap = decoded
        )
        // Verify bottom credit pill actually renders onto bottom center of Openverse export
        val builtInCompare = renderer.renderPosterBitmap(
            draft = openverseDraft.copy(selectedBackgroundType = BackgroundSourceType.BUILT_IN),
            backgroundItem = null,
            editorState = PosterLayoutPresetDefinitions.classicCatholic(),
            targetWidthPx = 720,
            targetHeightPx = 900
        )
        val creditAreaY = (900 * 0.965f).toInt()
        assertNotEquals(
            pngWithCredit.getPixel(360, creditAreaY),
            builtInCompare.getPixel(360, creditAreaY)
        )
        pngWithCredit.recycle()
        builtInCompare.recycle()

        // Blank verse text on Openverse is blocked as non-transformative/standalone export
        val blankVerseFailure = runCatching {
            renderer.renderPosterBitmap(
                draft = openverseDraft.copy(verseText = "   "),
                backgroundItem = PosterBackgroundItem.Stock(openverseMeta),
                editorState = openverseDraft.editorState,
                targetWidthPx = 720,
                targetHeightPx = 900,
                preResolvedStockBitmap = decoded
            )
        }.exceptionOrNull()
        assertTrue(blankVerseFailure is StockBackgroundUnavailableException)

        // NoDerivatives (-ND) or Unspecified Openverse licenses are also blocked from static export
        val ndMeta = openverseMeta.copy(
            licenseName = "CC BY-ND 4.0",
            licenseUrl = "https://creativecommons.org/licenses/by-nd/4.0/"
        )
        val ndExportFailure = runCatching {
            renderer.renderPosterBitmap(
                draft = openverseDraft,
                backgroundItem = PosterBackgroundItem.Stock(ndMeta),
                editorState = openverseDraft.editorState.copy(stockBackground = ndMeta),
                targetWidthPx = 720,
                targetHeightPx = 900,
                preResolvedStockBitmap = decoded
            )
        }.exceptionOrNull()
        assertTrue(ndExportFailure is StockBackgroundUnavailableException)

        // Pixabay and Unsplash are both blocked from static PNG export AND thumbnail generation
        val pixabayMeta = openverseMeta.copy(
            stableId = "pixabay:blocked-1",
            provider = StockImageProvider.PIXABAY,
            providerImageId = "blocked-1",
            attributionText = "Image by Maria from Pixabay",
            requiresVisibleExportCredit = false,
            showCreditOnPoster = true
        )
        val unsplashMeta = openverseMeta.copy(
            stableId = "unsplash:blocked-1",
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "blocked-1",
            previewUrl = "https://images.unsplash.com/photo-1?w=400",
            regularUrl = "https://images.unsplash.com/photo-1?w=1080",
            downloadUrl = "https://images.unsplash.com/photo-1?q=85",
            sourcePageUrl = "https://unsplash.com/photos/blocked-1",
            attributionText = "Photo by Caleb on Unsplash",
            downloadTrackingEndpoint = "https://api.unsplash.com/photos/blocked-1/download?ixid=abc",
            requiresDownloadTracking = true,
            trackedActionId = "action-saved-1"
        )
        listOf(pixabayMeta, unsplashMeta).forEach { blockedMeta ->
            val blockedItem = PosterBackgroundItem.Stock(blockedMeta)
            val blockedExport = runCatching {
                renderer.renderPosterBitmap(
                    draft = openverseDraft.copy(selectedBackgroundId = blockedMeta.stableId),
                    backgroundItem = blockedItem,
                    editorState = openverseDraft.editorState.copy(stockBackground = blockedMeta),
                    targetWidthPx = 720,
                    targetHeightPx = 900,
                    preResolvedStockBitmap = decoded
                )
            }.exceptionOrNull()
            assertTrue(blockedExport is StockBackgroundUnavailableException)
            assertNull(
                storageManager.generateThumbnailFile(
                    draft = openverseDraft,
                    backgroundItem = blockedItem,
                    editorState = openverseDraft.editorState.copy(stockBackground = blockedMeta)
                )
            )
        }
        decoded.recycle()

        // Verify ViewModel credit lock on Openverse & Unsplash
        val draftRepo = LocalDraftRepository(database.posterDraftDao())
        val bgRepo = LocalBackgroundRepository(
            database.importedBackgroundDao(),
            database.posterDraftDao(),
            database.posterDao(),
            ImportedBackgroundStorageManager(context)
        )
        val posterRepo = LocalPosterRepository(database.posterDao(), bgRepo, storageManager)
        draftRepo.saveDraft(openverseDraft).getOrThrow()

        val openverseEditorVm = PosterEditorViewModel(
            draftId = openverseDraft.id,
            draftRepository = draftRepo,
            posterRepository = posterRepo,
            backgroundRepository = bgRepo,
            preferencesRepository = FakePreferencesRepository()
        )
        awaitLooperCondition { openverseEditorVm.uiState.value.draft != null }
        openverseEditorVm.onToggleStockCreditVisibility(false)
        assertTrue(openverseEditorVm.uiState.value.editorState.stockBackground!!.shouldRenderVisibleCredit)

        // Share intent includes attribution in EXTRA_TEXT alongside FileProvider URI
        val sharePng = storageManager.renderManagedPng(
            draft = openverseDraft,
            backgroundItem = PosterBackgroundItem.BuiltIn(bgRepo.getBuiltInBackgrounds().first()),
            editorState = PosterLayoutPresetDefinitions.classicCatholic(),
            forTemporaryShareCache = true
        )
        val chooser = shareHelper.createShareChooserIntent(
            file = sharePng,
            title = "Quiet Dawn",
            reference = "John 20:19",
            chooserTitle = "Share",
            attributionText = "Image by Lukas (CC BY 4.0) via Openverse"
        )!!
        @Suppress("DEPRECATION")
        val sendIntent: Intent = chooser.getParcelableExtra(Intent.EXTRA_INTENT)!!
        val extraText = sendIntent.getStringExtra(Intent.EXTRA_TEXT).orEmpty()
        assertTrue(extraText.contains("Image by Lukas (CC BY 4.0) via Openverse"))

        // When uncached & no preResolvedStockBitmap, PosterExportRenderer throws StockBackgroundUnavailableException
        BackgroundBitmapCache.clearStockEntries()
        val unavailableThrown = runCatching {
            renderer.renderPosterBitmap(
                draft = openverseDraft,
                backgroundItem = PosterBackgroundItem.Stock(openverseMeta),
                editorState = openverseDraft.editorState,
                targetWidthPx = 400,
                targetHeightPx = 500,
                preResolvedStockBitmap = null
            )
        }.exceptionOrNull()
        assertTrue(unavailableThrown is StockBackgroundUnavailableException)
    }

    private fun configuredAllProviders(): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dev-pixabay-key"))
                ),
                StockImageProvider.OPENVERSE to StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = true,
                    authMode = StockProviderAuthMode.PublicAnonymous
                ),
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dev-unsplash-key"))
                )
            )
        )
    }

    private fun createSampleStockImage(provider: StockImageProvider, id: String): StockImage {
        return when (provider) {
            StockImageProvider.PIXABAY -> StockImage.createValidated(
                provider = StockImageProvider.PIXABAY,
                providerImageId = id,
                title = "Pixabay Dawn",
                previewUrl = "https://cdn.pixabay.com/photo/${id}_640.png",
                regularUrl = "https://cdn.pixabay.com/photo/${id}_1280.png",
                downloadUrl = null,
                sourcePageUrl = "https://pixabay.com/photos/$id/",
                widthPx = 1280,
                heightPx = 1920,
                dominantColorHex = "#334455",
                tags = listOf("dawn", "light"),
                attribution = StockImageAttribution.createSafe(
                    provider = StockImageProvider.PIXABAY,
                    photographerName = "Elena",
                    photographerProfileUrl = "https://pixabay.com/users/elena/",
                    sourcePageUrl = "https://pixabay.com/photos/$id/"
                ),
                licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo()
            ).getOrThrow()
            StockImageProvider.OPENVERSE -> StockImage.createValidated(
                provider = StockImageProvider.OPENVERSE,
                providerImageId = id,
                title = "Openverse Olive",
                previewUrl = "https://cdn.example.org/openverse/$id/openverse-small.png",
                regularUrl = "https://cdn.example.org/openverse/$id/openverse-large.png",
                downloadUrl = "https://cdn.example.org/openverse/$id/openverse-orig.png",
                sourcePageUrl = "https://openverse.org/image/$id",
                widthPx = 1200,
                heightPx = 1800,
                dominantColorHex = "#445533",
                tags = listOf("olive"),
                attribution = StockImageAttribution.createSafe(
                    provider = StockImageProvider.OPENVERSE,
                    photographerName = "Marcus",
                    photographerProfileUrl = "https://commons.example.org/@marcus",
                    sourcePageUrl = "https://openverse.org/image/$id"
                ),
                licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo(
                    rawLicense = "by",
                    rawLicenseVersion = "4.0",
                    rawLicenseUrl = "https://creativecommons.org/licenses/by/4.0/"
                )
            ).getOrThrow()
            StockImageProvider.UNSPLASH -> StockImage.createValidated(
                provider = StockImageProvider.UNSPLASH,
                providerImageId = id,
                title = "Unsplash Cathedral",
                previewUrl = "https://images.unsplash.com/photo-$id?w=400",
                regularUrl = "https://images.unsplash.com/photo-$id?w=1080",
                downloadUrl = "https://images.unsplash.com/photo-$id?q=85",
                sourcePageUrl = "https://unsplash.com/photos/$id",
                widthPx = 1080,
                heightPx = 1620,
                dominantColorHex = "#554433",
                tags = listOf("cathedral"),
                attribution = StockImageAttribution.createSafe(
                    provider = StockImageProvider.UNSPLASH,
                    photographerName = "Caleb Vance",
                    photographerProfileUrl = "https://unsplash.com/@caleb",
                    sourcePageUrl = "https://unsplash.com/photos/$id"
                ),
                licenseInfo = UnsplashCompliancePolicy.defaultLicenseInfo(),
                downloadTrackingToken = "https://api.unsplash.com/photos/$id/download?ixid=keepMe"
            ).getOrThrow()
        }
    }

    private fun toHandoff(image: StockImage): StockImageSelectionHandoff {
        val policy = when (image.provider) {
            StockImageProvider.PIXABAY -> PixabayCompliancePolicy
            StockImageProvider.OPENVERSE -> OpenverseCompliancePolicy
            StockImageProvider.UNSPLASH -> UnsplashCompliancePolicy
        }
        return StockImageSelectionHandoff(
            stockImage = image,
            resolvedDownloadUrl = image.regularUrl ?: image.previewUrl,
            targetMaxEdgePx = 1080,
            requiresDownloadTracking = policy.capabilities.requiresDownloadTracking,
            downloadTrackingEndpoint = image.downloadTrackingToken,
            attributionText = policy.formatAttribution(image.attribution)
        )
    }

    private fun createPngBytes(
        width: Int,
        height: Int,
        rgb: Int = Color.rgb(72, 20, 32)
    ): ByteArray {
        val image = java.awt.image.BufferedImage(
            width,
            height,
            java.awt.image.BufferedImage.TYPE_INT_RGB
        )
        val graphics = image.createGraphics()
        graphics.color = java.awt.Color(
            Color.red(rgb),
            Color.green(rgb),
            Color.blue(rgb)
        )
        graphics.fillRect(0, 0, width, height)
        graphics.dispose()
        val out = ByteArrayOutputStream()
        javax.imageio.ImageIO.write(image, "png", out)
        return out.toByteArray()
    }

    private fun awaitLooperCondition(timeoutMs: Long = 5_000L, predicate: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            Shadows.shadowOf(Looper.getMainLooper()).idle()
            if (predicate()) return
            Thread.sleep(20L)
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle()
        assertTrue("Timed out waiting for async ViewModel/Looper condition", predicate())
    }
}
