package com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariation
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.ui.components.PosterCanvasSurface
import com.catholicstudio.bibleverseposter.ui.screens.editor.AutoDesignPreviewUiState
import com.example.R

@Composable
fun AutoDesignPreviewOverlay(
    previewState: AutoDesignPreviewUiState,
    draft: PosterDraft,
    backgroundItem: PosterBackgroundItem?,
    currentEditorState: PosterEditorState,
    stockReloadTrigger: Int,
    onSelectVariation: (AutoDesignVariationType) -> Unit,
    onRetryGeneration: () -> Unit,
    onDismiss: () -> Unit,
    onRequestApply: (Boolean) -> Unit = {},
    onDismissApplyConfirm: () -> Unit = {},
    onConfirmApply: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = !previewState.showApplyConfirmDialog) { onDismiss() }

    val batchVerification = rememberVerifiedAutoDesignCandidates(
        result = previewState.generationResult,
        draft = draft,
        backgroundItem = backgroundItem
    )

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = modifier
            .fillMaxSize()
            .testTag("auto_design_preview_overlay")
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            AutoDesignTopBar(
                referenceLabel = draft.reference.ifBlank { stringResource(R.string.app_name) },
                aspectRatioLabel = currentEditorState.aspectRatio.label,
                isGenerating = previewState.isGenerating,
                onDismiss = onDismiss,
                onRetry = onRetryGeneration
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            when {
                previewState.isGenerating -> {
                    AutoDesignLoadingContent(
                        onCancel = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                }

                batchVerification == null || batchVerification.hasFatalFailure -> {
                    AutoDesignFailureContent(
                        message = batchVerification?.fatalFailureMessage
                            ?: previewState.errorMessage
                            ?: stringResource(R.string.auto_design_preview_unavailable_desc),
                        onRetry = onRetryGeneration,
                        onCancel = onDismiss,
                        modifier = Modifier.weight(1f)
                    )
                }

                else -> {
                    val explicitlySelectedCandidate = batchVerification.candidates
                        .firstOrNull { it.variationType == previewState.selectedVariationType && it.isAvailable }
                    val stagedPreviewCandidate = explicitlySelectedCandidate
                        ?: batchVerification.candidates.firstOrNull { it.isAvailable }

                    if (batchVerification.unavailableCount > 0) {
                        AutoDesignPartialBanner(
                            availableCount = batchVerification.availableCount,
                            unavailableCount = batchVerification.unavailableCount,
                            onRetry = onRetryGeneration
                        )
                    }

                    val applyErrorBannerText = when {
                        previewState.isPreviewStale -> stringResource(R.string.auto_design_apply_error_stale)
                        !previewState.applyErrorMessage.isNullOrBlank() -> previewState.applyErrorMessage
                        else -> null
                    }
                    if (applyErrorBannerText != null) {
                        AutoDesignApplyErrorBanner(
                            message = applyErrorBannerText,
                            showRetry = previewState.isPreviewStale,
                            onRetry = onRetryGeneration
                        )
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        val isWideTablet = maxWidth >= 720.dp
                        if (isWideTablet) {
                            Row(modifier = Modifier.fillMaxSize()) {
                                Column(
                                    modifier = Modifier
                                        .weight(0.48f)
                                        .fillMaxHeight()
                                        .verticalScroll(rememberScrollState())
                                        .padding(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    if (stagedPreviewCandidate?.variation != null) {
                                        FocusedVariationPreviewCard(
                                            candidate = stagedPreviewCandidate,
                                            draft = draft,
                                            backgroundItem = backgroundItem,
                                            stockReloadTrigger = stockReloadTrigger
                                        )
                                    }
                                    ExactScriptureSummaryCard(draft = draft)
                                }
                                VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                LazyColumn(
                                    modifier = Modifier
                                        .weight(0.52f)
                                        .fillMaxHeight()
                                        .testTag("auto_design_list"),
                                    contentPadding = PaddingValues(16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    item(key = "select_prompt") {
                                        PromptAndPreservedRow()
                                    }
                                    itemsIndexed(
                                        items = batchVerification.candidates,
                                        key = { _, item -> item.variationType.name },
                                        contentType = { _, _ -> "auto_design_candidate" }
                                    ) { index, candidate ->
                                        VariationPreviewChoiceCard(
                                            index = index + 1,
                                            candidate = candidate,
                                            isSelected = explicitlySelectedCandidate?.variationType == candidate.variationType,
                                            draft = draft,
                                            backgroundItem = backgroundItem,
                                            stockReloadTrigger = stockReloadTrigger,
                                            onSelect = {
                                                if (candidate.isAvailable) {
                                                    onSelectVariation(candidate.variationType)
                                                }
                                            }
                                        )
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .testTag("auto_design_list"),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                if (stagedPreviewCandidate?.variation != null) {
                                    item(key = "focused_stage") {
                                        FocusedVariationPreviewCard(
                                            candidate = stagedPreviewCandidate,
                                            draft = draft,
                                            backgroundItem = backgroundItem,
                                            stockReloadTrigger = stockReloadTrigger
                                        )
                                    }
                                }
                                item(key = "select_prompt") {
                                    PromptAndPreservedRow()
                                }
                                itemsIndexed(
                                    items = batchVerification.candidates,
                                    key = { _, item -> item.variationType.name },
                                    contentType = { _, _ -> "auto_design_candidate" }
                                ) { index, candidate ->
                                    VariationPreviewChoiceCard(
                                        index = index + 1,
                                        candidate = candidate,
                                        isSelected = explicitlySelectedCandidate?.variationType == candidate.variationType,
                                        draft = draft,
                                        backgroundItem = backgroundItem,
                                        stockReloadTrigger = stockReloadTrigger,
                                        onSelect = {
                                            if (candidate.isAvailable) {
                                                onSelectVariation(candidate.variationType)
                                            }
                                        }
                                    )
                                }
                                item(key = "verbatim_summary") {
                                    ExactScriptureSummaryCard(draft = draft)
                                }
                            }
                        }
                    }

                    val canApplySelection = explicitlySelectedCandidate != null &&
                        !previewState.isGenerating &&
                        !previewState.isPreviewStale &&
                        previewState.generationResult != null

                    AutoDesignBottomInspectionFooter(
                        selectedName = explicitlySelectedCandidate?.variationType?.displayName,
                        inspectingName = stagedPreviewCandidate?.variationType?.displayName ?: "",
                        canApply = canApplySelection,
                        onCancel = onDismiss,
                        onRequestApply = {
                            onRequestApply(explicitlySelectedCandidate?.isAvailable == true)
                        }
                    )

                    if (previewState.showApplyConfirmDialog && explicitlySelectedCandidate != null) {
                        val selectedTitle = explicitlySelectedCandidate.variationType.displayName
                        AlertDialog(
                            onDismissRequest = onDismissApplyConfirm,
                            modifier = Modifier.testTag("auto_design_apply_confirm_dialog"),
                            title = {
                                Text(stringResource(R.string.auto_design_apply_confirm_title, selectedTitle))
                            },
                            text = {
                                Text(stringResource(R.string.auto_design_apply_confirm_body, selectedTitle))
                            },
                            confirmButton = {
                                Button(
                                    onClick = { onConfirmApply(explicitlySelectedCandidate.isAvailable) },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("auto_design_confirm_apply_button")
                                ) {
                                    Text(stringResource(R.string.auto_design_apply_confirm_action))
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = onDismissApplyConfirm,
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("auto_design_cancel_apply_button")
                                ) {
                                    Text(stringResource(R.string.create_cancel_action))
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoDesignTopBar(
    referenceLabel: String,
    aspectRatioLabel: String,
    isGenerating: Boolean,
    onDismiss: () -> Unit,
    onRetry: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("auto_design_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = stringResource(R.string.auto_design_preview_back_cd),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.auto_design_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$referenceLabel • $aspectRatioLabel",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(
                onClick = onRetry,
                enabled = !isGenerating,
                modifier = Modifier.testTag("auto_design_retry_button")
            ) {
                Icon(
                    imageVector = Icons.Default.Refresh,
                    contentDescription = stringResource(R.string.auto_design_preview_retry_cd),
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun AutoDesignLoadingContent(
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxWidth(0.88f)
        ) {
            CircularProgressIndicator(
                modifier = Modifier.testTag("auto_design_loading_indicator")
            )
            Text(
                text = stringResource(R.string.auto_design_preview_loading_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = stringResource(R.string.auto_design_preview_loading_body),
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(4.dp))
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("auto_design_cancel_button")
            ) {
                Text(stringResource(R.string.auto_design_preview_cancel_button))
            }
        }
    }
}

@Composable
private fun AutoDesignFailureContent(
    message: String,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(24.dp)
            .testTag("auto_design_failure_state"),
        contentAlignment = Alignment.Center
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(36.dp)
                )
                Text(
                    text = stringResource(R.string.auto_design_preview_failure_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedButton(
                        onClick = onCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("auto_design_cancel_button")
                    ) {
                        Text(stringResource(R.string.auto_design_preview_cancel_button))
                    }
                    Button(
                        onClick = onRetry,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("auto_design_failure_retry_button")
                    ) {
                        Text(stringResource(R.string.auto_design_preview_retry_button))
                    }
                }
            }
        }
    }
}

@Composable
private fun AutoDesignPartialBanner(
    availableCount: Int,
    unavailableCount: Int,
    onRetry: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.tertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_design_partial_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = stringResource(
                    R.string.auto_design_preview_partial_banner,
                    availableCount,
                    unavailableCount
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = onRetry,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("auto_design_partial_retry_button")
            ) {
                Text(stringResource(R.string.auto_design_preview_retry_button))
            }
        }
    }
}

@Composable
private fun PromptAndPreservedRow() {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = stringResource(R.string.auto_design_preview_select_prompt),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Surface(
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
            shape = MaterialTheme.shapes.small
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = stringResource(R.string.auto_design_preview_exact_verse_preserved),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
            }
        }
    }
}

@Composable
private fun FocusedVariationPreviewCard(
    candidate: AutoDesignVerifiedCandidate,
    draft: PosterDraft,
    backgroundItem: PosterBackgroundItem?,
    stockReloadTrigger: Int
) {
    val variation = candidate.variation ?: return
    val ratio = variation.editorState.resolveAspectRatioValue()

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_design_focused_preview")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = variation.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = MaterialTheme.shapes.small
                ) {
                    Text(
                        text = stringResource(R.string.auto_design_preview_verified_badge),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(250.dp),
                contentAlignment = Alignment.Center
            ) {
                val availRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
                val sizeModifier = if (availRatio > ratio) {
                    Modifier
                        .fillMaxHeight()
                        .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                } else {
                    Modifier
                        .fillMaxWidth()
                        .aspectRatio(ratio, matchHeightConstraintsFirst = false)
                }

                Surface(
                    modifier = sizeModifier,
                    shape = MaterialTheme.shapes.small,
                    shadowElevation = 4.dp,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    PosterCanvasSurface(
                        draft = draft,
                        backgroundItem = backgroundItem,
                        editorState = variation.editorState,
                        selectedBlockTarget = null,
                        showAlignmentGuides = false,
                        snapVerticalCenter = false,
                        snapHorizontalCenter = false,
                        isInteractive = false,
                        stockReloadTrigger = stockReloadTrigger,
                        previewBackgroundMaxEdgePx = 720,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }

            Text(
                text = variation.subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun VariationPreviewChoiceCard(
    index: Int,
    candidate: AutoDesignVerifiedCandidate,
    isSelected: Boolean,
    draft: PosterDraft,
    backgroundItem: PosterBackgroundItem?,
    stockReloadTrigger: Int,
    onSelect: () -> Unit
) {
    val type = candidate.variationType
    val variation = candidate.variation
    val isAvailable = candidate.isAvailable && variation != null

    val borderColor = when {
        isSelected && isAvailable -> MaterialTheme.colorScheme.primary
        !isAvailable -> MaterialTheme.colorScheme.error.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = when {
        isSelected && isAvailable -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f)
        !isAvailable -> MaterialTheme.colorScheme.surfaceContainerLow
        else -> MaterialTheme.colorScheme.surface
    }

    Card(
        onClick = onSelect,
        enabled = isAvailable,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(width = if (isSelected && isAvailable) 2.dp else 1.dp, color = borderColor),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_design_card_${type.name.lowercase()}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isAvailable && variation != null) {
                val ratio = variation.editorState.resolveAspectRatioValue()
                BoxWithConstraints(
                    modifier = Modifier
                        .width(104.dp)
                        .height(132.dp),
                    contentAlignment = Alignment.Center
                ) {
                    val availRatio = if (maxHeight.value > 0f) maxWidth.value / maxHeight.value else 1f
                    val thumbModifier = if (availRatio > ratio) {
                        Modifier
                            .fillMaxHeight()
                            .aspectRatio(ratio, matchHeightConstraintsFirst = true)
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(ratio, matchHeightConstraintsFirst = false)
                    }
                    Surface(
                        modifier = thumbModifier,
                        shape = MaterialTheme.shapes.extraSmall,
                        shadowElevation = 2.dp,
                        border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        PosterCanvasSurface(
                            draft = draft,
                            backgroundItem = backgroundItem,
                            editorState = variation.editorState,
                            selectedBlockTarget = null,
                            showAlignmentGuides = false,
                            snapVerticalCenter = false,
                            snapHorizontalCenter = false,
                            isInteractive = false,
                            stockReloadTrigger = stockReloadTrigger,
                            previewBackgroundMaxEdgePx = 540,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            } else {
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f),
                    shape = MaterialTheme.shapes.small,
                    modifier = Modifier
                        .width(104.dp)
                        .height(132.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.WarningAmber,
                                contentDescription = stringResource(R.string.auto_design_preview_unavailable_badge),
                                tint = MaterialTheme.colorScheme.error
                            )
                            Text(
                                text = stringResource(R.string.auto_design_preview_unavailable_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "$index. ${type.displayName}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isSelected && isAvailable) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primary,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.testTag("auto_design_selected_badge")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = stringResource(R.string.auto_design_preview_selected_badge),
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = stringResource(R.string.auto_design_preview_selected_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    } else if (!isAvailable) {
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            shape = MaterialTheme.shapes.small,
                            modifier = Modifier.testTag("auto_design_unavailable_badge")
                        ) {
                            Text(
                                text = stringResource(R.string.auto_design_preview_unavailable_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }

                Text(
                    text = if (isAvailable) {
                        type.subtitle
                    } else {
                        candidate.unavailableReason ?: stringResource(R.string.auto_design_preview_unavailable_desc)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                if (variation != null && isAvailable) {
                    val treatmentLabel = buildVariationMetadataLabel(variation)
                    Text(
                        text = treatmentLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

private fun buildVariationMetadataLabel(variation: AutoDesignVariation): String {
    val verseFont = variation.editorState.verseBlock.fontFamily.displayName
    val verseSize = "${variation.editorState.verseBlock.fontSizeSp.toInt()}sp"
    val treatment = when {
        variation.contrastTreatment.panelEnabled -> "Text Panel"
        variation.decorativeSpec.usesBorderFrame -> "Framed"
        variation.contrastTreatment.contrastOverlayAlpha >= 0.25f -> "Soft Scrim"
        else -> "Open Canvas"
    }
    return "$verseFont ($verseSize) • $treatment"
}

@Composable
private fun ExactScriptureSummaryCard(draft: PosterDraft) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_design_verbatim_summary")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = stringResource(R.string.auto_design_preview_exact_verse_preserved),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = draft.verseText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (draft.reference.isNotEmpty()) {
                Text(
                    text = draft.reference,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            if (draft.reflection.isNotBlank()) {
                Text(
                    text = draft.reflection,
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (draft.signature.isNotBlank()) {
                Text(
                    text = draft.signature,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AutoDesignApplyErrorBanner(
    message: String,
    showRetry: Boolean,
    onRetry: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("auto_design_apply_error_banner")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            if (showRetry) {
                TextButton(
                    onClick = onRetry,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("auto_design_stale_retry_button")
                ) {
                    Text(stringResource(R.string.auto_design_preview_retry_button))
                }
            }
        }
    }
}

@Composable
private fun AutoDesignBottomInspectionFooter(
    selectedName: String?,
    inspectingName: String,
    canApply: Boolean,
    onCancel: () -> Unit,
    onRequestApply: () -> Unit
) {
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = if (!selectedName.isNullOrBlank()) {
                    stringResource(R.string.auto_design_preview_selected_for_apply, selectedName)
                } else {
                    stringResource(R.string.auto_design_preview_select_to_apply_hint)
                },
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (!selectedName.isNullOrBlank()) FontWeight.SemiBold else FontWeight.Normal,
                color = if (!selectedName.isNullOrBlank()) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.testTag("auto_design_selected_name_label")
            )
            Text(
                text = if (inspectingName.isNotEmpty()) {
                    stringResource(R.string.auto_design_preview_inspecting_footer, inspectingName)
                } else {
                    stringResource(R.string.auto_design_preview_phase_note)
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("auto_design_inspecting_footer")
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("auto_design_cancel_button")
                ) {
                    Text(
                        text = stringResource(R.string.auto_design_preview_cancel_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onRequestApply,
                    enabled = canApply,
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp)
                        .testTag("auto_design_apply_button")
                ) {
                    Text(
                        text = stringResource(R.string.auto_design_preview_apply_cta),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
