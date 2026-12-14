package com.catholicstudio.bibleverseposter.data.remote.stock.network

import com.catholicstudio.bibleverseposter.domain.stock.StockUrlValidator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

data class StockBinaryPayload(
    val bytes: ByteArray,
    val contentType: String?
)

sealed class StockBinaryDownloadResult {
    data class Success(val payload: StockBinaryPayload) : StockBinaryDownloadResult()

    data class Failure(
        val title: String,
        val safeMessage: String,
        val httpStatusCode: Int? = null,
        val isCancelled: Boolean = false
    ) : StockBinaryDownloadResult()
}

interface StockBinaryDownloader {
    suspend fun downloadImageBytes(
        url: String,
        allowedHostSuffixes: Set<String>,
        maxBytes: Long = DEFAULT_MAX_STOCK_IMAGE_BYTES,
        allowAnyPublicHttpsHost: Boolean = false
    ): StockBinaryDownloadResult

    companion object {
        const val DEFAULT_MAX_STOCK_IMAGE_BYTES = 12L * 1024L * 1024L
    }
}

/**
 * Security-hardened OkHttp image downloader for stock photo backgrounds.
 *
 * Security & 4GB-RAM protections:
 * - Enforces HTTPS-only URLs and provider host allowlists.
 * - Disables automatic redirects (`followRedirects = false`) to block open-redirect tricks.
 * - Attaches zero API credentials or logging interceptors to CDN asset requests.
 * - Rejects non-image Content-Type headers before buffering full payload.
 * - Streams bounded bytes with cooperative coroutine cancellation.
 */
class OkHttpStockBinaryDownloader(
    private val callFactory: Call.Factory = defaultBinaryClient(),
    private val requireHttpsAndAllowlist: Boolean = true
) : StockBinaryDownloader {

    override suspend fun downloadImageBytes(
        url: String,
        allowedHostSuffixes: Set<String>,
        maxBytes: Long,
        allowAnyPublicHttpsHost: Boolean
    ): StockBinaryDownloadResult {
        val trimmedUrl = url.trim()
        if (requireHttpsAndAllowlist) {
            if (!StockUrlValidator.isValidHttpsUrl(trimmedUrl)) {
                return StockBinaryDownloadResult.Failure(
                    title = "Invalid Stock Image URL",
                    safeMessage = "Blocked non-HTTPS or unsafe stock image URL."
                )
            }
            if (!allowAnyPublicHttpsHost && !StockUrlValidator.isAllowedHost(trimmedUrl, allowedHostSuffixes)) {
                return StockBinaryDownloadResult.Failure(
                    title = "Disallowed Image Host",
                    safeMessage = "Blocked stock image URL from an untrusted host."
                )
            }
        }

        val request = try {
            Request.Builder()
                .url(trimmedUrl)
                .get()
                .build()
        } catch (e: IllegalArgumentException) {
            return StockBinaryDownloadResult.Failure(
                title = "Invalid Stock Image URL",
                safeMessage = "Malformed stock image URL."
            )
        }

        return try {
            suspendCancellableCoroutine { continuation ->
                val call = callFactory.newCall(request)
                continuation.invokeOnCancellation {
                    call.cancel()
                }

                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) {
                        if (!continuation.isActive) return
                        val result = when {
                            call.isCanceled() -> StockBinaryDownloadResult.Failure(
                                title = "Download Cancelled",
                                safeMessage = "Stock image download was cancelled.",
                                isCancelled = true
                            )
                            e is SocketTimeoutException || e is InterruptedIOException ->
                                StockBinaryDownloadResult.Failure(
                                    title = "Download Timed Out",
                                    safeMessage = "Downloading the stock image timed out. Check your connection and retry."
                                )
                            else -> StockBinaryDownloadResult.Failure(
                                title = "Download Failed",
                                safeMessage = StockUrlValidator.sanitizeLogMessage(e.message)
                            )
                        }
                        continuation.resume(result)
                    }

                    override fun onResponse(call: Call, response: Response) {
                        if (!continuation.isActive) {
                            response.close()
                            return
                        }
                        val mapped = response.use { res ->
                            readBoundedImageResponse(
                                response = res,
                                maxBytes = maxBytes,
                                isActiveCheck = { continuation.isActive && !call.isCanceled() }
                            )
                        }
                        if (continuation.isActive) {
                            continuation.resume(mapped)
                        }
                    }
                })
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (t: Throwable) {
            StockBinaryDownloadResult.Failure(
                title = "Download Failed",
                safeMessage = StockUrlValidator.sanitizeLogMessage(t.message)
            )
        }
    }

    private fun readBoundedImageResponse(
        response: Response,
        maxBytes: Long,
        isActiveCheck: () -> Boolean
    ): StockBinaryDownloadResult {
        val code = response.code
        if (code !in 200..299) {
            val message = when (code) {
                in 300..399 -> "Blocked unexpected redirect while loading stock image (HTTP $code)."
                401, 403 -> "Stock image host denied access (HTTP $code)."
                404, 410 -> "This stock image is no longer available remotely (HTTP $code)."
                429 -> "Rate limit reached on image CDN (HTTP 429). Please wait and retry."
                else -> "Failed to load stock image (HTTP $code)."
            }
            return StockBinaryDownloadResult.Failure(
                title = "Image Unavailable",
                safeMessage = message,
                httpStatusCode = code
            )
        }

        val normalizedMime = response.header("Content-Type")
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotEmpty() }

        if (normalizedMime != null && normalizedMime !in ALLOWED_IMAGE_MIME_TYPES) {
            return StockBinaryDownloadResult.Failure(
                title = "Unsupported Image Type",
                safeMessage = "Remote host returned unsupported content type ($normalizedMime)."
            )
        }

        val body = response.body ?: return StockBinaryDownloadResult.Failure(
            title = "Empty Image Response",
            safeMessage = "Remote host returned an empty image body."
        )

        val declaredLength = body.contentLength()
        if (declaredLength > maxBytes) {
            return StockBinaryDownloadResult.Failure(
                title = "Image Too Large",
                safeMessage = "Stock image exceeds the ${maxBytes / (1024L * 1024L)} MB memory safety limit."
            )
        }

        return try {
            val output = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            var totalBytes = 0L
            body.byteStream().use { input ->
                while (true) {
                    if (!isActiveCheck()) {
                        return StockBinaryDownloadResult.Failure(
                            title = "Download Cancelled",
                            safeMessage = "Stock image download was cancelled.",
                            isCancelled = true
                        )
                    }
                    val read = input.read(buffer)
                    if (read == -1) break
                    totalBytes += read
                    if (totalBytes > maxBytes) {
                        return StockBinaryDownloadResult.Failure(
                            title = "Image Too Large",
                            safeMessage = "Stock image exceeds the ${maxBytes / (1024L * 1024L)} MB memory safety limit."
                        )
                    }
                    output.write(buffer, 0, read)
                }
            }

            if (totalBytes == 0L) {
                return StockBinaryDownloadResult.Failure(
                    title = "Empty Image Response",
                    safeMessage = "Stock image file was empty."
                )
            }

            StockBinaryDownloadResult.Success(
                StockBinaryPayload(
                    bytes = output.toByteArray(),
                    contentType = normalizedMime
                )
            )
        } catch (e: IOException) {
            StockBinaryDownloadResult.Failure(
                title = "Download Interrupted",
                safeMessage = StockUrlValidator.sanitizeLogMessage(e.message)
            )
        }
    }

    companion object {
        val ALLOWED_IMAGE_MIME_TYPES = setOf(
            "image/jpeg",
            "image/jpg",
            "image/png",
            "image/webp"
        )

        fun defaultBinaryClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15_000L, TimeUnit.MILLISECONDS)
                .readTimeout(25_000L, TimeUnit.MILLISECONDS)
                .writeTimeout(10_000L, TimeUnit.MILLISECONDS)
                .callTimeout(30_000L, TimeUnit.MILLISECONDS)
                .followRedirects(false)
                .followSslRedirects(false)
                .build()
        }
    }
}
