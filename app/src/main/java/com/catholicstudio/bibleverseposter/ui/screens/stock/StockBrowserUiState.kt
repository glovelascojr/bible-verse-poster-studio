package com.catholicstudio.bibleverseposter.ui.screens.stock

import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff

enum class StockProviderFilter(val provider: StockImageProvider?) {
    ALL(null),
    PIXABAY(StockImageProvider.PIXABAY),
    UNSPLASH(StockImageProvider.UNSPLASH),
    OPENVERSE(StockImageProvider.OPENVERSE)
}

data class StockBrowserUiState(
    val queryInput: String = "",
    val submittedQuery: String? = null,
    val selectedProviderFilter: StockProviderFilter = StockProviderFilter.ALL,
    val selectedOrientation: StockImageOrientation = StockImageOrientation.PORTRAIT,
    val safeSearchOnly: Boolean = true,
    val providerStatuses: Map<StockImageProvider, StockProviderStatus> = emptyMap(),
    val providerIssueMessages: Map<StockImageProvider, String> = emptyMap(),
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val items: List<StockImage> = emptyList(),
    val totalHits: Int? = null,
    val hasNextPage: Boolean = false,
    val currentPageByProvider: Map<StockImageProvider, Int> = emptyMap(),
    val hasNextPageByProvider: Map<StockImageProvider, Boolean> = emptyMap(),
    val totalHitsByProvider: Map<StockImageProvider, Int> = emptyMap(),
    val validationMessage: String? = null,
    val errorMessage: String? = null,
    val paginationErrorMessage: String? = null,
    val previewImage: StockImage? = null,
    val selectedHandoff: StockImageSelectionHandoff? = null
) {
    val hasAnyAvailableProvider: Boolean
        get() = providerStatuses.values.any { it.isReady }

    val allProvidersNotConfigured: Boolean
        get() = providerStatuses.isNotEmpty() &&
            providerStatuses.values.all { it is StockProviderStatus.NotConfigured }

    val activeFilterProviderStatus: StockProviderStatus?
        get() = selectedProviderFilter.provider?.let { providerStatuses[it] }

    val hasSubmittedSearch: Boolean
        get() = !submittedQuery.isNullOrBlank()
}
