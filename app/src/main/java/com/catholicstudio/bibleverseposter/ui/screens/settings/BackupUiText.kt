package com.catholicstudio.bibleverseposter.ui.screens.settings

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.catholicstudio.bibleverseposter.domain.model.BackupExportException
import com.catholicstudio.bibleverseposter.domain.model.BackupExportStage
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionException
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStage
import com.catholicstudio.bibleverseposter.domain.model.BackupRestoreException
import com.catholicstudio.bibleverseposter.domain.model.RestoreProgress
import com.catholicstudio.bibleverseposter.domain.model.RestoreStage
import com.example.R
import kotlinx.coroutines.CancellationException

sealed interface BackupUiText {
    data class Resource(
        @StringRes val resId: Int,
        val args: List<Any> = emptyList()
    ) : BackupUiText

    data class Literal(val value: String) : BackupUiText
}

@Composable
fun BackupUiText.asString(): String {
    return when (this) {
        is BackupUiText.Resource -> stringResource(resId, *args.toTypedArray())
        is BackupUiText.Literal -> value
    }
}

fun BackupUiText.resolve(context: Context): String {
    return when (this) {
        is BackupUiText.Resource -> context.getString(resId, *args.toTypedArray())
        is BackupUiText.Literal -> value
    }
}

internal object BackupUiMessageMapper {

    private val PATH_SANITIZER_REGEX = Regex(
        """(/(?:data|storage|mnt|cache|sdcard|emulated|proc|sys|system|vendor|root)[^\s"'()\[\]]+)"""
    )

    fun sanitizeDiagnosticText(raw: String): String {
        val singleLine = raw.replace('\n', ' ').replace('\r', ' ').trim()
        val strippedPaths = PATH_SANITIZER_REGEX.replace(singleLine, "[local storage]")
        return if (strippedPaths.length > 240) {
            strippedPaths.take(237) + "…"
        } else {
            strippedPaths
        }
    }

    fun mapExportStage(stage: BackupExportStage): BackupUiText {
        val resId = when (stage) {
            BackupExportStage.COLLECTING_DATA -> R.string.backup_progress_export_collecting
            BackupExportStage.VALIDATING_ASSETS -> R.string.backup_progress_export_validating
            BackupExportStage.SERIALIZING_DATA -> R.string.backup_progress_export_serializing
            BackupExportStage.WRITING_ARCHIVE -> R.string.backup_progress_export_writing
            BackupExportStage.VERIFYING_OUTPUT -> R.string.backup_progress_export_verifying
            BackupExportStage.COMPLETED -> R.string.backup_export_success_title
        }
        return BackupUiText.Resource(resId)
    }

    fun mapInspectionStage(
        stage: BackupInspectionStage,
        processedAssets: Int,
        totalAssets: Int
    ): BackupUiText {
        return when (stage) {
            BackupInspectionStage.OPENING_ARCHIVE ->
                BackupUiText.Resource(R.string.backup_progress_inspect_opening)
            BackupInspectionStage.SCANNING_ENTRIES ->
                BackupUiText.Resource(R.string.backup_progress_inspect_scanning)
            BackupInspectionStage.VERIFYING_MANIFEST ->
                BackupUiText.Resource(R.string.backup_progress_inspect_manifest)
            BackupInspectionStage.VERIFYING_DATA ->
                BackupUiText.Resource(R.string.backup_progress_inspect_data)
            BackupInspectionStage.VERIFYING_ASSETS ->
                BackupUiText.Resource(
                    R.string.backup_progress_inspect_assets,
                    listOf(processedAssets, maxOf(totalAssets, 1))
                )
            BackupInspectionStage.COMPLETED ->
                BackupUiText.Resource(R.string.backup_preview_sheet_title)
        }
    }

    fun mapRestoreProgress(progress: RestoreProgress): BackupUiText {
        return when (progress.stage) {
            RestoreStage.PREPARING ->
                BackupUiText.Resource(R.string.backup_progress_restore_preparing)
            RestoreStage.VALIDATING ->
                BackupUiText.Resource(R.string.backup_progress_restore_validating)
            RestoreStage.PLANNING ->
                BackupUiText.Resource(R.string.backup_progress_restore_planning)
            RestoreStage.INSTALLING_ASSETS ->
                BackupUiText.Resource(
                    R.string.backup_progress_restore_assets,
                    listOf(progress.processedAssets, maxOf(progress.totalAssets, 1))
                )
            RestoreStage.IMPORTING_POSTERS ->
                BackupUiText.Resource(R.string.backup_progress_restore_posters)
            RestoreStage.IMPORTING_DRAFTS ->
                BackupUiText.Resource(R.string.backup_progress_restore_drafts)
            RestoreStage.RESTORING_PREFERENCES ->
                BackupUiText.Resource(R.string.backup_progress_restore_preferences)
            RestoreStage.VERIFYING ->
                BackupUiText.Resource(R.string.backup_progress_restore_verifying)
            RestoreStage.COMPLETED ->
                BackupUiText.Resource(R.string.backup_restore_success_title)
            RestoreStage.FAILED ->
                BackupUiText.Resource(R.string.backup_error_restore_generic)
            RestoreStage.RECOVERY_REQUIRED ->
                BackupUiText.Resource(R.string.backup_recovery_in_progress)
        }
    }

    fun mapExportError(throwable: Throwable): BackupUiText {
        if (throwable is CancellationException) {
            return BackupUiText.Resource(R.string.backup_error_cancelled)
        }
        if (hasCause<SecurityException>(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_permission_denied)
        }
        if (hasInsufficientStorageCause(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_insufficient_storage)
        }
        val resId = when (throwable) {
            is BackupExportException.NullDestinationUri -> R.string.backup_export_cancelled_msg
            is BackupExportException.DestinationOpenFailed -> R.string.backup_error_export_destination
            is BackupExportException.MissingImportedAsset,
            is BackupExportException.CorruptImportedAsset -> R.string.backup_error_export_missing_asset
            is BackupExportException.InsufficientStorageOrWriteError -> R.string.backup_error_export_generic
            is BackupExportException.IntegrityVerificationFailed -> R.string.backup_error_export_verify
            is BackupExportException.SerializationFailed -> R.string.backup_error_export_generic
            else -> R.string.backup_error_export_generic
        }
        return BackupUiText.Resource(resId)
    }

    fun mapInspectionError(throwable: Throwable): BackupUiText {
        if (throwable is CancellationException) {
            return BackupUiText.Resource(R.string.backup_error_cancelled)
        }
        if (hasCause<SecurityException>(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_permission_denied)
        }
        if (hasInsufficientStorageCause(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_insufficient_storage)
        }
        val resId = when (throwable) {
            is BackupInspectionException.NullSourceUri -> R.string.backup_import_cancelled_msg
            is BackupInspectionException.SourceOpenFailed,
            is BackupInspectionException.ReadError -> R.string.backup_error_inspect_unreadable
            else -> R.string.backup_error_inspect_invalid
        }
        return BackupUiText.Resource(resId)
    }

    fun mapRestoreError(throwable: Throwable): BackupUiText {
        if (throwable is CancellationException) {
            return BackupUiText.Resource(R.string.backup_error_cancelled)
        }
        if (hasCause<SecurityException>(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_permission_denied)
        }
        if (hasInsufficientStorageCause(throwable)) {
            return BackupUiText.Resource(R.string.backup_error_insufficient_storage)
        }
        val resId = when (throwable) {
            is BackupRestoreException.ConfirmationRequired -> R.string.backup_error_restore_confirmation
            is BackupRestoreException.PendingRecoveryRequired -> R.string.backup_error_restore_pending_recovery
            is BackupRestoreException.ValidationRejected -> R.string.backup_error_inspect_invalid
            is BackupRestoreException.ArchiveChangedSincePreview -> R.string.backup_error_archive_changed
            is BackupRestoreException.AssetInstallationFailed -> R.string.backup_error_restore_assets
            is BackupRestoreException.DatabaseTransactionFailed -> R.string.backup_error_restore_database
            is BackupRestoreException.PreferencesRestoreFailed -> {
                if (throwable.rolledBackPriorPrefs) {
                    R.string.backup_error_restore_prefs_rolled_back
                } else {
                    R.string.backup_error_restore_prefs_failed
                }
            }
            is BackupRestoreException.VerificationFailed -> R.string.backup_error_restore_verification
            is BackupRestoreException.JournalPersistenceFailed -> R.string.backup_error_restore_journal
            else -> R.string.backup_error_restore_generic
        }
        return BackupUiText.Resource(resId)
    }

    private inline fun <reified T : Throwable> hasCause(root: Throwable): Boolean {
        var current: Throwable? = root
        val visited = hashSetOf<Throwable>()
        while (current != null && visited.add(current)) {
            if (current is T) return true
            current = current.cause
        }
        return false
    }

    private fun hasInsufficientStorageCause(root: Throwable): Boolean {
        var current: Throwable? = root
        val visited = hashSetOf<Throwable>()
        while (current != null && visited.add(current)) {
            val msg = current.message?.lowercase().orEmpty()
            if (msg.contains("enospc") ||
                msg.contains("no space left") ||
                msg.contains("not enough space") ||
                msg.contains("insufficient storage")
            ) {
                return true
            }
            current = current.cause
        }
        return false
    }
}
