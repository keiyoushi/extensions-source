package eu.kanade.tachiyomi.extension.id.izanamiscans

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class IzanamiScans : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(3) { it.host == baseUrl.toHttpUrl().host }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", SortFilter.LATEST)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/komik/".toHttpUrl().newBuilder()
            .addQueryParameter("browse_page", page.toString())
            .addQueryParameter("browse_search", query.trim())
            .apply {
                filters.filterIsInstance<OptionFilter>().forEach { addQueryParameter(it.parameter, it.selected) }
                filters.firstInstanceOrNull<GenreFilter>()?.selected?.forEach { addQueryParameter("browse_genres[]", it) }
            }
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.series-card > a").map { card ->
            SManga(
                url = card.absUrl("href").toHttpUrl().savedUrl()!!,
                title = card.selectFirst(".card-title")!!.text(),
                thumbnailUrl = card.selectFirst(".cover-wrap img")?.absUrl("src"),
            )
        }
        return MangasPage(mangas, document.selectFirst("a.next.page-numbers") != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val seriesUrl = when (url.pathSegments[0]) {
            "komik" -> url
            "baca" -> client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.reader-return-series")?.absUrl("href")?.toHttpUrl()
            else -> null
        }
        val manga = SManga(url = seriesUrl?.savedUrl() ?: return null, title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // Libraries hold the addresses the site had as Izanami Scans: /manga/<slug>/ and /<chapter slug>/
    private fun HttpUrl.savedUrl() = pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() }?.let { "/manga/$it/" }

    override fun getMangaUrl(manga: SManga) = super.getMangaUrl(manga).replaceFirst("/manga/", "/komik/")

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/baca${chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(document.toSManga(manga.url), document.toSChapters())
    }

    private fun Document.toSManga(url: String): SManga {
        val type = selectFirst(".series-type-badge")?.text()
        return SManga(
            url = url,
            title = selectFirst("h1.series-detail-title")!!.text(),
            altTitles = selectFirst(".series-alternative-title")?.text()?.split(", ").orEmpty(),
            thumbnailUrl = selectFirst(".series-detail-poster img")?.absUrl("src"),
            author = fact("Author"),
            status = when (fact("Status")) {
                "Ongoing" -> SManga.Status.ONGOING
                "Completed" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                "Cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = comicTypeLanguage(type),
            contentRating = selectFirst(".adult-badge")?.let { SManga.ContentRating.Adults },
            rating = SManga.Rating.of(selectFirst(".stat-score")?.text()?.removePrefix("★ ")?.toDoubleOrNull(), max = 10),
            description = MarkdownDescription.Builder()
                .description(selectFirst(".series-synopsis-full"))
                .build(),
            genres = listOfNotNull(type) + select(".series-modal-genres a").eachText(),
            extraInfo = listOf(SManga.ExtraInfo("Tahun rilis", fact("Tahun rilis"))),
        )
    }

    private fun Document.fact(label: String) = selectFirst(".series-info-modal span:containsOwn($label) + strong")?.textOrNull()

    private fun Document.toSChapters() = select("a.series-chapter-row").map { row ->
        SChapter(
            url = "/${row.absUrl("href").toHttpUrl().pathSegments[1]}/",
            name = row.selectFirst(".series-chapter-name strong")!!.ownText(),
            dateUpload = row.attr("data-date").toLong() * 1000,
            contentAccess = when (row.selectFirst(".chapter-lock-icon")) {
                null -> SChapter.ContentAccess.Open
                else -> SChapter.ContentAccess.Locked
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("#comic-reader-content img[data-reader-src]")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("data-reader-src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/komik/", Fetch.DOCUMENT).asJsoup()
        .select(".browse-genre-option input[name]")
        .map { GenreDto(it.parent()!!.text(), it.attr("value")) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<GenreDto>>())
}
