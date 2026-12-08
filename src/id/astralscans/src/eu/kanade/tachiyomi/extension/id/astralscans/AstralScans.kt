package eu.kanade.tachiyomi.extension.id.astralscans

import android.util.Base64
import eu.kanade.tachiyomi.multisrc.mangathemesia.MangaThemesia
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.post
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import okhttp3.FormBody
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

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
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val body = FormBody.Builder()
            .add("v8_req", "get_list")
            .build()

        val headers = headersBuilder()
            .add("X-V8-Key", "astral")
            .build()

        val response = client.post(
            getMangaUrl(manga),
            headers,
            Fetch.XHR.from(getMangaUrl(manga)),
            body,
        )

        val responseText = response.body.string()
        return if (responseText.startsWith("V8_")) {
            parseChapters(responseText)
        } else {
            super.chapterListParse(responseText.asJsoup(baseUrl))
        }
    }

    private fun parseChapters(responseText: String): List<SChapter> {
        val reversed = String(Base64.decode(responseText.removePrefix("V8_"), Base64.DEFAULT), Charsets.UTF_8).reversed()
        val decoded = String(Base64.decode(reversed, Base64.DEFAULT), Charsets.UTF_8)
        val parts = decoded.split("|||")
        if (parts.size < 2) return emptyList()

        val dynamicDataAttr = parts[1]
        return parts[0].asJsoup(baseUrl).select("[$dynamicDataAttr]").map { element ->
            val chapterUrl = String(Base64.decode(element.attr(dynamicDataAttr), Base64.DEFAULT), Charsets.UTF_8)
            val spans = element.select("span")
            SChapter.create().apply {
                setUrlWithoutDomain(chapterUrl)
                name = spans.getOrNull(0)?.let(::unscramble)?.ifEmpty { null } ?: "Chapter"
                dateUpload = spans.getOrNull(1)?.let(::unscramble)?.parseChapterDate() ?: 0L
            }
        }
    }

    // Labels are split into <i> fragments shuffled in the markup and put back in place by CSS `order`
    private fun unscramble(span: Element): String = span.select("i")
        .sortedBy { orderRegex.find(it.attr("style"))?.groupValues?.get(1)?.toInt() ?: 0 }
        .joinToString("") { it.wholeText() }
        .replace('\u00A0', ' ')
        .trim()

    private val orderRegex = Regex("""order:\s*(\d+)""")
}
