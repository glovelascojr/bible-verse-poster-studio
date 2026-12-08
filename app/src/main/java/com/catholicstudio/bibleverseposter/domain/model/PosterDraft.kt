package com.catholicstudio.bibleverseposter.domain.model

import java.util.UUID

data class PosterDraft(
    val id: String = UUID.randomUUID().toString(),
    val verseText: String = "",
    val reference: String = "",
    val language: String = "English",
    val reflection: String = "",
    val signature: String = "",
    val selectedBackgroundId: String? = null,
    val selectedBackgroundType: BackgroundSourceType? = null,
    val editorState: PosterEditorState = PosterLayoutPresetDefinitions.createDefaultEditorState(),
    val createdAtEpochMs: Long = System.currentTimeMillis(),
    val updatedAtEpochMs: Long = System.currentTimeMillis()
) {
    fun hasAnyContent(): Boolean {
        return verseText.isNotEmpty() ||
            reference.isNotEmpty() ||
            reflection.isNotEmpty() ||
            signature.isNotEmpty()
    }

    companion object {
        val SUPPORTED_LANGUAGES = listOf("Tagalog", "English", "Latin", "Bikol", "Other")
    }
}
