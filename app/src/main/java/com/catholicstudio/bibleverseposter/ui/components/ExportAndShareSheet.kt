package com.catholicstudio.bibleverseposter.ui.components

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.domain.model.ExportDimensions
import com.example.R

data class ExportSheetState(
    val isVisible: Boolean = false,
    val dimensions: ExportDimensions = ExportDimensions(1080, 1350),
    val defaultFileName: String = "bible_verse_poster.png",
    val isExporting: Boolean = false,
    val isSharing: Boolean = false,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
    val exportedContentUri: Uri? = null,
    val pendingDocumentPickerName: String? = null,
    val pendingShareIntent: Intent? = null,
    val attributionText: String? = null
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportAndShareSheet(
    state: ExportSheetState,
    shareHelper: PosterShareHelper?,
    onDismiss: () -> Unit,
    onExportToPictures: () -> Unit,
    onExportToDocumentUri: (Uri) -> Unit,
    onSharePoster: () -> Unit,
    onDocumentPickerLaunched: () -> Unit,
    onShareIntentConsumed: () -> Unit,
    onReportActionError: (String) -> Unit
) {
    val context = LocalContext.current

    val createDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("image/png")
    ) { uri ->
        if (uri != null) {
            onExportToDocumentUri(uri)
        }
    }

    LaunchedEffect(state.pendingDocumentPickerName) {
        val suggestedName = state.pendingDocumentPickerName ?: return@LaunchedEffect
        onDocumentPickerLaunched()
        runCatching {
            createDocumentLauncher.launch(suggestedName)
        }.onFailure {
            onReportActionError(context.getString(R.string.export_error_no_picker))
        }
    }

    LaunchedEffect(state.pendingShareIntent) {
        val intent = state.pendingShareIntent ?: return@LaunchedEffect
        onShareIntentConsumed()
        runCatching {
            context.startActivity(intent)
        }.onFailure {
            onReportActionError(context.getString(R.string.share_error_no_target))
        }
    }

    if (!state.isVisible) return

    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .testTag("export_share_sheet"),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.export_sheet_title),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("export_sheet_close_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.dismiss_message_cd)
                    )
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = MaterialTheme.shapes.small
            ) {
                Text(
                    text = stringResource(
                        R.string.export_resolution_badge,
                        state.dimensions.label
                    ),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }

            if (!state.attributionText.isNullOrBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("export_stock_attribution_banner")
                ) {
                    Text(
                        text = stringResource(
                            R.string.export_stock_attribution_label,
                            state.attributionText
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            if (state.isExporting || state.isSharing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Text(
                        text = if (state.isSharing) {
                            stringResource(R.string.export_progress_sharing)
                        } else {
                            stringResource(R.string.export_progress_rendering)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.statusMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Text(
                                text = state.statusMessage,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (state.exportedContentUri != null && shareHelper != null) {
                            FilledTonalButton(
                                onClick = {
                                    val viewIntent = shareHelper.createViewImageIntent(
                                        state.exportedContentUri
                                    )
                                    runCatching {
                                        context.startActivity(viewIntent)
                                    }.onFailure {
                                        onReportActionError(
                                            context.getString(R.string.export_error_open_image)
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("export_open_image_button")
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(stringResource(R.string.export_open_image_action))
                            }
                        }
                    }
                }
            }

            if (state.errorMessage != null) {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.errorMessage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            val busy = state.isExporting || state.isSharing
            Button(
                onClick = onExportToPictures,
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("export_save_pictures_button")
            ) {
                Icon(Icons.Default.Download, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.export_save_pictures_action))
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        createDocumentLauncher.launch(state.defaultFileName)
                    }.onFailure {
                        onReportActionError(context.getString(R.string.export_error_no_picker))
                    }
                },
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("export_choose_location_button")
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.export_choose_location_action))
            }

            FilledTonalButton(
                onClick = onSharePoster,
                enabled = !busy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("export_share_button")
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text(stringResource(R.string.export_share_png_action))
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}
