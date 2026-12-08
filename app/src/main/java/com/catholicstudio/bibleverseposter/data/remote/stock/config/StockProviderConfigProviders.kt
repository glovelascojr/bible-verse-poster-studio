package com.catholicstudio.bibleverseposter.data.remote.stock.config

import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig

/**
 * Default Phase 6A configuration source: returns an unconfigured/disabled state
 * without embedding any permanent keys or performing external calls.
 */
class DefaultDisabledStockProviderConfigProvider : StockProviderConfigProvider {
    override suspend fun getConfig(provider: StockImageProvider): StockProviderRuntimeConfig {
        return StockProviderRuntimeConfig(
            provider = provider,
            enabled = false,
            authMode = StockProviderAuthMode.Unconfigured,
            disabledReason = "${provider.displayName} is not configured yet."
        )
    }
}

/**
 * In-memory runtime configuration store supporting proxy, local dev-key testing,
 * or explicit disabled states without persisting credentials into Room or APK resources.
 */
class InMemoryStockProviderConfigProvider(
    initialConfigs: Map<StockImageProvider, StockProviderRuntimeConfig> = emptyMap()
) : StockProviderConfigProvider {

    private val configs = initialConfigs.toMutableMap()

    fun setConfig(config: StockProviderRuntimeConfig) {
        configs[config.provider] = config
    }

    fun clearConfig(provider: StockImageProvider) {
        val current = configs.remove(provider)
        when (val mode = current?.authMode) {
            is StockProviderAuthMode.UserProvidedDevKey -> mode.apiKey.clear()
            is StockProviderAuthMode.BackendProxy -> mode.clientToken?.clear()
            StockProviderAuthMode.Unconfigured, null -> Unit
        }
    }

    override suspend fun getConfig(provider: StockImageProvider): StockProviderRuntimeConfig {
        return configs[provider] ?: StockProviderRuntimeConfig(
            provider = provider,
            enabled = false,
            authMode = StockProviderAuthMode.Unconfigured,
            disabledReason = "No runtime configuration supplied for ${provider.displayName}."
        )
    }
}
