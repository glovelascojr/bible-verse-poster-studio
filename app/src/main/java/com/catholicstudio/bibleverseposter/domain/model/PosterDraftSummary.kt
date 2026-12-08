package com.catholicstudio.bibleverseposter.domain.model

data class PosterDraftSummary(
    val id: Long,
    val title: String,
    val reference: String,
    val versePreview: String,
    val isFavorite: Boolean,
    val updatedAtEpochMs: Long,
    val createdAtEpochMs: Long = updatedAtEpochMs,
    val thumbnailPath: String? = null,
    val aspectRatioLabel: String = AspectRatioPreset.RATIO_4_5.shortLabel
)
