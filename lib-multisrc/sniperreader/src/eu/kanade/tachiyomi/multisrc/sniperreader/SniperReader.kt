package eu.kanade.tachiyomi.multisrc.sniperreader

import eu.kanade.tachiyomi.source.model.FilterList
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

abstract class SniperReader : KeiSource() {

    override val supportsRelatedMangas = true

    override val supportsFilterFetching = true

    override suspend fun getPopularMangaList(page: Int) = getCatalogue(page) { addQueryParameter("nk_sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getCatalogue(page) { addQueryParameter("nk_sort", "updated") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalogue(page) {
        if (query.isNotBlank()) addQueryParameter("nk_q", query.trim())
        filters.filterIsInstance<ParameterFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getCatalogue(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/manga/".toHttpUrl().newBuilder()
            .apply { if (page > 1) addPathSegments("page/$page/") }
            .addQueryParameter("nk_portal", "all")
            .apply(parameters)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // Novels are text only
        val cards = document.select(".nk-catalog-card").filter { it.selectFirst(".nk-catalog-format")?.text() != "Novel" }
        return MangasPage(cards.map { it.toSManga() }, document.selectFirst("a[aria-label=Sonraki sayfa]") != null)
    }

    private fun Element.toSManga() = SManga(
        url = getUrlWithoutDomain(selectFirst("a")!!.absUrl("href")),
        title = selectFirst("h3, strong")!!.text(),
        thumbnailUrl = selectFirst("img")?.largestCopy(),
    )

    // Some original covers are gone, the copies made by the site are all there
    private fun Element.largestCopy() = attr("srcset").substringAfterLast(", ").substringBefore(' ').ifEmpty { absUrl("src") }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val seriesUrl = if (url.pathSegments[0] == "manga") {
            url
        } else {
            // Chapters have no path of their own; the site's other pages don't link to a series
            client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.nk-reader-series")?.absUrl("href")?.toHttpUrl() ?: return null
        }
        val slug = seriesUrl.pathSegments.getOrNull(1)
        if (slug.isNullOrEmpty() || slug == "page") return null
        return getMangaUpdate(SManga(url = "/manga/$slug/", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeries(manga)
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    override suspend fun getRelatedMangaList(manga: SManga) = getSeries(manga).select(".sr-similar-card").map { it.toSManga() }

    private suspend fun getSeries(manga: SManga) = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    private fun Document.toSManga(url: String): SManga {
        val title = selectFirst("h1")!!.text()
        val format = info("Format")
        val cover = selectFirst("img.nk-series-poster")?.largestCopy()
        // The site often has the year and the publisher the wrong way round
        val (years, publishers) = listOfNotNull(info("Yayın yılı"), info("Yayıncı / Dergi")).partition { it.toIntOrNull() != null }
        return SManga(
            url = url,
            title = title,
            altTitles = selectFirst(".nk-alt")?.text().orEmpty().split('/').map { it.trim() }.filter { it.isNotEmpty() && it != title },
            thumbnailUrl = cover,
            // Series without a banner get their cover instead
            banner = selectFirst("img.sr-series-banner")?.largestCopy()?.takeIf { it != cover },
            author = info("Yazar"),
            artist = info("Çizer"),
            status = when (info("Durum")) {
                "Devam ediyor" -> SManga.Status.ONGOING
                "Final" -> SManga.Status.COMPLETED
                "Ara verildi", "Askıya alındı", "Yazar arası", "Sezon finali" -> SManga.Status.ON_HIATUS
                "Bırakıldı" -> SManga.Status.DROPPED
                "Yakında başlayacak" -> SManga.Status.UPCOMING
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(format),
            // 0.0 until someone votes
            rating = SManga.Rating.of(selectFirst(".nk-rating small")?.text()?.trim('(', ')')?.toDoubleOrNull()?.takeIf { it > 0 }, max = 10),
            description = MarkdownDescription.Builder().description(selectFirst(".nk-series-desc")).build(),
            genres = (listOfNotNull(format) + select(".nk-genres a").eachText()).distinct(),
            extraInfo = listOf(
                SManga.ExtraInfo("Yayın yılı", years),
                SManga.ExtraInfo("Yayıncı / Dergi", publishers),
                SManga.ExtraInfo("Yayın günü", info("Yayın günü")),
            ),
        )
    }

    private fun Document.info(label: String) = selectFirst(".nk-series-facts span:contains($label) + b")?.textOrNull()

    private fun Document.toSChapters() = select("a[data-sr-chapter]").map { chapter ->
        val name = chapter.selectFirst("strong")!!.text()
        SChapter(
            url = getUrlWithoutDomain(chapter.absUrl("href")),
            name = name,
            number = NUMBER_REGEX.find(name)?.value?.replace(',', '.')?.toDouble() ?: Double.NaN,
            dateUpload = DATE_FORMAT.tryParseDate(chapter.selectFirst("time")?.text(), ISTANBUL),
        )
    }

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("[data-image-reader] img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("src")) }

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/manga/", Fetch.DOCUMENT).asJsoup()
        return FilterDto(
            portals = document.select("select[name=nk_portal] option").associate { it.text() to it.attr("value") } - "Novel",
            genres = document.select("label:has(input[name^=nk_genres])").associate { it.text() to it.selectFirst("input")!!.attr("value") },
        ).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = data?.parseAs<FilterDto>()
        return FilterList(
            listOfNotNull(
                SortFilter(),
                options?.let { PortalFilter(it.portals) },
                StatusFilter(),
                FormatFilter(),
                options?.let { GenreFilter(it.genres) },
            ),
        )
    }

    companion object {
        private val ISTANBUL = ZoneId.of("Europe/Istanbul")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)
        private val NUMBER_REGEX = Regex("""\d+(?:[.,]\d+)?""")
    }
}
