package com.catholicstudio.bibleverseposter.domain.model

import kotlin.math.roundToInt

data class ExportDimensions(
    val widthPx: Int,
    val heightPx: Int
) {
    val label: String
        get() = "$widthPx × $heightPx px"
}

enum class PosterSortOption(val label: String) {
    RECENTLY_MODIFIED("Recently Modified"),
    CREATION_DATE("Creation Date")
}

data class SavedPoster(
    val id: Long = 0L,
    val title: String,
    val verseText: String,
    val reference: String,
    val language: String,
    val reflection: String = "",
    val signature: String = "",
    val backgroundId: String? = null,
    val backgroundType: BackgroundSourceType? = null,
    val editorState: PosterEditorState = PosterLayoutPresetDefinitions.createDefaultEditorState(),
    val isFavorite: Boolean = false,
    val exportedImagePath: String? = null,
    val exportedGalleryUri: String? = null,
    val thumbnailPath: String? = null,
    val sourceDraftId: String? = null,
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun toEditableDraft(): PosterDraft {
        return PosterDraft(
            id = sourceDraftId ?: "saved_poster_$id",
            verseText = verseText,
            reference = reference,
            language = language,
            reflection = reflection,
            signature = signature,
            selectedBackgroundId = backgroundId,
            selectedBackgroundType = backgroundType,
            editorState = editorState,
            createdAtEpochMs = createdAtEpochMs,
            updatedAtEpochMs = updatedAtEpochMs
        )
    }

    companion object {
        private const val BASE_EXPORT_PX = 1080
        private const val WIDE_EXPORT_WIDTH_PX = 1920
        private const val TALL_EXPORT_HEIGHT_PX = 1920
        private const val MAX_CUSTOM_EDGE_PX = 2160
        private const val MIN_CUSTOM_EDGE_PX = 720

        fun resolveExportDimensions(editorState: PosterEditorState): ExportDimensions {
            return when (editorState.aspectRatio) {
                AspectRatioPreset.RATIO_4_5 -> ExportDimensions(1080, 1350)
                AspectRatioPreset.RATIO_1_1 -> ExportDimensions(1080, 1080)
                AspectRatioPreset.RATIO_9_16 -> ExportDimensions(1080, TALL_EXPORT_HEIGHT_PX)
                AspectRatioPreset.RATIO_16_9 -> ExportDimensions(WIDE_EXPORT_WIDTH_PX, 1080)
                AspectRatioPreset.CUSTOM -> {
                    val ratio = editorState.resolveAspectRatioValue()
                    if (ratio <= 1f) {
                        val height = (BASE_EXPORT_PX / ratio).roundToInt()
                            .coerceIn(MIN_CUSTOM_EDGE_PX, MAX_CUSTOM_EDGE_PX)
                        ExportDimensions(BASE_EXPORT_PX, height)
                    } else {
                        val width = (BASE_EXPORT_PX * ratio).roundToInt()
                            .coerceIn(MIN_CUSTOM_EDGE_PX, MAX_CUSTOM_EDGE_PX)
                        ExportDimensions(width, BASE_EXPORT_PX)
                    }
                }
            }
        }
    }
}
