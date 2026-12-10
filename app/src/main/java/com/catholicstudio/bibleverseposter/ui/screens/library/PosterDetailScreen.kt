package com.catholicstudio.bibleverseposter.ui.screens.library

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.SavedPoster
import com.catholicstudio.bibleverseposter.ui.components.ExportAndShareSheet
import com.catholicstudio.bibleverseposter.ui.components.PosterCanvasSurface
import com.example.R
import java.text.DateFormat
import java.util.Date

@Composable
fun PosterDetailScreen(
    uiState: PosterDetailUiState,
    shareHelper: PosterShareHelper? = null,
    onBackClick: () -> Unit,
    onEditClick: (Long) -> Unit,
    onToggleFavorite: () -> Unit,
    onRequestRename: () -> Unit,
    onRenameInputChanged: (String) -> Unit,
    onDismissRename: () -> Unit,
    onConfirmRename: () -> Unit,
    onDuplicateClick: () -> Unit,
    onRequestDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissFeedback: () -> Unit,
    onOpenExportSheet: () -> Unit,
    onDismissExportSheet: () -> Unit,
    onExportToPictures: () -> Unit,
    onExportToDocumentUri: (Uri) -> Unit,
    onSharePoster: () -> Unit,
    onDocumentPickerLaunched: () -> Unit,
    onShareIntentConsumed: () -> Unit,
    onReportExportError: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    BackHandler { onBackClick() }

    // Allow direct "Share" button on detail screen to launch Android Sharesheet even when sheet is closed
    LaunchedEffect(uiState.exportSheetState.pendingShareIntent, uiState.exportSheetState.isVisible) {
        if (!uiState.exportSheetState.isVisible) {
            val intent = uiState.exportSheetState.pendingShareIntent ?: return@LaunchedEffect
            onShareIntentConsumed()
            runCatching {
                context.startActivity(intent)
            }.onFailure {
                onReportExportError(context.getString(R.string.share_error_no_target))
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("poster_detail_screen")
    ) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Column {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.detail_back_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Text(
                        text = uiState.poster?.title ?: stringResource(R.string.detail_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.poster != null) {
                        IconButton(
                            onClick = onToggleFavorite,
                            modifier = Modifier.testTag("detail_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (uiState.poster.isFavorite) {
                                    Icons.Filled.Favorite
                                } else {
                                    Icons.Outlined.FavoriteBorder
                                },
                                contentDescription = stringResource(
                                    if (uiState.poster.isFavorite) {
                                        R.string.library_action_unfavorite
                                    } else {
                                        R.string.library_action_favorite
                                    }
                                ),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (uiState.notFound || uiState.poster == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.detail_not_found),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Button(
                        onClick = onBackClick,
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text(stringResource(R.string.editor_not_found_back))
                    }
                }
            }
        } else {
            val poster = uiState.poster
            val scrollState = rememberScrollState()
            val dateFormatter = remember {
                DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
            }
            val createdLabel = remember(poster.createdAtEpochMs) {
                dateFormatter.format(Date(poster.createdAtEpochMs))
            }
            val modifiedLabel = remember(poster.updatedAtEpochMs) {
                dateFormatter.format(Date(poster.updatedAtEpochMs))
            }
            val dimensions = SavedPoster.resolveExportDimensions(poster.editorState)

            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 680.dp)
                        .verticalScroll(scrollState)
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    if (uiState.feedbackMessage != null) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = uiState.feedbackMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = onDismissFeedback) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = stringResource(R.string.dismiss_message_cd),
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                    }

                    // Live Canvas Preview
                    val aspectRatio = poster.editorState.resolveAspectRatioValue()
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth(if (aspectRatio < 0.85f) 0.82f else 1f)
                                .aspectRatio(aspectRatio),
                            shape = MaterialTheme.shapes.medium,
                            shadowElevation = 4.dp,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            PosterCanvasSurface(
                                draft = poster.toEditableDraft(),
                                backgroundItem = uiState.backgroundItem,
                                editorState = poster.editorState,
                                selectedBlockTarget = null,
                                showAlignmentGuides = false,
                                snapVerticalCenter = false,
                                snapHorizontalCenter = false,
                                isInteractive = false,
                                stockReloadTrigger = uiState.stockReloadTrigger,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    // Primary Actions: Edit, Export PNG, Share
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onEditClick(poster.id) },
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_edit_button")
                        ) {
                            Icon(Icons.Default.Edit, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_edit))
                        }
                        FilledTonalButton(
                            onClick = onOpenExportSheet,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_export_button")
                        ) {
                            Icon(Icons.Default.Download, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_export_png))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onSharePoster,
                            enabled = !uiState.exportSheetState.isSharing,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_share_button")
                        ) {
                            Icon(Icons.Default.Share, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_share))
                        }
                        OutlinedButton(
                            onClick = onRequestRename,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_rename_button")
                        ) {
                            Icon(Icons.Outlined.DriveFileRenameOutline, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_rename))
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onDuplicateClick,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_duplicate_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_duplicate))
                        }
                        OutlinedButton(
                            onClick = onRequestDelete,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            ),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("detail_delete_button")
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.detail_action_delete))
                        }
                    }

                    // Metadata Card
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_reference),
                                value = poster.reference.ifBlank { "—" }
                            )
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_language),
                                value = poster.language
                            )
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_ratio),
                                value = "${poster.editorState.aspectRatio.label} (${dimensions.label})"
                            )
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_created),
                                value = createdLabel
                            )
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_modified),
                                value = modifiedLabel
                            )
                            DetailMetadataRow(
                                label = stringResource(R.string.detail_meta_export),
                                value = if (!poster.exportedGalleryUri.isNullOrBlank() ||
                                    !poster.exportedImagePath.isNullOrBlank()
                                ) {
                                    stringResource(R.string.detail_export_available)
                                } else {
                                    stringResource(R.string.detail_export_not_yet)
                                }
                            )
                            val stockItem = uiState.backgroundItem as? PosterBackgroundItem.Stock
                            if (stockItem != null) {
                                DetailMetadataRow(
                                    label = stringResource(R.string.detail_meta_attribution),
                                    value = stockItem.attribution
                                )
                                DetailMetadataRow(
                                    label = stringResource(R.string.detail_meta_license),
                                    value = "${stockItem.metadata.provider.displayName} • ${stockItem.licenseInfo}"
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                }
            }
        }
    }

    if (uiState.showRenameDialog) {
        AlertDialog(
            onDismissRequest = onDismissRename,
            title = { Text(stringResource(R.string.library_rename_dialog_title)) },
            text = {
                OutlinedTextField(
                    value = uiState.renameInputText,
                    onValueChange = onRenameInputChanged,
                    label = { Text(stringResource(R.string.library_rename_label)) },
                    singleLine = true,
                    isError = uiState.renameError != null,
                    supportingText = uiState.renameError?.let { err -> { Text(err) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("detail_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmRename,
                    modifier = Modifier.testTag("detail_rename_confirm")
                ) {
                    Text(stringResource(R.string.library_rename_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissRename) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    if (uiState.showDeleteDialog && uiState.poster != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.library_delete_dialog_title)) },
            text = {
                Text(stringResource(R.string.library_delete_dialog_body, uiState.poster.title))
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("detail_delete_confirm")
                ) {
                    Text(stringResource(R.string.library_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissDelete) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    ExportAndShareSheet(
        state = uiState.exportSheetState,
        shareHelper = shareHelper,
        onDismiss = onDismissExportSheet,
        onExportToPictures = onExportToPictures,
        onExportToDocumentUri = onExportToDocumentUri,
        onSharePoster = onSharePoster,
        onDocumentPickerLaunched = onDocumentPickerLaunched,
        onShareIntentConsumed = onShareIntentConsumed,
        onReportActionError = onReportExportError
    )
}

@Composable
private fun DetailMetadataRow(
    label: String,
    value: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.42f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(0.58f)
        )
    }
}
