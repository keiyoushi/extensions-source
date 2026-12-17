package eu.kanade.tachiyomi.extension.tr.hayalistic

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class Hayalistic : KeiSource() {
    override val altTitlesHeading = "Alternatif İsimler"

    private val apiUrl get() = baseUrl.toHttpUrl().newBuilder().addPathSegment("api")

    override val supportsRelatedMangas = true

    override val supportsFilterFetching = true

    override fun OkHttpClient.Builder.configureClient() = addInterceptor { chain ->
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.code != 403) return@addInterceptor response
        val (index, chapterUrl) = request.url.fragment?.split(',', limit = 2) ?: return@addInterceptor response
        response.close()
        val imageUrl = refreshedImages(chapterUrl).getOrNull(index.toInt())
            ?: throw IOException("Sayfa bulunamadı, bölümü yeniden açın")
        chain.proceed(request.newBuilder().url(imageUrl).build())
    }

    override suspend fun getPopularMangaList(page: Int) = fetchSeries(page, "popular")

    override suspend fun getLatestMangaList(page: Int) = fetchSeries(page, "updated")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = fetchSeries(
        page,
        filters.firstInstanceOrNull<SortFilter>()?.value ?: "popular",
    ) {
        if (query.isNotEmpty()) addQueryParameter("search", query)
        filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genre", it) }
        if (filters.firstInstanceOrNull<CompletedFilter>()?.state == true) addQueryParameter("collection", "completed")
    }

    private suspend fun fetchSeries(page: Int, sort: String, params: HttpUrl.Builder.() -> Unit = {}): MangasPage {
        val url = apiUrl.addPathSegment("series").apply {
            addQueryParameter("sort", sort)
            params()
            addQueryParameter("page", page.toString())
        }.build()
        val result = client.get(url, Fetch.XHR).parseAs<SeriesListDto>()
        return MangasPage(result.items.toSMangaList(), result.pagination.page < result.pagination.pages)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] !in listOf("series", "manga")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return fetchDetails(slug).takeUnless { it.isNovel }?.toSManga(baseUrl)?.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/series/${manga.slug}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) fetchDetails(manga.slug).toSManga(baseUrl) else manga },
        chapters = { if (fetchChapters) fetchChapters(manga.slug) else chapters },
    )

    private suspend fun fetchDetails(slug: String): SeriesDto {
        val url = apiUrl.addPathSegment("series").addPathSegment(slug).build()
        return client.get(url, Fetch.XHR).parseAs<SeriesDetailsDto>().item
    }

    override suspend fun getRelatedMangaList(manga: SManga) = fetchRsc(getMangaUrl(manga))
        .extractNextJs<RelatedDto> { it is JsonObject && "relatedItems" in it }!!
        .relatedItems.toSMangaList()

    private suspend fun fetchChapters(slug: String): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var page = 1
        do {
            val url = apiUrl.addPathSegment("series").addPathSegment(slug).addPathSegment("chapters")
                .addQueryParameter("page", page++.toString())
                // The most the endpoint returns at once
                .addQueryParameter("limit", "50")
                .build()
            val result = client.get(url, Fetch.XHR).parseAs<ChapterListDto>()
            result.items.mapTo(chapters) { it.toSChapter(slug) }
        } while (result.hasMore)
        return chapters
    }

    override suspend fun getPageList(chapter: SChapter) = fetchImages(chapter.url).mapIndexed { index, imageUrl ->
        val url = imageUrl.toHttpUrl().newBuilder().fragment("$index,${chapter.url}").build()
        Page(index, imageUrl = url.toString())
    }

    // The reader's page also serves chapter urls from the site's old layout
    private suspend fun fetchImages(chapterUrl: String) = fetchRsc(chapterUrl)
        .extractNextJs<ReaderDto> { it is JsonObject && "imagePageIds" in it && "images" in it }
        ?.images ?: throw Exception("Bölüm bulunamadı, bölüm listesini yenileyin")

    // Last refreshed chapter, so its other expired pages need no further request
    private var refreshed: RefreshedImages? = null

    // Recent chapters' page links expire after 15 minutes; a refreshed list is reused for 10 of them
    @Synchronized
    private fun refreshedImages(chapterUrl: String): List<String> {
        refreshed?.takeIf { it.chapterUrl == chapterUrl && it.fetched.elapsedNow() < 10.minutes }?.let { return it.images }
        val images = try {
            runBlocking { fetchImages(chapterUrl) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        refreshed = RefreshedImages(chapterUrl, TimeSource.Monotonic.markNow(), images)
        return images
    }

    private class RefreshedImages(val chapterUrl: String, val fetched: TimeMark, val images: List<String>)

    // The genre select of the site's series page
    override suspend fun fetchFilterData(): JsonElement = fetchRsc("/series")
        .extractNextJs<SelectDto> { it is JsonObject && it["name"]?.stringOrNull == "genre" }!!
        .options.toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        buildList {
            add(SortFilter())
            data?.parseAs<List<OptionDto>>()?.let { add(GenreFilter(it)) }
            add(CompletedFilter())
        },
    )

    // Without the bare `_rsc` param the site answers an RSC fetch with a 307 to it
    private suspend fun fetchRsc(path: String): Response {
        val url = baseUrl.toHttpUrl().resolve(path)!!.newBuilder().addQueryParameter("_rsc", null).build()
        return client.get(url, rscHeaders, Fetch.XHR)
    }

    private val rscHeaders get() = headersBuilder().set("RSC", "1").build()

    // Novels are text only
    private fun List<SeriesDto>.toSMangaList() = filterNot { it.isNovel }.map { it.toSManga(baseUrl) }

    // Stored urls keep the shape of the site's old layout, which still serves them
    private val SManga.slug get() = baseUrl.toHttpUrl().resolve(url)!!.pathSegments[1]
}
