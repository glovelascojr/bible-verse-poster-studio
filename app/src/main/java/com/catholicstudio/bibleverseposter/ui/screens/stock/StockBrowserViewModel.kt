package com.catholicstudio.bibleverseposter.ui.screens.stock

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.data.remote.stock.StockBackgroundProviderRegistry
import com.catholicstudio.bibleverseposter.domain.model.StockDownloadVariant
import com.catholicstudio.bibleverseposter.domain.model.StockImage
import com.catholicstudio.bibleverseposter.domain.model.StockImageDownloadRequest
import com.catholicstudio.bibleverseposter.domain.model.StockImageOrientation
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchPage
import com.catholicstudio.bibleverseposter.domain.model.StockImageSearchRequest
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadPreparationResult
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockSearchResult
import com.catholicstudio.bibleverseposter.domain.stock.StockSelectionHandoffStore
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class StockBrowserViewModel(
    private val providerRegistry: StockBackgroundProviderRegistry,
    private val handoffStore: StockSelectionHandoffStore? = null
) : ViewModel() {

    private data class SearchSignature(
        val query: String,
        val filter: StockProviderFilter,
        val orientation: StockImageOrientation,
        val safeSearchOnly: Boolean
    )

    private val _uiState = MutableStateFlow(StockBrowserUiState())
    val uiState: StateFlow<StockBrowserUiState> = _uiState.asStateFlow()

    private val _selectionHandoffEvents = MutableSharedFlow<StockImageSelectionHandoff>(extraBufferCapacity = 1)
    val selectionHandoffEvents: SharedFlow<StockImageSelectionHandoff> =
        _selectionHandoffEvents.asSharedFlow()

    private var activeSearchJob: Job? = null
    private var activeLoadMoreJob: Job? = null
    private var activeSearchSignature: SearchSignature? = null

    init {
        refreshProviderStatuses()
    }

    fun refreshProviderStatuses() {
        viewModelScope.launch {
            val statuses = providerRegistry.getAllStatuses()
            _uiState.update { it.copy(providerStatuses = statuses) }
        }
    }

    fun onQueryInputChanged(newValue: String) {
        _uiState.update {
            it.copy(
                queryInput = newValue,
                validationMessage = null
            )
        }
    }

    fun onClearSearch() {
        activeSearchJob?.cancel()
        activeLoadMoreJob?.cancel()
        activeSearchSignature = null
        _uiState.update {
            it.copy(
                queryInput = "",
                submittedQuery = null,
                isLoading = false,
                isLoadingMore = false,
                items = emptyList(),
                totalHits = null,
                hasNextPage = false,
                currentPageByProvider = emptyMap(),
                hasNextPageByProvider = emptyMap(),
                totalHitsByProvider = emptyMap(),
                providerIssueMessages = emptyMap(),
                validationMessage = null,
                errorMessage = null,
                paginationErrorMessage = null
            )
        }
    }

    fun onProviderFilterSelected(filter: StockProviderFilter) {
        val previousFilter = _uiState.value.selectedProviderFilter
        if (previousFilter == filter) return

        _uiState.update {
            it.copy(
                selectedProviderFilter = filter,
                errorMessage = null,
                paginationErrorMessage = null
            )
        }
        val activeQuery = _uiState.value.submittedQuery
        if (!activeQuery.isNullOrBlank()) {
            executeNewSearch(query = activeQuery)
        }
    }

    fun onOrientationSelected(orientation: StockImageOrientation) {
        val previous = _uiState.value.selectedOrientation
        if (previous == orientation) return

        _uiState.update {
            it.copy(
                selectedOrientation = orientation,
                errorMessage = null,
                paginationErrorMessage = null
            )
        }
        val activeQuery = _uiState.value.submittedQuery
        if (!activeQuery.isNullOrBlank()) {
            executeNewSearch(query = activeQuery)
        }
    }

    fun onSafeSearchToggled(enabled: Boolean) {
        val previous = _uiState.value.safeSearchOnly
        if (previous == enabled) return

        _uiState.update {
            it.copy(
                safeSearchOnly = enabled,
                errorMessage = null,
                paginationErrorMessage = null
            )
        }
        val activeQuery = _uiState.value.submittedQuery
        if (!activeQuery.isNullOrBlank()) {
            executeNewSearch(query = activeQuery)
        }
    }

    fun onSubmitSearch() {
        val normalizedQuery = _uiState.value.queryInput.trim()
        if (normalizedQuery.isEmpty()) {
            _uiState.update {
                it.copy(validationMessage = "Enter at least one keyword before searching.")
            }
            return
        }
        executeNewSearch(query = normalizedQuery, allowDuplicateWhenIdle = true)
    }

    fun onRetrySearch() {
        val targetQuery = _uiState.value.submittedQuery ?: _uiState.value.queryInput.trim()
        if (targetQuery.isEmpty()) {
            refreshProviderStatuses()
            return
        }
        executeNewSearch(query = targetQuery, allowDuplicateWhenIdle = true)
    }

    private fun executeNewSearch(
        query: String,
        allowDuplicateWhenIdle: Boolean = false
    ) {
        val snapshot = _uiState.value
        val signature = SearchSignature(
            query = query,
            filter = snapshot.selectedProviderFilter,
            orientation = snapshot.selectedOrientation,
            safeSearchOnly = snapshot.safeSearchOnly
        )

        if (activeSearchJob?.isActive == true && activeSearchSignature == signature) {
            // Prevent duplicate concurrent requests on repeated taps
            return
        }
        if (!allowDuplicateWhenIdle && activeSearchSignature == signature && snapshot.errorMessage == null) {
            return
        }

        activeSearchJob?.cancel()
        activeLoadMoreJob?.cancel()
        activeSearchSignature = signature

        activeSearchJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    submittedQuery = query,
                    isLoading = true,
                    isLoadingMore = false,
                    validationMessage = null,
                    errorMessage = null,
                    paginationErrorMessage = null,
                    providerIssueMessages = emptyMap()
                )
            }

            try {
                val freshStatuses = providerRegistry.getAllStatuses()
                _uiState.update { it.copy(providerStatuses = freshStatuses) }

                val targetProviders = resolveTargetProviders(signature.filter)
                if (targetProviders.isEmpty()) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            items = emptyList(),
                            totalHits = null,
                            hasNextPage = false,
                            errorMessage = "No stock image providers are registered."
                        )
                    }
                    return@launch
                }

                // When ALL is selected and no provider is configured/ready, avoid network calls
                // and surface the deterministic configuration/status empty state.
                if (signature.filter == StockProviderFilter.ALL &&
                    targetProviders.none { freshStatuses[it.provider]?.isReady == true }
                ) {
                    val issueMap = linkedMapOf<StockImageProvider, String>()
                    targetProviders.forEach { adapter ->
                        val status = freshStatuses[adapter.provider]
                        if (status != null && !status.isReady) {
                            issueMap[adapter.provider] = safeStatusSummary(adapter.provider, status)
                        }
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            items = emptyList(),
                            totalHits = null,
                            hasNextPage = false,
                            providerIssueMessages = issueMap,
                            errorMessage = if (it.allProvidersNotConfigured) {
                                null
                            } else {
                                "No enabled stock providers are currently ready to search."
                            }
                        )
                    }
                    return@launch
                }

                val providersToQuery = if (signature.filter == StockProviderFilter.ALL) {
                    targetProviders.filter { freshStatuses[it.provider]?.isReady == true }
                } else {
                    targetProviders
                }

                val results = coroutineScope {
                    providersToQuery.map { adapter ->
                        async {
                            val perPage = DEFAULT_PER_PAGE.coerceAtMost(adapter.compliancePolicy.maxAllowedPerPage)
                            val request = StockImageSearchRequest(
                                query = query,
                                page = 1,
                                perPage = perPage,
                                orientation = signature.orientation,
                                safeSearchOnly = signature.safeSearchOnly
                            )
                            adapter.provider to adapter.search(request)
                        }
                    }.awaitAll()
                }

                val updatedStatuses = freshStatuses.toMutableMap()
                val issueMessages = linkedMapOf<StockImageProvider, String>()
                val successfulPages = mutableListOf<StockImageSearchPage>()
                val currentPages = linkedMapOf<StockImageProvider, Int>()
                val nextFlags = linkedMapOf<StockImageProvider, Boolean>()
                val hitsMap = linkedMapOf<StockImageProvider, Int>()

                results.forEach { (provider, result) ->
                    when (result) {
                        is StockSearchResult.Success -> {
                            updatedStatuses[provider] = StockProviderStatus.Available
                            successfulPages.add(result.page)
                            currentPages[provider] = result.page.page
                            nextFlags[provider] = result.page.hasNextPage
                            result.page.totalHits?.let { hitsMap[provider] = it }
                        }
                        is StockSearchResult.NotConfigured -> {
                            updatedStatuses[provider] = StockProviderStatus.NotConfigured(
                                safeStatusSummary(provider, StockProviderStatus.NotConfigured(result.reason))
                            )
                            issueMessages[provider] = safeSearchFailureMessage(result)
                        }
                        is StockSearchResult.Disabled -> {
                            updatedStatuses[provider] = StockProviderStatus.Disabled(
                                safeStatusSummary(provider, StockProviderStatus.Disabled(result.reason))
                            )
                            issueMessages[provider] = safeSearchFailureMessage(result)
                        }
                        is StockSearchResult.RateLimited -> {
                            updatedStatuses[provider] = StockProviderStatus.RateLimited(
                                retryAfterSeconds = result.retryAfterSeconds,
                                reason = safeSearchFailureMessage(result)
                            )
                            issueMessages[provider] = safeSearchFailureMessage(result)
                        }
                        is StockSearchResult.ValidationError -> {
                            issueMessages[provider] = safeSearchFailureMessage(result)
                        }
                        is StockSearchResult.NetworkError -> {
                            if (!result.isCancelled) {
                                updatedStatuses[provider] = StockProviderStatus.Unavailable(
                                    safeSearchFailureMessage(result)
                                )
                                issueMessages[provider] = safeSearchFailureMessage(result)
                            }
                        }
                    }
                }

                val mergedItems = interleavePages(successfulPages)
                    .distinctBy { it.stableId }
                    .take(MAX_IN_MEMORY_ITEMS)

                val aggregateTotalHits = if (hitsMap.isEmpty()) null else hitsMap.values.sum()
                val canLoadMore = mergedItems.size < MAX_IN_MEMORY_ITEMS && nextFlags.values.any { it }

                val overallError = if (successfulPages.isEmpty() && issueMessages.isNotEmpty()) {
                    issueMessages.values.first()
                } else {
                    null
                }

                _uiState.update {
                    it.copy(
                        isLoading = false,
                        providerStatuses = updatedStatuses,
                        providerIssueMessages = issueMessages,
                        items = if (successfulPages.isNotEmpty()) mergedItems else emptyList(),
                        totalHits = aggregateTotalHits,
                        hasNextPage = canLoadMore,
                        currentPageByProvider = currentPages,
                        hasNextPageByProvider = nextFlags,
                        totalHitsByProvider = hitsMap,
                        errorMessage = overallError
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        errorMessage = "Unable to complete stock photo search. Please try again."
                    )
                }
            }
        }
    }

    fun onLoadMore() {
        val snapshot = _uiState.value
        val activeQuery = snapshot.submittedQuery ?: return
        if (snapshot.isLoading || snapshot.isLoadingMore || !snapshot.hasNextPage) return
        if (snapshot.items.size >= MAX_IN_MEMORY_ITEMS) {
            _uiState.update { it.copy(hasNextPage = false) }
            return
        }
        if (activeLoadMoreJob?.isActive == true) return

        val providersWithMore = resolveTargetProviders(snapshot.selectedProviderFilter)
            .filter { adapter -> snapshot.hasNextPageByProvider[adapter.provider] == true }
        if (providersWithMore.isEmpty()) {
            _uiState.update { it.copy(hasNextPage = false) }
            return
        }

        activeLoadMoreJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoadingMore = true,
                    paginationErrorMessage = null
                )
            }

            try {
                val results = coroutineScope {
                    providersWithMore.map { adapter ->
                        val nextPage = (snapshot.currentPageByProvider[adapter.provider] ?: 1) + 1
                        val perPage = DEFAULT_PER_PAGE.coerceAtMost(adapter.compliancePolicy.maxAllowedPerPage)
                        async {
                            adapter.provider to adapter.search(
                                StockImageSearchRequest(
                                    query = activeQuery,
                                    page = nextPage,
                                    perPage = perPage,
                                    orientation = snapshot.selectedOrientation,
                                    safeSearchOnly = snapshot.safeSearchOnly
                                )
                            )
                        }
                    }.awaitAll()
                }

                val currentState = _uiState.value
                val updatedStatuses = currentState.providerStatuses.toMutableMap()
                val updatedPages = currentState.currentPageByProvider.toMutableMap()
                val updatedNextFlags = currentState.hasNextPageByProvider.toMutableMap()
                val updatedIssues = currentState.providerIssueMessages.toMutableMap()
                val newPages = mutableListOf<StockImageSearchPage>()
                var paginationFailure: String? = null

                results.forEach { (provider, result) ->
                    when (result) {
                        is StockSearchResult.Success -> {
                            newPages.add(result.page)
                            updatedPages[provider] = result.page.page
                            updatedNextFlags[provider] = result.page.hasNextPage
                            updatedIssues.remove(provider)
                        }
                        is StockSearchResult.RateLimited -> {
                            val msg = safeSearchFailureMessage(result)
                            updatedStatuses[provider] = StockProviderStatus.RateLimited(
                                retryAfterSeconds = result.retryAfterSeconds,
                                reason = msg
                            )
                            updatedIssues[provider] = msg
                            paginationFailure = msg
                        }
                        is StockSearchResult.NotConfigured -> {
                            val msg = safeSearchFailureMessage(result)
                            updatedStatuses[provider] = StockProviderStatus.NotConfigured(msg)
                            updatedNextFlags[provider] = false
                            paginationFailure = msg
                        }
                        is StockSearchResult.Disabled -> {
                            val msg = safeSearchFailureMessage(result)
                            updatedStatuses[provider] = StockProviderStatus.Disabled(msg)
                            updatedNextFlags[provider] = false
                            paginationFailure = msg
                        }
                        is StockSearchResult.ValidationError -> {
                            val msg = safeSearchFailureMessage(result)
                            updatedNextFlags[provider] = false
                            paginationFailure = msg
                        }
                        is StockSearchResult.NetworkError -> {
                            if (!result.isCancelled) {
                                val msg = safeSearchFailureMessage(result)
                                updatedIssues[provider] = msg
                                paginationFailure = msg
                            }
                        }
                    }
                }

                val appended = (currentState.items + interleavePages(newPages))
                    .distinctBy { it.stableId }
                    .take(MAX_IN_MEMORY_ITEMS)

                val stillHasMore = appended.size < MAX_IN_MEMORY_ITEMS &&
                    updatedNextFlags.values.any { it }

                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        providerStatuses = updatedStatuses,
                        providerIssueMessages = updatedIssues,
                        items = appended,
                        currentPageByProvider = updatedPages,
                        hasNextPageByProvider = updatedNextFlags,
                        hasNextPage = stillHasMore,
                        paginationErrorMessage = if (newPages.isEmpty()) paginationFailure else null
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Throwable) {
                _uiState.update {
                    it.copy(
                        isLoadingMore = false,
                        paginationErrorMessage = "Unable to load more photos. Please retry."
                    )
                }
            }
        }
    }

    fun onOpenPreview(image: StockImage) {
        // Opening a preview NEVER triggers Unsplash download tracking or disk caching
        _uiState.update { it.copy(previewImage = image) }
    }

    fun onDismissPreview() {
        _uiState.update { it.copy(previewImage = null) }
    }

    fun onContinueToUseBackground(image: StockImage) {
        viewModelScope.launch {
            val providerAdapter = runCatching { providerRegistry.getProvider(image.provider) }.getOrNull()
            if (providerAdapter == null) {
                _uiState.update {
                    it.copy(errorMessage = "Provider ${image.provider.displayName} is unavailable.")
                }
                return@launch
            }

            when (val prep = providerAdapter.prepareDownload(
                StockImageDownloadRequest(
                    image = image,
                    preferredVariant = StockDownloadVariant.POSTER_OPTIMIZED
                )
            )) {
                is StockDownloadPreparationResult.Ready -> {
                    val handoff = StockImageSelectionHandoff(
                        stockImage = image,
                        resolvedDownloadUrl = prep.downloadUrl,
                        targetMaxEdgePx = prep.targetMaxEdgePx,
                        requiresDownloadTracking = prep.requiresDownloadTracking,
                        downloadTrackingEndpoint = prep.downloadTrackingEndpoint,
                        attributionText = prep.attributionText
                    )
                    handoffStore?.setPendingSelection(handoff)
                    _uiState.update {
                        it.copy(
                            previewImage = null,
                            selectedHandoff = handoff,
                            errorMessage = null
                        )
                    }
                    _selectionHandoffEvents.tryEmit(handoff)
                }
                is StockDownloadPreparationResult.ComplianceRejected -> {
                    _uiState.update {
                        it.copy(
                            previewImage = null,
                            errorMessage = StockUrlValidator.sanitizeLogMessage(prep.reason)
                        )
                    }
                }
                is StockDownloadPreparationResult.Disabled -> {
                    _uiState.update {
                        it.copy(
                            previewImage = null,
                            errorMessage = "${image.provider.displayName} is currently disabled."
                        )
                    }
                }
                is StockDownloadPreparationResult.NotConfigured -> {
                    _uiState.update {
                        it.copy(
                            previewImage = null,
                            errorMessage = "${image.provider.displayName} requires API configuration before using this background."
                        )
                    }
                }
            }
        }
    }

    fun onDismissError() {
        _uiState.update {
            it.copy(
                errorMessage = null,
                paginationErrorMessage = null
            )
        }
    }

    private fun resolveTargetProviders(filter: StockProviderFilter): List<StockBackgroundProvider> {
        val specific = filter.provider
        return if (specific == null) {
            providerRegistry.allProviders()
        } else {
            listOfNotNull(runCatching { providerRegistry.getProvider(specific) }.getOrNull())
        }
    }

    private fun interleavePages(pages: List<StockImageSearchPage>): List<StockImage> {
        if (pages.isEmpty()) return emptyList()
        if (pages.size == 1) return pages.first().items

        val maxItems = pages.maxOf { it.items.size }
        val result = ArrayList<StockImage>(pages.sumOf { it.items.size })
        for (i in 0 until maxItems) {
            for (page in pages) {
                page.items.getOrNull(i)?.let { result.add(it) }
            }
        }
        return result
    }

    private fun safeStatusSummary(
        provider: StockImageProvider,
        status: StockProviderStatus
    ): String = when (status) {
        StockProviderStatus.Available -> "${provider.displayName} is ready."
        is StockProviderStatus.NotConfigured -> "${provider.displayName} is not configured."
        is StockProviderStatus.Disabled -> "${provider.displayName} is disabled."
        is StockProviderStatus.RateLimited -> {
            val waitPart = status.retryAfterSeconds?.let { " Retry in ${it}s." }.orEmpty()
            "${provider.displayName} rate limit reached.$waitPart"
        }
        is StockProviderStatus.Unavailable -> "${provider.displayName} network error."
    }

    private fun safeSearchFailureMessage(result: StockSearchResult): String = when (result) {
        is StockSearchResult.NotConfigured ->
            "${result.provider.displayName} is not configured in this build."
        is StockSearchResult.Disabled ->
            "${result.provider.displayName} is currently disabled."
        is StockSearchResult.RateLimited -> {
            val waitPart = result.retryAfterSeconds?.let { " Please retry in ${it}s." }.orEmpty()
            "${result.provider.displayName} rate limit reached.$waitPart"
        }
        is StockSearchResult.ValidationError ->
            StockUrlValidator.sanitizeLogMessage(result.reason)
        is StockSearchResult.NetworkError -> {
            val codePart = result.httpStatusCode?.let { " (HTTP $it)" }.orEmpty()
            "${result.provider.displayName} is temporarily unavailable$codePart. Check your connection and retry."
        }
        is StockSearchResult.Success -> ""
    }

    class Factory(
        private val providerRegistry: StockBackgroundProviderRegistry,
        private val handoffStore: StockSelectionHandoffStore? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return StockBrowserViewModel(
                providerRegistry = providerRegistry,
                handoffStore = handoffStore
            ) as T
        }
    }

    companion object {
        const val DEFAULT_PER_PAGE = 20
        const val MAX_IN_MEMORY_ITEMS = 120
    }
}
