package com.catholicstudio.bibleverseposter.ui.screens.editor

import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.ui.components.ExportSheetState

enum class EditorControlTab(val label: String) {
    PRESETS("Presets"),
    TYPOGRAPHY("Text"),
    POSITION("Position"),
    EFFECTS("Effects"),
    DECOR("Decor"),
    BACKGROUND("Background"),
    FORMAT("Ratio")
}

enum class EditorSaveStatus {
    IDLE,
    SAVING,
    SAVED,
    ERROR
}

data class AutoDesignPreviewUiState(
    val isVisible: Boolean = false,
    val isGenerating: Boolean = false,
    val requestSignatureKey: String? = null,
    val generationResult: AutoDesignGenerationResult? = null,
    val selectedVariationType: AutoDesignVariationType? = null,
    val errorMessage: String? = null,
    val showApplyConfirmDialog: Boolean = false,
    val applyErrorMessage: String? = null,
    val isPreviewStale: Boolean = false
)

data class PosterEditorUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val editingSavedPosterId: Long? = null,
    val editingSavedPosterTitle: String? = null,
    val draft: PosterDraft? = null,
    val selectedBackground: PosterBackgroundItem? = null,
    val editorState: PosterEditorState = PosterEditorState(),
    val selectedBlockTarget: PosterTextBlockTarget = PosterTextBlockTarget.VERSE,
    val activeControlTab: EditorControlTab = EditorControlTab.PRESETS,
    val isDraggingOrResizing: Boolean = false,
    val snapVerticalCenter: Boolean = false,
    val snapHorizontalCenter: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val saveStatus: EditorSaveStatus = EditorSaveStatus.IDLE,
    val showResetPresetConfirmDialog: Boolean = false,
    val showSavePosterDialog: Boolean = false,
    val savePosterTitleInput: String = "",
    val savePosterError: String? = null,
    val isSavingToLibrary: Boolean = false,
    val lastSavedPosterId: Long? = null,
    val librarySaveBannerMessage: String? = null,
    val appliedAutoDesignBannerMessage: String? = null,
    val stockBackgroundAvailable: Boolean = true,
    val isReloadingStockBackground: Boolean = false,
    val stockReloadTrigger: Int = 0,
    val stockBackgroundStatusMessage: String? = null,
    val exportSheetState: ExportSheetState = ExportSheetState(),
    val autoDesignPreviewState: AutoDesignPreviewUiState = AutoDesignPreviewUiState(),
    val errorMessage: String? = null
) {
    val availableTextBlocks: List<PosterTextBlockTarget>
        get() {
            val currentDraft = draft ?: return listOf(PosterTextBlockTarget.VERSE)
            return buildList {
                add(PosterTextBlockTarget.VERSE)
                if (currentDraft.reference.isNotEmpty()) add(PosterTextBlockTarget.REFERENCE)
                if (currentDraft.reflection.isNotBlank()) add(PosterTextBlockTarget.REFLECTION)
                if (currentDraft.signature.isNotBlank()) add(PosterTextBlockTarget.SIGNATURE)
            }
        }
}
