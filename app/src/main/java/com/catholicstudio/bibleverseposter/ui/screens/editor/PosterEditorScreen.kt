package com.catholicstudio.bibleverseposter.ui.screens.editor

import android.net.Uri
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.BookmarkAdded
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AssistChip
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.data.local.export.PosterShareHelper
import com.catholicstudio.bibleverseposter.domain.autodesign.AutoDesignVariationType
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.ui.components.ExportAndShareSheet
import com.catholicstudio.bibleverseposter.ui.components.PosterCanvasSurface
import com.catholicstudio.bibleverseposter.ui.screens.editor.autodesign.AutoDesignPreviewOverlay
import com.example.R

@Composable
fun PosterEditorScreen(
    uiState: PosterEditorUiState,
    shareHelper: PosterShareHelper? = null,
    onBackClick: () -> Unit,
    onBrowseThemesClick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onRequestResetPreset: () -> Unit,
    onDismissResetPreset: () -> Unit,
    onConfirmResetPreset: () -> Unit,
    onRequestSaveToLibrary: () -> Unit,
    onSavePosterTitleChanged: (String) -> Unit,
    onDismissSavePosterDialog: () -> Unit,
    onConfirmSavePoster: () -> Unit,
    onDismissLibraryBanner: () -> Unit,
    onOpenSavedPosterDetail: (Long) -> Unit,
    onOpenExportSheet: () -> Unit,
    onDismissExportSheet: () -> Unit,
    onExportToPictures: () -> Unit,
    onExportToDocumentUri: (Uri) -> Unit,
    onSharePoster: () -> Unit,
    onDocumentPickerLaunched: () -> Unit,
    onShareIntentConsumed: () -> Unit,
    onReportExportError: (String) -> Unit,
    onTabSelected: (EditorControlTab) -> Unit,
    onBlockSelected: (PosterTextBlockTarget) -> Unit,
    onDragTransformStart: (PosterTextBlockTarget) -> Unit,
    onDragBlock: (Float, Float) -> Unit,
    onResizeBlock: (Float) -> Unit,
    onDragTransformEnd: () -> Unit,
    onPresetSelected: (EditorLayoutPreset) -> Unit,
    onFontSelected: (PosterFontFamily) -> Unit,
    onFontSizeChanged: (Float, Boolean) -> Unit,
    onBoldToggled: (Boolean) -> Unit,
    onItalicToggled: (Boolean) -> Unit,
    onTextAlignSelected: (PosterTextAlign) -> Unit,
    onTextColorSelected: (Long) -> Unit,
    onLineSpacingChanged: (Float, Boolean) -> Unit,
    onLetterSpacingChanged: (Float, Boolean) -> Unit,
    onTextOpacityChanged: (Float, Boolean) -> Unit,
    onBlockPositionChanged: (Float?, Float?, Float?, Boolean) -> Unit,
    onCenterBlockHorizontally: () -> Unit,
    onTextEffectsChanged: (Boolean, (TextEffectsConfig) -> TextEffectsConfig) -> Unit,
    onDecorChanged: (Boolean, (DecorativeElementsConfig) -> DecorativeElementsConfig) -> Unit,
    onBackgroundAdjustmentsChanged: (Boolean, (BackgroundAdjustmentsConfig) -> BackgroundAdjustmentsConfig) -> Unit,
    onAspectRatioSelected: (AspectRatioPreset) -> Unit,
    onCustomAspectRatioChanged: (Float, Float, Boolean) -> Unit,
    onResetBlockStyle: () -> Unit,
    onResetBlockPosition: () -> Unit,
    onResetBackgroundAdjustments: () -> Unit,
    onToggleStockCreditVisibility: (Boolean) -> Unit = {},
    onRetryLoadStockBackground: () -> Unit = {},
    onOpenAutoDesignPreviews: () -> Unit = {},
    onSelectAutoDesignPreview: (AutoDesignVariationType) -> Unit = {},
    onRetryAutoDesignPreviews: () -> Unit = {},
    onDismissAutoDesignPreviews: () -> Unit = {},
    onRequestApplyAutoDesign: (Boolean) -> Unit = {},
    onDismissApplyAutoDesignConfirm: () -> Unit = {},
    onConfirmApplyAutoDesign: (Boolean) -> Unit = {},
    onDismissAppliedAutoDesignBanner: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    BackHandler(enabled = !uiState.autoDesignPreviewState.isVisible) { onBackClick() }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("poster_editor_screen")
    ) {
        EditorTopToolbar(
            titleText = uiState.editingSavedPosterTitle ?: stringResource(R.string.editor_title),
            saveStatus = uiState.saveStatus,
            canUndo = uiState.canUndo,
            canRedo = uiState.canRedo,
            hasContent = !uiState.isLoading && !uiState.notFound && uiState.draft != null,
            isEditingSavedPoster = uiState.editingSavedPosterId != null,
            onBackClick = onBackClick,
            onUndo = onUndo,
            onRedo = onRedo,
            onRequestResetPreset = onRequestResetPreset,
            onRequestSaveToLibrary = onRequestSaveToLibrary,
            onOpenExportSheet = onOpenExportSheet
        )

        val bannerMessage = uiState.librarySaveBannerMessage
        if (bannerMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_library_saved_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BookmarkAdded,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Text(
                        text = bannerMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val savedId = uiState.lastSavedPosterId
                    if (savedId != null) {
                        TextButton(
                            onClick = {
                                onDismissLibraryBanner()
                                onOpenSavedPosterDetail(savedId)
                            },
                            modifier = Modifier.testTag("editor_view_saved_poster_button")
                        ) {
                            Text(stringResource(R.string.editor_view_saved_poster))
                        }
                    }
                    IconButton(onClick = onDismissLibraryBanner) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.dismiss_message_cd),
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }

        val appliedBannerMessage = uiState.appliedAutoDesignBannerMessage
        if (appliedBannerMessage != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_auto_design_applied_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = appliedBannerMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    IconButton(
                        onClick = onDismissAppliedAutoDesignBanner,
                        modifier = Modifier.testTag("editor_dismiss_applied_auto_design_banner")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = stringResource(R.string.dismiss_message_cd),
                            tint = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }
        }

        val stockBg = uiState.selectedBackground as? PosterBackgroundItem.Stock
        if (stockBg != null && !uiState.stockBackgroundAvailable) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_stock_unavailable_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = uiState.stockBackgroundStatusMessage
                            ?: stringResource(
                                R.string.editor_stock_unavailable_banner,
                                stockBg.metadata.provider.displayName
                            ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onRetryLoadStockBackground,
                        enabled = !uiState.isReloadingStockBackground,
                        modifier = Modifier.testTag("editor_stock_reload_button")
                    ) {
                        Text(
                            text = if (uiState.isReloadingStockBackground) {
                                stringResource(R.string.editor_stock_reloading_label)
                            } else {
                                stringResource(R.string.editor_stock_reload_button)
                            }
                        )
                    }
                }
            }
        }

        if (uiState.isLoading) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
        } else if (uiState.notFound || uiState.draft == null) {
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
                        text = stringResource(R.string.editor_not_found),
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
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val isWideTablet = maxWidth >= 720.dp

                if (isWideTablet) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(0.54f)
                                .fillMaxHeight()
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .padding(16.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ResponsiveCanvasViewport(
                                uiState = uiState,
                                onTapBlock = onBlockSelected,
                                onDragTransformStart = onDragTransformStart,
                                onDragBlock = onDragBlock,
                                onResizeBlock = onResizeBlock,
                                onDragTransformEnd = onDragTransformEnd
                            )
                        }
                        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        EditorControlsPane(
                            uiState = uiState,
                            onTabSelected = onTabSelected,
                            onBlockSelected = onBlockSelected,
                            onPresetSelected = onPresetSelected,
                            onFontSelected = onFontSelected,
                            onFontSizeChanged = onFontSizeChanged,
                            onBoldToggled = onBoldToggled,
                            onItalicToggled = onItalicToggled,
                            onTextAlignSelected = onTextAlignSelected,
                            onTextColorSelected = onTextColorSelected,
                            onLineSpacingChanged = onLineSpacingChanged,
                            onLetterSpacingChanged = onLetterSpacingChanged,
                            onTextOpacityChanged = onTextOpacityChanged,
                            onBlockPositionChanged = onBlockPositionChanged,
                            onCenterBlockHorizontally = onCenterBlockHorizontally,
                            onTextEffectsChanged = onTextEffectsChanged,
                            onDecorChanged = onDecorChanged,
                            onBackgroundAdjustmentsChanged = onBackgroundAdjustmentsChanged,
                            onBrowseThemesClick = onBrowseThemesClick,
                            onAspectRatioSelected = onAspectRatioSelected,
                            onCustomAspectRatioChanged = onCustomAspectRatioChanged,
                            onSliderGestureEnded = onDragTransformEnd,
                            onResetBlockStyle = onResetBlockStyle,
                            onResetBlockPosition = onResetBlockPosition,
                            onResetBackgroundAdjustments = onResetBackgroundAdjustments,
                            onToggleStockCreditVisibility = onToggleStockCreditVisibility,
                            onOpenAutoDesignPreviews = onOpenAutoDesignPreviews,
                            modifier = Modifier
                                .weight(0.46f)
                                .fillMaxHeight()
                        )
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.45f)
                                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ResponsiveCanvasViewport(
                                uiState = uiState,
                                onTapBlock = onBlockSelected,
                                onDragTransformStart = onDragTransformStart,
                                onDragBlock = onDragBlock,
                                onResizeBlock = onResizeBlock,
                                onDragTransformEnd = onDragTransformEnd
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        EditorControlsPane(
                            uiState = uiState,
                            onTabSelected = onTabSelected,
                            onBlockSelected = onBlockSelected,
                            onPresetSelected = onPresetSelected,
                            onFontSelected = onFontSelected,
                            onFontSizeChanged = onFontSizeChanged,
                            onBoldToggled = onBoldToggled,
                            onItalicToggled = onItalicToggled,
                            onTextAlignSelected = onTextAlignSelected,
                            onTextColorSelected = onTextColorSelected,
                            onLineSpacingChanged = onLineSpacingChanged,
                            onLetterSpacingChanged = onLetterSpacingChanged,
                            onTextOpacityChanged = onTextOpacityChanged,
                            onBlockPositionChanged = onBlockPositionChanged,
                            onCenterBlockHorizontally = onCenterBlockHorizontally,
                            onTextEffectsChanged = onTextEffectsChanged,
                            onDecorChanged = onDecorChanged,
                            onBackgroundAdjustmentsChanged = onBackgroundAdjustmentsChanged,
                            onBrowseThemesClick = onBrowseThemesClick,
                            onAspectRatioSelected = onAspectRatioSelected,
                            onCustomAspectRatioChanged = onCustomAspectRatioChanged,
                            onSliderGestureEnded = onDragTransformEnd,
                            onResetBlockStyle = onResetBlockStyle,
                            onResetBlockPosition = onResetBlockPosition,
                            onResetBackgroundAdjustments = onResetBackgroundAdjustments,
                            onToggleStockCreditVisibility = onToggleStockCreditVisibility,
                            onOpenAutoDesignPreviews = onOpenAutoDesignPreviews,
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(0.55f)
                        )
                    }
                }
            }
        }
    }

    if (uiState.showResetPresetConfirmDialog) {
        AlertDialog(
            onDismissRequest = onDismissResetPreset,
            title = { Text(stringResource(R.string.editor_reset_dialog_title)) },
            text = { Text(stringResource(R.string.editor_reset_dialog_body)) },
            confirmButton = {
                Button(onClick = onConfirmResetPreset) {
                    Text(stringResource(R.string.editor_reset_dialog_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = onDismissResetPreset) {
                    Text(stringResource(R.string.create_cancel_action))
                }
            }
        )
    }

    if (uiState.showSavePosterDialog) {
        AlertDialog(
            onDismissRequest = onDismissSavePosterDialog,
            title = { Text(stringResource(R.string.save_poster_dialog_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.save_poster_dialog_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = uiState.savePosterTitleInput,
                        onValueChange = onSavePosterTitleChanged,
                        label = { Text(stringResource(R.string.save_poster_title_label)) },
                        singleLine = true,
                        isError = uiState.savePosterError != null,
                        supportingText = uiState.savePosterError?.let { err ->
                            { Text(err) }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("save_poster_title_input")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onConfirmSavePoster,
                    enabled = !uiState.isSavingToLibrary,
                    modifier = Modifier.testTag("confirm_save_poster_button")
                ) {
                    Text(stringResource(R.string.save_poster_confirm_action))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissSavePosterDialog,
                    enabled = !uiState.isSavingToLibrary
                ) {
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

    val activeDraft = uiState.draft
    if (uiState.autoDesignPreviewState.isVisible && activeDraft != null) {
        AutoDesignPreviewOverlay(
            previewState = uiState.autoDesignPreviewState,
            draft = activeDraft,
            backgroundItem = uiState.selectedBackground,
            currentEditorState = uiState.editorState,
            stockReloadTrigger = uiState.stockReloadTrigger,
            onSelectVariation = onSelectAutoDesignPreview,
            onRetryGeneration = onRetryAutoDesignPreviews,
            onDismiss = onDismissAutoDesignPreviews,
            onRequestApply = onRequestApplyAutoDesign,
            onDismissApplyConfirm = onDismissApplyAutoDesignConfirm,
            onConfirmApply = onConfirmApplyAutoDesign
        )
    }
}

@Composable
private fun EditorTopToolbar(
    titleText: String,
    saveStatus: EditorSaveStatus,
    canUndo: Boolean,
    canRedo: Boolean,
    hasContent: Boolean,
    isEditingSavedPoster: Boolean,
    onBackClick: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onRequestResetPreset: () -> Unit,
    onRequestSaveToLibrary: () -> Unit,
    onOpenExportSheet: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        tonalElevation = 0.dp
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("editor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.editor_back_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val statusLabel = when (saveStatus) {
                        EditorSaveStatus.SAVING -> stringResource(R.string.editor_status_saving)
                        EditorSaveStatus.SAVED -> if (isEditingSavedPoster) {
                            stringResource(R.string.editor_status_saved_poster)
                        } else {
                            stringResource(R.string.editor_status_saved)
                        }
                        EditorSaveStatus.ERROR -> stringResource(R.string.editor_status_error)
                        EditorSaveStatus.IDLE -> ""
                    }
                    if (statusLabel.isNotEmpty()) {
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (saveStatus == EditorSaveStatus.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
                IconButton(
                    onClick = onUndo,
                    enabled = canUndo,
                    modifier = Modifier.testTag("editor_undo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Undo,
                        contentDescription = stringResource(R.string.editor_undo_cd)
                    )
                }
                IconButton(
                    onClick = onRedo,
                    enabled = canRedo,
                    modifier = Modifier.testTag("editor_redo_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Redo,
                        contentDescription = stringResource(R.string.editor_redo_cd)
                    )
                }
                IconButton(
                    onClick = onRequestResetPreset,
                    enabled = hasContent,
                    modifier = Modifier.testTag("editor_reset_preset_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.RestartAlt,
                        contentDescription = stringResource(R.string.editor_reset_preset_cd)
                    )
                }
                IconButton(
                    onClick = onRequestSaveToLibrary,
                    enabled = hasContent,
                    modifier = Modifier.testTag("editor_save_poster_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Save,
                        contentDescription = stringResource(R.string.editor_save_library_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onOpenExportSheet,
                    enabled = hasContent,
                    modifier = Modifier.testTag("editor_export_share_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Share,
                        contentDescription = stringResource(R.string.editor_export_share_cd),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun ResponsiveCanvasViewport(
    uiState: PosterEditorUiState,
    onTapBlock: (PosterTextBlockTarget) -> Unit,
    onDragTransformStart: (PosterTextBlockTarget) -> Unit,
    onDragBlock: (Float, Float) -> Unit,
    onResizeBlock: (Float) -> Unit,
    onDragTransformEnd: () -> Unit
) {
    val draft = uiState.draft ?: return
    val ratio = uiState.editorState.resolveAspectRatioValue()

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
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
                backgroundItem = uiState.selectedBackground,
                editorState = uiState.editorState,
                selectedBlockTarget = uiState.selectedBlockTarget,
                showAlignmentGuides = uiState.isDraggingOrResizing,
                snapVerticalCenter = uiState.snapVerticalCenter,
                snapHorizontalCenter = uiState.snapHorizontalCenter,
                isInteractive = true,
                stockReloadTrigger = uiState.stockReloadTrigger,
                onTapBlock = onTapBlock,
                onDragTransformStart = onDragTransformStart,
                onDragBlock = onDragBlock,
                onResizeBlock = onResizeBlock,
                onDragTransformEnd = onDragTransformEnd,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun EditorControlsPane(
    uiState: PosterEditorUiState,
    onTabSelected: (EditorControlTab) -> Unit,
    onBlockSelected: (PosterTextBlockTarget) -> Unit,
    onPresetSelected: (EditorLayoutPreset) -> Unit,
    onFontSelected: (PosterFontFamily) -> Unit,
    onFontSizeChanged: (Float, Boolean) -> Unit,
    onBoldToggled: (Boolean) -> Unit,
    onItalicToggled: (Boolean) -> Unit,
    onTextAlignSelected: (PosterTextAlign) -> Unit,
    onTextColorSelected: (Long) -> Unit,
    onLineSpacingChanged: (Float, Boolean) -> Unit,
    onLetterSpacingChanged: (Float, Boolean) -> Unit,
    onTextOpacityChanged: (Float, Boolean) -> Unit,
    onBlockPositionChanged: (Float?, Float?, Float?, Boolean) -> Unit,
    onCenterBlockHorizontally: () -> Unit,
    onTextEffectsChanged: (Boolean, (TextEffectsConfig) -> TextEffectsConfig) -> Unit,
    onDecorChanged: (Boolean, (DecorativeElementsConfig) -> DecorativeElementsConfig) -> Unit,
    onBackgroundAdjustmentsChanged: (Boolean, (BackgroundAdjustmentsConfig) -> BackgroundAdjustmentsConfig) -> Unit,
    onBrowseThemesClick: () -> Unit,
    onAspectRatioSelected: (AspectRatioPreset) -> Unit,
    onCustomAspectRatioChanged: (Float, Float, Boolean) -> Unit,
    onSliderGestureEnded: () -> Unit,
    onResetBlockStyle: () -> Unit,
    onResetBlockPosition: () -> Unit,
    onResetBackgroundAdjustments: () -> Unit,
    onToggleStockCreditVisibility: (Boolean) -> Unit,
    onOpenAutoDesignPreviews: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.background(MaterialTheme.colorScheme.background)) {
        // Active Text Block selector chips + Auto-Design Previews quick action
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            item(key = "auto_design_quick") {
                AssistChip(
                    onClick = onOpenAutoDesignPreviews,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_auto_design_toolbar_button"),
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = stringResource(R.string.editor_auto_design_toolbar_cd),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    },
                    label = { Text(stringResource(R.string.editor_auto_design_quick_label)) }
                )
            }
            item(key = "block_label") {
                Text(
                    text = stringResource(R.string.editor_active_block_label) + ":",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            items(uiState.availableTextBlocks, key = { it.name }) { blockTarget ->
                FilterChip(
                    selected = uiState.selectedBlockTarget == blockTarget,
                    onClick = { onBlockSelected(blockTarget) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_block_${blockTarget.name.lowercase()}"),
                    label = { Text(blockTarget.label) }
                )
            }
        }

        // Control Tab Bar
        LazyRow(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("editor_tabs_row"),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(EditorControlTab.entries, key = { it.name }) { tab ->
                val icon = when (tab) {
                    EditorControlTab.PRESETS -> Icons.Default.AutoAwesome
                    EditorControlTab.TYPOGRAPHY -> Icons.Default.TextFields
                    EditorControlTab.POSITION -> Icons.Default.OpenWith
                    EditorControlTab.EFFECTS -> Icons.Default.BlurOn
                    EditorControlTab.DECOR -> Icons.Default.Palette
                    EditorControlTab.BACKGROUND -> Icons.Default.Image
                    EditorControlTab.FORMAT -> Icons.Default.AspectRatio
                }
                FilterChip(
                    selected = uiState.activeControlTab == tab,
                    onClick = { onTabSelected(tab) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_tab_${tab.name.lowercase()}"),
                    leadingIcon = { Icon(icon, contentDescription = null) },
                    label = { Text(tab.label) }
                )
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Independent scrollable control area (isolated from canvas drag gestures)
        val scrollState = rememberScrollState()
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            val activeBlockConfig = uiState.editorState.blockFor(uiState.selectedBlockTarget)
            when (uiState.activeControlTab) {
                EditorControlTab.PRESETS -> {
                    PresetsPanel(
                        currentPreset = uiState.editorState.layoutPreset,
                        onSelectPreset = onPresetSelected,
                        onOpenAutoDesignPreviews = onOpenAutoDesignPreviews
                    )
                }
                EditorControlTab.TYPOGRAPHY -> {
                    TypographyPanel(
                        blockTarget = uiState.selectedBlockTarget,
                        block = activeBlockConfig,
                        onFontSelected = onFontSelected,
                        onFontSizeChanged = onFontSizeChanged,
                        onBoldToggled = onBoldToggled,
                        onItalicToggled = onItalicToggled,
                        onAlignSelected = onTextAlignSelected,
                        onColorSelected = onTextColorSelected,
                        onLineSpacingChanged = onLineSpacingChanged,
                        onLetterSpacingChanged = onLetterSpacingChanged,
                        onOpacityChanged = onTextOpacityChanged,
                        onSliderGestureEnded = onSliderGestureEnded,
                        onResetBlockStyle = onResetBlockStyle
                    )
                }
                EditorControlTab.POSITION -> {
                    PositionPanel(
                        blockTarget = uiState.selectedBlockTarget,
                        block = activeBlockConfig,
                        onPositionChanged = onBlockPositionChanged,
                        onCenterHorizontally = onCenterBlockHorizontally,
                        onSliderGestureEnded = onSliderGestureEnded,
                        onResetBlockPosition = onResetBlockPosition
                    )
                }
                EditorControlTab.EFFECTS -> {
                    EffectsPanel(
                        effects = uiState.editorState.textEffects,
                        onEffectsChanged = onTextEffectsChanged,
                        onSliderGestureEnded = onSliderGestureEnded
                    )
                }
                EditorControlTab.DECOR -> {
                    DecorativePanel(
                        decor = uiState.editorState.decorativeElements,
                        onDecorChanged = onDecorChanged,
                        onSliderGestureEnded = onSliderGestureEnded
                    )
                }
                EditorControlTab.BACKGROUND -> {
                    BackgroundAdjustmentPanel(
                        selectedBackground = uiState.selectedBackground,
                        adjustments = uiState.editorState.backgroundAdjustments,
                        onChangeBackgroundClick = onBrowseThemesClick,
                        onAdjustmentsChanged = onBackgroundAdjustmentsChanged,
                        onSliderGestureEnded = onSliderGestureEnded,
                        onResetBackgroundAdjustments = onResetBackgroundAdjustments,
                        onToggleStockCreditVisibility = onToggleStockCreditVisibility
                    )
                }
                EditorControlTab.FORMAT -> {
                    AspectRatioPanel(
                        editorState = uiState.editorState,
                        onRatioSelected = onAspectRatioSelected,
                        onCustomRatioChanged = onCustomAspectRatioChanged,
                        onSliderGestureEnded = onSliderGestureEnded
                    )
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}
