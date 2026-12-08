package com.catholicstudio.bibleverseposter.domain.repository

import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import kotlinx.coroutines.flow.Flow

data class StudioPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val defaultAspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
    val defaultLanguage: String = "English"
)

interface PreferencesRepository {
    fun observePreferences(): Flow<StudioPreferences>
    suspend fun setThemeMode(themeMode: AppThemeMode)
    suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset)
    suspend fun setDefaultLanguage(language: String)
}
