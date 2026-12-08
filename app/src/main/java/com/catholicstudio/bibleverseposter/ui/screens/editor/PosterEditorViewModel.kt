package com.catholicstudio.bibleverseposter.ui.screens.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.data.local.export.PicturesExportOutcome
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.ui.components.ExportSheetState
import com.catholicstudio.bibleverseposter.ui.components.PosterGeometryCalculator
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

class PosterEditorViewModel(
    private val draftId: String,
    private val savedPosterId: Long? = null,
    private val draftRepository: DraftRepository,
    private val posterRepository: PosterRepository,
    private val backgroundRepository: BackgroundRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageManager: PosterStorageManager? = null,
    private val shareHelper: PosterShareHelper? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosterEditorUiState())
    val uiState: StateFlow<PosterEditorUiState> = _uiState.asStateFlow()

    private val historyManager = EditorHistoryManager()
    private var saveJob: Job? = null
    private var isContinuousGestureActive = false
    private var pendingDocumentFile: File? = null

    init {
        viewModelScope.launch {
            if (savedPosterId != null) {
                val loadedPoster = posterRepository.getPosterById(savedPosterId).getOrNull()
                if (loadedPoster == null) {
                    _uiState.update { it.copy(isLoading = false, notFound = true) }
                    return@launch
                }
                val backgroundItem = backgroundRepository.findBackgroundById(loadedPoster.backgroundId)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        notFound = false,
                        editingSavedPosterId = loadedPoster.id,
                        editingSavedPosterTitle = loadedPoster.title,
                        draft = loadedPoster.toEditableDraft(),
                        selectedBackground = backgroundItem,
                        editorState = loadedPoster.editorState,
                        canUndo = historyManager.canUndo,
                        canRedo = historyManager.canRedo,
                        saveStatus = EditorSaveStatus.SAVED
                    )
                }
            } else {
                val loadedDraft = draftRepository.getDraftById(draftId).getOrNull()
                    ?: draftRepository.getActiveDraft().getOrNull()?.takeIf { it.id == draftId }

                if (loadedDraft == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            notFound = true
                        )
                    }
                    return@launch
                }

                val prefs = runCatching {
                    preferencesRepository.observePreferences().first()
                }.getOrNull()

                // Respect existing persisted draft aspect ratio, or align fresh default with Settings preference
                val initialEditorState =
                    if (loadedDraft.editorState == PosterLayoutPresetDefinitions.createDefaultEditorState() &&
                        prefs != null &&
                        prefs.defaultAspectRatio != loadedDraft.editorState.aspectRatio
                    ) {
                        loadedDraft.editorState.copy(aspectRatio = prefs.defaultAspectRatio)
                    } else {
                        loadedDraft.editorState
                    }

                val backgroundItem = backgroundRepository.findBackgroundById(loadedDraft.selectedBackgroundId)
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        notFound = false,
                        draft = loadedDraft,
                        selectedBackground = backgroundItem,
                        editorState = initialEditorState,
                        canUndo = historyManager.canUndo,
                        canRedo = historyManager.canRedo,
                        saveStatus = EditorSaveStatus.SAVED
                    )
                }
            }
        }

        // Sync background selection if changed in BackgroundThemesScreen while editing
        if (savedPosterId != null) {
            viewModelScope.launch {
                combine(
                    posterRepository.observePosterById(savedPosterId),
                    backgroundRepository.observeImportedBackgrounds()
                ) { poster, _ ->
                    poster
                }.collect { poster ->
                    val currentState = _uiState.value
                    val currentDraft = currentState.draft ?: return@collect
                    if (poster != null && poster.id == currentState.editingSavedPosterId) {
                        val resolvedBg = backgroundRepository.findBackgroundById(poster.backgroundId)
                        _uiState.update { state ->
                            state.copy(
                                editingSavedPosterTitle = poster.title,
                                draft = currentDraft.copy(
                                    selectedBackgroundId = poster.backgroundId,
                                    selectedBackgroundType = poster.backgroundType
                                ),
                                selectedBackground = resolvedBg
                            )
                        }
                    }
                }
            }
        } else {
            viewModelScope.launch {
                combine(
                    draftRepository.observeActiveDraft(),
                    backgroundRepository.observeImportedBackgrounds()
                ) { activeDraft, _ ->
                    activeDraft
                }.collect { activeDraft ->
                    val currentDraft = _uiState.value.draft ?: return@collect
                    if (activeDraft != null && activeDraft.id == currentDraft.id) {
                        val resolvedBg = backgroundRepository.findBackgroundById(activeDraft.selectedBackgroundId)
                        _uiState.update { state ->
                            state.copy(
                                draft = state.draft?.copy(
                                    selectedBackgroundId = activeDraft.selectedBackgroundId,
                                    selectedBackgroundType = activeDraft.selectedBackgroundType
                                ),
                                selectedBackground = resolvedBg
                            )
                        }
                    }
                }
            }
        }
    }

    fun onControlTabSelected(tab: EditorControlTab) {
        _uiState.update { it.copy(activeControlTab = tab) }
    }

    fun onSelectTextBlock(target: PosterTextBlockTarget) {
        val available = _uiState.value.availableTextBlocks
        val resolved = if (target in available) target else PosterTextBlockTarget.VERSE
        _uiState.update { it.copy(selectedBlockTarget = resolved) }
    }

    // --- Interactive Canvas & Continuous Slider Transforms ---

    fun onBeginInteractiveTransform(targetOverride: PosterTextBlockTarget? = null) {
        val state = _uiState.value
        val target = targetOverride ?: state.selectedBlockTarget
        val resolvedTarget = if (target in state.availableTextBlocks) target else PosterTextBlockTarget.VERSE
        if (!isContinuousGestureActive) {
            historyManager.recordSnapshot(state.editorState)
            isContinuousGestureActive = true
        }
        _uiState.update {
            it.copy(
                selectedBlockTarget = resolvedTarget,
                isDraggingOrResizing = true,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo
            )
        }
    }

    fun onDragBlock(deltaXFraction: Float, deltaYFraction: Float) {
        _uiState.update { state ->
            val target = state.selectedBlockTarget
            val currentBlock = state.editorState.blockFor(target)
            val snapResult = PosterGeometryCalculator.computeSnappedDragPosition(
                target = target,
                rawCenterXFraction = currentBlock.centerXFraction + deltaXFraction,
                rawCenterYFraction = currentBlock.centerYFraction + deltaYFraction,
                editorState = state.editorState
            )
            val updatedEditor = state.editorState.updateBlock(target) {
                it.copy(
                    centerXFraction = snapResult.centerXFraction,
                    centerYFraction = snapResult.centerYFraction
                )
            }
            state.copy(
                editorState = updatedEditor,
                snapVerticalCenter = snapResult.snapVerticalCenter,
                snapHorizontalCenter = snapResult.snapHorizontalCenter,
                saveStatus = EditorSaveStatus.SAVING
            )
        }
    }

    fun onResizeBlock(deltaWidthFraction: Float) {
        _uiState.update { state ->
            val target = state.selectedBlockTarget
            val updatedEditor = state.editorState.updateBlock(target) {
                it.copy(widthFraction = it.widthFraction + deltaWidthFraction)
            }
            state.copy(
                editorState = updatedEditor,
                saveStatus = EditorSaveStatus.SAVING
            )
        }
    }

    fun onEndInteractiveTransform() {
        isContinuousGestureActive = false
        _uiState.update {
            it.copy(
                isDraggingOrResizing = false,
                snapVerticalCenter = false,
                snapHorizontalCenter = false,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo
            )
        }
        scheduleSave()
    }

    // --- Presets & Aspect Ratio ---

    fun applyLayoutPreset(preset: EditorLayoutPreset) {
        applyStateChange(recordHistory = true) { current ->
            PosterLayoutPresetDefinitions.forPreset(
                preset = preset,
                aspectRatio = current.aspectRatio,
                customAspectWidth = current.customAspectWidth,
                customAspectHeight = current.customAspectHeight,
                preserveBackgroundAdjustments = current.backgroundAdjustments
            )
        }
    }

    fun onAspectRatioSelected(preset: AspectRatioPreset) {
        applyStateChange(recordHistory = true) { current ->
            current.copy(aspectRatio = preset)
        }
    }

    fun onCustomAspectRatioChanged(
        widthRatio: Float,
        heightRatio: Float,
        fromContinuousSlider: Boolean = false
    ) {
        applySliderOrDiscreteChange(fromContinuousSlider) { current ->
            current.copy(
                aspectRatio = AspectRatioPreset.CUSTOM,
                customAspectWidth = widthRatio.coerceIn(1f, 32f),
                customAspectHeight = heightRatio.coerceIn(1f, 32f)
            )
        }
    }

    // --- Typography Controls ---

    fun onFontFamilySelected(fontFamily: PosterFontFamily) {
        applySelectedBlockChange(recordHistory = true) { it.copy(fontFamily = fontFamily) }
    }

    fun onFontSizeChanged(sizeSp: Float, fromContinuousSlider: Boolean = false) {
        applySelectedBlockSliderOrDiscrete(fromContinuousSlider) { it.copy(fontSizeSp = sizeSp) }
    }

    fun onBoldToggled(isBold: Boolean) {
        applySelectedBlockChange(recordHistory = true) { it.copy(isBold = isBold) }
    }

    fun onItalicToggled(isItalic: Boolean) {
        applySelectedBlockChange(recordHistory = true) { it.copy(isItalic = isItalic) }
    }

    fun onTextAlignSelected(align: PosterTextAlign) {
        applySelectedBlockChange(recordHistory = true) { it.copy(textAlign = align) }
    }

    fun onTextColorSelected(colorArgb: Long) {
        applySelectedBlockChange(recordHistory = true) { it.copy(colorArgb = colorArgb) }
    }

    fun onLineSpacingChanged(multiplier: Float, fromContinuousSlider: Boolean = false) {
        applySelectedBlockSliderOrDiscrete(fromContinuousSlider) {
            it.copy(lineSpacingMultiplier = multiplier)
        }
    }

    fun onLetterSpacingChanged(letterSpacingEm: Float, fromContinuousSlider: Boolean = false) {
        applySelectedBlockSliderOrDiscrete(fromContinuousSlider) {
            it.copy(letterSpacingEm = letterSpacingEm)
        }
    }

    fun onTextOpacityChanged(opacity: Float, fromContinuousSlider: Boolean = false) {
        applySelectedBlockSliderOrDiscrete(fromContinuousSlider) { it.copy(opacity = opacity) }
    }

    // --- Position & Size Controls ---

    fun onBlockPositionChanged(
        centerXFraction: Float? = null,
        centerYFraction: Float? = null,
        widthFraction: Float? = null,
        fromContinuousSlider: Boolean = false
    ) {
        applySelectedBlockSliderOrDiscrete(fromContinuousSlider) { block ->
            block.copy(
                centerXFraction = centerXFraction ?: block.centerXFraction,
                centerYFraction = centerYFraction ?: block.centerYFraction,
                widthFraction = widthFraction ?: block.widthFraction
            )
        }
    }

    // --- Text Effects ---

    fun onTextEffectsChanged(
        fromContinuousSlider: Boolean = false,
        transform: (TextEffectsConfig) -> TextEffectsConfig
    ) {
        applySliderOrDiscreteChange(fromContinuousSlider) { current ->
            current.copy(textEffects = transform(current.textEffects).clamped())
        }
    }

    // --- Decorative Elements ---

    fun onDecorativeElementsChanged(
        fromContinuousSlider: Boolean = false,
        transform: (DecorativeElementsConfig) -> DecorativeElementsConfig
    ) {
        applySliderOrDiscreteChange(fromContinuousSlider) { current ->
            current.copy(decorativeElements = transform(current.decorativeElements).clamped())
        }
    }

    // --- Background Adjustments ---

    fun onBackgroundAdjustmentsChanged(
        fromContinuousSlider: Boolean = false,
        transform: (BackgroundAdjustmentsConfig) -> BackgroundAdjustmentsConfig
    ) {
        applySliderOrDiscreteChange(fromContinuousSlider) { current ->
            current.copy(backgroundAdjustments = transform(current.backgroundAdjustments).clamped())
        }
    }

    // --- Undo / Redo & Reset Actions ---

    fun undo() {
        isContinuousGestureActive = false
        val current = _uiState.value.editorState
        val previous = historyManager.undo(current) ?: return
        _uiState.update {
            it.copy(
                editorState = previous,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo,
                saveStatus = EditorSaveStatus.SAVING
            )
        }
        scheduleSave()
    }

    fun redo() {
        isContinuousGestureActive = false
        val current = _uiState.value.editorState
        val next = historyManager.redo(current) ?: return
        _uiState.update {
            it.copy(
                editorState = next,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo,
                saveStatus = EditorSaveStatus.SAVING
            )
        }
        scheduleSave()
    }

    fun resetCurrentBlockStyle() {
        val target = _uiState.value.selectedBlockTarget
        applyStateChange(recordHistory = true) { current ->
            val presetBlock = PosterLayoutPresetDefinitions.forPreset(current.layoutPreset).blockFor(target)
            current.updateBlock(target) { existing ->
                presetBlock.copy(
                    centerXFraction = existing.centerXFraction,
                    centerYFraction = existing.centerYFraction,
                    widthFraction = existing.widthFraction
                )
            }
        }
    }

    fun resetCurrentBlockPosition() {
        val target = _uiState.value.selectedBlockTarget
        applyStateChange(recordHistory = true) { current ->
            val presetBlock = PosterLayoutPresetDefinitions.forPreset(current.layoutPreset).blockFor(target)
            current.updateBlock(target) { existing ->
                existing.copy(
                    centerXFraction = presetBlock.centerXFraction,
                    centerYFraction = presetBlock.centerYFraction,
                    widthFraction = presetBlock.widthFraction
                )
            }
        }
    }

    fun resetBackgroundAdjustments() {
        applyStateChange(recordHistory = true) { current ->
            current.copy(backgroundAdjustments = BackgroundAdjustmentsConfig())
        }
    }

    fun onRequestResetToPreset() {
        _uiState.update { it.copy(showResetPresetConfirmDialog = true) }
    }

    fun onDismissResetToPreset() {
        _uiState.update { it.copy(showResetPresetConfirmDialog = false) }
    }

    fun confirmResetDesignToSelectedPreset() {
        _uiState.update { it.copy(showResetPresetConfirmDialog = false) }
        applyStateChange(recordHistory = true) { current ->
            PosterLayoutPresetDefinitions.forPreset(
                preset = current.layoutPreset,
                aspectRatio = current.aspectRatio,
                customAspectWidth = current.customAspectWidth,
                customAspectHeight = current.customAspectHeight,
                preserveBackgroundAdjustments = BackgroundAdjustmentsConfig()
            )
        }
    }

    // --- Save to Library (Draft -> SavedPoster, or flush existing SavedPoster) ---

    fun onRequestSaveToLibrary() {
        val state = _uiState.value
        val existingId = state.editingSavedPosterId
        if (existingId != null) {
            saveJob?.cancel()
            viewModelScope.launch {
                persistEditorState(state.draft?.id.orEmpty(), state.editorState)
                _uiState.update {
                    it.copy(
                        lastSavedPosterId = existingId,
                        librarySaveBannerMessage = "Saved changes to \"${it.editingSavedPosterTitle ?: "Poster"}\""
                    )
                }
            }
        } else {
            val defaultTitle = state.draft?.reference?.trim()?.ifBlank { "Bible Verse Poster" }
                ?: "Bible Verse Poster"
            _uiState.update {
                it.copy(
                    showSavePosterDialog = true,
                    savePosterTitleInput = defaultTitle,
                    savePosterError = null
                )
            }
        }
    }

    fun onSavePosterTitleChanged(title: String) {
        _uiState.update {
            it.copy(
                savePosterTitleInput = title,
                savePosterError = null
            )
        }
    }

    fun onDismissSavePosterDialog() {
        _uiState.update {
            it.copy(
                showSavePosterDialog = false,
                savePosterError = null
            )
        }
    }

    fun onConfirmSavePoster() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val trimmedTitle = state.savePosterTitleInput.trim()
        if (trimmedTitle.isEmpty()) {
            _uiState.update { it.copy(savePosterError = "Please enter a poster title.") }
            return
        }

        saveJob?.cancel()
        viewModelScope.launch {
            _uiState.update { it.copy(isSavingToLibrary = true, savePosterError = null) }
            posterRepository.saveNewPosterFromDraft(
                draft = currentDraft,
                title = trimmedTitle,
                editorStateOverride = state.editorState
            ).onSuccess { savedPoster ->
                _uiState.update {
                    it.copy(
                        isSavingToLibrary = false,
                        showSavePosterDialog = false,
                        savePosterError = null,
                        lastSavedPosterId = savedPoster.id,
                        librarySaveBannerMessage = "Saved \"${savedPoster.title}\" to My Posters"
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        isSavingToLibrary = false,
                        savePosterError = err.message ?: "Unable to save poster to library."
                    )
                }
            }
        }
    }

    fun onDismissLibraryBanner() {
        _uiState.update { it.copy(librarySaveBannerMessage = null) }
    }

    // --- Export & Share Sheet ---

    fun onOpenExportSheet() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val dimensions = SavedPoster.resolveExportDimensions(state.editorState)
        val rawTitle = state.editingSavedPosterTitle
            ?: currentDraft.reference.ifBlank { "bible_verse_poster" }
        _uiState.update {
            it.copy(
                exportSheetState = ExportSheetState(
                    isVisible = true,
                    dimensions = dimensions,
                    defaultFileName = PosterStorageManager.sanitizePngFileName(rawTitle)
                )
            )
        }
    }

    fun onDismissExportSheet() {
        pendingDocumentFile = null
        _uiState.update {
            it.copy(
                exportSheetState = it.exportSheetState.copy(
                    isVisible = false,
                    pendingDocumentPickerName = null,
                    pendingShareIntent = null
                )
            )
        }
    }

    fun onExportToPictures() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val storage = storageManager ?: return
        val dimensions = SavedPoster.resolveExportDimensions(state.editorState)
        val rawTitle = state.editingSavedPosterTitle
            ?: currentDraft.reference.ifBlank { "Bible_Verse_Poster" }
        val suggestedName = PosterStorageManager.sanitizePngFileName(rawTitle)

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportSheetState = it.exportSheetState.copy(
                        isExporting = true,
                        statusMessage = null,
                        errorMessage = null,
                        exportedContentUri = null
                    )
                )
            }
            runCatching {
                persistEditorState(currentDraft.id, state.editorState)
                val managedFile = storage.renderManagedPng(
                    draft = currentDraft,
                    backgroundItem = state.selectedBackground,
                    editorState = state.editorState,
                    dimensions = dimensions,
                    forTemporaryShareCache = false
                )
                storage.exportToPictures(managedFile, suggestedName)
            }.onSuccess { outcome ->
                when (outcome) {
                    is PicturesExportOutcome.SavedToPictures -> {
                        val savedId = state.editingSavedPosterId
                        if (savedId != null) {
                            posterRepository.updateExportedImage(
                                posterId = savedId,
                                managedPngPath = outcome.managedPngFile.absolutePath,
                                galleryUri = outcome.contentUri.toString()
                            )
                        }
                        _uiState.update {
                            it.copy(
                                exportSheetState = it.exportSheetState.copy(
                                    isExporting = false,
                                    statusMessage = "Exported PNG (${dimensions.label}) to Pictures/Bible Verse Poster Studio",
                                    exportedContentUri = outcome.contentUri
                                )
                            )
                        }
                    }
                    is PicturesExportOutcome.RequiresDocumentPicker -> {
                        pendingDocumentFile = outcome.managedPngFile
                        _uiState.update {
                            it.copy(
                                exportSheetState = it.exportSheetState.copy(
                                    isExporting = false,
                                    pendingDocumentPickerName = outcome.suggestedFileName
                                )
                            )
                        }
                    }
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isExporting = false,
                            errorMessage = err.message ?: "Unable to export PNG image."
                        )
                    )
                }
            }
        }
    }

    fun onExportToDocumentUri(destinationUri: Uri) {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val storage = storageManager ?: return
        val dimensions = SavedPoster.resolveExportDimensions(state.editorState)

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportSheetState = it.exportSheetState.copy(
                        isExporting = true,
                        statusMessage = null,
                        errorMessage = null,
                        exportedContentUri = null
                    )
                )
            }
            runCatching {
                persistEditorState(currentDraft.id, state.editorState)
                val managedFile = pendingDocumentFile?.takeIf { it.exists() }
                    ?: storage.renderManagedPng(
                        draft = currentDraft,
                        backgroundItem = state.selectedBackground,
                        editorState = state.editorState,
                        dimensions = dimensions,
                        forTemporaryShareCache = false
                    )
                pendingDocumentFile = null
                storage.copyPngToDocumentUri(managedFile, destinationUri)
                managedFile
            }.onSuccess { managedFile ->
                val savedId = state.editingSavedPosterId
                if (savedId != null) {
                    posterRepository.updateExportedImage(
                        posterId = savedId,
                        managedPngPath = managedFile.absolutePath,
                        galleryUri = destinationUri.toString()
                    )
                }
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isExporting = false,
                            statusMessage = "Saved PNG (${dimensions.label}) to chosen folder",
                            exportedContentUri = destinationUri
                        )
                    )
                }
            }.onFailure { err ->
                pendingDocumentFile = null
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isExporting = false,
                            errorMessage = err.message ?: "Unable to save PNG to selected folder."
                        )
                    )
                }
            }
        }
    }

    fun onSharePoster() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val storage = storageManager ?: return
        val sharer = shareHelper ?: return
        val dimensions = SavedPoster.resolveExportDimensions(state.editorState)
        val title = state.editingSavedPosterTitle
            ?: currentDraft.reference.ifBlank { "Bible Verse Poster" }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    exportSheetState = it.exportSheetState.copy(
                        isSharing = true,
                        errorMessage = null
                    )
                )
            }
            runCatching {
                val shareFile = storage.renderManagedPng(
                    draft = currentDraft,
                    backgroundItem = state.selectedBackground,
                    editorState = state.editorState,
                    dimensions = dimensions,
                    forTemporaryShareCache = true
                )
                sharer.createShareChooserIntent(
                    file = shareFile,
                    title = title,
                    reference = currentDraft.reference,
                    chooserTitle = "Share Bible Verse Poster"
                ) ?: throw IllegalStateException("Exported PNG file is missing or unreadable.")
            }.onSuccess { intent ->
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isSharing = false,
                            pendingShareIntent = intent
                        )
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isSharing = false,
                            errorMessage = err.message ?: "Unable to share poster PNG."
                        )
                    )
                }
            }
        }
    }

    fun onDocumentPickerLaunched() {
        _uiState.update {
            it.copy(exportSheetState = it.exportSheetState.copy(pendingDocumentPickerName = null))
        }
    }

    fun onShareIntentConsumed() {
        _uiState.update {
            it.copy(exportSheetState = it.exportSheetState.copy(pendingShareIntent = null))
        }
    }

    fun onReportExportError(message: String) {
        _uiState.update {
            it.copy(exportSheetState = it.exportSheetState.copy(errorMessage = message))
        }
    }

    fun flushSave() {
        saveJob?.cancel()
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        viewModelScope.launch {
            persistEditorState(currentDraft.id, state.editorState)
        }
    }

    fun onDismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

    private fun applySelectedBlockSliderOrDiscrete(
        fromContinuousSlider: Boolean,
        transform: (com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig) -> com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
    ) {
        val target = _uiState.value.selectedBlockTarget
        applySliderOrDiscreteChange(fromContinuousSlider) { current ->
            current.updateBlock(target, transform)
        }
    }

    private fun applySelectedBlockChange(
        recordHistory: Boolean,
        transform: (com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig) -> com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
    ) {
        val target = _uiState.value.selectedBlockTarget
        applyStateChange(recordHistory) { current ->
            current.updateBlock(target, transform)
        }
    }

    private fun applySliderOrDiscreteChange(
        fromContinuousSlider: Boolean,
        transform: (PosterEditorState) -> PosterEditorState
    ) {
        if (fromContinuousSlider) {
            val shouldRecordFirstFrame = !isContinuousGestureActive
            if (shouldRecordFirstFrame) {
                isContinuousGestureActive = true
            }
            applyStateChange(
                recordHistory = shouldRecordFirstFrame,
                deferSave = true,
                transform = transform
            )
        } else {
            applyStateChange(recordHistory = true, deferSave = false, transform = transform)
        }
    }

    private fun applyStateChange(
        recordHistory: Boolean,
        deferSave: Boolean = false,
        transform: (PosterEditorState) -> PosterEditorState
    ) {
        var changed = false
        _uiState.update { state ->
            val updated = transform(state.editorState)
            if (updated == state.editorState) {
                state
            } else {
                changed = true
                if (recordHistory) {
                    historyManager.recordSnapshot(state.editorState)
                }
                state.copy(
                    editorState = updated,
                    canUndo = historyManager.canUndo,
                    canRedo = historyManager.canRedo,
                    saveStatus = EditorSaveStatus.SAVING,
                    errorMessage = null
                )
            }
        }
        if (changed && !deferSave) {
            scheduleSave()
        }
    }

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(250L)
            val state = _uiState.value
            val draft = state.draft ?: return@launch
            persistEditorState(draft.id, state.editorState)
        }
    }

    private suspend fun persistEditorState(draftId: String, editorState: PosterEditorState) {
        val currentState = _uiState.value
        val existingSavedId = currentState.editingSavedPosterId
        if (existingSavedId != null) {
            val currentDraft = currentState.draft
            posterRepository.updatePosterDesign(
                posterId = existingSavedId,
                editorState = editorState,
                backgroundId = currentDraft?.selectedBackgroundId,
                backgroundType = currentDraft?.selectedBackgroundType
            ).onSuccess { saved ->
                _uiState.update { current ->
                    current.copy(
                        editingSavedPosterTitle = saved.title,
                        draft = current.draft?.copy(
                            editorState = saved.editorState,
                            updatedAtEpochMs = saved.updatedAtEpochMs
                        ),
                        saveStatus = EditorSaveStatus.SAVED,
                        errorMessage = null
                    )
                }
            }.onFailure {
                _uiState.update {
                    it.copy(
                        saveStatus = EditorSaveStatus.ERROR,
                        errorMessage = "editor_save_error"
                    )
                }
            }
        } else {
            draftRepository.updateEditorState(draftId, editorState)
                .onSuccess { saved ->
                    _uiState.update { current ->
                        current.copy(
                            draft = current.draft?.copy(
                                editorState = saved.editorState,
                                updatedAtEpochMs = saved.updatedAtEpochMs
                            ),
                            saveStatus = EditorSaveStatus.SAVED,
                            errorMessage = null
                        )
                    }
                }
                .onFailure {
                    _uiState.update {
                        it.copy(
                            saveStatus = EditorSaveStatus.ERROR,
                            errorMessage = "editor_save_error"
                        )
                    }
                }
        }
    }

    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
    }

    class Factory(
        private val draftId: String,
        private val savedPosterId: Long? = null,
        private val draftRepository: DraftRepository,
        private val posterRepository: PosterRepository,
        private val backgroundRepository: BackgroundRepository,
        private val preferencesRepository: PreferencesRepository,
        private val storageManager: PosterStorageManager? = null,
        private val shareHelper: PosterShareHelper? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PosterEditorViewModel(
                draftId = draftId,
                savedPosterId = savedPosterId,
                draftRepository = draftRepository,
                posterRepository = posterRepository,
                backgroundRepository = backgroundRepository,
                preferencesRepository = preferencesRepository,
                storageManager = storageManager,
                shareHelper = shareHelper
            ) as T
        }
    }
}
