package eu.kanade.tachiyomi.extension.fr.chaostrad

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

private val dateFormat = DateTimeFormatter.ofPattern("d/M/yyyy", Locale.ROOT)

@Source
abstract class ChaosTrad : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(seriesDocument().select("div.series-row").map(::seriesFromElement), false)

    override suspend fun getLatestMangaList(page: Int): MangasPage = MangasPage(
        seriesDocument().select("div.series-row")
            .sortedByDescending { it.attr("data-date").toLongOrNull() ?: 0L }
            .map(::seriesFromElement),
        false,
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val series = seriesDocument().select("div.series-row").map(::seriesFromElement)
        val results = if (query.isBlank()) series else series.filter { it.title.contains(query, ignoreCase = true) }
        return MangasPage(results, false)
    }

    private suspend fun seriesDocument(): Document = client.get("$baseUrl/comics", Fetch.DOCUMENT).asJsoup()

    private fun seriesFromElement(element: Element) = SManga(
        url = element.selectFirst("a.btn-pill--series")!!.attr("href"),
        title = element.attr("data-title"),
        thumbnailUrl = element.selectFirst("img.chapter-thumb__image")?.absUrl("src"),
    )

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { if (fetchDetails) seriesDetails(document, manga) else manga },
            chapters = { if (fetchChapters) chapterList(document) else chapters },
        )
    }

    private fun seriesDetails(document: Document, manga: SManga) = SManga(
        url = manga.url,
        // A one-shot redirects straight to its reader page, which has no sl-hero heading
        title = (document.selectFirst("h1.sl-hero__title") ?: document.selectFirst("h1.navbar-title"))!!.text(),
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".sl-hero__desc"))
            .build(),
        thumbnailUrl = document.selectFirst("a.sl-card img")?.absUrl("src") ?: manga.thumbnailUrl,
    )

    private fun chapterList(document: Document): List<SChapter> {
        val cards = document.select("a.sl-card")
        // A one-shot opened by its /comics/<slug> URL lands on its reader page, which has no chapter cards
        if (cards.isEmpty()) {
            val path = document.location().toHttpUrl().encodedPath
            val numberText = path.substringAfterLast('/')
            return listOf(
                SChapter(url = path, name = "#$numberText", number = numberText.toDoubleOrNull() ?: Double.NaN),
            )
        }
        return cards.map { card ->
            val numberText = card.attr("href").substringAfterLast('/')
            SChapter(
                url = card.attr("href"),
                name = card.selectFirst(".sl-card__number")?.text() ?: "#$numberText",
                number = numberText.toDoubleOrNull() ?: Double.NaN,
                dateUpload = dateFormat.tryParseDate(card.selectFirst(".sl-card__date")?.text()),
            )
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host || segments.firstOrNull() != "comics" || segments.size < 2) return null
        return getMangaUpdate(
            SManga(url = "/comics/${segments[1]}", title = ""),
            emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("div.page-container[data-src]")
        .mapIndexed { index, page -> Page(index, imageUrl = page.absUrl("data-src")) }
}
