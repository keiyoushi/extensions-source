package eu.kanade.tachiyomi.extension.zh.huakacomic

import android.util.LruCache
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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class HuakaComic : KeiSource() {

    override val supportsRelatedMangas = true

    private val apiUrl get() = "$baseUrl/api/bff"

    private val siteUrl get() = "$baseUrl/zh-CN"

    override fun getHomeUrl() = siteUrl

    override suspend fun getPopularMangaList(page: Int) = comicList(page, "most_read")

    override suspend fun getLatestMangaList(page: Int) = comicList(page, "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstance<SortFilter>().value
        val finished = filters.firstInstance<StatusFilter>().value
        val categories = filters.firstInstanceOrNull<CategoryFilter>()?.checked.orEmpty()
        val languages = filters.firstInstance<LanguageFilter>().checked
        val tags = filters.firstInstance<TagFilter>().values
        val teams = filters.firstInstance<TeamFilter>().values
        // comic-search refuses a sort without a query or filter
        if (query.isEmpty() && finished == null && categories.isEmpty() && languages.isEmpty() && tags.isEmpty() && teams.isEmpty()) {
            return comicList(page, sort ?: "most_read")
        }
        val url = "$apiUrl/comic-search".toHttpUrl().newBuilder()
            .addQueryParameter("pageSize", PAGE_SIZE)
            .addQueryParameter("sort", sort ?: if (query.isEmpty()) "most_read" else "relevance")
            .apply {
                if (query.isNotEmpty()) addQueryParameter("query", query)
                finished?.let { addQueryParameter("finished", it) }
                categories.forEach { addQueryParameter("categories", it) }
                languages.forEach { addQueryParameter("languages", it) }
                tags.forEach { addQueryParameter("tags", it) }
                teams.forEach { addQueryParameter("translationTeams", it) }
            }
            .build()
        return comicPage(page, url)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val key = url.pathSegments.dropWhile { it != "comics" }.getOrNull(1) ?: return null
        val id = when {
            HUA_CODE.matches(key) -> searchByHuaCode(key)
            COMIC_ID.matches(key) -> key
            else -> null
        } ?: return null
        return comicDetails(id).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$siteUrl/comics/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = manga.memo.getString("id")
        return SMangaUpdate(
            manga = { if (fetchDetails) comicDetails(id) else manga },
            chapters = { if (fetchChapters) episodes(id) else chapters },
        )
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client
        .get("$apiUrl/recommendations/comics/${manga.memo.getString("id")}", Fetch.XHR)
        .parseAs<ApiResponse<RelatedListDto>>().data.comics
        .map { it.toSManga() }

    override fun getChapterUrl(chapter: SChapter) = "$siteUrl/comics/${chapter.memo.getString("comicId")}/episodes/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = buildList {
        var token: String? = null
        do {
            val url = "$apiUrl/comic-pages".toHttpUrl().newBuilder()
                .addQueryParameter("episodeId", chapter.url)
                .addQueryParameter("pageSize", PAGE_SIZE)
                .addQueryParameter("mediaSize", "read_hd")
                .apply { token?.let { addQueryParameter("pageToken", it) } }
                .build()
            val data = client.get(url, Fetch.XHR).parseAs<ApiResponse<PageListDto>>().data
            data.pages.forEach { add(Page(size, imageUrl = it.mediaUrl)) }
            token = data.nextPageToken
        } while (token != null)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/categories", Fetch.XHR)
        .parseAs<ApiResponse<CategoryListDto>>().data.categories
        .map { it.title }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            data?.parseAs<List<String>>()?.let(::CategoryFilter),
            LanguageFilter(),
            TagFilter(),
            TeamFilter(),
        ),
    )

    private suspend fun comicList(page: Int, sort: String): MangasPage {
        val url = "$apiUrl/comics".toHttpUrl().newBuilder()
            .addQueryParameter("pageSize", PAGE_SIZE)
            .addQueryParameter("sort", sort)
            .build()
        return comicPage(page, url)
    }

    /** Next-page cursor of each open list */
    private val cursors = LruCache<HttpUrl, String>(8)

    private suspend fun comicPage(page: Int, url: HttpUrl): MangasPage {
        val pageUrl = if (page == 1) {
            url
        } else {
            val cursor = cursors[url] ?: throw Exception("列表已失效，请刷新")
            url.newBuilder().addQueryParameter("pageToken", cursor).build()
        }
        val data = client.get(pageUrl, Fetch.XHR).parseAs<ApiResponse<ComicListDto>>().data
        data.nextPageToken?.let { cursors.put(url, it) }
        return MangasPage(data.comics.map { it.toSManga() }, data.nextPageToken != null)
    }

    private suspend fun comicDetails(id: String): SManga {
        val data = client.get("$apiUrl/comics/$id", Fetch.XHR).parseAs<ApiResponse<ComicDetailsDto>>().data
        return data.comic.toSManga(data.creator)
    }

    private suspend fun episodes(comicId: String): List<SChapter> = buildList {
        var token: String? = null
        do {
            val url = "$apiUrl/episodes".toHttpUrl().newBuilder()
                .addQueryParameter("comicId", comicId)
                .addQueryParameter("sortOrder", "desc")
                .addQueryParameter("pageSize", PAGE_SIZE)
                .apply { token?.let { addQueryParameter("pageToken", it) } }
                .build()
            val data = client.get(url, Fetch.XHR).parseAs<ApiResponse<EpisodeListDto>>().data
            data.episodes.mapTo(this) { it.toSChapter() }
            token = data.nextPageToken
        } while (token != null)
    }

    private suspend fun searchByHuaCode(huaCode: String): String? {
        val url = "$apiUrl/comic-search".toHttpUrl().newBuilder()
            .addQueryParameter("query", huaCode)
            .build()
        return client.get(url, Fetch.XHR).parseAs<ApiResponse<ComicListDto>>().data.comics
            .firstOrNull { it.huaCode == huaCode }?.id
    }

    companion object {
        private const val PAGE_SIZE = "25"
        private val HUA_CODE = Regex("""HC\d+""")
        private val COMIC_ID = Regex("""[0-9a-f]{24}""")
    }
}
