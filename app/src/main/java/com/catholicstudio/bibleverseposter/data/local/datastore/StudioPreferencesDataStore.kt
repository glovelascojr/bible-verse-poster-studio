package com.catholicstudio.bibleverseposter.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.repository.StudioPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.studioPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "studio_preferences"
)

class StudioPreferencesDataStore(context: Context) {

    private val dataStore = context.applicationContext.studioPreferencesDataStore

    val preferencesFlow: Flow<StudioPreferences> = dataStore.data.map { prefs ->
        StudioPreferences(
            themeMode = AppThemeMode.fromStoredValue(prefs[KEY_THEME_MODE]),
            defaultAspectRatio = AspectRatioPreset.fromStoredValue(prefs[KEY_DEFAULT_RATIO]),
            defaultLanguage = prefs[KEY_DEFAULT_LANGUAGE] ?: "English"
        )
    }

    suspend fun updateThemeMode(themeMode: AppThemeMode) {
        dataStore.edit { prefs ->
            prefs[KEY_THEME_MODE] = themeMode.name
        }
    }

    suspend fun updateDefaultAspectRatio(ratio: AspectRatioPreset) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_RATIO] = ratio.name
        }
    }

    suspend fun updateDefaultLanguage(language: String) {
        dataStore.edit { prefs ->
            prefs[KEY_DEFAULT_LANGUAGE] = language
        }
    }

    private companion object {
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DEFAULT_RATIO = stringPreferencesKey("default_aspect_ratio")
        val KEY_DEFAULT_LANGUAGE = stringPreferencesKey("default_language")
    }
}
