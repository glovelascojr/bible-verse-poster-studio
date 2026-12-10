package com.catholicstudio.bibleverseposter.ui.screens.create

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.CloudDone
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.FormatQuote
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.BackgroundSourceType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.ui.components.PosterBackgroundSurface
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreatePosterScreen(
    uiState: CreatePosterUiState,
    onVerseChanged: (String) -> Unit,
    onReferenceChanged: (String) -> Unit,
    onLanguageSelected: (String) -> Unit,
    onReflectionChanged: (String) -> Unit,
    onSignatureChanged: (String) -> Unit,
    onContinueClicked: () -> Unit,
    onClearRequested: () -> Unit,
    onConfirmClear: () -> Unit,
    onDismissClearDialog: () -> Unit,
    onNewDraftRequested: () -> Unit,
    onConfirmNewDraft: () -> Unit,
    onDismissNewDraftDialog: () -> Unit,
    onDismissError: () -> Unit,
    onChooseBackgroundClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("create_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "header") {
                StudioSectionHeader(
                    title = stringResource(R.string.create_screen_title),
                    subtitle = stringResource(R.string.create_screen_subtitle),
                    badgeText = stringResource(R.string.create_badge)
                )
            }

            item(key = "draft_status_bar") {
                DraftStatusBanner(
                    syncStatus = uiState.syncStatus,
                    hasAnyContent = uiState.hasAnyContent,
                    onNewDraftClick = onNewDraftRequested
                )
            }

            if (uiState.errorMessage != null) {
                item(key = "db_error_banner") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.ErrorOutline,
                                contentDescription = stringResource(R.string.create_db_error_message),
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = stringResource(R.string.create_db_error_message),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.weight(1f)
                            )
                            TextButton(
                                onClick = onDismissError,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.create_dismiss_action))
                            }
                        }
                    }
                }
            }

            item(key = "form_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        OutlinedTextField(
                            value = uiState.draft.verseText,
                            onValueChange = onVerseChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 148.dp)
                                .testTag("create_verse_input"),
                            label = { Text(stringResource(R.string.create_verse_label)) },
                            placeholder = { Text(stringResource(R.string.create_verse_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.FormatQuote,
                                    contentDescription = stringResource(R.string.create_verse_label)
                                )
                            },
                            supportingText = {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = if (uiState.verseError) {
                                            stringResource(R.string.create_verse_error)
                                        } else {
                                            stringResource(R.string.create_verse_helper)
                                        },
                                        modifier = Modifier.weight(1f)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(
                                            R.string.create_verse_char_count,
                                            uiState.verseCharCount
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.testTag("create_verse_char_count")
                                    )
                                }
                            },
                            isError = uiState.verseError,
                            minLines = 4,
                            maxLines = 8,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false
                            ),
                            shape = MaterialTheme.shapes.small
                        )

                        OutlinedTextField(
                            value = uiState.draft.reference,
                            onValueChange = onReferenceChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_reference_input"),
                            label = { Text(stringResource(R.string.create_reference_label)) },
                            placeholder = { Text(stringResource(R.string.create_reference_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.BookmarkBorder,
                                    contentDescription = stringResource(R.string.create_reference_label)
                                )
                            },
                            supportingText = if (uiState.referenceError) {
                                { Text(stringResource(R.string.create_reference_error)) }
                            } else {
                                null
                            },
                            isError = uiState.referenceError,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false
                            ),
                            shape = MaterialTheme.shapes.small
                        )

                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.Translate,
                                    contentDescription = stringResource(R.string.create_language_label),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = stringResource(R.string.create_language_label),
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                CreatePosterUiState.SUPPORTED_LANGUAGES.forEach { language ->
                                    val selected = uiState.draft.language == language
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onLanguageSelected(language) },
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("create_lang_${language.lowercase()}"),
                                        label = { Text(text = language) },
                                        colors = FilterChipDefaults.filterChipColors(
                                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                            selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                        )
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = uiState.draft.reflection,
                            onValueChange = onReflectionChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_reflection_input"),
                            label = { Text(stringResource(R.string.create_reflection_label)) },
                            placeholder = { Text(stringResource(R.string.create_reflection_placeholder)) },
                            minLines = 2,
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false
                            ),
                            shape = MaterialTheme.shapes.small
                        )

                        OutlinedTextField(
                            value = uiState.draft.signature,
                            onValueChange = onSignatureChanged,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("create_signature_input"),
                            label = { Text(stringResource(R.string.create_signature_label)) },
                            placeholder = { Text(stringResource(R.string.create_signature_placeholder)) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Outlined.Create,
                                    contentDescription = stringResource(R.string.create_signature_label)
                                )
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false
                            ),
                            shape = MaterialTheme.shapes.small
                        )
                    }
                }
            }

            item(key = "selected_background_card") {
                SelectedBackgroundSummaryCard(
                    selectedBackground = uiState.selectedBackground,
                    onChooseBackgroundClick = onChooseBackgroundClick
                )
            }

            item(key = "actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onClearRequested,
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("create_clear_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Text(text = stringResource(R.string.create_clear_button))
                    }
                    Button(
                        onClick = onContinueClicked,
                        enabled = !uiState.isContinuing,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("create_continue_button"),
                        shape = MaterialTheme.shapes.medium,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        )
                    ) {
                        Text(text = stringResource(R.string.create_continue_button))
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null
                        )
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (uiState.showClearConfirmDialog) {
        AlertDialog(
            onDismissRequest = onDismissClearDialog,
            title = { Text(stringResource(R.string.create_clear_confirm_title)) },
            text = { Text(stringResource(R.string.create_clear_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = onConfirmClear,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("create_clear_confirm_button")
                ) {
                    Text(stringResource(R.string.create_clear_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissClearDialog,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    if (uiState.showNewDraftConfirmDialog) {
        AlertDialog(
            onDismissRequest = onDismissNewDraftDialog,
            title = { Text(stringResource(R.string.create_new_draft_confirm_title)) },
            text = { Text(stringResource(R.string.create_new_draft_confirm_body)) },
            confirmButton = {
                Button(
                    onClick = onConfirmNewDraft,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("create_new_draft_confirm_button")
                ) {
                    Text(stringResource(R.string.create_new_draft_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissNewDraftDialog,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }
}

@Composable
private fun DraftStatusBanner(
    syncStatus: DraftSyncStatus,
    hasAnyContent: Boolean,
    onNewDraftClick: () -> Unit
) {
    val statusText = when (syncStatus) {
        DraftSyncStatus.RESTORED -> stringResource(R.string.create_draft_restored)
        DraftSyncStatus.SAVING -> stringResource(R.string.create_draft_saving)
        DraftSyncStatus.SAVED -> stringResource(R.string.create_draft_saved)
        DraftSyncStatus.ERROR -> stringResource(R.string.create_db_error_message)
        DraftSyncStatus.READY -> stringResource(R.string.create_draft_ready)
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Outlined.CloudDone,
                    contentDescription = statusText,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.testTag("create_draft_status_text")
                )
            }
            if (hasAnyContent || syncStatus == DraftSyncStatus.RESTORED || syncStatus == DraftSyncStatus.SAVED) {
                TextButton(
                    onClick = onNewDraftClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("create_new_draft_button")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddCircleOutline,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.create_new_draft_button))
                }
            }
        }
    }
}

@Composable
private fun SelectedBackgroundSummaryCard(
    selectedBackground: PosterBackgroundItem?,
    onChooseBackgroundClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("create_selected_background_card"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (selectedBackground != null) {
                PosterBackgroundSurface(
                    item = selectedBackground,
                    useThumbnailForImported = true,
                    modifier = Modifier
                        .size(56.dp)
                        .clip(MaterialTheme.shapes.small)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Image,
                        contentDescription = stringResource(R.string.create_bg_none_selected),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = stringResource(R.string.create_bg_section_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.tertiary
                )
                Text(
                    text = selectedBackground?.displayName
                        ?: stringResource(R.string.create_bg_none_selected),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("create_selected_background_name")
                )
                Text(
                    text = when (selectedBackground?.sourceType) {
                        BackgroundSourceType.BUILT_IN -> stringResource(R.string.create_bg_source_builtin)
                        BackgroundSourceType.IMPORTED -> stringResource(R.string.create_bg_source_imported)
                        BackgroundSourceType.STOCK -> stringResource(R.string.create_bg_source_stock)
                        null -> stringResource(R.string.create_bg_none_subtitle)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(8.dp))
            OutlinedButton(
                onClick = onChooseBackgroundClick,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("create_choose_background_button"),
                shape = MaterialTheme.shapes.medium
            ) {
                Text(
                    text = if (selectedBackground != null) {
                        stringResource(R.string.create_bg_change_button)
                    } else {
                        stringResource(R.string.create_bg_choose_button)
                    }
                )
            }
        }
    }
}
