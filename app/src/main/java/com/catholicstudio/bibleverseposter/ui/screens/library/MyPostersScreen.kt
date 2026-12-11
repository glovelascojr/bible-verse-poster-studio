package com.catholicstudio.bibleverseposter.ui.screens.library

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.outlined.DriveFileRenameOutline
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.PosterDraftSummary
import com.catholicstudio.bibleverseposter.domain.model.PosterSortOption
import com.catholicstudio.bibleverseposter.ui.components.BackgroundBitmapCache
import com.catholicstudio.bibleverseposter.ui.components.EmptyArchiveIllustration
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.R

@Composable
fun MyPostersScreen(
    uiState: MyPostersUiState,
    onSearchQueryChanged: (String) -> Unit,
    onFavoritesFilterSelected: (Boolean) -> Unit,
    onSortOptionSelected: (PosterSortOption) -> Unit,
    onPosterClick: (Long) -> Unit,
    onEditPosterClick: (Long) -> Unit,
    onToggleFavorite: (PosterDraftSummary) -> Unit,
    onRequestRename: (PosterDraftSummary) -> Unit,
    onRenameInputChanged: (String) -> Unit,
    onDismissRename: () -> Unit,
    onConfirmRename: () -> Unit,
    onDuplicatePoster: (PosterDraftSummary) -> Unit,
    onRequestDelete: (PosterDraftSummary) -> Unit,
    onDismissDelete: () -> Unit,
    onConfirmDelete: () -> Unit,
    onDismissFeedback: () -> Unit,
    onCreatePosterClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isFilterActive = uiState.searchQuery.isNotBlank() || uiState.favoritesOnly

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 720.dp)
                .testTag("library_grid"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item(
                key = "header",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "header"
            ) {
                StudioSectionHeader(
                    title = stringResource(R.string.library_screen_title),
                    subtitle = stringResource(R.string.library_screen_subtitle),
                    badgeText = stringResource(R.string.library_badge, uiState.totalPosterCount)
                )
            }

            if (uiState.feedbackMessage != null) {
                item(
                    key = "feedback_banner",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "feedback_banner"
                ) {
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
            }

            item(
                key = "search_bar",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "search_bar"
            ) {
                OutlinedTextField(
                    value = uiState.searchQuery,
                    onValueChange = onSearchQueryChanged,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("library_search_input"),
                    placeholder = { Text(stringResource(R.string.library_search_placeholder)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Search,
                            contentDescription = stringResource(R.string.library_search_placeholder)
                        )
                    },
                    trailingIcon = {
                        if (uiState.searchQuery.isNotEmpty()) {
                            IconButton(
                                onClick = { onSearchQueryChanged("") },
                                modifier = Modifier.testTag("library_search_clear")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = stringResource(R.string.library_search_clear_cd)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )
            }

            item(
                key = "filters_and_sort",
                span = { GridItemSpan(maxLineSpan) },
                contentType = "filters_and_sort"
            ) {
                LazyRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item(key = "filter_all") {
                        FilterChip(
                            selected = !uiState.favoritesOnly,
                            onClick = { onFavoritesFilterSelected(false) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("library_filter_all"),
                            label = { Text(stringResource(R.string.library_filter_all)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                    item(key = "filter_favorites") {
                        FilterChip(
                            selected = uiState.favoritesOnly,
                            onClick = { onFavoritesFilterSelected(true) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("library_filter_favorites"),
                            leadingIcon = {
                                Icon(
                                    imageVector = if (uiState.favoritesOnly) {
                                        Icons.Filled.Favorite
                                    } else {
                                        Icons.Outlined.FavoriteBorder
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            label = { Text(stringResource(R.string.library_filter_favorites)) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        )
                    }
                    item(key = "sort_recent") {
                        FilterChip(
                            selected = uiState.sortOption == PosterSortOption.RECENTLY_MODIFIED,
                            onClick = { onSortOptionSelected(PosterSortOption.RECENTLY_MODIFIED) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("library_sort_recent"),
                            label = { Text(stringResource(R.string.library_sort_recent)) }
                        )
                    }
                    item(key = "sort_created") {
                        FilterChip(
                            selected = uiState.sortOption == PosterSortOption.CREATION_DATE,
                            onClick = { onSortOptionSelected(PosterSortOption.CREATION_DATE) },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("library_sort_created"),
                            label = { Text(stringResource(R.string.library_sort_created)) }
                        )
                    }
                }
            }

            if (uiState.visiblePosters.isEmpty()) {
                item(
                    key = "empty_state",
                    span = { GridItemSpan(maxLineSpan) },
                    contentType = "empty_state"
                ) {
                    LibraryEmptyStateCard(
                        isFilteredEmpty = isFilterActive && uiState.totalPosterCount > 0,
                        onCreatePosterClick = onCreatePosterClick
                    )
                }
            } else {
                items(
                    items = uiState.visiblePosters,
                    key = { it.id },
                    contentType = { "poster_card" }
                ) { poster ->
                    PosterThumbnailCard(
                        poster = poster,
                        onPosterClick = { onPosterClick(poster.id) },
                        onEditClick = { onEditPosterClick(poster.id) },
                        onToggleFavorite = { onToggleFavorite(poster) },
                        onRenameClick = { onRequestRename(poster) },
                        onDuplicateClick = { onDuplicatePoster(poster) },
                        onDeleteClick = { onRequestDelete(poster) }
                    )
                }
            }
        }
    }

    val renameTarget = uiState.renameTarget
    if (renameTarget != null) {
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
                        .testTag("library_rename_input")
                )
            },
            confirmButton = {
                Button(
                    onClick = onConfirmRename,
                    modifier = Modifier.testTag("library_rename_confirm")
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

    val deleteTarget = uiState.deleteTarget
    if (deleteTarget != null) {
        AlertDialog(
            onDismissRequest = onDismissDelete,
            title = { Text(stringResource(R.string.library_delete_dialog_title)) },
            text = {
                Text(stringResource(R.string.library_delete_dialog_body, deleteTarget.title))
            },
            confirmButton = {
                Button(
                    onClick = onConfirmDelete,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("library_delete_confirm")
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
}

@Composable
private fun LibraryEmptyStateCard(
    isFilteredEmpty: Boolean,
    onCreatePosterClick: () -> Unit
) {
    val illustrationCd = stringResource(R.string.library_empty_illustration_cd)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            EmptyArchiveIllustration(
                modifier = Modifier
                    .size(width = 112.dp, height = 132.dp)
                    .semantics { contentDescription = illustrationCd }
            )

            Text(
                text = if (isFilteredEmpty) {
                    stringResource(R.string.library_empty_filtered_title)
                } else {
                    stringResource(R.string.library_empty_title)
                },
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (isFilteredEmpty) {
                    stringResource(R.string.library_empty_filtered_subtitle)
                } else {
                    stringResource(R.string.library_empty_subtitle)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            if (!isFilteredEmpty) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onCreatePosterClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("library_open_create_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text(text = stringResource(R.string.library_empty_cta))
                }
            }
        }
    }
}

@Composable
private fun PosterThumbnailCard(
    poster: PosterDraftSummary,
    onPosterClick: () -> Unit,
    onEditClick: () -> Unit,
    onToggleFavorite: () -> Unit,
    onRenameClick: () -> Unit,
    onDuplicateClick: () -> Unit,
    onDeleteClick: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val thumbnailBitmap by produceState<ImageBitmap?>(
        initialValue = null,
        key1 = poster.thumbnailPath
    ) {
        value = poster.thumbnailPath
            ?.takeIf { it.isNotBlank() }
            ?.let { BackgroundBitmapCache.loadSampled(it, 360) }
    }

    Card(
        onClick = onPosterClick,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("poster_card_${poster.id}"),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.8f),
                shape = MaterialTheme.shapes.small,
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f))
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    val bitmap = thumbnailBitmap
                    if (bitmap != null) {
                        Image(
                            bitmap = bitmap,
                            contentDescription = poster.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "“${poster.versePreview}”",
                                style = MaterialTheme.typography.bodySmall.copy(fontStyle = FontStyle.Italic),
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 5,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.86f),
                        shape = MaterialTheme.shapes.extraSmall,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp)
                    ) {
                        Text(
                            text = poster.aspectRatioLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = poster.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = poster.reference,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onToggleFavorite,
                    modifier = Modifier.testTag("poster_favorite_button_${poster.id}")
                ) {
                    Icon(
                        imageVector = if (poster.isFavorite) {
                            Icons.Filled.Favorite
                        } else {
                            Icons.Outlined.FavoriteBorder
                        },
                        contentDescription = stringResource(
                            if (poster.isFavorite) {
                                R.string.library_action_unfavorite
                            } else {
                                R.string.library_action_favorite
                            }
                        ),
                        tint = if (poster.isFavorite) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
                Box {
                    IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.testTag("poster_more_button_${poster.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = stringResource(
                                R.string.library_card_more_cd,
                                poster.title
                            )
                        )
                    }
                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false }
                    ) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_action_open)) },
                            leadingIcon = { Icon(Icons.Default.OpenInFull, null) },
                            onClick = {
                                menuExpanded = false
                                onPosterClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_action_edit)) },
                            leadingIcon = { Icon(Icons.Default.Edit, null) },
                            onClick = {
                                menuExpanded = false
                                onEditClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_action_rename)) },
                            leadingIcon = { Icon(Icons.Outlined.DriveFileRenameOutline, null) },
                            onClick = {
                                menuExpanded = false
                                onRenameClick()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.library_action_duplicate)) },
                            leadingIcon = { Icon(Icons.Default.ContentCopy, null) },
                            onClick = {
                                menuExpanded = false
                                onDuplicateClick()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = stringResource(R.string.library_action_delete),
                                    color = MaterialTheme.colorScheme.error
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDeleteClick()
                            }
                        )
                    }
                }
            }
        }
    }
}
