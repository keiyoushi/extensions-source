package eu.kanade.tachiyomi.extension.id.komiku

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class Komiku : KeiSource() {

    private val apiUrl get() = "$baseUrl/api"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(2)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getComicList(page, "comics") {
        addQueryParameter("sort", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getComicList(page, "comics") {
        addQueryParameter("sort", "latest")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotBlank()) {
        getComicList(page, "search") { addQueryParameter("q", query) }
    } else {
        getComicList(page, "comics") {
            filters.filterIsInstance<UriFilter>().forEach { it.addToUri(this) }
        }
    }

    private suspend fun getComicList(page: Int, path: String, query: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$apiUrl/$path".toHttpUrl().newBuilder()
            .apply(query)
            .addQueryParameter("page", page.toString())
            .build()
        val result = client.get(url, Fetch.XHR).parseAs<ComicListDto>()
        return MangasPage(result.items.map { it.toSManga() }, result.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getComic(slug).toSManga().apply { initialized = true }
    }

    private fun comicUrl(slug: String) = "$apiUrl/comics".toHttpUrl().newBuilder().addPathSegment(slug)

    private suspend fun getComic(slug: String): ComicDto = client.get(comicUrl(slug).build(), Fetch.XHR).parseAs<ComicResponseDto>().comic

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.removePrefix("/manga/").trimEnd('/')
        return SMangaUpdate(
            manga = { if (fetchDetails) getComic(slug).toSManga() else manga },
            chapters = {
                if (fetchChapters) {
                    client.get(comicUrl(slug).addPathSegment("chapters").build(), Fetch.XHR)
                        .parseAs<ChapterListDto>().chapters
                        .map { it.toSChapter(slug) }
                        .asReversed()
                } else {
                    chapters
                }
            },
        )
    }

    // Chapters stored before the move can have a zero-padded number ("-chapter-01-1/"), the site now uses "1.1"
    private fun SChapter.slugAndNumber(): Pair<String, String> {
        val (slug, number, decimal) = chapterUrlRegex.matchEntire(url)!!.destructured
        return slug to if (decimal.isEmpty()) number else "$number.$decimal"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (slug, number) = chapter.slugAndNumber()
        return "$baseUrl/$slug-chapter-$number"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, number) = chapter.slugAndNumber()
        val url = comicUrl(slug).addPathSegments("chapters/$number/pages").build()
        return client.get(url, Fetch.XHR).parseAs<PageListDto>().toPageList()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/taxonomies", Fetch.XHR).parseAs()

    override fun getFilterList(data: JsonElement?): FilterList {
        val taxonomies = data?.parseAs<List<TaxonomyDto>>().orEmpty().map { taxonomy ->
            TaxonomyFilter(taxonomy.key, taxonomy.label, taxonomy.terms.filter { it.objectCount > 0 })
        }
        return FilterList(listOf(Filter.Header("Filter diabaikan saat mencari judul"), SortFilter()) + taxonomies)
    }
}

private val chapterUrlRegex = Regex("""/(.+)-chapter-0*(\d+)(?:-(\d+))?/?""")
