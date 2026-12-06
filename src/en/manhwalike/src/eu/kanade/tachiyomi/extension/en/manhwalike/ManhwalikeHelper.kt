package eu.kanade.tachiyomi.extension.en.manhwalike

import keiyoushi.source.model.SManga
import keiyoushi.utils.tryParseDate
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.RequestBody
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object ManhwalikeHelper {
    private val dateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)
    private val dateZone = ZoneId.of("America/New_York")

    fun Headers.Builder.buildApiHeaders(requestBody: RequestBody) = this
        .add("Content-Length", requestBody.contentLength().toString())
        .add("Content-Type", requestBody.contentType().toString())
        .add("Accept", "text/html")
        .add("X-Requested-With", "XMLHttpRequest")
        .build()

    inline fun <reified T : Any> T.toFormRequestBody(): RequestBody = FormBody.Builder()
        .add("keyword", this.toString())
        .build()

    fun String?.toStatus(): SManga.Status = when {
        this == null -> SManga.Status.UNKNOWN
        this.contains("Ongoing", true) -> SManga.Status.ONGOING
        this.contains("Finish", true) -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    fun String?.toDate(): Long = dateFormat.tryParseDate(this, dateZone)

    fun Element.toOriginal(): String = when {
        hasAttr("data-original") -> absUrl("data-original")
        else -> absUrl("src")
    }
}
