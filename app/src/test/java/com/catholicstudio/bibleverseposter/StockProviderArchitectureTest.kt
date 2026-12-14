package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.config.InMemoryStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.OpenverseProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.PixabayProvider
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.UnsplashProvider
import com.catholicstudio.bibleverseposter.domain.model.StockDownloadVariant
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageAttribution
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StockProviderArchitectureTest {

    private class RecordingNoOpHttpClient : StockHttpClient {
        var executedCount = 0
        override val config = StockNetworkConfig()

        override suspend fun execute(request: StockHttpRequest): StockHttpResult {
            executedCount++
            return StockHttpResult.Failure(
                StockHttpError.InvalidRequest("No live requests expected in Phase 6A")
            )
        }
    }

    @Test
    fun `provider identification and registry map all three providers cleanly`() {
        assertEquals(
            listOf(StockImageProvider.PIXABAY, StockImageProvider.UNSPLASH, StockImageProvider.OPENVERSE),
            StockImageProvider.entries
        )
        assertEquals(StockImageProvider.PIXABAY, StockImageProvider.fromId("pixabay"))
        assertEquals(StockImageProvider.OPENVERSE, StockImageProvider.fromId(" OPENVERSE "))
        assertEquals(StockImageProvider.UNSPLASH, StockImageProvider.fromId("Unsplash"))
        assertNull(StockImageProvider.fromId("pexels"))
        assertNull(StockImageProvider.fromId("unknown"))

        val configProvider = DefaultDisabledStockProviderConfigProvider()
        val httpClient = RecordingNoOpHttpClient()
        val registry = StockBackgroundProviderRegistry(
            listOf(
                PixabayProvider(configProvider, httpClient),
                OpenverseProvider(configProvider, httpClient),
                UnsplashProvider(configProvider, httpClient)
            )
        )

        assertEquals(3, registry.allProviders().size)
        assertEquals("Pixabay", registry.getProvider(StockImageProvider.PIXABAY).displayName)
        assertEquals("Openverse", registry.getProvider(StockImageProvider.OPENVERSE).displayName)
        assertEquals("Unsplash", registry.getProvider(StockImageProvider.UNSPLASH).displayName)
    }

    @Test
    fun `unconfigured and disabled providers return deterministic non-ready states without network calls`() = runTest {
        val httpClient = RecordingNoOpHttpClient()
        val configProvider = InMemoryStockProviderConfigProvider()
        val pixabay = PixabayProvider(configProvider, httpClient)
        val openverse = OpenverseProvider(configProvider, httpClient)
        val unsplash = UnsplashProvider(configProvider, httpClient)

        // Default unconfigured -> NotConfigured
        assertTrue(pixabay.getStatus() is StockProviderStatus.NotConfigured)
        assertTrue(openverse.getStatus() is StockProviderStatus.NotConfigured)
        assertTrue(unsplash.getStatus() is StockProviderStatus.NotConfigured)

        val request = StockImageSearchRequest(query = "morning light")
        assertTrue(pixabay.search(request) is StockSearchResult.NotConfigured)
        assertTrue(openverse.search(request) is StockSearchResult.NotConfigured)
        assertTrue(unsplash.search(request) is StockSearchResult.NotConfigured)

        // Explicit blank dev key -> NotConfigured
        configProvider.setConfig(
            StockProviderRuntimeConfig(
                provider = StockImageProvider.PIXABAY,
                enabled = true,
                authMode = StockProviderAuthMode.UserProvidedDevKey(RedactedCredential.fromRaw("   "))
            )
        )
        assertTrue(pixabay.getStatus() is StockProviderStatus.NotConfigured)

        // Configured via PublicAnonymous or proxy but disabled -> Disabled
        configProvider.setConfig(
            StockProviderRuntimeConfig(
                provider = StockImageProvider.OPENVERSE,
                enabled = false,
                authMode = StockProviderAuthMode.PublicAnonymous,
                disabledReason = "Disabled by user settings"
            )
        )
        val openverseStatus = openverse.getStatus()
        assertTrue(openverseStatus is StockProviderStatus.Disabled)
        assertEquals("Disabled by user settings", (openverseStatus as StockProviderStatus.Disabled).reason)
        assertTrue(openverse.search(request) is StockSearchResult.Disabled)

        assertEquals(0, httpClient.executedCount)
    }

    @Test
    fun `credentials and tokens are redacted in toString and url sanitization`() {
        val secretKey = "super-secret-dev-key-987654"
        val cred = RedactedCredential.fromRaw(secretKey)
        assertFalse(cred.toString().contains(secretKey))
        assertEquals(RedactedCredential.REDACTED_MARKER, cred.toString())

        val devAuth = StockProviderAuthMode.UserProvidedDevKey(cred)
        assertFalse(devAuth.toString().contains(secretKey))

        val proxyAuth = StockProviderAuthMode.BackendProxy(
            proxyBaseUrl = "https://proxy.example.org/stock?token=abc123secret",
            clientToken = RedactedCredential.fromRaw("proxy-bearer-secret")
        )
        assertFalse(proxyAuth.toString().contains("abc123secret"))
        assertFalse(proxyAuth.toString().contains("proxy-bearer-secret"))

        val redactedUrl = StockUrlValidator.redactSensitiveUrl(
            "https://pixabay.com/api/?key=my_private_key&q=cross&per_page=20"
        )
        assertFalse(redactedUrl.contains("my_private_key"))
        assertTrue(redactedUrl.contains("key=[REDACTED]"))
        assertTrue(redactedUrl.contains("q=cross"))

        cred.clear()
        assertTrue(cred.isBlank)
    }

    @Test
    fun `invalid, insecure, or local network urls are rejected across validator and domain models`() {
        assertFalse(StockUrlValidator.isValidHttpsUrl("http://cdn.openverse.org/photo.jpg"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("file:///sdcard/photo.jpg"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("javascript:alert(1)"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("https://localhost/api"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("https://127.0.0.1/api"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("https://169.254.169.254/latest/meta-data"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("https://192.168.1.10/photo.jpg"))
        assertFalse(StockUrlValidator.isValidHttpsUrl("https://user:pass@images.unsplash.com/photo.jpg"))
        assertTrue(StockUrlValidator.isValidHttpsUrl("https://images.unsplash.com/photo-1234"))

        val invalidImageResult = StockImage.createValidated(
            provider = StockImageProvider.OPENVERSE,
            providerImageId = "42",
            title = "Sunrise",
            previewUrl = "http://cdn.example.org/insecure.jpg",
            regularUrl = null,
            downloadUrl = null,
            sourcePageUrl = "https://openverse.org/image/42",
            widthPx = 1080,
            heightPx = 1350,
            dominantColorHex = "#3A2B1C",
            tags = listOf("sunrise"),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.OPENVERSE,
                photographerName = "Anna",
                photographerProfileUrl = "https://commons.example.org/@anna",
                sourcePageUrl = "https://openverse.org/image/42"
            ),
            licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo("by", "4.0", null)
        )
        assertTrue(invalidImageResult.isFailure)

        val invalidDimsResult = StockImage.createValidated(
            provider = StockImageProvider.PIXABAY,
            providerImageId = "99",
            title = null,
            previewUrl = "https://cdn.pixabay.com/photo/preview.jpg",
            regularUrl = null,
            downloadUrl = null,
            sourcePageUrl = null,
            widthPx = 0,
            heightPx = 1000,
            dominantColorHex = null,
            tags = emptyList(),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.PIXABAY,
                photographerName = null,
                photographerProfileUrl = null,
                sourcePageUrl = null
            ),
            licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo()
        )
        assertTrue(invalidDimsResult.isFailure)
    }

    @Test
    fun `missing attribution metadata degrades safely with valid fallback credit`() {
        val attribution = StockImageAttribution.createSafe(
            provider = StockImageProvider.PIXABAY,
            photographerName = "   ",
            photographerProfileUrl = "http://insecure-profile.example.com",
            sourcePageUrl = "https://pixabay.com/photos/sunrise-100/"
        )

        assertNull(attribution.photographerName)
        assertFalse(attribution.hasPhotographerName)
        assertNull(attribution.photographerProfileUrl)
        assertEquals("https://pixabay.com/photos/sunrise-100/", attribution.sourcePageUrl)
        assertEquals("Photo from Pixabay", attribution.requiredCreditText)
        assertEquals("Image from Pixabay", PixabayCompliancePolicy.formatAttribution(attribution))
    }

    @Test
    fun `pagination request and response models validate page, perPage, and provider consistency`() = runTest {
        assertTrue(runCatching { StockImageSearchRequest(query = "sky", page = 0) }.isFailure)
        assertTrue(runCatching { StockImageSearchRequest(query = "sky", perPage = 0) }.isFailure)
        assertTrue(runCatching { StockImageSearchRequest(query = "sky", perPage = 51) }.isFailure)

        val openverseImage = StockImage.createValidated(
            provider = StockImageProvider.OPENVERSE,
            providerImageId = "101",
            title = "Quiet Valley",
            previewUrl = "https://cdn.example.org/photos/101/preview.jpg",
            regularUrl = "https://cdn.example.org/photos/101/regular.jpg",
            downloadUrl = "https://cdn.example.org/photos/101/original.jpg",
            sourcePageUrl = "https://openverse.org/image/101",
            widthPx = 1200,
            heightPx = 1600,
            dominantColorHex = "#455A64",
            tags = listOf("valley", "nature", "valley"),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.OPENVERSE,
                photographerName = "Marco",
                photographerProfileUrl = "https://commons.example.org/@marco",
                sourcePageUrl = "https://openverse.org/image/101"
            ),
            licenseInfo = OpenverseCompliancePolicy.resolveLicenseInfo("by", "4.0", null)
        ).getOrThrow()

        assertEquals(listOf("valley", "nature"), openverseImage.tags)

        // Mixing providers on a search page is rejected
        assertTrue(
            runCatching {
                StockImageSearchPage(
                    provider = StockImageProvider.PIXABAY,
                    query = "valley",
                    page = 1,
                    perPage = 20,
                    totalHits = 1,
                    totalPages = 1,
                    hasNextPage = false,
                    items = listOf(openverseImage)
                )
            }.isFailure
        )

        // Unsplash enforces API max perPage = 30
        val unsplash = UnsplashProvider(DefaultDisabledStockProviderConfigProvider(), RecordingNoOpHttpClient())
        val oversizedResult = unsplash.search(StockImageSearchRequest(query = "chapel", page = 1, perPage = 40))
        assertTrue(oversizedResult is StockSearchResult.ValidationError)
    }

    @Test
    fun `unsplash requires explicit download tracking endpoint separate from image URL while pixabay and openverse do not`() = runTest {
        val configProvider = InMemoryStockProviderConfigProvider().apply {
            setConfig(
                StockProviderRuntimeConfig(
                    provider = StockImageProvider.UNSPLASH,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy("https://proxy.example.org/unsplash")
                )
            )
            setConfig(
                StockProviderRuntimeConfig(
                    provider = StockImageProvider.PIXABAY,
                    enabled = true,
                    authMode = StockProviderAuthMode.BackendProxy("https://proxy.example.org/pixabay")
                )
            )
        }
        val httpClient = RecordingNoOpHttpClient()
        val unsplashProvider = UnsplashProvider(configProvider, httpClient)
        val pixabayProvider = PixabayProvider(configProvider, httpClient)

        val unsplashMissingTracking = StockImage.createValidated(
            provider = StockImageProvider.UNSPLASH,
            providerImageId = "u-1",
            title = "Cathedral Window",
            previewUrl = "https://images.unsplash.com/photo-u1?w=400",
            regularUrl = "https://images.unsplash.com/photo-u1?w=1080",
            downloadUrl = "https://images.unsplash.com/photo-u1",
            sourcePageUrl = "https://unsplash.com/photos/u-1",
            widthPx = 1080,
            heightPx = 1350,
            dominantColorHex = null,
            tags = listOf("cathedral"),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.UNSPLASH,
                photographerName = "Elena",
                photographerProfileUrl = "https://unsplash.com/@elena",
                sourcePageUrl = "https://unsplash.com/photos/u-1"
            ),
            licenseInfo = UnsplashCompliancePolicy.defaultLicenseInfo(),
            downloadTrackingToken = null
        ).getOrThrow()

        // Missing tracking token -> rejected for both download preparation & tracking
        assertTrue(
            unsplashProvider.prepareDownload(
                StockImageDownloadRequest(unsplashMissingTracking, StockDownloadVariant.POSTER_OPTIMIZED)
            ) is StockDownloadPreparationResult.ComplianceRejected
        )
        assertTrue(
            unsplashProvider.trackDownloadIfRequired(unsplashMissingTracking) is StockDownloadTrackingResult.ValidationError
        )

        // Substituting image URL as tracking endpoint -> rejected by UnsplashCompliancePolicy
        val substitutedTracking = unsplashMissingTracking.copy(
            downloadTrackingToken = "https://images.unsplash.com/photo-u1?w=1080"
        )
        assertTrue(
            unsplashProvider.trackDownloadIfRequired(substitutedTracking) is StockDownloadTrackingResult.ValidationError
        )

        // Valid Unsplash download_location tracking endpoint passes compliance checks
        val validUnsplashImage = unsplashMissingTracking.copy(
            downloadTrackingToken = "https://api.unsplash.com/photos/u-1/download?ixid=test123"
        )
        val prepResult = unsplashProvider.prepareDownload(
            StockImageDownloadRequest(validUnsplashImage, StockDownloadVariant.POSTER_OPTIMIZED)
        )
        assertTrue(prepResult is StockDownloadPreparationResult.Ready)
        val ready = prepResult as StockDownloadPreparationResult.Ready
        assertTrue(ready.requiresDownloadTracking)
        assertEquals("https://api.unsplash.com/photos/u-1/download?ixid=test123", ready.downloadTrackingEndpoint)

        // Pixabay does not require download tracking and forbids standalone redistribution
        val pixabayImage = StockImage.createValidated(
            provider = StockImageProvider.PIXABAY,
            providerImageId = "px-7",
            title = "Olive Grove",
            previewUrl = "https://cdn.pixabay.com/photo/olive-preview.jpg",
            regularUrl = "https://cdn.pixabay.com/photo/olive-1280.jpg",
            downloadUrl = null,
            sourcePageUrl = "https://pixabay.com/photos/olive-7/",
            widthPx = 1280,
            heightPx = 1920,
            dominantColorHex = "#334422",
            tags = listOf("olive"),
            attribution = StockImageAttribution.createSafe(
                provider = StockImageProvider.PIXABAY,
                photographerName = "Lukas",
                photographerProfileUrl = null,
                sourcePageUrl = "https://pixabay.com/photos/olive-7/"
            ),
            licenseInfo = PixabayCompliancePolicy.defaultLicenseInfo()
        ).getOrThrow()

        assertFalse(pixabayImage.licenseInfo.allowsStandaloneRedistribution)
        assertTrue(
            pixabayProvider.prepareDownload(
                StockImageDownloadRequest(pixabayImage, StockDownloadVariant.POSTER_OPTIMIZED)
            ) is StockDownloadPreparationResult.ComplianceRejected
        )
        assertTrue(pixabayProvider.trackDownloadIfRequired(pixabayImage) is StockDownloadTrackingResult.NotRequired)
    }
}
