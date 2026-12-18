package keiyoushi.source.model

import java.net.URI
import java.net.URISyntaxException

/**
 * [orig] without its scheme and domain.
 *
 * Returns the path, `?query` and `#fragment`, with percent-escapes decoded (`%20` as a space). A relative [orig] keeps
 * its path as written, unresolved, so pass an absolute URL (`element.absUrl("href")` or `attr("abs:href")`), not a raw
 * `href`. Spaces in [orig] are accepted. Returns [orig] unchanged when it is not a valid URI.
 *
 * Discouraged: only use it to keep existing `setUrlWithoutDomain` behaviour. New sources should store the
 * id or slug in `url` instead of a full or relative URL, and keep any other data they need in `memo`.
 */
fun getUrlWithoutDomain(orig: String): String = try {
    val uri = URI(orig.replace(" ", "%20"))
    buildString {
        append(uri.path)
        uri.query?.let { append('?').append(it) }
        uri.fragment?.let { append('#').append(it) }
    }
} catch (_: URISyntaxException) {
    orig
}
