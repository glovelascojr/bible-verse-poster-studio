package com.catholicstudio.bibleverseposter.domain.repository

import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import kotlinx.coroutines.flow.Flow

data class StudioPreferences(
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    val defaultAspectRatio: AspectRatioPreset = AspectRatioPreset.RATIO_4_5,
    val defaultLanguage: String = "English",
    val pixabayEnabled: Boolean = false,
    val unsplashEnabled: Boolean = false,
    val openverseEnabled: Boolean = true
) {
    fun isStockProviderEnabled(provider: StockImageProvider): Boolean = when (provider) {
        StockImageProvider.PIXABAY -> pixabayEnabled
        StockImageProvider.UNSPLASH -> unsplashEnabled
        StockImageProvider.OPENVERSE -> openverseEnabled
    }
}

interface PreferencesRepository {
    fun observePreferences(): Flow<StudioPreferences>
    suspend fun setThemeMode(themeMode: AppThemeMode)
    suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset)
    suspend fun setDefaultLanguage(language: String)
    suspend fun setStockProviderEnabled(provider: StockImageProvider, enabled: Boolean) {}
}
