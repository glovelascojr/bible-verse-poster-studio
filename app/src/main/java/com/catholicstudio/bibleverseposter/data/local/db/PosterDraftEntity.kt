package com.catholicstudio.bibleverseposter.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "poster_drafts")
data class PosterDraftEntity(
    @PrimaryKey
    val id: String,
    val verseText: String,
    val reference: String,
    val language: String,
    val reflection: String,
    val signature: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val isActive: Boolean = true,
    val selectedBackgroundId: String? = null,
    val selectedBackgroundType: String? = null,
    val editorStateJson: String = ""
)
