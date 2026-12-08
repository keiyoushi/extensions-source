package eu.kanade.tachiyomi.extension.fr.hentaiscantrad

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class HentaiScantrad : Madara() {
    override val chapterDateFormat = DateTimeFormatter.ofPattern("d MMMM, yyyy", Locale.FRENCH)
    override val mangaDetailsSelectorStatus = "div.summary-heading:contains(État) + .summary-content"
    override val chapterMode = ChapterMode.MangaAjax

    override suspend fun fetchChapterDocument(chapterUrl: String): Document {
        val document = super.fetchChapterDocument(chapterUrl)
        val reader = document.selectFirst("[data-reader-progressive]") ?: return document
        val body = FallbackRequest(
            schema = "manga-reader-fallback/v1",
            chapterId = reader.attr("data-fallback-chapter-id").toLong(),
            generation = reader.attr("data-generation"),
            grant = reader.attr("data-fallback-grant"),
            reason = "reader_fallback",
        ).toJsonRequestBody()
        val fallback = client.post(onSite(reader.absUrl("data-fallback-endpoint")), Fetch.XHR.from(chapterUrl), body)
            .parseAs<FallbackResponse>()
        return client.get(onSite(fallback.url), Fetch.DOCUMENT.from(chapterUrl)).asJsoup()
    }

    private fun onSite(url: String): HttpUrl {
        val site = baseUrl.toHttpUrl()
        val target = site.resolve(url)!!
        return site.newBuilder()
            .encodedPath(target.encodedPath)
            .encodedQuery(target.encodedQuery)
            .build()
    }
}
