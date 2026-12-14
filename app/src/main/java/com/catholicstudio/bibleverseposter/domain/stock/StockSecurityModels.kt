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
        pattern = "(?i)(Bearer|Client-ID)\\s*:?\\s+[A-Za-z0-9._~+/=-]+"
    )

    fun isValidHttpsUrl(rawUrl: String?): Boolean {
        val normalized = rawUrl?.trim() ?: return false
        if (normalized.isEmpty()) return false
        if ('\\' in normalized || normalized.any { it.isISOControl() }) return false
        val uri = runCatching { URI(normalized) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        if (!uri.userInfo.isNullOrEmpty()) return false
        val rawHost = uri.host?.trim()?.lowercase(Locale.ROOT) ?: return false
        if (rawHost.isEmpty()) return false
        if (isDisallowedLocalOrPrivateHost(rawHost)) return false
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
        val host = uri.host?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT) ?: return false
        return allowedHostSuffixes.any { suffix ->
            val cleanSuffix = suffix.lowercase(Locale.ROOT).trimEnd('.')
            host == cleanSuffix || host.endsWith(".$cleanSuffix")
        }
    }

    fun isAllowedProviderUrl(
        rawUrl: String?,
        allowedHostSuffixes: Set<String>,
        allowAnyPublicHttpsHost: Boolean
    ): Boolean {
        if (!isValidHttpsUrl(rawUrl)) return false
        return if (allowAnyPublicHttpsHost) true else isAllowedHost(rawUrl, allowedHostSuffixes)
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

    private fun isDisallowedLocalOrPrivateHost(rawHost: String): Boolean {
        val host = rawHost.trim().trimEnd('.').lowercase(Locale.ROOT)
        if (host.isEmpty()) return true
        if (host == "localhost" ||
            host.endsWith(".localhost") ||
            host.endsWith(".local") ||
            host.endsWith(".internal") ||
            host.endsWith(".home.arpa") ||
            host == "169.254.169.254" ||
            host == "metadata.google.internal"
        ) {
            return true
        }

        // Bracketed IPv6 literal (e.g. [::1], [fe80::1], [::ffff:127.0.0.1])
        if (host.startsWith('[') || host.endsWith(']')) {
            if (!host.startsWith('[') || !host.endsWith(']')) return true
            val inner = host.substring(1, host.length - 1)
            if (inner.isEmpty() || '%' in inner) return true
            if (!inner.all { it.isDigit() || it == ':' || it == '.' || it in 'a'..'f' }) {
                return true
            }
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return isDisallowedInetAddress(addr)
        }

        if ('%' in host || ':' in host) {
            // Zone ID or unbracketed colon host
            return true
        }

        // Reject obfuscated/non-canonical numeric IPv4 literals (hex 0x..., decimal integer, octal 0177...)
        val labels = host.split('.')
        val allNumericLabels = labels.isNotEmpty() && labels.all { isNumericIpLabel(it) }
        if (allNumericLabels) {
            if (labels.size != 4) return true
            for (label in labels) {
                if (label.startsWith("0x")) return true
                if (label.length > 1 && label.startsWith('0')) return true
                val octet = label.toIntOrNull() ?: return true
                if (octet !in 0..255) return true
            }
            val addr = runCatching { InetAddress.getByName(host) }.getOrNull() ?: return true
            return isDisallowedInetAddress(addr)
        }

        return false
    }

    private fun isNumericIpLabel(label: String): Boolean {
        if (label.isEmpty()) return false
        if (label.startsWith("0x")) {
            val hexPart = label.substring(2)
            return hexPart.isNotEmpty() && hexPart.all { it.isDigit() || it in 'a'..'f' }
        }
        return label.all { it.isDigit() }
    }

    private fun isDisallowedInetAddress(addr: InetAddress): Boolean {
        if (addr.isAnyLocalAddress ||
            addr.isLoopbackAddress ||
            addr.isLinkLocalAddress ||
            addr.isSiteLocalAddress ||
            addr.isMulticastAddress
        ) {
            return true
        }
        val bytes = addr.address
        if (bytes.size == 4) {
            return isDisallowedIpv4Bytes(
                b0 = bytes[0].toInt() and 0xFF,
                b1 = bytes[1].toInt() and 0xFF,
                b2 = bytes[2].toInt() and 0xFF
            )
        }
        if (bytes.size == 16) {
            val b0 = bytes[0].toInt() and 0xFF
            val b1 = bytes[1].toInt() and 0xFF
            // Unique Local Address (ULA fc00::/7)
            if ((b0 and 0xFE) == 0xFC) return true
            // Link-local (fe80::/10), Site-local deprecated (fec0::/10), Multicast (ff00::/8)
            if (b0 == 0xFE && (b1 and 0x80) == 0x80) return true
            if (b0 == 0xFF) return true
            // IPv4-compatible (::/96) or IPv4-mapped (::ffff:0:0/96)
            val prefixZeros10 = (0 until 10).all { bytes[it].toInt() == 0 }
            val isV4Compat = prefixZeros10 && bytes[10].toInt() == 0 && bytes[11].toInt() == 0
            val isV4Mapped = prefixZeros10 &&
                (bytes[10].toInt() and 0xFF) == 0xFF &&
                (bytes[11].toInt() and 0xFF) == 0xFF
            // NAT64 well-known prefix 64:ff9b::/96
            val isNat64 = b0 == 0x00 && b1 == 0x64 &&
                (bytes[2].toInt() and 0xFF) == 0xFF &&
                (bytes[3].toInt() and 0xFF) == 0x9B &&
                (4 until 12).all { bytes[it].toInt() == 0 }
            if (isV4Compat || isV4Mapped || isNat64) {
                return isDisallowedIpv4Bytes(
                    b0 = bytes[12].toInt() and 0xFF,
                    b1 = bytes[13].toInt() and 0xFF,
                    b2 = bytes[14].toInt() and 0xFF
                )
            }
            // 6to4 prefix (2002::/16) embedding an IPv4 address in bytes 2..5
            if (b0 == 0x20 && b1 == 0x02) {
                return isDisallowedIpv4Bytes(
                    b0 = bytes[2].toInt() and 0xFF,
                    b1 = bytes[3].toInt() and 0xFF,
                    b2 = bytes[4].toInt() and 0xFF
                )
            }
        }
        return false
    }

    private fun isDisallowedIpv4Bytes(b0: Int, b1: Int, b2: Int): Boolean {
        return b0 == 0 || // 0.0.0.0/8
            b0 == 10 || // 10.0.0.0/8
            (b0 == 100 && (b1 and 0xC0) == 64) || // 100.64.0.0/10 CGNAT
            b0 == 127 || // 127.0.0.0/8 loopback
            (b0 == 169 && b1 == 254) || // 169.254.0.0/16 link-local / cloud metadata
            (b0 == 172 && b1 in 16..31) || // 172.16.0.0/12
            (b0 == 192 && b1 == 0 && b2 == 0) || // 192.0.0.0/24 IETF protocol assignments
            (b0 == 192 && b1 == 0 && b2 == 2) || // 192.0.2.0/24 TEST-NET-1
            (b0 == 192 && b1 == 168) || // 192.168.0.0/16
            (b0 == 198 && (b1 == 18 || b1 == 19)) || // 198.18.0.0/15 benchmarking
            b0 >= 224 // 224.0.0.0/4 multicast + 240.0.0.0/4 reserved/broadcast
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
     * Public API access requiring zero credentials or API keys (e.g., Openverse anonymous API v1).
     */
    data object PublicAnonymous : StockProviderAuthMode()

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
        StockProviderAuthMode.PublicAnonymous -> true
        is StockProviderAuthMode.BackendProxy -> StockUrlValidator.isValidHttpsUrl(authMode.proxyBaseUrl)
        is StockProviderAuthMode.UserProvidedDevKey -> !authMode.apiKey.isBlank
    }
}

interface StockProviderConfigProvider {
    suspend fun getConfig(
        provider: com.catholicstudio.bibleverseposter.domain.model.StockImageProvider
    ): StockProviderRuntimeConfig
}
