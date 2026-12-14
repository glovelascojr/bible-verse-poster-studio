package com.catholicstudio.bibleverseposter.data.remote.stock.providers

import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pixabay.PixabayResponseParser
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.pixabay.PixabaySearchCache
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.PixabayCompliancePolicy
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
 * Pixabay API adapter backed by https://pixabay.com/api/docs/.
 * Supports secure backend proxy or development-only local key testing,
 * enforces 24-hour response caching, rate-limit handling, and Pixabay compliance.
 */
class PixabayProvider(
    private val configProvider: StockProviderConfigProvider,
    private val httpClient: StockHttpClient,
    override val compliancePolicy: StockProviderCompliancePolicy = PixabayCompliancePolicy,
    private val searchCache: PixabaySearchCache = PixabaySearchCache(),
    private val baseApiUrl: String = OFFICIAL_API_BASE_URL,
    private val clockEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) : StockBackgroundProvider {

    override val provider: StockImageProvider = StockImageProvider.PIXABAY

    @Volatile
    private var rateLimitRemaining: Long? = null

    @Volatile
    private var rateLimitResetAtEpochSec: Long? = null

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
        if (request.perPage < MIN_PIXABAY_PER_PAGE || request.perPage > compliancePolicy.maxAllowedPerPage) {
            return StockSearchResult.ValidationError(
                provider = provider,
                reason = "Pixabay requires perPage between $MIN_PIXABAY_PER_PAGE and ${compliancePolicy.maxAllowedPerPage}."
            )
        }

        val config = configProvider.getConfig(provider)
        when (val status = resolveStatus(config)) {
            is StockProviderStatus.Disabled -> return StockSearchResult.Disabled(provider, status.reason)
            is StockProviderStatus.NotConfigured -> return StockSearchResult.NotConfigured(provider, status.reason)
            is StockProviderStatus.RateLimited -> return StockSearchResult.RateLimited(provider, status.retryAfterSeconds, status.reason)
            is StockProviderStatus.Unavailable -> return StockSearchResult.NetworkError(provider, null, status.reason)
            StockProviderStatus.Available -> Unit
        }

        searchCache.getIfFresh(request)?.let { cachedPage ->
            return StockSearchResult.Success(provider = provider, page = cachedPage)
        }

        val httpRequest = buildSearchHttpRequest(config, request)
            ?: return StockSearchResult.NotConfigured(
                provider = provider,
                reason = "Pixabay API configuration is missing or invalid."
            )

        return when (val httpResult = httpClient.execute(httpRequest)) {
            is StockHttpResult.Success -> {
                updateRateLimitSnapshot(httpResult.response.headers)
                val parsed = if (NormalizedStockProxyResponseParser.isNormalizedPayload(httpResult.response.body)) {
                    NormalizedStockProxyResponseParser.parseSearchPage(
                        jsonBody = httpResult.response.body,
                        expectedProvider = provider,
                        request = request
                    )
                } else {
                    PixabayResponseParser.parseSearchPage(
                        jsonBody = httpResult.response.body,
                        request = request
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
                            safeMessage = "Received invalid JSON data from Pixabay."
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
                reason = "Image belongs to ${request.image.provider.displayName}, not Pixabay."
            )
        }

        val complianceCheck = compliancePolicy.validateCompliance(request.image)
        if (complianceCheck.isFailure) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = complianceCheck.exceptionOrNull()?.message
                    ?: "Image failed Pixabay compliance checks."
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
                StockDownloadPreparationResult.ComplianceRejected(
                    provider = provider,
                    reason = "Pixabay API terms permit search preview display with 24-hour API response caching, but prohibit permanent hotlinking or client-side asset reuse without downloading images to your own server first."
                )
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
                reason = "Image belongs to ${image.provider.displayName}, not Pixabay."
            )
        }
        return StockDownloadTrackingResult.NotRequired(provider)
    }

    private fun resolveStatus(config: StockProviderRuntimeConfig): StockProviderStatus {
        return when {
            !config.enabled && !config.isConfigured() ->
                StockProviderStatus.NotConfigured(
                    config.disabledReason ?: "Pixabay integration is not configured."
                )
            !config.enabled ->
                StockProviderStatus.Disabled(
                    config.disabledReason ?: "Pixabay provider is currently disabled."
                )
            !config.isConfigured() ->
                StockProviderStatus.NotConfigured("Pixabay API configuration is missing.")
            else -> {
                val remaining = rateLimitRemaining
                val resetAt = rateLimitResetAtEpochSec
                val now = clockEpochSeconds()
                if (remaining != null && remaining <= 0L && resetAt != null && resetAt > now) {
                    StockProviderStatus.RateLimited(
                        retryAfterSeconds = (resetAt - now).coerceAtLeast(1L),
                        reason = "Pixabay rate limit exceeded. Please wait before searching again."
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
        val baseParams = linkedMapOf(
            "q" to request.normalizedQuery.take(MAX_QUERY_LENGTH),
            "page" to request.page.toString(),
            "per_page" to request.perPage.toString(),
            "orientation" to mapOrientation(request.orientation),
            "image_type" to IMAGE_TYPE_PHOTO,
            "safesearch" to request.safeSearchOnly.toString()
        )

        return when (val authMode = config.authMode) {
            StockProviderAuthMode.Unconfigured,
            StockProviderAuthMode.PublicAnonymous -> null
            is StockProviderAuthMode.BackendProxy -> {
                val proxyBase = StockUrlValidator.sanitizeHttpsUrlOrNull(authMode.proxyBaseUrl)
                    ?: return null
                val isUnifiedWorkerEndpoint = proxyBase.endsWith("/stock/search")
                val endpoint = if (isUnifiedWorkerEndpoint ||
                    proxyBase.endsWith("/search") ||
                    proxyBase.endsWith("/api/")
                ) {
                    proxyBase
                } else {
                    "${proxyBase.trimEnd('/')}/search"
                }
                val proxyParams = if (isUnifiedWorkerEndpoint) {
                    linkedMapOf("provider" to provider.id).apply {
                        putAll(baseParams)
                    }
                } else {
                    baseParams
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
                    queryParameters = proxyParams
                )
            }
            is StockProviderAuthMode.UserProvidedDevKey -> {
                if (authMode.apiKey.isBlank) return null
                if (!StockUrlValidator.isValidHttpsUrl(baseApiUrl)) return null
                val paramsWithKey = linkedMapOf<String, String>()
                authMode.apiKey.useSecret { key ->
                    paramsWithKey["key"] = key
                }
                paramsWithKey.putAll(baseParams)
                StockHttpRequest(
                    url = baseApiUrl,
                    method = StockHttpMethod.GET,
                    queryParameters = paramsWithKey
                )
            }
        }
    }

    private fun mapOrientation(orientation: StockImageOrientation): String = when (orientation) {
        StockImageOrientation.ANY,
        StockImageOrientation.SQUARE -> "all"
        StockImageOrientation.PORTRAIT -> "vertical"
        StockImageOrientation.LANDSCAPE -> "horizontal"
    }

    private fun mapHttpFailure(error: StockHttpError): StockSearchResult {
        return when (error) {
            is StockHttpError.InvalidRequest ->
                StockSearchResult.ValidationError(provider, error.safeMessage)
            is StockHttpError.Unauthorized ->
                StockSearchResult.NotConfigured(
                    provider = provider,
                    reason = "Pixabay API key or proxy authorization was rejected."
                )
            is StockHttpError.RateLimited -> {
                val retrySec = error.retryAfterSeconds
                if (retrySec != null) {
                    rateLimitRemaining = 0L
                    rateLimitResetAtEpochSec = clockEpochSeconds() + retrySec
                }
                StockSearchResult.RateLimited(
                    provider = provider,
                    retryAfterSeconds = retrySec,
                    reason = "Pixabay rate limit exceeded. Please wait before searching again."
                )
            }
            is StockHttpError.ClientError -> {
                val bodyHint = error.safeResponseBody.orEmpty()
                if (error.statusCode == 400 &&
                    (bodyHint.contains("API key", ignoreCase = true) ||
                        bodyHint.contains("Invalid or missing key", ignoreCase = true))
                ) {
                    StockSearchResult.NotConfigured(
                        provider = provider,
                        reason = "Pixabay API key is invalid or missing."
                    )
                } else {
                    StockSearchResult.ValidationError(
                        provider = provider,
                        reason = error.safeMessage
                    )
                }
            }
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

    private fun updateRateLimitSnapshot(headers: Map<String, String>) {
        val remaining = headers.entries
            .firstOrNull { it.key.equals("X-RateLimit-Remaining", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()
        val resetEpoch = headers.entries
            .firstOrNull { it.key.equals("X-RateLimit-Reset", ignoreCase = true) }
            ?.value?.trim()?.toLongOrNull()

        if (remaining != null) {
            rateLimitRemaining = remaining
        }
        if (resetEpoch != null) {
            // Pixabay returns X-RateLimit-Reset as seconds remaining until window reset OR epoch
            rateLimitResetAtEpochSec = if (resetEpoch > 1_000_000_000L) {
                resetEpoch
            } else {
                clockEpochSeconds() + resetEpoch
            }
        }
    }

    companion object {
        const val OFFICIAL_API_BASE_URL = "https://pixabay.com/api/"
        const val MIN_PIXABAY_PER_PAGE = 3
        const val MAX_QUERY_LENGTH = 100
        const val IMAGE_TYPE_PHOTO = "photo"
    }
}
