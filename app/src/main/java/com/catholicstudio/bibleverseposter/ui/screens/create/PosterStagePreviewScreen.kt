package com.catholicstudio.bibleverseposter.ui.screens.create

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.ui.components.PosterBackgroundSurface
import com.catholicstudio.bibleverseposter.ui.components.SacredCrossDivider
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.R

@Composable
fun PosterStagePreviewScreen(
    uiState: PosterStagePreviewUiState,
    onBackClick: () -> Unit,
    onBrowseThemesClick: () -> Unit,
    onOpenEditorClick: (String) -> Unit,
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
                .testTag("stage_preview_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "top_back_row") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = onBackClick,
                        modifier = Modifier.testTag("stage_preview_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.stage_preview_back_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.create_screen_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            item(key = "header") {
                StudioSectionHeader(
                    title = stringResource(R.string.stage_preview_title),
                    subtitle = stringResource(R.string.stage_preview_subtitle),
                    badgeText = stringResource(R.string.stage_preview_badge)
                )
            }

            if (uiState.isLoading) {
                item(key = "loading") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
            } else if (uiState.draft == null || uiState.notFound) {
                item(key = "not_found") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.stage_preview_not_found),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Button(
                                onClick = onBackClick,
                                modifier = Modifier.heightIn(min = 48.dp)
                            ) {
                                Text(stringResource(R.string.stage_preview_edit_button))
                            }
                        }
                    }
                }
            } else {
                val draft = uiState.draft
                val selectedBg = uiState.selectedBackground

                item(key = "exact_verse_card") {
                    val useDarkInk = selectedBg is PosterBackgroundItem.BuiltIn && !selectedBg.design.isDarkSurface
                    val verseInk = when {
                        selectedBg == null -> MaterialTheme.colorScheme.onSurface
                        useDarkInk -> Color(0xFF281812)
                        else -> Color(0xFFFFF8EE)
                    }
                    val accentInk = when {
                        selectedBg == null -> MaterialTheme.colorScheme.tertiary
                        useDarkInk -> Color(0xFF6E1B2E)
                        else -> Color(0xFFF4D37C)
                    }
                    val secondaryInk = when {
                        selectedBg == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        useDarkInk -> Color(0xFF4A332A)
                        else -> Color(0xFFEADFCF)
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        ),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)),
                        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                    ) {
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (selectedBg != null) {
                                PosterBackgroundSurface(
                                    item = selectedBg,
                                    useThumbnailForImported = false,
                                    modifier = Modifier
                                        .matchParentSize()
                                        .testTag("stage_preview_background_surface")
                                )
                                val scrimColor = when {
                                    selectedBg is PosterBackgroundItem.Imported ||
                                        selectedBg is PosterBackgroundItem.Stock -> Color.Black.copy(alpha = 0.46f)
                                    useDarkInk -> Color(0xFFFFFBF2).copy(alpha = 0.46f)
                                    else -> Color.Black.copy(alpha = 0.24f)
                                }
                                Box(
                                    modifier = Modifier
                                        .matchParentSize()
                                        .background(scrimColor)
                                )
                            }

                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(22.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = stringResource(R.string.stage_preview_verse_label),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentInk
                                )
                                // Exact text preserved verbatim (line breaks, spacing, punctuation, Unicode)
                                Text(
                                    text = draft.verseText,
                                    style = MaterialTheme.typography.headlineSmall.copy(
                                        fontStyle = FontStyle.Italic
                                    ),
                                    color = verseInk,
                                    modifier = Modifier.testTag("stage_preview_exact_verse")
                                )
                                SacredCrossDivider(
                                    modifier = Modifier.padding(vertical = 4.dp),
                                    lineColor = accentInk.copy(alpha = 0.45f),
                                    crossColor = accentInk
                                )
                                Text(
                                    text = draft.reference,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = if (selectedBg == null) MaterialTheme.colorScheme.primary else accentInk,
                                    modifier = Modifier.testTag("stage_preview_reference")
                                )
                                if (draft.reflection.isNotBlank()) {
                                    Text(
                                        text = draft.reflection,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = secondaryInk,
                                        modifier = Modifier.testTag("stage_preview_reflection")
                                    )
                                }
                                if (draft.signature.isNotBlank()) {
                                    Text(
                                        text = draft.signature,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = secondaryInk,
                                        modifier = Modifier.testTag("stage_preview_signature")
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "metadata_card") {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_reference),
                                value = draft.reference
                            )
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_language),
                                value = draft.language
                            )
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_background),
                                value = selectedBg?.displayName
                                    ?: stringResource(R.string.create_bg_none_selected)
                            )
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_reflection),
                                value = draft.reflection.ifBlank {
                                    stringResource(R.string.stage_preview_none_provided)
                                }
                            )
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_signature),
                                value = draft.signature.ifBlank {
                                    stringResource(R.string.stage_preview_none_provided)
                                }
                            )
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            StageMetaRow(
                                label = stringResource(R.string.stage_preview_meta_draft_id),
                                value = draft.id.take(12)
                            )
                        }
                    }
                }

                item(key = "phase_note") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.stage_preview_phase_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }

                item(key = "actions") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onOpenEditorClick(draft.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .testTag("stage_preview_open_editor_button"),
                            shape = MaterialTheme.shapes.medium,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            )
                        ) {
                            Text(text = stringResource(R.string.stage_preview_open_editor_button))
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = onBackClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("stage_preview_edit_button"),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Text(text = stringResource(R.string.stage_preview_edit_button))
                            }
                            OutlinedButton(
                                onClick = onBrowseThemesClick,
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 48.dp)
                                    .testTag("stage_preview_themes_button"),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Text(text = stringResource(R.string.stage_preview_themes_button))
                            }
                        }
                    }
                }

                item(key = "bottom_spacer") {
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun StageMetaRow(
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
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}
