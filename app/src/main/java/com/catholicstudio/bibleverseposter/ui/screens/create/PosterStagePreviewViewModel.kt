package com.catholicstudio.bibleverseposter.ui.screens.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.resolvePosterBackground
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class PosterStagePreviewUiState(
    val isLoading: Boolean = true,
    val draft: PosterDraft? = null,
    val selectedBackground: PosterBackgroundItem? = null,
    val notFound: Boolean = false
)

class PosterStagePreviewViewModel(
    private val draftId: String,
    private val draftRepository: DraftRepository,
    private val backgroundRepository: BackgroundRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosterStagePreviewUiState())
    val uiState: StateFlow<PosterStagePreviewUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            draftRepository.getDraftById(draftId)
                .onSuccess { loaded ->
                    val resolvedBg = if (loaded != null) {
                        resolvePosterBackground(
                            backgroundRepository = backgroundRepository,
                            backgroundId = loaded.selectedBackgroundId,
                            backgroundType = loaded.selectedBackgroundType,
                            editorState = loaded.editorState
                        )
                    } else {
                        null
                    }
                    _uiState.value = PosterStagePreviewUiState(
                        isLoading = false,
                        draft = loaded,
                        selectedBackground = resolvedBg,
                        notFound = loaded == null
                    )
                }
                .onFailure {
                    _uiState.value = PosterStagePreviewUiState(
                        isLoading = false,
                        draft = null,
                        selectedBackground = null,
                        notFound = true
                    )
                }
        }

        // Reflect live background changes if user hops to Themes and returns
        viewModelScope.launch {
            combine(
                draftRepository.observeActiveDraft(),
                backgroundRepository.observeImportedBackgrounds()
            ) { activeDraft, _ -> activeDraft }
                .collect { activeDraft ->
                    val current = _uiState.value
                    if (activeDraft != null && activeDraft.id == draftId) {
                        val resolvedBg = resolvePosterBackground(
                            backgroundRepository = backgroundRepository,
                            backgroundId = activeDraft.selectedBackgroundId,
                            backgroundType = activeDraft.selectedBackgroundType,
                            editorState = activeDraft.editorState
                        )
                        _uiState.value = current.copy(
                            isLoading = false,
                            draft = activeDraft,
                            selectedBackground = resolvedBg,
                            notFound = false
                        )
                    }
                }
        }
    }

    class Factory(
        private val draftId: String,
        private val draftRepository: DraftRepository,
        private val backgroundRepository: BackgroundRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PosterStagePreviewViewModel(
                draftId = draftId,
                draftRepository = draftRepository,
                backgroundRepository = backgroundRepository
            ) as T
        }
    }
}
