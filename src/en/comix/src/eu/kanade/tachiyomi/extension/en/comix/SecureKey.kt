package eu.kanade.tachiyomi.extension.en.comix

import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import kotlin.time.Duration.Companion.seconds

object SecureKey {

    suspend fun read(baseUrl: String, source: String): SiteKey? {
        val result = try {
            runWebView<String>(timeout = READ_TIMEOUT) {
                poll {
                    evaluateJs(FIND_KEY) { value -> value.parseAs<String?>()?.let(::resolve) }
                }
                loadData(baseUrl, "<script type=\"module\">$source</script>")
            }
        } catch (_: WebViewTimeoutException) {
            return null
        }
        val parts = result.split(',')
        return SiteKey.of(parts.first(), parts.drop(1).map { it.toInt().toByte() }.toByteArray())
    }

    private val READ_TIMEOUT = 20.seconds

    private const val FIND_KEY = """
        (() => {
            for (const name of Object.getOwnPropertyNames(globalThis)) {
                let holder;
                try { holder = globalThis[name]; } catch (e) { continue; }
                if (!holder || typeof holder !== 'object') continue;
                const proto = Object.getPrototypeOf(holder);
                if (proto !== null && proto !== Object.prototype) continue;
                for (const key of Object.getOwnPropertyNames(holder)) {
                    let value;
                    try { value = holder[key]; } catch (e) { continue; }
                    if (!value || typeof value !== 'object' || typeof value.kid !== 'string' || typeof value.material !== 'function') continue;
                    const material = value.material();
                    if (material && material.length === 1088) return value.kid + ',' + Array.from(material).join(',');
                }
            }
            return null;
        })()
    """
}
