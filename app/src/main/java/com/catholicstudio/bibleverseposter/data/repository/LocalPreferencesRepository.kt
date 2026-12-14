package com.catholicstudio.bibleverseposter.data.repository

import com.catholicstudio.bibleverseposter.data.local.datastore.StudioPreferencesDataStore
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import kotlinx.coroutines.flow.Flow

class LocalPreferencesRepository(
    private val dataStore: StudioPreferencesDataStore
) : PreferencesRepository {

    override fun observePreferences(): Flow<StudioPreferences> = dataStore.preferencesFlow

    override suspend fun setThemeMode(themeMode: AppThemeMode) {
        dataStore.updateThemeMode(themeMode)
    }

    override suspend fun setDefaultAspectRatio(aspectRatio: AspectRatioPreset) {
        dataStore.updateDefaultAspectRatio(aspectRatio)
    }

    override suspend fun setDefaultLanguage(language: String) {
        dataStore.updateDefaultLanguage(language)
    }

    override suspend fun setStockProviderEnabled(provider: StockImageProvider, enabled: Boolean) {
        dataStore.updateStockProviderEnabled(provider, enabled)
    }
}
