package com.catholicstudio.bibleverseposter.domain.stock

import java.net.InetAddress
import java.net.URI
import java.util.Locale

/**
 * Wrapper for secret API keys or tokens that prevents accidental exposure
 * in logs, exception messages, UI state, or test output.
 */
class RedactedCredential private constructor(
    private var secretChars: CharArray
) {
    val isBlank: Boolean
        get() = secretChars.isEmpty() || secretChars.all { it.isWhitespace() }

    fun <T> useSecret(block: (String) -> T): T {
        val raw = secretChars.concatToString()
        return block(raw)
    }

    fun clear() {
        secretChars.fill('\u0000')
        secretChars = CharArray(0)
    }

    override fun toString(): String = REDACTED_MARKER

    override fun equals(other: Any?): Boolean = other is RedactedCredential &&
        secretChars.contentEquals(other.secretChars)

    override fun hashCode(): Int = REDACTED_MARKER.hashCode()

    companion object {
        const val REDACTED_MARKER = "[REDACTED]"

        fun fromRaw(rawValue: String): RedactedCredential {
            return RedactedCredential(rawValue.trim().toCharArray())
        }
    }
}

/**
 * Validates external stock-image and API URLs before storing them in domain models
 * or issuing network requests.
 */
object StockUrlValidator {

    private val SENSITIVE_QUERY_KEYS = setOf(
        "key",
        "api_key",
        "apikey",
        "token",
        "access_token",
        "client_id",
        "client_secret",
        "secret",
        "auth",
        "authorization",
        "signature",
        "sig"
    )

    private val INLINE_SECRET_REGEX = Regex(
        pattern = "(?i)(key|api_key|apikey|token|access_token|client_id|client_secret|secret|auth|signature|sig)=([^&\\s]+)"
    )

    private val BEARER_OR_CLIENT_ID_REGEX = Regex(
        pattern = "(?i)(Bearer|Client-ID)\\s+[A-Za-z0-9._~+/=-]+"
    )

    fun isValidHttpsUrl(rawUrl: String?): Boolean {
        val normalized = rawUrl?.trim() ?: return false
        if (normalized.isEmpty()) return false
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val host = uri.host?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (host.isEmpty()) return false
        if (isDisallowedLocalOrPrivateHost(host)) return false
        return true
    }

    fun sanitizeHttpsUrlOrNull(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim() ?: return null
        return if (isValidHttpsUrl(trimmed)) trimmed else null
    }

    fun requireValidHttpsUrl(rawUrl: String?, fieldName: String): String {
        val trimmed = rawUrl?.trim()
        require(isValidHttpsUrl(trimmed)) {
            "Invalid or insecure URL for $fieldName: HTTPS URL required."
        }
        return trimmed!!
    }

    fun isAllowedHost(rawUrl: String?, allowedHostSuffixes: Set<String>): Boolean {
        if (!isValidHttpsUrl(rawUrl)) return false
        val uri = runCatching { URI(rawUrl!!.trim()) }.getOrNull() ?: return false
        val host = uri.host?.lowercase(Locale.ROOT) ?: return false
        return allowedHostSuffixes.any { suffix ->
            val cleanSuffix = suffix.lowercase(Locale.ROOT)
            host == cleanSuffix || host.endsWith(".$cleanSuffix")
        }
    }

    fun redactSensitiveUrl(rawUrl: String?): String {
        if (rawUrl.isNullOrBlank()) return ""
        val uri = runCatching { URI(rawUrl.trim()) }.getOrNull()
            ?: return sanitizeLogMessage(rawUrl)

        val rawQuery = uri.rawQuery
        if (rawQuery.isNullOrEmpty()) {
            return "${uri.scheme ?: "https"}://${uri.authority.orEmpty()}${uri.rawPath.orEmpty()}"
        }

        val redactedQuery = rawQuery.split('&').joinToString("&") { pair ->
            val idx = pair.indexOf('=')
            if (idx <= 0) {
                pair
            } else {
                val key = pair.substring(0, idx)
                if (key.lowercase(Locale.ROOT) in SENSITIVE_QUERY_KEYS) {
                    "$key=${RedactedCredential.REDACTED_MARKER}"
                } else {
                    pair
                }
            }
        }

        return buildString {
            if (!uri.scheme.isNullOrEmpty()) append(uri.scheme).append("://")
            if (!uri.authority.isNullOrEmpty()) append(uri.authority)
            if (!uri.rawPath.isNullOrEmpty()) append(uri.rawPath)
            append('?').append(redactedQuery)
        }
    }

    fun sanitizeLogMessage(message: String?): String {
        if (message.isNullOrBlank()) return "Unknown network or provider error"
        val queryMasked = INLINE_SECRET_REGEX.replace(message) { match ->
            "${match.groupValues[1]}=${RedactedCredential.REDACTED_MARKER}"
        }
        return BEARER_OR_CLIENT_ID_REGEX.replace(queryMasked) { match ->
            "${match.groupValues[1]} ${RedactedCredential.REDACTED_MARKER}"
        }
    }

    private fun isDisallowedLocalOrPrivateHost(host: String): Boolean {
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host == "169.254.169.254"
        ) {
            return true
        }

        val isNumericLiteral = host.all { it.isDigit() || it == '.' || it == ':' || it in 'a'..'f' || it in 'A'..'F' }
        if (isNumericLiteral) {
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            if (addr.isAnyLocalAddress ||
                addr.isLoopbackAddress ||
                addr.isLinkLocalAddress ||
                addr.isSiteLocalAddress ||
                addr.isMulticastAddress
            ) {
                return true
            }
        }
        return false
    }
}

sealed class StockProviderAuthMode {
    data object Unconfigured : StockProviderAuthMode()

    data class BackendProxy(
        val proxyBaseUrl: String,
        val clientToken: RedactedCredential? = null
    ) : StockProviderAuthMode() {
        init {
            StockUrlValidator.requireValidHttpsUrl(proxyBaseUrl, "proxyBaseUrl")
        }

        override fun toString(): String =
            "BackendProxy(proxyBaseUrl=${StockUrlValidator.redactSensitiveUrl(proxyBaseUrl)}, hasClientToken=${clientToken != null && !clientToken.isBlank})"
    }

    /**
     * Development-only local testing key configuration.
     * Not secure for production APK distribution; production builds should use [BackendProxy].
     */
    data class UserProvidedDevKey(
        val apiKey: RedactedCredential
    ) : StockProviderAuthMode() {
        override fun toString(): String =
            "UserProvidedDevKey(apiKey=${RedactedCredential.REDACTED_MARKER})"
    }
}

data class StockProviderRuntimeConfig(
    val provider: com.catholicstudio.bibleverseposter.domain.model.StockImageProvider,
    val enabled: Boolean,
    val authMode: StockProviderAuthMode,
    val disabledReason: String? = null
) {
    fun isConfigured(): Boolean = when (authMode) {
        StockProviderAuthMode.Unconfigured -> false
        is StockProviderAuthMode.BackendProxy -> StockUrlValidator.isValidHttpsUrl(authMode.proxyBaseUrl)
        is StockProviderAuthMode.UserProvidedDevKey -> !authMode.apiKey.isBlank
    }
}

interface StockProviderConfigProvider {
    suspend fun getConfig(
        provider: com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
    ): StockProviderRuntimeConfig
}
