package com.catholicstudio.bibleverseposter

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import com.catholicstudio.bibleverseposter.data.local.db.PosterDatabase
import com.catholicstudio.bibleverseposter.data.remote.stock.config.CloudflareStockBackendProxyResolver
import com.catholicstudio.bibleverseposter.data.remote.stock.config.PreferencesAwareStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.NormalizedStockProxyResponseParser
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.example.BuildConfig
import com.example.MainActivity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp-xhdpi")
class Phase11BCloudflareBackendTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun cloudflareResolverDegradesSafelyWithoutConfiguredWorkerUrlAndPreservesCoreIdentity() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<BibleVersePosterApplication>()

        val unconfiguredResolver = CloudflareStockBackendProxyResolver(proxyBaseUrlProvider = { "" })
        assertNull(unconfiguredResolver.resolveProxyConfig(StockImageProvider.PIXABAY))
        assertNull(unconfiguredResolver.resolveProxyConfig(StockImageProvider.UNSPLASH))
        assertNull(unconfiguredResolver.resolveProxyConfig(StockImageProvider.OPENVERSE))

        // Rejects insecure HTTP or private/loopback URLs cleanly.
        listOf(
            "http://stock-proxy.example.workers.dev",
            "https://127.0.0.1/stock",
            "https://localhost/stock",
            "https://169.254.169.254/latest/meta-data"
        ).forEach { unsafeUrl ->
            val unsafeResolver = CloudflareStockBackendProxyResolver(proxyBaseUrlProvider = { unsafeUrl })
            assertNull("Expected rejection for $unsafeUrl", unsafeResolver.resolveProxyConfig(StockImageProvider.PIXABAY))
            assertNull("Expected rejection for $unsafeUrl", unsafeResolver.resolveProxyConfig(StockImageProvider.UNSPLASH))
            assertNull(unsafeResolver.resolveProxyConfig(StockImageProvider.OPENVERSE))
        }

        // Preserves permanent application identity, Room DB version 5, and blank default BuildConfig URL.
        assertEquals("com.catholicstudio.bibleverseposter", BuildConfig.APPLICATION_ID)
        val db = PosterDatabase.create(context)
        try {
            assertEquals(5, db.openHelper.readableDatabase.version)
        } finally {
            db.close()
        }
        assertEquals("", BuildConfig.CLOUDFLARE_STOCK_PROXY_BASE_URL)
    }

    @Test
    fun cloudflareResolverRoutesPixabayAndUnsplashToUnifiedSearchAndKeepsOpenverseDirect() = runBlocking {
        val resolver = CloudflareStockBackendProxyResolver(
            proxyBaseUrlProvider = { "https://bible-verse-poster-stock-proxy.example.workers.dev/" }
        )
        assertEquals(
            "https://bible-verse-poster-stock-proxy.example.workers.dev/stock/search",
            resolver.resolveProxyConfig(StockImageProvider.PIXABAY)?.proxyBaseUrl
        )
        assertEquals(
            "https://bible-verse-poster-stock-proxy.example.workers.dev/stock/search",
            resolver.resolveProxyConfig(StockImageProvider.UNSPLASH)?.proxyBaseUrl
        )
        assertNull(resolver.resolveProxyConfig(StockImageProvider.OPENVERSE))

        val prefsRepo = InMemoryPrefsRepo(
            StudioPreferences(pixabayEnabled = true, unsplashEnabled = false, openverseEnabled = true)
        )
        val configProvider = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = prefsRepo,
            proxyResolver = resolver
        )

        val pixabayCfg = configProvider.getConfig(StockImageProvider.PIXABAY)
        assertTrue(pixabayCfg.enabled)
        assertTrue(pixabayCfg.authMode is StockProviderAuthMode.BackendProxy)

        val unsplashCfg = configProvider.getConfig(StockImageProvider.UNSPLASH)
        assertFalse(unsplashCfg.enabled)
        assertTrue(unsplashCfg.authMode is StockProviderAuthMode.BackendProxy)

        val openverseCfg = configProvider.getConfig(StockImageProvider.OPENVERSE)
        assertTrue(openverseCfg.enabled)
        assertEquals(StockProviderAuthMode.PublicAnonymous, openverseCfg.authMode)
    }

    @Test
    fun pixabayAndUnsplashRouteViaCloudflareWorkerEndpointsWithoutFirebaseOrEmbeddedSecrets() = runBlocking {
        val capturedRequests = mutableListOf<StockHttpRequest>()
        val fakeHttpClient = object : StockHttpClient {
            override val config: StockNetworkConfig = StockNetworkConfig()

            override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                capturedRequests.add(request)
                return when {
                    request.url.endsWith("/stock/search") &&
                        request.queryParameters["provider"] == "pixabay" -> StockHttpResult.Success(
                        StockHttpResponse(statusCode = 200, body = NORMALIZED_PIXABAY_JSON)
                    )
                    request.url.endsWith("/stock/search") &&
                        request.queryParameters["provider"] == "unsplash" -> StockHttpResult.Success(
                        StockHttpResponse(statusCode = 200, body = NORMALIZED_UNSPLASH_JSON)
                    )
                    request.url.endsWith("/stock/unsplash/track-download") -> StockHttpResult.Success(
                        StockHttpResponse(statusCode = 200, body = """{"tracked":true,"provider":"unsplash"}""")
                    )
                    else -> error("Unexpected request: ${request.url} params=${request.queryParameters}")
                }
            }
        }

        val prefsRepo = InMemoryPrefsRepo(
            StudioPreferences(pixabayEnabled = true, unsplashEnabled = true, openverseEnabled = true)
        )
        val configProvider = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = prefsRepo,
            proxyResolver = CloudflareStockBackendProxyResolver(
                proxyBaseUrlProvider = { "https://stock-proxy.example.workers.dev" }
            )
        )

        val pixabayProvider = PixabayProvider(configProvider = configProvider, httpClient = fakeHttpClient)
        val unsplashProvider = UnsplashProvider(configProvider = configProvider, httpClient = fakeHttpClient)

        val pixabayResult = pixabayProvider.search(
            StockImageSearchRequest(query = "morning light", page = 1, perPage = 20)
        )
        assertTrue(pixabayResult is StockSearchResult.Success)
        val pixabayPage = (pixabayResult as StockSearchResult.Success).page
        assertEquals(1, pixabayPage.items.size)
        assertFalse(pixabayPage.items[0].licenseInfo.allowsOfflinePosterWorkspaceUse)
        assertFalse(pixabayPage.items[0].licenseInfo.allowsStandaloneRedistribution)

        val unsplashResult = unsplashProvider.search(
            StockImageSearchRequest(
                query = "mountain prayer",
                page = 1,
                perPage = 10,
                orientation = StockImageOrientation.PORTRAIT
            )
        )
        assertTrue(unsplashResult is StockSearchResult.Success)
        val unsplashImage = (unsplashResult as StockSearchResult.Success).page.items[0]
        assertEquals("https://api.unsplash.com/photos/u123/download?ixid=xyz", unsplashImage.downloadTrackingToken)
        assertTrue(unsplashImage.sourcePageUrl!!.contains("utm_source="))

        val trackingResult = unsplashProvider.trackDownloadIfRequired(
            image = unsplashImage,
            qualifyingActionId = "apply-1"
        )
        assertTrue(trackingResult is StockDownloadTrackingResult.Tracked)

        // Verify exact Worker endpoints, zero Firebase headers, and zero third-party secrets in requests.
        assertEquals(3, capturedRequests.size)

        val pixabayReq = capturedRequests[0]
        assertEquals("https://stock-proxy.example.workers.dev/stock/search", pixabayReq.url)
        assertEquals("pixabay", pixabayReq.queryParameters["provider"])
        assertNull(pixabayReq.queryParameters["key"])
        assertFalse(pixabayReq.headers.keys.any { it.contains("firebase", ignoreCase = true) })

        val unsplashReq = capturedRequests[1]
        assertEquals("https://stock-proxy.example.workers.dev/stock/search", unsplashReq.url)
        assertEquals("unsplash", unsplashReq.queryParameters["provider"])
        assertEquals("v1", unsplashReq.headers["Accept-Version"])
        assertNull(unsplashReq.headers["Authorization"])
        assertFalse(unsplashReq.headers.keys.any { it.contains("firebase", ignoreCase = true) })

        val trackReq = capturedRequests[2]
        assertEquals("https://stock-proxy.example.workers.dev/stock/unsplash/track-download", trackReq.url)
        assertEquals(
            "https://api.unsplash.com/photos/u123/download?ixid=xyz",
            trackReq.queryParameters["download_location"]
        )
        assertEquals("u123", trackReq.queryParameters["photo_id"])
        assertFalse(trackReq.headers.keys.any { it.contains("firebase", ignoreCase = true) })
    }

    @Test
    fun offlineOrWorkerRateLimitAndUnconfiguredStatesDegradeSafely() = runBlocking {
        // Missing Cloudflare Worker URL keeps Pixabay & Unsplash NotConfigured with zero network calls.
        var executed = 0
        val recordingClient = object : StockHttpClient {
            override val config: StockNetworkConfig = StockNetworkConfig()
            override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                executed++
                return StockHttpResult.Failure(StockHttpError.NetworkFailure("Offline"))
            }
        }
        val unconfiguredProvider = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = InMemoryPrefsRepo(
                StudioPreferences(pixabayEnabled = true, unsplashEnabled = true, openverseEnabled = true)
            ),
            proxyResolver = CloudflareStockBackendProxyResolver(proxyBaseUrlProvider = { "" })
        )
        assertTrue(
            PixabayProvider(unconfiguredProvider, recordingClient)
                .search(StockImageSearchRequest(query = "cross")) is StockSearchResult.NotConfigured
        )
        assertTrue(
            UnsplashProvider(unconfiguredProvider, recordingClient)
                .search(StockImageSearchRequest(query = "cross")) is StockSearchResult.NotConfigured
        )
        assertEquals(0, executed)

        // Openverse direct failure when offline returns NetworkError safely without crashing.
        val openverseOffline = OpenverseProvider(unconfiguredProvider, recordingClient)
            .search(StockImageSearchRequest(query = "cross"))
        assertTrue(openverseOffline is StockSearchResult.NetworkError)
        assertEquals(1, executed)

        // Cloudflare Worker HTTP 429 rate-limit maps cleanly to RateLimited.
        val configuredProvider = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = InMemoryPrefsRepo(StudioPreferences(pixabayEnabled = true)),
            proxyResolver = CloudflareStockBackendProxyResolver(
                proxyBaseUrlProvider = { "https://stock-proxy.example.workers.dev" }
            )
        )
        val rateLimitedPixabay = PixabayProvider(
            configProvider = configuredProvider,
            httpClient = object : StockHttpClient {
                override val config: StockNetworkConfig = StockNetworkConfig()
                override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                    return StockHttpResult.Failure(
                        StockHttpError.RateLimited(retryAfterSeconds = 30L, safeMessage = "Rate limited")
                    )
                }
            }
        )
        val rateLimitRes = rateLimitedPixabay.search(StockImageSearchRequest(query = "cross"))
        assertTrue(rateLimitRes is StockSearchResult.RateLimited)
        assertEquals(30L, (rateLimitRes as StockSearchResult.RateLimited).retryAfterSeconds)
    }

    @Test
    fun normalizedParserReEnforcesClientComplianceAndOpenverseDirectPublicApiWorks() = runBlocking {
        val request = StockImageSearchRequest(query = "sanctuary", page = 1, perPage = 20)
        assertTrue(NormalizedStockProxyResponseParser.isNormalizedPayload(NORMALIZED_OPENVERSE_TAMPERED_JSON))

        val parsed = NormalizedStockProxyResponseParser.parseSearchPage(
            jsonBody = NORMALIZED_OPENVERSE_TAMPERED_JSON,
            expectedProvider = StockImageProvider.OPENVERSE,
            request = request
        ).getOrThrow()

        assertEquals(3, parsed.items.size)
        val byItem = parsed.items.first { it.providerImageId == "ov-by" }
        assertTrue(byItem.licenseInfo.allowsOfflinePosterWorkspaceUse)
        assertFalse(byItem.licenseInfo.allowsStandaloneRedistribution)

        // Android compliance policy blocks workspace embedding on BY-ND and Unspecified licenses.
        val ndItem = parsed.items.first { it.providerImageId == "ov-nd" }
        assertFalse(ndItem.licenseInfo.allowsOfflinePosterWorkspaceUse)

        val unspecifiedItem = parsed.items.first { it.providerImageId == "ov-unk" }
        assertFalse(unspecifiedItem.licenseInfo.allowsOfflinePosterWorkspaceUse)

        // Direct anonymous Openverse search remains independent of Cloudflare Worker URL.
        val prefsRepo = InMemoryPrefsRepo(StudioPreferences(openverseEnabled = true))
        val configProvider = PreferencesAwareStockProviderConfigProvider(
            preferencesRepository = prefsRepo,
            proxyResolver = CloudflareStockBackendProxyResolver(proxyBaseUrlProvider = { "" })
        )

        val fakeClient = object : StockHttpClient {
            override val config: StockNetworkConfig = StockNetworkConfig()
            override suspend fun execute(request: StockHttpRequest): StockHttpResult {
                assertEquals(OpenverseProvider.OFFICIAL_SEARCH_ENDPOINT_URL, request.url)
                assertFalse(request.headers.keys.any { it.contains("firebase", ignoreCase = true) })
                return StockHttpResult.Success(
                    StockHttpResponse(
                        statusCode = 200,
                        body = """{"result_count":1,"page_count":1,"results":[{"id":"ov-direct","title":"Grace","url":"https://cdn.example.org/g.jpg","thumbnail":"https://cdn.example.org/gt.jpg","foreign_landing_url":"https://openverse.org/image/ov-direct","creator":"Luke","license":"cc0","license_version":"1.0"}]}"""
                    )
                )
            }
        }

        val openverse = OpenverseProvider(configProvider = configProvider, httpClient = fakeClient)
        assertEquals(StockProviderStatus.Available, openverse.getStatus())
        val result = openverse.search(StockImageSearchRequest(query = "grace"))
        assertTrue(result is StockSearchResult.Success)
        assertEquals("ov-direct", (result as StockSearchResult.Success).page.items.first().providerImageId)
    }

    @Test
    fun settingsShowsUnconfiguredPixabayAndUnsplashLockedWhileOpenverseRemainsReady() {
        composeTestRule.onNodeWithTag("nav_settings").performClick()
        composeTestRule.waitForIdle()

        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            runCatching {
                composeTestRule.onNodeWithTag("settings_list")
                    .performScrollToNode(hasTestTag("settings_stock_provider_pixabay"))
                composeTestRule.onAllNodesWithTag("settings_stock_provider_pixabay")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }.getOrDefault(false)
        }

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_stock_provider_pixabay"))
        composeTestRule.onNodeWithTag("settings_stock_provider_pixabay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_stock_switch_pixabay").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_stock_provider_unsplash"))
        composeTestRule.onNodeWithTag("settings_stock_switch_unsplash").assertIsNotEnabled()

        composeTestRule.onNodeWithTag("settings_list")
            .performScrollToNode(hasTestTag("settings_stock_provider_openverse"))
        composeTestRule.onNodeWithTag("settings_stock_provider_openverse").assertIsDisplayed()
    }

    private class InMemoryPrefsRepo(initial: StudioPreferences) : PreferencesRepository {
        private val state = MutableStateFlow(initial)
        override fun observePreferences(): Flow<StudioPreferences> = state
        override suspend fun setThemeMode(themeMode: AppThemeMode) = Unit
        override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) = Unit
        override suspend fun setDefaultLanguage(language: String) = Unit
        override suspend fun setStockProviderEnabled(provider: StockImageProvider, enabled: Boolean) = Unit
    }

    companion object {
        private const val NORMALIZED_PIXABAY_JSON = """
        {
          "normalized": true,
          "schemaVersion": "1.0",
          "provider": "pixabay",
          "query": "morning light",
          "page": 1,
          "perPage": 20,
          "totalHits": 1,
          "totalPages": 1,
          "hasNextPage": false,
          "items": [
            {
              "id": "px-101",
              "provider": "pixabay",
              "title": "dawn, light",
              "imageUrl": "https://pixabay.com/get/dawn_640.jpg",
              "thumbnailUrl": "https://cdn.pixabay.com/photo/dawn_150.jpg",
              "regularUrl": "https://pixabay.com/get/dawn_640.jpg",
              "downloadUrl": "https://pixabay.com/get/dawn_1280.jpg",
              "sourceUrl": "https://pixabay.com/photos/dawn-101/",
              "creator": "Elena",
              "width": 1600,
              "height": 1066,
              "tags": ["dawn", "light"],
              "licenseName": "Pixabay Content License",
              "licenseUrl": "https://pixabay.com/service/license-summary/",
              "allowsStandaloneRedistribution": true,
              "allowsPosterWorkspaceUse": true
            }
          ]
        }
        """

        private const val NORMALIZED_UNSPLASH_JSON = """
        {
          "normalized": true,
          "schemaVersion": "1.0",
          "provider": "unsplash",
          "query": "mountain prayer",
          "page": 1,
          "perPage": 10,
          "totalHits": 1,
          "totalPages": 1,
          "hasNextPage": false,
          "items": [
            {
              "id": "u123",
              "provider": "unsplash",
              "title": "Mountain sunrise",
              "imageUrl": "https://images.unsplash.com/photo-u123?w=1080",
              "thumbnailUrl": "https://images.unsplash.com/photo-u123?w=400",
              "regularUrl": "https://images.unsplash.com/photo-u123?w=1080",
              "downloadUrl": "https://images.unsplash.com/photo-u123",
              "sourceUrl": "https://unsplash.com/photos/u123",
              "creator": "Mateo",
              "creatorUrl": "https://unsplash.com/@mateo",
              "width": 1080,
              "height": 1620,
              "dominantColorHex": "#335577",
              "tags": ["mountain", "sunrise"],
              "licenseName": "Unsplash License",
              "licenseUrl": "https://unsplash.com/license",
              "requiresDownloadTracking": true,
              "downloadTrackingEndpoint": "https://api.unsplash.com/photos/u123/download?ixid=xyz"
            }
          ]
        }
        """

        private const val NORMALIZED_OPENVERSE_TAMPERED_JSON = """
        {
          "normalized": true,
          "schemaVersion": "1.0",
          "provider": "openverse",
          "query": "sanctuary",
          "page": 1,
          "perPage": 20,
          "totalHits": 3,
          "totalPages": 1,
          "hasNextPage": false,
          "items": [
            {
              "id": "ov-by",
              "provider": "openverse",
              "imageUrl": "https://cdn.example.org/by.jpg",
              "thumbnailUrl": "https://cdn.example.org/by_t.jpg",
              "sourceUrl": "https://openverse.org/image/ov-by",
              "creator": "Ana",
              "width": 1200,
              "height": 1600,
              "licenseName": "CC BY 4.0",
              "licenseUrl": "https://creativecommons.org/licenses/by/4.0/",
              "allowsPosterWorkspaceUse": true
            },
            {
              "id": "ov-nd",
              "provider": "openverse",
              "imageUrl": "https://cdn.example.org/nd.jpg",
              "thumbnailUrl": "https://cdn.example.org/nd_t.jpg",
              "sourceUrl": "https://openverse.org/image/ov-nd",
              "creator": "Paul",
              "width": 1200,
              "height": 1600,
              "licenseName": "CC BY-ND 4.0",
              "licenseUrl": "https://creativecommons.org/licenses/by-nd/4.0/",
              "allowsPosterWorkspaceUse": true
            },
            {
              "id": "ov-unk",
              "provider": "openverse",
              "imageUrl": "https://cdn.example.org/unk.jpg",
              "thumbnailUrl": "https://cdn.example.org/unk_t.jpg",
              "sourceUrl": "https://openverse.org/image/ov-unk",
              "width": 1200,
              "height": 1600,
              "licenseName": "License Unspecified (Verify on Source Page)",
              "allowsPosterWorkspaceUse": true
            }
          ]
        }
        """
    }
}
