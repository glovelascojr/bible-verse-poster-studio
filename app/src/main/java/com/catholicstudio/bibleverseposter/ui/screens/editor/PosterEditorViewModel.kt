package com.catholicstudio.bibleverseposter.ui.screens.editor

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.data.local.export.PicturesExportOutcome
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignFailureCode
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignGenerationResult
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignRequest
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.autodesign.LocalAutoDesignLayoutEngine
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterLayoutPresetDefinitions
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockPosterBackgroundMetadata
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.DraftRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.resolvePosterBackground
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.ExportSheetState
import com.catholicstudio.bibleverseposter.ui.components.PosterGeometryCalculator
import com.catholicstudio.bibleverseposter.ui.components.UiErrorSanitizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class PosterEditorViewModel(
    private val draftId: String,
    private val savedPosterId: Long? = null,
    private val draftRepository: DraftRepository,
    private val posterRepository: PosterRepository,
    private val backgroundRepository: BackgroundRepository,
    private val preferencesRepository: PreferencesRepository,
    private val storageManager: PosterStorageManager? = null,
    private val shareHelper: PosterShareHelper? = null,
    private val stockImageProcessingService: StockImageProcessingService? = null,
    private val autoDesignLayoutEngine: AutoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
    private val autoDesignDispatcher: CoroutineDispatcher = Dispatchers.Default
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosterEditorUiState())
    val uiState: StateFlow<PosterEditorUiState> = _uiState.asStateFlow()

    private val historyManager = EditorHistoryManager()
    private var saveJob: Job? = null
    private var autoDesignGenerationJob: Job? = null
    private var stockReloadJob: Job? = null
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
                val backgroundItem = resolvePosterBackground(
                    backgroundRepository = backgroundRepository,
                    backgroundId = loadedPoster.backgroundId,
                    backgroundType = loadedPoster.backgroundType,
                    editorState = loadedPoster.editorState
                )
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
                ensureStockBackgroundReady(backgroundItem, allowNetworkFetch = true)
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

                val backgroundItem = resolvePosterBackground(
                    backgroundRepository = backgroundRepository,
                    backgroundId = loadedDraft.selectedBackgroundId,
                    backgroundType = loadedDraft.selectedBackgroundType,
                    editorState = initialEditorState
                )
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
                ensureStockBackgroundReady(backgroundItem, allowNetworkFetch = true)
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
                        val effectiveStockBg = poster.editorState.stockBackground
                        val resolvedBg = resolvePosterBackground(
                            backgroundRepository = backgroundRepository,
                            backgroundId = poster.backgroundId,
                            backgroundType = poster.backgroundType,
                            editorState = poster.editorState
                        )
                        val backgroundChanged = currentState.selectedBackground?.id != resolvedBg?.id
                        _uiState.update { state ->
                            val nextDraft = currentDraft.copy(
                                selectedBackgroundId = poster.backgroundId,
                                selectedBackgroundType = poster.backgroundType
                            )
                            val nextEditorState = if (state.editorState.stockBackground?.stableId != effectiveStockBg?.stableId) {
                                state.editorState.copy(stockBackground = effectiveStockBg)
                            } else {
                                state.editorState
                            }
                            state.copy(
                                editingSavedPosterTitle = poster.title,
                                draft = nextDraft,
                                editorState = nextEditorState,
                                selectedBackground = resolvedBg,
                                autoDesignPreviewState = markPreviewStaleIfNeeded(
                                    preview = state.autoDesignPreviewState,
                                    draft = nextDraft,
                                    editorState = nextEditorState,
                                    backgroundItem = resolvedBg
                                )
                            )
                        }
                        if (backgroundChanged) {
                            ensureStockBackgroundReady(resolvedBg, allowNetworkFetch = true)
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
                    val currentState = _uiState.value
                    val currentDraft = currentState.draft ?: return@collect
                    if (activeDraft != null && activeDraft.id == currentDraft.id) {
                        val effectiveStockBg = activeDraft.editorState.stockBackground
                        val resolvedBg = resolvePosterBackground(
                            backgroundRepository = backgroundRepository,
                            backgroundId = activeDraft.selectedBackgroundId,
                            backgroundType = activeDraft.selectedBackgroundType,
                            editorState = activeDraft.editorState
                        )
                        val backgroundChanged = currentState.selectedBackground?.id != resolvedBg?.id
                        _uiState.update { state ->
                            val nextDraft = state.draft?.copy(
                                selectedBackgroundId = activeDraft.selectedBackgroundId,
                                selectedBackgroundType = activeDraft.selectedBackgroundType
                            )
                            val nextEditorState = if (state.editorState.stockBackground?.stableId != effectiveStockBg?.stableId) {
                                state.editorState.copy(stockBackground = effectiveStockBg)
                            } else {
                                state.editorState
                            }
                            state.copy(
                                draft = nextDraft,
                                editorState = nextEditorState,
                                selectedBackground = resolvedBg,
                                autoDesignPreviewState = if (nextDraft != null) {
                                    markPreviewStaleIfNeeded(
                                        preview = state.autoDesignPreviewState,
                                        draft = nextDraft,
                                        editorState = nextEditorState,
                                        backgroundItem = resolvedBg
                                    )
                                } else {
                                    state.autoDesignPreviewState
                                }
                            )
                        }
                        if (backgroundChanged) {
                            ensureStockBackgroundReady(resolvedBg, allowNetworkFetch = true)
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
                preserveBackgroundAdjustments = current.backgroundAdjustments,
                preserveStockBackground = current.stockBackground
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

    fun onToggleStockCreditVisibility(showCredit: Boolean) {
        val currentMeta = _uiState.value.editorState.stockBackground ?: return
        val capabilities = StockProviderCompliancePolicy.forProvider(currentMeta.provider).capabilities
        val effectiveVisible = if (!capabilities.allowsUserToHideExportCredit || capabilities.requiresVisibleExportCredit) {
            true
        } else {
            showCredit
        }
        if (currentMeta.showCreditOnPoster == effectiveVisible) return
        val updatedMeta = currentMeta.copy(showCreditOnPoster = effectiveVisible)
        applyStateChange(recordHistory = true) { current ->
            current.copy(stockBackground = updatedMeta)
        }
        _uiState.update { state ->
            val currentBg = state.selectedBackground
            if (currentBg is PosterBackgroundItem.Stock) {
                state.copy(selectedBackground = PosterBackgroundItem.Stock(updatedMeta))
            } else {
                state
            }
        }
    }

    fun onRetryLoadStockBackground() {
        ensureStockBackgroundReady(_uiState.value.selectedBackground, allowNetworkFetch = true)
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
                preserveBackgroundAdjustments = BackgroundAdjustmentsConfig(),
                preserveStockBackground = current.stockBackground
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
            val trackingFailureMessage = verifyStockComplianceBeforeAction(
                backgroundItem = state.selectedBackground,
                isExportOrShare = false
            )
            if (trackingFailureMessage != null) {
                _uiState.update {
                    it.copy(
                        isSavingToLibrary = false,
                        savePosterError = trackingFailureMessage
                    )
                }
                return@launch
            }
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
                        savePosterError = UiErrorSanitizer.sanitize(
                            err.message,
                            "Unable to save poster to library."
                        )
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
        val attributionText = resolveExportAttributionText(state.selectedBackground)
        _uiState.update {
            it.copy(
                exportSheetState = ExportSheetState(
                    isVisible = true,
                    dimensions = dimensions,
                    defaultFileName = PosterStorageManager.sanitizePngFileName(rawTitle),
                    attributionText = attributionText
                )
            )
        }
    }

    fun onDismissExportSheet() {
        val abandonedFile = pendingDocumentFile
        pendingDocumentFile = null
        if (abandonedFile != null) {
            viewModelScope.launch {
                storageManager?.deleteManagedFile(abandonedFile.absolutePath)
            }
        }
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
                verifyStockComplianceBeforeAction(state.selectedBackground)?.let { reason ->
                    throw IllegalStateException(reason)
                }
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
                        val previousPending = pendingDocumentFile
                        pendingDocumentFile = outcome.managedPngFile
                        if (previousPending != null && previousPending != outcome.managedPngFile) {
                            storage.deleteManagedFile(previousPending.absolutePath)
                        }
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
                            errorMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to export PNG image."
                            )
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
            var stagedFileForAttempt: File? = null
            runCatching {
                verifyStockComplianceBeforeAction(state.selectedBackground)?.let { reason ->
                    throw IllegalStateException(reason)
                }
                persistEditorState(currentDraft.id, state.editorState)
                val managedFile = pendingDocumentFile?.takeIf { it.exists() }
                    ?: storage.renderManagedPng(
                        draft = currentDraft,
                        backgroundItem = state.selectedBackground,
                        editorState = state.editorState,
                        dimensions = dimensions,
                        forTemporaryShareCache = false
                    )
                stagedFileForAttempt = managedFile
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
                val abandonedFile = stagedFileForAttempt ?: pendingDocumentFile
                pendingDocumentFile = null
                if (abandonedFile != null) {
                    storage.deleteManagedFile(abandonedFile.absolutePath)
                }
                _uiState.update {
                    it.copy(
                        exportSheetState = it.exportSheetState.copy(
                            isExporting = false,
                            errorMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to save PNG to selected folder."
                            )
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
        val attributionText = resolveExportAttributionText(state.selectedBackground)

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
                verifyStockComplianceBeforeAction(state.selectedBackground)?.let { reason ->
                    throw IllegalStateException(reason)
                }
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
                    chooserTitle = "Share Bible Verse Poster",
                    attributionText = attributionText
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
                            errorMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to share poster PNG."
                            )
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

    // --- Five Automatic Poster Design Variation Previews & Apply (Phases 7B & 7C) ---

    fun openAutoDesignPreviews() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val signatureKey = buildAutoDesignSignatureKey(
            draft = currentDraft,
            editorState = state.editorState,
            backgroundItem = state.selectedBackground
        )
        val existingPreview = state.autoDesignPreviewState

        if (existingPreview.isGenerating && existingPreview.requestSignatureKey == signatureKey) {
            _uiState.update {
                it.copy(
                    autoDesignPreviewState = existingPreview.copy(
                        isVisible = true,
                        showApplyConfirmDialog = false,
                        applyErrorMessage = null
                    )
                )
            }
            return
        }

        val existingResult = existingPreview.generationResult
        if (!existingPreview.isGenerating &&
            !existingPreview.isPreviewStale &&
            existingPreview.requestSignatureKey == signatureKey &&
            existingResult != null &&
            existingResult !is AutoDesignGenerationResult.Failure
        ) {
            val validTypes = existingResult.validVariationsOrEmpty().map { it.variationType }
            val preservedSelection = existingPreview.selectedVariationType?.takeIf { it in validTypes }
            _uiState.update {
                it.copy(
                    autoDesignPreviewState = existingPreview.copy(
                        isVisible = true,
                        selectedVariationType = preservedSelection,
                        errorMessage = null,
                        showApplyConfirmDialog = false,
                        applyErrorMessage = null,
                        isPreviewStale = false
                    )
                )
            }
            return
        }

        launchAutoDesignGeneration(
            draft = currentDraft,
            editorState = state.editorState,
            backgroundItem = state.selectedBackground,
            signatureKey = signatureKey
        )
    }

    fun selectAutoDesignPreview(variationType: AutoDesignVariationType) {
        _uiState.update { state ->
            val preview = state.autoDesignPreviewState
            val result = preview.generationResult ?: return@update state
            val validTypes = result.validVariationsOrEmpty().map { it.variationType }
            if (variationType !in validTypes) {
                return@update state.copy(
                    autoDesignPreviewState = preview.copy(
                        showApplyConfirmDialog = false,
                        applyErrorMessage = "“${variationType.displayName}” is unavailable for this poster and cannot be applied."
                    )
                )
            }
            state.copy(
                autoDesignPreviewState = preview.copy(
                    selectedVariationType = variationType,
                    applyErrorMessage = null,
                    showApplyConfirmDialog = false
                )
            )
        }
    }

    fun retryAutoDesignPreviews() {
        val state = _uiState.value
        val currentDraft = state.draft ?: return
        val signatureKey = buildAutoDesignSignatureKey(
            draft = currentDraft,
            editorState = state.editorState,
            backgroundItem = state.selectedBackground
        )
        launchAutoDesignGeneration(
            draft = currentDraft,
            editorState = state.editorState,
            backgroundItem = state.selectedBackground,
            signatureKey = signatureKey
        )
    }

    fun dismissAutoDesignPreviews() {
        autoDesignGenerationJob?.cancel()
        autoDesignGenerationJob = null
        _uiState.update { state ->
            val preview = state.autoDesignPreviewState
            state.copy(
                autoDesignPreviewState = preview.copy(
                    isVisible = false,
                    isGenerating = false,
                    showApplyConfirmDialog = false,
                    applyErrorMessage = null,
                    requestSignatureKey = if (preview.isGenerating) null else preview.requestSignatureKey
                )
            )
        }
    }

    fun requestApplySelectedAutoDesign(isRenderSafe: Boolean = true) {
        val state = _uiState.value
        val validation = validateSelectedAutoDesignForApply(state, isRenderSafe)
        if (validation.validVariation == null) {
            _uiState.update { current ->
                current.copy(
                    autoDesignPreviewState = current.autoDesignPreviewState.copy(
                        showApplyConfirmDialog = false,
                        applyErrorMessage = validation.errorMessage,
                        isPreviewStale = current.autoDesignPreviewState.isPreviewStale || validation.isStale
                    )
                )
            }
            return
        }
        _uiState.update { current ->
            current.copy(
                autoDesignPreviewState = current.autoDesignPreviewState.copy(
                    showApplyConfirmDialog = true,
                    applyErrorMessage = null
                )
            )
        }
    }

    fun dismissApplyAutoDesignConfirmation() {
        _uiState.update { current ->
            current.copy(
                autoDesignPreviewState = current.autoDesignPreviewState.copy(
                    showApplyConfirmDialog = false
                )
            )
        }
    }

    fun confirmApplySelectedAutoDesign(isRenderSafe: Boolean = true) {
        isContinuousGestureActive = false
        autoDesignGenerationJob?.cancel()
        autoDesignGenerationJob = null

        var applySucceeded = false
        _uiState.update { state ->
            val validation = validateSelectedAutoDesignForApply(state, isRenderSafe)
            val chosenVariation = validation.validVariation
            if (chosenVariation == null) {
                return@update state.copy(
                    autoDesignPreviewState = state.autoDesignPreviewState.copy(
                        showApplyConfirmDialog = false,
                        applyErrorMessage = validation.errorMessage,
                        isPreviewStale = state.autoDesignPreviewState.isPreviewStale || validation.isStale
                    )
                )
            }

            val previousState = state.editorState
            val appliedState = chosenVariation.editorState.copy(
                aspectRatio = previousState.aspectRatio,
                customAspectWidth = previousState.customAspectWidth,
                customAspectHeight = previousState.customAspectHeight,
                backgroundAdjustments = previousState.backgroundAdjustments,
                stockBackground = previousState.stockBackground
            )

            if (appliedState != previousState) {
                historyManager.recordSnapshot(previousState)
            }
            applySucceeded = true

            val resolvedBlockTarget = if (state.selectedBlockTarget in state.availableTextBlocks) {
                state.selectedBlockTarget
            } else {
                PosterTextBlockTarget.VERSE
            }

            state.copy(
                editorState = appliedState,
                selectedBlockTarget = resolvedBlockTarget,
                canUndo = historyManager.canUndo,
                canRedo = historyManager.canRedo,
                saveStatus = EditorSaveStatus.IDLE,
                appliedAutoDesignBannerMessage = "Applied “${chosenVariation.title}” layout design",
                autoDesignPreviewState = state.autoDesignPreviewState.copy(
                    isVisible = false,
                    isGenerating = false,
                    showApplyConfirmDialog = false,
                    applyErrorMessage = null,
                    isPreviewStale = false
                ),
                errorMessage = null
            )
        }

        if (applySucceeded) {
            // Cancel any pending debounced write and intentionally do NOT schedule a Room write here:
            // application lives cleanly in active editor state + 1-step Undo until subsequent user edit or explicit save/flush.
            saveJob?.cancel()
        }
    }

    fun onDismissAppliedAutoDesignBanner() {
        _uiState.update { it.copy(appliedAutoDesignBannerMessage = null) }
    }

    private data class AutoDesignApplyValidation(
        val validVariation: com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariation? = null,
        val errorMessage: String? = null,
        val isStale: Boolean = false
    )

    private fun validateSelectedAutoDesignForApply(
        state: PosterEditorUiState,
        isRenderSafe: Boolean
    ): AutoDesignApplyValidation {
        val draft = state.draft
            ?: return AutoDesignApplyValidation(errorMessage = "No active poster draft is available.")
        val preview = state.autoDesignPreviewState
        val result = preview.generationResult
        if (preview.isGenerating || result == null || result is AutoDesignGenerationResult.Failure) {
            return AutoDesignApplyValidation(errorMessage = "Generate valid previews before applying a design.")
        }

        val currentSignature = buildAutoDesignSignatureKey(draft, state.editorState, state.selectedBackground)
        if (preview.isPreviewStale || preview.requestSignatureKey != currentSignature) {
            return AutoDesignApplyValidation(
                errorMessage = "Your poster draft or background changed since these previews were composed. Tap Retry to refresh them.",
                isStale = true
            )
        }

        val selectedType = preview.selectedVariationType
            ?: return AutoDesignApplyValidation(errorMessage = "Select one of the 5 available variations before applying.")

        val candidate = result.validVariationsOrEmpty().firstOrNull { it.variationType == selectedType }
            ?: return AutoDesignApplyValidation(
                errorMessage = "“${selectedType.displayName}” is unavailable for this poster and cannot be applied."
            )

        if (!isRenderSafe) {
            return AutoDesignApplyValidation(
                errorMessage = "“${selectedType.displayName}” is unavailable because it did not pass render verification."
            )
        }

        val resolvedRatio = state.editorState.resolveAspectRatioValue()
        if (!resolvedRatio.isFinite() || resolvedRatio <= 0f) {
            return AutoDesignApplyValidation(errorMessage = "Current poster aspect ratio is invalid.")
        }

        return AutoDesignApplyValidation(validVariation = candidate)
    }

    private fun markPreviewStaleIfNeeded(
        preview: AutoDesignPreviewUiState,
        draft: PosterDraft,
        editorState: PosterEditorState,
        backgroundItem: PosterBackgroundItem?
    ): AutoDesignPreviewUiState {
        if (preview.generationResult == null || preview.isGenerating) return preview
        val currentSignature = buildAutoDesignSignatureKey(draft, editorState, backgroundItem)
        return if (preview.requestSignatureKey != currentSignature) {
            preview.copy(
                isPreviewStale = true,
                showApplyConfirmDialog = false
            )
        } else {
            preview
        }
    }

    private fun launchAutoDesignGeneration(
        draft: PosterDraft,
        editorState: PosterEditorState,
        backgroundItem: PosterBackgroundItem?,
        signatureKey: String
    ) {
        autoDesignGenerationJob?.cancel()
        _uiState.update {
            it.copy(
                autoDesignPreviewState = AutoDesignPreviewUiState(
                    isVisible = true,
                    isGenerating = true,
                    requestSignatureKey = signatureKey,
                    generationResult = null,
                    selectedVariationType = null,
                    errorMessage = null,
                    showApplyConfirmDialog = false,
                    applyErrorMessage = null,
                    isPreviewStale = false
                )
            )
        }

        val request = AutoDesignRequest(
            draft = draft,
            baseEditorState = editorState,
            backgroundItem = backgroundItem
        )

        autoDesignGenerationJob = viewModelScope.launch {
            val result = try {
                withContext(autoDesignDispatcher) {
                    autoDesignLayoutEngine.generateVariations(request)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                AutoDesignGenerationResult.Failure(
                    reason = UiErrorSanitizer.sanitize(
                        t.message,
                        "Unable to compose automatic layout variations."
                    ),
                    failureCode = AutoDesignFailureCode.INVALID_CANVAS_GEOMETRY
                )
            }

            if (!isActive) return@launch

            val errorMsg = when (result) {
                is AutoDesignGenerationResult.Failure -> result.reason
                else -> null
            }

            _uiState.update { state ->
                if (state.autoDesignPreviewState.requestSignatureKey != signatureKey ||
                    !state.autoDesignPreviewState.isVisible
                ) {
                    state
                } else {
                    state.copy(
                        autoDesignPreviewState = state.autoDesignPreviewState.copy(
                            isGenerating = false,
                            generationResult = result,
                            selectedVariationType = null,
                            errorMessage = errorMsg,
                            showApplyConfirmDialog = false,
                            applyErrorMessage = null,
                            isPreviewStale = false
                        )
                    )
                }
            }
        }
    }

    private fun buildAutoDesignSignatureKey(
        draft: PosterDraft,
        editorState: PosterEditorState,
        backgroundItem: PosterBackgroundItem?
    ): String {
        val stockMeta = editorState.stockBackground
        return buildString {
            append(draft.verseText.hashCode()).append('|')
            append(draft.verseText.length).append('|')
            append(draft.reference.hashCode()).append('|')
            append(draft.reflection.hashCode()).append('|')
            append(draft.signature.hashCode()).append('|')
            append(editorState.aspectRatio.name).append('|')
            append(editorState.customAspectWidth).append('x').append(editorState.customAspectHeight).append('|')
            append(editorState.backgroundAdjustments.hashCode()).append('|')
            append(backgroundItem?.id.orEmpty()).append('|')
            append(stockMeta?.stableId.orEmpty()).append('|')
            append(stockMeta?.shouldRenderVisibleCredit == true)
        }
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
                val currentDraft = state.draft
                state.copy(
                    editorState = updated,
                    canUndo = historyManager.canUndo,
                    canRedo = historyManager.canRedo,
                    saveStatus = EditorSaveStatus.SAVING,
                    autoDesignPreviewState = if (currentDraft != null) {
                        markPreviewStaleIfNeeded(
                            preview = state.autoDesignPreviewState,
                            draft = currentDraft,
                            editorState = updated,
                            backgroundItem = state.selectedBackground
                        )
                    } else {
                        state.autoDesignPreviewState
                    },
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

    private fun ensureStockBackgroundReady(
        backgroundItem: PosterBackgroundItem?,
        allowNetworkFetch: Boolean
    ) {
        if (backgroundItem !is PosterBackgroundItem.Stock) {
            _uiState.update {
                it.copy(
                    stockBackgroundAvailable = true,
                    isReloadingStockBackground = false,
                    stockBackgroundStatusMessage = null
                )
            }
            return
        }
        val metadata = backgroundItem.metadata
        val policy = StockProviderCompliancePolicy.forProvider(metadata.provider)
        val capabilities = policy.capabilities
        if (capabilities.requiresHotlinkingForRemoteDisplay && !capabilities.allowsImageByteFetch) {
            val hotlinkUrl = metadata.resolveBestImageUrl()
            val isValidHotlink = hotlinkUrl != null &&
                StockUrlValidator.isAllowedHost(hotlinkUrl, policy.allowedHostSuffixes)
            _uiState.update {
                it.copy(
                    stockBackgroundAvailable = isValidHotlink,
                    isReloadingStockBackground = false,
                    stockReloadTrigger = it.stockReloadTrigger + 1,
                    stockBackgroundStatusMessage = if (isValidHotlink) {
                        null
                    } else {
                        "${metadata.provider.displayName} requires a valid Unsplash HTTPS image URL for hotlinked remote display."
                    }
                )
            }
            return
        }
        if (!capabilities.allowsImageByteFetch || !capabilities.allowsTemporaryProcessing) {
            _uiState.update {
                it.copy(
                    stockBackgroundAvailable = false,
                    isReloadingStockBackground = false,
                    stockBackgroundStatusMessage = capabilities.usageSummary
                )
            }
            return
        }
        if (BackgroundBitmapCache.getCachedStockImageBitmap(metadata.stableId, 720) != null) {
            _uiState.update {
                it.copy(
                    stockBackgroundAvailable = true,
                    isReloadingStockBackground = false,
                    stockBackgroundStatusMessage = null
                )
            }
            return
        }
        val processor = stockImageProcessingService
        if (processor == null) {
            _uiState.update {
                it.copy(
                    stockBackgroundAvailable = false,
                    isReloadingStockBackground = false,
                    stockBackgroundStatusMessage = "${metadata.provider.displayName} image cache is unavailable."
                )
            }
            return
        }
        stockReloadJob?.cancel()
        stockReloadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isReloadingStockBackground = true,
                    stockBackgroundStatusMessage = null
                )
            }
            processor.resolveForRendering(
                metadata = metadata,
                maxEdgePx = 1080,
                allowNetworkFetch = allowNetworkFetch
            ).onSuccess { bitmap ->
                bitmap.recycle()
                _uiState.update {
                    it.copy(
                        stockBackgroundAvailable = true,
                        isReloadingStockBackground = false,
                        stockReloadTrigger = it.stockReloadTrigger + 1,
                        stockBackgroundStatusMessage = null
                    )
                }
            }.onFailure { err ->
                _uiState.update {
                    it.copy(
                        stockBackgroundAvailable = false,
                        isReloadingStockBackground = false,
                        stockBackgroundStatusMessage = UiErrorSanitizer.sanitize(
                            err.message,
                            "${metadata.provider.displayName} background is currently unavailable."
                        )
                    )
                }
            }
        }
    }

    private suspend fun verifyStockComplianceBeforeAction(
        backgroundItem: PosterBackgroundItem?,
        isExportOrShare: Boolean = true
    ): String? {
        val stockItem = backgroundItem as? PosterBackgroundItem.Stock ?: return null
        val metadata = stockItem.metadata
        val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
        if (isExportOrShare) {
            if (!capabilities.allowsExportEmbedding) {
                return "${metadata.provider.displayName} terms do not allow exporting this image into a static PNG file."
            }
            if (metadata.provider == StockImageProvider.OPENVERSE) {
                val state = _uiState.value
                val draft = state.draft
                if (draft != null) {
                    OpenverseCompliancePolicy.validateMeaningfulComposition(draft, state.editorState, metadata)
                        .onFailure { return it.message }
                }
            }
        } else {
            if (!capabilities.allowsImageByteFetch && !capabilities.requiresHotlinkingForRemoteDisplay) {
                return "${metadata.provider.displayName} terms do not permit saving this background to a poster."
            }
        }
        if (!capabilities.requiresDownloadTracking && !metadata.requiresDownloadTracking) {
            return null
        }
        if (metadata.isDownloadTracked) {
            return null
        }
        val processor = stockImageProcessingService
            ?: return "${metadata.provider.displayName} download tracking must occur during confirmed image insertion, not during save or export."
        return when (val tracking = processor.ensureTrackingForExportOrSave(metadata)) {
            is StockDownloadTrackingResult.Tracked,
            is StockDownloadTrackingResult.NotRequired -> null
            is StockDownloadTrackingResult.NotConfigured -> tracking.reason
            is StockDownloadTrackingResult.Disabled -> tracking.reason
            is StockDownloadTrackingResult.ValidationError -> tracking.reason
            is StockDownloadTrackingResult.Failed -> tracking.safeMessage
        }
    }

    private fun resolveExportAttributionText(backgroundItem: PosterBackgroundItem?): String? {
        val stockItem = backgroundItem as? PosterBackgroundItem.Stock ?: return null
        val metadata = stockItem.metadata
        val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
        return if (capabilities.requiresAttribution || metadata.shouldRenderVisibleCredit) {
            metadata.attributionText
        } else {
            null
        }
    }

    override fun onCleared() {
        super.onCleared()
        saveJob?.cancel()
        autoDesignGenerationJob?.cancel()
        stockReloadJob?.cancel()
        val abandonedFile = pendingDocumentFile
        pendingDocumentFile = null
        if (abandonedFile != null) {
            CoroutineScope(Dispatchers.IO).launch {
                storageManager?.deleteManagedFile(abandonedFile.absolutePath)
            }
        }
    }

    class Factory(
        private val draftId: String,
        private val savedPosterId: Long? = null,
        private val draftRepository: DraftRepository,
        private val posterRepository: PosterRepository,
        private val backgroundRepository: BackgroundRepository,
        private val preferencesRepository: PreferencesRepository,
        private val storageManager: PosterStorageManager? = null,
        private val shareHelper: PosterShareHelper? = null,
        private val stockImageProcessingService: StockImageProcessingService? = null,
        private val autoDesignLayoutEngine: AutoDesignLayoutEngine = LocalAutoDesignLayoutEngine(),
        private val autoDesignDispatcher: CoroutineDispatcher = Dispatchers.Default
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
                shareHelper = shareHelper,
                stockImageProcessingService = stockImageProcessingService,
                autoDesignLayoutEngine = autoDesignLayoutEngine,
                autoDesignDispatcher = autoDesignDispatcher
            ) as T
        }
    }
}
