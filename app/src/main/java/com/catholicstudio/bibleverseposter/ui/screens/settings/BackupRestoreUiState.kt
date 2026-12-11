package com.catholicstudio.bibleverseposter.ui.screens.settings

import android.net.Uri
import com.catholicstudio.bibleverseposter.domain.model.BackupExportProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupExportResult
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionProgress
import com.catholicstudio.bibleverseposter.domain.model.BackupLocalSummary
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryResult
import com.catholicstudio.bibleverseposter.domain.model.RestoreResult

enum class BackupActiveOperation {
    NONE,
    PREPARING_EXPORT,
    EXPORTING,
    INSPECTING,
    RESTORING,
    RECOVERING
}

data class BackupRestoreUiState(
    val localSummary: BackupLocalSummary = BackupLocalSummary(),
    val activeOperation: BackupActiveOperation = BackupActiveOperation.NONE,
    val hasPendingRecovery: Boolean = false,
    val exportProgress: BackupExportProgress? = null,
    val inspectionProgress: BackupInspectionProgress? = null,
    val restoreProgress: RestoreProgress? = null,
    val pendingCreateDocumentName: String? = null,
    val launchOpenDocumentPicker: Boolean = false,
    val selectedBackupUri: Uri? = null,
    val restorePreview: RestorePreview? = null,
    val showPreviewSheet: Boolean = false,
    val restorePreferencesChecked: Boolean = false,
    val showConfirmRestoreDialog: Boolean = false,
    val lastExportResult: BackupExportResult? = null,
    val lastRestoreResult: RestoreResult? = null,
    val lastRecoveryResult: RestoreRecoveryResult? = null,
    val statusNotice: BackupUiText? = null,
    val errorMessage: BackupUiText? = null
) {
    val isBusy: Boolean
        get() = activeOperation != BackupActiveOperation.NONE

    val canStartBackupOrImport: Boolean
        get() = !isBusy && !hasPendingRecovery
}
