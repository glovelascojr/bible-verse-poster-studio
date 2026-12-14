package com.catholicstudio.bibleverseposter.ui.screens.library

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.data.local.export.PicturesExportOutcome
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.data.local.export.PosterStorageManager
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.repository.BackgroundRepository
import com.catholicstudio.bibleverseposter.domain.repository.PosterRepository
import com.catholicstudio.bibleverseposter.domain.repository.resolvePosterBackground
import com.catholicstudio.bibleverseposter.domain.stock.OpenverseCompliancePolicy
import com.catholicstudio.bibleverseposter.domain.stock.StockDownloadTrackingResult
import com.catholicstudio.bibleverseposter.domain.stock.StockImageProcessingService
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.ExportSheetState
import com.catholicstudio.bibleverseposter.ui.components.UiErrorSanitizer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class PosterDetailUiState(
    val isLoading: Boolean = true,
    val notFound: Boolean = false,
    val poster: SavedPoster? = null,
    val backgroundItem: PosterBackgroundItem? = null,
    val showRenameDialog: Boolean = false,
    val renameInputText: String = "",
    val renameError: String? = null,
    val showDeleteDialog: Boolean = false,
    val feedbackMessage: String? = null,
    val stockReloadTrigger: Int = 0,
    val exportSheetState: ExportSheetState = ExportSheetState()
)

class PosterDetailViewModel(
    private val posterId: Long,
    private val posterRepository: PosterRepository,
    private val backgroundRepository: BackgroundRepository,
    private val storageManager: PosterStorageManager? = null,
    private val shareHelper: PosterShareHelper? = null,
    private val stockImageProcessingService: StockImageProcessingService? = null
) : ViewModel() {

    private val _uiState = MutableStateFlow(PosterDetailUiState())
    val uiState: StateFlow<PosterDetailUiState> = _uiState.asStateFlow()

    private var pendingDocumentFile: File? = null

    init {
        viewModelScope.launch {
            combine(
                posterRepository.observePosterById(posterId),
                backgroundRepository.observeImportedBackgrounds()
            ) { poster, _ ->
                poster
            }.collect { poster ->
                if (poster == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            notFound = true,
                            poster = null,
                            backgroundItem = null
                        )
                    }
                } else {
                    val resolvedBg = resolvePosterBackground(
                        backgroundRepository = backgroundRepository,
                        backgroundId = poster.backgroundId,
                        backgroundType = poster.backgroundType,
                        editorState = poster.editorState
                    )
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            notFound = false,
                            poster = poster,
                            backgroundItem = resolvedBg
                        )
                    }
                    if (resolvedBg is PosterBackgroundItem.Stock) {
                        val capabilities = StockProviderCompliancePolicy
                            .forProvider(resolvedBg.metadata.provider)
                            .capabilities
                        if (capabilities.allowsImageByteFetch && capabilities.allowsTemporaryProcessing) {
                            stockImageProcessingService?.resolveForRendering(
                                metadata = resolvedBg.metadata,
                                maxEdgePx = 1080,
                                allowNetworkFetch = true
                            )?.onSuccess { bmp ->
                                bmp.recycle()
                                _uiState.update { it.copy(stockReloadTrigger = it.stockReloadTrigger + 1) }
                            }
                        } else if (capabilities.requiresHotlinkingForRemoteDisplay) {
                            _uiState.update { it.copy(stockReloadTrigger = it.stockReloadTrigger + 1) }
                        }
                    }
                }
            }
        }
    }

    fun toggleFavorite() {
        val poster = _uiState.value.poster ?: return
        viewModelScope.launch {
            posterRepository.toggleFavorite(poster.id, !poster.isFavorite)
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to update favorite status."
                            )
                        )
                    }
                }
        }
    }

    fun onRequestRename() {
        val poster = _uiState.value.poster ?: return
        _uiState.update {
            it.copy(
                showRenameDialog = true,
                renameInputText = poster.title,
                renameError = null
            )
        }
    }

    fun onRenameInputChanged(text: String) {
        _uiState.update {
            it.copy(renameInputText = text, renameError = null)
        }
    }

    fun onDismissRename() {
        _uiState.update {
            it.copy(showRenameDialog = false, renameError = null)
        }
    }

    fun onConfirmRename() {
        val poster = _uiState.value.poster ?: return
        val trimmed = _uiState.value.renameInputText.trim()
        if (trimmed.isEmpty()) {
            _uiState.update { it.copy(renameError = "Poster title cannot be empty.") }
            return
        }
        viewModelScope.launch {
            posterRepository.renamePoster(poster.id, trimmed)
                .onSuccess {
                    _uiState.update {
                        it.copy(
                            showRenameDialog = false,
                            renameError = null,
                            feedbackMessage = "Renamed to \"$trimmed\""
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            renameError = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to rename poster."
                            )
                        )
                    }
                }
        }
    }

    fun duplicatePoster(onDuplicated: (Long) -> Unit) {
        val poster = _uiState.value.poster ?: return
        viewModelScope.launch {
            posterRepository.duplicatePoster(poster.id)
                .onSuccess { copy ->
                    _uiState.update {
                        it.copy(feedbackMessage = "Duplicated as \"${copy.title}\"")
                    }
                    onDuplicated(copy.id)
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to duplicate poster."
                            )
                        )
                    }
                }
        }
    }

    fun onRequestDelete() {
        _uiState.update { it.copy(showDeleteDialog = true) }
    }

    fun onDismissDelete() {
        _uiState.update { it.copy(showDeleteDialog = false) }
    }

    fun onConfirmDelete(onDeleted: () -> Unit) {
        val poster = _uiState.value.poster ?: return
        viewModelScope.launch {
            posterRepository.deletePoster(poster.id)
                .onSuccess {
                    poster.thumbnailPath?.let { BackgroundBitmapCache.evictByPathPrefix(it) }
                    _uiState.update { it.copy(showDeleteDialog = false) }
                    onDeleted()
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            showDeleteDialog = false,
                            feedbackMessage = UiErrorSanitizer.sanitize(
                                err.message,
                                "Unable to delete poster."
                            )
                        )
                    }
                }
        }
    }

    fun onDismissFeedback() {
        _uiState.update { it.copy(feedbackMessage = null) }
    }

    // --- Export & Share ---

    fun onOpenExportSheet() {
        val state = _uiState.value
        val poster = state.poster ?: return
        val dimensions = SavedPoster.resolveExportDimensions(poster.editorState)
        val attributionText = resolveExportAttributionText(state.backgroundItem)
        _uiState.update {
            it.copy(
                exportSheetState = ExportSheetState(
                    isVisible = true,
                    dimensions = dimensions,
                    defaultFileName = PosterStorageManager.sanitizePngFileName(poster.title),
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
        val poster = state.poster ?: return
        val storage = storageManager ?: return
        val dimensions = SavedPoster.resolveExportDimensions(poster.editorState)
        val suggestedName = PosterStorageManager.sanitizePngFileName(poster.title)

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
                verifyStockComplianceBeforeAction(state.backgroundItem)?.let { reason ->
                    throw IllegalStateException(reason)
                }
                val managedFile = storage.renderManagedPng(
                    draft = poster.toEditableDraft(),
                    backgroundItem = state.backgroundItem,
                    editorState = poster.editorState,
                    dimensions = dimensions,
                    forTemporaryShareCache = false
                )
                storage.exportToPictures(managedFile, suggestedName)
            }.onSuccess { outcome ->
                when (outcome) {
                    is PicturesExportOutcome.SavedToPictures -> {
                        posterRepository.updateExportedImage(
                            posterId = poster.id,
                            managedPngPath = outcome.managedPngFile.absolutePath,
                            galleryUri = outcome.contentUri.toString()
                        )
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
        val poster = state.poster ?: return
        val storage = storageManager ?: return
        val dimensions = SavedPoster.resolveExportDimensions(poster.editorState)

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
                verifyStockComplianceBeforeAction(state.backgroundItem)?.let { reason ->
                    throw IllegalStateException(reason)
                }
                val managedFile = pendingDocumentFile?.takeIf { it.exists() }
                    ?: storage.renderManagedPng(
                        draft = poster.toEditableDraft(),
                        backgroundItem = state.backgroundItem,
                        editorState = poster.editorState,
                        dimensions = dimensions,
                        forTemporaryShareCache = false
                    )
                stagedFileForAttempt = managedFile
                pendingDocumentFile = null
                storage.copyPngToDocumentUri(managedFile, destinationUri)
                managedFile
            }.onSuccess { managedFile ->
                posterRepository.updateExportedImage(
                    posterId = poster.id,
                    managedPngPath = managedFile.absolutePath,
                    galleryUri = destinationUri.toString()
                )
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
        val poster = state.poster ?: return
        val storage = storageManager ?: return
        val sharer = shareHelper ?: return
        val dimensions = SavedPoster.resolveExportDimensions(poster.editorState)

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
                verifyStockComplianceBeforeAction(state.backgroundItem)?.let { reason ->
                    throw IllegalStateException(reason)
                }
                val existingFile = poster.exportedImagePath
                    ?.let { File(it) }
                    ?.takeIf {
                        sharer.isShareableFile(it) && it.lastModified() >= poster.updatedAtEpochMs
                    }
                val shareFile = existingFile ?: storage.renderManagedPng(
                    draft = poster.toEditableDraft(),
                    backgroundItem = state.backgroundItem,
                    editorState = poster.editorState,
                    dimensions = dimensions,
                    forTemporaryShareCache = true
                )
                sharer.createShareChooserIntent(
                    file = shareFile,
                    title = poster.title,
                    reference = poster.reference,
                    chooserTitle = "Share Bible Verse Poster",
                    attributionText = resolveExportAttributionText(state.backgroundItem)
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

    private suspend fun verifyStockComplianceBeforeAction(
        backgroundItem: PosterBackgroundItem?
    ): String? {
        val stockItem = backgroundItem as? PosterBackgroundItem.Stock ?: return null
        val metadata = stockItem.metadata
        val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
        if (!capabilities.allowsExportEmbedding) {
            return "${metadata.provider.displayName} terms do not allow exporting this image into a static PNG file."
        }
        if (metadata.provider == StockImageProvider.OPENVERSE) {
            val poster = _uiState.value.poster
            if (poster != null) {
                OpenverseCompliancePolicy.validateMeaningfulComposition(
                    draft = poster.toEditableDraft(),
                    editorState = poster.editorState,
                    metadata = metadata
                ).onFailure { return it.message }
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
        val abandonedFile = pendingDocumentFile
        pendingDocumentFile = null
        if (abandonedFile != null) {
            CoroutineScope(Dispatchers.IO).launch {
                storageManager?.deleteManagedFile(abandonedFile.absolutePath)
            }
        }
    }

    class Factory(
        private val posterId: Long,
        private val posterRepository: PosterRepository,
        private val backgroundRepository: BackgroundRepository,
        private val storageManager: PosterStorageManager? = null,
        private val shareHelper: PosterShareHelper? = null,
        private val stockImageProcessingService: StockImageProcessingService? = null
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return PosterDetailViewModel(
                posterId = posterId,
                posterRepository = posterRepository,
                backgroundRepository = backgroundRepository,
                storageManager = storageManager,
                shareHelper = shareHelper,
                stockImageProcessingService = stockImageProcessingService
            ) as T
        }
    }
}
