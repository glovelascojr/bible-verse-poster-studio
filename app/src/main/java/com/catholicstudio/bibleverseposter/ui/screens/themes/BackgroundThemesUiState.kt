package com.catholicstudio.bibleverseposter.ui.screens.themes

import com.catholicstudio.bibleverseposter.domain.model.BackgroundCategory
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff

enum class BackgroundFilter {
    ALL,
    IMPORTED,
    CLASSIC_CATHOLIC,
    HEAVENLY_CINEMATIC,
    FLORAL_BOTANICAL,
    DARK_ELEGANT,
    NATURE_LANDSCAPE,
    SACRED_ART;

    fun toBuiltInCategory(): BackgroundCategory? = when (this) {
        CLASSIC_CATHOLIC -> BackgroundCategory.CLASSIC_CATHOLIC
        HEAVENLY_CINEMATIC -> BackgroundCategory.HEAVENLY_CINEMATIC
        FLORAL_BOTANICAL -> BackgroundCategory.FLORAL_BOTANICAL
        DARK_ELEGANT -> BackgroundCategory.DARK_ELEGANT
        NATURE_LANDSCAPE -> BackgroundCategory.NATURE_LANDSCAPE
        SACRED_ART -> BackgroundCategory.SACRED_ART
        ALL, IMPORTED -> null
    }
}

sealed interface ThemesFeedback {
    data class BackgroundSelected(val displayName: String) : ThemesFeedback
    data class ImportSucceeded(val displayName: String) : ThemesFeedback
    data class Error(val message: String) : ThemesFeedback
}

sealed interface StockProcessingUiState {
    data object Idle : StockProcessingUiState
    data class Processing(val handoff: StockImageSelectionHandoff) : StockProcessingUiState
    data class Error(
        val handoff: StockImageSelectionHandoff,
        val title: String,
        val message: String,
        val isTrackingFailure: Boolean = false
    ) : StockProcessingUiState
}

data class DeleteConfirmationState(
    val imported: ImportedBackground,
    val usageCheck: BackgroundUsageCheck
)

data class BackgroundThemesUiState(
    val selectedFilter: BackgroundFilter = BackgroundFilter.ALL,
    val searchQuery: String = "",
    val selectedBackgroundId: String? = null,
    val totalAvailableCount: Int = 36,
    val importedCount: Int = 0,
    val visibleItems: List<PosterBackgroundItem> = emptyList(),
    val previewItem: PosterBackgroundItem? = null,
    val renameTarget: ImportedBackground? = null,
    val renameInputText: String = "",
    val deleteConfirmation: DeleteConfirmationState? = null,
    val isImporting: Boolean = false,
    val feedback: ThemesFeedback? = null,
    val stockProcessing: StockProcessingUiState = StockProcessingUiState.Idle
)
