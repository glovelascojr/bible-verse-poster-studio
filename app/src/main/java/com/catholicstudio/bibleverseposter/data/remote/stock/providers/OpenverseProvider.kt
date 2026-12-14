package com.catholicstudio.bibleverseposter.data.remote.stock.providers

import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpMethod
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.openverse.OpenverseResponseParser
import com.catholicstudio.bibleverseposter.data.remote.stock.providers.openverse.OpenverseSearchCache
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator

/**
 * Openverse API v1 adapter backed by https://api.openverse.org/v1/.
 *
 * Authentication & compliance design:
 * - Supports credential-free public search via [StockProviderAuthMode.PublicAnonymous] against
 *   `/v1/images/` (where `v1` is strictly the API version path segment, never an API credential),
 *   as well as optional [StockProviderAuthMode.BackendProxy].
 * - Maps `page_size` (max 20 anonymous), `page`, `aspect_ratio` (`tall`/`wide`/`square`), and
 *   `mature=false` when Safe Search is active.
 * - Preserves creator, source link, and license metadata; blocks embedding when a work's license
 *   is missing/unspecified or NoDerivatives (-ND).
 */
class OpenverseProvider(
    private val configProvider: StockProviderConfigProvider,
    private val httpClient: StockHttpClient,
    override val compliancePolicy: StockProviderCompliancePolicy = OpenverseCompliancePolicy,
    private val searchCache: OpenverseSearchCache = OpenverseSearchCache(),
    private val searchEndpointUrl: String = OFFICIAL_SEARCH_ENDPOINT_URL,
    private val clockEpochSeconds: () -> Long = { System.currentTimeMillis() / 1000L }
) : StockBackgroundProvider {

    override val provider: StockImageProvider = StockImageProvider.OPENVERSE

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
        if (request.perPage < MIN_OPENVERSE_PER_PAGE || request.perPage > compliancePolicy.maxAllowedPerPage) {
            return StockSearchResult.ValidationError(
                provider = provider,
                reason = "Openverse API page_size must be between $MIN_OPENVERSE_PER_PAGE and ${compliancePolicy.maxAllowedPerPage}."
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
                reason = "Openverse endpoint configuration is invalid."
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
                    OpenverseResponseParser.parseSearchPage(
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
                            safeMessage = "Received invalid JSON data from Openverse."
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
                reason = "Image belongs to ${request.image.provider.displayName}, not Openverse."
            )
        }

        val workspaceCheck = OpenverseCompliancePolicy.validateWorkspaceUse(request.image)
        if (workspaceCheck.isFailure) {
            return StockDownloadPreparationResult.ComplianceRejected(
                provider = provider,
                reason = workspaceCheck.exceptionOrNull()?.message
                    ?: "Openverse image license is missing, unverified, or forbids derivative poster use."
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
                if (url == null || !compliancePolicy.isAssetUrlAllowed(url)) {
                    StockDownloadPreparationResult.ComplianceRejected(
                        provider = provider,
                        reason = "Missing or unsafe HTTPS image URL for Openverse work."
                    )
                } else {
                    StockDownloadPreparationResult.Ready(
                        provider = provider,
                        downloadUrl = url,
                        targetMaxEdgePx = request.targetMaxEdgePx,
                        requiresDownloadTracking = false,
                        downloadTrackingEndpoint = null,
                        attributionText = OpenverseCompliancePolicy.formatAttributionWithLicense(
                            attribution = request.image.attribution,
                            licenseName = request.image.licenseInfo.licenseName
                        )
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
                reason = "Image belongs to ${image.provider.displayName}, not Openverse."
            )
        }
        return StockDownloadTrackingResult.NotRequired(provider)
    }

    private fun resolveStatus(config: StockProviderRuntimeConfig): StockProviderStatus {
        return when {
            !config.enabled && !config.isConfigured() ->
                StockProviderStatus.NotConfigured(
                    config.disabledReason ?: "Openverse integration is not configured."
                )
            !config.enabled ->
                StockProviderStatus.Disabled(
                    config.disabledReason ?: "Openverse provider is currently disabled."
                )
            !config.isConfigured() ->
                StockProviderStatus.NotConfigured("Openverse API configuration is missing.")
            else -> {
                val remaining = rateLimitRemaining
                val resetAt = rateLimitResetAtEpochSec
                val now = clockEpochSeconds()
                if (remaining != null && remaining <= 0L && resetAt != null && resetAt > now) {
                    StockProviderStatus.RateLimited(
                        retryAfterSeconds = (resetAt - now).coerceAtLeast(1L),
                        reason = "Openverse API rate limit reached. Please retry after reset."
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
            "q" to request.normalizedQuery,
            "page" to request.page.toString(),
            "page_size" to request.perPage.toString()
        )
        mapAspectRatio(request.orientation)?.let { aspect ->
            params["aspect_ratio"] = aspect
        }
        if (request.safeSearchOnly) {
            params["mature"] = "false"
        }

        return when (val authMode = config.authMode) {
            StockProviderAuthMode.Unconfigured -> null
            StockProviderAuthMode.PublicAnonymous -> {
                if (!StockUrlValidator.isValidHttpsUrl(searchEndpointUrl)) return null
                StockHttpRequest(
                    url = searchEndpointUrl,
                    method = StockHttpMethod.GET,
                    headers = mapOf("Accept" to "application/json"),
                    queryParameters = params
                )
            }
            is StockProviderAuthMode.BackendProxy -> {
                val proxyBase = StockUrlValidator.sanitizeHttpsUrlOrNull(authMode.proxyBaseUrl)
                    ?: return null
                val endpoint = if (proxyBase.endsWith("/images") ||
                    proxyBase.endsWith("/images/")
                ) {
                    proxyBase
                } else {
                    "${proxyBase.trimEnd('/')}/images/"
                }
                val headers = buildMap {
                    put("Accept", "application/json")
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
                val headers = buildMap {
                    put("Accept", "application/json")
                    authMode.apiKey.useSecret { token ->
                        put("Authorization", "Bearer $token")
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

    private fun mapAspectRatio(orientation: StockImageOrientation): String? = when (orientation) {
        StockImageOrientation.ANY -> null
        StockImageOrientation.PORTRAIT -> "tall"
        StockImageOrientation.LANDSCAPE -> "wide"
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
                    reason = "Openverse authorization rejected (HTTP ${error.statusCode})."
                )
            is StockHttpError.RateLimited -> {
                val waitSec = error.retryAfterSeconds
                if (waitSec != null) {
                    rateLimitRemaining = 0L
                    rateLimitResetAtEpochSec = clockEpochSeconds() + waitSec
                }
                StockSearchResult.RateLimited(
                    provider = provider,
                    retryAfterSeconds = waitSec,
                    reason = "Openverse rate limit reached. Please wait before searching again."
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
        const val OFFICIAL_SEARCH_ENDPOINT_URL = "https://api.openverse.org/v1/images/"
        const val MIN_OPENVERSE_PER_PAGE = 1
    }
}
