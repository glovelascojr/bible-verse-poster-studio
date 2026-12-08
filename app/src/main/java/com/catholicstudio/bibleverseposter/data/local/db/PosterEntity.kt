package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "posters")
data class PosterEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    val title: String,
    val verseText: String,
    val reference: String,
    val language: String,
    val reflection: String = "",
    val signature: String = "",
    val backgroundKey: String = "",
    val layoutPreset: String = "",
    val aspectRatio: String = "RATIO_4_5",
    val isFavorite: Boolean = false,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val backgroundType: String? = null,
    val editorStateJson: String = "",
    val exportedImagePath: String? = null,
    val exportedGalleryUri: String? = null,
    val thumbnailPath: String? = null,
    val sourceDraftId: String? = null
)
