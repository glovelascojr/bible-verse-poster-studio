package com.catholicstudio.bibleverseposter.ui.screens.editor

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.FormatAlignRight
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FormatAlignCenter
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.EditorLayoutPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterEditorState
import com.catholicstudio.bibleverseposter.domain.model.PosterFontFamily
import com.catholicstudio.bibleverseposter.domain.model.PosterTextAlign
import com.catholicstudio.bibleverseposter.domain.model.PosterTextBlockTarget
import com.catholicstudio.bibleverseposter.domain.model.TextBlockConfig
import com.catholicstudio.bibleverseposter.domain.model.TextEffectsConfig
import com.catholicstudio.bibleverseposter.ui.components.PosterFontMapper
import com.example.R
import kotlin.math.roundToInt

internal val EDITORIAL_TEXT_PALETTE = listOf(
    0xFFFFF8EE, // Warm Ivory
    0xFFFFFFFF, // Pure White
    0xFFF2CF77, // Liturgical Gold
    0xFFD9AE4C, // Antique Brass
    0xFFE6CFA8, // Parchment Champagne
    0xFFE8C5C0, // Soft Rose
    0xFF6E1B2E, // Liturgical Burgundy
    0xFF1F1619, // Deep Nocturne
    0xFF3E4E42, // Olive Charcoal
    0xFF2B3A4A  // Midnight Slate
)

@Composable
fun PresetsPanel(
    currentPreset: EditorLayoutPreset,
    onSelectPreset: (EditorLayoutPreset) -> Unit,
    onOpenAutoDesignPreviews: () -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.45f)),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = stringResource(R.string.editor_auto_design_presets_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                FilledTonalButton(
                    onClick = onOpenAutoDesignPreviews,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("editor_open_auto_design_previews_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(stringResource(R.string.editor_open_auto_design_previews_cta))
                }
            }
        }

        Text(
            text = stringResource(R.string.editor_presets_title),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = stringResource(R.string.editor_presets_helper),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        EditorLayoutPreset.entries.forEach { preset ->
            val selected = preset == currentPreset
            Card(
                onClick = { onSelectPreset(preset) },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("editor_preset_${preset.name.lowercase()}"),
                shape = MaterialTheme.shapes.medium,
                colors = CardDefaults.cardColors(
                    containerColor = if (selected) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                    } else {
                        MaterialTheme.colorScheme.surface
                    }
                ),
                border = BorderStroke(
                    width = if (selected) 1.5.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = preset.displayName,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = preset.subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (selected) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = preset.displayName,
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TypographyPanel(
    blockTarget: PosterTextBlockTarget,
    block: TextBlockConfig,
    onFontSelected: (PosterFontFamily) -> Unit,
    onFontSizeChanged: (Float, Boolean) -> Unit,
    onBoldToggled: (Boolean) -> Unit,
    onItalicToggled: (Boolean) -> Unit,
    onAlignSelected: (PosterTextAlign) -> Unit,
    onColorSelected: (Long) -> Unit,
    onLineSpacingChanged: (Float, Boolean) -> Unit,
    onLetterSpacingChanged: (Float, Boolean) -> Unit,
    onOpacityChanged: (Float, Boolean) -> Unit,
    onSliderGestureEnded: () -> Unit,
    onResetBlockStyle: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(
            text = "${stringResource(R.string.editor_typography_font_label)} (${blockTarget.label})",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 4.dp)
        ) {
            items(PosterFontFamily.entries, key = { it.name }) { font ->
                val selected = font == block.fontFamily
                FilterChip(
                    selected = selected,
                    onClick = { onFontSelected(font) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_font_${font.name.lowercase()}"),
                    label = {
                        Text(
                            text = font.displayName,
                            fontFamily = PosterFontMapper.toComposeFontFamily(font),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                )
            }
        }

        EditorSliderRow(
            label = stringResource(R.string.editor_typography_size_label),
            valueText = "${block.fontSizeSp.roundToInt()} sp",
            value = block.fontSizeSp,
            valueRange = TextBlockConfig.MIN_FONT_SIZE_SP..TextBlockConfig.MAX_FONT_SIZE_SP,
            onValueChange = { onFontSizeChanged(it, true) },
            onValueChangeFinished = onSliderGestureEnded,
            sliderTag = "editor_font_size_slider"
        )

        Text(
            text = stringResource(R.string.editor_typography_style_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = block.isBold,
                onClick = { onBoldToggled(!block.isBold) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("editor_bold_toggle"),
                leadingIcon = { Icon(Icons.Default.FormatBold, contentDescription = null) },
                label = { Text("Bold") }
            )
            FilterChip(
                selected = block.isItalic,
                onClick = { onItalicToggled(!block.isItalic) },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("editor_italic_toggle"),
                leadingIcon = { Icon(Icons.Default.FormatItalic, contentDescription = null) },
                label = { Text("Italic") }
            )
            PosterTextAlign.entries.forEach { align ->
                val icon = when (align) {
                    PosterTextAlign.LEFT -> Icons.AutoMirrored.Filled.FormatAlignLeft
                    PosterTextAlign.CENTER -> Icons.Default.FormatAlignCenter
                    PosterTextAlign.RIGHT -> Icons.AutoMirrored.Filled.FormatAlignRight
                }
                FilterChip(
                    selected = block.textAlign == align,
                    onClick = { onAlignSelected(align) },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("editor_align_${align.name.lowercase()}"),
                    leadingIcon = { Icon(icon, contentDescription = align.label) },
                    label = { Text(align.label) }
                )
            }
        }

        Text(
            text = stringResource(R.string.editor_typography_color_label),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        ColorSwatchRow(
            colors = EDITORIAL_TEXT_PALETTE,
            selectedArgb = block.colorArgb,
            onColorSelected = onColorSelected
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_typography_line_spacing_label),
            valueText = String.format("%.2fx", block.lineSpacingMultiplier),
            value = block.lineSpacingMultiplier,
            valueRange = TextBlockConfig.MIN_LINE_SPACING..TextBlockConfig.MAX_LINE_SPACING,
            onValueChange = { onLineSpacingChanged(it, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_typography_letter_spacing_label),
            valueText = String.format("%.2f em", block.letterSpacingEm),
            value = block.letterSpacingEm,
            valueRange = TextBlockConfig.MIN_LETTER_SPACING_EM..TextBlockConfig.MAX_LETTER_SPACING_EM,
            onValueChange = { onLetterSpacingChanged(it, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_typography_opacity_label),
            valueText = "${(block.opacity * 100f).roundToInt()}%",
            value = block.opacity,
            valueRange = TextBlockConfig.MIN_OPACITY..1.0f,
            onValueChange = { onOpacityChanged(it, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        OutlinedButton(
            onClick = onResetBlockStyle,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("editor_reset_block_style")
        ) {
            Text(stringResource(R.string.editor_reset_block_style))
        }
    }
}

@Composable
fun PositionPanel(
    blockTarget: PosterTextBlockTarget,
    block: TextBlockConfig,
    onPositionChanged: (Float?, Float?, Float?, Boolean) -> Unit,
    onCenterHorizontally: () -> Unit,
    onSliderGestureEnded: () -> Unit,
    onResetBlockPosition: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = stringResource(R.string.editor_position_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }

        Text(
            text = "Adjusting: ${blockTarget.label}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_position_x_label),
            valueText = "${(block.centerXFraction * 100f).roundToInt()}%",
            value = block.centerXFraction,
            valueRange = 0.15f..0.85f,
            onValueChange = { onPositionChanged(it, null, null, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_position_y_label),
            valueText = "${(block.centerYFraction * 100f).roundToInt()}%",
            value = block.centerYFraction,
            valueRange = TextBlockConfig.SAFE_VERTICAL_MIN..TextBlockConfig.SAFE_VERTICAL_MAX,
            onValueChange = { onPositionChanged(null, it, null, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSliderRow(
            label = stringResource(R.string.editor_position_width_label),
            valueText = "${(block.widthFraction * 100f).roundToInt()}%",
            value = block.widthFraction,
            valueRange = TextBlockConfig.MIN_WIDTH_FRACTION..TextBlockConfig.MAX_WIDTH_FRACTION,
            onValueChange = { onPositionChanged(null, null, it, true) },
            onValueChangeFinished = onSliderGestureEnded
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedButton(
                onClick = onCenterHorizontally,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
            ) {
                Text(stringResource(R.string.editor_position_center_x_button))
            }
            OutlinedButton(
                onClick = onResetBlockPosition,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .testTag("editor_reset_block_position")
            ) {
                Text(stringResource(R.string.editor_reset_block_position))
            }
        }
    }
}

@Composable
fun EffectsPanel(
    effects: TextEffectsConfig,
    onEffectsChanged: (Boolean, (TextEffectsConfig) -> TextEffectsConfig) -> Unit,
    onSliderGestureEnded: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        EditorSliderRow(
            label = stringResource(R.string.editor_effects_contrast_label),
            valueText = "${(effects.contrastOverlayAlpha * 100f).roundToInt()}%",
            value = effects.contrastOverlayAlpha,
            valueRange = 0f..0.75f,
            onValueChange = { alpha ->
                onEffectsChanged(true) { it.copy(contrastOverlayAlpha = alpha) }
            },
            onValueChangeFinished = onSliderGestureEnded
        )

        EditorSwitchRow(
            label = stringResource(R.string.editor_effects_shadow_toggle),
            checked = effects.shadowEnabled,
            onCheckedChange = { enabled ->
                onEffectsChanged(false) { it.copy(shadowEnabled = enabled) }
            },
            testTag = "editor_shadow_toggle"
        )
        if (effects.shadowEnabled) {
            EditorSliderRow(
                label = stringResource(R.string.editor_effects_shadow_radius_label),
                valueText = "${effects.shadowRadiusDp.roundToInt()} dp",
                value = effects.shadowRadiusDp,
                valueRange = 0f..20f,
                onValueChange = { radius ->
                    onEffectsChanged(true) { it.copy(shadowRadiusDp = radius) }
                },
                onValueChangeFinished = onSliderGestureEnded
            )
            Text(
                text = stringResource(R.string.editor_effects_shadow_color_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ColorSwatchRow(
                colors = listOf(0x99000000, 0xCC000000, 0x993D0E1B, 0x992D2118),
                selectedArgb = effects.shadowColorArgb,
                onColorSelected = { color ->
                    onEffectsChanged(false) { it.copy(shadowColorArgb = color) }
                }
            )
        }

        EditorSwitchRow(
            label = stringResource(R.string.editor_effects_outline_toggle),
            checked = effects.outlineEnabled,
            onCheckedChange = { enabled ->
                onEffectsChanged(false) { it.copy(outlineEnabled = enabled) }
            },
            testTag = "editor_outline_toggle"
        )
        if (effects.outlineEnabled) {
            EditorSliderRow(
                label = stringResource(R.string.editor_effects_outline_width_label),
                valueText = String.format("%.1f dp", effects.outlineWidthDp),
                value = effects.outlineWidthDp,
                valueRange = 0.5f..5f,
                onValueChange = { width ->
                    onEffectsChanged(true) { it.copy(outlineWidthDp = width) }
                },
                onValueChangeFinished = onSliderGestureEnded
            )
            Text(
                text = stringResource(R.string.editor_effects_outline_color_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ColorSwatchRow(
                colors = listOf(0xFF1F1619, 0xFF4A1320, 0xFF000000, 0xFFFFF8EE, 0xFFD9AE4C),
                selectedArgb = effects.outlineColorArgb,
                onColorSelected = { color ->
                    onEffectsChanged(false) { it.copy(outlineColorArgb = color) }
                }
            )
        }

        EditorSwitchRow(
            label = stringResource(R.string.editor_effects_panel_toggle),
            checked = effects.panelEnabled,
            onCheckedChange = { enabled ->
                onEffectsChanged(false) { it.copy(panelEnabled = enabled) }
            },
            testTag = "editor_panel_toggle"
        )
        if (effects.panelEnabled) {
            EditorSliderRow(
                label = stringResource(R.string.editor_effects_panel_opacity_label),
                valueText = "${(effects.panelOpacity * 100f).roundToInt()}%",
                value = effects.panelOpacity,
                valueRange = 0.05f..0.95f,
                onValueChange = { opacity ->
                    onEffectsChanged(true) { it.copy(panelOpacity = opacity) }
                },
                onValueChangeFinished = onSliderGestureEnded
            )
            EditorSliderRow(
                label = stringResource(R.string.editor_effects_panel_radius_label),
                valueText = "${effects.panelCornerRadiusDp.roundToInt()} dp",
                value = effects.panelCornerRadiusDp,
                valueRange = 0f..40f,
                onValueChange = { radius ->
                    onEffectsChanged(true) { it.copy(panelCornerRadiusDp = radius) }
                },
                onValueChangeFinished = onSliderGestureEnded
            )
            Text(
                text = stringResource(R.string.editor_effects_panel_color_label),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            ColorSwatchRow(
                colors = listOf(0xFF1C1417, 0xFF441320, 0xFF28322B, 0xFF1E2733, 0xFFFFF8EE),
                selectedArgb = effects.panelColorArgb,
                onColorSelected = { color ->
                    onEffectsChanged(false) { it.copy(panelColorArgb = color) }
                }
            )
        }
    }
}

@Composable
internal fun EditorSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    sliderTag: String? = null
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            onValueChangeFinished = onValueChangeFinished,
            valueRange = valueRange,
            modifier = if (sliderTag != null) {
                Modifier.fillMaxWidth().testTag(sliderTag)
            } else {
                Modifier.fillMaxWidth()
            }
        )
    }
}

@Composable
internal fun EditorSwitchRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = if (testTag != null) Modifier.testTag(testTag) else Modifier
        )
    }
}

@Composable
internal fun ColorSwatchRow(
    colors: List<Long>,
    selectedArgb: Long,
    onColorSelected: (Long) -> Unit
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        contentPadding = PaddingValues(vertical = 4.dp)
    ) {
        items(colors, key = { it }) { colorArgb ->
            val selected = colorArgb == selectedArgb
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Color(colorArgb))
                    .border(
                        width = if (selected) 3.dp else 1.dp,
                        color = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        shape = CircleShape
                    )
                    .clickable { onColorSelected(colorArgb) }
                    .testTag("editor_color_${colorArgb.toULong().toString(16)}"),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    val lum = Color(colorArgb).let { it.red * 0.299f + it.green * 0.587f + it.blue * 0.114f }
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = if (lum > 0.6f) Color(0xFF1F1619) else Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}
