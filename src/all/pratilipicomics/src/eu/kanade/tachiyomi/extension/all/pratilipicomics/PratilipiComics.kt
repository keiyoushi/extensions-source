package eu.kanade.tachiyomi.extension.all.pratilipicomics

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
import keiyoushi.utils.parseAs
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response

@Source
abstract class PratilipiComics : KeiSource() {

    private val apiLang: String
        get() = when (lang) {
            "hi" -> "HINDI"
            "en" -> "ENGLISH"
            "mr" -> "MARATHI"
            "ta" -> "TAMIL"
            "te" -> "TELUGU"
            "gu" -> "GUJARATI"
            "bn" -> "BENGALI"
            "kn" -> "KANNADA"
            "ml" -> "MALAYALAM"
            else -> "HINDI"
        }

    override val supportsLatest: Boolean
        get() = lang in LATEST_LANGS

    private var cachedToken: String? = null
    private val tokenMutex = Mutex()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchList(listName = "comic-for-you", page = page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchList(listName = "comic-recently-updated", page = page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val offset = (page - 1) * PAGE_SIZE
            val url = "$COMICS_API/comic-backend/v1.0/web/search".toHttpUrl().newBuilder()
                .addQueryParameter("query", trimmed)
                .addQueryParameter("language", apiLang)
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", PAGE_SIZE.toString())
                .build()
            val hits = getWithAuth(url).parseAs<SearchResponseDto>().hits
                ?: return MangasPage(emptyList(), hasNextPage = false)
            val mangas = hits.data.mapNotNull { it.toSManga() }
            return MangasPage(mangas, hasNextPage = !hits.nextSegment.isNullOrEmpty())
        }
        val listName = filters.firstInstanceOrNull<ListFilter>()?.toListName() ?: "comic-for-you"
        return fetchList(listName = listName, page = page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "comic-series") return null
        val slugOrId = segments.getOrNull(1)?.substringAfterLast("-")?.takeIf(String::isNotEmpty)
            ?: return null
        val details = if (slugOrId.all(Char::isDigit)) {
            fetchSeriesDetails(id = slugOrId, slug = null)
        } else {
            fetchSeriesDetails(id = null, slug = slugOrId)
        }
        return details.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic-series/${manga.url}?language=$apiLang"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comic-episode/${chapter.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchSeriesDetails(id = manga.url, slug = null) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url) else chapters },
    )

    private suspend fun fetchSeriesDetails(id: String?, slug: String?): SManga {
        val url = "$COMICS_API/series/v1.2".toHttpUrl().newBuilder().apply {
            if (id != null) addQueryParameter("id", id)
            if (slug != null) addQueryParameter("slug", slug)
        }.build()
        return getWithAuth(url).parseAs<SeriesResponseDto>().data.toSManga()
    }

    private suspend fun fetchChapterList(seriesId: String): List<SChapter> {
        val all = mutableListOf<EpisodeWrapperDto>()
        var offset = 0
        while (true) {
            val url = "$COMICS_API/pratilipis/v2.2".toHttpUrl().newBuilder()
                .addQueryParameter("seriesId", seriesId)
                .addQueryParameter("state", "PUBLISHED")
                .addQueryParameter("offset", offset.toString())
                .addQueryParameter("limit", CHAPTER_PAGE_SIZE.toString())
                .build()
            val body = getWithAuth(url).parseAs<EpisodeListResponseDto>()
            if (body.data.isEmpty()) break
            all += body.data
            if (body.nextSegment.isNullOrEmpty() || body.data.size < CHAPTER_PAGE_SIZE) break
            offset += body.data.size
        }
        return all
            .sortedByDescending { it.partNumber }
            .mapNotNull { it.toSChapter() }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = "$COMICS_API/comic-backend/v1.0/episode-for-web".toHttpUrl().newBuilder()
            .addQueryParameter("id", chapter.url)
            .build()
        val data = getWithAuth(url).parseAs<EpisodeWebResponseDto>().data
        val contentWrapper = data.content ?: return emptyList()
        val imageBaseUrl = contentWrapper.imageBaseUrl ?: DEFAULT_IMAGE_BASE_URL
        val imageNames = contentWrapper.content?.chapters.orEmpty()
            .flatMap { it.pages }
            .flatMap { it.pagelets }
            .filter { it.type == "IMAGE" }
            .mapNotNull { it.data?.name?.takeIf(String::isNotBlank) }
        return imageNames.mapIndexed { index, name ->
            val imageUrl = imageBaseUrl.toHttpUrl().newBuilder()
                .addQueryParameter("pratilipiId", data.pratilipiId.toString())
                .addQueryParameter("name", name)
                .build()
                .toString()
            Page(index, imageUrl = imageUrl)
        }
    }

    override fun getFilterList(data: kotlinx.serialization.json.JsonElement?) = FilterList(
        ListFilter(supportsLatest),
    )

    private suspend fun fetchList(listName: String, page: Int): MangasPage {
        val offset = (page - 1) * PAGE_SIZE
        val url = "$COMICS_API/list/v2.0".toHttpUrl().newBuilder()
            .addQueryParameter("listName", listName)
            .addQueryParameter("content", "list")
            .addQueryParameter("type", "TOP")
            .addQueryParameter("language", apiLang)
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .build()
        val body = getWithAuth(url).parseAs<ComicListResponseDto>().pratilipi
            ?: return MangasPage(emptyList(), hasNextPage = false)
        val mangas = body.data.mapNotNull { it.toSManga() }
        return MangasPage(mangas, hasNextPage = !body.nextSegment.isNullOrEmpty())
    }

    private suspend fun getWithAuth(url: HttpUrl): Response {
        var token = getOrFetchToken(forceRefresh = false)
        val response = client.get(url, authHeaders(token), Fetch.XHR, ensureSuccess = false)
        if (response.code == 401) {
            response.close()
            token = getOrFetchToken(forceRefresh = true)
            return client.get(url, authHeaders(token), Fetch.XHR)
        }
        if (!response.isSuccessful) {
            val code = response.code
            response.close()
            throw eu.kanade.tachiyomi.network.HttpException(code)
        }
        return response
    }

    private suspend fun getOrFetchToken(forceRefresh: Boolean): String = tokenMutex.withLock {
        if (!forceRefresh) {
            cachedToken?.let { return@withLock it }
        }
        val token = client.get(ACCESS_TOKEN_URL, headers, Fetch.XHR).parseAs<AccessTokenDto>().accessToken
        cachedToken = token
        token
    }

    private fun authHeaders(token: String): Headers = headers.newBuilder()
        .set("access-token", token)
        .build()

    companion object {
        private const val COMICS_API = "https://prod.pratilipicomics.com"
        private const val ACCESS_TOKEN_URL = "https://prod.pratilipi.com/api/user/accesstoken"
        private const val DEFAULT_IMAGE_BASE_URL = "https://static-assets.pratilipicomics.com/pratilipi/content/image"
        private const val PAGE_SIZE = 24
        private const val CHAPTER_PAGE_SIZE = 100
        private val LATEST_LANGS = setOf("hi", "en", "te")
    }
}
