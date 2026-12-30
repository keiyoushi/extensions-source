package keiyoushi.network

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.online.HttpSource
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.CacheControl
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlin.time.Duration.Companion.minutes

/**
 * A 10-minute `max-age`: the default `cacheControl` of [get] and [head]. Requests with browser headers don't send it to
 * the server. On a `KeiSource`'s client, a 2xx response with a `Cache-Control` header lacking `max-age`, `no-store`,
 * `no-cache` and `private` is cached for the request's own `max-age`.
 */
val DEFAULT_CACHE_CONTROL: CacheControl = CacheControl.Builder().maxAge(10.minutes).build()

/**
 * Executes a GET request asynchronously the way a browser would make it, and returns the response.
 *
 * Replaces building a [Request] and calling `newCall(request).execute()` or `.await()`. Suspends until the response
 * headers arrive; cancelling the coroutine cancels the call. The caller owns the response: close it with `use`, or
 * consume it with `parseAs`/`asJsoup`, which close it.
 *
 * @param url The [HttpUrl] to request.
 * @param headers The headers to include in the request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws HttpException if [ensureSuccess] is set and the response code is not 2xx; the response is closed first.
 * @throws IOException on a network failure.
 */
suspend fun OkHttpClient.get(
    url: HttpUrl,
    headers: Headers,
    fetch: Fetch,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = call(
    Request.Builder()
        .url(url)
        .headers(headers)
        .cacheControl(cacheControl)
        .fetch(fetch)
        .build(),
    ensureSuccess,
)

/**
 * Executes a GET request asynchronously using a URL string the way a browser would make it, and returns the response.
 *
 * @param url The URL string to request.
 * @param headers The headers to include in the request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
suspend fun OkHttpClient.get(
    url: String,
    headers: Headers,
    fetch: Fetch,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = get(url.toHttpUrl(), headers, fetch, cacheControl, ensureSuccess)

/**
 * Executes a GET request asynchronously the way a browser would make it, automatically retrieving the headers from
 * the current [HttpSource] context receiver.
 *
 * @param url The [HttpUrl] to request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
context(source: HttpSource)
suspend fun OkHttpClient.get(
    url: HttpUrl,
    fetch: Fetch,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = get(url, source.headers, fetch, cacheControl, ensureSuccess)

/**
 * Executes a GET request asynchronously using a URL string the way a browser would make it, automatically retrieving
 * the headers from the current [HttpSource] context receiver.
 *
 * @param url The URL string to request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
context(source: HttpSource)
suspend fun OkHttpClient.get(
    url: String,
    fetch: Fetch,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = get(url.toHttpUrl(), source.headers, fetch, cacheControl, ensureSuccess)

/**
 * Executes a POST request asynchronously the way a browser would make it, and returns the response. Suspension,
 * response ownership and failures as in [get].
 *
 * @param url The [HttpUrl] to request.
 * @param headers The headers to include in the request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
suspend fun OkHttpClient.post(
    url: HttpUrl,
    headers: Headers,
    fetch: Fetch,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = call(
    Request.Builder()
        .url(url)
        .headers(headers)
        .post(body)
        .fetch(fetch)
        .build(),
    ensureSuccess,
)

/**
 * Executes a POST request asynchronously using a URL string the way a browser would make it, and returns the
 * response.
 *
 * @param url The URL string to request.
 * @param headers The headers to include in the request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
suspend fun OkHttpClient.post(
    url: String,
    headers: Headers,
    fetch: Fetch,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = post(url.toHttpUrl(), headers, fetch, body, ensureSuccess)

/**
 * Executes a POST request asynchronously the way a browser would make it, automatically retrieving the headers from
 * the current [HttpSource] context receiver.
 *
 * @param url The [HttpUrl] to request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
context(source: HttpSource)
suspend fun OkHttpClient.post(
    url: HttpUrl,
    fetch: Fetch,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = post(url, source.headers, fetch, body, ensureSuccess)

/**
 * Executes a POST request asynchronously using a URL string the way a browser would make it, automatically
 * retrieving the headers from the current [HttpSource] context receiver.
 *
 * @param url The URL string to request.
 * @param fetch How a browser would make the request, see [Fetch].
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
context(source: HttpSource)
suspend fun OkHttpClient.post(
    url: String,
    fetch: Fetch,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = post(url.toHttpUrl(), source.headers, fetch, body, ensureSuccess)

/**
 * Executes a [Request] built by hand asynchronously and returns the response, for what the helpers above don't
 * cover: other methods, or a request built from another one. It goes out as built unless it has a [Fetch] set with
 * `Request.Builder.fetch`. Suspension and response ownership as in [get].
 *
 * @param request The request to send.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws HttpException if [ensureSuccess] is set and the response code is not 2xx; the response is closed first.
 * @throws IOException on a network failure.
 */
suspend fun OkHttpClient.call(
    request: Request,
    ensureSuccess: Boolean = true,
): Response {
    // OkHttp fails on its own dispatcher thread, so the caller's stack is captured up front to keep the trace useful
    val callStack = Exception().stackTrace
    val response = newCall(request).await(callStack)
    if (ensureSuccess && !response.isSuccessful) {
        response.close()
        throw HttpException(response.code).apply { stackTrace = callStack }
    }
    return response
}

/**
 * Executes a PUT request asynchronously and returns the response. It goes out as built, without a [Fetch]; suspension,
 * response ownership and failures as in [get].
 *
 * @param url The [HttpUrl] to request.
 * @param headers The headers to include in the request.
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
suspend fun OkHttpClient.put(
    url: HttpUrl,
    headers: Headers,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = call(
    Request.Builder()
        .url(url)
        .headers(headers)
        .put(body)
        .build(),
    ensureSuccess,
)

/**
 * Executes a PUT request asynchronously using a URL string and returns the response.
 *
 * @param url The URL string to request.
 * @param headers The headers to include in the request.
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
suspend fun OkHttpClient.put(
    url: String,
    headers: Headers,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = put(url.toHttpUrl(), headers, body, ensureSuccess)

/**
 * Executes a PUT request asynchronously using a URL string, automatically retrieving the
 * headers from the current [HttpSource] context receiver.
 *
 * @param url The URL string to request.
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
context(source: HttpSource)
suspend fun OkHttpClient.put(
    url: String,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = put(url, source.headers, body, ensureSuccess)

/**
 * Executes a PUT request asynchronously, automatically retrieving the
 * headers from the current [HttpSource] context receiver.
 *
 * @param url The [HttpUrl] to request.
 * @param body The request body payload.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
context(source: HttpSource)
suspend fun OkHttpClient.put(
    url: HttpUrl,
    body: RequestBody,
    ensureSuccess: Boolean = true,
): Response = put(url, source.headers, body, ensureSuccess)

/**
 * Executes a HEAD request asynchronously and returns the response. It goes out as built, without a [Fetch]; suspension,
 * response ownership and failures as in [get].
 *
 * @param url The [HttpUrl] to request.
 * @param headers The headers to include in the request.
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
suspend fun OkHttpClient.head(
    url: HttpUrl,
    headers: Headers,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = call(
    Request.Builder()
        .url(url)
        .headers(headers)
        .cacheControl(cacheControl)
        .head()
        .build(),
    ensureSuccess,
)

/**
 * Executes a HEAD request asynchronously using a URL string and returns the response.
 *
 * @param url The URL string to request.
 * @param headers The headers to include in the request.
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
suspend fun OkHttpClient.head(
    url: String,
    headers: Headers,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = head(url.toHttpUrl(), headers, cacheControl, ensureSuccess)

/**
 * Executes a HEAD request asynchronously using a URL string, automatically retrieving the
 * headers from the current [HttpSource] context receiver.
 *
 * @param url The URL string to request.
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 * @throws IllegalArgumentException if [url] is not a valid URL.
 */
context(source: HttpSource)
suspend fun OkHttpClient.head(
    url: String,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = head(url, source.headers, cacheControl, ensureSuccess)

/**
 * Executes a HEAD request asynchronously, automatically retrieving the
 * headers from the current [HttpSource] context receiver.
 *
 * @param url The [HttpUrl] to request.
 * @param cacheControl The cache control settings for the request.
 * @param ensureSuccess If true, throws an exception if the response code is not 2xx.
 * @return The HTTP [Response].
 */
context(source: HttpSource)
suspend fun OkHttpClient.head(
    url: HttpUrl,
    cacheControl: CacheControl = DEFAULT_CACHE_CONTROL,
    ensureSuccess: Boolean = true,
): Response = head(url, source.headers, cacheControl, ensureSuccess)

// Based on okhttp-coroutines' Call.executeAsync
private suspend fun Call.await(callStack: Array<StackTraceElement>): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }

    enqueue(
        object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isCancelled) return
                continuation.resumeWithException(IOException(e.message, e).apply { stackTrace = callStack })
            }

            override fun onResponse(call: Call, response: Response) {
                continuation.resume(response) { _, value, _ -> value.close() }
            }
        },
    )
}
