package com.catholicstudio.bibleverseposter.ui.screens.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.BackgroundAdjustmentsConfig
import com.catholicstudio.bibleverseposter.domain.model.DecorativeElementsConfig
import com.catholicstudio.bibleverseposter.domain.model.PosterBackgroundItem
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderCompliancePolicy
import com.example.R
import kotlin.math.roundToInt

@Composable
fun DecorativePanel(
    decor: DecorativeElementsConfig,
    onDecorChanged: (Boolean, (DecorativeElementsConfig) -> DecorativeElementsConfig) -> Unit,
    onSliderGestureEnded: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        EditorSwitchRow(
            label = stringResource(R.string.editor_decor_cross_toggle),
            checked = decor.showCrossDivider,
            onCheckedChange = { show ->
                onDecorChanged(false) { it.copy(showCrossDivider = show) }
            },
            testTag = "editor_decor_cross_toggle"
        )
        EditorSwitchRow(
            label = stringResource(R.string.editor_decor_lines_toggle),
            checked = decor.showGoldLines,
            onCheckedChange = { show ->
                onDecorChanged(false) { it.copy(showGoldLines = show) }
            },
            testTag = "editor_decor_lines_toggle"
        )
        EditorSwitchRow(
            label = stringResource(R.string.editor_decor_border_toggle),
            checked = decor.showBorderFrame,
            onCheckedChange = { show ->
                onDecorChanged(false) { it.copy(showBorderFrame = show) }
            },
            testTag = "editor_decor_border_toggle"
        )
        if (decor.showBorderFrame) {
            EditorSliderRow(
                label = stringResource(R.string.editor_decor_border_width_label),
                valueText = String.format("%.1f dp", decor.borderThicknessDp),
                value = decor.borderThicknessDp,
                valueRange = 1f..8f,
                onValueChange = { thickness ->
                    onDecorChanged(true) { it.copy(borderThicknessDp = thickness) }
                },
                onValueChangeFinished = onSliderGestureEnded
            )
        }
        EditorSwitchRow(
            label = stringResource(R.string.editor_decor_corners_toggle),
            checked = decor.showCornerAccents,
            onCheckedChange = { show ->
                onDecorChanged(false) { it.copy(showCornerAccents = show) }
            },
            testTag = "editor_decor_corners_toggle"
        )

        Text(
            text = stringResource(R.string.editor_decor_color_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        ColorSwatchRow(
            colors = listOf(0xFFD9AE4C, 0xFFF2CF77, 0xFFFCE4A6, 0xFFFFF8EE, 0xFF6E1B2E, 0xFF1F1619),
            selectedArgb = decor.borderColorArgb,
            onColorSelected = { color ->
                onDecorChanged(false) {
                    it.copy(
                        borderColorArgb = color,
                        crossDividerColorArgb = color
                    )
                }
            }
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_decor_vignette_label),
            valueText = "${(decor.vignetteStrength * 100f).roundToInt()}%",
            value = decor.vignetteStrength,
            valueRange = 0f..0.70f,
            onValueChange = { strength ->
                onDecorChanged(true) { it.copy(vignetteStrength = strength) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )
    }
}

@Composable
fun BackgroundAdjustmentPanel(
    selectedBackground: PosterBackgroundItem?,
    adjustments: BackgroundAdjustmentsConfig,
    onChangeBackgroundClick: () -> Unit,
    onAdjustmentsChanged: (Boolean, (BackgroundAdjustmentsConfig) -> BackgroundAdjustmentsConfig) -> Unit,
    onSliderGestureEnded: () -> Unit,
    onResetBackgroundAdjustments: () -> Unit,
    onToggleStockCreditVisibility: (Boolean) -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.medium,
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.editor_bg_current_label),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = selectedBackground?.displayName
                            ?: stringResource(R.string.create_bg_none_selected),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                OutlinedButton(
                    onClick = onChangeBackgroundClick,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_change_background_button")
                ) {
                    Text(stringResource(R.string.editor_bg_change_button))
                }
            }
        }

        if (selectedBackground is PosterBackgroundItem.Stock) {
            val metadata = selectedBackground.metadata
            val capabilities = StockProviderCompliancePolicy.forProvider(metadata.provider).capabilities
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_stock_attribution_card"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = stringResource(R.string.editor_stock_attribution_title),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = metadata.attributionText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "${metadata.provider.displayName} • ${metadata.licenseName}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (capabilities.allowsUserToHideExportCredit && !capabilities.requiresVisibleExportCredit) {
                        EditorSwitchRow(
                            label = stringResource(R.string.editor_stock_credit_toggle_label),
                            checked = metadata.shouldRenderVisibleCredit,
                            onCheckedChange = onToggleStockCreditVisibility,
                            testTag = "editor_stock_credit_toggle"
                        )
                    } else {
                        Text(
                            text = stringResource(
                                R.string.editor_stock_credit_required_note,
                                metadata.provider.displayName
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.testTag("editor_stock_credit_required_note")
                        )
                    }
                }
            }
        }

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_brightness_label),
            valueText = "${(adjustments.brightness * 100f).roundToInt()}%",
            value = adjustments.brightness,
            valueRange = -0.45f..0.45f,
            onValueChange = { b ->
                onAdjustmentsChanged(true) { it.copy(brightness = b) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_blur_label),
            valueText = "${adjustments.blurRadiusDp.roundToInt()} dp",
            value = adjustments.blurRadiusDp,
            valueRange = 0f..24f,
            onValueChange = { blur ->
                onAdjustmentsChanged(true) { it.copy(blurRadiusDp = blur) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_darken_label),
            valueText = "${(adjustments.darkenOverlayAlpha * 100f).roundToInt()}%",
            value = adjustments.darkenOverlayAlpha,
            valueRange = 0f..0.75f,
            onValueChange = { alpha ->
                onAdjustmentsChanged(true) { it.copy(darkenOverlayAlpha = alpha) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_lighten_label),
            valueText = "${(adjustments.lightenOverlayAlpha * 100f).roundToInt()}%",
            value = adjustments.lightenOverlayAlpha,
            valueRange = 0f..0.75f,
            onValueChange = { alpha ->
                onAdjustmentsChanged(true) { it.copy(lightenOverlayAlpha = alpha) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_scale_label),
            valueText = String.format("%.2fx", adjustments.scale),
            value = adjustments.scale,
            valueRange = 1.0f..2.5f,
            onValueChange = { scale ->
                onAdjustmentsChanged(true) { it.copy(scale = scale) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_offset_x_label),
            valueText = "${(adjustments.offsetXFraction * 100f).roundToInt()}%",
            value = adjustments.offsetXFraction,
            valueRange = -0.5f..0.5f,
            onValueChange = { ox ->
                onAdjustmentsChanged(true) { it.copy(offsetXFraction = ox) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_bg_offset_y_label),
            valueText = "${(adjustments.offsetYFraction * 100f).roundToInt()}%",
            value = adjustments.offsetYFraction,
            valueRange = -0.5f..0.5f,
            onValueChange = { oy ->
                onAdjustmentsChanged(true) { it.copy(offsetYFraction = oy) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        OutlinedButton(
            onClick = onResetBackgroundAdjustments,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("editor_reset_bg_adjustments")
        ) {
            Text(stringResource(R.string.editor_bg_reset_button))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AspectRatioPanel(
    editorState: PosterEditorState,
    onRatioSelected: (AspectRatioPreset) -> Unit,
    onCustomRatioChanged: (Float, Float, Boolean) -> Unit,
    onSliderGestureEnded: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = stringResource(R.string.editor_ratio_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            AspectRatioPreset.entries.forEach { preset ->
                FilterChip(
                    selected = editorState.aspectRatio == preset,
                    onClick = { onRatioSelected(preset) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_ratio_${preset.name.lowercase()}"),
                    label = { Text(preset.label) }
                )
            }
        }

        if (editorState.aspectRatio == AspectRatioPreset.CUSTOM) {
            EditorSliderRow(
                label = stringResource(R.string.editor_ratio_custom_w),
                valueText = editorState.customAspectWidth.roundToInt().toString(),
                value = editorState.customAspectWidth,
                valueRange = 1f..16f,
                onValueChange = { newW ->
                    onCustomRatioChanged(newW, editorState.customAspectHeight, true)
                },
                onValueChangeFinished = onSliderGestureEnded
            )
            EditorSliderRow(
                label = stringResource(R.string.editor_ratio_custom_h),
                valueText = editorState.customAspectHeight.roundToInt().toString(),
                value = editorState.customAspectHeight,
                valueRange = 1f..16f,
                onValueChange = { newH ->
                    onCustomRatioChanged(editorState.customAspectWidth, newH, true)
                },
                onValueChangeFinished = onSliderGestureEnded
            )
        }
    }
}
