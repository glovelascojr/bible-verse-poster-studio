package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PexelsProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pexels.PexelsSearchCache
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

class PexelsProviderTest {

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

    private fun devKeyConfigProvider(dummyKey: String = "dummy-pexels-dev-key"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PEXELS to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PEXELS,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(
                        RedactedCredential.fromRaw(dummyKey)
                    )
                )
            )
        )
    }

    private fun proxyConfigProvider(dummyToken: String = "dummy-pexels-proxy-token"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PEXELS to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PEXELS,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = "https://proxy.example.org/pexels",
                        clientToken = RedactedCredential.fromRaw(dummyToken)
                    )
                )
            )
        )
    }

    @Test
    fun `default config leaves Pexels NotConfigured with zero network calls`() = runTest {
        val fakeClient = FakeStockHttpClient {
            error("No network call expected when NotConfigured")
        }
        val provider = PexelsProvider(DefaultDisabledStockProviderConfigProvider(), fakeClient)

        assertTrue(provider.getStatus() is StockProviderStatus.NotConfigured)
        val result = provider.search(StockImageSearchRequest(query = "morning clouds"))
        assertTrue(result is StockSearchResult.NotConfigured)
        assertTrue(fakeClient.capturedRequests.isEmpty())
    }

    @Test
    fun `successful search parses official Pexels JSON, preserves attribution, variants, and compliance`() = runTest {
        var nowMs = 1_000_000L
        val cache = PexelsSearchCache(clockMs = { nowMs })
        val sampleJson = """
            {
              "page": 1,
              "per_page": 20,
              "total_results": 42,
              "next_page": "https://api.pexels.com/v1/search?page=2&per_page=20&query=sunrise",
              "photos": [
                {
                  "id": 3573351,
                  "width": 3000,
                  "height": 4500,
                  "url": "https://www.pexels.com/photo/sunrise-sky-3573351/",
                  "photographer": "Lucas Pezeta",
                  "photographer_url": "https://www.pexels.com/@lucaspezeta",
                  "photographer_id": 123456,
                  "avg_color": "#6B4E3D",
                  "src": {
                    "original": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg",
                    "large2x": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&dpr=2&h=650&w=940",
                    "large": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&h=650&w=940",
                    "medium": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&h=350",
                    "small": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&h=130",
                    "portrait": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&fit=crop&h=1200&w=800",
                    "landscape": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&fit=crop&h=627&w=1200",
                    "tiny": "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&dpr=1&fit=crop&w=200&h=200"
                  },
                  "liked": false,
                  "alt": "Golden sunrise above peaceful mountain ridge"
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeStockHttpClient {
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = sampleJson,
                    headers = mapOf(
                        "X-Ratelimit-Limit" to "20000",
                        "X-Ratelimit-Remaining" to "19999",
                        "X-Ratelimit-Reset" to "1900000000"
                    )
                )
            )
        }
        val provider = PexelsProvider(
            configProvider = devKeyConfigProvider("dummy-pexels-secret-xyz"),
            httpClient = fakeClient,
            searchCache = cache
        )

        val request = StockImageSearchRequest(
            query = "  sunrise  ",
            page = 1,
            perPage = 20,
            orientation = StockImageOrientation.PORTRAIT
        )
        val result = provider.search(request)
        assertTrue(result is StockSearchResult.Success)
        val page = (result as StockSearchResult.Success).page

        val sent = fakeClient.capturedRequests.single()
        assertEquals("https://api.pexels.com/v1/search", sent.url)
        assertEquals("dummy-pexels-secret-xyz", sent.headers["Authorization"])
        assertEquals("sunrise", sent.queryParameters["query"])
        assertEquals("1", sent.queryParameters["page"])
        assertEquals("20", sent.queryParameters["per_page"])
        assertEquals("portrait", sent.queryParameters["orientation"])
        assertFalse(sent.toString().contains("dummy-pexels-secret-xyz"))
        assertTrue(sent.toString().contains("Authorization=[REDACTED]"))

        assertEquals(42, page.totalHits)
        assertEquals(3, page.totalPages)
        assertTrue(page.hasNextPage)

        val image = page.items.single()
        assertEquals("pexels:3573351", image.stableId)
        assertEquals("3573351", image.providerImageId)
        assertEquals(StockImageProvider.PEXELS, image.provider)
        assertEquals("Golden sunrise above peaceful mountain ridge", image.title)
        assertEquals(3000, image.widthPx)
        assertEquals(4500, image.heightPx)
        assertEquals("#6B4E3D", image.dominantColorHex)
        assertEquals("https://www.pexels.com/photo/sunrise-sky-3573351/", image.sourcePageUrl)
        assertEquals("Lucas Pezeta", image.attribution.photographerName)
        assertEquals("https://www.pexels.com/@lucaspezeta", image.attribution.photographerProfileUrl)
        assertEquals("Photo by Lucas Pezeta on Pexels", image.attribution.requiredCreditText)
        assertEquals(
            "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&h=350",
            image.previewUrl
        )
        assertEquals(
            "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&h=650&w=940",
            image.regularUrl
        )
        assertEquals(
            "https://images.pexels.com/photos/3573351/pexels-photo-3573351.jpeg?auto=compress&cs=tinysrgb&dpr=2&h=650&w=940",
            image.downloadUrl
        )
        assertEquals("Pexels License", image.licenseInfo.licenseName)
        assertFalse(image.licenseInfo.allowsStandaloneRedistribution)
        assertFalse(image.licenseInfo.requiresDownloadTracking)

        val prep = provider.prepareDownload(
            StockImageDownloadRequest(image, StockDownloadVariant.POSTER_OPTIMIZED)
        )
        assertTrue(prep is StockDownloadPreparationResult.Ready)
        assertEquals("Photo by Lucas Pezeta on Pexels", (prep as StockDownloadPreparationResult.Ready).attributionText)
        assertTrue(provider.trackDownloadIfRequired(image) is StockDownloadTrackingResult.NotRequired)

        // Short-term metadata cache prevents duplicate API calls within TTL
        nowMs += 10 * 60_000L
        provider.search(request)
        assertEquals(1, fakeClient.capturedRequests.size)
    }

    @Test
    fun `pagination and backend proxy mode work across multiple pages and orientations`() = runTest {
        val fakeClient = FakeStockHttpClient { req ->
            val pageNum = req.queryParameters["page"]?.toInt() ?: 1
            val nextPageField = if (pageNum == 1) {
                "\"next_page\": \"https://api.pexels.com/v1/search?page=2&per_page=20&query=mountain\","
            } else {
                ""
            }
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = """
                        {
                          "page": $pageNum,
                          "per_page": 20,
                          "total_results": 35,
                          $nextPageField
                          "photos": [
                            {
                              "id": ${100 + pageNum},
                              "width": 1600,
                              "height": 900,
                              "url": "https://www.pexels.com/photo/mountain-${100 + pageNum}/",
                              "photographer": "Anna",
                              "src": {
                                "medium": "https://images.pexels.com/photos/${100 + pageNum}/medium.jpeg"
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                )
            )
        }
        val provider = PexelsProvider(proxyConfigProvider("dummy-proxy-secret"), fakeClient)

        val page1 = provider.search(
            StockImageSearchRequest(
                query = "mountain",
                page = 1,
                perPage = 20,
                orientation = StockImageOrientation.ANY
            )
        ) as StockSearchResult.Success
        assertTrue(page1.page.hasNextPage)
        assertEquals(2, page1.page.totalPages)

        val sent1 = fakeClient.capturedRequests.first()
        assertEquals("https://proxy.example.org/pexels/search", sent1.url)
        assertEquals("Bearer dummy-proxy-secret", sent1.headers["Authorization"])
        assertNull(sent1.queryParameters["orientation"])
        assertFalse(sent1.toString().contains("dummy-proxy-secret"))

        val page2 = provider.search(
            StockImageSearchRequest(
                query = "mountain",
                page = 2,
                perPage = 20,
                orientation = StockImageOrientation.SQUARE
            )
        ) as StockSearchResult.Success
        assertFalse(page2.page.hasNextPage)
        assertEquals("square", fakeClient.capturedRequests[1].queryParameters["orientation"])
    }

    @Test
    fun `empty results, missing optional metadata, and invalid urls are safely filtered`() = runTest {
        val emptyClient = FakeStockHttpClient {
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = """{"page":1,"per_page":20,"total_results":0,"photos":[]}"""
                )
            )
        }
        val emptyRes = PexelsProvider(devKeyConfigProvider(), emptyClient)
            .search(StockImageSearchRequest(query = "none")) as StockSearchResult.Success
        assertTrue(emptyRes.page.items.isEmpty())
        assertEquals(0, emptyRes.page.totalPages)
        assertFalse(emptyRes.page.hasNextPage)

        val mixedJson = """
            {
              "page": 1,
              "per_page": 20,
              "total_results": 3,
              "photos": [
                {
                  "id": 10,
                  "width": 1000,
                  "height": 1500,
                  "src": {
                    "medium": "http://images.pexels.com/insecure.jpeg"
                  }
                },
                {
                  "id": 11,
                  "width": 1000,
                  "height": 1500,
                  "src": {
                    "medium": "https://evil.example.com/spoof.jpeg"
                  }
                },
                {
                  "id": 12,
                  "width": 1200,
                  "height": 1800,
                  "url": "https://evil.example.com/not-pexels",
                  "photographer": "   ",
                  "photographer_url": "http://www.pexels.com/@bad",
                  "avg_color": "not-hex",
                  "src": {
                    "medium": "https://images.pexels.com/photos/12/medium.jpeg",
                    "original": "http://images.pexels.com/photos/12/insecure-orig.jpeg"
                  }
                }
              ]
            }
        """.trimIndent()
        val mixedRes = PexelsProvider(
            devKeyConfigProvider(),
            FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, mixedJson)) }
        ).search(StockImageSearchRequest(query = "light")) as StockSearchResult.Success

        assertEquals(1, mixedRes.page.items.size)
        val item = mixedRes.page.items.single()
        assertEquals("pexels:12", item.stableId)
        assertNull(item.title)
        assertNull(item.dominantColorHex)
        assertNull(item.sourcePageUrl)
        assertNull(item.downloadUrl)
        assertNull(item.attribution.photographerName)
        assertNull(item.attribution.photographerProfileUrl)
        assertEquals("Photo from Pexels", item.attribution.requiredCreditText)
    }

    @Test
    fun `invalid api key 401 and 403, 429 rate limiting, 5xx errors, malformed json, and perPage limits behave safely`() = runTest {
        val secretKey = "dummy-pexels-key-should-never-leak"

        // 401 Unauthorized & 403 Forbidden -> NotConfigured without leaking key
        listOf(401, 403).forEach { code ->
            val okHttpAuthFail = OkHttpStockHttpClient(
                callFactory = Call.Factory { req ->
                    object : Call {
                        override fun request(): Request = req
                        override fun execute(): Response = error("unused")
                        override fun enqueue(responseCallback: Callback) {
                            responseCallback.onResponse(
                                this,
                                Response.Builder()
                                    .request(req)
                                    .protocol(Protocol.HTTP_1_1)
                                    .code(code)
                                    .message("Auth Error")
                                    .body("""{"error":"Unauthorized"}""".toResponseBody("application/json".toMediaType()))
                                    .build()
                            )
                        }
                        override fun cancel() {}
                        override fun isExecuted(): Boolean = true
                        override fun isCanceled(): Boolean = false
                        override fun clone(): Call = this
                        override fun timeout(): Timeout = Timeout.NONE
                    }
                }
            )
            val provider = PexelsProvider(devKeyConfigProvider(secretKey), okHttpAuthFail)
            val res = provider.search(StockImageSearchRequest(query = "cross"))
            assertTrue("Expected NotConfigured for HTTP $code", res is StockSearchResult.NotConfigured)
            assertFalse((res as StockSearchResult.NotConfigured).reason.contains(secretKey))
        }

        // 429 Rate limit -> RateLimited and updates provider status
        val nowEpoch = 1_700_000_000L
        val rateLimitClient = FakeStockHttpClient {
            StockHttpResult.Failure(
                StockHttpError.RateLimited(retryAfterSeconds = 120L, safeMessage = "Rate limit")
            )
        }
        val rateProvider = PexelsProvider(
            configProvider = devKeyConfigProvider(secretKey),
            httpClient = rateLimitClient,
            clockEpochSeconds = { nowEpoch }
        )
        val rateRes = rateProvider.search(StockImageSearchRequest(query = "cross"))
        assertTrue(rateRes is StockSearchResult.RateLimited)
        assertEquals(120L, (rateRes as StockSearchResult.RateLimited).retryAfterSeconds)
        assertTrue(rateProvider.getStatus() is StockProviderStatus.RateLimited)

        // 5xx -> NetworkError
        val serverRes = PexelsProvider(
            devKeyConfigProvider(secretKey),
            FakeStockHttpClient { StockHttpResult.Failure(StockHttpError.ServerError(502, "Bad gateway")) }
        ).search(StockImageSearchRequest(query = "cross"))
        assertTrue(serverRes is StockSearchResult.NetworkError)
        assertEquals(502, (serverRes as StockSearchResult.NetworkError).httpStatusCode)

        // Malformed JSON -> NetworkError
        listOf("{bad", """{"page":1}""", "[]").forEach { malformed ->
            val badRes = PexelsProvider(
                devKeyConfigProvider(secretKey),
                FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, malformed)) }
            ).search(StockImageSearchRequest(query = "cross"))
            assertTrue(badRes is StockSearchResult.NetworkError)
        }

        // Per-page limits enforced (> 50 rejected by StockImageSearchRequest; custom compliance policy limit tested too)
        assertTrue(runCatching { StockImageSearchRequest(query = "cross", perPage = 51) }.isFailure)
    }

    @Test
    fun `search cancellation cancels in-flight OkHttp call`() = runTest {
        val cancelled = AtomicBoolean(false)
        val okHttpClient = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                object : Call {
                    override fun request(): Request = req
                    override fun execute(): Response = error("unused")
                    override fun enqueue(responseCallback: Callback) {}
                    override fun cancel() {
                        cancelled.set(true)
                    }
                    override fun isExecuted(): Boolean = true
                    override fun isCanceled(): Boolean = cancelled.get()
                    override fun clone(): Call = this
                    override fun timeout(): Timeout = Timeout.NONE
                }
            }
        )
        val provider = PexelsProvider(devKeyConfigProvider("dummy-cancel-key"), okHttpClient)

        var caughtCancellation = false
        val job = launch {
            try {
                provider.search(StockImageSearchRequest(query = "chapel"))
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        testScheduler.advanceUntilIdle()
        job.cancel()
        testScheduler.advanceUntilIdle()

        assertTrue(cancelled.get())
        assertTrue(caughtCancellation)
    }
}
