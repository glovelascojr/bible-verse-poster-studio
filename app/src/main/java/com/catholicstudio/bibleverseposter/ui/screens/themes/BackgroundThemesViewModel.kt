package com.catholicstudio.bibleverseposter.ui.screens.themes

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundUsageCheck
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class BackgroundThemesViewModel(
    private val backgroundRepository: BackgroundRepository,
    private val draftRepository: DraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val savedPosterId: Long? = null,
    private val posterRepository: PosterRepository? = null
) : ViewModel() {

    private val _savedPosterBackgroundAppliedEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val savedPosterBackgroundAppliedEvents: SharedFlow<Unit> =
        _savedPosterBackgroundAppliedEvents.asSharedFlow()

    private val filterState = MutableStateFlow(BackgroundFilter.ALL)
    private val searchQueryState = MutableStateFlow("")
    private val dialogAndFeedbackState = MutableStateFlow(DialogAndFeedbackState())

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

            combine(
                backgroundRepository.observeImportedBackgrounds(),
                activeSelectionFlow,
                filterState,
                searchQueryState,
                dialogAndFeedbackState
            ) { importedList, selectedBackgroundId, filter, query, transientState ->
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

                // Refresh previewItem reference if imported item was renamed
                val syncedPreview = transientState.previewItem?.let { currentPreview ->
                    if (currentPreview is PosterBackgroundItem.Imported) {
                        importedItems.firstOrNull { it.id == currentPreview.id }
                    } else {
                        currentPreview
                    }
                }

                BackgroundThemesUiState(
                    selectedFilter = filter,
                    searchQuery = query,
                    selectedBackgroundId = selectedBackgroundId,
                    totalAvailableCount = builtInItems.size + importedItems.size,
                    importedCount = importedItems.size,
                    visibleItems = filteredItems,
                    previewItem = syncedPreview,
                    renameTarget = transientState.renameTarget,
                    renameInputText = transientState.renameInputText,
                    deleteConfirmation = transientState.deleteConfirmation,
                    isImporting = transientState.isImporting,
                    feedback = transientState.feedback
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
                posterRepository.updatePosterDesign(
                    posterId = savedPosterId,
                    editorState = poster.editorState,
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
                                err.message ?: "Unable to update poster background."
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
                                err.message ?: "Unable to save selected background to draft."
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
                                err.message ?: "Unable to import the selected image."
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
                                err.message ?: "Unable to rename imported background."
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
                                err.message ?: "Unable to delete imported background."
                            )
                        )
                    }
                }
        }
    }

    fun onDismissFeedback() {
        dialogAndFeedbackState.update { it.copy(feedback = null) }
    }

    private data class DialogAndFeedbackState(
        val previewItem: PosterBackgroundItem? = null,
        val renameTarget: ImportedBackground? = null,
        val renameInputText: String = "",
        val deleteConfirmation: DeleteConfirmationState? = null,
        val isImporting: Boolean = false,
        val feedback: ThemesFeedback? = null
    )

    class Factory(
        private val backgroundRepository: BackgroundRepository,
        private val draftRepository: DraftRepository,
        private val preferencesRepository: PreferencesRepository,
        private val savedPosterId: Long? = null,
        private val posterRepository: PosterRepository? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackgroundThemesViewModel(
                backgroundRepository = backgroundRepository,
                draftRepository = draftRepository,
                preferencesRepository = preferencesRepository,
                savedPosterId = savedPosterId,
                posterRepository = posterRepository
            ) as T
        }
    }
}
