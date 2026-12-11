package com.catholicstudio.bibleverseposter.data.repository

import android.net.Uri
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageExporter
import com.catholicstudio.bibleverseposter.data.local.backup.BackupPackageInspector
import com.catholicstudio.bibleverseposter.data.local.backup.BackupRestoreManager
import com.catholicstudio.bibleverseposter.data.local.backup.SimulatedProcessInterruptionException
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportResult
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupLocalSummary
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreResult
import com.catholicstudio.bibleverseposter.domain.repository.BackupRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

class LocalBackupRepository internal constructor(
    private val exporter: BackupPackageExporter,
    private val inspector: BackupPackageInspector,
    private val restoreManager: BackupRestoreManager
) : BackupRepository {

    private val operationMutex = Mutex()

    private val _exportProgress = MutableStateFlow<BackupExportProgress?>(null)
    override val exportProgress: StateFlow<BackupExportProgress?> = _exportProgress.asStateFlow()

    private val _inspectionProgress = MutableStateFlow<BackupInspectionProgress?>(null)
    override val inspectionProgress: StateFlow<BackupInspectionProgress?> = _inspectionProgress.asStateFlow()

    private val _restoreProgress = MutableStateFlow<RestoreProgress?>(null)
    override val restoreProgress: StateFlow<RestoreProgress?> = _restoreProgress.asStateFlow()

    override fun observeLocalBackupSummary(): Flow<BackupLocalSummary> =
        exporter.observeLocalBackupSummary()

    override suspend fun collectLocalBackupSummary(): Result<BackupLocalSummary> {
        return try {
            Result.success(exporter.collectLocalBackupSummary())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    override suspend fun createBackupToUri(
        destinationUri: Uri?,
        onProgress: ((BackupExportProgress) -> Unit)?
    ): Result<BackupExportResult> {
        return operationMutex.withLock {
            try {
                val result = exporter.exportToUri(destinationUri) { progress ->
                    _exportProgress.value = progress
                    onProgress?.invoke(progress)
                }
                Result.success(result)
            } catch (cancelled: CancellationException) {
                _exportProgress.value = null
                throw cancelled
            } catch (t: Throwable) {
                _exportProgress.value = null
                Result.failure(t)
            }
        }
    }

    override suspend fun inspectBackupUri(
        sourceUri: Uri?,
        onProgress: ((BackupInspectionProgress) -> Unit)?
    ): Result<BackupInspectionPreview> {
        return operationMutex.withLock {
            try {
                val preview = inspector.inspectUri(sourceUri) { progress ->
                    _inspectionProgress.value = progress
                    onProgress?.invoke(progress)
                }
                Result.success(preview)
            } catch (cancelled: CancellationException) {
                _inspectionProgress.value = null
                throw cancelled
            } catch (t: Throwable) {
                _inspectionProgress.value = null
                Result.failure(t)
            }
        }
    }

    override suspend fun prepareRestorePreview(
        sourceUri: Uri?,
        restorePreferences: Boolean,
        onProgress: ((BackupInspectionProgress) -> Unit)?
    ): Result<RestorePreview> {
        return operationMutex.withLock {
            try {
                val preview = restoreManager.prepareRestorePreview(
                    sourceUri = sourceUri,
                    restorePreferences = restorePreferences
                ) { progress ->
                    _inspectionProgress.value = progress
                    onProgress?.invoke(progress)
                }
                Result.success(preview)
            } catch (cancelled: CancellationException) {
                _inspectionProgress.value = null
                throw cancelled
            } catch (t: Throwable) {
                _inspectionProgress.value = null
                Result.failure(t)
            }
        }
    }

    override suspend fun executeRestore(
        request: RestoreConfirmationRequest,
        onProgress: ((RestoreProgress) -> Unit)?
    ): Result<RestoreResult> {
        return operationMutex.withLock {
            try {
                val result = restoreManager.executeRestore(request) { progress ->
                    _restoreProgress.value = progress
                    onProgress?.invoke(progress)
                }
                Result.success(result)
            } catch (sim: SimulatedProcessInterruptionException) {
                throw sim
            } catch (cancelled: CancellationException) {
                _restoreProgress.value = null
                throw cancelled
            } catch (t: Throwable) {
                Result.failure(t)
            }
        }
    }

    override suspend fun recoverPendingRestoreIfNeeded(): RestoreRecoveryResult {
        return operationMutex.withLock {
            try {
                restoreManager.recoverPendingRestoreIfNeeded { progress ->
                    _restoreProgress.value = progress
                }
            } catch (cancelled: CancellationException) {
                _restoreProgress.value = null
                throw cancelled
            } catch (t: Throwable) {
                RestoreRecoveryResult(
                    outcome = RestoreRecoveryOutcome.RECOVERY_FAILED,
                    detailMessage = t.message ?: "Restore recovery failed."
                )
            }
        }
    }

    override fun hasPendingRestoreJournal(): Boolean = restoreManager.hasPendingJournal()

    override fun clearExportProgress() {
        _exportProgress.value = null
    }

    override fun clearInspectionProgress() {
        _inspectionProgress.value = null
    }

    override fun clearRestoreProgress() {
        _restoreProgress.value = null
    }
}
