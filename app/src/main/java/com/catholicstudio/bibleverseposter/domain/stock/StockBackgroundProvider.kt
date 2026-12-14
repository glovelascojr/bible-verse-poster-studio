package com.catholicstudio.bibleverseposter.domain.stock

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus

sealed class StockSearchResult {
    abstract val provider: StockImageProvider

    data class Success(
        override val provider: StockImageProvider,
        val page: StockImageSearchPage
    ) : StockSearchResult()

    data class NotConfigured(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockSearchResult()

    data class Disabled(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockSearchResult()

    data class RateLimited(
        override val provider: StockImageProvider,
        val retryAfterSeconds: Long?,
        val reason: String
    ) : StockSearchResult()

    data class ValidationError(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockSearchResult()

    data class NetworkError(
        override val provider: StockImageProvider,
        val httpStatusCode: Int?,
        val safeMessage: String,
        val isCancelled: Boolean = false
    ) : StockSearchResult()
}

sealed class StockDownloadPreparationResult {
    abstract val provider: StockImageProvider

    data class Ready(
        override val provider: StockImageProvider,
        val downloadUrl: String,
        val targetMaxEdgePx: Int,
        val requiresDownloadTracking: Boolean,
        val downloadTrackingEndpoint: String?,
        val attributionText: String
    ) : StockDownloadPreparationResult()

    data class NotConfigured(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadPreparationResult()

    data class Disabled(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadPreparationResult()

    data class ComplianceRejected(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadPreparationResult()
}

sealed class StockDownloadTrackingResult {
    abstract val provider: StockImageProvider

    data class NotRequired(
        override val provider: StockImageProvider
    ) : StockDownloadTrackingResult()

    data class Tracked(
        override val provider: StockImageProvider,
        val imageId: String
    ) : StockDownloadTrackingResult()

    data class NotConfigured(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadTrackingResult()

    data class Disabled(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadTrackingResult()

    data class ValidationError(
        override val provider: StockImageProvider,
        val reason: String
    ) : StockDownloadTrackingResult()

    data class Failed(
        override val provider: StockImageProvider,
        val httpStatusCode: Int?,
        val safeMessage: String
    ) : StockDownloadTrackingResult()
}

/**
 * Modular contract for an independent stock-background provider adapter
 * (Pixabay, Unsplash, Openverse).
 */
interface StockBackgroundProvider {
    val provider: StockImageProvider
    val displayName: String
        get() = provider.displayName
    val compliancePolicy: StockProviderCompliancePolicy

    suspend fun getStatus(): StockProviderStatus

    suspend fun search(request: StockImageSearchRequest): StockSearchResult

    suspend fun prepareDownload(request: StockImageDownloadRequest): StockDownloadPreparationResult

    suspend fun trackDownloadIfRequired(
        image: StockImage,
        qualifyingActionId: String? = null
    ): StockDownloadTrackingResult
}
