package com.catholicstudio.bibleverseposter.data.remote.stock

import android.graphics.Bitmap
import com.catholicstudio.bibleverseposter.data.local.backgrounds.ImportedBackgroundStorageManager
import com.catholicstudio.bibleverseposter.data.local.backgrounds.StockTempFileManager
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockBinaryDownloadResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockBinaryDownloader
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockDownloadVariant
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundUnavailableException
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockProcessingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Coordinates compliant stock image downloading, image validation/downsampling,
 * provider-aware temp/memory caching, and Unsplash `download_location` tracking.
 */
class StockImageProcessingManager(
    private val providerRegistry: StockBackgroundProviderRegistry,
    private val binaryDownloader: StockBinaryDownloader,
    private val tempFileManager: StockTempFileManager
) : StockImageProcessingService {

    override suspend fun processConfirmedSelection(
        handoff: StockImageSelectionHandoff
    ): StockProcessingResult = withContext(Dispatchers.IO) {
        val image = handoff.stockImage
        val provider = providerRegistry.getProvider(image.provider)
        val policy = provider.compliancePolicy
        val capabilities = policy.capabilities

        if (!capabilities.allowsImageByteFetch && !capabilities.requiresHotlinkingForRemoteDisplay) {
            return@withContext StockProcessingResult.Failure(
                title = "${provider.displayName} Preview-Only Policy",
                message = capabilities.usageSummary
            )
        }

        val complianceValidation = policy.validateCompliance(image)
        if (complianceValidation.isFailure) {
            return@withContext StockProcessingResult.Failure(
                title = "Compliance Check Failed",
                message = complianceValidation.exceptionOrNull()?.message
                    ?: "Stock image did not satisfy ${provider.displayName} compliance checks."
            )
        }

        val cappedEdge = handoff.targetMaxEdgePx.coerceIn(
            StockImageDownloadRequest.MIN_TARGET_EDGE_PX,
            BackgroundBitmapCache.MAX_STOCK_SAMPLED_EDGE_PX
        )
        val prepResult = provider.prepareDownload(
            StockImageDownloadRequest(
                image = image,
                preferredVariant = StockDownloadVariant.POSTER_OPTIMIZED,
                targetMaxEdgePx = cappedEdge
            )
        )

        val readyPrep = when (prepResult) {
            is StockDownloadPreparationResult.Ready -> prepResult
            is StockDownloadPreparationResult.NotConfigured ->
                return@withContext StockProcessingResult.Failure(
                    title = "${provider.displayName} Not Configured",
                    message = prepResult.reason
                )
            is StockDownloadPreparationResult.Disabled ->
                return@withContext StockProcessingResult.Failure(
                    title = "${provider.displayName} Unavailable",
                    message = prepResult.reason
                )
            is StockDownloadPreparationResult.ComplianceRejected ->
                return@withContext StockProcessingResult.Failure(
                    title = "Compliance Rejected",
                    message = prepResult.reason
                )
        }

        // Branch 1: Hotlink-only providers (Unsplash) — validate hotlink URL & trigger download_location
        // on confirmed insertion, with zero local image-byte downloading or disk/memory raster caching.
        if (capabilities.requiresHotlinkingForRemoteDisplay && !capabilities.allowsImageByteFetch) {
            if (!StockUrlValidator.isAllowedHost(readyPrep.downloadUrl, policy.allowedHostSuffixes)) {
                return@withContext StockProcessingResult.Failure(
                    title = "Compliance Check Failed",
                    message = "${provider.displayName} requires hotlinking directly to an authorized CDN URL."
                )
            }

            if (readyPrep.requiresDownloadTracking || capabilities.requiresDownloadTracking) {
                coroutineContext.ensureActive()
                val trackingResult = provider.trackDownloadIfRequired(
                    image = image,
                    qualifyingActionId = handoff.selectionActionId
                )
                trackingFailureOrNull(provider.displayName, trackingResult)?.let { failure ->
                    return@withContext failure
                }
            }

            BackgroundBitmapCache.evictStock(image.stableId)
            tempFileManager.deleteTempFile(image.stableId)

            val metadata = StockPosterBackgroundMetadata(
                stableId = image.stableId,
                provider = image.provider,
                providerImageId = image.providerImageId,
                title = image.title,
                previewUrl = image.previewUrl,
                regularUrl = image.regularUrl,
                downloadUrl = image.downloadUrl,
                sourcePageUrl = image.sourcePageUrl,
                widthPx = image.widthPx.coerceAtLeast(1),
                heightPx = image.heightPx.coerceAtLeast(1),
                photographerName = image.attribution.photographerName,
                photographerProfileUrl = image.attribution.photographerProfileUrl,
                attributionText = readyPrep.attributionText,
                licenseName = image.licenseInfo.licenseName,
                licenseUrl = image.licenseInfo.licenseUrl,
                downloadTrackingEndpoint = readyPrep.downloadTrackingEndpoint,
                requiresDownloadTracking = capabilities.requiresDownloadTracking,
                requiresVisibleExportCredit = capabilities.requiresVisibleExportCredit,
                showCreditOnPoster = true,
                trackedActionId = handoff.selectionActionId
            )

            return@withContext StockProcessingResult.Success(
                backgroundItem = PosterBackgroundItem.Stock(metadata),
                metadata = metadata,
                attributionText = readyPrep.attributionText
            )
        }

        // Branch 2: Providers permitting bounded in-memory processing (Openverse) — never cache raw files to disk
        if (!capabilities.allowsImageByteFetch || !capabilities.allowsTemporaryProcessing) {
            return@withContext StockProcessingResult.Failure(
                title = "Usage Restricted",
                message = "${provider.displayName} policy does not allow client image byte processing."
            )
        }

        coroutineContext.ensureActive()

        val downloadResult = binaryDownloader.downloadImageBytes(
            url = readyPrep.downloadUrl,
            allowedHostSuffixes = policy.allowedHostSuffixes,
            allowAnyPublicHttpsHost = policy.allowsAnyPublicHttpsHost
        )
        val payload = when (downloadResult) {
            is StockBinaryDownloadResult.Success -> downloadResult.payload
            is StockBinaryDownloadResult.Failure -> {
                return@withContext StockProcessingResult.Failure(
                    title = downloadResult.title,
                    message = downloadResult.safeMessage,
                    isCancelled = downloadResult.isCancelled
                )
            }
        }

        coroutineContext.ensureActive()

        val decodedResult = BackgroundBitmapCache.decodeValidatedStockBitmap(
            bytes = payload.bytes,
            maxEdgePx = cappedEdge,
            preferRgb565 = true
        )
        if (decodedResult.isFailure) {
            return@withContext StockProcessingResult.Failure(
                title = "Invalid Image Data",
                message = decodedResult.exceptionOrNull()?.message
                    ?: "Downloaded stock asset could not be verified as a valid image."
            )
        }
        val validatedBitmap = decodedResult.getOrThrow()

        if (readyPrep.requiresDownloadTracking || capabilities.requiresDownloadTracking) {
            coroutineContext.ensureActive()
            val trackingResult = provider.trackDownloadIfRequired(
                image = image,
                qualifyingActionId = handoff.selectionActionId
            )
            trackingFailureOrNull(provider.displayName, trackingResult)?.let { failure ->
                validatedBitmap.bitmap.recycle()
                return@withContext failure
            }
        }

        if (capabilities.allowsBoundedMemoryCache) {
            BackgroundBitmapCache.cacheStockBitmap(
                stableId = image.stableId,
                maxEdgePx = cappedEdge,
                bitmap = validatedBitmap.bitmap
            )
        } else {
            validatedBitmap.bitmap.recycle()
        }

        if (capabilities.allowsTemporaryDiskStorage && capabilities.maxTempRetentionMs > 0L) {
            tempFileManager.writeTempFile(
                stableId = image.stableId,
                bytes = payload.bytes,
                extension = validatedBitmap.extension,
                ttlMs = capabilities.maxTempRetentionMs
            )
        } else {
            tempFileManager.deleteTempFile(image.stableId)
        }

        val metadata = StockPosterBackgroundMetadata(
            stableId = image.stableId,
            provider = image.provider,
            providerImageId = image.providerImageId,
            title = image.title,
            previewUrl = image.previewUrl,
            regularUrl = image.regularUrl,
            downloadUrl = image.downloadUrl,
            sourcePageUrl = image.sourcePageUrl,
            widthPx = validatedBitmap.widthPx,
            heightPx = validatedBitmap.heightPx,
            photographerName = image.attribution.photographerName,
            photographerProfileUrl = image.attribution.photographerProfileUrl,
            attributionText = readyPrep.attributionText,
            licenseName = image.licenseInfo.licenseName,
            licenseUrl = image.licenseInfo.licenseUrl,
            downloadTrackingEndpoint = readyPrep.downloadTrackingEndpoint,
            requiresDownloadTracking = capabilities.requiresDownloadTracking,
            requiresVisibleExportCredit = capabilities.requiresVisibleExportCredit,
            showCreditOnPoster = true,
            trackedActionId = if (capabilities.requiresDownloadTracking) handoff.selectionActionId else null
        )

        StockProcessingResult.Success(
            backgroundItem = PosterBackgroundItem.Stock(metadata),
            metadata = metadata,
            attributionText = readyPrep.attributionText
        )
    }

    private fun trackingFailureOrNull(
        providerName: String,
        trackingResult: StockDownloadTrackingResult
    ): StockProcessingResult.Failure? = when (trackingResult) {
        is StockDownloadTrackingResult.Tracked,
        is StockDownloadTrackingResult.NotRequired -> null
        is StockDownloadTrackingResult.NotConfigured ->
            StockProcessingResult.Failure(
                title = "$providerName Tracking Configuration Error",
                message = trackingResult.reason,
                isTrackingFailure = true
            )
        is StockDownloadTrackingResult.Disabled ->
            StockProcessingResult.Failure(
                title = "$providerName Tracking Unavailable",
                message = trackingResult.reason,
                isTrackingFailure = true
            )
        is StockDownloadTrackingResult.ValidationError ->
            StockProcessingResult.Failure(
                title = "$providerName Tracking Validation Error",
                message = trackingResult.reason,
                isTrackingFailure = true
            )
        is StockDownloadTrackingResult.Failed ->
            StockProcessingResult.Failure(
                title = "$providerName Download Tracking Failed",
                message = "${trackingResult.safeMessage} Required $providerName download tracking must succeed before applying this background.",
                isTrackingFailure = true
            )
    }

    override suspend fun resolveForRendering(
        metadata: StockPosterBackgroundMetadata,
        maxEdgePx: Int,
        allowNetworkFetch: Boolean
    ): Result<Bitmap> = withContext(Dispatchers.IO) {
        val cappedEdge = maxEdgePx.coerceIn(
            StockImageDownloadRequest.MIN_TARGET_EDGE_PX,
            BackgroundBitmapCache.MAX_STOCK_SAMPLED_EDGE_PX
        )
        val policy = StockProviderCompliancePolicy.forProvider(metadata.provider)
        val capabilities = policy.capabilities

        if (!capabilities.allowsImageByteFetch || !capabilities.allowsTemporaryProcessing) {
            return@withContext Result.failure(
                StockBackgroundUnavailableException(
                    if (capabilities.requiresHotlinkingForRemoteDisplay) {
                        "${metadata.provider.displayName} requires direct hotlinked display and does not permit local raster byte fetching or PNG embedding."
                    } else {
                        "${metadata.provider.displayName} policy does not permit downloading or processing image bytes on-device."
                    }
                )
            )
        }

        if (capabilities.allowsBoundedMemoryCache) {
            BackgroundBitmapCache.getCachedStockAndroidBitmapCopy(
                stableId = metadata.stableId,
                minPreferredEdgePx = cappedEdge
            )?.let { cachedCopy ->
                return@withContext Result.success(cachedCopy)
            }
        }

        if (capabilities.allowsTemporaryDiskStorage && capabilities.maxTempRetentionMs > 0L) {
            val tempFile = tempFileManager.getTempFileIfFresh(metadata.stableId)
            if (tempFile != null) {
                val decoded = ImportedBackgroundStorageManager.decodeSampledBitmap(
                    filePath = tempFile.absolutePath,
                    maxEdgePx = cappedEdge
                )
                if (decoded != null) {
                    if (capabilities.allowsBoundedMemoryCache) {
                        BackgroundBitmapCache.cacheStockBitmap(metadata.stableId, cappedEdge, decoded)
                        val copy = BackgroundBitmapCache.getCachedStockAndroidBitmapCopy(
                            stableId = metadata.stableId,
                            minPreferredEdgePx = cappedEdge
                        ) ?: decoded.copy(decoded.config ?: Bitmap.Config.ARGB_8888, false)
                            ?: decoded
                        return@withContext Result.success(copy)
                    }
                    return@withContext Result.success(decoded)
                }
            }
        }

        if (!allowNetworkFetch) {
            return@withContext Result.failure(
                StockBackgroundUnavailableException(
                    "${metadata.provider.displayName} background requires an active connection to reload."
                )
            )
        }

        val remoteUrl = metadata.resolveBestImageUrl()
            ?: return@withContext Result.failure(
                StockBackgroundUnavailableException(
                    "Stock background URL is missing or invalid."
                )
            )

        if (!policy.isAssetUrlAllowed(remoteUrl)) {
            return@withContext Result.failure(
                StockBackgroundUnavailableException(
                    "Stock background URL failed ${metadata.provider.displayName} host validation."
                )
            )
        }

        val downloadResult = try {
            binaryDownloader.downloadImageBytes(
                url = remoteUrl,
                allowedHostSuffixes = policy.allowedHostSuffixes,
                allowAnyPublicHttpsHost = policy.allowsAnyPublicHttpsHost
            )
        } catch (cancelled: CancellationException) {
            throw cancelled
        }

        val payload = when (downloadResult) {
            is StockBinaryDownloadResult.Success -> downloadResult.payload
            is StockBinaryDownloadResult.Failure -> {
                return@withContext Result.failure(
                    StockBackgroundUnavailableException(downloadResult.safeMessage)
                )
            }
        }

        val decoded = BackgroundBitmapCache.decodeValidatedStockBitmap(
            bytes = payload.bytes,
            maxEdgePx = cappedEdge,
            preferRgb565 = cappedEdge <= 1280
        ).getOrElse { error ->
            return@withContext Result.failure(
                StockBackgroundUnavailableException(
                    error.message ?: "Failed to decode stock image."
                )
            )
        }

        if (capabilities.allowsBoundedMemoryCache) {
            BackgroundBitmapCache.cacheStockBitmap(
                stableId = metadata.stableId,
                maxEdgePx = cappedEdge,
                bitmap = decoded.bitmap
            )
        }

        if (capabilities.allowsTemporaryDiskStorage && capabilities.maxTempRetentionMs > 0L) {
            tempFileManager.writeTempFile(
                stableId = metadata.stableId,
                bytes = payload.bytes,
                extension = decoded.extension,
                ttlMs = capabilities.maxTempRetentionMs
            )
        } else {
            tempFileManager.deleteTempFile(metadata.stableId)
        }

        val safeCopy = if (capabilities.allowsBoundedMemoryCache) {
            BackgroundBitmapCache.getCachedStockAndroidBitmapCopy(
                stableId = metadata.stableId,
                minPreferredEdgePx = cappedEdge
            ) ?: decoded.bitmap.copy(decoded.bitmap.config ?: Bitmap.Config.ARGB_8888, false)
                ?: decoded.bitmap
        } else {
            decoded.bitmap
        }

        Result.success(safeCopy)
    }

    /**
     * Verifies during save/export checks that any required provider download tracking
     * was already completed when the user confirmed image insertion.
     * Save, export, and share actions must never independently fire `download_location`.
     */
    override suspend fun ensureTrackingForExportOrSave(
        metadata: StockPosterBackgroundMetadata
    ): StockDownloadTrackingResult {
        val provider = providerRegistry.getProvider(metadata.provider)
        val policy = provider.compliancePolicy
        if (!policy.requiresDownloadTracking && !metadata.requiresDownloadTracking) {
            return StockDownloadTrackingResult.NotRequired(metadata.provider)
        }
        if (metadata.isDownloadTracked) {
            return StockDownloadTrackingResult.Tracked(
                provider = metadata.provider,
                imageId = metadata.providerImageId
            )
        }
        return StockDownloadTrackingResult.ValidationError(
            provider = metadata.provider,
            reason = "${metadata.provider.displayName} download tracking must occur during confirmed image insertion, not during save or export."
        )
    }

    override suspend fun pruneUnusedTempFiles(referencedStockIds: Set<String>) {
        withContext(Dispatchers.IO) {
            tempFileManager.pruneExpiredAndUnreferenced(referencedStockIds)
        }
    }
}
