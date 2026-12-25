package eu.kanade.tachiyomi.extension.en.cyrisia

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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cache
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.hours

@Source
abstract class Cyrisia : KeiSource() {

    // The app's own cache is too small for the two files of the catalogue
    override fun OkHttpClient.Builder.configureClient() = cache(Cache(applicationContext.cacheDir.resolve("network_cache_cyrisia"), CACHE_SIZE))
        .addNetworkInterceptor(::cacheLibrary)

    // The site sends it no-cache, and changes it every few minutes to update the view counts
    private fun cacheLibrary(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (chain.request().url.encodedPath != LIBRARY_PATH || response.code != 200) return response
        return response.newBuilder().header("Cache-Control", "max-age=600").build()
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val conditions = filters.filterIsInstance<ComicFilter>()
        val sort = filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()
        val comics = getCatalogue()
            .filter { comic -> comic.matches(query) && conditions.all { it.matches(comic) } }
            .sortedWith(sort.comparator)
        return MangasPage(
            comics.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE).map { it.series.toSManga(baseUrl) },
            page * PAGE_SIZE < comics.size,
        )
    }

    private val catalogueMutex = Mutex()

    // The site has no list of its own: it sends its whole library, novels included, for its pages to filter and sort
    private suspend fun getCatalogue(): List<Comic> = catalogueMutex.withLock {
        val comics = client.get("$baseUrl$LIBRARY_PATH", Fetch.XHR).parseAs<List<SeriesDto>>().filter { it.isComic }
        val metadata = client.get("$baseUrl/api/metadata-all", Fetch.XHR, METADATA_CACHE).parseAs<Map<String, MetadataDto>>()
        comics.mapIndexedNotNull { index, series ->
            metadata[series.name]?.takeUnless { it.isLeftOut }?.let { Comic(index, series, it) }
        }
    }

    private suspend fun requireAvailable(name: String): MetadataDto {
        val url = "$baseUrl/api/metadata".toHttpUrl().newBuilder().addQueryParameter("series", name).build()
        val metadata = client.get(url, Fetch.XHR).parseAs<MetadataDto>()
        if (metadata.isLeftOut) throw Exception("This series is not available")
        return metadata
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/series".toHttpUrl().newBuilder()
        .addPathSegment(manga.url)
        .build().toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] !in setOf("series", "read")) return null
        val name = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return getMangaUpdate(SManga(url = name, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(".skind-comic") == null) throw Exception("Novels are not supported")
        // The page of a renamed series redirects to its new name
        val name = document.location().toHttpUrl().pathSegments[1]
        val metadata = requireAvailable(name)
        return SMangaUpdate(
            document.toSManga(name, metadata),
            if (fetchChapters) document.toChapters(name) else chapters,
        )
    }

    private fun Document.toSManga(name: String, metadata: MetadataDto) = SManga(
        url = name,
        title = name.toTitle(),
        altTitles = metadata.altTitles,
        thumbnailUrl = selectFirst(".sh-cover")?.absUrl("src"),
        status = when (metadata.status) {
            "ongoing" -> SManga.Status.ONGOING
            "complete", "completed" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        originalLanguage = metadata.genres.firstNotNullOfOrNull(::comicTypeLanguage),
        contentRating = selectFirst("script:containsData(CYRISIA_MATURE=true)")?.let { SManga.ContentRating.Adults },
        readingMode = SManga.ReadingMode.LongStrip.takeIf { metadata.isLongStrip },
        rating = SManga.Rating.of(
            selectFirst(".sh-rate-val b")?.text()?.toDoubleOrNull(),
            max = 10,
            votes = selectFirst(".sh-rate-val .sh-n")?.text()?.parseCount(),
        ),
        description = MarkdownDescription.Builder().description(metadata.synopsis).build(),
        genres = metadata.genres.distinctBy { it.lowercase() },
        externalLinks = select(".ext-links a").map { SManga.ExternalLink(it.text(), it.absUrl("href")) },
        stats = SManga.Stats(views = selectFirst(".sh-stat[title=views]")?.text()?.parseCount()),
    )

    private fun Document.toChapters(name: String): List<SChapter> = selectFirst("#ch-data")?.data()?.parseAs<ChapterListDto>()?.rows.orEmpty()
        .map { (file, label, date) ->
            SChapter(
                url = file,
                name = label,
                volume = VOLUME_REGEX.find(label)?.groupValues?.get(1)?.toInt(),
                dateUpload = DATE_FORMAT.tryParseDate(date),
                memo = buildJsonObject { put("series", name) },
            )
        }
        .asReversed()

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        requireAvailable(document.location().toHttpUrl().pathSegments[1])
        val catalogue = getCatalogue().associate { it.series.name to it.series }
        return document.select("a.related-card").mapNotNull { link ->
            catalogue[link.absUrl("href").toHttpUrl().pathSegments[1]]?.toSManga(baseUrl)
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read".toHttpUrl().newBuilder()
        .addPathSegment(chapter.memo.getString("series"))
        .addPathSegment(chapter.url)
        .build().toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val name = chapter.memo.getString("series")
        requireAvailable(name)
        val url = "$baseUrl/api/comic/pages".toHttpUrl().newBuilder()
            .addQueryParameter("series", name)
            .addQueryParameter("v", chapter.url)
            .build()
        val pages = client.get(url, Fetch.XHR.from(getChapterUrl(chapter)), ensureSuccess = false).parseAs<PageListDto>()
        pages.error?.let { throw Exception("The site could not load this chapter, try again later ($it)") }
        return pages.urls.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = getCatalogue().flatMap { it.genres }
        .distinctBy { it.lowercase() }
        .sortedWith(String.CASE_INSENSITIVE_ORDER)
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            data?.parseAs<List<String>>()?.let(::GenreFilter),
        ),
    )

    companion object {
        private const val PAGE_SIZE = 100
        private const val CACHE_SIZE = 20L * 1024 * 1024
        private const val LIBRARY_PATH = "/api/bookshelf"
        private val METADATA_CACHE = CacheControl.Builder().maxStale(1.hours).build()
        private val VOLUME_REGEX = Regex("""^vol (\d+)""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.ENGLISH)
    }
}
