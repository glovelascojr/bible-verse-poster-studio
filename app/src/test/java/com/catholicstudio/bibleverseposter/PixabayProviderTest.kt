package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pixabay.PixabaySearchCache
import com.catholicstudio.bibleverseposter.domain.model.StockDownloadVariant
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicBoolean

class PixabayProviderTest {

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

    private fun devKeyConfigProvider(dummyKey: String = "dummy-test-key-000"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(
                        RedactedCredential.fromRaw(dummyKey)
                    )
                )
            )
        )
    }

    private fun proxyConfigProvider(dummyToken: String = "dummy-proxy-token"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = "https://proxy.example.org/pixabay",
                        clientToken = RedactedCredential.fromRaw(dummyToken)
                    )
                )
            )
        )
    }

    @Test
    fun `default config leaves Pixabay NotConfigured without making network requests`() = runTest {
        val fakeClient = FakeStockHttpClient {
            error("Should not execute network calls when NotConfigured")
        }
        val provider = PixabayProvider(DefaultDisabledStockProviderConfigProvider(), fakeClient)

        assertTrue(provider.getStatus() is StockProviderStatus.NotConfigured)
        val result = provider.search(StockImageSearchRequest(query = "morning light"))
        assertTrue(result is StockSearchResult.NotConfigured)
        assertTrue(fakeClient.capturedRequests.isEmpty())
    }

    @Test
    fun `successful search maps official Pixabay JSON, request parameters, compliance, and 24h cache`() = runTest {
        var nowMs = 1_000_000L
        val cache = PixabaySearchCache(clockMs = { nowMs })
        val sampleJson = """
            {
              "total": 1200,
              "totalHits": 45,
              "hits": [
                {
                  "id": 195893,
                  "pageURL": "https://pixabay.com/photos/blossom-bloom-flower-195893/",
                  "type": "photo",
                  "tags": "blossom, bloom, flower, blossom",
                  "previewURL": "https://cdn.pixabay.com/photo/2013/11/03/11/56/blossom-195893_150.jpg",
                  "previewWidth": 150,
                  "previewHeight": 99,
                  "webformatURL": "https://pixabay.com/get/3dc2b1522bf0_640.jpg",
                  "webformatWidth": 640,
                  "webformatHeight": 426,
                  "largeImageURL": "https://pixabay.com/get/3dc2b1522bf0_1280.jpg",
                  "imageWidth": 4000,
                  "imageHeight": 2667,
                  "user_id": 4829,
                  "user": "Maria"
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeStockHttpClient {
            StockHttpResult.Success(
                com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse(
                    statusCode = 200,
                    body = sampleJson
                )
            )
        }
        val provider = PixabayProvider(
            configProvider = devKeyConfigProvider("dummy-dev-key-xyz"),
            httpClient = fakeClient,
            searchCache = cache
        )

        val request = StockImageSearchRequest(
            query = "  blossom light  ",
            page = 1,
            perPage = 20,
            orientation = StockImageOrientation.PORTRAIT,
            safeSearchOnly = true
        )

        val result = provider.search(request)
        assertTrue(result is StockSearchResult.Success)
        val page = (result as StockSearchResult.Success).page

        // Request parameter verification
        assertEquals(1, fakeClient.capturedRequests.size)
        val sent = fakeClient.capturedRequests.single()
        assertEquals("https://pixabay.com/api/", sent.url)
        assertEquals("dummy-dev-key-xyz", sent.queryParameters["key"])
        assertEquals("blossom light", sent.queryParameters["q"])
        assertEquals("1", sent.queryParameters["page"])
        assertEquals("20", sent.queryParameters["per_page"])
        assertEquals("vertical", sent.queryParameters["orientation"])
        assertEquals("photo", sent.queryParameters["image_type"])
        assertEquals("true", sent.queryParameters["safesearch"])

        // Secret redaction check on request summary
        assertFalse(sent.toString().contains("dummy-dev-key-xyz"))
        assertTrue(sent.toString().contains("key=[REDACTED]"))

        // Mapped StockImage verification
        assertEquals(45, page.totalHits)
        assertEquals(3, page.totalPages)
        assertTrue(page.hasNextPage)
        assertEquals(1, page.items.size)

        val image = page.items.single()
        assertEquals("pixabay:195893", image.stableId)
        assertEquals("195893", image.providerImageId)
        assertEquals(StockImageProvider.PIXABAY, image.provider)
        assertEquals("https://cdn.pixabay.com/photo/2013/11/03/11/56/blossom-195893_150.jpg", image.previewUrl)
        assertEquals("https://pixabay.com/get/3dc2b1522bf0_640.jpg", image.regularUrl)
        assertEquals("https://pixabay.com/get/3dc2b1522bf0_1280.jpg", image.downloadUrl)
        assertEquals("https://pixabay.com/photos/blossom-bloom-flower-195893/", image.sourcePageUrl)
        assertEquals(4000, image.widthPx)
        assertEquals(2667, image.heightPx)
        assertEquals(listOf("blossom", "bloom", "flower"), image.tags)
        assertEquals("Maria", image.attribution.photographerName)
        assertEquals("Photo by Maria on Pixabay", image.attribution.requiredCreditText)
        assertFalse(image.licenseInfo.allowsStandaloneRedistribution)
        assertFalse(image.licenseInfo.requiresDownloadTracking)
        assertEquals("Pixabay Content License", image.licenseInfo.licenseName)

        // Compliance check via prepareDownload and trackDownloadIfRequired
        val prep = provider.prepareDownload(
            StockImageDownloadRequest(image, StockDownloadVariant.POSTER_OPTIMIZED)
        )
        assertTrue(prep is StockDownloadPreparationResult.ComplianceRejected)
        assertTrue(
            (prep as StockDownloadPreparationResult.ComplianceRejected).reason.contains(
                "search preview",
                ignoreCase = true
            )
        )
        assertTrue(provider.trackDownloadIfRequired(image) is StockDownloadTrackingResult.NotRequired)

        // 24-hour cache check: second identical call within 24h hits cache (no second HTTP call)
        nowMs += 60L * 60L * 1000L // +1 hour
        val cachedResult = provider.search(request)
        assertTrue(cachedResult is StockSearchResult.Success)
        assertEquals(1, fakeClient.capturedRequests.size)

        // After 24h TTL expires, executes a fresh HTTP request
        nowMs += PixabaySearchCache.PIXABAY_REQUIRED_CACHE_TTL_MS
        provider.search(request)
        assertEquals(2, fakeClient.capturedRequests.size)
    }

    @Test
    fun `multiple pages and backend proxy mode map pagination and auth headers accurately`() = runTest {
        val pageJson = """
            {
              "total": 50,
              "totalHits": 40,
              "hits": [
                {
                  "id": 222,
                  "pageURL": "https://pixabay.com/photos/sky-222/",
                  "previewURL": "https://cdn.pixabay.com/photo/sky_150.jpg",
                  "webformatURL": "https://pixabay.com/get/sky_640.jpg",
                  "webformatWidth": 640,
                  "webformatHeight": 426,
                  "user": "Lukas"
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeStockHttpClient {
            StockHttpResult.Success(
                com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse(
                    statusCode = 200,
                    body = pageJson
                )
            )
        }
        val provider = PixabayProvider(proxyConfigProvider("dummy-bearer-token"), fakeClient)

        val page1 = provider.search(
            StockImageSearchRequest(
                query = "sky",
                page = 1,
                perPage = 20,
                orientation = StockImageOrientation.LANDSCAPE
            )
        ) as StockSearchResult.Success
        assertEquals(2, page1.page.totalPages)
        assertTrue(page1.page.hasNextPage)

        val proxyReq = fakeClient.capturedRequests.single()
        assertEquals("https://proxy.example.org/pixabay/search", proxyReq.url)
        assertNull(proxyReq.queryParameters["key"])
        assertEquals("horizontal", proxyReq.queryParameters["orientation"])
        assertEquals("Bearer dummy-bearer-token", proxyReq.headers["Authorization"])
        assertFalse(proxyReq.toString().contains("dummy-bearer-token"))

        val page2 = provider.search(
            StockImageSearchRequest(
                query = "sky",
                page = 2,
                perPage = 20,
                orientation = StockImageOrientation.LANDSCAPE
            )
        ) as StockSearchResult.Success
        assertEquals(2, page2.page.page)
        assertFalse(page2.page.hasNextPage)
    }

    @Test
    fun `empty results, missing optional metadata, and invalid image urls are handled safely`() = runTest {
        // 1. Empty hits array
        val emptyClient = FakeStockHttpClient {
            StockHttpResult.Success(
                com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse(
                    statusCode = 200,
                    body = """{"total":0,"totalHits":0,"hits":[]}"""
                )
            )
        }
        val emptyProvider = PixabayProvider(devKeyConfigProvider(), emptyClient)
        val emptyResult = emptyProvider.search(StockImageSearchRequest(query = "zzzznonexistent")) as StockSearchResult.Success
        assertTrue(emptyResult.page.items.isEmpty())
        assertEquals(0, emptyResult.page.totalPages)
        assertFalse(emptyResult.page.hasNextPage)

        // 2. Missing optional metadata & invalid URLs
        val mixedHitsJson = """
            {
              "total": 3,
              "totalHits": 3,
              "hits": [
                {
                  "id": 1,
                  "previewURL": "http://cdn.pixabay.com/insecure.jpg",
                  "previewWidth": 150,
                  "previewHeight": 100
                },
                {
                  "id": 2,
                  "previewURL": "https://evil.example.net/spoof.jpg",
                  "previewWidth": 150,
                  "previewHeight": 100
                },
                {
                  "id": 3,
                  "previewURL": "https://cdn.pixabay.com/photo/valid-thumb_150.jpg",
                  "previewWidth": 150,
                  "previewHeight": 200,
                  "largeImageURL": "http://insecure.pixabay.com/bad.jpg",
                  "pageURL": "https://evil.example.com/bad-page"
                }
              ]
            }
        """.trimIndent()
        val mixedClient = FakeStockHttpClient {
            StockHttpResult.Success(
                com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse(
                    statusCode = 200,
                    body = mixedHitsJson
                )
            )
        }
        val mixedProvider = PixabayProvider(devKeyConfigProvider(), mixedClient)
        val res = mixedProvider.search(StockImageSearchRequest(query = "cross")) as StockSearchResult.Success

        // Only hit #3 survives; insecure optional URLs stripped to null; fallback credit & preview dims used
        assertEquals(1, res.page.items.size)
        val item = res.page.items.single()
        assertEquals("pixabay:3", item.stableId)
        assertEquals(150, item.widthPx)
        assertEquals(200, item.heightPx)
        assertNull(item.downloadUrl)
        assertNull(item.sourcePageUrl)
        assertNull(item.attribution.photographerName)
        assertEquals("Photo from Pixabay", item.attribution.requiredCreditText)
    }

    @Test
    fun `invalid api key, 429 rate limit, 5xx errors, malformed json, and perPage limits map safely without leaking key`() = runTest {
        val secretDummyKey = "dummy-secret-pixabay-key-999"

        // 1. HTTP 400 Invalid or missing API key -> NotConfigured
        val invalidKeyClient = FakeStockHttpClient {
            StockHttpResult.Failure(
                StockHttpError.ClientError(
                    statusCode = 400,
                    safeMessage = "Provider rejected request (HTTP 400).",
                    safeResponseBody = "[ERROR 400] Invalid or missing API key."
                )
            )
        }
        val invalidKeyProvider = PixabayProvider(devKeyConfigProvider(secretDummyKey), invalidKeyClient)
        val invalidKeyRes = invalidKeyProvider.search(StockImageSearchRequest(query = "olive"))
        assertTrue(invalidKeyRes is StockSearchResult.NotConfigured)
        assertFalse((invalidKeyRes as StockSearchResult.NotConfigured).reason.contains(secretDummyKey))

        // 2. HTTP 429 Rate limit -> RateLimited
        val rateLimitClient = FakeStockHttpClient {
            StockHttpResult.Failure(
                StockHttpError.RateLimited(
                    retryAfterSeconds = 45L,
                    safeMessage = "Provider rate limit reached (HTTP 429)."
                )
            )
        }
        val rateLimitProvider = PixabayProvider(devKeyConfigProvider(secretDummyKey), rateLimitClient)
        val rateLimitRes = rateLimitProvider.search(StockImageSearchRequest(query = "olive"))
        assertTrue(rateLimitRes is StockSearchResult.RateLimited)
        assertEquals(45L, (rateLimitRes as StockSearchResult.RateLimited).retryAfterSeconds)

        // 3. HTTP 503 Server error -> NetworkError
        val serverErrClient = FakeStockHttpClient {
            StockHttpResult.Failure(
                StockHttpError.ServerError(503, "Provider service error (HTTP 503).")
            )
        }
        val serverErrProvider = PixabayProvider(devKeyConfigProvider(secretDummyKey), serverErrClient)
        val serverErrRes = serverErrProvider.search(StockImageSearchRequest(query = "olive"))
        assertTrue(serverErrRes is StockSearchResult.NetworkError)
        assertEquals(503, (serverErrRes as StockSearchResult.NetworkError).httpStatusCode)

        // 4. Malformed JSON -> NetworkError
        val malformedClients = listOf(
            "{not valid json",
            """{"total": 5}""",
            "[]"
        )
        malformedClients.forEach { badJson ->
            val badJsonProvider = PixabayProvider(
                devKeyConfigProvider(secretDummyKey),
                FakeStockHttpClient {
                    StockHttpResult.Success(
                        com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse(
                            statusCode = 200,
                            body = badJson
                        )
                    )
                }
            )
            val badRes = badJsonProvider.search(StockImageSearchRequest(query = "olive"))
            assertTrue("Expected NetworkError for JSON: $badJson", badRes is StockSearchResult.NetworkError)
        }

        // 5. Per-page limit < 3 (Pixabay documented minimum = 3) -> ValidationError without HTTP call
        val noCallClient = FakeStockHttpClient { error("Should not call network") }
        val limitProvider = PixabayProvider(devKeyConfigProvider(secretDummyKey), noCallClient)
        val smallPageRes = limitProvider.search(StockImageSearchRequest(query = "olive", perPage = 2))
        assertTrue(smallPageRes is StockSearchResult.ValidationError)
        assertTrue(noCallClient.capturedRequests.isEmpty())
    }

    @Test
    fun `search cancellation cancels underlying HTTP call cleanly`() = runTest {
        val cancelledFlag = AtomicBoolean(false)
        val okHttpClient = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                object : Call {
                    override fun request(): Request = req
                    override fun execute(): Response = error("unused")
                    override fun enqueue(responseCallback: Callback) {
                        // Stay suspended until coroutine cancels
                    }
                    override fun cancel() {
                        cancelledFlag.set(true)
                    }
                    override fun isExecuted(): Boolean = true
                    override fun isCanceled(): Boolean = cancelledFlag.get()
                    override fun clone(): Call = this
                    override fun timeout(): Timeout = Timeout.NONE
                }
            }
        )
        val provider = PixabayProvider(devKeyConfigProvider("dummy-cancel-key"), okHttpClient)

        var caughtCancellation = false
        val job = launch {
            try {
                provider.search(StockImageSearchRequest(query = "light"))
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        testScheduler.advanceUntilIdle()
        job.cancel()
        testScheduler.advanceUntilIdle()

        assertTrue(cancelledFlag.get())
        assertTrue(caughtCancellation)
    }

    @Test
    fun `invalid api key via live OkHttp client path maps HTTP 400 body safely without exposing key`() = runTest {
        val dummyKey = "dummy-okhttp-secret-400"
        val okHttpClient = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                object : Call {
                    override fun request(): Request = req
                    override fun execute(): Response = error("unused")
                    override fun enqueue(responseCallback: Callback) {
                        val response = Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(400)
                            .message("Bad Request")
                            .body("[ERROR 400] Invalid or missing API key".toResponseBody("text/plain".toMediaType()))
                            .build()
                        responseCallback.onResponse(this, response)
                    }
                    override fun cancel() {}
                    override fun isExecuted(): Boolean = true
                    override fun isCanceled(): Boolean = false
                    override fun clone(): Call = this
                    override fun timeout(): Timeout = Timeout.NONE
                }
            }
        )
        val provider = PixabayProvider(devKeyConfigProvider(dummyKey), okHttpClient)
        val result = provider.search(StockImageSearchRequest(query = "peace"))

        assertTrue(result is StockSearchResult.NotConfigured)
        assertFalse((result as StockSearchResult.NotConfigured).reason.contains(dummyKey))
    }
}
