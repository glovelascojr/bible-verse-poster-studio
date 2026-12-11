package com.catholicstudio.bibleverseposter.ui.screens.settings

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.repository.BackupRepository
import com.example.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class BackupRestoreViewModel(
    private val backupRepository: BackupRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) : ViewModel() {

    private val _uiState = MutableStateFlow(BackupRestoreUiState())
    val uiState: StateFlow<BackupRestoreUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            backupRepository.observeLocalBackupSummary()
                .flowOn(ioDispatcher)
                .collect { summary ->
                    _uiState.update { it.copy(localSummary = summary) }
                }
        }
        viewModelScope.launch {
            backupRepository.exportProgress.collect { progress: BackupExportProgress? ->
                _uiState.update { it.copy(exportProgress = progress) }
            }
        }
        viewModelScope.launch {
            backupRepository.inspectionProgress.collect { progress: BackupInspectionProgress? ->
                _uiState.update { it.copy(inspectionProgress = progress) }
            }
        }
        viewModelScope.launch {
            backupRepository.restoreProgress.collect { progress: RestoreProgress? ->
                _uiState.update { it.copy(restoreProgress = progress) }
            }
        }
        refreshPendingRecoveryState()
    }

    fun refreshPendingRecoveryState() {
        viewModelScope.launch {
            val pending = withContext(ioDispatcher) {
                runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
            }
            _uiState.update { it.copy(hasPendingRecovery = pending) }
        }
    }

    fun onCreateBackupClicked() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return
        if (snapshot.hasPendingRecovery) {
            _uiState.update {
                it.copy(errorMessage = BackupUiText.Resource(R.string.backup_error_restore_pending_recovery))
            }
            return
        }

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.PREPARING_EXPORT,
                    lastExportResult = null,
                    lastRestoreResult = null,
                    lastRecoveryResult = null,
                    statusNotice = null,
                    errorMessage = null
                )
            }
            val stillPending = withContext(ioDispatcher) {
                runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
            }
            if (stillPending) {
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        hasPendingRecovery = true,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_restore_pending_recovery)
                    )
                }
                return@launch
            }

            val summaryResult = withContext(ioDispatcher) {
                backupRepository.collectLocalBackupSummary()
            }
            summaryResult
                .onSuccess { summary ->
                    _uiState.update {
                        it.copy(
                            localSummary = summary,
                            activeOperation = BackupActiveOperation.NONE,
                            pendingCreateDocumentName = buildSuggestedBackupFileName()
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            errorMessage = BackupUiMessageMapper.mapExportError(err)
                        )
                    }
                }
        }
    }

    fun onCreateDocumentPickerLaunched() {
        _uiState.update { it.copy(pendingCreateDocumentName = null) }
    }

    fun onExportDestinationSelected(uri: Uri?) {
        if (uri == null) {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.NONE,
                    pendingCreateDocumentName = null,
                    statusNotice = BackupUiText.Resource(R.string.backup_export_cancelled_msg)
                )
            }
            return
        }
        if (_uiState.value.isBusy) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.EXPORTING,
                    pendingCreateDocumentName = null,
                    lastExportResult = null,
                    lastRestoreResult = null,
                    lastRecoveryResult = null,
                    statusNotice = null,
                    errorMessage = null
                )
            }
            backupRepository.clearExportProgress()
            val result = try {
                withContext(ioDispatcher) {
                    backupRepository.createBackupToUri(uri)
                }
            } catch (cancelled: CancellationException) {
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        exportProgress = null,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_cancelled)
                    )
                }
                throw cancelled
            }

            result
                .onSuccess { exportResult ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            lastExportResult = exportResult,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            exportProgress = null,
                            lastExportResult = null,
                            errorMessage = BackupUiMessageMapper.mapExportError(err)
                        )
                    }
                }
        }
    }

    fun onImportBackupClicked() {
        val snapshot = _uiState.value
        if (snapshot.isBusy) return
        if (snapshot.hasPendingRecovery) {
            _uiState.update {
                it.copy(errorMessage = BackupUiText.Resource(R.string.backup_error_restore_pending_recovery))
            }
            return
        }
        _uiState.update {
            it.copy(
                launchOpenDocumentPicker = true,
                statusNotice = null,
                errorMessage = null
            )
        }
    }

    fun onOpenDocumentPickerLaunched() {
        _uiState.update { it.copy(launchOpenDocumentPicker = false) }
    }

    fun onBackupArchiveSelected(uri: Uri?) {
        if (uri == null) {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.NONE,
                    launchOpenDocumentPicker = false,
                    statusNotice = BackupUiText.Resource(R.string.backup_import_cancelled_msg)
                )
            }
            return
        }
        if (_uiState.value.isBusy) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.INSPECTING,
                    launchOpenDocumentPicker = false,
                    selectedBackupUri = uri,
                    restorePreview = null,
                    showPreviewSheet = false,
                    restorePreferencesChecked = false, // Always disabled by default
                    showConfirmRestoreDialog = false,
                    lastExportResult = null,
                    lastRestoreResult = null,
                    lastRecoveryResult = null,
                    statusNotice = null,
                    errorMessage = null
                )
            }

            val stillPending = withContext(ioDispatcher) {
                runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
            }
            if (stillPending) {
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        hasPendingRecovery = true,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_restore_pending_recovery)
                    )
                }
                return@launch
            }

            backupRepository.clearInspectionProgress()
            val previewResult = try {
                withContext(ioDispatcher) {
                    backupRepository.prepareRestorePreview(
                        sourceUri = uri,
                        restorePreferences = false
                    )
                }
            } catch (cancelled: CancellationException) {
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        inspectionProgress = null,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_cancelled)
                    )
                }
                throw cancelled
            }

            previewResult
                .onSuccess { preview ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            inspectionProgress = null,
                            restorePreview = preview,
                            showPreviewSheet = true,
                            restorePreferencesChecked = false
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            inspectionProgress = null,
                            restorePreview = null,
                            showPreviewSheet = false,
                            errorMessage = BackupUiMessageMapper.mapInspectionError(err)
                        )
                    }
                }
        }
    }

    fun onToggleRestorePreferences(checked: Boolean) {
        if (_uiState.value.isBusy) return
        _uiState.update { it.copy(restorePreferencesChecked = checked) }
    }

    fun onRequestRestoreConfirmation() {
        val state = _uiState.value
        val preview = state.restorePreview ?: return
        if (state.isBusy || state.hasPendingRecovery || !preview.isEligibleToRestore) return
        _uiState.update { it.copy(showConfirmRestoreDialog = true) }
    }

    fun onDismissRestoreConfirmation() {
        _uiState.update { it.copy(showConfirmRestoreDialog = false) }
    }

    fun onConfirmExecuteRestore() {
        val state = _uiState.value
        val preview = state.restorePreview ?: return
        val uri = state.selectedBackupUri ?: return
        if (state.isBusy) return
        if (state.hasPendingRecovery) {
            _uiState.update {
                it.copy(
                    showConfirmRestoreDialog = false,
                    errorMessage = BackupUiText.Resource(R.string.backup_error_restore_pending_recovery)
                )
            }
            return
        }
        if (!preview.isEligibleToRestore) return

        val request = RestoreConfirmationRequest(
            sourceUri = uri,
            expectedArchiveSha256 = preview.archiveSha256,
            restorePreferences = state.restorePreferencesChecked,
            confirmedByUser = true
        )

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.RESTORING,
                    showConfirmRestoreDialog = false,
                    showPreviewSheet = false,
                    lastExportResult = null,
                    lastRestoreResult = null,
                    lastRecoveryResult = null,
                    statusNotice = null,
                    errorMessage = null
                )
            }
            backupRepository.clearRestoreProgress()
            val result = try {
                withContext(ioDispatcher) {
                    backupRepository.executeRestore(request)
                }
            } catch (cancelled: CancellationException) {
                val pending = withContext(ioDispatcher) {
                    runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
                }
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        hasPendingRecovery = pending,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_cancelled)
                    )
                }
                throw cancelled
            }

            val pendingAfter = withContext(ioDispatcher) {
                runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
            }

            result
                .onSuccess { restoreResult ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            hasPendingRecovery = pendingAfter,
                            restorePreview = null,
                            selectedBackupUri = null,
                            restorePreferencesChecked = false,
                            lastRestoreResult = restoreResult,
                            errorMessage = null
                        )
                    }
                }
                .onFailure { err ->
                    _uiState.update {
                        it.copy(
                            activeOperation = BackupActiveOperation.NONE,
                            hasPendingRecovery = pendingAfter,
                            restoreProgress = null,
                            errorMessage = BackupUiMessageMapper.mapRestoreError(err)
                        )
                    }
                }
        }
    }

    fun onRecoverInterruptedRestoreClicked() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.RECOVERING,
                    lastExportResult = null,
                    lastRestoreResult = null,
                    lastRecoveryResult = null,
                    statusNotice = null,
                    errorMessage = null
                )
            }
            val recoveryResult = try {
                withContext(ioDispatcher) {
                    backupRepository.recoverPendingRestoreIfNeeded()
                }
            } catch (cancelled: CancellationException) {
                val stillPending = withContext(ioDispatcher) {
                    runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(true)
                }
                _uiState.update {
                    it.copy(
                        activeOperation = BackupActiveOperation.NONE,
                        hasPendingRecovery = stillPending,
                        errorMessage = BackupUiText.Resource(R.string.backup_error_cancelled)
                    )
                }
                throw cancelled
            }

            val stillPending = withContext(ioDispatcher) {
                runCatching { backupRepository.hasPendingRestoreJournal() }.getOrDefault(false)
            }
            _uiState.update {
                it.copy(
                    activeOperation = BackupActiveOperation.NONE,
                    hasPendingRecovery = stillPending,
                    restoreProgress = null,
                    lastRecoveryResult = recoveryResult,
                    errorMessage = if (recoveryResult.outcome == RestoreRecoveryOutcome.RECOVERY_FAILED) {
                        BackupUiText.Resource(R.string.backup_recovery_failed_body)
                    } else {
                        null
                    }
                )
            }
        }
    }

    fun onDismissPreviewSheet() {
        if (_uiState.value.isBusy) return
        backupRepository.clearInspectionProgress()
        _uiState.update {
            it.copy(
                showPreviewSheet = false,
                showConfirmRestoreDialog = false,
                restorePreview = null,
                selectedBackupUri = null,
                restorePreferencesChecked = false
            )
        }
    }

    fun onReportPickerUnavailable() {
        _uiState.update {
            it.copy(
                activeOperation = BackupActiveOperation.NONE,
                pendingCreateDocumentName = null,
                launchOpenDocumentPicker = false,
                errorMessage = BackupUiText.Resource(R.string.backup_error_picker_unavailable)
            )
        }
    }

    fun onDismissFeedback() {
        backupRepository.clearExportProgress()
        backupRepository.clearInspectionProgress()
        backupRepository.clearRestoreProgress()
        _uiState.update {
            it.copy(
                lastExportResult = null,
                lastRestoreResult = null,
                lastRecoveryResult = null,
                statusNotice = null,
                errorMessage = null
            )
        }
    }

    private fun buildSuggestedBackupFileName(): String {
        val formatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm")
            .withZone(ZoneId.systemDefault())
        val stamp = formatter.format(Instant.ofEpochMilli(clockMs()))
        return "bible_verse_poster_backup_$stamp.zip"
    }

    class Factory(
        private val backupRepository: BackupRepository,
        private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return BackupRestoreViewModel(
                backupRepository = backupRepository,
                ioDispatcher = ioDispatcher
            ) as T
        }
    }
}
