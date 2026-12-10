package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PosterDao {
    @Query("SELECT COUNT(*) FROM posters")
    fun observePosterCount(): Flow<Int>

    @Query("SELECT * FROM posters ORDER BY updatedAtEpochMs DESC")
    fun observeAllPosters(): Flow<List<PosterEntity>>

    @Query("SELECT * FROM posters WHERE id = :posterId LIMIT 1")
    fun observePosterById(posterId: Long): Flow<PosterEntity?>

    @Query("SELECT * FROM posters WHERE id = :posterId LIMIT 1")
    suspend fun getPosterById(posterId: Long): PosterEntity?

    @Query("SELECT * FROM posters")
    suspend fun getAllPostersOnce(): List<PosterEntity>

    @Query("SELECT COUNT(*) FROM posters WHERE backgroundKey = :backgroundId")
    suspend fun countPostersReferencingBackground(backgroundId: String): Int

    @Query("SELECT COUNT(*) FROM posters WHERE exportedImagePath = :path OR thumbnailPath = :path")
    suspend fun countPostersReferencingFile(path: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPoster(poster: PosterEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRestoredPosterAbort(poster: PosterEntity): Long

    @Query("UPDATE posters SET title = :newTitle, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :posterId")
    suspend fun updatePosterTitle(posterId: Long, newTitle: String, updatedAtEpochMs: Long)

    @Query("UPDATE posters SET isFavorite = :isFavorite, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :posterId")
    suspend fun updateFavorite(posterId: Long, isFavorite: Boolean, updatedAtEpochMs: Long)

    @Query("UPDATE posters SET editorStateJson = :editorStateJson, layoutPreset = :layoutPreset, aspectRatio = :aspectRatio, backgroundKey = :backgroundKey, backgroundType = :backgroundType, thumbnailPath = :thumbnailPath, exportedImagePath = NULL, updatedAtEpochMs = :updatedAtEpochMs WHERE id = :posterId")
    suspend fun updatePosterDesign(
        posterId: Long,
        editorStateJson: String,
        layoutPreset: String,
        aspectRatio: String,
        backgroundKey: String,
        backgroundType: String?,
        thumbnailPath: String?,
        updatedAtEpochMs: Long
    )

    @Query("UPDATE posters SET exportedImagePath = :exportedImagePath, exportedGalleryUri = :exportedGalleryUri, thumbnailPath = COALESCE(:thumbnailPath, thumbnailPath), updatedAtEpochMs = :updatedAtEpochMs WHERE id = :posterId")
    suspend fun updateExportMetadata(
        posterId: Long,
        exportedImagePath: String?,
        exportedGalleryUri: String?,
        thumbnailPath: String?,
        updatedAtEpochMs: Long
    )

    @Query("DELETE FROM posters WHERE id = :posterId")
    suspend fun deletePosterById(posterId: Long)
}
