package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ImportedBackgroundDao {
    @Query("SELECT * FROM imported_backgrounds ORDER BY importedAtEpochMs DESC")
    fun observeAllImportedBackgrounds(): Flow<List<ImportedBackgroundEntity>>

    @Query("SELECT * FROM imported_backgrounds ORDER BY importedAtEpochMs DESC")
    suspend fun getAllImportedBackgroundsOnce(): List<ImportedBackgroundEntity>

    @Query("SELECT * FROM imported_backgrounds WHERE id = :id LIMIT 1")
    suspend fun getImportedBackgroundById(id: String): ImportedBackgroundEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertImportedBackground(entity: ImportedBackgroundEntity)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRestoredBackgroundAbort(entity: ImportedBackgroundEntity)

    @Query("UPDATE imported_backgrounds SET displayName = :newName WHERE id = :id")
    suspend fun renameImportedBackground(id: String, newName: String)

    @Query("DELETE FROM imported_backgrounds WHERE id = :id")
    suspend fun deleteImportedBackgroundById(id: String)
}
