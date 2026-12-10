package com.catholicstudio.bibleverseposter.domain.stock

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import java.util.UUID

/**
 * Typed handoff payload produced by Phase 6E Stock Background Browser when the user
 * chooses "Continue to Use Background". Preserves all provider attribution, license
 * restrictions, URLs, and Unsplash's `download_location` tracking endpoint for Phase 6F
 * without downloading or storing remote image bytes prematurely.
 */
data class StockImageSelectionHandoff(
    val stockImage: StockImage,
    val resolvedDownloadUrl: String,
    val targetMaxEdgePx: Int,
    val requiresDownloadTracking: Boolean,
    val downloadTrackingEndpoint: String?,
    val attributionText: String,
    val selectedAtEpochMs: Long = System.currentTimeMillis(),
    val selectionActionId: String = UUID.randomUUID().toString()
)

/**
 * Clean Phase 6E -> Phase 6F integration boundary holding the latest user-confirmed
 * stock background selection in memory (zero Room persistence or disk image writes).
 */
class StockSelectionHandoffStore {
    private val _pendingSelection = MutableStateFlow<StockImageSelectionHandoff?>(null)
    val pendingSelection: StateFlow<StockImageSelectionHandoff?> = _pendingSelection.asStateFlow()

    fun setPendingSelection(handoff: StockImageSelectionHandoff) {
        _pendingSelection.value = handoff
    }

    fun clearPendingSelection() {
        _pendingSelection.value = null
    }
}
