package eu.kanade.tachiyomi.extension.ar.rocksmanga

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Element

@Source
abstract class RocksManga : KeiSource() {
    private val apiUrl get() = baseUrl.replace("://", "://api.").toHttpUrl()

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, sort = "most_viewed")

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val genres = filters.firstInstanceOrNull<GenreFilter>()?.state.orEmpty()
        return browse(
            page,
            sort = filters.firstInstanceOrNull<SortFilter>()?.selected,
            query = query,
            type = filters.firstInstanceOrNull<TypeFilter>()?.selected,
            status = filters.firstInstanceOrNull<StatusFilter>()?.selected,
            include = genres.filter { it.state == Filter.TriState.STATE_INCLUDE }.map { it.value },
            exclude = genres.filter { it.state == Filter.TriState.STATE_EXCLUDE }.map { it.value },
        )
    }

    private suspend fun browse(
        page: Int,
        sort: String? = null,
        query: String = "",
        type: String? = null,
        status: String? = null,
        include: List<String> = emptyList(),
        exclude: List<String> = emptyList(),
    ): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            if (page > 1) addQueryParameter("page", page.toString())
            if (!sort.isNullOrEmpty()) {
                addQueryParameter("sort", sort)
                if (sort == "alphabetical") addQueryParameter("direction", "asc")
            }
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

    private fun Element.toSManga(): SManga {
        val link = selectFirst(".info > a[href]")!!
        return SManga(
            url = getUrlWithoutDomain(link.absUrl("href")),
            title = link.text(),
            thumbnailUrl = selectFirst("img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = "/manga/$slug", title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val details = document.extractNextJs<DetailsDto> { it is JsonObject && "readHref" in it }!!.manga
        val chapterList = document.extractNextJs<ChapterListDto> { it is JsonObject && "mangaSlug" in it && "chapters" in it }!!

        return SMangaUpdate(
            details.toSManga(apiUrl),
            chapterList.chapters.sortedByDescending { it.id }.map { it.toSChapter(chapterList.mangaSlug) },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.extractNextJs<ReaderDto> { it is JsonObject && "chapter" in it && "manga" in it }!!
            // The oldest chapters are still on the former site's host, with full addresses
            .chapter.pages.mapIndexed { i, path -> Page(i, imageUrl = apiUrl.resolve(path)!!.toString()) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        .extractNextJs<GenresDto> { it is JsonObject && "genres" in it && "filters" in it }!!
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val filters = mutableListOf<Filter<*>>(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
        )
        data?.parseAs<GenresDto>()?.genres?.takeIf { it.isNotEmpty() }?.let { genres ->
            filters += Filter.Separator()
            filters += GenreFilter(genres.map { Genre(it.name, it.slug) })
        }
        return FilterList(filters)
    }
}
