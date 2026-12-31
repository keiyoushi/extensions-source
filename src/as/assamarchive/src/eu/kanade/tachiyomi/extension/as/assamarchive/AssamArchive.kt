@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.assamarchive

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import java.io.IOException

@Source
abstract class AssamArchive : KeiSource() {

    override val supportsLatest = false

    override val supportsFilterFetching = true

    private val apiBase get() = "$baseUrl/api/v1"

    private val refreshLock = Any()

    @Volatile
    private var authGeneration = 0

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::authIntercept)

    private fun authIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.startsWith("/api/v1/auth/")) {
            return chain.proceed(request)
        }

        val generationBefore = authGeneration
        val response = chain.proceed(request)
        if (response.code != 401) return response
        response.close()

        synchronized(refreshLock) {
            if (authGeneration == generationBefore) {
                if (!tryRefreshToken(chain)) {
                    throw IOException("Log in via WebView.")
                }
                authGeneration++
            }
        }

        val retry = chain.proceed(request)
        if (retry.code == 401) {
            retry.close()
            throw IOException("Authentication failed (HTTP 401). Log in again via WebView.")
        }
        return retry
    }

    private fun tryRefreshToken(chain: Interceptor.Chain): Boolean {
        val req = Request.Builder()
            .url("$apiBase/auth/refresh-token")
            .fetch(Fetch.XHR)
            .post(JsonObject(emptyMap()).toJsonRequestBody())
            .build()
        return chain.proceed(req).use { it.isSuccessful }
    }

    override fun getHomeUrl(): String = "$baseUrl/auth/login"

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val module = filters.selectedValue(FILTER_COLLECTION).ifEmpty { MODULE_BOOK }
        val searchText = query.trim()
        val pageIndex = page - 1

        val body: RequestBody = when (module) {
            MODULE_JOURNAL -> JournalSearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                journal = "",
                year = "",
                issue = "",
            ).toJsonRequestBody()
            MODULE_XAASIPAT -> XaasipatSearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                libraryName = filters.selectedValue(FILTER_LIBRARY),
            ).toJsonRequestBody()
            MODULE_TEA -> CategorySearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                category = filters.selectedValue(FILTER_TEA_CATEGORY).ifEmpty { TEA_CATEGORIES.first() },
            ).toJsonRequestBody()
            MODULE_CINEMA -> CategorySearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                category = filters.selectedValue(FILTER_CINEMA_CATEGORY).ifEmpty { CINEMA_CATEGORIES.first() },
            ).toJsonRequestBody()
            else -> BookSearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                book = filters.selectedValue(FILTER_BOOK_NAME),
                author = filters.selectedValue(FILTER_AUTHOR),
                genre = filters.selectedValue(FILTER_GENRE),
            ).toJsonRequestBody()
        }

        val response = client.post(
            url = "$apiBase/user/$module/search",
            body = body,
            fetch = Fetch.XHR.from("$baseUrl/archive/$module"),
        ).parseAs<ArchiveSearchResponseDto>()

        val mangas = response.data.map { it.toSManga(module) }
        val loaded = page * PAGE_SIZE
        return MangasPage(mangas, hasNextPage = loaded < response.recordsTotal)
    }

    private fun FilterList.selectedValue(filterName: String): String = firstOrNull { it.name == filterName }?.let { (it as FilterSelect).selectedValue }.orEmpty()

    private fun ArchiveDocDto.toSManga(module: String): SManga {
        val label = moduleLabel(module)
        val genres = buildList {
            add(label)
            genre?.takeIf(String::isNotBlank)?.let(::add)
            category?.takeIf(String::isNotBlank)?.let(::add)
        }.distinct()

        return SManga(
            url = "$module:$id",
            title = docName,
            author = authorName?.takeIf(String::isNotBlank),
            description = MarkdownDescription.Builder()
                .description(description)
                .build(),
            extraInfo = listOf(
                SManga.ExtraInfo("Collection", label),
                SManga.ExtraInfo("Genre", genre),
                SManga.ExtraInfo("Category", category),
                SManga.ExtraInfo("Library", libraryName),
                SManga.ExtraInfo("Year", publishedYear),
                SManga.ExtraInfo("Issue", issueNumber),
                SManga.ExtraInfo("Pages", uploadedPageCount.takeIf { it > 0 }?.toString()),
            ),
            genres = genres,
            status = SManga.Status.COMPLETED,
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
            thumbnailUrl = "$apiBase/user/$module/thumbnail/$id",
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val moduleIdx = segments.indexOfFirst { it in SUPPORTED_MODULES }
        if (moduleIdx == -1) return null
        val module = segments[moduleIdx]
        val docId = segments.getOrNull(moduleIdx + 1)?.takeIf { it.all(Char::isDigit) } ?: return null
        return fetchDoc(module, docId).toSManga(module).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val (module, docId) = parseMangaKey(manga.url)
        val doc = fetchDoc(module, docId)
        val totalPages = doc.uploadedPageCount.coerceAtLeast(1)
        val label = "Read ($totalPages pages)"

        return SMangaUpdate(
            manga = { doc.toSManga(module) },
            chapters = {
                listOf(
                    SChapter(
                        url = manga.url,
                        name = label,
                        number = 1.0,
                    ),
                )
            },
        )
    }

    private suspend fun fetchDoc(module: String, docId: String): ArchiveDocDto = client.get(
        url = "$apiBase/user/$module/$docId",
        fetch = Fetch.XHR.from("$baseUrl/archive/view/$module/$docId"),
    ).parseAs<ArchiveDocDto>()

    override fun getMangaUrl(manga: SManga): String {
        val (module, docId) = parseMangaKey(manga.url)
        return "$baseUrl/archive/view/$module/$docId"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (module, docId) = parseMangaKey(chapter.url)
        return "$baseUrl/archive/view/$module/$docId"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (module, docId) = parseMangaKey(chapter.url)
        val doc = fetchDoc(module, docId)
        val totalPages = doc.uploadedPageCount
        if (totalPages <= 0) {
            throw IOException("No pages available for $module #$docId.")
        }
        return (1..totalPages).map { pageNo ->
            Page(
                index = pageNo - 1,
                imageUrl = "$apiBase/user/$module/$docId/page/$pageNo",
            )
        }
    }

    override suspend fun fetchFilterData(): JsonElement = coroutineScope {
        val books = async { fetchBookFilterValues("BOOK_NAME") }
        val authors = async { fetchBookFilterValues("AUTHOR") }
        val genres = async { fetchBookFilterValues("GENRE") }
        val libraries = async {
            client.get(
                url = "$apiBase/user/xaasipat/library-name-list",
                fetch = Fetch.XHR.from("$baseUrl/archive/xaasipat"),
            ).parseAs<List<String>>().distinct().sorted()
        }
        val data = CachedFiltersDto(
            books = books.await(),
            authors = authors.await(),
            genres = genres.await(),
            libraries = libraries.await(),
        )
        if (data.books.isEmpty() && data.authors.isEmpty() && data.genres.isEmpty() && data.libraries.isEmpty()) {
            JsonNull
        } else {
            data.toJsonElement()
        }
    }

    private suspend fun fetchBookFilterValues(filterType: String): List<String> = client.get(
        url = "$apiBase/user/book/filters/$filterType",
        fetch = Fetch.XHR.from("$baseUrl/archive/book"),
    ).parseAs<List<FilterEntryDto>>()
        .filter { it.isActive }
        .map { it.value }
        .distinct()
        .sorted()

    override fun getFilterList(data: JsonElement?): FilterList {
        val cached = data?.parseAs<CachedFiltersDto>()
        val filters = buildList<Filter<*>> {
            add(FilterSelect(FILTER_COLLECTION, SUPPORTED_MODULES))
            cached?.genres?.takeIf { it.isNotEmpty() }?.let { add(FilterSelect(FILTER_GENRE, it)) }
            cached?.authors?.takeIf { it.isNotEmpty() }?.let { add(FilterSelect(FILTER_AUTHOR, it)) }
            cached?.books?.takeIf { it.isNotEmpty() }?.let { add(FilterSelect(FILTER_BOOK_NAME, it)) }
            cached?.libraries?.takeIf { it.isNotEmpty() }?.let { add(FilterSelect(FILTER_LIBRARY, it)) }
            add(FilterSelect(FILTER_TEA_CATEGORY, TEA_CATEGORIES))
            add(FilterSelect(FILTER_CINEMA_CATEGORY, CINEMA_CATEGORIES))
        }
        return FilterList(filters)
    }

    private fun parseMangaKey(key: String): Pair<String, String> {
        val parts = key.split(":", limit = 2)
        if (parts.size != 2 || parts[0] !in SUPPORTED_MODULES) {
            throw IOException("Invalid document key: $key")
        }
        return parts[0] to parts[1]
    }

    private fun moduleLabel(module: String): String = when (module) {
        MODULE_JOURNAL -> "Journal"
        MODULE_XAASIPAT -> "Xaasipat"
        MODULE_TEA -> "Tea"
        MODULE_CINEMA -> "Cinema"
        else -> "Book"
    }

    companion object {
        private const val PAGE_SIZE = 20
        private const val MODULE_BOOK = "book"
        private const val MODULE_JOURNAL = "journal"
        private const val MODULE_XAASIPAT = "xaasipat"
        private const val MODULE_TEA = "tea"
        private const val MODULE_CINEMA = "cinema"
        private const val FILTER_COLLECTION = "Collection"
        private const val FILTER_BOOK_NAME = "Book Name"
        private const val FILTER_AUTHOR = "Author"
        private const val FILTER_GENRE = "Genre"
        private const val FILTER_LIBRARY = "Xaasipat Library"
        private const val FILTER_TEA_CATEGORY = "Tea Category"
        private const val FILTER_CINEMA_CATEGORY = "Cinema Category"
        private val SUPPORTED_MODULES = listOf(MODULE_BOOK, MODULE_JOURNAL, MODULE_XAASIPAT, MODULE_TEA, MODULE_CINEMA)
        private val TEA_CATEGORIES = listOf("CIRCULAR", "MEMORANDUM", "PUBLICATION", "REPORT")
        private val CINEMA_CATEGORIES = listOf("ROOPKAR", "SILPIR_PRITHIBI", "PAMPHLET")
    }
}
