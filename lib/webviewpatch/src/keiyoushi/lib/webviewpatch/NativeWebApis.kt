package keiyoushi.lib.webviewpatch

import android.content.Context

private const val NATIVE_WEB_APIS = "native-web-apis"

/**
 * Turns on the web APIs WebView ships switched off (Notification, PushManager and others), with their native
 * implementations. Only the renderers WebView launches afterwards have them, and the app's WebViews share one:
 * call it as soon as the source is created, and await it before the first `loadUrl`/`loadData`. The effect is
 * process-wide and lasts the app's run.
 *
 * Requires the Keiyoushi Runtime extension to be installed; otherwise it throws the install prompt.
 */
suspend fun ensureNativeWebApis(context: Context) {
    applyPatch(NATIVE_WEB_APIS, context)
}
