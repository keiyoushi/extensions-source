package eu.kanade.tachiyomi.extension.es.ichijou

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

@Source
abstract class Ichijou : KeiSource() {
    override val altTitlesHeading = "Nombres alternativos"

    private val apiUrl = "https://api.ichijoutranslations.com/api"
    private val workTypes = listOf(13, 14, 15, 16)

    override fun OkHttpClient.Builder.configureClient() = rateLimit(1) { it.host == apiUrl.toHttpUrl().host }
        .addInterceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            val ids = request.url.fragment?.split('/')?.mapNotNull { it.toIntOrNull() }
            if (response.code != 403 || request.url.host != storageHost || ids?.size != 3) return@addInterceptor response

            // Page signatures expire after an hour.
            val (workId, chapterId, pageIndex) = ids
            val imageUrl = try {
                runBlocking {
                    client.get("$apiUrl/home/works/$workId/chapters/$chapterId", Fetch.XHR)
                        .parseAs<ApiResponse<Reader>>().data.chapter.images.firstOrNull { it.pageIndex == pageIndex }?.imageUrl
                }
            } catch (exception: Exception) {
                response.close()
                throw IOException("Unable to refresh image", exception)
            } ?: return@addInterceptor response
            response.close()
            chain.proceed(request.newBuilder().url(imageUrl).build())
        }

    private val storageHost = "ichijou.5e9b7ae62dde081ed360e85531f7d92e.r2.cloudflarestorage.com"

    override suspend fun getPopularMangaList(page: Int): MangasPage = MangasPage(
        fetchCatalogue().sortedByDescending { it.viewCount }.map { it.toSManga() },
        false,
    )

    override suspend fun getLatestMangaList(page: Int): MangasPage = coroutineScope {
        val catalogue = async { fetchCatalogue().associateBy { it.id } }
        val home = client.get("$apiUrl/home", Fetch.XHR).parseAs<ApiResponse<Home>>().data
        val works = catalogue.await()
        MangasPage(home.newChaptersMangas.distinctBy { it.workId }.mapNotNull { works[it.workId]?.toSManga() }, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val type = filters.firstInstanceOrNull<TypeFilter>()?.state ?: 0
        val works = fetchCatalogue(query, if (type == 0) workTypes else listOf(workTypes[type - 1]))
        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selectedGenre
        val filtered = if (genre == null) works else works.filter { it.hasGenre(genre) }
        val sorted = when (filters.firstInstanceOrNull<SortFilter>()?.state) {
            1 -> filtered.sortedBy { it.title.lowercase() }
            2 -> filtered.sortedByDescending { it.title.lowercase() }
            else -> filtered.sortedByDescending { it.viewCount }
        }
        return MangasPage(sorted.map { it.toSManga() }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "obras") return null
        val id = url.pathSegments.getOrNull(1)?.substringBefore('-')?.toIntOrNull() ?: return null
        val details = client.get("$apiUrl/home/works/$id", Fetch.XHR).parseAs<ApiResponse<WorkDetails>>().data
        if (details.type.code !in listOf("manga", "manhwa", "manhua", "one_shot")) return null
        val manga = details.toSManga(emptyList(), emptyList(), emptyList())
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = manga.url
        val groups = coroutineScope {
            val scan = async { client.get("$apiUrl/home/scans/work/$id", Fetch.XHR).parseAs<ApiResponse<Scan?>>().data }
            val joints = async { client.get("$apiUrl/home/getWorkJoints/work/$id", Fetch.XHR).parseAs<ApiResponse<List<Joint>>>().data }
            (listOfNotNull(scan.await()?.name) + joints.await().map { it.scan.name }).distinct()
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    coroutineScope {
                        val work = async { client.get("$apiUrl/home/works/$id", Fetch.XHR).parseAs<ApiResponse<WorkDetails>>().data }
                        val genres = async { client.get("$apiUrl/home/genres/work/$id", Fetch.XHR).parseAs<ApiResponse<List<NamedValue>>>().data }
                        val alternatives = async {
                            client.get("$apiUrl/home/getAlternativeNames/work/$id", Fetch.XHR).parseAs<ApiResponse<List<AlternativeName>>>().data
                        }
                        work.await().toSManga(genres.await(), alternatives.await(), groups)
                    }
                } else {
                    manga
                }
            },
            chapters = {
                if (fetchChapters) {
                    client.get("$apiUrl/home/getContentWork/work/$id", Fetch.XHR).parseAs<ApiResponse<WorkContent>>().data
                        .toChapters(id, manga.memo.getString("slug"), groups)
                } else {
                    chapters
                }
            },
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/obras/${manga.url}-${manga.memo.getString("slug")}"

    override fun getChapterUrl(chapter: SChapter): String {
        val workId = chapter.memo.getString("workId")
        val workSlug = chapter.memo.getString("workSlug")
        val slug = chapter.memo.getString("slug")
        return "$baseUrl/obras/$workId-$workSlug/capitulo/${chapter.url}-$slug"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val workId = chapter.memo.getString("workId")
        val chapterId = chapter.url
        return client.get("$apiUrl/home/works/$workId/chapters/$chapterId", Fetch.XHR)
            .parseAs<ApiResponse<Reader>>().data.chapter.images.sortedBy { it.pageIndex }
            .mapIndexed { index, image ->
                val imageUrl = image.imageUrl.toHttpUrl().newBuilder().fragment("$workId/$chapterId/${image.pageIndex}").build().toString()
                Page(index, imageUrl = imageUrl)
            }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/home/genres", Fetch.XHR)
        .parseAs<ApiResponse<List<NamedValue>>>().data.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        buildList {
            add(TypeFilter())
            add(SortFilter())
            val genres = data?.parseAs<List<NamedValue>>()
            if (!genres.isNullOrEmpty()) add(GenreFilter(genres.map { it.name }))
        },
    )

    private suspend fun fetchCatalogue(query: String = "", types: List<Int> = workTypes): List<WorkCard> = coroutineScope {
        // The API accepts only one type per request. Read each complete list before combining their sorts.
        types.map { type ->
            async {
                buildList {
                    var page = 1
                    do {
                        val url = "$apiUrl/home/explore".toHttpUrl().newBuilder()
                            .addQueryParameter("page", page.toString())
                            .addQueryParameter("limit", "24")
                            .addQueryParameter("type", type.toString())
                            .addQueryParameter("search", query)
                            .addQueryParameter("sortBy", "title")
                            .addQueryParameter("sortOrder", "ASC")
                            .build()
                        val catalogue = client.get(url, Fetch.XHR).parseAs<ApiResponse<Catalogue>>().data
                        addAll(catalogue.data)
                        page++
                    } while (catalogue.meta.hasNext)
                }
            }
        }.awaitAll().flatten()
    }
}
