package com.catholicstudio.bibleverseposter.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.catholicstudio.bibleverseposter.data.remote.stock.config.DefaultDisabledStockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.model.AppThemeMode
import com.catholicstudio.bibleverseposter.domain.model.AspectRatioPreset
import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
    private val preferencesRepository: PreferencesRepository,
    private val stockProviderConfigProvider: StockProviderConfigProvider =
        DefaultDisabledStockProviderConfigProvider()
) : ViewModel() {

    private val refreshTrigger = MutableStateFlow(0)

    val uiState: StateFlow<SettingsUiState> = combine(
        preferencesRepository.observePreferences(),
        refreshTrigger
    ) { prefs, _ ->
        val providerSettings = StockImageProvider.entries.map { provider ->
            val runtimeConfig = stockProviderConfigProvider.getConfig(provider)
            val isConfigured = runtimeConfig.isConfigured()
            val prefEnabled = prefs.isStockProviderEnabled(provider)
            val effectiveEnabled = isConfigured && runtimeConfig.enabled && prefEnabled
            val status = when {
                !isConfigured -> StockProviderStatus.NotConfigured(
                    runtimeConfig.disabledReason
                        ?: "${provider.displayName} requires backend configuration."
                )
                !effectiveEnabled -> StockProviderStatus.Disabled(
                    runtimeConfig.disabledReason
                        ?: "${provider.displayName} is disabled."
                )
                else -> StockProviderStatus.Available
            }
            StockProviderSettingItem(
                provider = provider,
                isEnabled = effectiveEnabled,
                isConfigured = isConfigured,
                status = status,
                canToggle = isConfigured
            )
        }

        SettingsUiState(
            themeMode = prefs.themeMode,
            defaultAspectRatio = prefs.defaultAspectRatio,
            defaultLanguage = prefs.defaultLanguage,
            stockProviders = providerSettings
        )
    }.stateIn(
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

    fun onStockProviderToggled(provider: StockImageProvider, enabled: Boolean) {
        viewModelScope.launch {
            val runtimeConfig = stockProviderConfigProvider.getConfig(provider)
            val safeEnabled = if (enabled && !runtimeConfig.isConfigured()) {
                false
            } else {
                enabled
            }
            preferencesRepository.setStockProviderEnabled(provider, safeEnabled)
            refreshTrigger.value += 1
        }
    }

    fun refreshStockProviderStatuses() {
        refreshTrigger.value += 1
    }

    class Factory(
        private val preferencesRepository: PreferencesRepository,
        private val stockProviderConfigProvider: StockProviderConfigProvider =
            DefaultDisabledStockProviderConfigProvider()
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(
                preferencesRepository = preferencesRepository,
                stockProviderConfigProvider = stockProviderConfigProvider
            ) as T
        }
    }
}
