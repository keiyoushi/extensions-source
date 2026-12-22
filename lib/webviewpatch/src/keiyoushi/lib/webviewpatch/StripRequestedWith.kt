package keiyoushi.lib.webviewpatch

import android.content.Context
import android.os.Process
import android.os.SystemClock
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.applicationContext
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import java.io.IOException

private const val REQUESTED_WITH = "requested-with"
private const val STARTUP_MILLIS = 20_000L

/**
 * Stops WebView from sending the `X-Requested-With` header, which it adds to every request it doesn't hand
 * `interceptRequest` (all POSTs among them) and which some Cloudflare sites refuse. WebView exposes no switch
 * for it, so the Keiyoushi Runtime adjusts the per-request adder in the app's own copy-on-write copy of the
 * WebView library; the request still leaves on WebView's own stack, so the fingerprint stays native Chrome.
 * The effect is process-wide and lasts the app's run.
 *
 * Call it inside a `runWebView` `configure` block **before the first** `loadUrl`/`loadData`. It returns only
 * once the patch has applied and passed its self-test, so the run's very first request already goes out
 * without the header. Any outcome other than success throws before a page loads — the header is never let out
 * as a fallback.
 *
 * Add `implementation(project(":lib:webviewpatch"))`.
 * Requires the Keiyoushi Runtime extension to be installed; otherwise it throws the install prompt.
 */
suspend fun WebViewScope<*>.stripRequestedWith() {
    applyPatch(REQUESTED_WITH, applicationContext)
}

/**
 * Applies the requested-with patch outside a `runWebView` block — an OkHttp interceptor, a cookie fetch, any
 * path that opens its own WebView. Await it before issuing a single WebView request on [context]. Throws the
 * same way as [stripRequestedWith].
 */
suspend fun ensureRequestedWithStripped(context: Context) {
    applyPatch(REQUESTED_WITH, context)
}

/** Applies the Keiyoushi Runtime's patch [id], throwing unless it's live. */
internal suspend fun applyPatch(id: String, context: Context) {
    val status = patches().apply(id, context, currentCoroutineContext()[Job])
    when {
        status.startsWith("applied") -> return
        status == "unknown" -> throw RuntimeModules.webviewpatch.needsUpdate(id)
        status.startsWith("unsupported:") || status.startsWith("failed:") ->
            throw IOException("Unsupported device (${status.substringAfter(':')}).")
        else -> throw IOException("Unsupported device.")
    }
}

/** The runtime's patches, waited for while the app starts: it can create a source before it has loaded the runtime. */
private suspend fun patches(): WebViewPatches {
    while (true) {
        try {
            return RuntimeModules.webviewpatch.bind()
        } catch (e: IOException) {
            if (SystemClock.elapsedRealtime() - Process.getStartElapsedRealtime() > STARTUP_MILLIS) throw e
        }
        delay(100)
    }
}
