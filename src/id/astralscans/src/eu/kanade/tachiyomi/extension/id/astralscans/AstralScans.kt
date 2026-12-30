package eu.kanade.tachiyomi.extension.id.astralscans

import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.tryParseDate
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import kotlin.io.encoding.Base64

@Source
abstract class AstralScans : MangaThemesia() {

    override val hasProjectPage = true

    // The site writes chapter dates with English month names
    override val dateFormat: DateTimeFormatter by lazy {
        DateTimeFormatterBuilder().parseCaseInsensitive()
            .appendPattern(datePattern).toFormatter(Locale.ENGLISH)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { if (fetchDetails) mangaDetailsParse(document) else manga },
            chapters = { if (fetchChapters) getChapterList(document) else chapters },
        )
    }

    private suspend fun getChapterList(document: Document): List<SChapter> {
        val wrap = document.selectFirst("#reader-area-wrap")!!
        val token = wrap.attr("data-k1").reversed() + wrap.attr("data-k2").reversed()

        val body = FormBody.Builder()
            .add("v9_req", "fetch_v9")
            .add("v9_token", token)
            .build()

        val headers = headersBuilder()
            .add("X-V9-Sig", "ok")
            .build()

        val response = client.post(
            document.location(),
            headers,
            Fetch.XHR.from(document.location()),
            body,
        )

        return parseChapters(response.body.string(), token)
    }

    private fun parseChapters(responseText: String, token: String): List<SChapter> {
        val raw = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(responseText.removePrefix("V9X_"))
        val tokenBytes = token.toByteArray(Charsets.US_ASCII)
        val xored = ByteArray(raw.size) { (raw[it].toInt() xor tokenBytes[it % tokenBytes.size].toInt()).toByte() }
        val payload = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(xored).decodeToString()
        val (html, attribute) = payload.split("|||")

        val document = html.asJsoup(baseUrl)
        val orderMap = document.selectFirst("style")!!.data()
            .let { css -> orderRegex.findAll(css).associate { it.groupValues[1] to it.groupValues[2].toInt() } }

        return document.select("[$attribute]").map { element ->
            val chapterUrl = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(element.attr(attribute)).decodeToString()
            val (name, date) = element.select("span").map { unscramble(it, orderMap) }
            SChapter(
                url = chapterUrl.toHttpUrl().encodedPath,
                name = name,
                dateUpload = dateFormat.tryParseDate(date),
            )
        }
    }

    private fun unscramble(span: Element, orderMap: Map<String, Int>): String = span.select("i")
        .mapNotNull { fragment -> orderMap[fragment.className()]?.let { it to fragment.wholeText() } }
        .sortedBy { it.first }
        .joinToString("") { it.second }
        .replace('\u00A0', ' ')
        .trim()

    private val orderRegex = Regex("""\.([\w-]+)\s*\{\s*order:\s*(\d+)""")
}
