package eu.kanade.tachiyomi.extension.es.manhwaonline

import eu.kanade.tachiyomi.multisrc.madara.Madara
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.model.SManga
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseCount
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class ManhwaOnline : Madara() {
    override val supportsPostId = false
    override val chapterMode = ChapterMode.MangaAjax
    override val chapterDateFormat = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.forLanguageTag("es"))
    override val hiatusStatus = super.hiatusStatus + "en pausa"

    // Missing series redirect to the home page, which has h3 titles
    override val mangaDetailsSelectorTitle = "div.post-title h1"
    override val seriesTypeSelector = "div.summary-heading:contains(Tipo) + div"
    override val altNameSelector = "div.summary-heading:contains(Alternativo) + div"

    override fun OkHttpClient.Builder.configureClient() = rateLimit(permits = 8, period = 10.seconds) {
        it.pathSegments.first() == mangaSubString
    }

    override fun processThumbnail(url: String?, fromSearch: Boolean) = url?.withoutWordPressSize()

    // Chapter pages are behind a Cloudflare check, series pages aren't
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? = super.getMangaByUrl(
        url.newBuilder().encodedPath(url.encodedPathSegments.take(2).joinToString("/", "/", "/")).build(),
    )

    override fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga = super.parseDetails(document, id, preserveUrl).apply {
        altTitles = document.selectFirst(altNameSelector)?.wholeText()?.split(", ", "\n").orEmpty()
            .map(String::trim)
            .filterNot { it.isEmpty() || isUpdating(it) }
        contentRating = if ("+18" in genres) SManga.ContentRating.Adults else null
        rating = SManga.Rating.of(
            value = document.selectFirst("#averagerate")?.text()?.toDoubleOrNull(),
            max = 5,
            votes = document.selectFirst("#countrate")?.text()?.toIntOrNull(),
        )
        stats = SManga.Stats(followers = document.selectFirst(".add-bookmark .action_detail")?.text()?.parseCount())
        extraInfo = listOf(SManga.ExtraInfo("Año de lanzamiento", document.selectFirst("a[href*=/manga-release/]")?.text()))
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("a.mo-rec").map {
            SManga(
                url = it.absUrl("href").toHttpUrl().encodedPath,
                title = it.selectFirst(".mo-rec__t")!!.text(),
                thumbnailUrl = processThumbnail(it.selectFirst("img")?.absUrl("src")),
            )
        }
}
