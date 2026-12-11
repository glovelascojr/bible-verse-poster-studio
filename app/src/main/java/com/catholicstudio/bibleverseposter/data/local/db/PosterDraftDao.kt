package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PosterDraftDao {
    @Query("SELECT * FROM poster_drafts WHERE isActive = 1 ORDER BY updatedAtEpochMs DESC LIMIT 1")
    fun observeActiveDraft(): Flow<PosterDraftEntity?>

    @Query("SELECT * FROM poster_drafts WHERE isActive = 1 ORDER BY updatedAtEpochMs DESC LIMIT 1")
    suspend fun getActiveDraft(): PosterDraftEntity?

    @Query("SELECT * FROM poster_drafts WHERE id = :draftId LIMIT 1")
    suspend fun getDraftById(draftId: String): PosterDraftEntity?

    @Query("SELECT * FROM poster_drafts ORDER BY isActive DESC, updatedAtEpochMs DESC")
    suspend fun getAllDraftsOnce(): List<PosterDraftEntity>

    @Query("SELECT COUNT(*) FROM poster_drafts")
    fun observeDraftCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM poster_drafts")
    suspend fun countDrafts(): Int

    @Query("SELECT COUNT(*) FROM poster_drafts WHERE selectedBackgroundId = :backgroundId")
    suspend fun countDraftsReferencingBackground(backgroundId: String): Int

    @Query(
        "UPDATE poster_drafts SET selectedBackgroundId = NULL, selectedBackgroundType = NULL " +
            "WHERE selectedBackgroundId = :backgroundId"
    )
    suspend fun clearBackgroundFromDrafts(backgroundId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertDraft(draft: PosterDraftEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRestoredDraftAbort(draft: PosterDraftEntity)

    @Query("UPDATE poster_drafts SET isActive = 0 WHERE isActive = 1")
    suspend fun deactivateActiveDrafts()

    @Query("DELETE FROM poster_drafts WHERE id = :draftId")
    suspend fun deleteDraftById(draftId: String)
}
