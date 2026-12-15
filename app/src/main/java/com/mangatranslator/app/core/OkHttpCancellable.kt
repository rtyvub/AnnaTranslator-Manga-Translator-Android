package com.mangatranslator.app.core

import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal data class HttpCallResult(
    val code: Int,
    val isSuccessful: Boolean,
    val body: String
)

/**
 * Executes an OkHttp [Request] inside a Kotlin coroutine so cancelling the coroutine
 * (e.g. when the user taps Stop/Cancel during batch translation) immediately cancels
 * the underlying network socket cleanly.
 */
suspend fun <T> OkHttpClient.executeCancellable(
    request: Request,
    onResponse: (Response) -> T
): T = suspendCancellableCoroutine { continuation ->
    val call = newCall(request)
    continuation.invokeOnCancellation {
        runCatching { call.cancel() }
    }
    call.enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (!continuation.isCancelled) {
                continuation.resumeWithException(e)
            }
        }

        override fun onResponse(call: Call, response: Response) {
            try {
                val parsed = response.use { onResponse(it) }
                if (!continuation.isCancelled) {
                    continuation.resume(parsed)
                }
            } catch (t: Throwable) {
                if (!continuation.isCancelled) {
                    continuation.resumeWithException(t)
                }
            }
        }
    })
}

/**
 * Executes [request] with automatic exponential backoff retries on transient HTTP 429/503 responses.
 * Closes each HTTP response cleanly before waiting so sockets do not stay open across retries.
 */
suspend fun <T> OkHttpClient.executeCancellableWithRetry(
    request: Request,
    retryDelaysMs: List<Long> = listOf(1500L, 3000L),
    retryableStatusCodes: Set<Int> = setOf(429, 503),
    delayFn: suspend (Long) -> Unit = { delay(it) },
    onResult: (code: Int, isSuccessful: Boolean, body: String) -> T
): T {
    var attempt = 0
    while (true) {
        val result = executeCancellable(request) { response ->
            HttpCallResult(
                code = response.code,
                isSuccessful = response.isSuccessful,
                body = response.body?.string().orEmpty()
            )
        }
        if (!result.isSuccessful && result.code in retryableStatusCodes && attempt < retryDelaysMs.size) {
            delayFn(retryDelaysMs[attempt])
            attempt++
            continue
        }
        return onResult(result.code, result.isSuccessful, result.body)
    }
}
