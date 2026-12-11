package com.catholicstudio.bibleverseposter.ui.screens.themes

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.BackgroundCategory
import com.catholicstudio.bibleverseposter.domain.model.ImportedBackground
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.stock.StockImageSelectionHandoff
import com.catholicstudio.bibleverseposter.ui.components.PosterBackgroundSurface
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.R

@Composable
fun BackgroundThemesScreen(
    uiState: BackgroundThemesUiState,
    onFilterSelected: (BackgroundFilter) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onPreviewItem: (PosterBackgroundItem) -> Unit,
    onDismissPreview: () -> Unit,
    onSelectBackground: (PosterBackgroundItem) -> Unit,
    onImportUriSelected: (Uri) -> Unit,
    onRequestRename: (ImportedBackground) -> Unit,
    onRenameInputChanged: (String) -> Unit,
    onConfirmRename: () -> Unit,
    onDismissRename: () -> Unit,
    onRequestDelete: (ImportedBackground) -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissDelete: () -> Unit,
    onDismissFeedback: () -> Unit,
    onOpenStockBrowser: (() -> Unit)? = null,
    pendingStockHandoff: StockImageSelectionHandoff? = null,
    onDismissStockHandoff: () -> Unit = {},
    onProcessStockHandoff: ((StockImageSelectionHandoff, () -> Unit) -> Unit)? = null,
    onRetryStockHandoff: () -> Unit = {},
    onCancelStockHandoff: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    LaunchedEffect(pendingStockHandoff, onProcessStockHandoff) {
        if (pendingStockHandoff != null && onProcessStockHandoff != null) {
            onProcessStockHandoff(pendingStockHandoff, onDismissStockHandoff)
        }
    }
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImportUriSelected(uri)
        }
    }

    val launchPhotoPicker: () -> Unit = {
        photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
        )
    }

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 760.dp)
                .testTag("themes_grid"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(key = "header", span = { GridItemSpan(maxLineSpan) }, contentType = "header") {
                StudioSectionHeader(
                    title = stringResource(R.string.themes_screen_title),
                    subtitle = stringResource(R.string.themes_screen_subtitle),
                    badgeText = stringResource(R.string.themes_badge, uiState.totalAvailableCount)
                )
            }

            item(key = "search_and_import", span = { GridItemSpan(maxLineSpan) }, contentType = "search_and_import") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = uiState.searchQuery,
                        onValueChange = onSearchQueryChanged,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("themes_search_input"),
                        placeholder = { Text(stringResource(R.string.themes_search_placeholder)) },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Outlined.Search,
                                contentDescription = stringResource(R.string.themes_search_placeholder)
                            )
                        },
                        trailingIcon = {
                            if (uiState.searchQuery.isNotEmpty()) {
                                IconButton(
                                    onClick = { onSearchQueryChanged("") },
                                    modifier = Modifier.testTag("themes_search_clear")
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Close,
                                        contentDescription = stringResource(R.string.themes_search_clear_cd)
                                    )
                                }
                            }
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = launchPhotoPicker,
                            enabled = !uiState.isImporting,
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("themes_import_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        ) {
                            if (uiState.isImporting) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.themes_importing_label),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Outlined.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.themes_import_button),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }

                        if (onOpenStockBrowser != null) {
                            OutlinedButton(
                                onClick = onOpenStockBrowser,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("themes_browse_stock_button"),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.ImageSearch,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.themes_browse_stock_button),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            item(key = "category_chips", span = { GridItemSpan(maxLineSpan) }, contentType = "category_chips") {
                LazyRow(
                    modifier = Modifier.testTag("themes_chip_row"),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp)
                ) {
                    item(key = "all") {
                        FilterChip(
                            selected = uiState.selectedFilter == BackgroundFilter.ALL,
                            onClick = { onFilterSelected(BackgroundFilter.ALL) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("themes_filter_all"),
                            label = { Text(stringResource(R.string.themes_filter_all)) },
                            colors = filterChipColors()
                        )
                    }
                    item(key = "imported") {
                        FilterChip(
                            selected = uiState.selectedFilter == BackgroundFilter.IMPORTED,
                            onClick = { onFilterSelected(BackgroundFilter.IMPORTED) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("themes_filter_imported"),
                            label = {
                                Text(
                                    stringResource(
                                        R.string.themes_filter_imported,
                                        uiState.importedCount
                                    )
                                )
                            },
                            colors = filterChipColors()
                        )
                    }
                    val categoryFilters = listOf(
                        BackgroundFilter.CLASSIC_CATHOLIC to R.string.themes_cat_classic,
                        BackgroundFilter.HEAVENLY_CINEMATIC to R.string.themes_cat_heavenly,
                        BackgroundFilter.FLORAL_BOTANICAL to R.string.themes_cat_floral,
                        BackgroundFilter.DARK_ELEGANT to R.string.themes_cat_dark,
                        BackgroundFilter.NATURE_LANDSCAPE to R.string.themes_cat_nature,
                        BackgroundFilter.SACRED_ART to R.string.themes_cat_sacred
                    )
                    items(categoryFilters, key = { it.first.name }) { (filter, labelRes) ->
                        FilterChip(
                            selected = uiState.selectedFilter == filter,
                            onClick = { onFilterSelected(filter) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("themes_filter_${filter.name.lowercase()}"),
                            label = { Text(stringResource(labelRes)) },
                            colors = filterChipColors()
                        )
                    }
                }
            }

            if (pendingStockHandoff != null &&
                uiState.stockProcessing is StockProcessingUiState.Idle &&
                onProcessStockHandoff == null
            ) {
                item(key = "stock_handoff_banner", span = { GridItemSpan(maxLineSpan) }) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("themes_stock_handoff_banner"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ImageSearch,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(
                                    R.string.themes_stock_handoff_banner,
                                    pendingStockHandoff.attributionText,
                                    pendingStockHandoff.stockImage.provider.displayName
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onDismissStockHandoff,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.create_dismiss_action))
                            }
                        }
                    }
                }
            }

            if (uiState.feedback != null) {
                item(key = "feedback_banner", span = { GridItemSpan(maxLineSpan) }) {
                    ThemesFeedbackBanner(
                        feedback = uiState.feedback,
                        onDismiss = onDismissFeedback
                    )
                }
            }

            if (uiState.visibleItems.isEmpty()) {
                item(key = "empty_state", span = { GridItemSpan(maxLineSpan) }, contentType = "empty_state") {
                    val isEmptyImported = uiState.selectedFilter == BackgroundFilter.IMPORTED &&
                        uiState.importedCount == 0 &&
                        uiState.searchQuery.isBlank()
                    ThemesEmptyStateCard(
                        isEmptyImported = isEmptyImported,
                        onImportClick = launchPhotoPicker
                    )
                }
            } else {
                items(
                    items = uiState.visibleItems,
                    key = { it.id },
                    contentType = { "background_card" }
                ) { item ->
                    val isSelected = item.id == uiState.selectedBackgroundId
                    BackgroundGridCard(
                        item = item,
                        isSelected = isSelected,
                        onCardClick = { onPreviewItem(item) },
                        onSelectClick = { onSelectBackground(item) }
                    )
                }
            }

            item(key = "footer_note", span = { GridItemSpan(maxLineSpan) }, contentType = "footer_note") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = stringResource(R.string.themes_footer_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(16.dp)
                    )
                }
            }
        }
    }

    uiState.previewItem?.let { previewItem ->
        BackgroundDetailDialog(
            item = previewItem,
            isSelected = previewItem.id == uiState.selectedBackgroundId,
            onDismiss = onDismissPreview,
            onSelect = { onSelectBackground(previewItem) },
            onRename = if (previewItem is PosterBackgroundItem.Imported) {
                { onRequestRename(previewItem.imported) }
            } else {
                null
            },
            onDelete = if (previewItem is PosterBackgroundItem.Imported) {
                { onRequestDelete(previewItem.imported) }
            } else {
                null
            }
        )
    }

    uiState.renameTarget?.let {
        AlertDialog(
            onDismissRequest = onDismissRename,
            title = { Text(stringResource(R.string.themes_rename_title)) },
            text = {
                OutlinedTextField(
                    value = uiState.renameInputText,
                    onValueChange = onRenameInputChanged,
                    label = { Text(stringResource(R.string.themes_rename_label)) },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("themes_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmRename,
                    enabled = uiState.renameInputText.isNotBlank(),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("themes_rename_confirm")
                ) {
                    Text(stringResource(R.string.themes_rename_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissRename,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    uiState.deleteConfirmation?.let { deleteState ->
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.themes_delete_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = stringResource(
                            R.string.themes_delete_body,
                            deleteState.imported.displayName
                        )
                    )
                    if (deleteState.usageCheck.isReferenced) {
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Text(
                                text = stringResource(
                                    R.string.themes_delete_referenced_warning,
                                    deleteState.usageCheck.draftCount,
                                    deleteState.usageCheck.savedPosterCount
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier
                                    .padding(10.dp)
                                    .testTag("themes_delete_referenced_warning")
                            )
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("themes_delete_confirm")
                ) {
                    Text(stringResource(R.string.themes_delete_confirm))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissDelete,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    when (val stockState = uiState.stockProcessing) {
        StockProcessingUiState.Idle -> Unit
        is StockProcessingUiState.Processing -> {
            AlertDialog(
                onDismissRequest = onCancelStockHandoff,
                modifier = Modifier.testTag("themes_stock_processing_card"),
                title = { Text(stringResource(R.string.themes_stock_processing_title)) },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        Text(
                            text = stringResource(
                                R.string.themes_stock_processing_body,
                                stockState.handoff.attributionText,
                                stockState.handoff.stockImage.provider.displayName
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = onCancelStockHandoff,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("themes_stock_cancel_processing_button")
                    ) {
                        Text(stringResource(R.string.themes_stock_cancel_action))
                    }
                }
            )
        }
        is StockProcessingUiState.Error -> {
            AlertDialog(
                onDismissRequest = onCancelStockHandoff,
                modifier = Modifier.testTag("themes_stock_error_card"),
                title = { Text(stockState.title) },
                text = { Text(stockState.message) },
                confirmButton = {
                    Button(
                        onClick = onRetryStockHandoff,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("themes_stock_retry_button")
                    ) {
                        Text(stringResource(R.string.themes_stock_retry_action))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = onCancelStockHandoff,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("themes_stock_cancel_button")
                    ) {
                        Text(stringResource(R.string.themes_stock_cancel_action))
                    }
                }
            )
        }
    }
}

@Composable
private fun filterChipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
)

@Composable
private fun BackgroundGridCard(
    item: PosterBackgroundItem,
    isSelected: Boolean,
    onCardClick: () -> Unit,
    onSelectClick: () -> Unit
) {
    val borderStroke = if (isSelected) {
        BorderStroke(2.dp, MaterialTheme.colorScheme.primary)
    } else {
        BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("themes_card_${item.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = borderStroke,
        elevation = CardDefaults.cardElevation(defaultElevation = if (isSelected) 3.dp else 1.dp)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.95f)
                    .clip(MaterialTheme.shapes.small)
            ) {
                PosterBackgroundSurface(
                    item = item,
                    useThumbnailForImported = true,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(onClick = onCardClick)
                )
                if (isSelected) {
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp)
                            .testTag("themes_selected_badge_${item.id}"),
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.primary
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = stringResource(R.string.themes_selected_badge),
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = stringResource(R.string.themes_selected_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = item.displayName,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = categoryLabelForItem(item),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = onSelectClick,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("themes_select_button_${item.id}")
            ) {
                Text(
                    text = if (isSelected) {
                        stringResource(R.string.themes_selected_badge)
                    } else {
                        stringResource(R.string.themes_detail_select_button)
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun BackgroundDetailDialog(
    item: PosterBackgroundItem,
    isSelected: Boolean,
    onDismiss: () -> Unit,
    onSelect: () -> Unit,
    onRename: (() -> Unit)?,
    onDelete: (() -> Unit)?
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = item.displayName,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                PosterBackgroundSurface(
                    item = item,
                    useThumbnailForImported = false,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(MaterialTheme.shapes.medium)
                )

                if (item is PosterBackgroundItem.BuiltIn) {
                    Text(
                        text = item.design.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                DetailMetaLine(
                    label = stringResource(R.string.themes_detail_category_label),
                    value = categoryLabelForItem(item)
                )
                DetailMetaLine(
                    label = stringResource(R.string.themes_detail_source_label),
                    value = item.attribution
                )
                DetailMetaLine(
                    label = stringResource(R.string.themes_detail_license_label),
                    value = item.licenseInfo
                )
                if (item is PosterBackgroundItem.Imported) {
                    DetailMetaLine(
                        label = stringResource(R.string.themes_detail_dimensions_label),
                        value = "${item.imported.widthPx} × ${item.imported.heightPx} (${item.imported.fileFormat})"
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onRename != null) {
                            OutlinedButton(
                                onClick = onRename,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("themes_detail_rename_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.themes_detail_rename_button))
                            }
                        }
                        if (onDelete != null) {
                            OutlinedButton(
                                onClick = onDelete,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("themes_detail_delete_button"),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.error
                                )
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.themes_detail_delete_button))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onSelect,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("themes_detail_select_button")
            ) {
                Text(
                    text = if (isSelected) {
                        stringResource(R.string.themes_detail_selected_button)
                    } else {
                        stringResource(R.string.themes_detail_select_button)
                    }
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.themes_detail_close_button))
            }
        }
    )
}

@Composable
private fun DetailMetaLine(label: String, value: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.tertiary
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun ThemesFeedbackBanner(
    feedback: ThemesFeedback,
    onDismiss: () -> Unit
) {
    val isError = feedback is ThemesFeedback.Error
    val message = when (feedback) {
        is ThemesFeedback.BackgroundSelected -> stringResource(
            R.string.themes_selection_saved_feedback,
            feedback.displayName
        )
        is ThemesFeedback.ImportSucceeded -> stringResource(
            R.string.themes_import_success_feedback,
            feedback.displayName
        )
        is ThemesFeedback.Error -> feedback.message
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("themes_feedback_banner"),
        shape = MaterialTheme.shapes.medium,
        color = if (isError) {
            MaterialTheme.colorScheme.errorContainer
        } else {
            MaterialTheme.colorScheme.primaryContainer
        },
        border = BorderStroke(
            1.dp,
            if (isError) {
                MaterialTheme.colorScheme.error.copy(alpha = 0.4f)
            } else {
                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
            }
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isError) Icons.Outlined.ErrorOutline else Icons.Filled.CheckCircle,
                contentDescription = message,
                tint = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                }
            )
            Spacer(modifier = Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (isError) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onPrimaryContainer
                },
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.create_dismiss_action))
            }
        }
    }
}

@Composable
private fun ThemesEmptyStateCard(
    isEmptyImported: Boolean,
    onImportClick: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = if (isEmptyImported) Icons.Outlined.AddPhotoAlternate else Icons.Outlined.Palette,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = stringResource(
                    if (isEmptyImported) R.string.themes_empty_imported_title else R.string.themes_empty_search_title
                ),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(
                    if (isEmptyImported) R.string.themes_empty_imported_body else R.string.themes_empty_search_body
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (isEmptyImported) {
                OutlinedButton(
                    onClick = onImportClick,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.themes_import_button))
                }
            }
        }
    }
}

@Composable
private fun categoryLabelForItem(item: PosterBackgroundItem): String {
    return when (item) {
        is PosterBackgroundItem.Imported -> stringResource(R.string.themes_imported_category)
        is PosterBackgroundItem.BuiltIn -> stringResource(categoryTitleRes(item.design.category))
        is PosterBackgroundItem.Stock -> item.metadata.provider.displayName
    }
}

@StringRes
private fun categoryTitleRes(category: BackgroundCategory): Int = when (category) {
    BackgroundCategory.CLASSIC_CATHOLIC -> R.string.themes_cat_classic
    BackgroundCategory.HEAVENLY_CINEMATIC -> R.string.themes_cat_heavenly
    BackgroundCategory.FLORAL_BOTANICAL -> R.string.themes_cat_floral
    BackgroundCategory.DARK_ELEGANT -> R.string.themes_cat_dark
    BackgroundCategory.NATURE_LANDSCAPE -> R.string.themes_cat_nature
    BackgroundCategory.SACRED_ART -> R.string.themes_cat_sacred
}
