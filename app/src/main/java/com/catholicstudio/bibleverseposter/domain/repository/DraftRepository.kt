package com.catholicstudio.bibleverseposter.domain.repository

import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import kotlinx.coroutines.flow.Flow

interface DraftRepository {
    fun observeActiveDraft(): Flow<PosterDraft?>
    suspend fun getActiveDraft(): Result<PosterDraft?>
    suspend fun getDraftById(draftId: String): Result<PosterDraft?>
    suspend fun saveDraft(draft: PosterDraft): Result<PosterDraft>
    suspend fun updateSelectedBackground(
        backgroundId: String,
        sourceType: BackgroundSourceType,
        defaultLanguage: String = "English"
    ): Result<PosterDraft>
    suspend fun applyStockBackground(
        metadata: StockPosterBackgroundMetadata,
        defaultLanguage: String = "English"
    ): Result<PosterDraft>
    suspend fun updateEditorState(
        draftId: String,
        editorState: PosterEditorState
    ): Result<PosterDraft>
    suspend fun startNewDraft(defaultLanguage: String): Result<PosterDraft>
    suspend fun clearDraft(draftId: String): Result<Unit>
}
