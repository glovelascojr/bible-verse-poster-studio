package com.catholicstudio.bibleverseposter.domain.repository

import android.net.Uri
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportResult
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionPreview
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupLocalSummary
import com.catholicstudio.bibleverseposter.domain.model.RestoreConfirmationRequest
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreResult
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow

/**
 * Coordinates offline backup archive creation, read-only archive inspection/validation,
 * and merge-only crash-recoverable restoration using user-selected SAF destinations.
 *
 * Replace-all or destructive overwrite of existing user records is intentionally prohibited.
 */
interface BackupRepository {
    val exportProgress: StateFlow<BackupExportProgress?>
    val inspectionProgress: StateFlow<BackupInspectionProgress?>
    val restoreProgress: StateFlow<RestoreProgress?>

    fun observeLocalBackupSummary(): Flow<BackupLocalSummary>

    suspend fun collectLocalBackupSummary(): Result<BackupLocalSummary>

    suspend fun createBackupToUri(
        destinationUri: Uri?,
        onProgress: ((BackupExportProgress) -> Unit)? = null
    ): Result<BackupExportResult>

    suspend fun inspectBackupUri(
        sourceUri: Uri?,
        onProgress: ((BackupInspectionProgress) -> Unit)? = null
    ): Result<BackupInspectionPreview>

    suspend fun prepareRestorePreview(
        sourceUri: Uri?,
        restorePreferences: Boolean = false,
        onProgress: ((BackupInspectionProgress) -> Unit)? = null
    ): Result<RestorePreview>

    suspend fun executeRestore(
        request: RestoreConfirmationRequest,
        onProgress: ((RestoreProgress) -> Unit)? = null
    ): Result<RestoreResult>

    suspend fun recoverPendingRestoreIfNeeded(): RestoreRecoveryResult

    fun hasPendingRestoreJournal(): Boolean

    fun clearExportProgress()
    fun clearInspectionProgress()
    fun clearRestoreProgress()
}
