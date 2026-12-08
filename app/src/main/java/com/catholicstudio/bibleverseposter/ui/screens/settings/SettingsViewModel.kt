package com.catholicstudio.bibleverseposter.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = preferencesRepository.observePreferences()
        .map { prefs ->
            SettingsUiState(
                themeMode = prefs.themeMode,
                defaultAspectRatio = prefs.defaultAspectRatio,
                defaultLanguage = prefs.defaultLanguage
            )
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000L),
            initialValue = SettingsUiState()
        )

    fun onThemeModeSelected(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun onDefaultAspectRatioSelected(aspectRatio: AspectRatioPreset) {
        viewModelScope.launch {
            preferencesRepository.setDefaultAspectRatio(aspectRatio)
        }
    }

    fun onDefaultLanguageSelected(language: String) {
        viewModelScope.launch {
            preferencesRepository.setDefaultLanguage(language)
        }
    }

    class Factory(
        private val preferencesRepository: PreferencesRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(preferencesRepository) as T
        }
    }
}
