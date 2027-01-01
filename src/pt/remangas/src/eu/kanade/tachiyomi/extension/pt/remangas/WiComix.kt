package eu.kanade.tachiyomi.extension.pt.remangas

import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import kotlin.time.Duration.Companion.seconds

@Source
abstract class WiComix : KeiSource() {

    private val apiUrl = "${AppSigner.API_BASE}/api/v1"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(AppSigner())
        rateLimit(3, 1.seconds) { it.host == AppSigner.API_HOST }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/chapters/recent".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", PAGE_SIZE.toString())
            .addQueryParameter("unique", "true")
            .addQueryParameter("skip_count", "true")
            .addQueryParameter("sort", "new")
            .build()

        val result = client.get(url, Fetch.XHR).parseAs<RecentChaptersDto>()
        return MangasPage(result.mangas, result.hasNextPage)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$apiUrl/comics/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", query)
                .addQueryParameter("page", page.toString())
                .addQueryParameter("per_page", PAGE_SIZE.toString())
                .build()

            val result = client.get(url, Fetch.XHR).parseAs<ComicListDto>()
            return MangasPage(result.comics.map(ComicDto::toSManga), result.hasNextPage)
        }
        return browse(page, filters)
    }

    private suspend fun browse(page: Int, filters: FilterList): MangasPage {
        val url = "$apiUrl/comics".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("per_page", PAGE_SIZE.toString())
            .apply { filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) } }
            .build()

        val result = client.get(url, Fetch.XHR).parseAs<ComicListDto>()
        return MangasPage(result.comics.map(ComicDto::toSManga), result.hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments.firstOrNull() !in MANGA_PATH_SEGMENTS) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val manga = SManga(url = "/manga/$slug", title = slug)

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.slug

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    getContent("$apiUrl/comics/slug/$slug".toHttpUrl()).parseAs<ComicDto>().toSManga()
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    val url = "$apiUrl/comics/slug/$slug/chapters".toHttpUrl().newBuilder()
                        .addQueryParameter("page", "1")
                        .addQueryParameter("per_page", CHAPTER_PAGE_SIZE.toString())
                        .addQueryParameter("sort", "newest")
                        .build()

                    getContent(url).parseAs<ChapterListDto>().chapters.map { it.toSChapter(slug) }
                } else {
                    chapters
                }
            },
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$apiUrl/chapters/${chapter.url}".toHttpUrl().newBuilder()
            .addQueryParameter("skip_view", "true")
            .build()

        return getContent(url).parseAs<ChapterPagesDto>().toPageList()
    }

    // The API answers 404 for content it doesn't serve in the user's country
    private suspend fun getContent(url: HttpUrl): Response = try {
        client.get(url, Fetch.XHR)
    } catch (e: HttpException) {
        if (e.code == 404) throw Exception("Conteúdo não encontrado. Fora do Brasil, o catálogo é limitado", e)
        throw e
    }

    override val supportsFilterFetching: Boolean get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/genres", Fetch.XHR)
        .parseAs<GenreListDto>()
        .data
        .filter { it.slug.isNotEmpty() }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<NamedDto>>()
            ?: return FilterList(SortFilter(), TypeFilter(), StatusFilter(), DemographicFilter(), ContentFilter())

        return FilterList(
            SortFilter(),
            TypeFilter(),
            StatusFilter(),
            DemographicFilter(),
            ContentFilter(),
            GenreFilter(genres),
        )
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val mangaSlug = chapter.memo["mangaSlug"]?.stringOrNull
        val slug = chapter.memo["slug"]?.stringOrNull
        if (mangaSlug == null || slug == null) throw Exception("Atualize a lista de capítulos")

        return "$baseUrl/read/$mangaSlug/$slug"
    }

    private val SManga.slug get() = url.substringAfterLast('/')

    companion object {
        private const val CHAPTER_PAGE_SIZE = 10000
        private val MANGA_PATH_SEGMENTS = listOf("manga", "read", "ler")
    }
}
