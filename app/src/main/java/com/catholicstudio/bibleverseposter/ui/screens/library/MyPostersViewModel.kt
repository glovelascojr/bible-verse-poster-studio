package com.catholicstudio.bibleverseposter.ui.screens.library

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterSortOption
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.UiErrorSanitizer
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class MyPostersViewModel(
    private val posterRepository: PosterRepository,
    private val computeDispatcher: CoroutineDispatcher? = null
) : ViewModel() {

    private val searchQuery = MutableStateFlow("")
    private val favoritesOnly = MutableStateFlow(false)
    private val sortOption = MutableStateFlow(PosterSortOption.RECENTLY_MODIFIED)
    private val dialogState = MutableStateFlow(LibraryDialogState())

    private data class FilteredPostersSnapshot(
        val totalCount: Int = 0,
        val searchQuery: String = "",
        val favoritesOnly: Boolean = false,
        val sortOption: PosterSortOption = PosterSortOption.RECENTLY_MODIFIED,
        val visiblePosters: List<PosterDraftSummary> = emptyList()
    )

    private val filteredSortedFlow = combine(
        posterRepository.observeRecentPosters(),
        searchQuery,
        favoritesOnly,
        sortOption
    ) { posters, query, onlyFavs, sort ->
        val trimmed = query.trim()
        val filtered = posters.filter { item ->
            val matchesFav = !onlyFavs || item.isFavorite
            val matchesQuery = trimmed.isEmpty() ||
                item.title.contains(trimmed, ignoreCase = true) ||
                item.reference.contains(trimmed, ignoreCase = true) ||
                item.versePreview.contains(trimmed, ignoreCase = true)
            matchesFav && matchesQuery
        }
        val sorted = when (sort) {
            PosterSortOption.RECENTLY_MODIFIED -> filtered.sortedWith(
                compareByDescending<PosterDraftSummary> { it.updatedAtEpochMs }
                    .thenByDescending { it.id }
            )
            PosterSortOption.CREATION_DATE -> filtered.sortedWith(
                compareByDescending<PosterDraftSummary> { it.createdAtEpochMs }
                    .thenByDescending { it.id }
            )
        }
        FilteredPostersSnapshot(
            totalCount = posters.size,
            searchQuery = query,
            favoritesOnly = onlyFavs,
            sortOption = sort,
            visiblePosters = sorted
        )
    }.let { flow ->
        computeDispatcher?.let { flow.flowOn(it) } ?: flow
    }

    val uiState: StateFlow<MyPostersUiState> = combine(
        filteredSortedFlow,
        dialogState
    ) { snapshot, dialogs ->
        MyPostersUiState(
            totalPosterCount = snapshot.totalCount,
            searchQuery = snapshot.searchQuery,
            favoritesOnly = snapshot.favoritesOnly,
            sortOption = snapshot.sortOption,
            visiblePosters = snapshot.visiblePosters,
            renameTarget = dialogs.renameTarget,
            renameInputText = dialogs.renameInputText,
            renameError = dialogs.renameError,
            deleteTarget = dialogs.deleteTarget,
            feedbackMessage = dialogs.feedbackMessage
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = MyPostersUiState()
    )

    fun onSearchQueryChanged(query: String) {
        searchQuery.value = query
    }

    fun onFavoritesFilterSelected(onlyFavorites: Boolean) {
        favoritesOnly.value = onlyFavorites
    }

    fun onSortOptionSelected(option: PosterSortOption) {
        sortOption.value = option
    }

    fun toggleFavorite(poster: PosterDraftSummary) {
        viewModelScope.launch {
            posterRepository.toggleFavorite(poster.id, !poster.isFavorite)
                .onFailure { err ->
                    dialogState.update {
                        it.copy(
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to update favorite status."
                            )
                        )
                    }
                }
        }
    }

    fun onRequestRename(poster: PosterDraftSummary) {
        dialogState.update {
            it.copy(
                renameTarget = poster,
                renameInputText = poster.title,
                renameError = null
            )
        }
    }

    fun onRenameInputChanged(text: String) {
        dialogState.update {
            it.copy(renameInputText = text, renameError = null)
        }
    }

    fun onDismissRename() {
        dialogState.update {
            it.copy(renameTarget = null, renameInputText = "", renameError = null)
        }
    }

    fun onConfirmRename() {
        val target = dialogState.value.renameTarget ?: return
        val trimmed = dialogState.value.renameInputText.trim()
        if (trimmed.isEmpty()) {
            dialogState.update { it.copy(renameError = "Poster title cannot be empty.") }
            return
        }
        viewModelScope.launch {
            posterRepository.renamePoster(target.id, trimmed)
                .onSuccess {
                    dialogState.update {
                        it.copy(
                            renameTarget = null,
                            renameInputText = "",
                            renameError = null,
                            feedbackMessage = "Renamed to \"$trimmed\""
                        )
                    }
                }
                .onFailure { err ->
                    dialogState.update {
                        it.copy(
                            renameError = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to rename poster."
                            )
                        )
                    }
                }
        }
    }

    fun duplicatePoster(poster: PosterDraftSummary) {
        viewModelScope.launch {
            posterRepository.duplicatePoster(poster.id)
                .onSuccess { copy ->
                    dialogState.update {
                        it.copy(feedbackMessage = "Duplicated as \"${copy.title}\"")
                    }
                }
                .onFailure { err ->
                    dialogState.update {
                        it.copy(
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to duplicate poster."
                            )
                        )
                    }
                }
        }
    }

    fun onRequestDelete(poster: PosterDraftSummary) {
        dialogState.update { it.copy(deleteTarget = poster) }
    }

    fun onDismissDelete() {
        dialogState.update { it.copy(deleteTarget = null) }
    }

    fun onConfirmDelete() {
        val target = dialogState.value.deleteTarget ?: return
        viewModelScope.launch {
            posterRepository.deletePoster(target.id)
                .onSuccess {
                    target.thumbnailPath?.let { BackgroundBitmapCache.evictByPathPrefix(it) }
                    dialogState.update {
                        it.copy(
                            deleteTarget = null,
                            feedbackMessage = "Deleted \"${target.title}\""
                        )
                    }
                }
                .onFailure { err ->
                    dialogState.update {
                        it.copy(
                            deleteTarget = null,
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to delete poster."
                            )
                        )
                    }
                }
        }
    }

    fun onDismissFeedback() {
        dialogState.update { it.copy(feedbackMessage = null) }
    }

    private data class LibraryDialogState(
        val renameTarget: PosterDraftSummary? = null,
        val renameInputText: String = "",
        val renameError: String? = null,
        val deleteTarget: PosterDraftSummary? = null,
        val feedbackMessage: String? = null
    )

    class Factory(
        private val posterRepository: PosterRepository,
        private val computeDispatcher: CoroutineDispatcher = Dispatchers.Default
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MyPostersViewModel(posterRepository, computeDispatcher) as T
        }
    }
}
