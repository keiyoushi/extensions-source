package keiyoushi.lib.webviewpatch

import android.content.Context
import android.os.Bundle
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import java.io.IOException

private const val REQUESTED_WITH = "requested-with"
private const val NATIVE_WEB_APIS = "native-web-apis"

/**
 * Declares the WebView patches a source needs, for example
 * `webViewPatches(context) { stripRequestedWith(); nativeWebApis() }.await()`.
 *
 * Await it as soon as the source is created, and again before the first `loadUrl`/`loadData`: some patches
 * only reach WebView renderers launched afterwards, and the app's WebViews share one. The effect is
 * process-wide and lasts the app's run.
 *
 * Add `implementation(project(":lib:webviewpatch"))`.
 * Requires the Keiyoushi Runtime extension to be installed.
 */
fun webViewPatches(context: Context, declare: WebViewPatchBuilder.() -> Unit): WebViewPatchSet = WebViewPatchSet(context, WebViewPatchBuilder().apply(declare).patches)

/** The patches a [webViewPatches] call declares. */
class WebViewPatchBuilder internal constructor() {
    /** Patch id to whether the source needs it */
    internal val patches = mutableMapOf<String, Boolean>()

    /**
     * Stops WebView from sending the `X-Requested-With` header, which it adds to every request it doesn't hand
     * `interceptRequest` (all POSTs among them) and which some Cloudflare sites refuse. The request still leaves
     * on WebView's own stack, so the fingerprint stays native Chrome.
     */
    fun stripRequestedWith() {
        patches[REQUESTED_WITH] = true
    }

    /**
     * Turns on the web APIs WebView ships switched off (Notification, PushManager and others), with their
     * native implementations. Unless [required], a device that can't have them keeps the stock WebView.
     */
    fun nativeWebApis(required: Boolean = false) {
        patches[NATIVE_WEB_APIS] = required
    }
}

/** Patches declared with [webViewPatches], applied by [await]. */
class WebViewPatchSet internal constructor(
    private val context: Context,
    private val patches: Map<String, Boolean>,
) {
    /**
     * Applies the patches, returning once they are live.
     *
     * @throws IOException when a required patch can't be applied, or the runtime it needs is missing or too old
     */
    suspend fun await() {
        val contract = try {
            RuntimeModules.webviewpatch.awaitBind<WebViewPatchesV2>()
        } catch (e: IOException) {
            if (patches.containsValue(true)) throw e
            return
        }
        val request = Bundle().apply {
            putInt(WebViewPatchesV2.KEY_SCHEMA, WebViewPatchesV2.SCHEMA)
            patches.keys.forEach { id ->
                putBundle(id, Bundle().apply { putInt(WebViewPatchesV2.KEY_MIN_VERSION, 1) })
            }
        }
        val response = contract.applyAll(request, context, currentCoroutineContext()[Job])
        patches.filterValues { it }.keys.forEach { id -> response.getBundle(id).requireApplied(id) }
    }
}

private fun Bundle?.requireApplied(id: String) {
    when (this?.getString(WebViewPatchesV2.KEY_STATE)) {
        WebViewPatchesV2.STATE_APPLIED -> return
        null, WebViewPatchesV2.STATE_UNKNOWN, WebViewPatchesV2.STATE_OUTDATED -> throw RuntimeModules.webviewpatch.needsUpdate(id)
        else -> throw IOException("Unsupported device (${getString(WebViewPatchesV2.KEY_DETAIL)}).")
    }
}
