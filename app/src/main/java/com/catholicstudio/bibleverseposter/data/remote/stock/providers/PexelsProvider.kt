package com.catholicstudio.bibleverseposter.data.remote.stock.providers

import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pexels.PexelsResponseParser
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pexels.PexelsSearchCache
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.PexelsCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import kotlin.jvm.Volatile

/**
 * Pexels API adapter backed by https://www.pexels.com/api/documentation/.
 * Supports secure backend proxy or development-only local key testing,
 * honors X-Ratelimit-* headers, caches metadata briefly to protect quota,
 * and enforces Pexels attribution and usage restrictions.
 */
class PexelsProvider(
    private val configProvider: StockProviderConfigProvider,
    private val httpClient: StockHttpClient,
    override val compliancePolicy: StockProviderCompliancePolicy = PexelsCompliancePolicy,
    private val searchCache: PexelsSearchCache = PexelsSearchCache(),
    private val searchEndpointUrl: String = OFFICIAL_SEARCH_ENDPOINT_URL,
    private val clockEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) : StockBackgroundProvider {

    override val provider: StockImageProvider = StockImageProvider.PEXELS

    @Volatile
    private var rateLimitResetAtEpochSec: Long? = null

    @Volatile
    private var rateLimitRemaining: Long? = null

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
        if (request.perPage < MIN_PEXELS_PER_PAGE || request.perPage > compliancePolicy.maxAllowedPerPage) {
            return StockSearchResult.ValidationError(
                provider = provider,
                reason = "Pexels perPage must be between $MIN_PEXELS_PER_PAGE and ${compliancePolicy.maxAllowedPerPage}."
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
                reason = "Pexels API configuration is missing or invalid."
            )

        return when (val httpResult = httpClient.execute(httpRequest)) {
            is StockHttpResult.Success -> {
                updateRateLimitSnapshot(httpResult.response.headers)
                val parsed = PexelsResponseParser.parseSearchPage(
                    jsonBody = httpResult.response.body,
                    request = request
                )
                parsed.fold(
                    onSuccess = { page ->
                        searchCache.put(request, page)
                        StockSearchResult.Success(provider = provider, page = page)
                    },
                    onFailure = {
                        StockSearchResult.NetworkError(
                            provider = provider,
                            httpStatusCode = httpResult.response.statusCode,
                            safeMessage = "Received invalid JSON data from Pexels."
                        )
                    }
                )
            }
            is StockHttpResult.Failure -> mapHttpFailure(httpResult.error)
        }
    }

    override suspend fun prepareDownload(
        request: StockImageDownloadRequest
    ): StockDownloadPreparationResult {
        if (request.image.provider != provider) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = "Image belongs to ${request.image.provider.displayName}, not Pexels."
            )
        }

        val complianceCheck = compliancePolicy.validateCompliance(request.image)
        if (complianceCheck.isFailure) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = complianceCheck.exceptionOrNull()?.message
                    ?: "Image failed Pexels compliance checks."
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
                if (url == null || !StockUrlValidator.isAllowedHost(url, compliancePolicy.allowedHostSuffixes)) {
                    StockDownloadPreparationResult.ComplianceRejected(
                        provider = provider,
                        reason = "Missing or non-Pexels HTTPS image URL."
                    )
                } else {
                    StockDownloadPreparationResult.Ready(
                        provider = provider,
                        downloadUrl = url,
                        targetMaxEdgePx = request.targetMaxEdgePx,
                        requiresDownloadTracking = false,
                        downloadTrackingEndpoint = null,
                        attributionText = compliancePolicy.formatAttribution(request.image.attribution)
                    )
                }
            }
        }
    }

    override suspend fun trackDownloadIfRequired(
        image: StockImage,
        qualifyingActionId: String?
    ): StockDownloadTrackingResult {
        if (image.provider != provider) {
            return StockDownloadTrackingResult.ValidationError(
                provider = provider,
                reason = "Image belongs to ${image.provider.displayName}, not Pexels."
            )
        }
        return StockDownloadTrackingResult.NotRequired(provider)
    }

    private fun resolveStatus(config: StockProviderRuntimeConfig): StockProviderStatus {
        return when {
            !config.enabled && !config.isConfigured() ->
                StockProviderStatus.NotConfigured(
                    config.disabledReason ?: "Pexels integration is not configured."
                )
            !config.enabled ->
                StockProviderStatus.Disabled(
                    config.disabledReason ?: "Pexels provider is currently disabled."
                )
            !config.isConfigured() ->
                StockProviderStatus.NotConfigured("Pexels API configuration is missing.")
            else -> {
                val remaining = rateLimitRemaining
                val resetAt = rateLimitResetAtEpochSec
                val now = clockEpochSeconds()
                if (remaining != null && remaining <= 0L && resetAt != null && resetAt > now) {
                    StockProviderStatus.RateLimited(
                        retryAfterSeconds = (resetAt - now).coerceAtLeast(1L),
                        reason = "Pexels API rate limit quota reached. Please retry after reset."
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
            "per_page" to request.perPage.toString()
        )
        mapOrientation(request.orientation)?.let { orientationParam ->
            params["orientation"] = orientationParam
        }

        return when (val authMode = config.authMode) {
            StockProviderAuthMode.Unconfigured -> null
            is StockProviderAuthMode.BackendProxy -> {
                val proxyBase = StockUrlValidator.sanitizeHttpsUrlOrNull(authMode.proxyBaseUrl)
                    ?: return null
                val endpoint = if (proxyBase.endsWith("/search") || proxyBase.endsWith("/v1/search")) {
                    proxyBase
                } else {
                    "${proxyBase.trimEnd('/')}/search"
                }
                val headers = buildMap {
                    authMode.clientToken?.takeIf { !it.isBlank }?.useSecret { token ->
                        put("Authorization", "Bearer $token")
                    }
                }
                StockHttpRequest(
                    url = endpoint,
                    method = StockHttpMethod.GET,
                    headers = headers,
                    queryParameters = params
                )
            }
            is StockProviderAuthMode.UserProvidedDevKey -> {
                if (authMode.apiKey.isBlank) return null
                if (!StockUrlValidator.isValidHttpsUrl(searchEndpointUrl)) return null
                // Official Pexels API expects the API key directly in the Authorization header
                val headers = buildMap {
                    authMode.apiKey.useSecret { key ->
                        put("Authorization", key)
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

    private fun mapOrientation(orientation: StockImageOrientation): String? = when (orientation) {
        StockImageOrientation.ANY -> null
        StockImageOrientation.PORTRAIT -> "portrait"
        StockImageOrientation.LANDSCAPE -> "landscape"
        StockImageOrientation.SQUARE -> "square"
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

    private fun mapHttpFailure(error: StockHttpError): StockSearchResult {
        return when (error) {
            is StockHttpError.InvalidRequest ->
                StockSearchResult.ValidationError(provider, error.safeMessage)
            is StockHttpError.Unauthorized ->
                StockSearchResult.NotConfigured(
                    provider = provider,
                    reason = "Pexels authorization failed (HTTP ${error.statusCode}). Check API configuration."
                )
            is StockHttpError.RateLimited -> {
                error.retryAfterSeconds?.let { retry ->
                    rateLimitRemaining = 0L
                    rateLimitResetAtEpochSec = clockEpochSeconds() + retry
                }
                StockSearchResult.RateLimited(
                    provider = provider,
                    retryAfterSeconds = error.retryAfterSeconds,
                    reason = "Pexels API rate limit reached. Please wait before searching again."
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

    companion object {
        const val OFFICIAL_SEARCH_ENDPOINT_URL = "https://api.pexels.com/v1/search"
        const val MIN_PEXELS_PER_PAGE = 1
    }
}
