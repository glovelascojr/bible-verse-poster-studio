package com.catholicstudio.bibleverseposter.data.remote.stock.config

import com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
import com.catholicstudio.bibleverseposter.domain.repository.PreferencesRepository
import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderAuthMode
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderConfigProvider
import com.catholicstudio.bibleverseposter.domain.stock.StockProviderRuntimeConfig
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import com.example.BuildConfig
import kotlinx.coroutines.flow.first

data class StockProxyEndpointConfig(
    val proxyBaseUrl: String,
    val clientToken: RedactedCredential? = null
)

interface StockBackendProxyResolver {
    fun resolveProxyConfig(provider: StockImageProvider): StockProxyEndpointConfig?
}

/**
 * Default resolver with zero hardcoded backend URLs or credentials.
 * Production deployments plug in a real HTTPS proxy endpoint via remote config or build wiring.
 */
object UnconfiguredStockBackendProxyResolver : StockBackendProxyResolver {
    override fun resolveProxyConfig(provider: StockImageProvider): StockProxyEndpointConfig? = null
}

/**
 * Resolves the Cloudflare Workers Free HTTPS stock search endpoint (`/stock/search`)
 * for Pixabay and Unsplash when `CLOUDFLARE_STOCK_PROXY_BASE_URL` is configured with a
 * valid public HTTPS URL. Openverse remains strictly on direct public API v1 search.
 */
class CloudflareStockBackendProxyResolver(
    private val proxyBaseUrlProvider: () -> String = { BuildConfig.CLOUDFLARE_STOCK_PROXY_BASE_URL }
) : StockBackendProxyResolver {

    override fun resolveProxyConfig(provider: StockImageProvider): StockProxyEndpointConfig? {
        val cleanBase = StockUrlValidator.sanitizeHttpsUrlOrNull(proxyBaseUrlProvider())
            ?.trimEnd('/')
            ?: return null

        val endpoint = when (provider) {
            StockImageProvider.PIXABAY,
            StockImageProvider.UNSPLASH -> "$cleanBase/stock/search"
            StockImageProvider.OPENVERSE -> return null
        }
        return StockProxyEndpointConfig(proxyBaseUrl = endpoint)
    }
}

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
 * Production-safe configuration provider combining DataStore enable toggles with
 * server-side proxy configuration. Never embeds third-party API keys inside the APK,
 * never enables Pixabay or Unsplash without valid backend proxy configuration,
 * and allows Openverse anonymous search via official API v1 when enabled.
 */
class PreferencesAwareStockProviderConfigProvider(
    private val preferencesRepository: PreferencesRepository,
    private val proxyResolver: StockBackendProxyResolver = UnconfiguredStockBackendProxyResolver
) : StockProviderConfigProvider {

    override suspend fun getConfig(provider: StockImageProvider): StockProviderRuntimeConfig {
        val prefs = preferencesRepository.observePreferences().first()
        val proxyEndpoint = proxyResolver.resolveProxyConfig(provider)
            ?.takeIf { StockUrlValidator.isValidHttpsUrl(it.proxyBaseUrl) }

        return when (provider) {
            StockImageProvider.PIXABAY -> {
                if (proxyEndpoint == null) {
                    StockProviderRuntimeConfig(
                        provider = provider,
                        enabled = false,
                        authMode = StockProviderAuthMode.Unconfigured,
                        disabledReason = "Pixabay requires backend proxy configuration."
                    )
                } else {
                    StockProviderRuntimeConfig(
                        provider = provider,
                        enabled = prefs.pixabayEnabled,
                        authMode = StockProviderAuthMode.BackendProxy(
                            proxyBaseUrl = proxyEndpoint.proxyBaseUrl,
                            clientToken = proxyEndpoint.clientToken
                        ),
                        disabledReason = if (prefs.pixabayEnabled) null else "Pixabay is disabled in Settings."
                    )
                }
            }
            StockImageProvider.UNSPLASH -> {
                if (proxyEndpoint == null) {
                    StockProviderRuntimeConfig(
                        provider = provider,
                        enabled = false,
                        authMode = StockProviderAuthMode.Unconfigured,
                        disabledReason = "Unsplash requires Access Key or backend proxy configuration."
                    )
                } else {
                    StockProviderRuntimeConfig(
                        provider = provider,
                        enabled = prefs.unsplashEnabled,
                        authMode = StockProviderAuthMode.BackendProxy(
                            proxyBaseUrl = proxyEndpoint.proxyBaseUrl,
                            clientToken = proxyEndpoint.clientToken
                        ),
                        disabledReason = if (prefs.unsplashEnabled) null else "Unsplash is disabled in Settings."
                    )
                }
            }
            StockImageProvider.OPENVERSE -> {
                val authMode = if (proxyEndpoint != null) {
                    StockProviderAuthMode.BackendProxy(
                        proxyBaseUrl = proxyEndpoint.proxyBaseUrl,
                        clientToken = proxyEndpoint.clientToken
                    )
                } else {
                    StockProviderAuthMode.PublicAnonymous
                }
                StockProviderRuntimeConfig(
                    provider = provider,
                    enabled = prefs.openverseEnabled,
                    authMode = authMode,
                    disabledReason = if (prefs.openverseEnabled) null else "Openverse is disabled in Settings."
                )
            }
        }
    }
}

/**
 * In-memory runtime configuration store supporting proxy, public anonymous API,
 * local dev-key testing, or explicit disabled states without persisting credentials.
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
            StockProviderAuthMode.PublicAnonymous,
            StockProviderAuthMode.Unconfigured,
            null -> Unit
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

