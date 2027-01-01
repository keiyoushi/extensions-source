package eu.kanade.tachiyomi.extension.en.getcomics

import android.webkit.CookieManager
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.runWebViewBlocking
import okhttp3.HttpUrl
import okhttp3.Interceptor
import okhttp3.Response
import java.io.IOException
import java.net.HttpURLConnection.HTTP_OK
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Requests to the site's own file servers. */
class FileServerInterceptor : Interceptor {
    private val checkLock = Any()

    // Requests that waited for a failed check fail too, instead of asking again
    private var nextCheckAt = TimeSource.Monotonic.markNow()

    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.host.endsWith(FILE_SERVERS)) return chain.proceed(request)

        var response = chain.proceed(request)
        // The app's WebView opens the post, which shows no check itself
        if (response.isChallenged) {
            response.close()
            response = synchronized(checkLock) {
                // Another request can have passed it in the meantime
                val retried = chain.proceed(request)
                if (!retried.isChallenged) return@synchronized retried
                retried.close()
                if (nextCheckAt.hasNotPassedNow()) throw IOException(CHECK_FAILED)
                try {
                    passCheck(chain)
                    chain.proceed(request).also {
                        if (it.isChallenged) {
                            it.close()
                            throw IOException(CHECK_FAILED)
                        }
                    }
                } catch (e: IOException) {
                    if (!chain.call().isCanceled()) nextCheckAt = TimeSource.Monotonic.markNow() + CHECK_COOLDOWN
                    throw e
                }
            }
        }
        if (request.header("Range") == null) return response
        // They now and then answer with the whole of a big file
        repeat(RANGE_RETRIES) {
            if (response.code != HTTP_OK) return response
            response.close()
            response = chain.proceed(request)
        }
        return response
    }

    private val Response.isChallenged get() = header("cf-mitigated") == "challenge"

    private fun passCheck(chain: Interceptor.Chain) {
        val request = chain.request()
        val oldClearance = clearance(request.url)
        try {
            runWebViewBlocking<Unit>(chain.call()) {
                userAgent = request.header("User-Agent")!!
                val start = TimeSource.Monotonic.markNow()
                poll {
                    val clearance = clearance(request.url)
                    if (clearance != null && clearance != oldClearance) {
                        resolve(Unit)
                    } else if (start.elapsedNow() >= CHECK_GRACE && !showToUser(TURNSTILE_AREA)) {
                        reject(IOException(CHECK_FAILED))
                    }
                }
                loadUrl(request.url.toString())
            }
        } catch (e: WebViewTimeoutException) {
            throw IOException(CHECK_FAILED, e)
        }
    }

    private fun clearance(url: HttpUrl) = CookieManager.getInstance().getCookie(url.toString())
        ?.split("; ")?.firstOrNull { it.startsWith("cf_clearance=") }
}

/** The file server with a Cloudflare check. */
const val CHECKED_HOST = "fs2.comicfiles.ru"

private const val FILE_SERVERS = ".comicfiles.ru"
private const val RANGE_RETRIES = 4

private const val CHECK_FAILED = "Open in WebView and tap Download Now to pass the Cloudflare check"

// Most checks pass by themselves
private val CHECK_GRACE = 4.seconds
private val CHECK_COOLDOWN = 5.seconds
