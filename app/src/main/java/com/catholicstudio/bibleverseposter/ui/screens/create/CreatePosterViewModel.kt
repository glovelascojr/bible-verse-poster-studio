package com.catholicstudio.bibleverseposter.ui.screens.create

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.resolvePosterBackground
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class CreatePosterViewModel(
    private val draftRepository: DraftRepository,
    private val preferencesRepository: PreferencesRepository,
    private val backgroundRepository: BackgroundRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CreatePosterUiState())
    val uiState: StateFlow<CreatePosterUiState> = _uiState.asStateFlow()

    private val _navigateToPreviewEvents = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val navigateToPreviewEvents: SharedFlow<String> = _navigateToPreviewEvents.asSharedFlow()

    private var autoSaveJob: Job? = null
    private var defaultLanguageCache: String = "English"

    init {
        viewModelScope.launch {
            defaultLanguageCache = runCatching {
                preferencesRepository.observePreferences().first().defaultLanguage
            }.getOrDefault("English").let { lang ->
                if (lang in PosterDraft.SUPPORTED_LANGUAGES) lang else "English"
            }

            val restoredResult = draftRepository.getActiveDraft()
            restoredResult
                .onSuccess { restoredDraft ->
                    if (restoredDraft != null) {
                        val resolvedBg = resolvePosterBackground(
                            backgroundRepository = backgroundRepository,
                            backgroundId = restoredDraft.selectedBackgroundId,
                            backgroundType = restoredDraft.selectedBackgroundType,
                            editorState = restoredDraft.editorState
                        )
                        _uiState.update { current ->
                            // Only overwrite text if user hasn't already started typing during init
                            if (!current.hasAnyContent) {
                                current.copy(
                                    draft = restoredDraft,
                                    selectedBackground = resolvedBg,
                                    syncStatus = DraftSyncStatus.RESTORED,
                                    errorMessage = null
                                )
                            } else {
                                current.copy(
                                    draft = current.draft.copy(
                                        selectedBackgroundId = restoredDraft.selectedBackgroundId,
                                        selectedBackgroundType = restoredDraft.selectedBackgroundType
                                    ),
                                    selectedBackground = resolvedBg
                                )
                            }
                        }
                    } else {
                        _uiState.update { current ->
                            if (!current.hasAnyContent) {
                                current.copy(
                                    draft = current.draft.copy(language = defaultLanguageCache),
                                    syncStatus = DraftSyncStatus.READY
                                )
                            } else {
                                current
                            }
                        }
                    }
                }
                .onFailure {
                    _uiState.update { current ->
                        current.copy(
                            draft = current.draft.copy(language = defaultLanguageCache),
                            syncStatus = DraftSyncStatus.ERROR,
                            errorMessage = "db_error"
                        )
                    }
                }
        }

        // Keep selected background in sync if changed from Background Themes or deleted/renamed
        viewModelScope.launch {
            combine(
                draftRepository.observeActiveDraft(),
                backgroundRepository.observeImportedBackgrounds()
            ) { activeDraft, _ ->
                activeDraft
            }.collect { activeDraft ->
                val currentDraft = _uiState.value.draft
                val nextBgId = if (activeDraft != null && activeDraft.id == currentDraft.id) {
                    activeDraft.selectedBackgroundId
                } else if (activeDraft != null && !currentDraft.hasAnyContent()) {
                    activeDraft.selectedBackgroundId
                } else if (activeDraft == null && !currentDraft.hasAnyContent()) {
                    null
                } else {
                    currentDraft.selectedBackgroundId
                }
                val nextBgType = if (activeDraft != null && activeDraft.id == currentDraft.id) {
                    activeDraft.selectedBackgroundType
                } else if (activeDraft != null && !currentDraft.hasAnyContent()) {
                    activeDraft.selectedBackgroundType
                } else if (activeDraft == null && !currentDraft.hasAnyContent()) {
                    null
                } else {
                    currentDraft.selectedBackgroundType
                }

                val nextEditorState = if (activeDraft != null && activeDraft.id == currentDraft.id) {
                    activeDraft.editorState
                } else if (activeDraft != null && !currentDraft.hasAnyContent()) {
                    activeDraft.editorState
                } else {
                    currentDraft.editorState
                }

                val resolvedBg = resolvePosterBackground(
                    backgroundRepository = backgroundRepository,
                    backgroundId = nextBgId,
                    backgroundType = nextBgType,
                    editorState = nextEditorState
                )
                _uiState.update { current ->
                    current.copy(
                        draft = current.draft.copy(
                            selectedBackgroundId = nextBgId,
                            selectedBackgroundType = nextBgType,
                            editorState = nextEditorState
                        ),
                        selectedBackground = resolvedBg
                    )
                }
            }
        }
    }

    fun onVerseChanged(exactValue: String) {
        updateDraft(clearVerseError = true) { it.copy(verseText = exactValue) }
    }

    fun onReferenceChanged(value: String) {
        updateDraft(clearReferenceError = true) { it.copy(reference = value) }
    }

    fun onLanguageSelected(language: String) {
        updateDraft { it.copy(language = language) }
    }

    fun onReflectionChanged(value: String) {
        updateDraft { it.copy(reflection = value) }
    }

    fun onSignatureChanged(value: String) {
        updateDraft { it.copy(signature = value) }
    }

    fun onClearRequested() {
        if (_uiState.value.hasAnyContent) {
            _uiState.update { it.copy(showClearConfirmDialog = true) }
        } else {
            performClearDraft()
        }
    }

    fun onDismissClearDialog() {
        _uiState.update { it.copy(showClearConfirmDialog = false) }
    }

    fun onConfirmClear() {
        _uiState.update { it.copy(showClearConfirmDialog = false) }
        performClearDraft()
    }

    fun onStartNewDraftRequested() {
        if (_uiState.value.hasAnyContent) {
            _uiState.update { it.copy(showNewDraftConfirmDialog = true) }
        } else {
            performStartNewDraft()
        }
    }

    fun onDismissNewDraftDialog() {
        _uiState.update { it.copy(showNewDraftConfirmDialog = false) }
    }

    fun onConfirmStartNewDraft() {
        _uiState.update { it.copy(showNewDraftConfirmDialog = false) }
        performStartNewDraft()
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    fun onContinueClicked() {
        val current = _uiState.value
        val missingVerse = current.draft.verseText.isBlank()
        val missingReference = current.draft.reference.isBlank()
        if (missingVerse || missingReference) {
            _uiState.update {
                it.copy(
                    verseError = missingVerse,
                    referenceError = missingReference
                )
            }
            return
        }

        autoSaveJob?.cancel()
        viewModelScope.launch {
            _uiState.update { it.copy(isContinuing = true, syncStatus = DraftSyncStatus.SAVING) }
            val result = draftRepository.saveDraft(current.draft)
            result
                .onSuccess { savedDraft ->
                    _uiState.update {
                        it.copy(
                            draft = savedDraft,
                            syncStatus = DraftSyncStatus.SAVED,
                            isContinuing = false,
                            errorMessage = null
                        )
                    }
                    _navigateToPreviewEvents.emit(savedDraft.id)
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            syncStatus = DraftSyncStatus.ERROR,
                            isContinuing = false,
                            errorMessage = "db_error"
                        )
                    }
                }
        }
    }

    private fun updateDraft(
        clearVerseError: Boolean = false,
        clearReferenceError: Boolean = false,
        transform: (PosterDraft) -> PosterDraft
    ) {
        val now = System.currentTimeMillis()
        _uiState.update { current ->
            val updated = transform(current.draft).copy(updatedAtEpochMs = now)
            current.copy(
                draft = updated,
                verseError = if (clearVerseError) false else current.verseError,
                referenceError = if (clearReferenceError) false else current.referenceError,
                syncStatus = DraftSyncStatus.SAVING,
                errorMessage = null
            )
        }
        scheduleAutoSave()
    }

    private fun scheduleAutoSave() {
        autoSaveJob?.cancel()
        autoSaveJob = viewModelScope.launch {
            delay(250L)
            val snapshot = _uiState.value.draft
            draftRepository.saveDraft(snapshot)
                .onSuccess { saved ->
                    _uiState.update { current ->
                        if (current.draft.id == saved.id) {
                            current.copy(
                                draft = current.draft.copy(updatedAtEpochMs = saved.updatedAtEpochMs),
                                syncStatus = DraftSyncStatus.SAVED,
                                errorMessage = null
                            )
                        } else {
                            current
                        }
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            syncStatus = DraftSyncStatus.ERROR,
                            errorMessage = "db_error"
                        )
                    }
                }
        }
    }

    private fun performClearDraft() {
        autoSaveJob?.cancel()
        val currentDraftId = _uiState.value.draft.id
        viewModelScope.launch {
            draftRepository.clearDraft(currentDraftId)
                .onSuccess {
                    val fresh = PosterDraft(language = defaultLanguageCache)
                    _uiState.update {
                        CreatePosterUiState(
                            draft = fresh,
                            syncStatus = DraftSyncStatus.READY
                        )
                    }
                }
                .onFailure {
                    val fresh = PosterDraft(language = defaultLanguageCache)
                    _uiState.update {
                        CreatePosterUiState(
                            draft = fresh,
                            syncStatus = DraftSyncStatus.ERROR,
                            errorMessage = "db_error"
                        )
                    }
                }
        }
    }

    private fun performStartNewDraft() {
        autoSaveJob?.cancel()
        viewModelScope.launch {
            draftRepository.startNewDraft(defaultLanguageCache)
                .onSuccess { freshDraft ->
                    _uiState.update {
                        CreatePosterUiState(
                            draft = freshDraft,
                            syncStatus = DraftSyncStatus.READY
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            syncStatus = DraftSyncStatus.ERROR,
                            errorMessage = "db_error"
                        )
                    }
                }
        }
    }

    class Factory(
        private val draftRepository: DraftRepository,
        private val preferencesRepository: PreferencesRepository,
        private val backgroundRepository: BackgroundRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return CreatePosterViewModel(
                draftRepository = draftRepository,
                preferencesRepository = preferencesRepository,
                backgroundRepository = backgroundRepository
            ) as T
        }
    }
}
