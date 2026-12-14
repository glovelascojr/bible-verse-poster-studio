package com.catholicstudio.bibleverseposter.ui.screens.settings

import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.ImageSearch
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.PosterDraft
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.ui.components.StudioSectionHeader
import com.example.BuildConfig
import com.example.R

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    uiState: SettingsUiState,
    onThemeModeSelected: (AppThemeMode) -> Unit,
    onDefaultLanguageSelected: (String) -> Unit,
    onDefaultAspectRatioSelected: (AspectRatioPreset) -> Unit,
    modifier: Modifier = Modifier,
    onStockProviderToggled: (StockImageProvider, Boolean) -> Unit = { _, _ -> },
    backupState: BackupRestoreUiState = BackupRestoreUiState(),
    onCreateBackupClicked: () -> Unit = {},
    onCreateDocumentPickerLaunched: () -> Unit = {},
    onExportDestinationSelected: (Uri?) -> Unit = {},
    onImportBackupClicked: () -> Unit = {},
    onOpenDocumentPickerLaunched: () -> Unit = {},
    onBackupArchiveSelected: (Uri?) -> Unit = {},
    onRecoverInterruptedRestoreClicked: () -> Unit = {},
    onReportPickerUnavailable: () -> Unit = {},
    onDismissBackupFeedback: () -> Unit = {},
    onDismissBackupPreview: () -> Unit = {},
    onToggleRestorePreferences: (Boolean) -> Unit = {},
    onRequestRestoreConfirmation: () -> Unit = {},
    onDismissRestoreConfirmation: () -> Unit = {},
    onConfirmExecuteRestore: () -> Unit = {}
) {
    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp)
                .testTag("settings_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "header") {
                StudioSectionHeader(
                    title = stringResource(R.string.settings_screen_title),
                    subtitle = stringResource(R.string.settings_screen_subtitle),
                    badgeText = stringResource(R.string.settings_badge)
                )
            }

            item(key = "appearance") {
                SettingsSectionCard(
                    icon = Icons.Outlined.Palette,
                    title = stringResource(R.string.settings_appearance_title),
                    subtitle = stringResource(R.string.settings_theme_label)
                ) {
                    ThemeOptionRow(
                        label = stringResource(R.string.settings_theme_system),
                        selected = uiState.themeMode == AppThemeMode.SYSTEM,
                        testTag = "settings_theme_system",
                        onClick = { onThemeModeSelected(AppThemeMode.SYSTEM) }
                    )
                    ThemeOptionRow(
                        label = stringResource(R.string.settings_theme_light),
                        selected = uiState.themeMode == AppThemeMode.LIGHT,
                        testTag = "settings_theme_light",
                        onClick = { onThemeModeSelected(AppThemeMode.LIGHT) }
                    )
                    ThemeOptionRow(
                        label = stringResource(R.string.settings_theme_dark),
                        selected = uiState.themeMode == AppThemeMode.DARK,
                        testTag = "settings_theme_dark",
                        onClick = { onThemeModeSelected(AppThemeMode.DARK) }
                    )
                }
            }

            item(key = "defaults") {
                SettingsSectionCard(
                    icon = Icons.Outlined.Translate,
                    title = stringResource(R.string.settings_defaults_title),
                    subtitle = null
                ) {
                    Text(
                        text = stringResource(R.string.settings_default_language_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        PosterDraft.SUPPORTED_LANGUAGES.forEach { language ->
                            FilterChip(
                                selected = uiState.defaultLanguage == language,
                                onClick = { onDefaultLanguageSelected(language) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_lang_${language.lowercase()}"),
                                label = { Text(language) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }

                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 6.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Outlined.AspectRatio,
                            contentDescription = stringResource(R.string.settings_default_ratio_label),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.settings_default_ratio_label),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        AspectRatioPreset.STANDARD_PRESETS.forEach { preset ->
                            FilterChip(
                                selected = uiState.defaultAspectRatio == preset,
                                onClick = { onDefaultAspectRatioSelected(preset) },
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .testTag("settings_ratio_${preset.name.lowercase()}"),
                                label = { Text(preset.label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            )
                        }
                    }
                }
            }

            if (uiState.stockProviders.isNotEmpty()) {
                item(key = "stock_providers") {
                    SettingsSectionCard(
                        icon = Icons.Outlined.ImageSearch,
                        title = stringResource(R.string.settings_stock_title),
                        subtitle = stringResource(R.string.settings_stock_subtitle)
                    ) {
                        uiState.stockProviders.forEachIndexed { index, item ->
                            if (index > 0) {
                                HorizontalDivider(
                                    modifier = Modifier.padding(vertical = 2.dp),
                                    color = MaterialTheme.colorScheme.outlineVariant
                                )
                            }
                            StockProviderSettingRow(
                                item = item,
                                onToggle = { checked -> onStockProviderToggled(item.provider, checked) }
                            )
                        }
                        Text(
                            text = stringResource(R.string.settings_stock_credentials_note),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            item(key = "backup_restore") {
                BackupRestoreSectionCard(
                    state = backupState,
                    onCreateBackupClicked = onCreateBackupClicked,
                    onCreateDocumentPickerLaunched = onCreateDocumentPickerLaunched,
                    onExportDestinationSelected = onExportDestinationSelected,
                    onImportBackupClicked = onImportBackupClicked,
                    onOpenDocumentPickerLaunched = onOpenDocumentPickerLaunched,
                    onBackupArchiveSelected = onBackupArchiveSelected,
                    onRecoverInterruptedRestoreClicked = onRecoverInterruptedRestoreClicked,
                    onReportPickerUnavailable = onReportPickerUnavailable,
                    onDismissFeedback = onDismissBackupFeedback
                )
            }

            item(key = "export_placeholder") {
                SettingsSectionCard(
                    icon = Icons.Outlined.FileDownload,
                    title = stringResource(R.string.settings_export_title),
                    subtitle = null,
                    badge = stringResource(R.string.settings_export_badge)
                ) {
                    SettingsInfoRow(
                        label = stringResource(R.string.settings_export_format_label),
                        value = stringResource(R.string.settings_export_format_value)
                    )
                    SettingsInfoRow(
                        label = stringResource(R.string.settings_export_quality_label),
                        value = stringResource(R.string.settings_export_quality_value)
                    )
                    Text(
                        text = stringResource(R.string.settings_export_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "about") {
                SettingsSectionCard(
                    icon = Icons.Outlined.Info,
                    title = stringResource(R.string.settings_about_title),
                    subtitle = null
                ) {
                    Text(
                        text = stringResource(R.string.settings_about_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(vertical = 4.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    SettingsInfoRow(
                        label = stringResource(R.string.settings_version_label),
                        value = BuildConfig.VERSION_NAME,
                        valueTestTag = "settings_version_value"
                    )
                    SettingsInfoRow(
                        label = stringResource(R.string.settings_package_label),
                        value = BuildConfig.APPLICATION_ID,
                        valueTestTag = "settings_package_value"
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(8.dp))
            }
        }

        BackupRestorePreviewOverlay(
            state = backupState,
            onDismissPreview = onDismissBackupPreview,
            onToggleRestorePreferences = onToggleRestorePreferences,
            onRequestRestoreConfirmation = onRequestRestoreConfirmation,
            onDismissRestoreConfirmation = onDismissRestoreConfirmation,
            onConfirmExecuteRestore = onConfirmExecuteRestore
        )
    }
}

@Composable
private fun SettingsSectionCard(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    badge: String? = null,
    content: @Composable () -> Unit
) {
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.primary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (!badge.isNullOrBlank()) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                }
            }
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            content()
        }
    }
}

@Composable
private fun ThemeOptionRow(
    label: String,
    selected: Boolean,
    testTag: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(
            selected = selected,
            onClick = onClick
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun SettingsInfoRow(
    label: String,
    value: String,
    valueTestTag: String? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.width(12.dp))
        Surface(
            shape = MaterialTheme.shapes.extraSmall,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .padding(horizontal = 10.dp, vertical = 4.dp)
                    .let { if (valueTestTag != null) it.testTag(valueTestTag) else it }
            )
        }
    }
}

@Composable
private fun StockProviderSettingRow(
    item: StockProviderSettingItem,
    onToggle: (Boolean) -> Unit
) {
    val descriptionRes = when (item.provider) {
        StockImageProvider.PIXABAY -> R.string.settings_stock_desc_pixabay
        StockImageProvider.UNSPLASH -> R.string.settings_stock_desc_unsplash
        StockImageProvider.OPENVERSE -> R.string.settings_stock_desc_openverse
    }
    val (statusLabelRes, badgeBg, badgeFg) = when (item.status) {
        StockProviderStatus.Available -> Triple(
            R.string.settings_stock_status_available,
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer
        )
        is StockProviderStatus.Disabled -> Triple(
            R.string.settings_stock_status_disabled,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
        is StockProviderStatus.NotConfigured,
        is StockProviderStatus.RateLimited,
        is StockProviderStatus.Unavailable -> Triple(
            R.string.settings_stock_status_not_configured,
            MaterialTheme.colorScheme.surfaceContainerHigh,
            MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    val toggleCd = stringResource(R.string.settings_stock_toggle_cd, item.provider.displayName)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("settings_stock_provider_${item.provider.id}"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = item.provider.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Surface(
                    shape = MaterialTheme.shapes.extraSmall,
                    color = badgeBg,
                    modifier = Modifier.testTag("settings_stock_status_${item.provider.id}")
                ) {
                    Text(
                        text = stringResource(statusLabelRes),
                        style = MaterialTheme.typography.labelSmall,
                        color = badgeFg,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = stringResource(descriptionRes),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = item.isEnabled,
            onCheckedChange = onToggle,
            enabled = item.canToggle,
            modifier = Modifier
                .heightIn(min = 48.dp)
                .semantics { contentDescription = toggleCd }
                .testTag("settings_stock_switch_${item.provider.id}")
        )
    }
}
