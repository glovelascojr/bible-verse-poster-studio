package com.catholicstudio.bibleverseposter.ui.screens.settings

import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset

data class SettingsUiState(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val defaultAspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
    val defaultLanguage: String = "English"
)
