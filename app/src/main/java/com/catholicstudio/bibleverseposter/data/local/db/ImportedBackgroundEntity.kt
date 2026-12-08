package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "imported_backgrounds")
data class ImportedBackgroundEntity(
    @PrimaryKey
    val id: String,
    val displayName: String,
    val category: String,
    val filePath: String,
    val thumbnailPath: String,
    val widthPx: Int,
    val heightPx: Int,
    val fileFormat: String,
    val importedAtEpochMs: Long,
    val attribution: String,
    val licenseInfo: String
)
