package keiyoushi.source.model

import java.net.URI
import java.net.URISyntaxException

/** [orig] without its scheme and domain, for [SManga.setUrlWithoutDomain] and [SChapter.setUrlWithoutDomain]. */
internal fun urlWithoutDomain(orig: String): String = try {
    val uri = URI(orig.replace(" ", "%20"))
    buildString {
        append(uri.path)
        uri.query?.let { append('?').append(it) }
        uri.fragment?.let { append('#').append(it) }
    }
} catch (_: URISyntaxException) {
    orig
}
