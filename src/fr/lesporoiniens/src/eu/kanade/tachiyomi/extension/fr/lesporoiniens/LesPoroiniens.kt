package eu.kanade.tachiyomi.extension.fr.lesporoiniens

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
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class LesPoroiniens : KeiSource() {

    override suspend fun getPopularMangaList(page: Int) = getWorks(page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getWorks(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getWorks(page) {
        if (query.isNotBlank()) addQueryParameter("q", query.trim())
        filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
    }

    private suspend fun getWorks(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$API_URL/works".toHttpUrl().newBuilder()
            .addQueryParameter("type", "manga")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("limit", "24")
            .apply(parameters)
            .build()
        return client.get(url, Fetch.XHR).parseAs<WorksDto>().toMangasPage()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // Links from before the site's rewrite only have the slug
        val slug = url.pathSegments.firstOrNull { it.isNotEmpty() && it != "oeuvres" } ?: return null
        return getDetails(slug).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/oeuvres/${manga.memo.getString(MEMO_SLUG)}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = getSlug(manga)
        return SMangaUpdate(
            manga = { if (fetchDetails) getDetails(slug) else manga },
            chapters = { if (fetchChapters) getChapters(slug) else chapters },
        )
    }

    private suspend fun getDetails(slug: String) = client.get("$API_URL/works/$slug", Fetch.XHR).parseAs<DetailsDto>().toSManga()

    private suspend fun getChapters(slug: String) = client.get("$API_URL/works/$slug/chapters?order=desc", Fetch.XHR).parseAs<ChaptersDto>().toSChapters(slug)

    /** A series saved before the site's rewrite has no slug in its memo until its next update. */
    private suspend fun getSlug(manga: SManga): String {
        manga.memo.getStringOrNull(MEMO_SLUG)?.let { return it }
        var page = 1
        do {
            val works = getWorks(page++) { addQueryParameter("sort", "title") }
            works.mangas.firstOrNull { it.url == manga.url }?.let { return it.memo.getString(MEMO_SLUG) }
        } while (works.hasNextPage)
        error("Cette série n'est plus sur le site")
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get("$API_URL/works/${getSlug(manga)}/similar?limit=6", Fetch.XHR)
        .parseAs<List<WorkDto>>()
        .map { it.toSManga() }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/oeuvres/${chapter.memo.getString(MEMO_SLUG)}/chapitre/id/${chapter.memo.getString(MEMO_ID)}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val id = chapter.memo.getStringOrNull(MEMO_ID) ?: error("Actualisez la liste des chapitres")
        return client.get("$API_URL/chapters/$id", Fetch.XHR).parseAs<PagesDto>()
            .pages.mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$API_URL/tags", Fetch.XHR).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?) = getFilters(data?.parseAs<List<TagDto>>())

    companion object {
        private const val API_URL = "https://api.lesporoiniens.org"
    }
}
