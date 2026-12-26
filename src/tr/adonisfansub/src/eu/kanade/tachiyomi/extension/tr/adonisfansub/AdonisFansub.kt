package eu.kanade.tachiyomi.extension.tr.adonisfansub

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class AdonisFansub : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(OrderFilter(OrderFilter.POPULAR)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment("manga").apply {
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("")
            if (query.isNotBlank()) {
                addQueryParameter("s", query.trim())
            } else {
                filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
            }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select(".am-grid--catalog article").map(::mangaFromElement),
            hasNextPage = document.selectFirst(".am-pagination a.next") != null,
        )
    }

    private fun mangaFromElement(element: Element): SManga {
        val link = element.selectFirst("h3 a")!!
        return SManga(
            url = getUrlWithoutDomain(link.absUrl("href")),
            title = link.text(),
            thumbnailUrl = element.selectFirst("img")?.attrOrNull("data-am-fallback"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val seriesUrl = if (url.pathSegments[0] == "manga") {
            url
        } else {
            client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.am-reader-bar__back")?.absUrl("href")?.toHttpUrl()
        }
        val slug = seriesUrl?.pathSegments?.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        return getMangaUpdate(SManga(url = "/manga/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(manga, document),
            chapters = document.select("li.am-chapter-row").map(::chapterFromElement),
        )
    }

    private fun parseDetails(manga: SManga, document: Document): SManga {
        val type = document.selectFirst(".am-series__cover .am-type-badge")?.text()
        return SManga(
            url = manga.url,
            title = document.selectFirst("h1")!!.text(),
            altTitles = document.selectFirst(".am-series__alt-text")?.ownText()?.split(", ").orEmpty(),
            thumbnailUrl = document.selectFirst(".am-series__cover img")?.attrOrNull("data-am-fallback"),
            banner = document.selectFirst(".am-series-banner__img")?.attrOrNull("data-am-fallback"),
            artist = document.select(".am-info-tile a[href*='?cizer=']").eachText().joinToString().ifEmpty { null },
            author = document.select(".am-info-tile a[href*='?yazar=']").eachText().joinToString().ifEmpty { null },
            status = parseStatus(document.selectFirst(".am-status-indicator")?.text()),
            originalLanguage = comicTypeLanguage(type),
            rating = SManga.Rating.of(document.selectFirst(".am-stat-card__item--score dd")?.text()?.toDoubleOrNull(), max = 10),
            description = MarkdownDescription.Builder().description(document.selectFirst(".am-synopsis__body")).build(),
            genres = listOfNotNull(type) + document.select(".am-series__genres a").eachText(),
            extraInfo = listOf(SManga.ExtraInfo("Yayın Yılı", document.selectFirst(".am-info-tile:contains(Yayın Yılı) dd")?.text())),
            stats = SManga.Stats(
                views = document.selectFirst(".am-stat-card__item:contains(Okuma) dd")?.text()?.parseCount(),
                followers = document.selectFirst("[data-am-bookmark-count]")?.text()?.parseCount(),
            ),
        )
    }

    private fun parseStatus(status: String?) = when (status) {
        "Devam Ediyor" -> SManga.Status.ONGOING
        "Tamamlandı" -> SManga.Status.COMPLETED
        "Ara Verdi" -> SManga.Status.ON_HIATUS
        "Bırakıldı" -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    private fun chapterFromElement(element: Element): SChapter {
        val label = element.selectFirst(".am-chapter-row__num")!!.text()
        return SChapter(
            url = getUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href")),
            name = listOfNotNull(label, element.selectFirst(".am-chapter-row__sub")?.text()).joinToString(": "),
            number = label.substringAfterLast(' ').toDoubleOrNull() ?: Double.NaN,
            dateUpload = Instant.tryParse(element.selectFirst("time")?.attr("datetime")),
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".am-rail article")
        .map(::mangaFromElement)

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".am-page img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        .select(".am-gchip")
        .associate { it.text() to it.selectFirst("input")!!.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            Filter.Header("Metin aramasında filtreler uygulanmaz"),
            OrderFilter(),
            TypeFilter(),
            StatusFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
        ),
    )
}
