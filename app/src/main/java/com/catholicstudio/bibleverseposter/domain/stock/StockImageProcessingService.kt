package com.catholicstudio.bibleverseposter.domain.stock

import android.graphics.Bitmap
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata

class StockBackgroundUnavailableException(message: String) : IllegalStateException(message)

sealed class StockProcessingResult {
    data class Success(
        val backgroundItem: PosterBackgroundItem.Stock,
        val metadata: StockPosterBackgroundMetadata,
        val attributionText: String
    ) : StockProcessingResult()

    data class Failure(
        val title: String,
        val message: String,
        val isTrackingFailure: Boolean = false,
        val isCancelled: Boolean = false
    ) : StockProcessingResult()
}

interface StockImageProcessingService {
    suspend fun processConfirmedSelection(
        handoff: StockImageSelectionHandoff
    ): StockProcessingResult

    suspend fun resolveForRendering(
        metadata: StockPosterBackgroundMetadata,
        maxEdgePx: Int,
        allowNetworkFetch: Boolean
    ): Result<Bitmap>

    suspend fun ensureTrackingForExportOrSave(
        metadata: StockPosterBackgroundMetadata
    ): StockDownloadTrackingResult

    suspend fun pruneUnusedTempFiles(referencedStockIds: Set<String>)
}
