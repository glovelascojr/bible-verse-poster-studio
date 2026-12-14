package com.catholicstudio.bibleverseposter.data.remote.stock.providers

import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash.UnsplashResponseParser
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.unsplash.UnsplashSearchCache
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.domain.stock.UnsplashCompliancePolicy
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.jvm.Volatile

/**
 * Unsplash API adapter backed by https://unsplash.com/documentation.
 *
 * Compliance & security design:
 * - Supports secure [StockProviderAuthMode.BackendProxy] for production builds and
 *   [StockProviderAuthMode.UserProvidedDevKey] (`Authorization: Client-ID <key>`) strictly for
 *   local development/testing (Unsplash Demo tier is capped at 50 requests/hour).
 * - Sends `Accept-Version: v1` on API requests.
 * - Preserves `links.download_location` strictly separate from `urls.*` hotlink asset URLs.
 * - Triggers download tracking ONLY when [trackDownloadIfRequired] is explicitly invoked on an
 *   explicit user selection/download action, deduplicating repeated calls from recomposition.
 * - Never downloads, caches, or persists Unsplash image bytes to disk; uses ephemeral in-memory
 *   search metadata deduplication only.
 */
class UnsplashProvider(
    private val configProvider: StockProviderConfigProvider,
    private val httpClient: StockHttpClient,
    override val compliancePolicy: StockProviderCompliancePolicy = UnsplashCompliancePolicy,
    private val searchCache: UnsplashSearchCache = UnsplashSearchCache(),
    private val searchEndpointUrl: String = OFFICIAL_SEARCH_ENDPOINT_URL,
    private val utmSource: String = UnsplashResponseParser.DEFAULT_UTM_SOURCE,
    private val trackingDedupTtlMs: Long = DEFAULT_TRACKING_DEDUP_TTL_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : StockBackgroundProvider {

    override val provider: StockImageProvider = StockImageProvider.UNSPLASH

    @Volatile
    private var rateLimitRemaining: Long? = null

    @Volatile
    private var rateLimitResetAtEpochSec: Long? = null

    private val trackingMutex = Mutex()
    private val recentTrackedAtMs = object : LinkedHashMap<String, Long>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Long>?): Boolean {
            return size > MAX_TRACKING_DEDUP_ENTRIES
        }
    }

    override suspend fun getStatus(): StockProviderStatus {
        val config = configProvider.getConfig(provider)
        return resolveStatus(config)
    }

    override suspend fun search(request: StockImageSearchRequest): StockSearchResult {
        if (!request.hasValidQuery()) {
            return StockSearchResult.ValidationError(
                provider = provider,
                reason = "Search query must not be blank."
            )
        }
        if (request.perPage < MIN_UNSPLASH_PER_PAGE || request.perPage > compliancePolicy.maxAllowedPerPage) {
            return StockSearchResult.ValidationError(
                provider = provider,
                reason = "Unsplash API perPage must be between $MIN_UNSPLASH_PER_PAGE and ${compliancePolicy.maxAllowedPerPage}."
            )
        }

        val config = configProvider.getConfig(provider)
        when (val status = resolveStatus(config)) {
            is StockProviderStatus.Disabled ->
                return StockSearchResult.Disabled(provider, status.reason)
            is StockProviderStatus.NotConfigured ->
                return StockSearchResult.NotConfigured(provider, status.reason)
            is StockProviderStatus.RateLimited ->
                return StockSearchResult.RateLimited(provider, status.retryAfterSeconds, status.reason)
            is StockProviderStatus.Unavailable ->
                return StockSearchResult.NetworkError(provider, null, status.reason)
            StockProviderStatus.Available -> Unit
        }

        searchCache.getIfFresh(request)?.let { cachedPage ->
            return StockSearchResult.Success(provider = provider, page = cachedPage)
        }

        val httpRequest = buildSearchHttpRequest(config, request)
            ?: return StockSearchResult.NotConfigured(
                provider = provider,
                reason = "Unsplash API configuration is missing or invalid."
            )

        return when (val httpResult = httpClient.execute(httpRequest)) {
            is StockHttpResult.Success -> {
                updateRateLimitSnapshot(httpResult.response.headers)
                val parsed = if (NormalizedStockProxyResponseParser.isNormalizedPayload(httpResult.response.body)) {
                    NormalizedStockProxyResponseParser.parseSearchPage(
                        jsonBody = httpResult.response.body,
                        expectedProvider = provider,
                        request = request,
                        utmSource = utmSource
                    )
                } else {
                    UnsplashResponseParser.parseSearchPage(
                        jsonBody = httpResult.response.body,
                        request = request,
                        utmSource = utmSource
                    )
                }
                parsed.fold(
                    onSuccess = { page ->
                        searchCache.put(request, page)
                        StockSearchResult.Success(provider = provider, page = page)
                    },
                    onFailure = {
                        StockSearchResult.NetworkError(
                            provider = provider,
                            httpStatusCode = httpResult.response.statusCode,
                            safeMessage = "Received invalid JSON data from Unsplash."
                        )
                    }
                )
            }
            is StockHttpResult.Failure -> mapSearchHttpFailure(httpResult.error)
        }
    }

    override suspend fun prepareDownload(
        request: StockImageDownloadRequest
    ): StockDownloadPreparationResult {
        if (request.image.provider != provider) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = "Image belongs to ${request.image.provider.displayName}, not Unsplash."
            )
        }

        val complianceCheck = compliancePolicy.validateCompliance(request.image)
        if (complianceCheck.isFailure) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = complianceCheck.exceptionOrNull()?.message
                    ?: "Image failed Unsplash compliance checks."
            )
        }

        return when (val status = getStatus()) {
            is StockProviderStatus.Disabled ->
                StockDownloadPreparationResult.Disabled(provider, status.reason)
            is StockProviderStatus.NotConfigured ->
                StockDownloadPreparationResult.NotConfigured(provider, status.reason)
            is StockProviderStatus.RateLimited ->
                StockDownloadPreparationResult.Disabled(provider, status.reason)
            is StockProviderStatus.Unavailable ->
                StockDownloadPreparationResult.Disabled(provider, status.reason)
            StockProviderStatus.Available -> {
                val url = request.resolvedDownloadUrl
                val trackingEndpoint = request.downloadTrackingEndpoint
                val assetUrls = setOfNotNull(
                    request.image.previewUrl,
                    request.image.regularUrl,
                    request.image.downloadUrl
                )
                if (url == null || !StockUrlValidator.isAllowedHost(url, compliancePolicy.allowedHostSuffixes)) {
                    StockDownloadPreparationResult.ComplianceRejected(
                        provider = provider,
                        reason = "Missing or non-Unsplash HTTPS image URL."
                    )
                } else if (trackingEndpoint == null || trackingEndpoint in assetUrls ||
                    !StockUrlValidator.isAllowedHost(trackingEndpoint, compliancePolicy.allowedHostSuffixes)
                ) {
                    StockDownloadPreparationResult.ComplianceRejected(
                        provider = provider,
                        reason = "Unsplash requires a separate HTTPS download_location tracking endpoint."
                    )
                } else {
                    StockDownloadPreparationResult.Ready(
                        provider = provider,
                        downloadUrl = url,
                        targetMaxEdgePx = request.targetMaxEdgePx,
                        requiresDownloadTracking = true,
                        downloadTrackingEndpoint = trackingEndpoint,
                        attributionText = compliancePolicy.formatAttribution(request.image.attribution)
                    )
                }
            }
        }
    }

    /**
     * Triggers Unsplash's required download tracking endpoint (`links.download_location`) ONLY when
     * the user confirms inserting/using a photo as a poster background. Deduplicates repeated
     * invocations caused by Compose recomposition or accidental double-taps, and never caches failed
     * tracking attempts so failed insertions can be retried safely.
     */
    override suspend fun trackDownloadIfRequired(
        image: StockImage,
        qualifyingActionId: String?
    ): StockDownloadTrackingResult {
        if (image.provider != provider) {
            return StockDownloadTrackingResult.ValidationError(
                provider = provider,
                reason = "Image belongs to ${image.provider.displayName}, not Unsplash."
            )
        }

        val complianceCheck = compliancePolicy.validateCompliance(image)
        if (complianceCheck.isFailure) {
            return StockDownloadTrackingResult.ValidationError(
                provider = provider,
                reason = complianceCheck.exceptionOrNull()?.message
                    ?: "Unsplash image lacks valid download_location tracking metadata."
            )
        }

        val trackingEndpoint = StockUrlValidator.sanitizeHttpsUrlOrNull(image.downloadTrackingToken)
            ?: return StockDownloadTrackingResult.ValidationError(
                provider = provider,
                reason = "Missing valid HTTPS download_location tracking URL."
            )

        val config = configProvider.getConfig(provider)
        when (val status = resolveStatus(config)) {
            is StockProviderStatus.Disabled ->
                return StockDownloadTrackingResult.Disabled(provider, status.reason)
            is StockProviderStatus.NotConfigured ->
                return StockDownloadTrackingResult.NotConfigured(provider, status.reason)
            is StockProviderStatus.RateLimited ->
                return StockDownloadTrackingResult.Failed(provider, 429, status.reason)
            is StockProviderStatus.Unavailable ->
                return StockDownloadTrackingResult.Failed(provider, null, status.reason)
            StockProviderStatus.Available -> Unit
        }

        val actionSuffix = qualifyingActionId?.trim()?.takeIf { it.isNotEmpty() }
            ?.let { "|action:$it" }
            .orEmpty()
        val dedupKey = "${image.stableId}|$trackingEndpoint$actionSuffix"
        return trackingMutex.withLock {
            val nowMs = clockMs()
            val lastTracked = recentTrackedAtMs[dedupKey]
            if (lastTracked != null && (nowMs - lastTracked) in 0L until trackingDedupTtlMs) {
                return@withLock StockDownloadTrackingResult.Tracked(
                    provider = provider,
                    imageId = image.providerImageId
                )
            }

            val trackingRequest = buildDownloadTrackingHttpRequest(config, image, trackingEndpoint)
                ?: return@withLock StockDownloadTrackingResult.NotConfigured(
                    provider = provider,
                    reason = "Unsplash API configuration is missing or invalid."
                )

            when (val httpResult = httpClient.execute(trackingRequest)) {
                is StockHttpResult.Success -> {
                    updateRateLimitSnapshot(httpResult.response.headers)
                    recentTrackedAtMs[dedupKey] = clockMs()
                    StockDownloadTrackingResult.Tracked(
                        provider = provider,
                        imageId = image.providerImageId
                    )
                }
                is StockHttpResult.Failure -> mapTrackingHttpFailure(httpResult.error)
            }
        }
    }

    private fun resolveStatus(config: StockProviderRuntimeConfig): StockProviderStatus {
        return when {
            !config.enabled && !config.isConfigured() ->
                StockProviderStatus.NotConfigured(
                    config.disabledReason ?: "Unsplash integration is not configured."
                )
            !config.enabled ->
                StockProviderStatus.Disabled(
                    config.disabledReason ?: "Unsplash provider is currently disabled."
                )
            !config.isConfigured() ->
                StockProviderStatus.NotConfigured("Unsplash API configuration is missing.")
            else -> {
                val remaining = rateLimitRemaining
                val resetAt = rateLimitResetAtEpochSec
                val nowEpoch = clockMs() / 1000L
                if (remaining != null && remaining <= 0L && resetAt != null && resetAt > nowEpoch) {
                    StockProviderStatus.RateLimited(
                        retryAfterSeconds = (resetAt - nowEpoch).coerceAtLeast(1L),
                        reason = "Unsplash API rate limit reached. Please retry after reset."
                    )
                } else {
                    StockProviderStatus.Available
                }
            }
        }
    }

    private fun buildSearchHttpRequest(
        config: StockProviderRuntimeConfig,
        request: StockImageSearchRequest
    ): StockHttpRequest? {
        val params = linkedMapOf(
            "query" to request.normalizedQuery,
            "page" to request.page.toString(),
            "per_page" to request.perPage.toString(),
            "content_filter" to if (request.safeSearchOnly) CONTENT_FILTER_HIGH else CONTENT_FILTER_LOW
        )
        mapOrientation(request.orientation)?.let { orientationParam ->
            params["orientation"] = orientationParam
        }

        return when (val authMode = config.authMode) {
            StockProviderAuthMode.Unconfigured,
            StockProviderAuthMode.PublicAnonymous -> null
            is StockProviderAuthMode.BackendProxy -> {
                val proxyBase = StockUrlValidator.sanitizeHttpsUrlOrNull(authMode.proxyBaseUrl)
                    ?: return null
                val isUnifiedWorkerEndpoint = proxyBase.endsWith("/stock/search")
                val endpoint = if (isUnifiedWorkerEndpoint ||
                    proxyBase.endsWith("/search/photos") ||
                    proxyBase.endsWith("/search")
                ) {
                    proxyBase
                } else {
                    "${proxyBase.trimEnd('/')}/search/photos"
                }
                val proxyParams = if (isUnifiedWorkerEndpoint) {
                    linkedMapOf("provider" to provider.id).apply {
                        putAll(params)
                    }
                } else {
                    params
                }
                val headers = buildMap {
                    put("Accept-Version", API_VERSION_V1)
                    authMode.clientToken?.takeIf { !it.isBlank }?.useSecret { token ->
                        put("Authorization", "Bearer $token")
                    }
                }
                StockHttpRequest(
                    url = endpoint,
                    method = StockHttpMethod.GET,
                    headers = headers,
                    queryParameters = proxyParams
                )
            }
            is StockProviderAuthMode.UserProvidedDevKey -> {
                if (authMode.apiKey.isBlank) return null
                if (!StockUrlValidator.isValidHttpsUrl(searchEndpointUrl)) return null
                // Official Unsplash API authentication: Authorization: Client-ID <ACCESS_KEY>
                val headers = buildMap {
                    put("Accept-Version", API_VERSION_V1)
                    authMode.apiKey.useSecret { key ->
                        put("Authorization", "Client-ID $key")
                    }
                }
                StockHttpRequest(
                    url = searchEndpointUrl,
                    method = StockHttpMethod.GET,
                    headers = headers,
                    queryParameters = params
                )
            }
        }
    }

    private fun buildDownloadTrackingHttpRequest(
        config: StockProviderRuntimeConfig,
        image: StockImage,
        trackingEndpoint: String
    ): StockHttpRequest? {
        return when (val authMode = config.authMode) {
            StockProviderAuthMode.Unconfigured,
            StockProviderAuthMode.PublicAnonymous -> null
            is StockProviderAuthMode.BackendProxy -> {
                // Production apps route download_location tracking through the Cloudflare Worker
                // proxy so the server attaches Unsplash's confidential Client-ID access key.
                val proxyBase = StockUrlValidator.sanitizeHttpsUrlOrNull(authMode.proxyBaseUrl)
                    ?: return null
                val trackingUrl = when {
                    proxyBase.endsWith("/stock/unsplash/track-download") -> proxyBase
                    proxyBase.endsWith("/stock/search") ->
                        "${proxyBase.removeSuffix("/stock/search")}/stock/unsplash/track-download"
                    else -> {
                        val proxyRoot = proxyBase
                            .removeSuffix("/search/photos")
                            .removeSuffix("/search")
                            .trimEnd('/')
                        "$proxyRoot/track-download"
                    }
                }
                val headers = buildMap {
                    put("Accept-Version", API_VERSION_V1)
                    authMode.clientToken?.takeIf { !it.isBlank }?.useSecret { token ->
                        put("Authorization", "Bearer $token")
                    }
                }
                StockHttpRequest(
                    url = trackingUrl,
                    method = StockHttpMethod.GET,
                    headers = headers,
                    queryParameters = linkedMapOf(
                        "download_location" to trackingEndpoint,
                        "photo_id" to image.providerImageId
                    )
                )
            }
            is StockProviderAuthMode.UserProvidedDevKey -> {
                if (authMode.apiKey.isBlank) return null
                val headers = buildMap {
                    put("Accept-Version", API_VERSION_V1)
                    authMode.apiKey.useSecret { key ->
                        put("Authorization", "Client-ID $key")
                    }
                }
                // Preserve exact download_location URL and its query parameters (e.g. ixid)
                StockHttpRequest(
                    url = trackingEndpoint,
                    method = StockHttpMethod.GET,
                    headers = headers,
                    queryParameters = emptyMap()
                )
            }
        }
    }

    private fun mapOrientation(orientation: StockImageOrientation): String? = when (orientation) {
        StockImageOrientation.ANY -> null
        StockImageOrientation.PORTRAIT -> "portrait"
        StockImageOrientation.LANDSCAPE -> "landscape"
        StockImageOrientation.SQUARE -> "squarish"
    }

    private fun updateRateLimitSnapshot(headers: Map<String, String>) {
        val remaining = headers.entries
            .firstOrNull { it.key.equals("X-Ratelimit-Remaining", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()
        val resetEpoch = headers.entries
            .firstOrNull { it.key.equals("X-Ratelimit-Reset", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()

        if (remaining != null) {
            rateLimitRemaining = remaining
        }
        if (resetEpoch != null) {
            rateLimitResetAtEpochSec = resetEpoch
        }
    }

    private fun mapSearchHttpFailure(error: StockHttpError): StockSearchResult {
        return when (error) {
            is StockHttpError.InvalidRequest ->
                StockSearchResult.ValidationError(provider, error.safeMessage)
            is StockHttpError.Unauthorized ->
                StockSearchResult.NotConfigured(
                    provider = provider,
                    reason = "Unsplash authorization failed (HTTP ${error.statusCode}). Check API configuration."
                )
            is StockHttpError.RateLimited -> {
                error.retryAfterSeconds?.let { retry ->
                    rateLimitRemaining = 0L
                    rateLimitResetAtEpochSec = (clockMs() / 1000L) + retry
                }
                StockSearchResult.RateLimited(
                    provider = provider,
                    retryAfterSeconds = error.retryAfterSeconds,
                    reason = "Unsplash API rate limit reached. Please wait before searching again."
                )
            }
            is StockHttpError.ClientError ->
                StockSearchResult.ValidationError(provider, error.safeMessage)
            is StockHttpError.NotFound ->
                StockSearchResult.NetworkError(provider, 404, error.safeMessage)
            is StockHttpError.ServerError ->
                StockSearchResult.NetworkError(provider, error.statusCode, error.safeMessage)
            is StockHttpError.Timeout ->
                StockSearchResult.NetworkError(provider, null, error.safeMessage)
            is StockHttpError.Cancelled ->
                StockSearchResult.NetworkError(provider, null, error.safeMessage, isCancelled = true)
            is StockHttpError.PayloadTooLarge ->
                StockSearchResult.NetworkError(provider, null, error.safeMessage)
            is StockHttpError.NetworkFailure ->
                StockSearchResult.NetworkError(provider, null, error.safeMessage)
        }
    }

    private fun mapTrackingHttpFailure(error: StockHttpError): StockDownloadTrackingResult {
        return when (error) {
            is StockHttpError.InvalidRequest ->
                StockDownloadTrackingResult.ValidationError(provider, error.safeMessage)
            is StockHttpError.Unauthorized ->
                StockDownloadTrackingResult.NotConfigured(
                    provider = provider,
                    reason = "Unsplash authorization failed during download tracking (HTTP ${error.statusCode})."
                )
            is StockHttpError.RateLimited -> {
                error.retryAfterSeconds?.let { retry ->
                    rateLimitRemaining = 0L
                    rateLimitResetAtEpochSec = (clockMs() / 1000L) + retry
                }
                StockDownloadTrackingResult.Failed(
                    provider = provider,
                    httpStatusCode = 429,
                    safeMessage = "Unsplash download tracking rate limit reached."
                )
            }
            is StockHttpError.ClientError ->
                StockDownloadTrackingResult.Failed(provider, error.statusCode, error.safeMessage)
            is StockHttpError.NotFound ->
                StockDownloadTrackingResult.Failed(provider, 404, error.safeMessage)
            is StockHttpError.ServerError ->
                StockDownloadTrackingResult.Failed(provider, error.statusCode, error.safeMessage)
            is StockHttpError.Timeout,
            is StockHttpError.Cancelled,
            is StockHttpError.PayloadTooLarge,
            is StockHttpError.NetworkFailure ->
                StockDownloadTrackingResult.Failed(provider, null, error.safeMessage)
        }
    }

    companion object {
        const val OFFICIAL_SEARCH_ENDPOINT_URL = "https://api.unsplash.com/search/photos"
        const val API_VERSION_V1 = "v1"
        const val MIN_UNSPLASH_PER_PAGE = 1
        const val CONTENT_FILTER_HIGH = "high"
        const val CONTENT_FILTER_LOW = "low"
        const val DEFAULT_TRACKING_DEDUP_TTL_MS = 15L * 60L * 1000L
        const val MAX_TRACKING_DEDUP_ENTRIES = 64
    }
}
