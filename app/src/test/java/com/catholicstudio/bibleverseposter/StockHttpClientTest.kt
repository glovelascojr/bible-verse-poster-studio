package com.catholicstudio.bibleverseposter

import com.catholicstudio.bibleverseposter.data.remote.stock.network.OkHttpStockHttpClient
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpError
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpRequest
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockHttpResult
import com.catholicstudio.bibleverseposter.data.remote.stock.network.StockNetworkConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Timeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean

class StockHttpClientTest {

    private class FakeCall(
        private val request: Request,
        private val onExecute: (FakeCall, Callback) -> Unit
    ) : Call {
        private val cancelled = AtomicBoolean(false)
        private val executed = AtomicBoolean(false)

        override fun request(): Request = request
        override fun execute(): Response = error("Synchronous execute not used")
        override fun enqueue(responseCallback: Callback) {
            executed.set(true)
            onExecute(this, responseCallback)
        }
        override fun cancel() {
            cancelled.set(true)
        }
        override fun isExecuted(): Boolean = executed.get()
        override fun isCanceled(): Boolean = cancelled.get()
        override fun clone(): Call = FakeCall(request, onExecute)
        override fun timeout(): Timeout = Timeout.NONE
    }

    private fun buildOkHttpResponse(
        request: Request,
        code: Int,
        body: String,
        headers: Map<String, String> = emptyMap()
    ): Response {
        val builder = Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("HTTP $code")
            .body(body.toResponseBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> builder.addHeader(k, v) }
        return builder.build()
    }

    @Test
    fun `rejects insecure urls before touching call factory`() = runTest {
        var factoryCalled = false
        val client = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                factoryCalled = true
                FakeCall(req) { _, _ -> }
            }
        )

        val result = client.execute(StockHttpRequest(url = "http://api.openverse.org/v1/images/"))
        assertTrue(result is StockHttpResult.Failure)
        assertTrue((result as StockHttpResult.Failure).error is StockHttpError.InvalidRequest)
        assertFalse(factoryCalled)
    }

    @Test
    fun `maps success and filters unsafe headers while keeping rate limit headers`() = runTest {
        val client = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                FakeCall(req) { call, cb ->
                    cb.onResponse(
                        call,
                        buildOkHttpResponse(
                            request = req,
                            code = 200,
                            body = """{"ok":true}""",
                            headers = mapOf(
                                "X-Ratelimit-Remaining" to "199",
                                "Set-Cookie" to "session=secretCookie"
                            )
                        )
                    )
                }
            }
        )

        val result = client.execute(
            StockHttpRequest(
                url = "https://api.openverse.org/v1/images/",
                headers = mapOf("Authorization" to "secret-token-xyz")
            )
        )
        assertTrue(result is StockHttpResult.Success)
        val response = (result as StockHttpResult.Success).response
        assertEquals(200, response.statusCode)
        assertEquals("""{"ok":true}""", response.body)
        assertEquals("199", response.headerIgnoreCase("x-ratelimit-remaining"))
        assertNull(response.headerIgnoreCase("set-cookie"))
    }

    @Test
    fun `maps 401, 404, 429 with retry after, 500, and timeout safely`() = runTest {
        suspend fun runWithCode(code: Int, headers: Map<String, String> = emptyMap()): StockHttpError {
            val client = OkHttpStockHttpClient(
                callFactory = Call.Factory { req ->
                    FakeCall(req) { call, cb ->
                        cb.onResponse(call, buildOkHttpResponse(req, code, "err", headers))
                    }
                }
            )
            val result = client.execute(StockHttpRequest(url = "https://api.unsplash.com/search/photos"))
            return (result as StockHttpResult.Failure).error
        }

        assertTrue(runWithCode(401) is StockHttpError.Unauthorized)
        assertTrue(runWithCode(404) is StockHttpError.NotFound)

        val rateLimited = runWithCode(429, mapOf("Retry-After" to "60"))
        assertTrue(rateLimited is StockHttpError.RateLimited)
        assertEquals(60L, (rateLimited as StockHttpError.RateLimited).retryAfterSeconds)

        assertTrue(runWithCode(503) is StockHttpError.ServerError)

        val timeoutClient = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                FakeCall(req) { call, cb ->
                    cb.onFailure(call, SocketTimeoutException("connect timed out"))
                }
            }
        )
        val timeoutRes = timeoutClient.execute(StockHttpRequest(url = "https://pixabay.com/api/"))
        assertTrue((timeoutRes as StockHttpResult.Failure).error is StockHttpError.Timeout)
    }

    @Test
    fun `enforces response payload size cap and scrubs secrets from network exceptions`() = runTest {
        val smallLimitClient = OkHttpStockHttpClient(
            config = StockNetworkConfig(maxResponseBytes = 1024L),
            callFactory = Call.Factory { req ->
                FakeCall(req) { call, cb ->
                    val hugeBody = "a".repeat(2048)
                    cb.onResponse(call, buildOkHttpResponse(req, 200, hugeBody))
                }
            }
        )
        val oversizedResult = smallLimitClient.execute(
            StockHttpRequest(url = "https://api.unsplash.com/photos")
        )
        assertTrue((oversizedResult as StockHttpResult.Failure).error is StockHttpError.PayloadTooLarge)

        val leakyExceptionClient = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                FakeCall(req) { call, cb ->
                    cb.onFailure(
                        call,
                        IOException("Failed calling https://pixabay.com/api/?key=TOPSECRETKEY123 with Bearer SECRETBEARER")
                    )
                }
            }
        )
        val failureRes = leakyExceptionClient.execute(StockHttpRequest(url = "https://pixabay.com/api/"))
        val errorMsg = (failureRes as StockHttpResult.Failure).error.safeMessage
        assertFalse(errorMsg.contains("TOPSECRETKEY123"))
        assertFalse(errorMsg.contains("SECRETBEARER"))
        assertTrue(errorMsg.contains("[REDACTED]"))
    }

    @Test
    fun `coroutine cancellation cancels in-flight call and request toString redacts secrets`() = runTest {
        val callWasCancelled = AtomicBoolean(false)
        val client = OkHttpStockHttpClient(
            callFactory = Call.Factory { req ->
                object : Call {
                    override fun request(): Request = req
                    override fun execute(): Response = error("unused")
                    override fun enqueue(responseCallback: Callback) {
                        // Leave request in-flight until coroutine is cancelled
                    }
                    override fun cancel() {
                        callWasCancelled.set(true)
                    }
                    override fun isExecuted(): Boolean = true
                    override fun isCanceled(): Boolean = callWasCancelled.get()
                    override fun clone(): Call = this
                    override fun timeout(): Timeout = Timeout.NONE
                }
            }
        )

        val request = StockHttpRequest(
            url = "https://api.unsplash.com/search/photos?client_id=UNSPLASH_SECRET",
            headers = mapOf("Authorization" to "Client-ID SUPER_SECRET_TOKEN"),
            queryParameters = mapOf("key" to "PIXABAY_SECRET", "q" to "sunrise")
        )
        val summary = request.toString()
        assertFalse(summary.contains("UNSPLASH_SECRET"))
        assertFalse(summary.contains("SUPER_SECRET_TOKEN"))
        assertFalse(summary.contains("PIXABAY_SECRET"))
        assertTrue(summary.contains("q=sunrise"))

        var caughtCancellation = false
        val job = launch {
            try {
                client.execute(request)
            } catch (_: CancellationException) {
                caughtCancellation = true
            }
        }
        testScheduler.advanceUntilIdle()
        job.cancel()
        testScheduler.advanceUntilIdle()

        assertTrue(callWasCancelled.get())
        assertTrue(caughtCancellation)
    }
}
