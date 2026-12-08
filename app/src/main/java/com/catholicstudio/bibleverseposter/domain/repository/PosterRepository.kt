package com.catholicstudio.bibleverseposter.domain.repository

import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import kotlinx.coroutines.flow.Flow

interface PosterRepository {
    fun observePosterCount(): Flow<Int>
    fun observeRecentPosters(): Flow<List<PosterDraftSummary>>
    fun observePosterById(posterId: Long): Flow<SavedPoster?>
    suspend fun getPosterById(posterId: Long): Result<SavedPoster?>
    suspend fun saveNewPosterFromDraft(
        draft: PosterDraft,
        title: String,
        editorStateOverride: PosterEditorState? = null
    ): Result<SavedPoster>

    suspend fun updatePosterDesign(
        posterId: Long,
        editorState: PosterEditorState,
        backgroundId: String?,
        backgroundType: BackgroundSourceType?
    ): Result<SavedPoster>

    suspend fun renamePoster(posterId: Long, newTitle: String): Result<Unit>
    suspend fun duplicatePoster(posterId: Long): Result<SavedPoster>
    suspend fun toggleFavorite(posterId: Long, isFavorite: Boolean): Result<Unit>
    suspend fun updateExportedImage(
        posterId: Long,
        managedPngPath: String,
        galleryUri: String?
    ): Result<SavedPoster>

    suspend fun deletePoster(posterId: Long): Result<Unit>
}
