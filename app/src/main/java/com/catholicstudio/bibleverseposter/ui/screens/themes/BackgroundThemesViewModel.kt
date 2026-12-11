package com.catholicstudio.bibleverseposter.ui.screens.themes

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.domain.stock.StockProcessingResult
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.UiErrorSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class BackgroundThemesViewModel(
    private val backgroundRepository: BackgroundRepository,
    private val draftRepository: DraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val savedPosterId: Long? = null,
    private val posterRepository: PosterRepository? = null,
    private val stockImageProcessingService: StockImageProcessingService? = null,
    private val computeDispatcher: CoroutineDispatcher? = null
) : ViewModel() {

    private val _savedPosterBackgroundAppliedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val savedPosterBackgroundAppliedEvents: SharedFlow<Unit> =
        _savedPosterBackgroundAppliedEvents.asSharedFlow()

    private val _openEditorForDraftEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val openEditorForDraftEvents: SharedFlow<String> = _openEditorForDraftEvents.asSharedFlow()

    private val filterState = MutableStateFlow(BackgroundFilter.ALL)
    private val searchQueryState = MutableStateFlow("")
    private val dialogAndFeedbackState = MutableStateFlow(DialogAndFeedbackState())

    private var stockProcessingJob: Job? = null
    private var lastProcessedHandoffKey: String? = null

    private val builtInItems: List<PosterBackgroundItem.BuiltIn> =
        backgroundRepository.getBuiltInBackgrounds().map { PosterBackgroundItem.BuiltIn(it) }

    private val _uiState = MutableStateFlow(
        BackgroundThemesUiState(
            totalAvailableCount = builtInItems.size,
            visibleItems = builtInItems
        )
    )
    val uiState: StateFlow<BackgroundThemesUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val activeSelectionFlow = if (savedPosterId != null && posterRepository != null) {
                combine(
                    posterRepository.observePosterById(savedPosterId),
                    flowOf(Unit)
                ) { poster, _ -> poster?.backgroundId }
            } else {
                combine(
                    draftRepository.observeActiveDraft(),
                    flowOf(Unit)
                ) { draft, _ -> draft?.selectedBackgroundId }
            }

            val filteredThemesFlow = combine(
                backgroundRepository.observeImportedBackgrounds(),
                filterState,
                searchQueryState
            ) { importedList, filter, query ->
                val importedItems = importedList.map { PosterBackgroundItem.Imported(it) }
                val baseItems: List<PosterBackgroundItem> = when (filter) {
                    BackgroundFilter.ALL -> importedItems + builtInItems
                    BackgroundFilter.IMPORTED -> importedItems
                    else -> {
                        val category = filter.toBuiltInCategory()
                        builtInItems.filter { it.design.category == category }
                    }
                }

                val trimmedQuery = query.trim()
                val filteredItems = if (trimmedQuery.isEmpty()) {
                    baseItems
                } else {
                    baseItems.filter { item ->
                        item.displayName.contains(trimmedQuery, ignoreCase = true) ||
                            (item is PosterBackgroundItem.BuiltIn &&
                                item.design.description.contains(trimmedQuery, ignoreCase = true))
                    }
                }
                FilteredThemesSnapshot(
                    importedItems = importedItems,
                    filteredItems = filteredItems,
                    filter = filter,
                    query = query
                )
            }.let { flow ->
                computeDispatcher?.let { flow.flowOn(it) } ?: flow
            }

            combine(
                filteredThemesFlow,
                activeSelectionFlow,
                dialogAndFeedbackState
            ) { snapshot, selectedBackgroundId, transientState ->
                // Refresh previewItem reference if imported item was renamed
                val syncedPreview = transientState.previewItem?.let { currentPreview ->
                    if (currentPreview is PosterBackgroundItem.Imported) {
                        snapshot.importedItems.firstOrNull { it.id == currentPreview.id }
                    } else {
                        currentPreview
                    }
                }

                BackgroundThemesUiState(
                    selectedFilter = snapshot.filter,
                    searchQuery = snapshot.query,
                    selectedBackgroundId = selectedBackgroundId,
                    totalAvailableCount = builtInItems.size + snapshot.importedItems.size,
                    importedCount = snapshot.importedItems.size,
                    visibleItems = snapshot.filteredItems,
                    previewItem = syncedPreview,
                    renameTarget = transientState.renameTarget,
                    renameInputText = transientState.renameInputText,
                    deleteConfirmation = transientState.deleteConfirmation,
                    isImporting = transientState.isImporting,
                    feedback = transientState.feedback,
                    stockProcessing = transientState.stockProcessing
                )
            }.collect { newState ->
                _uiState.value = newState
            }
        }
    }

    fun onFilterSelected(filter: BackgroundFilter) {
        filterState.value = filter
    }

    fun onSearchQueryChanged(query: String) {
        searchQueryState.value = query
    }

    fun onPreviewItem(item: PosterBackgroundItem) {
        dialogAndFeedbackState.update { it.copy(previewItem = item) }
    }

    fun onDismissPreview() {
        dialogAndFeedbackState.update { it.copy(previewItem = null) }
    }

    fun onProcessStockHandoff(
        handoff: StockImageSelectionHandoff,
        onClearPending: () -> Unit
    ) {
        val processor = stockImageProcessingService ?: return
        val handoffKey = "${handoff.selectionActionId}|${handoff.stockImage.stableId}|${handoff.selectedAtEpochMs}"
        val currentProcessing = dialogAndFeedbackState.value.stockProcessing
        if (currentProcessing is StockProcessingUiState.Processing &&
            currentProcessing.handoff == handoff
        ) {
            return
        }
        if (lastProcessedHandoffKey == handoffKey) {
            return
        }
        lastProcessedHandoffKey = handoffKey
        launchStockProcessing(handoff = handoff, onClearPending = onClearPending, processor = processor)
    }

    fun onRetryStockHandoff(onClearPending: () -> Unit) {
        val processor = stockImageProcessingService ?: return
        val errorState = dialogAndFeedbackState.value.stockProcessing as? StockProcessingUiState.Error ?: return
        launchStockProcessing(
            handoff = errorState.handoff,
            onClearPending = onClearPending,
            processor = processor
        )
    }

    fun onCancelStockHandoff(onClearPending: () -> Unit) {
        stockProcessingJob?.cancel()
        stockProcessingJob = null
        lastProcessedHandoffKey = null
        onClearPending()
        dialogAndFeedbackState.update {
            it.copy(stockProcessing = StockProcessingUiState.Idle)
        }
    }

    private fun launchStockProcessing(
        handoff: StockImageSelectionHandoff,
        onClearPending: () -> Unit,
        processor: StockImageProcessingService
    ) {
        stockProcessingJob?.cancel()
        dialogAndFeedbackState.update {
            it.copy(
                stockProcessing = StockProcessingUiState.Processing(handoff),
                feedback = null
            )
        }
        stockProcessingJob = viewModelScope.launch {
            try {
                when (val result = processor.processConfirmedSelection(handoff)) {
                    is StockProcessingResult.Success -> {
                        if (savedPosterId != null && posterRepository != null) {
                            val poster = posterRepository.getPosterById(savedPosterId).getOrNull()
                            if (poster == null) {
                                dialogAndFeedbackState.update {
                                    it.copy(
                                        stockProcessing = StockProcessingUiState.Error(
                                            handoff = handoff,
                                            title = "Poster Unavailable",
                                            message = "Saved poster could not be loaded to apply this stock background."
                                        )
                                    )
                                }
                                return@launch
                            }
                            posterRepository.updatePosterDesign(
                                posterId = savedPosterId,
                                editorState = poster.editorState.copy(stockBackground = result.metadata),
                                backgroundId = result.metadata.stableId,
                                backgroundType = BackgroundSourceType.STOCK
                            ).onSuccess {
                                onClearPending()
                                dialogAndFeedbackState.update {
                                    it.copy(
                                        stockProcessing = StockProcessingUiState.Idle,
                                        previewItem = null,
                                        feedback = ThemesFeedback.BackgroundSelected(result.backgroundItem.displayName)
                                    )
                                }
                                _savedPosterBackgroundAppliedEvents.tryEmit(Unit)
                            }.onFailure { err ->
                                dialogAndFeedbackState.update {
                                    it.copy(
                                        stockProcessing = StockProcessingUiState.Error(
                                            handoff = handoff,
                                            title = "Unable to Apply Background",
                                            message = UiErrorSanitizer.sanitize(
                                                err.message,
                                                "Unable to update poster background."
                                            )
                                        )
                                    )
                                }
                            }
                        } else {
                            val defaultLanguage = runCatching {
                                preferencesRepository.observePreferences().first().defaultLanguage
                            }.getOrDefault("English")
                            draftRepository.applyStockBackground(
                                metadata = result.metadata,
                                defaultLanguage = defaultLanguage
                            ).onSuccess { updatedDraft ->
                                onClearPending()
                                dialogAndFeedbackState.update {
                                    it.copy(
                                        stockProcessing = StockProcessingUiState.Idle,
                                        previewItem = null,
                                        feedback = ThemesFeedback.BackgroundSelected(result.backgroundItem.displayName)
                                    )
                                }
                                _openEditorForDraftEvents.tryEmit(updatedDraft.id)
                            }.onFailure { err ->
                                dialogAndFeedbackState.update {
                                    it.copy(
                                        stockProcessing = StockProcessingUiState.Error(
                                            handoff = handoff,
                                            title = "Unable to Save Draft",
                                            message = UiErrorSanitizer.sanitize(
                                                err.message,
                                                "Unable to apply selected stock background to draft."
                                            )
                                        )
                                    )
                                }
                            }
                        }
                    }
                    is StockProcessingResult.Failure -> {
                        if (result.isCancelled) {
                            onClearPending()
                            dialogAndFeedbackState.update {
                                it.copy(stockProcessing = StockProcessingUiState.Idle)
                            }
                        } else {
                            dialogAndFeedbackState.update {
                                it.copy(
                                    stockProcessing = StockProcessingUiState.Error(
                                        handoff = handoff,
                                        title = result.title,
                                        message = result.message,
                                        isTrackingFailure = result.isTrackingFailure
                                    )
                                )
                            }
                        }
                    }
                }
            } catch (_: CancellationException) {
                dialogAndFeedbackState.update {
                    it.copy(stockProcessing = StockProcessingUiState.Idle)
                }
            }
        }
    }

    fun onSelectBackground(item: PosterBackgroundItem) {
        viewModelScope.launch {
            if (savedPosterId != null && posterRepository != null) {
                val poster = posterRepository.getPosterById(savedPosterId).getOrNull()
                if (poster == null) {
                    dialogAndFeedbackState.update {
                        it.copy(
                            feedback = ThemesFeedback.Error("Saved poster could not be loaded.")
                        )
                    }
                    return@launch
                }
                val nextEditorState = if (item.sourceType == BackgroundSourceType.STOCK &&
                    item is PosterBackgroundItem.Stock
                ) {
                    poster.editorState.copy(stockBackground = item.metadata)
                } else {
                    poster.editorState.copy(stockBackground = null)
                }
                posterRepository.updatePosterDesign(
                    posterId = savedPosterId,
                    editorState = nextEditorState,
                    backgroundId = item.id,
                    backgroundType = item.sourceType
                ).onSuccess {
                    dialogAndFeedbackState.update {
                        it.copy(
                            previewItem = null,
                            feedback = ThemesFeedback.BackgroundSelected(item.displayName)
                        )
                    }
                    _savedPosterBackgroundAppliedEvents.tryEmit(Unit)
                }.onFailure { err ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            feedback = ThemesFeedback.Error(
                                UiErrorSanitizer.sanitize(
                                    err.message,
                                    "Unable to update poster background."
                                )
                            )
                        )
                    }
                }
            } else {
                val defaultLanguage = runCatching {
                    preferencesRepository.observePreferences().first().defaultLanguage
                }.getOrDefault("English")

                draftRepository.updateSelectedBackground(
                    backgroundId = item.id,
                    sourceType = item.sourceType,
                    defaultLanguage = defaultLanguage
                ).onSuccess {
                    dialogAndFeedbackState.update {
                        it.copy(
                            previewItem = null,
                            feedback = ThemesFeedback.BackgroundSelected(item.displayName)
                        )
                    }
                }.onFailure { err ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            feedback = ThemesFeedback.Error(
                                UiErrorSanitizer.sanitize(
                                    err.message,
                                    "Unable to save selected background to draft."
                                )
                            )
                        )
                    }
                }
            }
        }
    }

    fun onImportUriSelected(uri: Uri) {
        viewModelScope.launch {
            dialogAndFeedbackState.update { it.copy(isImporting = true, feedback = null) }
            backgroundRepository.importFromGalleryUri(uri)
                .onSuccess { imported ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            isImporting = false,
                            feedback = ThemesFeedback.ImportSucceeded(imported.displayName)
                        )
                    }
                }
                .onFailure { err ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            isImporting = false,
                            feedback = ThemesFeedback.Error(
                                UiErrorSanitizer.sanitize(
                                    err.message,
                                    "Unable to import the selected image."
                                )
                            )
                        )
                    }
                }
        }
    }

    fun onRequestRename(imported: ImportedBackground) {
        dialogAndFeedbackState.update {
            it.copy(
                renameTarget = imported,
                renameInputText = imported.displayName
            )
        }
    }

    fun onRenameInputChanged(newName: String) {
        dialogAndFeedbackState.update { it.copy(renameInputText = newName) }
    }

    fun onDismissRename() {
        dialogAndFeedbackState.update { it.copy(renameTarget = null, renameInputText = "") }
    }

    fun onConfirmRename() {
        val target = dialogAndFeedbackState.value.renameTarget ?: return
        val newName = dialogAndFeedbackState.value.renameInputText.trim()
        if (newName.isEmpty()) return

        viewModelScope.launch {
            backgroundRepository.renameImportedBackground(target.id, newName)
                .onSuccess {
                    dialogAndFeedbackState.update {
                        it.copy(renameTarget = null, renameInputText = "")
                    }
                }
                .onFailure { err ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            renameTarget = null,
                            renameInputText = "",
                            feedback = ThemesFeedback.Error(
                                UiErrorSanitizer.sanitize(
                                    err.message,
                                    "Unable to rename imported background."
                                )
                            )
                        )
                    }
                }
        }
    }

    fun onRequestDelete(imported: ImportedBackground) {
        viewModelScope.launch {
            val usage = backgroundRepository.checkImportedBackgroundUsage(imported.id)
                .getOrDefault(BackgroundUsageCheck(draftCount = 0, savedPosterCount = 0))
            dialogAndFeedbackState.update {
                it.copy(
                    deleteConfirmation = DeleteConfirmationState(
                        imported = imported,
                        usageCheck = usage
                    )
                )
            }
        }
    }

    fun onDismissDelete() {
        dialogAndFeedbackState.update { it.copy(deleteConfirmation = null) }
    }

    fun onConfirmDelete() {
        val target = dialogAndFeedbackState.value.deleteConfirmation?.imported ?: return
        viewModelScope.launch {
            backgroundRepository.deleteImportedBackground(target.id)
                .onSuccess {
                    BackgroundBitmapCache.evictByPathPrefix(target.filePath)
                    BackgroundBitmapCache.evictByPathPrefix(target.thumbnailPath)
                    dialogAndFeedbackState.update {
                        it.copy(
                            deleteConfirmation = null,
                            previewItem = if (it.previewItem?.id == target.id) null else it.previewItem
                        )
                    }
                }
                .onFailure { err ->
                    dialogAndFeedbackState.update {
                        it.copy(
                            deleteConfirmation = null,
                            feedback = ThemesFeedback.Error(
                                UiErrorSanitizer.sanitize(
                                    err.message,
                                    "Unable to delete imported background."
                                )
                            )
                        )
                    }
                }
        }
    }

    fun onDismissFeedback() {
        dialogAndFeedbackState.update { it.copy(feedback = null) }
    }

    override fun onCleared() {
        super.onCleared()
        stockProcessingJob?.cancel()
    }

    private data class FilteredThemesSnapshot(
        val importedItems: List<PosterBackgroundItem.Imported>,
        val filteredItems: List<PosterBackgroundItem>,
        val filter: BackgroundFilter,
        val query: String
    )

    private data class DialogAndFeedbackState(
        val previewItem: PosterBackgroundItem? = null,
        val renameTarget: ImportedBackground? = null,
        val renameInputText: String = "",
        val deleteConfirmation: DeleteConfirmationState? = null,
        val isImporting: Boolean = false,
        val feedback: ThemesFeedback? = null,
        val stockProcessing: StockProcessingUiState = StockProcessingUiState.Idle
    )

    class Factory(
        private val backgroundRepository: BackgroundRepository,
        private val draftRepository: DraftRepository,
        private val preferencesRepository: PreferencesRepository,
        private val savedPosterId: Long? = null,
        private val posterRepository: PosterRepository? = null,
        private val stockImageProcessingService: StockImageProcessingService? = null,
        private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackgroundThemesViewModel(
                backgroundRepository = backgroundRepository,
                draftRepository = draftRepository,
                preferencesRepository = preferencesRepository,
                savedPosterId = savedPosterId,
                posterRepository = posterRepository,
                stockImageProcessingService = stockImageProcessingService,
                computeDispatcher = computeDispatcher
            ) as T
        }
    }
}
