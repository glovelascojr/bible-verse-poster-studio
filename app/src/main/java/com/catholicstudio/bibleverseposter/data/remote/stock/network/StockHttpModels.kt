package com.catholicstudio.bibleverseposter.data.remote.stock.network

import com.catholicstudio.bibleverseposter.domain.stock.RedactedCredential
import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import java.util.Locale

enum class StockHttpMethod {
    GET,
    POST
}

data class StockNetworkConfig(
    val connectTimeoutMs: Long = 10_000L,
    val readTimeoutMs: Long = 15_000L,
    val writeTimeoutMs: Long = 10_000L,
    val callTimeoutMs: Long = 20_000L,
    val maxResponseBytes: Long = DEFAULT_MAX_RESPONSE_BYTES,
    val allowSensitiveRequestLogging: Boolean = false
) {
    init {
        require(connectTimeoutMs > 0L) { "connectTimeoutMs must be > 0" }
        require(readTimeoutMs > 0L) { "readTimeoutMs must be > 0" }
        require(writeTimeoutMs > 0L) { "writeTimeoutMs must be > 0" }
        require(callTimeoutMs > 0L) { "callTimeoutMs must be > 0" }
        require(maxResponseBytes in 1024L..(10L * 1024L * 1024L)) {
            "maxResponseBytes must be safely bounded for low-RAM devices"
        }
        require(!allowSensitiveRequestLogging) {
            "Sensitive request logging must remain disabled."
        }
    }

    companion object {
        const val DEFAULT_MAX_RESPONSE_BYTES = 2L * 1024L * 1024L
    }
}

data class StockHttpRequest(
    val url: String,
    val method: StockHttpMethod = StockHttpMethod.GET,
    val headers: Map<String, String> = emptyMap(),
    val queryParameters: Map<String, String> = emptyMap(),
    val sensitiveKeys: Set<String> = DEFAULT_SENSITIVE_KEYS
) {
    fun redactedSummary(): String {
        val redactedHeaders = headers.entries.joinToString(", ") { (k, v) ->
            val masked = if (k.lowercase(Locale.ROOT) in sensitiveKeys) {
                RedactedCredential.REDACTED_MARKER
            } else {
                v
            }
            "$k=$masked"
        }
        val redactedParams = queryParameters.entries.joinToString(", ") { (k, v) ->
            val masked = if (k.lowercase(Locale.ROOT) in sensitiveKeys) {
                RedactedCredential.REDACTED_MARKER
            } else {
                v
            }
            "$k=$masked"
        }
        return "StockHttpRequest(method=$method, url=${StockUrlValidator.redactSensitiveUrl(url)}, headers=[$redactedHeaders], queryParams=[$redactedParams])"
    }

    override fun toString(): String = redactedSummary()

    companion object {
        val DEFAULT_SENSITIVE_KEYS = setOf(
            "authorization",
            "x-api-key",
            "client-id",
            "key",
            "api_key",
            "apikey",
            "token",
            "access_token",
            "client_id",
            "client_secret",
            "secret",
            "cookie",
            "set-cookie"
        )
    }
}

data class StockHttpResponse(
    val statusCode: Int,
    val body: String,
    val headers: Map<String, String> = emptyMap()
) {
    fun headerIgnoreCase(name: String): String? =
        headers.entries.firstOrNull { it.key.equals(name, ignoreCase = true) }?.value
}

sealed class StockHttpError {
    abstract val safeMessage: String

    data class InvalidRequest(override val safeMessage: String) : StockHttpError()

    data class Timeout(override val safeMessage: String) : StockHttpError()

    data class Cancelled(override val safeMessage: String) : StockHttpError()

    data class Unauthorized(
        val statusCode: Int,
        override val safeMessage: String
    ) : StockHttpError()

    data class NotFound(override val safeMessage: String) : StockHttpError()

    data class RateLimited(
        val retryAfterSeconds: Long?,
        override val safeMessage: String
    ) : StockHttpError()

    data class ClientError(
        val statusCode: Int,
        override val safeMessage: String,
        val safeResponseBody: String? = null
    ) : StockHttpError()

    data class ServerError(
        val statusCode: Int,
        override val safeMessage: String
    ) : StockHttpError()

    data class PayloadTooLarge(
        val maxBytes: Long,
        override val safeMessage: String
    ) : StockHttpError()

    data class NetworkFailure(override val safeMessage: String) : StockHttpError()
}

sealed class StockHttpResult {
    data class Success(val response: StockHttpResponse) : StockHttpResult()
    data class Failure(val error: StockHttpError) : StockHttpResult()
}
