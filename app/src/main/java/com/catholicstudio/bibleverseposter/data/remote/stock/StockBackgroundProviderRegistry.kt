package com.catholicstudio.bibleverseposter.data.remote.stock

import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.model.StockProviderStatus
import com.catholicstudio.bibleverseposter.domain.stock.StockBackgroundProvider

/**
 * Coordinates access to independent stock providers while keeping their
 * credentials, compliance rules, and adapters strictly decoupled.
 */
class StockBackgroundProviderRegistry(
    providers: List<StockBackgroundProvider>
) {
    private val providersByType: Map<StockImageProvider, StockBackgroundProvider> =
        providers.associateBy { it.provider }

    fun getProvider(type: StockImageProvider): StockBackgroundProvider {
        return providersByType[type]
            ?: error("No stock provider registered for ${type.displayName}")
    }

    fun allProviders(): List<StockBackgroundProvider> =
        StockImageProvider.entries.mapNotNull { providersByType[it] }

    suspend fun getAllStatuses(): Map<StockImageProvider, StockProviderStatus> {
        return StockImageProvider.entries.mapNotNull { type ->
            providersByType[type]?.let { type to it.getStatus() }
        }.toMap()
    }
}
