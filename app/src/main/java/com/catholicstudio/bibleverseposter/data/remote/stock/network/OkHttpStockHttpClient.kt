package com.catholicstudio.bibleverseposter.data.remote.stock.network

import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

class OkHttpStockHttpClient(
    override val config: StockNetworkConfig = StockNetworkConfig(),
    private val callFactory: Call.Factory = defaultOkHttpClient(config)
) : StockHttpClient {

    override suspend fun execute(request: StockHttpRequest): StockHttpResult {
        if (!StockUrlValidator.isValidHttpsUrl(request.url)) {
            return StockHttpResult.Failure(
                StockHttpError.InvalidRequest("Rejected non-HTTPS or disallowed request URL.")
            )
        }

        val baseHttpUrl = request.url.trim().toHttpUrlOrNull()
            ?: return StockHttpResult.Failure(
                StockHttpError.InvalidRequest("Malformed HTTPS request URL.")
            )

        val finalUrl = if (request.queryParameters.isEmpty()) {
            baseHttpUrl
        } else {
            val builder = baseHttpUrl.newBuilder()
            request.queryParameters.forEach { (key, value) ->
                builder.addQueryParameter(key, value)
            }
            builder.build()
        }

        val okRequestBuilder = Request.Builder().url(finalUrl)
        request.headers.forEach { (name, value) ->
            okRequestBuilder.addHeader(name, value)
        }

        when (request.method) {
            StockHttpMethod.GET -> okRequestBuilder.get()
            StockHttpMethod.POST -> okRequestBuilder.post(ByteArray(0).toRequestBody(null))
        }

        val okRequest = okRequestBuilder.build()

        return try {
            suspendCancellableCoroutine { continuation ->
                val call = callFactory.newCall(okRequest)
                continuation.invokeOnCancellation {
                    call.cancel()
                }

                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isActive) return
                        val error = when {
                            call.isCanceled() -> StockHttpError.Cancelled("Network request cancelled.")
                            e is SocketTimeoutException || e is InterruptedIOException ->
                                StockHttpError.Timeout("Network request timed out.")
                            else -> StockHttpError.NetworkFailure(
                                StockUrlValidator.sanitizeLogMessage(e.message)
                            )
                        }
                        continuation.resume(StockHttpResult.Failure(error))
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!continuation.isActive) {
                            response.close()
                            return
                        }
                        val mappedResult = response.use { res ->
                            mapResponse(res)
                        }
                        if (continuation.isActive) {
                            continuation.resume(mappedResult)
                        }
                    }
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            StockHttpResult.Failure(
                StockHttpError.NetworkFailure(StockUrlValidator.sanitizeLogMessage(t.message))
            )
        }
    }

    private fun mapResponse(response: Response): StockHttpResult {
        val statusCode = response.code
        val safeHeaders = extractAllowedHeaders(response)

        val bodyBytesResult = readBoundedBody(response, config.maxResponseBytes)
        if (bodyBytesResult.isFailure) {
            val err = bodyBytesResult.exceptionOrNull()
            return if (err is PayloadLimitExceededException) {
                StockHttpResult.Failure(
                    StockHttpError.PayloadTooLarge(
                        maxBytes = config.maxResponseBytes,
                        safeMessage = "Response exceeded maximum allowed size of ${config.maxResponseBytes} bytes."
                    )
                )
            } else {
                StockHttpResult.Failure(
                    StockHttpError.NetworkFailure(StockUrlValidator.sanitizeLogMessage(err?.message))
                )
            }
        }

        val bodyText = bodyBytesResult.getOrThrow().toString(Charsets.UTF_8)

        return when (statusCode) {
            in 200..299 -> StockHttpResult.Success(
                StockHttpResponse(
                    statusCode = statusCode,
                    body = bodyText,
                    headers = safeHeaders
                )
            )
            401, 403 -> StockHttpResult.Failure(
                StockHttpError.Unauthorized(
                    statusCode = statusCode,
                    safeMessage = "Provider authorization failed (HTTP $statusCode)."
                )
            )
            404 -> StockHttpResult.Failure(
                StockHttpError.NotFound("Requested provider resource was not found (HTTP 404).")
            )
            429 -> StockHttpResult.Failure(
                StockHttpError.RateLimited(
                    retryAfterSeconds = parseRetryAfterSeconds(
                        retryAfterHeader = response.header("Retry-After"),
                        rateLimitResetHeader = response.header("X-Ratelimit-Reset")
                    ),
                    safeMessage = "Provider rate limit reached (HTTP 429)."
                )
            )
            in 400..499 -> StockHttpResult.Failure(
                StockHttpError.ClientError(
                    statusCode = statusCode,
                    safeMessage = "Provider rejected request (HTTP $statusCode).",
                    safeResponseBody = bodyText
                        .takeIf { it.isNotBlank() }
                        ?.let { StockUrlValidator.sanitizeLogMessage(it.take(256)) }
                )
            )
            in 500..599 -> StockHttpResult.Failure(
                StockHttpError.ServerError(
                    statusCode = statusCode,
                    safeMessage = "Provider service error (HTTP $statusCode)."
                )
            )
            else -> StockHttpResult.Failure(
                StockHttpError.NetworkFailure("Unexpected HTTP status $statusCode.")
            )
        }
    }

    private fun readBoundedBody(response: Response, maxBytes: Long): Result<ByteArray> = runCatching {
        val body = response.body ?: return@runCatching ByteArray(0)
        val declaredLength = body.contentLength()
        if (declaredLength > maxBytes) {
            throw PayloadLimitExceededException()
        }
        body.byteStream().use { input ->
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(8192)
            var totalRead = 0L
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                totalRead += read
                if (totalRead > maxBytes) {
                    throw PayloadLimitExceededException()
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }
    }

    private fun extractAllowedHeaders(response: Response): Map<String, String> {
        val allowed = setOf(
            "retry-after",
            "x-ratelimit-limit",
            "x-ratelimit-remaining",
            "x-ratelimit-reset",
            "content-type"
        )
        val result = linkedMapOf<String, String>()
        for (i in 0 until response.headers.size) {
            val name = response.headers.name(i)
            if (name.lowercase() in allowed) {
                result[name] = response.headers.value(i)
            }
        }
        return result
    }

    private fun parseRetryAfterSeconds(
        retryAfterHeader: String?,
        rateLimitResetHeader: String?
    ): Long? {
        val numericRetry = retryAfterHeader?.trim()?.toLongOrNull()
        if (numericRetry != null) {
            return numericRetry.coerceAtLeast(0L)
        }
        val resetEpochSeconds = rateLimitResetHeader?.trim()?.toLongOrNull() ?: return null
        val nowSeconds = System.currentTimeMillis() / 1000L
        return (resetEpochSeconds - nowSeconds).coerceAtLeast(0L)
    }

    private class PayloadLimitExceededException : IOException("Payload limit exceeded")

    companion object {
        fun defaultOkHttpClient(config: StockNetworkConfig): OkHttpClient {
            // Never attach HttpLoggingInterceptor or follow cross-host redirects automatically
            // to prevent credential/token leakage.
            return OkHttpClient.Builder()
                .connectTimeout(config.connectTimeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(config.readTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(config.writeTimeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(config.callTimeoutMs, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }
    }
}
