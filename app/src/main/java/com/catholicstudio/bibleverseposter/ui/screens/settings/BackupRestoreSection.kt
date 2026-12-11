package com.catholicstudio.bibleverseposter.ui.screens.settings

import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.SaveAlt
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.BackupFormatSpec
import com.catholicstudio.bibleverseposter.domain.model.RestoreRecoveryOutcome
import com.example.R

private val BACKUP_IMPORT_MIME_TYPES = arrayOf(
    BackupFormatSpec.BACKUP_MIME_TYPE,
    "application/x-zip-compressed",
    "application/octet-stream"
)

@Composable
fun BackupRestoreSectionCard(
    state: BackupRestoreUiState,
    onCreateBackupClicked: () -> Unit,
    onCreateDocumentPickerLaunched: () -> Unit,
    onExportDestinationSelected: (Uri?) -> Unit,
    onImportBackupClicked: () -> Unit,
    onOpenDocumentPickerLaunched: () -> Unit,
    onBackupArchiveSelected: (Uri?) -> Unit,
    onRecoverInterruptedRestoreClicked: () -> Unit,
    onReportPickerUnavailable: () -> Unit,
    onDismissFeedback: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupFormatSpec.BACKUP_MIME_TYPE)
    ) { uri ->
        onExportDestinationSelected(uri)
    }

    val openDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        onBackupArchiveSelected(uri)
    }

    LaunchedEffect(state.pendingCreateDocumentName) {
        val suggestedName = state.pendingCreateDocumentName ?: return@LaunchedEffect
        onCreateDocumentPickerLaunched()
        runCatching {
            createDocumentLauncher.launch(suggestedName)
        }.onFailure {
            onReportPickerUnavailable()
        }
    }

    LaunchedEffect(state.launchOpenDocumentPicker) {
        if (!state.launchOpenDocumentPicker) return@LaunchedEffect
        onOpenDocumentPickerLaunched()
        runCatching {
            openDocumentLauncher.launch(BACKUP_IMPORT_MIME_TYPES)
        }.onFailure {
            onReportPickerUnavailable()
        }
    }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("backup_restore_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Backup,
                        contentDescription = stringResource(R.string.settings_backup_title),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = stringResource(R.string.settings_backup_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = MaterialTheme.colorScheme.secondaryContainer
                ) {
                    Text(
                        text = stringResource(
                            R.string.settings_backup_badge,
                            state.localSummary.backupFormatVersion
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Text(
                text = stringResource(R.string.settings_backup_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Recovery banner when interrupted restore journal is present
            AnimatedVisibility(visible = state.hasPendingRecovery) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("backup_recovery_card"),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.errorContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.WarningAmber,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = stringResource(R.string.backup_recovery_required_title),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                        Text(
                            text = stringResource(R.string.backup_recovery_required_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                        Button(
                            onClick = onRecoverInterruptedRestoreClicked,
                            enabled = !state.isBusy,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("backup_recover_button")
                        ) {
                            Text(stringResource(R.string.backup_recover_action))
                        }
                    }
                }
            }

            // Live eligible local backup dataset summary
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SummaryRow(
                        label = stringResource(R.string.backup_summary_posters_label),
                        value = state.localSummary.posterCount.toString(),
                        valueTag = "backup_summary_posters_value"
                    )
                    SummaryRow(
                        label = stringResource(R.string.backup_summary_drafts_label),
                        value = state.localSummary.draftCount.toString(),
                        valueTag = "backup_summary_drafts_value"
                    )
                    SummaryRow(
                        label = stringResource(R.string.backup_summary_backgrounds_label),
                        value = state.localSummary.importedBackgroundCount.toString(),
                        valueTag = "backup_summary_backgrounds_value"
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    SummaryRow(
                        label = stringResource(R.string.backup_summary_format_label),
                        value = stringResource(
                            R.string.backup_summary_format_value,
                            state.localSummary.backupFormatVersion
                        ),
                        valueTag = "backup_summary_format_value"
                    )
                }
            }

            Text(
                text = stringResource(R.string.backup_privacy_note),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Action Buttons (disabled while busy or waiting recovery)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = onCreateBackupClicked,
                    enabled = state.canStartBackupOrImport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("backup_create_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.SaveAlt,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.backup_create_button))
                }

                OutlinedButton(
                    onClick = onImportBackupClicked,
                    enabled = state.canStartBackupOrImport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("backup_import_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.FileOpen,
                        contentDescription = null
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.backup_import_button))
                }
            }

            // Progress feedback
            AnimatedVisibility(visible = state.isBusy) {
                val progressUiText = when (state.activeOperation) {
                    BackupActiveOperation.PREPARING_EXPORT ->
                        BackupUiText.Resource(R.string.backup_progress_export_collecting)
                    BackupActiveOperation.EXPORTING -> state.exportProgress?.let {
                        BackupUiMessageMapper.mapExportStage(it.stage)
                    } ?: BackupUiText.Resource(R.string.backup_progress_export_writing)
                    BackupActiveOperation.INSPECTING -> state.inspectionProgress?.let {
                        BackupUiMessageMapper.mapInspectionStage(
                            stage = it.stage,
                            processedAssets = it.processedAssets,
                            totalAssets = it.totalAssets
                        )
                    } ?: BackupUiText.Resource(R.string.backup_progress_inspect_opening)
                    BackupActiveOperation.RESTORING -> state.restoreProgress?.let {
                        BackupUiMessageMapper.mapRestoreProgress(it)
                    } ?: BackupUiText.Resource(R.string.backup_progress_restore_preparing)
                    BackupActiveOperation.RECOVERING ->
                        BackupUiText.Resource(R.string.backup_recovery_in_progress)
                    BackupActiveOperation.NONE -> null
                }

                if (progressUiText != null) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("backup_progress_card"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("backup_progress_bar")
                            )
                            Text(
                                text = progressUiText.asString(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            // Export success banner (shown strictly after ZIP finalization & integrity check)
            state.lastExportResult?.let { result ->
                val formattedSize = Formatter.formatShortFileSize(context, result.archiveByteCount)
                FeedbackBannerCard(
                    modifier = Modifier.testTag("backup_export_result_card"),
                    icon = Icons.Outlined.VerifiedUser,
                    title = stringResource(R.string.backup_export_success_title),
                    body = stringResource(
                        R.string.backup_export_success_body,
                        result.manifest.backupFormatVersion,
                        result.manifest.posterCount,
                        result.manifest.draftCount,
                        result.manifest.importedBackgroundCount,
                        formattedSize
                    ),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onDismiss = onDismissFeedback
                )
            }

            // Restore completion banner
            state.lastRestoreResult?.let { result ->
                val details = buildString {
                    append(
                        stringResource(
                            R.string.backup_restore_success_body,
                            result.postersImported,
                            result.draftsImported,
                            result.assetsInstalled,
                            result.totalSkippedDuplicateCount,
                            result.totalRemappedCount
                        )
                    )
                    append("\n")
                    append(
                        if (result.preferencesRestored) {
                            stringResource(R.string.backup_restore_prefs_applied_note)
                        } else {
                            stringResource(R.string.backup_restore_prefs_preserved_note)
                        }
                    )
                    if (result.activeDraftPreserved) {
                        append("\n")
                        append(stringResource(R.string.backup_restore_active_draft_kept_note))
                    }
                }
                FeedbackBannerCard(
                    modifier = Modifier.testTag("backup_restore_result_card"),
                    icon = Icons.Outlined.CheckCircle,
                    title = stringResource(R.string.backup_restore_success_title),
                    body = details,
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    onDismiss = onDismissFeedback
                )
            }

            // Recovery outcome banner
            state.lastRecoveryResult?.let { recovery ->
                when (recovery.outcome) {
                    RestoreRecoveryOutcome.RESUMED_AND_COMPLETED -> {
                        val merged = recovery.restoredResult
                        FeedbackBannerCard(
                            modifier = Modifier.testTag("backup_recovery_result_card"),
                            icon = Icons.Outlined.CheckCircle,
                            title = stringResource(R.string.backup_recovery_resumed_title),
                            body = stringResource(
                                R.string.backup_recovery_resumed_body,
                                merged?.postersImported ?: 0,
                                merged?.draftsImported ?: 0,
                                merged?.assetsInstalled ?: 0
                            ),
                            containerColor = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            onDismiss = onDismissFeedback
                        )
                    }
                    RestoreRecoveryOutcome.ROLLED_BACK_CLEANLY -> {
                        FeedbackBannerCard(
                            modifier = Modifier.testTag("backup_recovery_result_card"),
                            icon = Icons.Outlined.CheckCircle,
                            title = stringResource(R.string.backup_recovery_rolled_back_title),
                            body = stringResource(R.string.backup_recovery_rolled_back_body),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onDismiss = onDismissFeedback
                        )
                    }
                    RestoreRecoveryOutcome.CORRUPT_JOURNAL_QUARANTINED -> {
                        FeedbackBannerCard(
                            modifier = Modifier.testTag("backup_recovery_result_card"),
                            icon = Icons.Outlined.Info,
                            title = stringResource(R.string.backup_recovery_quarantined_title),
                            body = stringResource(R.string.backup_recovery_quarantined_body),
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                            onDismiss = onDismissFeedback
                        )
                    }
                    RestoreRecoveryOutcome.NO_PENDING_JOURNAL,
                    RestoreRecoveryOutcome.RECOVERY_FAILED -> Unit
                }
            }

            // Informational notice (e.g., SAF picker cancellation)
            state.statusNotice?.let { notice ->
                FeedbackBannerCard(
                    modifier = Modifier.testTag("backup_notice_card"),
                    icon = Icons.Outlined.Info,
                    title = null,
                    body = notice.asString(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    onDismiss = onDismissFeedback
                )
            }

            // Sanitized error banner
            state.errorMessage?.let { err ->
                FeedbackBannerCard(
                    modifier = Modifier.testTag("backup_error_card"),
                    icon = Icons.Outlined.ErrorOutline,
                    title = null,
                    body = err.asString(),
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    onDismiss = onDismissFeedback
                )
            }
        }
    }
}

@Composable
private fun SummaryRow(
    label: String,
    value: String,
    valueTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .testTag(valueTag)
            )
        }
    }
}

@Composable
private fun FeedbackBannerCard(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String?,
    body: String,
    containerColor: androidx.compose.ui.graphics.Color,
    contentColor: androidx.compose.ui.graphics.Color,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = containerColor
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = contentColor
                )
                if (!title.isNullOrBlank()) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = contentColor,
                        modifier = Modifier.weight(1f)
                    )
                } else {
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            if (!title.isNullOrBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodySmall,
                    color = contentColor
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("backup_dismiss_feedback_button")
                ) {
                    Text(
                        text = stringResource(R.string.backup_dismiss_action),
                        color = contentColor
                    )
                }
            }
        }
    }
}
