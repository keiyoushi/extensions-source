package eu.kanade.tachiyomi.extension.ar.iimanga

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class ARESManga : KeiSource() {

    // The home page's most liked titles. The sorts by views only give the newest ones
    override suspend fun getPopularMangaList(page: Int) = getCatalog(page) { addQueryParameter("sort", "votes") }

    override suspend fun getLatestMangaList(page: Int) = client
        .get("$baseUrl/api/home/updates?offset=${(page - 1) * UPDATED_TITLES}", Fetch.XHR)
        .parseAs<UpdatesDto>()
        .toMangasPage()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalog(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
    }

    private suspend fun getCatalog(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/api/catalog".toHttpUrl().newBuilder()
            // Leaves out the many titles that have no chapters yet
            .addQueryParameter("chapters_from", "1")
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        return client.get(url, Fetch.XHR).parseAs<CatalogDto>().toMangasPage()
    }

    // The previous site's addresses were /series/<slug>/
    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url.removePrefix("/series/").removeSuffix("/")}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "manga" || slug.isNullOrEmpty()) return null
        val document = getMangaPage(SManga(url = slug, title = ""))
        return document.extractNextJs<DetailsDto>()!!.toSManga(document).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getMangaPage(manga)
        val details = document.extractNextJs<DetailsDto>()!!
        return SMangaUpdate(details.toSManga(document), details.toSChapters())
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getMangaPage(manga).extractNextJs<DetailsDto>()!!
        .similar.map { it.toSManga() }

    private suspend fun getMangaPage(manga: SManga): Document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter) = client.get("$baseUrl/api/manga/${chapter.url}", Fetch.XHR)
        .parseAs<ReaderDto>()
        .chapter.pages
        .mapIndexed { i, url -> Page(i, imageUrl = url) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        typeFilter(),
        statusFilter(),
        ageRatingFilter(),
        YearFilter(),
        genreFilter(),
        StrictFilter(),
    )

    companion object {
        private const val UPDATED_TITLES = 30
    }
}
