package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PexelsProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash.UnsplashSearchCache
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

class UnsplashProviderTest {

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

    private fun devKeyConfigProvider(dummyKey: String = "dummy-unsplash-dev-key"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(
                        RedactedCredential.fromRaw(dummyKey)
                    )
                )
            )
        )
    }

    private fun proxyConfigProvider(dummyToken: String = "dummy-unsplash-proxy-token"): InMemoryStockProviderConfigProvider {
        return InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.UNSPLASH to StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = "https://proxy.example.org/unsplash",
                        clientToken = RedactedCredential.fromRaw(dummyToken)
                    )
                )
            )
        )
    }

    @Test
    fun `default config leaves Unsplash NotConfigured with zero network calls`() = runTest {
        val fakeClient = FakeStockHttpClient {
            error("No network call expected when Unsplash is NotConfigured")
        }
        val provider = UnsplashProvider(DefaultDisabledStockProviderConfigProvider(), fakeClient)

        assertTrue(provider.getStatus() is StockProviderStatus.NotConfigured)
        val result = provider.search(StockImageSearchRequest(query = "morning light"))
        assertTrue(result is StockSearchResult.NotConfigured)
        assertTrue(fakeClient.capturedRequests.isEmpty())
    }

    @Test
    fun `successful search parses official Unsplash JSON, attribution, UTM params, compliance, and does not trigger tracking prematurely`() = runTest {
        var nowMs = 1_000_000L
        val cache = UnsplashSearchCache(clockMs = { nowMs })
        val sampleJson = """
            {
              "total": 52,
              "total_pages": 3,
              "results": [
                {
                  "id": "eOLpJyE6668",
                  "width": 3000,
                  "height": 4500,
                  "color": "#5C4B3B",
                  "description": null,
                  "alt_description": "Sunbeams shining inside quiet stone chapel",
                  "urls": {
                    "raw": "https://images.unsplash.com/photo-1500000000?ixid=MnwzNjA",
                    "full": "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=srgb&fm=jpg&q=85",
                    "regular": "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=tinysrgb&fit=max&fm=jpg&q=80&w=1080",
                    "small": "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=tinysrgb&fit=max&fm=jpg&q=80&w=400",
                    "thumb": "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=tinysrgb&fit=max&fm=jpg&q=80&w=200"
                  },
                  "links": {
                    "self": "https://api.unsplash.com/photos/eOLpJyE6668",
                    "html": "https://unsplash.com/photos/eOLpJyE6668",
                    "download": "https://unsplash.com/photos/eOLpJyE6668/download?force=true",
                    "download_location": "https://api.unsplash.com/photos/eOLpJyE6668/download?ixid=MnwzNjAxMjN8MHwxfHNlYXJjaHwxfHxjaGFwZWx8ZW58MHx8fHwxNzAwMDAwMDAwfDA"
                  },
                  "user": {
                    "id": "u-99",
                    "username": "claire_d",
                    "name": "Claire Dubois",
                    "links": {
                      "html": "https://unsplash.com/@claire_d"
                    }
                  }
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
                        "X-Ratelimit-Limit" to "50",
                        "X-Ratelimit-Remaining" to "49"
                    )
                )
            )
        }
        val provider = UnsplashProvider(
            configProvider = devKeyConfigProvider("dummy-unsplash-secret-123"),
            httpClient = fakeClient,
            searchCache = cache,
            clockMs = { nowMs }
        )

        val request = StockImageSearchRequest(
            query = "  chapel light  ",
            page = 1,
            perPage = 20,
            orientation = StockImageOrientation.PORTRAIT,
            safeSearchOnly = true
        )
        val result = provider.search(request)
        assertTrue(result is StockSearchResult.Success)
        val page = (result as StockSearchResult.Success).page

        // Only 1 search request sent; NO download tracking call triggered on search
        assertEquals(1, fakeClient.capturedRequests.size)
        val sent = fakeClient.capturedRequests.single()
        assertEquals("https://api.unsplash.com/search/photos", sent.url)
        assertEquals("Client-ID dummy-unsplash-secret-123", sent.headers["Authorization"])
        assertEquals("v1", sent.headers["Accept-Version"])
        assertEquals("chapel light", sent.queryParameters["query"])
        assertEquals("1", sent.queryParameters["page"])
        assertEquals("20", sent.queryParameters["per_page"])
        assertEquals("portrait", sent.queryParameters["orientation"])
        assertEquals("high", sent.queryParameters["content_filter"])
        assertFalse(sent.toString().contains("dummy-unsplash-secret-123"))
        assertTrue(sent.toString().contains("Authorization=[REDACTED]"))

        assertEquals(52, page.totalHits)
        assertEquals(3, page.totalPages)
        assertTrue(page.hasNextPage)

        val image = page.items.single()
        assertEquals("unsplash:eOLpJyE6668", image.stableId)
        assertEquals("eOLpJyE6668", image.providerImageId)
        assertEquals(StockImageProvider.UNSPLASH, image.provider)
        assertEquals("Sunbeams shining inside quiet stone chapel", image.title)
        assertEquals(3000, image.widthPx)
        assertEquals(4500, image.heightPx)
        assertEquals("#5C4B3B", image.dominantColorHex)
        assertEquals("Claire Dubois", image.attribution.photographerName)
        assertEquals("Photo by Claire Dubois on Unsplash", image.attribution.requiredCreditText)
        assertEquals(
            "https://unsplash.com/@claire_d?utm_source=bible_verse_poster_studio&utm_medium=referral",
            image.attribution.photographerProfileUrl
        )
        assertEquals(
            "https://unsplash.com/photos/eOLpJyE6668?utm_source=bible_verse_poster_studio&utm_medium=referral",
            image.sourcePageUrl
        )
        assertEquals(
            "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=tinysrgb&fit=max&fm=jpg&q=80&w=400",
            image.previewUrl
        )
        assertEquals(
            "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=tinysrgb&fit=max&fm=jpg&q=80&w=1080",
            image.regularUrl
        )
        assertEquals(
            "https://images.unsplash.com/photo-1500000000?crop=entropy&cs=srgb&fm=jpg&q=85",
            image.downloadUrl
        )
        assertEquals(
            "https://api.unsplash.com/photos/eOLpJyE6668/download?ixid=MnwzNjAxMjN8MHwxfHNlYXJjaHwxfHxjaGFwZWx8ZW58MHx8fHwxNzAwMDAwMDAwfDA",
            image.downloadTrackingToken
        )
        assertEquals("Unsplash License", image.licenseInfo.licenseName)
        assertTrue(image.licenseInfo.requiresDownloadTracking)
        assertFalse(image.licenseInfo.allowsStandaloneRedistribution)

        // prepareDownload validates metadata and returns Ready WITHOUT firing tracking request prematurely
        val prep = provider.prepareDownload(
            StockImageDownloadRequest(image, StockDownloadVariant.POSTER_OPTIMIZED)
        )
        assertTrue(prep is StockDownloadPreparationResult.Ready)
        val ready = prep as StockDownloadPreparationResult.Ready
        assertTrue(ready.requiresDownloadTracking)
        assertEquals(image.downloadTrackingToken, ready.downloadTrackingEndpoint)
        assertEquals("Photo by Claire Dubois on Unsplash", ready.attributionText)
        assertEquals(1, fakeClient.capturedRequests.size)

        // Brief ephemeral search metadata cache protects 50 req/hr quota within 10-minute window
        nowMs += 2 * 60_000L
        provider.search(request)
        assertEquals(1, fakeClient.capturedRequests.size)
    }

    @Test
    fun `pagination, squarish orientation, and backend proxy mode work across pages`() = runTest {
        val fakeClient = FakeStockHttpClient { req ->
            val pageNum = req.queryParameters["page"]?.toInt() ?: 1
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = """
                        {
                          "total": 35,
                          "total_pages": 2,
                          "results": [
                            {
                              "id": "photo-$pageNum",
                              "width": 2000,
                              "height": 2000,
                              "urls": {
                                "small": "https://images.unsplash.com/photo-$pageNum?w=400",
                                "regular": "https://images.unsplash.com/photo-$pageNum?w=1080"
                              },
                              "links": {
                                "html": "https://unsplash.com/photos/photo-$pageNum",
                                "download_location": "https://api.unsplash.com/photos/photo-$pageNum/download?ixid=abc$pageNum"
                              },
                              "user": {
                                "name": "Marcus"
                              }
                            }
                          ]
                        }
                    """.trimIndent()
                )
            )
        }
        val provider = UnsplashProvider(proxyConfigProvider("dummy-proxy-secret"), fakeClient)

        val page1 = provider.search(
            StockImageSearchRequest(
                query = "olive",
                page = 1,
                perPage = 20,
                orientation = StockImageOrientation.SQUARE
            )
        ) as StockSearchResult.Success
        assertTrue(page1.page.hasNextPage)
        assertEquals(2, page1.page.totalPages)

        val req1 = fakeClient.capturedRequests[0]
        assertEquals("https://proxy.example.org/unsplash/search/photos", req1.url)
        assertEquals("Bearer dummy-proxy-secret", req1.headers["Authorization"])
        assertEquals("v1", req1.headers["Accept-Version"])
        assertEquals("squarish", req1.queryParameters["orientation"])
        assertFalse(req1.toString().contains("dummy-proxy-secret"))

        val page2 = provider.search(
            StockImageSearchRequest(
                query = "olive",
                page = 2,
                perPage = 20,
                orientation = StockImageOrientation.ANY
            )
        ) as StockSearchResult.Success
        assertFalse(page2.page.hasNextPage)
        assertNull(fakeClient.capturedRequests[1].queryParameters["orientation"])
    }

    @Test
    fun `empty results, missing optional metadata, invalid urls, and missing download_location are safely filtered`() = runTest {
        val emptyClient = FakeStockHttpClient {
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = """{"total":0,"total_pages":0,"results":[]}"""
                )
            )
        }
        val emptyRes = UnsplashProvider(devKeyConfigProvider(), emptyClient)
            .search(StockImageSearchRequest(query = "nothing")) as StockSearchResult.Success
        assertTrue(emptyRes.page.items.isEmpty())
        assertEquals(0, emptyRes.page.totalPages)
        assertFalse(emptyRes.page.hasNextPage)

        val mixedJson = """
            {
              "total": 5,
              "total_pages": 1,
              "results": [
                {
                  "id": "bad-http",
                  "width": 1000,
                  "height": 1500,
                  "urls": { "small": "http://images.unsplash.com/insecure" },
                  "links": { "download_location": "https://api.unsplash.com/photos/bad-http/download?ixid=1" }
                },
                {
                  "id": "bad-host",
                  "width": 1000,
                  "height": 1500,
                  "urls": { "small": "https://evil.example.com/spoof.jpg" },
                  "links": { "download_location": "https://api.unsplash.com/photos/bad-host/download?ixid=2" }
                },
                {
                  "id": "missing-tracking",
                  "width": 1000,
                  "height": 1500,
                  "urls": { "small": "https://images.unsplash.com/photo-missing?w=400" },
                  "links": { "html": "https://unsplash.com/photos/missing-tracking" }
                },
                {
                  "id": "tracking-equals-asset",
                  "width": 1000,
                  "height": 1500,
                  "urls": { "small": "https://images.unsplash.com/photo-same?w=400" },
                  "links": { "download_location": "https://images.unsplash.com/photo-same?w=400" }
                },
                {
                  "id": "valid-minimal",
                  "width": 1200,
                  "height": 1800,
                  "color": "bad-color",
                  "urls": {
                    "small": "https://images.unsplash.com/photo-valid?w=400",
                    "full": "http://images.unsplash.com/insecure-full"
                  },
                  "links": {
                    "html": "https://evil.example.com/spoof-page",
                    "download_location": "https://api.unsplash.com/photos/valid-minimal/download?ixid=valid9"
                  },
                  "user": {
                    "name": "   ",
                    "links": {
                      "html": "http://unsplash.com/@insecure"
                    }
                  }
                }
              ]
            }
        """.trimIndent()

        val mixedRes = UnsplashProvider(
            devKeyConfigProvider(),
            FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, mixedJson)) }
        ).search(StockImageSearchRequest(query = "light")) as StockSearchResult.Success

        assertEquals(1, mixedRes.page.items.size)
        val item = mixedRes.page.items.single()
        assertEquals("unsplash:valid-minimal", item.stableId)
        assertNull(item.title)
        assertNull(item.dominantColorHex)
        assertNull(item.sourcePageUrl)
        assertNull(item.downloadUrl)
        assertNull(item.attribution.photographerName)
        assertNull(item.attribution.photographerProfileUrl)
        assertEquals("Photo from Unsplash", item.attribution.requiredCreditText)
    }

    @Test
    fun `download tracking triggers only on explicit request, preserves download_location, deduplicates repeats, and handles errors safely`() = runTest {
        var nowMs = 5_000_000L
        var shouldFailNextTrack = true
        val fakeClient = FakeStockHttpClient { req ->
            if (req.url.contains("/search/photos")) {
                StockHttpResult.Success(
                    StockHttpResponse(
                        statusCode = 200,
                        body = """
                            {
                              "total": 1,
                              "total_pages": 1,
                              "results": [
                                {
                                  "id": "track-77",
                                  "width": 1080,
                                  "height": 1620,
                                  "urls": {
                                    "small": "https://images.unsplash.com/photo-77?w=400",
                                    "regular": "https://images.unsplash.com/photo-77?w=1080"
                                  },
                                  "links": {
                                    "html": "https://unsplash.com/photos/track-77",
                                    "download": "https://unsplash.com/photos/track-77/download?force=true",
                                    "download_location": "https://api.unsplash.com/photos/track-77/download?ixid=trackXYZ"
                                  },
                                  "user": { "name": "Sofia" }
                                }
                              ]
                            }
                        """.trimIndent()
                    )
                )
            } else if (shouldFailNextTrack) {
                StockHttpResult.Failure(StockHttpError.ServerError(503, "Tracking unavailable"))
            } else {
                StockHttpResult.Success(
                    StockHttpResponse(
                        statusCode = 200,
                        body = """{"url":"https://images.unsplash.com/photo-77"}"""
                    )
                )
            }
        }

        val devSecret = "dummy-track-secret-abc"
        val provider = UnsplashProvider(
            configProvider = devKeyConfigProvider(devSecret),
            httpClient = fakeClient,
            clockMs = { nowMs }
        )

        val searchResult = provider.search(StockImageSearchRequest(query = "candles")) as StockSearchResult.Success
        val image = searchResult.page.items.single()
        assertEquals(1, fakeClient.capturedRequests.size) // Only search executed

        // Reject substituted image URL as tracking endpoint with zero HTTP calls
        val spoofed = image.copy(downloadTrackingToken = image.regularUrl)
        assertTrue(
            provider.prepareDownload(
                StockImageDownloadRequest(spoofed, StockDownloadVariant.POSTER_OPTIMIZED)
            ) is StockDownloadPreparationResult.ComplianceRejected
        )
        assertTrue(provider.trackDownloadIfRequired(spoofed) is StockDownloadTrackingResult.ValidationError)
        assertEquals(1, fakeClient.capturedRequests.size)

        // Failed tracking returns Failed cleanly without caching failure or leaking credentials
        val failedTrack = provider.trackDownloadIfRequired(image)
        assertTrue(failedTrack is StockDownloadTrackingResult.Failed)
        assertEquals(503, (failedTrack as StockDownloadTrackingResult.Failed).httpStatusCode)
        assertFalse(failedTrack.safeMessage.contains(devSecret))
        assertEquals(2, fakeClient.capturedRequests.size)

        // Explicit retry succeeds and hits exact download_location URL with Client-ID & Accept-Version
        shouldFailNextTrack = false
        val tracked1 = provider.trackDownloadIfRequired(image)
        assertTrue(tracked1 is StockDownloadTrackingResult.Tracked)
        assertEquals("track-77", (tracked1 as StockDownloadTrackingResult.Tracked).imageId)
        assertEquals(3, fakeClient.capturedRequests.size)

        val trackReq = fakeClient.capturedRequests[2]
        assertEquals(StockHttpMethod.GET, trackReq.method)
        assertEquals(
            "https://api.unsplash.com/photos/track-77/download?ixid=trackXYZ",
            trackReq.url
        )
        assertTrue(trackReq.queryParameters.isEmpty())
        assertEquals("Client-ID $devSecret", trackReq.headers["Authorization"])
        assertEquals("v1", trackReq.headers["Accept-Version"])
        assertFalse(trackReq.toString().contains(devSecret))

        // Duplicate calls from Compose recomposition within dedup TTL do NOT emit duplicate HTTP calls
        nowMs += 5_000L
        val tracked2 = provider.trackDownloadIfRequired(image)
        assertTrue(tracked2 is StockDownloadTrackingResult.Tracked)
        assertEquals(3, fakeClient.capturedRequests.size)

        // Action-scoped tracking deduplicates the same actionId but tracks genuinely new insertions
        val action1First = provider.trackDownloadIfRequired(image, qualifyingActionId = "action-1")
        val action1Repeat = provider.trackDownloadIfRequired(image, qualifyingActionId = "action-1")
        val action2New = provider.trackDownloadIfRequired(image, qualifyingActionId = "action-2")
        assertTrue(action1First is StockDownloadTrackingResult.Tracked)
        assertTrue(action1Repeat is StockDownloadTrackingResult.Tracked)
        assertTrue(action2New is StockDownloadTrackingResult.Tracked)
        assertEquals(5, fakeClient.capturedRequests.size)

        // BackendProxy mode routes tracking through proxy endpoint without exposing client keys
        val proxyClient = FakeStockHttpClient {
            StockHttpResult.Success(StockHttpResponse(200, """{"ok":true}"""))
        }
        val proxyProvider = UnsplashProvider(proxyConfigProvider("dummy-proxy-token-77"), proxyClient)
        val proxyTrack = proxyProvider.trackDownloadIfRequired(image)
        assertTrue(proxyTrack is StockDownloadTrackingResult.Tracked)
        val proxyReq = proxyClient.capturedRequests.single()
        assertEquals("https://proxy.example.org/unsplash/track-download", proxyReq.url)
        assertEquals(
            "https://api.unsplash.com/photos/track-77/download?ixid=trackXYZ",
            proxyReq.queryParameters["download_location"]
        )
        assertEquals("track-77", proxyReq.queryParameters["photo_id"])
        assertEquals("Bearer dummy-proxy-token-77", proxyReq.headers["Authorization"])
        assertFalse(proxyReq.toString().contains("dummy-proxy-token-77"))
    }

    @Test
    fun `invalid credentials 401 and 403, 429 rate limiting, 5xx, malformed json, and perPage limits behave safely`() = runTest {
        val secretKey = "dummy-unsplash-key-no-leak"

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
                                    .message("Auth Failed")
                                    .body("""{"errors":["OAuth error: The access token is invalid"]}""".toResponseBody("application/json".toMediaType()))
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
            val res = UnsplashProvider(devKeyConfigProvider(secretKey), okHttpAuthFail)
                .search(StockImageSearchRequest(query = "cross"))
            assertTrue("Expected NotConfigured for HTTP $code", res is StockSearchResult.NotConfigured)
            assertFalse((res as StockSearchResult.NotConfigured).reason.contains(secretKey))
        }

        // 429 Rate limiting -> RateLimited and updates getStatus()
        val nowMs = 1_700_000_000_000L
        val rateProvider = UnsplashProvider(
            configProvider = devKeyConfigProvider(secretKey),
            httpClient = FakeStockHttpClient {
                StockHttpResult.Failure(
                    StockHttpError.RateLimited(retryAfterSeconds = 300L, safeMessage = "Rate Limit Exceeded")
                )
            },
            clockMs = { nowMs }
        )
        val rateRes = rateProvider.search(StockImageSearchRequest(query = "cross"))
        assertTrue(rateRes is StockSearchResult.RateLimited)
        assertEquals(300L, (rateRes as StockSearchResult.RateLimited).retryAfterSeconds)
        assertTrue(rateProvider.getStatus() is StockProviderStatus.RateLimited)

        // 5xx -> NetworkError
        val serverRes = UnsplashProvider(
            devKeyConfigProvider(secretKey),
            FakeStockHttpClient { StockHttpResult.Failure(StockHttpError.ServerError(500, "Server error")) }
        ).search(StockImageSearchRequest(query = "cross"))
        assertTrue(serverRes is StockSearchResult.NetworkError)
        assertEquals(500, (serverRes as StockSearchResult.NetworkError).httpStatusCode)

        // Malformed JSON -> NetworkError
        listOf("{bad", """{"total":1}""", "[]").forEach { malformed ->
            val badRes = UnsplashProvider(
                devKeyConfigProvider(secretKey),
                FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, malformed)) }
            ).search(StockImageSearchRequest(query = "cross"))
            assertTrue(badRes is StockSearchResult.NetworkError)
        }

        // Per-page > 30 rejected without network call
        val noCallClient = FakeStockHttpClient { error("No HTTP call expected when perPage > 30") }
        val overLimitRes = UnsplashProvider(devKeyConfigProvider(secretKey), noCallClient)
            .search(StockImageSearchRequest(query = "cross", perPage = 31))
        assertTrue(overLimitRes is StockSearchResult.ValidationError)
        assertTrue(noCallClient.capturedRequests.isEmpty())
    }

    @Test
    fun `search cancellation cancels in-flight OkHttp call and all three providers remain independently configurable`() = runTest {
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
        val unsplashCancelProvider = UnsplashProvider(devKeyConfigProvider("dummy-cancel-key"), okHttpClient)

        var caughtCancellation = false
        val job = launch {
            try {
                unsplashCancelProvider.search(StockImageSearchRequest(query = "dawn"))
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        testScheduler.advanceUntilIdle()
        job.cancel()
        testScheduler.advanceUntilIdle()

        assertTrue(cancelled.get())
        assertTrue(caughtCancellation)

        // Confirm independent configurability across Pixabay, Pexels, and Unsplash
        val configProvider = InMemoryStockProviderConfigProvider(
            mapOf(
                StockImageProvider.PIXABAY to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("pixabay-dummy"))
                ),
                StockImageProvider.PEXELS to StockProviderRuntimeConfig(
                    provider = StockImageProvider.PEXELS,
                    enabled = false,
                    authMode = StockProviderAuthMode.BackendProxy("https://proxy.example.org/pexels")
                )
                // UNSPLASH intentionally unconfigured
            )
        )
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, okHttpClient),
                PexelsProvider(configProvider, okHttpClient),
                UnsplashProvider(configProvider, okHttpClient)
            )
        )
        assertTrue(registry.getProvider(StockImageProvider.PIXABAY).getStatus() is StockProviderStatus.Available)
        assertTrue(registry.getProvider(StockImageProvider.PEXELS).getStatus() is StockProviderStatus.Disabled)
        assertTrue(registry.getProvider(StockImageProvider.UNSPLASH).getStatus() is StockProviderStatus.NotConfigured)
    }
}
