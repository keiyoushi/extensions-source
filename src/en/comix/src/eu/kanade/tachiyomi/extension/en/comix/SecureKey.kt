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
                loadData(baseUrl, "<script>$RECORD_HOLDERS</script><script type=\"module\">$source</script>")
            }
        } catch (_: WebViewTimeoutException) {
            return null
        }
        val parts = result.split(',')
        return SiteKey.of(parts.first(), parts.drop(1).map { it.toInt().toByte() }.toByteArray())
    }

    private val READ_TIMEOUT = 20.seconds

    private const val RECORD_HOLDERS = """
        const keyHolders = new Set();
        Object.defineProperty = new Proxy(Object.defineProperty, {
            apply(define, self, args) {
                const holder = Reflect.apply(define, self, args);
                keyHolders.add(holder);
                return holder;
            },
        });
    """

    private const val FIND_KEY = """
        (() => {
            for (const holder of keyHolders) {
                for (const name of Object.getOwnPropertyNames(holder)) {
                    try {
                        const value = holder[name];
                        if (!value || typeof value !== 'object' || typeof value.kid !== 'string' || typeof value.material !== 'function') continue;
                        const material = value.material();
                        if (material && material.length === 1088) return [value.kid, ...material].join(',');
                    } catch (e) {
                        continue;
                    }
                }
            }
            return null;
        })()
    """
}
