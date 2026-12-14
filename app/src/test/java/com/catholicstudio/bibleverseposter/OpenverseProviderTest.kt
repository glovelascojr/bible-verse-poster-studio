package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResponse
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.openverse.OpenverseSearchCache
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.StockDownloadVariant
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OpenverseProviderTest {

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

    private fun anonymousConfigProvider(enabled: Boolean = true): StockProviderConfigProvider {
        return object : StockProviderConfigProvider {
            override suspend fun getConfig(provider: StockImageProvider): StockProviderRuntimeConfig {
                return StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = enabled,
                    authMode = StockProviderAuthMode.PublicAnonymous,
                    disabledReason = if (!enabled) "Disabled in Settings" else null
                )
            }
        }
    }

    private fun proxyConfigProvider(token: String = "dummy-openverse-proxy-token"): StockProviderConfigProvider {
        return object : StockProviderConfigProvider {
            override suspend fun getConfig(provider: StockImageProvider): StockProviderRuntimeConfig {
                return StockProviderRuntimeConfig(
                    provider = StockImageProvider.OPENVERSE,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = "https://proxy.example.org/openverse",
                        clientToken = RedactedCredential.fromRaw(token)
                    )
                )
            }
        }
    }

    @Test
    fun `public anonymous mode calls official v1 images endpoint without auth credentials and caches within TTL`() = runTest {
        var nowMs = 1_000_000L
        val cache = OpenverseSearchCache(clockMs = { nowMs })
        val sampleJson = """
            {
              "result_count": 42,
              "page_count": 3,
              "results": [
                {
                  "id": "ov-abc-123",
                  "title": "Sunlit Cloister Arches",
                  "url": "https://upload.wikimedia.org/wikipedia/commons/cloister_full.jpg",
                  "thumbnail": "https://api.openverse.org/v1/images/ov-abc-123/thumb/",
                  "foreign_landing_url": "https://commons.wikimedia.org/wiki/File:Cloister.jpg",
                  "creator": "Brother Anselm",
                  "creator_url": "https://commons.wikimedia.org/wiki/User:Anselm",
                  "license": "by-sa",
                  "license_version": "4.0",
                  "license_url": "https://creativecommons.org/licenses/by-sa/4.0/",
                  "width": 2048,
                  "height": 3072,
                  "mature": false,
                  "tags": [
                    {"name": "cloister"},
                    {"name": "architecture"},
                    "sunlight"
                  ]
                }
              ]
            }
        """.trimIndent()

        val fakeClient = FakeStockHttpClient {
            StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = 200,
                    body = sampleJson,
                    headers = mapOf("X-Ratelimit-Remaining" to "59")
                )
            )
        }

        val provider = OpenverseProvider(
            configProvider = anonymousConfigProvider(enabled = true),
            httpClient = fakeClient,
            searchCache = cache
        )

        assertEquals(StockProviderStatus.Available, provider.getStatus())

        val request = StockImageSearchRequest(
            query = "  cloister light  ",
            page = 1,
            perPage = 20,
            orientation = StockImageOrientation.PORTRAIT,
            safeSearchOnly = true
        )
        val result = provider.search(request)
        assertTrue(result is StockSearchResult.Success)
        val page = (result as StockSearchResult.Success).page

        assertEquals(1, fakeClient.capturedRequests.size)
        val sent = fakeClient.capturedRequests.single()
        assertEquals("https://api.openverse.org/v1/images/", sent.url)
        assertEquals(StockHttpMethod.GET, sent.method)
        assertNull(sent.headers["Authorization"])
        assertEquals("application/json", sent.headers["Accept"])
        assertEquals("cloister light", sent.queryParameters["q"])
        assertEquals("1", sent.queryParameters["page"])
        assertEquals("20", sent.queryParameters["page_size"])
        assertEquals("tall", sent.queryParameters["aspect_ratio"])
        assertEquals("false", sent.queryParameters["mature"])

        assertEquals(42, page.totalHits)
        assertEquals(3, page.totalPages)
        assertTrue(page.hasNextPage)

        val image = page.items.single()
        assertEquals("openverse:ov-abc-123", image.stableId)
        assertEquals("ov-abc-123", image.providerImageId)
        assertEquals("Sunlit Cloister Arches", image.title)
        assertEquals("https://api.openverse.org/v1/images/ov-abc-123/thumb/", image.previewUrl)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/cloister_full.jpg", image.regularUrl)
        assertEquals("https://upload.wikimedia.org/wikipedia/commons/cloister_full.jpg", image.downloadUrl)
        assertEquals("https://commons.wikimedia.org/wiki/File:Cloister.jpg", image.sourcePageUrl)
        assertEquals("Brother Anselm", image.attribution.photographerName)
        assertEquals("https://commons.wikimedia.org/wiki/User:Anselm", image.attribution.photographerProfileUrl)
        assertEquals("CC BY-SA 4.0", image.licenseInfo.licenseName)
        assertEquals("https://creativecommons.org/licenses/by-sa/4.0/", image.licenseInfo.licenseUrl)
        assertEquals("Image by Brother Anselm (CC BY-SA 4.0) via Openverse", image.attribution.requiredCreditText)
        assertTrue(image.licenseInfo.allowsCommercialUse)
        assertTrue(image.licenseInfo.allowsOfflinePosterWorkspaceUse)
        assertFalse(image.licenseInfo.allowsStandaloneRedistribution)
        assertEquals(listOf("cloister", "architecture", "sunlight"), image.tags)

        val prep = provider.prepareDownload(StockImageDownloadRequest(image, StockDownloadVariant.POSTER_OPTIMIZED))
        assertTrue(prep is StockDownloadPreparationResult.Ready)
        val ready = prep as StockDownloadPreparationResult.Ready
        assertFalse(ready.requiresDownloadTracking)
        assertEquals("Image by Brother Anselm (CC BY-SA 4.0) via Openverse", ready.attributionText)
        assertTrue(provider.trackDownloadIfRequired(image) is StockDownloadTrackingResult.NotRequired)

        // Cached within TTL
        nowMs += 2 * 60_000L
        assertTrue(provider.search(request) is StockSearchResult.Success)
        assertEquals(1, fakeClient.capturedRequests.size)

        // Expired after 10-minute TTL
        nowMs += OpenverseSearchCache.DEFAULT_METADATA_TTL_MS + 1_000L
        assertTrue(provider.search(request) is StockSearchResult.Success)
        assertEquals(2, fakeClient.capturedRequests.size)
    }

    @Test
    fun `license parser distinguishes CC PD NC ND and unspecified licenses and blocks ND or unspecified workspace embedding`() = runTest {
        val cc0 = OpenverseCompliancePolicy.resolveLicenseInfo("cc0", "1.0", null)
        assertTrue(cc0.licenseName.startsWith("CC0"))
        assertTrue(cc0.allowsCommercialUse)
        assertTrue(cc0.allowsOfflinePosterWorkspaceUse)
        assertEquals("https://creativecommons.org/publicdomain/zero/1.0/", cc0.licenseUrl)

        val pdm = OpenverseCompliancePolicy.resolveLicenseInfo("pdm", "1.0", null)
        assertTrue(pdm.licenseName.startsWith("Public Domain Mark"))
        assertTrue(pdm.allowsCommercialUse)
        assertTrue(pdm.allowsOfflinePosterWorkspaceUse)

        val byNc = OpenverseCompliancePolicy.resolveLicenseInfo("by-nc", "4.0", null)
        assertEquals("CC BY-NC 4.0", byNc.licenseName)
        assertFalse(byNc.allowsCommercialUse)
        assertTrue(byNc.allowsOfflinePosterWorkspaceUse)

        val byNd = OpenverseCompliancePolicy.resolveLicenseInfo("by-nd", "4.0", null)
        assertEquals("CC BY-ND 4.0", byNd.licenseName)
        assertFalse(byNd.allowsOfflinePosterWorkspaceUse)

        val byNcNd = OpenverseCompliancePolicy.resolveLicenseInfo("by-nc-nd", "4.0", null)
        assertEquals("CC BY-NC-ND 4.0", byNcNd.licenseName)
        assertFalse(byNcNd.allowsCommercialUse)
        assertFalse(byNcNd.allowsOfflinePosterWorkspaceUse)

        val missing = OpenverseCompliancePolicy.resolveLicenseInfo(null, null, null)
        assertEquals(OpenverseCompliancePolicy.UNSPECIFIED_LICENSE_LABEL, missing.licenseName)
        assertFalse(missing.allowsCommercialUse)
        assertFalse(missing.allowsOfflinePosterWorkspaceUse)
        assertNull(missing.licenseUrl)

        val fakeClient = FakeStockHttpClient {
            StockHttpResult.Success(
                StockHttpResponse(
                    200,
                    """
                    {
                      "result_count": 3,
                      "page_count": 1,
                      "results": [
                        {
                          "id": "nd-work",
                          "url": "https://cdn.example.org/nd.jpg",
                          "thumbnail": "https://cdn.example.org/nd-thumb.jpg",
                          "foreign_landing_url": "https://openverse.org/image/nd-work",
                          "license": "by-nd",
                          "license_version": "4.0"
                        },
                        {
                          "id": "unknown-work",
                          "url": "https://cdn.example.org/unknown.jpg",
                          "thumbnail": "https://cdn.example.org/unknown-thumb.jpg",
                          "foreign_landing_url": "https://openverse.org/image/unknown-work"
                        },
                        {
                          "id": "by-work",
                          "url": "https://cdn.example.org/by.jpg",
                          "thumbnail": "https://cdn.example.org/by-thumb.jpg",
                          "foreign_landing_url": "https://openverse.org/image/by-work",
                          "creator": "",
                          "license": "by",
                          "license_version": "4.0"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            )
        }
        val provider = OpenverseProvider(anonymousConfigProvider(), fakeClient)
        val search = provider.search(StockImageSearchRequest(query = "cross")) as StockSearchResult.Success
        assertEquals(3, search.page.items.size)

        val ndItem = search.page.items[0]
        val unknownItem = search.page.items[1]
        val byNoCreatorItem = search.page.items[2]

        // No fabricated creator when missing
        assertNull(byNoCreatorItem.attribution.photographerName)
        assertEquals("Image (CC BY 4.0) via Openverse", byNoCreatorItem.attribution.requiredCreditText)

        // ND & Unspecified rejected for workspace download preparation
        assertTrue(provider.prepareDownload(StockImageDownloadRequest(ndItem)) is StockDownloadPreparationResult.ComplianceRejected)
        assertTrue(provider.prepareDownload(StockImageDownloadRequest(unknownItem)) is StockDownloadPreparationResult.ComplianceRejected)
        assertTrue(provider.prepareDownload(StockImageDownloadRequest(byNoCreatorItem)) is StockDownloadPreparationResult.Ready)

        // Export meaningful-composition check enforces non-blank verse, visible credit, and derivative-friendly license
        val draft = PosterDraft(verseText = "The Lord is my shepherd.", reference = "Psalm 23:1")
        val state = PosterEditorState(
            stockBackground = StockPosterBackgroundMetadata(
                stableId = "openverse:nd-work",
                provider = StockImageProvider.OPENVERSE,
                providerImageId = "nd-work",
                title = null,
                previewUrl = "https://cdn.example.org/nd-thumb.jpg",
                regularUrl = "https://cdn.example.org/nd.jpg",
                downloadUrl = "https://cdn.example.org/nd.jpg",
                sourcePageUrl = "https://openverse.org/image/nd-work",
                widthPx = 1000,
                heightPx = 1000,
                photographerName = null,
                photographerProfileUrl = null,
                attributionText = "Image (CC BY-ND 4.0) via Openverse",
                licenseName = "CC BY-ND 4.0",
                licenseUrl = "https://creativecommons.org/licenses/by-nd/4.0/",
                downloadTrackingEndpoint = null,
                requiresDownloadTracking = false,
                requiresVisibleExportCredit = true,
                showCreditOnPoster = true
            )
        )
        assertTrue(OpenverseCompliancePolicy.validateMeaningfulComposition(draft, state).isFailure)

        val unspecifiedState = state.copy(
            stockBackground = state.stockBackground!!.copy(
                licenseName = OpenverseCompliancePolicy.UNSPECIFIED_LICENSE_LABEL,
                licenseUrl = null
            )
        )
        assertTrue(OpenverseCompliancePolicy.validateMeaningfulComposition(draft, unspecifiedState).isFailure)
    }

    @Test
    fun `filters mature insecure and private URLs handles orientation and perPage limit and honors rate limits`() = runTest {
        val mixedJson = """
            {
              "result_count": 4,
              "page_count": 1,
              "results": [
                {
                  "id": "mature-1",
                  "url": "https://cdn.example.org/m.jpg",
                  "mature": true,
                  "license": "by"
                },
                {
                  "id": "ssrf-1",
                  "url": "https://192.168.1.50/private.jpg",
                  "thumbnail": "http://insecure.example.org/thumb.jpg",
                  "license": "by"
                },
                {
                  "id": "bad-dim",
                  "url": "https://cdn.example.org/bad.jpg",
                  "width": 0,
                  "height": 500,
                  "license": "by"
                },
                {
                  "id": "ok-omitted-dim",
                  "url": "https://cdn.example.org/good.jpg",
                  "license": "cc0",
                  "license_version": "1.0"
                }
              ]
            }
        """.trimIndent()

        val client = FakeStockHttpClient {
            StockHttpResult.Success(StockHttpResponse(200, mixedJson))
        }
        val provider = OpenverseProvider(anonymousConfigProvider(), client)

        // Over anonymous 20-item page_size cap -> ValidationError with zero HTTP calls
        val overCap = provider.search(StockImageSearchRequest(query = "light", perPage = 21))
        assertTrue(overCap is StockSearchResult.ValidationError)
        assertTrue(client.capturedRequests.isEmpty())

        // Landscape orientation maps to aspect_ratio=wide, omitted dims degrade safely
        val search = provider.search(
            StockImageSearchRequest(
                query = "mountain",
                page = 1,
                perPage = 10,
                orientation = StockImageOrientation.LANDSCAPE,
                safeSearchOnly = true
            )
        ) as StockSearchResult.Success
        assertEquals("wide", client.capturedRequests.single().queryParameters["aspect_ratio"])
        assertEquals(1, search.page.items.size)
        val item = search.page.items.single()
        assertEquals("ok-omitted-dim", item.providerImageId)
        assertEquals(1200, item.widthPx)
        assertEquals(800, item.heightPx)

        // 429 rate limit transitions provider status cleanly
        var nowSec = 10_000L
        val rateClient = FakeStockHttpClient {
            StockHttpResult.Failure(StockHttpError.RateLimited(retryAfterSeconds = 90L, safeMessage = "Too many requests"))
        }
        val rateProvider = OpenverseProvider(
            configProvider = anonymousConfigProvider(),
            httpClient = rateClient,
            clockEpochSeconds = { nowSec }
        )
        val rateRes = rateProvider.search(StockImageSearchRequest(query = "cross"))
        assertTrue(rateRes is StockSearchResult.RateLimited)
        assertEquals(90L, (rateRes as StockSearchResult.RateLimited).retryAfterSeconds)
        assertTrue(rateProvider.getStatus() is StockProviderStatus.RateLimited)
        nowSec += 95L
        assertEquals(StockProviderStatus.Available, rateProvider.getStatus())
    }

    @Test
    fun `proxy mode malformed json timeout and empty responses behave cleanly`() = runTest {
        val proxyClient = FakeStockHttpClient {
            StockHttpResult.Success(StockHttpResponse(200, """{"result_count":0,"page_count":0,"results":[]}"""))
        }
        val proxyProvider = OpenverseProvider(proxyConfigProvider("secret-proxy-token-99"), proxyClient)
        val emptyRes = proxyProvider.search(StockImageSearchRequest(query = "stained glass"))
        assertTrue(emptyRes is StockSearchResult.Success)
        assertTrue((emptyRes as StockSearchResult.Success).page.items.isEmpty())
        val req = proxyClient.capturedRequests.single()
        assertEquals("https://proxy.example.org/openverse/images/", req.url)
        assertEquals("Bearer secret-proxy-token-99", req.headers["Authorization"])
        assertFalse(req.toString().contains("secret-proxy-token-99"))

        // Malformed JSON -> NetworkError
        val malformed = OpenverseProvider(
            anonymousConfigProvider(),
            FakeStockHttpClient { StockHttpResult.Success(StockHttpResponse(200, """{"result_count":1}""")) }
        ).search(StockImageSearchRequest(query = "light"))
        assertTrue(malformed is StockSearchResult.NetworkError)

        // Timeout -> NetworkError
        val timeout = OpenverseProvider(
            anonymousConfigProvider(),
            FakeStockHttpClient { StockHttpResult.Failure(StockHttpError.Timeout("Timed out")) }
        ).search(StockImageSearchRequest(query = "light"))
        assertTrue(timeout is StockSearchResult.NetworkError)
    }
}
