package eu.kanade.tachiyomi.multisrc.loneseal

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.parseAs
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

abstract class LoneSeal : KeiSource() {

    protected open val apiUrl: String
        get() {
            val base = baseUrl.toHttpUrl()
            return "https://api.${base.topPrivateDomain() ?: base.host}/api"
        }

    protected open val mangaUrlPrefix = "/comic/"
    protected open val overloadedGenres = setOf("action", "adult", "drama", "fantasy", "romance", "smut")
    protected open val includeChapterTitle = false
    protected open val includeSeriesTagFilter = false
    protected open val includeProjectOnlyFilter = false
    protected open val includeOrientationFilter = false

    override fun OkHttpClient.Builder.configureClient() = addUnscrambleInterceptor()

    protected fun OkHttpClient.Builder.addUnscrambleInterceptor() = addInterceptor(UnscrambleInterceptor())

    override suspend fun getPopularManga(page: Int) = client.get(
        searchUrl(page) {
            addQueryParameter("sort", "views")
            addQueryParameter("order", "desc")
        },
        Fetch.XHR,
    ).parseAs<SearchResponseDto>().toMangasPage(page, mangaUrlPrefix)

    override suspend fun getLatestUpdates(page: Int): MangasPage {
        val url = "$apiUrl/comic/home-sections".toHttpUrl().newBuilder()
            .addQueryParameter("sections", "latest_comic_updates")
            .addQueryParameter("updateLimit", "240") // Default: 12, 35. Max: 35, 100, 720.
            .build()
        val response = client.get(url, Fetch.XHR).parseAs<HomeSectionsDto>()
        return MangasPage(response.latestComicUpdates.map { it.toSManga(mangaUrlPrefix) }, false)
    }

    private fun searchUrl(
        page: Int,
        query: HttpUrl.Builder.() -> Unit,
    ) = "$apiUrl/search".toHttpUrl().newBuilder()
        .addQueryParameter("type", "COMIC")
        .addQueryParameter("limit", "20")
        .addQueryParameter("page", page.toString())
        .apply(query)
        .build()

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ) = client.get(
        searchUrl(page) {
            if (query.isNotBlank()) addQueryParameter("q", query)
            filters.filterIsInstance<UriQueryFilter>().forEach { it.addToQuery(this) }
        },
        Fetch.XHR,
    ).parseAs<SearchResponseDto>().toMangasPage(page, mangaUrlPrefix)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.encodedPathSegments
        if (segments.firstOrNull() != "comic") return null
        if (segments.getOrNull(2) == "chapter") return null
        val slug = segments.getOrNull(1) ?: return null
        return client.get("$apiUrl/series/comic/$slug", Fetch.XHR)
            .parseAs<SeriesDetailDto>()
            .toSManga(mangaUrlPrefix)
            .apply { initialized = true }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val detail = client.get("$apiUrl/series/comic/${mangaSlug(manga.url)}", apiHeaders(), Fetch.XHR)
            .parseAs<SeriesDetailDto>()
        return SMangaUpdate(
            detail.toSManga(mangaUrlPrefix),
            detail.units.map { it.toSChapter(detail.slug, includeChapterTitle) },
        )
    }

    override val supportsRelatedMangas = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val slug = mangaSlug(manga.url)
        val detail = client.get("$apiUrl/series/comic/$slug", Fetch.XHR).parseAs<SeriesDetailDto>()
        val keywords = detail.synopsis?.relatedKeywords().orEmpty()
        val genre = detail.genres.firstOrNull { it.slug !in overloadedGenres }?.slug
        val results = coroutineScope {
            buildList {
                keywords.take(2).forEach { keyword -> add(async { searchByKeyword(keyword) }) }
                genre?.let { add(async { searchByGenre(it) }) }
            }.awaitAll()
        }
        return results
            .interleave()
            .filterNot { it.slug == slug }
            .distinctBy { it.slug }
            .map { it.toSManga(mangaUrlPrefix) }
    }

    private suspend fun searchByKeyword(keyword: String): List<MangaDto> = client.get(searchUrl(1) { addQueryParameter("q", keyword) }, Fetch.XHR)
        .parseAs<SearchResponseDto>().data

    private suspend fun searchByGenre(genre: String): List<MangaDto> = client.get(searchUrl(1) { addQueryParameter("genre", genre) }, Fetch.XHR)
        .parseAs<SearchResponseDto>().data

    protected open suspend fun Headers.Builder.configureApiHeaders() = this

    private suspend fun apiHeaders() = headersBuilder().apply { configureApiHeaders() }.build()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (seriesSlug, chapterSlug) = chapterParts(chapter.url)
        val dto = client.get("$apiUrl/series/comic/$seriesSlug/chapter/$chapterSlug", apiHeaders(), Fetch.XHR)
            .parseAs<ChapterPagesResponseDto>()
        if (dto.chapter.isScrambled && dto.chapter.pages.isNotEmpty() && dto.chapter.pages.all { it.scrambleData == null }) {
            error("Gambar bab ini diacak tanpa kunci dari situs")
        }
        val pages = toPageList(dto)
        if (pages.isEmpty()) onEmptyPages(dto)
        return pages
    }

    protected open fun onEmptyPages(dto: ChapterPagesResponseDto) = Unit

    protected open fun toPageList(dto: ChapterPagesResponseDto) = dto.chapter.pages.mapIndexed { index, page ->
        val url = page.imageUrl.toFullResolutionImageUrl()
        Page(index, imageUrl = page.scrambleData?.let { url.toHttpUrl().newBuilder().fragment(it).toString() } ?: url)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$apiUrl/genres", Fetch.XHR).parseAs<JsonElement>()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SelectFilter("Sort", "sort", sortOptions, 2))
            add(SelectFilter("Order", "order", orderOptions))
            add(SelectFilter("Status", "status", statusOptions))
            genreOptions(data, overloadedGenres)?.let { add(SelectFilter("Genre", "genre", it)) }
            add(SelectFilter("Type", "comic_type", typeOptions))
            add(SelectFilter("Color", "color_format", colorOptions))
            add(SelectFilter("Reading", "reading_format", readingOptions))
            if (includeSeriesTagFilter) {
                add(SelectFilter("Tag", "series_tag", seriesTagOptions))
            }
            if (includeOrientationFilter) {
                add(SelectFilter("Orientation", "orientation", orientationOptions))
            }
            if (includeProjectOnlyFilter) {
                add(CheckBoxFilter("Project Only", "project_only"))
            }
            add(TextFilter("Author", "author"))
            add(TextFilter("Artist", "artist"))
            add(TextFilter("Publisher", "publisher"))
        },
    )

    private fun mangaSlug(url: String) = url.trim('/').substringAfterLast('/')

    private fun chapterParts(url: String): Pair<String, String> {
        val parts = url.trim('/').split("/chapter/")
        return parts[0].substringAfterLast('/') to parts[1]
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/${mangaSlug(manga.url)}"
}

// Blogger/Googleusercontent caps the longest side of an image via a path segment
// (`/s1600/`) or a query (`=s1600`). That shrinks tall webtoon strips to a few hundred
// pixels wide, so request the original upload (`s0`) instead.
private val bloggerSizeQueryRegex = """=[swh]\d+[^/?]*($|\?)""".toRegex(RegexOption.IGNORE_CASE)
private val bloggerSizePathRegex = """/[swh]\d+[^/]*/""".toRegex(RegexOption.IGNORE_CASE)

private fun String.toFullResolutionImageUrl(): String {
    if (!contains("googleusercontent.com") && !contains("bp.blogspot.com")) return this
    return replace(bloggerSizeQueryRegex, "=s0$1").replace(bloggerSizePathRegex, "/s0/")
}

private fun <T> List<List<T>>.interleave(): List<T> {
    val lists = this
    if (lists.isEmpty()) return emptyList()
    return buildList {
        repeat(lists.maxOf { it.size }) { index ->
            lists.forEach { list -> list.getOrNull(index)?.let(::add) }
        }
    }
}
