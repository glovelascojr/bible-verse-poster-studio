package com.catholicstudio.bibleverseposter.ui.screens.settings

import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus

data class StockProviderSettingItem(
    val provider: StockImageProvider,
    val isEnabled: Boolean,
    val isConfigured: Boolean,
    val status: StockProviderStatus,
    val canToggle: Boolean
)

data class SettingsUiState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val defaultAspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
    val defaultLanguage: String = "English",
    val stockProviders: List<StockProviderSettingItem> = emptyList()
)
