package com.catholicstudio.bibleverseposter.ui.screens.create

import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft

enum class DraftSyncStatus {
    READY,
    RESTORED,
    SAVING,
    SAVED,
    ERROR
}

data class CreatePosterUiState(
    val draft: PosterDraft = PosterDraft(),
    val selectedBackground: PosterBackgroundItem? = null,
    val verseError: Boolean = false,
    val referenceError: Boolean = false,
    val syncStatus: DraftSyncStatus = DraftSyncStatus.READY,
    val errorMessage: String? = null,
    val showClearConfirmDialog: Boolean = false,
    val showNewDraftConfirmDialog: Boolean = false,
    val isContinuing: Boolean = false
) {
    val verseCharCount: Int get() = draft.verseText.length
    val hasAnyContent: Boolean get() = draft.hasAnyContent()

    companion object {
        val SUPPORTED_LANGUAGES: List<String> = PosterDraft.SUPPORTED_LANGUAGES
    }
}
