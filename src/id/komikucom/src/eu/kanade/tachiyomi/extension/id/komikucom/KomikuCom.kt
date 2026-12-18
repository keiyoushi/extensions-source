package eu.kanade.tachiyomi.extension.id.komikucom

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response

@Source
abstract class KomikuCom : KeiSource() {

    private val apiUrl = "https://01.komiku.asia/api/v2"

    override fun Headers.Builder.configureHeaders(): Headers.Builder = apply {
        add("Accept", "application/json, text/plain, */*")
        add("Accept-Language", "id-ID,id;q=0.9,en-US;q=0.8")
    }

    // ------------------------- Browse (Popular) -------------------------

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseComicListResponse(
        client.get(
            "$apiUrl/comics".toHttpUrl().newBuilder()
                .addQueryParameter("sort", "popular")
                .addQueryParameter("page", page.toString())
                .build(),
            Fetch.XHR,
        ),
    )

    // ------------------------- Latest -------------------------

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseComicListResponse(
        client.get(
            "$apiUrl/comics".toHttpUrl().newBuilder()
                .addQueryParameter("sort", "update")
                .addQueryParameter("page", page.toString())
                .build(),
            Fetch.XHR,
        ),
    )

    private fun parseComicListResponse(response: Response): MangasPage {
        val result = response.parseAs<ComicListResponse>()
        val mangas = result.items?.map { it.toSManga() } ?: emptyList()
        val hasNextPage = (result.page ?: 0) < (result.totalPages ?: 0)
        return MangasPage(mangas, hasNextPage)
    }

    // ------------------------- Search -------------------------

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // /comics/search requires `q`; when browsing without a query, use /comics with filters instead
        val endpoint = if (query.isEmpty()) "$apiUrl/comics" else "$apiUrl/comics/search"
        val url = endpoint.toHttpUrl().newBuilder()
            .apply {
                if (query.isNotEmpty()) {
                    addQueryParameter("q", query)
                }
                filters.filterIsInstance<UriQueryFilter>().forEach { it.addToQuery(this) }
                addQueryParameter("page", page.toString())
            }
            .build()
        val response = client.get(url, Fetch.XHR)
        return if (query.isEmpty()) {
            parseComicListResponse(response)
        } else {
            val mangas = response.parseAs<List<ComicDto>>().map { it.toSManga() }
            MangasPage(mangas, mangas.isNotEmpty())
        }
    }

    // ------------------------- Filters -------------------------

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/comics/filters", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val dto = data?.parseAs<FilterResponse>() ?: return FilterList()
        return FilterList(
            buildList {
                add(SortFilter(dto.sorts?.map { it.toPair() }?.toTypedArray() ?: emptyArray()))
                add(StatusFilter(dto.statuses?.filter { it != "ngoing" }?.map { if (it == "Semua") "Semua" to "" else it to it }?.toTypedArray() ?: emptyArray()))
                add(TypeFilter(dto.types?.map { if (it == "Semua") "Semua" to "" else it to it }?.toTypedArray() ?: emptyArray()))
                add(GenreFilter(dto.genres?.map { it to it }?.toTypedArray() ?: emptyArray()))
            },
        )
    }

    // ------------------------- Detail + Chapters -------------------------

    private suspend fun getComic(slug: String): ComicDto = client.get("$apiUrl/comics/$slug", Fetch.XHR).parseAs<ComicDto>()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        // Library entries added before the /api/v2 rewrite have no memo id and a trailing slash in the url
        val slug = manga.url.substringAfter("/manga/").trimEnd('/')
        val memoId = manga.memo["id"]?.stringOrNull
        val resolved = if (fetchChapters && memoId == null) getComic(slug) else null
        return SMangaUpdate(
            manga = { (resolved ?: if (fetchDetails) getComic(slug) else null)?.toSManga() ?: manga },
            chapters = {
                if (fetchChapters) {
                    val comicId = memoId ?: resolved!!.id.toString()
                    client.get("$apiUrl/comics/$comicId/chapters", Fetch.XHR)
                        .parseAs<List<ChapterDto>>()
                        .map { it.toSChapter(comicId.toInt(), slug) }
                } else {
                    chapters
                }
            },
        )
    }

    // Chapters fetched before the web path was stored fall back to the old (broken) URL until refreshed
    override fun getChapterUrl(chapter: SChapter): String = baseUrl + (chapter.memo["path"]?.stringOrNull ?: chapter.url)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        return try {
            client.get("$apiUrl/comics/$slug", Fetch.XHR).parseAs<ComicDto>().toSManga()
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val segments = chapter.url.split("/").filter { it.isNotEmpty() }
        val comicId = segments.getOrNull(0)
        val chapterId = segments.getOrNull(1)
        return client.get("$apiUrl/comics/$comicId/chapters/id/$chapterId", Fetch.XHR)
            .parseAs<ChapterDetailDto>()
            .toPageList()
    }
}
