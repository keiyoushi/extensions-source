package eu.kanade.tachiyomi.extension.ar.rocksmanga

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element

@Source
abstract class RocksManga : KeiSource() {
    private val apiUrl get() = baseUrl.replace("://", "://api.")

    override val supportsFilterFetching = true

    override fun getMangaUrl(manga: SManga) = baseUrl + manga.url

    override fun getChapterUrl(chapter: SChapter) = baseUrl + chapter.url

    // ============================== Listings ==============================

    override suspend fun getPopularManga(page: Int): MangasPage = getMangaList(page, sort = "most_viewed")

    override suspend fun getLatestUpdates(page: Int): MangasPage = getMangaList(page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()
        val include = genres.filter { it.state == Filter.TriState.STATE_INCLUDE }.map { it.value }
        val exclude = genres.filter { it.state == Filter.TriState.STATE_EXCLUDE }.map { it.value }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected
        val type = filters.firstInstanceOrNull<TypeFilter>()?.selected
        val status = filters.firstInstanceOrNull<StatusFilter>()?.selected
        // The public API has no genre filter, only the site's browse page applies one
        if (include.isNotEmpty() || exclude.isNotEmpty()) return browse(page, sort, query, type, status, include, exclude)
        return getMangaList(page, sort, query, type, status)
    }

    private suspend fun getMangaList(
        page: Int,
        sort: String? = null,
        query: String = "",
        type: String? = null,
        status: String? = null,
    ): MangasPage {
        val url = "$apiUrl/manga".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addSortParameters(sort)
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            if (!type.isNullOrEmpty()) addQueryParameter("type", type)
            if (!status.isNullOrEmpty()) addQueryParameter("status", status)
        }.build()
        return client.get(url, Fetch.XHR).parseAs<MangaListDto>().toMangasPage(apiUrl)
    }

    private fun HttpUrl.Builder.addSortParameters(sort: String?) {
        if (sort.isNullOrEmpty()) return
        addQueryParameter("sort", sort)
        if (sort == "alphabetical") addQueryParameter("direction", "asc")
    }

    private suspend fun browse(
        page: Int,
        sort: String?,
        query: String,
        type: String?,
        status: String?,
        include: List<String>,
        exclude: List<String>,
    ): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            if (page > 1) addQueryParameter("page", page.toString())
            addSortParameters(sort)
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            if (!type.isNullOrEmpty()) addQueryParameter("type", type)
            if (!status.isNullOrEmpty()) addQueryParameter("status", status)
            if (include.isNotEmpty()) addQueryParameter("genre", include.joinToString(","))
            if (exclude.isNotEmpty()) addQueryParameter("genre_exclude", exclude.joinToString(","))
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".catalog-grid-compact .unit, main .unit").distinct().map { it.toSManga() }
        return MangasPage(mangas, document.selectFirst("li.page-item > a.page-link[rel=next]") != null)
    }

    private fun Element.toSManga() = SManga.create().apply {
        val link = selectFirst(".info > a[href]")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = link.text()
        thumbnail_url = selectFirst("img")?.absUrl("src")
    }

    // ============================ Details & chapters ============================

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.substringAfter("/manga/").substringBefore("/")
        val details = client.get("$apiUrl/manga/$slug", Fetch.XHR).parseAs<DetailsDto>().manga
        val chapterList = client.get("$apiUrl/manga/$slug/chapters", Fetch.XHR).parseAs<ChapterListDto>().chapters

        return SMangaUpdate(
            details.toSManga(apiUrl),
            chapterList.sortedByDescending { it.id }.map { it.toSChapter(slug) },
        )
    }

    // ================================= Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(apiUrl + chapter.url, Fetch.XHR).parseAs<ReaderDto>()
        .chapter.pages.mapIndexed { i, path -> Page(i, imageUrl = "$apiUrl$path") }

    // ================================= Filters =================================

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
        )
        data?.parseAs<List<GenreDto>>()?.takeIf { it.isNotEmpty() }?.let { genres ->
            filters += Filter.Separator()
            filters += GenreFilter(genres.map { Genre(it.name, it.slug) })
        }
        return FilterList(filters)
    }
}
