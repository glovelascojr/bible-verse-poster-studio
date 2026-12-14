package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockBrowserViewModel
import com.catholicstudio.bibleverseposter.ui.screens.stock.StockProviderFilter
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StockBrowserViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakeStockHttpClient(
        private val handler: suspend (StockHttpRequest) -> StockHttpResult
    ) : StockHttpClient {
        override val config = StockNetworkConfig()
        val capturedRequests = mutableListOf<StockHttpRequest>()

        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            capturedRequests.add(request)
            return handler(request)
        }
    }

    private fun configuredRegistry(
        httpClient: StockHttpClient,
        pixabayEnabled: Boolean = true,
        openverseEnabled: Boolean = true,
        unsplashEnabled: Boolean = true
    ): StockBackgroundProviderRegistry {
        val configProvider = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = pixabayEnabled,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dummy-px")),
                    disabledReason = if (!pixabayEnabled) "Disabled by test" else null
                ),
                StockImageProvider.OPENVERSE to StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = openverseEnabled,
                    authMode = StockProviderAuthMode.PublicAnonymous,
                    disabledReason = if (!openverseEnabled) "Disabled by test" else null
                ),
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = unsplashEnabled,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("dummy-un")),
                    disabledReason = if (!unsplashEnabled) "Disabled by test" else null
                )
            )
        )
        return StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                UnsplashProvider(configProvider, httpClient)
            )
        )
    }

    private fun pixabayJson(page: Int = 1, totalHits: Int = 35): String = """
        {
          "total": $totalHits,
          "totalHits": $totalHits,
          "hits": [
            {
              "id": ${100 + page},
              "pageURL": "https://pixabay.com/photos/sunrise-${100 + page}/",
              "tags": "sunrise, clouds",
              "previewURL": "https://cdn.pixabay.com/photo/sunrise_${100 + page}_150.jpg",
              "webformatURL": "https://pixabay.com/get/sunrise_${100 + page}_640.jpg",
              "largeImageURL": "https://pixabay.com/get/sunrise_${100 + page}_1280.jpg",
              "imageWidth": 1200,
              "imageHeight": 1800,
              "user": "Maria"
            }
          ]
        }
    """.trimIndent()

    private fun openverseJson(page: Int = 1, totalResults: Int = 35): String = """
        {
          "result_count": $totalResults,
          "page_count": ${if (totalResults > 20) 2 else 1},
          "results": [
            {
              "id": "ov-${200 + page}",
              "title": "Golden clouds over ridge",
              "url": "https://cdn.example.org/openverse/${200 + page}/full.jpg",
              "thumbnail": "https://cdn.example.org/openverse/${200 + page}/thumb.jpg",
              "foreign_landing_url": "https://commons.example.org/work/${200 + page}",
              "creator": "Lucas",
              "creator_url": "https://commons.example.org/@lucas",
              "license": "by",
              "license_version": "4.0",
              "license_url": "https://creativecommons.org/licenses/by/4.0/",
              "width": 1600,
              "height": 2400,
              "tags": [{"name": "clouds"}, {"name": "sky"}]
            }
          ]
        }
    """.trimIndent()

    private fun unsplashJson(page: Int = 1, total: Int = 35, totalPages: Int = 2): String = """
        {
          "total": $total,
          "total_pages": $totalPages,
          "results": [
            {
              "id": "un-${300 + page}",
              "width": 1080,
              "height": 1620,
              "color": "#5C4B3B",
              "alt_description": "Quiet chapel dawn light",
              "urls": {
                "small": "https://images.unsplash.com/photo-${300 + page}?w=400",
                "regular": "https://images.unsplash.com/photo-${300 + page}?w=1080",
                "full": "https://images.unsplash.com/photo-${300 + page}?q=85"
              },
              "links": {
                "html": "https://unsplash.com/photos/un-${300 + page}",
                "download_location": "https://api.unsplash.com/photos/un-${300 + page}/download?ixid=test$page"
              },
              "user": {
                "name": "Claire",
                "links": {
                  "html": "https://unsplash.com/@claire"
                }
              }
            }
          ]
        }
    """.trimIndent()

    @Test
    fun `unconfigured providers report NotConfigured status and execute zero network calls`() = runTest {
        val fakeClient = FakeStockHttpClient { error("No HTTP calls expected") }
        val disabledConfig = DefaultDisabledStockProviderConfigProvider()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(disabledConfig, fakeClient),
                OpenverseProvider(disabledConfig, fakeClient),
                UnsplashProvider(disabledConfig, fakeClient)
            )
        )
        val viewModel = StockBrowserViewModel(registry)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.allProvidersNotConfigured)
        assertFalse(state.hasAnyAvailableProvider)
        assertTrue(state.providerStatuses.values.all { it is StockProviderStatus.NotConfigured })

        viewModel.onQueryInputChanged("sunrise")
        viewModel.onSubmitSearch()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertTrue(fakeClient.capturedRequests.isEmpty())
    }

    @Test
    fun `typing does not trigger search, blank submit validates, and filters + safe search map accurately`() = runTest {
        val fakeClient = FakeStockHttpClient { req ->
            val page = req.queryParameters["page"]?.toIntOrNull() ?: 1
            val body = when {
                req.url.contains("pixabay") -> pixabayJson(page)
                req.url.contains("openverse") -> openverseJson(page)
                else -> unsplashJson(page)
            }
            StockHttpResult.Success(StockHttpResponse(200, body))
        }
        val viewModel = StockBrowserViewModel(configuredRegistry(fakeClient))
        advanceUntilIdle()

        // Keystrokes never fire HTTP requests
        viewModel.onQueryInputChanged("s")
        viewModel.onQueryInputChanged("su")
        viewModel.onQueryInputChanged("sun")
        advanceUntilIdle()
        assertTrue(fakeClient.capturedRequests.isEmpty())

        // Blank query shows validation error without network call
        viewModel.onQueryInputChanged("   ")
        viewModel.onSubmitSearch()
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.validationMessage)
        assertTrue(fakeClient.capturedRequests.isEmpty())

        // Explicit search across ALL providers
        viewModel.onQueryInputChanged("sunrise")
        viewModel.onSubmitSearch()
        advanceUntilIdle()

        assertEquals(3, fakeClient.capturedRequests.size)
        assertEquals(3, viewModel.uiState.value.items.size)
        assertEquals(105, viewModel.uiState.value.totalHits)
        assertTrue(viewModel.uiState.value.hasNextPage)

        // Switch orientation to SQUARE and toggle Safe Search off
        viewModel.onOrientationSelected(StockImageOrientation.SQUARE)
        advanceUntilIdle()
        val squareReqs = fakeClient.capturedRequests.takeLast(3)
        assertEquals("all", squareReqs.first { it.url.contains("pixabay") }.queryParameters["orientation"])
        assertEquals("square", squareReqs.first { it.url.contains("openverse") }.queryParameters["aspect_ratio"])
        assertEquals("squarish", squareReqs.first { it.url.contains("unsplash") }.queryParameters["orientation"])

        val beforeSafeSearchCount = fakeClient.capturedRequests.size
        viewModel.onSafeSearchToggled(false)
        advanceUntilIdle()
        val unsafeReqs = fakeClient.capturedRequests.drop(beforeSafeSearchCount)
        assertEquals("false", unsafeReqs.first { it.url.contains("pixabay") }.queryParameters["safesearch"])
        assertFalse(unsafeReqs.first { it.url.contains("openverse") }.queryParameters.containsKey("mature"))
        assertEquals("low", unsafeReqs.first { it.url.contains("unsplash") }.queryParameters["content_filter"])

        // Filter to UNSPLASH only
        viewModel.onProviderFilterSelected(StockProviderFilter.UNSPLASH)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.items.all { it.provider == StockImageProvider.UNSPLASH })
    }

    @Test
    fun `pagination appends next page, preserves existing items on pagination error, and clears cleanly`() = runTest {
        var failPage2 = true
        val fakeClient = FakeStockHttpClient { req ->
            val page = req.queryParameters["page"]?.toIntOrNull() ?: 1
            if (page == 2 && failPage2) {
                StockHttpResult.Failure(StockHttpError.ServerError(503, "Temporary error"))
            } else {
                StockHttpResult.Success(StockHttpResponse(200, openverseJson(page, totalResults = 35)))
            }
        }
        val viewModel = StockBrowserViewModel(configuredRegistry(fakeClient))
        advanceUntilIdle()

        viewModel.onProviderFilterSelected(StockProviderFilter.OPENVERSE)
        viewModel.onQueryInputChanged("sky")
        viewModel.onSubmitSearch()
        advanceUntilIdle()

        assertEquals(1, viewModel.uiState.value.items.size)
        assertTrue(viewModel.uiState.value.hasNextPage)

        // Failed page 2 keeps page 1 visible and shows paginationErrorMessage
        viewModel.onLoadMore()
        advanceUntilIdle()
        assertEquals(1, viewModel.uiState.value.items.size)
        assertNotNull(viewModel.uiState.value.paginationErrorMessage)

        // Retry page 2 succeeds
        failPage2 = false
        viewModel.onLoadMore()
        advanceUntilIdle()
        assertEquals(2, viewModel.uiState.value.items.size)
        assertNull(viewModel.uiState.value.paginationErrorMessage)
        assertFalse(viewModel.uiState.value.hasNextPage)

        // Clear resets items and submitted query
        viewModel.onClearSearch()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.items.isEmpty())
        assertNull(viewModel.uiState.value.submittedQuery)
    }

    @Test
    fun `disabled provider, error with retry, preview without premature tracking, and typed handoff work cleanly`() = runTest {
        var shouldFail = true
        val trackingUrlsCalled = mutableListOf<String>()
        val fakeClient = FakeStockHttpClient { req ->
            if (req.url.contains("/download")) {
                trackingUrlsCalled.add(req.url)
                StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
            } else if (shouldFail) {
                StockHttpResult.Failure(StockHttpError.RateLimited(60L, "Rate limited"))
            } else {
                StockHttpResult.Success(StockHttpResponse(200, unsplashJson(page = 1, total = 1, totalPages = 1)))
            }
        }
        val handoffStore = StockSelectionHandoffStore()
        val registry = configuredRegistry(
            httpClient = fakeClient,
            pixabayEnabled = false,
            openverseEnabled = true,
            unsplashEnabled = true
        )
        val viewModel = StockBrowserViewModel(registry, handoffStore)
        advanceUntilIdle()

        // Disabled provider state visible
        assertTrue(viewModel.uiState.value.providerStatuses[StockImageProvider.PIXABAY] is StockProviderStatus.Disabled)

        // Rate limit error and retry on Unsplash
        viewModel.onProviderFilterSelected(StockProviderFilter.UNSPLASH)
        viewModel.onQueryInputChanged("chapel")
        viewModel.onSubmitSearch()
        advanceUntilIdle()

        assertNotNull(viewModel.uiState.value.errorMessage)
        assertTrue(viewModel.uiState.value.errorMessage!!.contains("rate limit", ignoreCase = true))
        assertFalse(viewModel.uiState.value.errorMessage!!.contains("dummy-un"))

        // Retry succeeds after rate limit clears (note: refresh registry or use ServerError to avoid status lockout)
        val serverErrClient = FakeStockHttpClient { req ->
            if (req.url.contains("/download")) {
                trackingUrlsCalled.add(req.url)
                StockHttpResult.Success(StockHttpResponse(200, """{"url":"ok"}"""))
            } else if (shouldFail) {
                StockHttpResult.Failure(StockHttpError.ServerError(502, "Bad Gateway"))
            } else {
                StockHttpResult.Success(StockHttpResponse(200, unsplashJson(page = 1, total = 1, totalPages = 1)))
            }
        }
        val retryVm = StockBrowserViewModel(configuredRegistry(serverErrClient), handoffStore)
        advanceUntilIdle()
        retryVm.onProviderFilterSelected(StockProviderFilter.UNSPLASH)
        retryVm.onQueryInputChanged("chapel")
        retryVm.onSubmitSearch()
        advanceUntilIdle()
        assertNotNull(retryVm.uiState.value.errorMessage)

        shouldFail = false
        retryVm.onRetrySearch()
        advanceUntilIdle()
        assertNull(retryVm.uiState.value.errorMessage)
        val image = retryVm.uiState.value.items.single()

        // Opening preview does NOT invoke download_location tracking
        retryVm.onOpenPreview(image)
        advanceUntilIdle()
        assertEquals(image, retryVm.uiState.value.previewImage)
        assertTrue(trackingUrlsCalled.isEmpty())

        // Continue to Use Background produces typed handoff preserving tracking token & attribution
        // WITHOUT calling download tracking yet (Phase 6F handles download + tracking)
        retryVm.onContinueToUseBackground(image)
        advanceUntilIdle()
        assertTrue(trackingUrlsCalled.isEmpty())
        assertNull(retryVm.uiState.value.previewImage)

        val handoff = handoffStore.pendingSelection.value
        assertNotNull(handoff)
        assertEquals(StockImageProvider.UNSPLASH, handoff!!.stockImage.provider)
        assertEquals("un-301", handoff.stockImage.providerImageId)
        assertEquals(
            "https://api.unsplash.com/photos/un-301/download?ixid=test1",
            handoff.downloadTrackingEndpoint
        )
        assertTrue(handoff.requiresDownloadTracking)
        assertEquals("Photo by Claire on Unsplash", handoff.attributionText)
    }

    @Test
    fun `duplicate search prevention and cancellation of superseded in-flight search work`() = runTest {
        val gate1 = CompletableDeferred<Unit>()
        var callCount = 0
        val fakeClient = FakeStockHttpClient { req ->
            callCount++
            if (callCount == 1) {
                gate1.await()
            }
            StockHttpResult.Success(
                StockHttpResponse(
                    200,
                    openverseJson(page = 1, totalResults = 1)
                )
            )
        }
        val viewModel = StockBrowserViewModel(configuredRegistry(fakeClient))
        advanceUntilIdle()

        viewModel.onProviderFilterSelected(StockProviderFilter.OPENVERSE)
        viewModel.onQueryInputChanged("peace")
        viewModel.onSubmitSearch()
        // Immediate duplicate tap with identical parameters while in flight should be ignored
        viewModel.onSubmitSearch()
        testScheduler.runCurrent()

        assertTrue(viewModel.uiState.value.isLoading)
        assertEquals(1, callCount)

        // New query cancels prior in-flight search and runs fresh search
        viewModel.onQueryInputChanged("olive")
        viewModel.onSubmitSearch()
        advanceUntilIdle()

        assertEquals(2, callCount)
        assertFalse(viewModel.uiState.value.isLoading)
        assertEquals("olive", viewModel.uiState.value.submittedQuery)
    }
}
