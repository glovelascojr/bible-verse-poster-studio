package com.catholicstudio.bibleverseposter.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MergeType
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.BackupInspectionStatus
import com.catholicstudio.bibleverseposter.domain.model.RestorePreview
import com.example.R
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackupRestorePreviewOverlay(
    state: BackupRestoreUiState,
    onDismissPreview: () -> Unit,
    onToggleRestorePreferences: (Boolean) -> Unit,
    onRequestRestoreConfirmation: () -> Unit,
    onDismissRestoreConfirmation: () -> Unit,
    onConfirmExecuteRestore: () -> Unit
) {
    val preview = state.restorePreview
    if (state.showPreviewSheet && preview != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { if (!state.isBusy) onDismissPreview() },
            sheetState = sheetState
        ) {
            BackupRestorePreviewSheetContent(
                preview = preview,
                restorePreferencesChecked = state.restorePreferencesChecked,
                canConfirmRestore = preview.isEligibleToRestore && !state.isBusy && !state.hasPendingRecovery,
                onDismissPreview = onDismissPreview,
                onToggleRestorePreferences = onToggleRestorePreferences,
                onRequestRestoreConfirmation = onRequestRestoreConfirmation
            )
        }
    }

    if (state.showConfirmRestoreDialog && preview != null && preview.isEligibleToRestore) {
        RestoreConfirmationDialog(
            preview = preview,
            restorePreferences = state.restorePreferencesChecked,
            onDismiss = onDismissRestoreConfirmation,
            onConfirm = onConfirmExecuteRestore
        )
    }
}

@Composable
private fun BackupRestorePreviewSheetContent(
    preview: RestorePreview,
    restorePreferencesChecked: Boolean,
    canConfirmRestore: Boolean,
    onDismissPreview: () -> Unit,
    onToggleRestorePreferences: (Boolean) -> Unit,
    onRequestRestoreConfirmation: () -> Unit
) {
    val formattedCreatedDate = remember(preview.backupCreatedAtEpochMs) {
        preview.backupCreatedAtEpochMs?.let { epochMs ->
            runCatching {
                DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
                    .withZone(ZoneId.systemDefault())
                    .format(Instant.ofEpochMilli(epochMs))
            }.getOrNull()
        }
    }

    val (statusLabelRes, statusContainerColor, statusContentColor, statusIcon) = when (preview.inspectionStatus) {
        BackupInspectionStatus.VALID -> Quad(
            R.string.backup_preview_status_valid,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Outlined.CheckCircle
        )
        BackupInspectionStatus.VALID_WITH_WARNINGS -> Quad(
            R.string.backup_preview_status_warnings,
            MaterialTheme.colorScheme.tertiaryContainer,
            MaterialTheme.colorScheme.onTertiaryContainer,
            Icons.Outlined.WarningAmber
        )
        BackupInspectionStatus.UNSUPPORTED_VERSION -> Quad(
            R.string.backup_preview_status_unsupported,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline
        )
        BackupInspectionStatus.INVALID_OR_UNSAFE -> Quad(
            R.string.backup_preview_status_invalid,
            MaterialTheme.colorScheme.errorContainer,
            MaterialTheme.colorScheme.onErrorContainer,
            Icons.Outlined.ErrorOutline
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp)
            .testTag("backup_preview_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = stringResource(R.string.backup_preview_sheet_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = onDismissPreview,
                modifier = Modifier.testTag("backup_preview_close_icon_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.Close,
                    contentDescription = stringResource(R.string.backup_close_action)
                )
            }
        }

        // Inspection Status Pill + Archive Metadata
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("backup_preview_status_badge"),
            shape = MaterialTheme.shapes.medium,
            color = statusContainerColor
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = statusIcon,
                        contentDescription = null,
                        tint = statusContentColor
                    )
                    Text(
                        text = stringResource(statusLabelRes),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusContentColor
                    )
                }
                val metaParts = buildList {
                    preview.backupFormatVersion?.let {
                        add(stringResource(R.string.backup_preview_meta_version, it))
                    }
                    preview.appVersionName?.takeIf { it.isNotBlank() }?.let {
                        add(stringResource(R.string.backup_preview_meta_app_version, it))
                    }
                    formattedCreatedDate?.let {
                        add(stringResource(R.string.backup_preview_meta_created, it))
                    }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        text = metaParts.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = statusContentColor
                    )
                }
            }
        }

        // Blocking errors (if archive invalid or unsupported version)
        if (preview.blockingErrors.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backup_preview_errors_card"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.backup_preview_errors_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                    preview.blockingErrors.forEach { rawError ->
                        Text(
                            text = "• ${BackupUiMessageMapper.sanitizeDiagnosticText(rawError)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                }
            }
        }

        // Warnings (shown whenever warnings exist)
        if (preview.warnings.isNotEmpty()) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backup_preview_warnings_card"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.65f)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.backup_preview_warnings_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                    preview.warnings.forEach { rawWarning ->
                        Text(
                            text = "• ${BackupUiMessageMapper.sanitizeDiagnosticText(rawWarning)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
            }
        }

        if (preview.isEligibleToRestore) {
            // Merge-only policy + Active draft protection callout
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backup_preview_merge_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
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
                            imageVector = Icons.AutoMirrored.Outlined.MergeType,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = stringResource(R.string.backup_preview_merge_only_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = stringResource(R.string.backup_preview_merge_only_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.testTag("backup_preview_active_draft_note")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (preview.hasExistingActiveDraft) {
                                stringResource(R.string.backup_preview_active_draft_protected)
                            } else {
                                stringResource(R.string.backup_preview_no_active_draft)
                            },
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            // Merge counts breakdown
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("backup_preview_counts_card"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.backup_preview_counts_title),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.backup_preview_row_posters,
                            preview.postersToImportCount,
                            preview.postersSkippedDuplicateCount,
                            preview.postersRemappedCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.backup_preview_row_drafts,
                            preview.draftsToImportCount,
                            preview.draftsSkippedDuplicateCount,
                            preview.draftsRemappedCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            R.string.backup_preview_row_backgrounds,
                            preview.importedBackgroundsToImportCount,
                            preview.importedBackgroundsReusedCount,
                            preview.importedBackgroundsRemappedCount
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            // Optional preferences restore checkbox (unchecked by default)
            if (preview.preferencesAvailable && preview.preferencesSummary != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.backup_preview_prefs_section_title),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(
                                R.string.backup_preview_prefs_summary,
                                preview.preferencesSummary.themeMode,
                                preview.preferencesSummary.defaultAspectRatio,
                                preview.preferencesSummary.defaultLanguage
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clip(MaterialTheme.shapes.small)
                                .clickable { onToggleRestorePreferences(!restorePreferencesChecked) }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                checked = restorePreferencesChecked,
                                onCheckedChange = onToggleRestorePreferences,
                                modifier = Modifier.testTag("backup_preview_prefs_checkbox")
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column {
                                Text(
                                    text = stringResource(R.string.backup_preview_prefs_checkbox_label),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.backup_preview_prefs_checkbox_helper),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            if (preview.skippedItems.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.backup_preview_notes_title),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        preview.skippedItems.forEach { note ->
                            Text(
                                text = "• ${BackupUiMessageMapper.sanitizeDiagnosticText(note)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onDismissPreview,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("backup_preview_close_button")
            ) {
                Text(stringResource(R.string.backup_close_action))
            }

            Button(
                onClick = onRequestRestoreConfirmation,
                enabled = canConfirmRestore,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("backup_preview_restore_button")
            ) {
                Text(stringResource(R.string.backup_preview_restore_button))
            }
        }
    }
}

@Composable
private fun RestoreConfirmationDialog(
    preview: RestorePreview,
    restorePreferences: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("backup_confirm_dialog"),
        title = {
            Text(stringResource(R.string.backup_confirm_dialog_title))
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = stringResource(
                        R.string.backup_confirm_dialog_body,
                        preview.postersToImportCount,
                        preview.draftsToImportCount,
                        preview.importedBackgroundsToImportCount
                    ),
                    style = MaterialTheme.typography.bodyMedium
                )
                if (preview.totalRemappedRecords > 0) {
                    Text(
                        text = stringResource(
                            R.string.backup_confirm_dialog_remapped_note,
                            preview.totalRemappedRecords
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = if (restorePreferences) {
                        stringResource(R.string.backup_confirm_dialog_prefs_on)
                    } else {
                        stringResource(R.string.backup_confirm_dialog_prefs_off)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (restorePreferences) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("backup_confirm_restore_button")
            ) {
                Text(stringResource(R.string.backup_confirm_action))
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("backup_confirm_cancel_button")
            ) {
                Text(stringResource(R.string.create_cancel_action))
            }
        }
    )
}

private data class Quad<A, B, C, D>(
    val first: A,
    val second: B,
    val third: C,
    val fourth: D
)
