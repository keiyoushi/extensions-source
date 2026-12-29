@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.assamarchive

import android.content.SharedPreferences
import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

@Source
abstract class AssamArchive :
    KeiSource(),
    ConfigurableSource {

    override val supportsLatest = false

    override val supportsFilterFetching = true

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val emailOrMobile get() = preferences.getString(PREF_EMAIL, "").orEmpty().trim()
    private val password get() = preferences.getString(PREF_PASSWORD, "").orEmpty()

    private val loginLock = Any()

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

        synchronized(loginLock) {
            if (authGeneration == generationBefore) {
                val refreshed = tryRefreshToken(chain)
                if (!refreshed) {
                    if (emailOrMobile.isBlank() || password.isBlank()) {
                        throw IOException("Login required. Sign in via WebView or set Email/Mobile & Password in extension settings.")
                    }
                    login(chain)
                }
                authGeneration++
            }
        }

        val retry = chain.proceed(request)
        if (retry.code == 401) {
            retry.close()
            throw IOException("Authentication failed (HTTP 401). Check your credentials or sign in via WebView.")
        }
        return retry
    }

    private fun tryRefreshToken(chain: Interceptor.Chain): Boolean {
        val req = Request.Builder()
            .url("$API_BASE/auth/refresh-token")
            .headers(headers)
            .post(EMPTY_JSON)
            .build()
        return chain.proceed(req).use { it.isSuccessful }
    }

    private fun login(chain: Interceptor.Chain) {
        val body = LoginRequestDto(
            emailOrMobile = emailOrMobile,
            password = password,
        ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
        val req = Request.Builder()
            .url("$API_BASE/auth/login")
            .headers(headers)
            .post(body)
            .build()
        chain.proceed(req).use { resp ->
            if (!resp.isSuccessful) {
                throw IOException("Login failed (HTTP ${resp.code}). Check your Email/Mobile & Password in extension settings.")
            }
        }
    }

    override fun getHomeUrl(): String = "$baseUrl/auth/login"

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "Email or Mobile"
            summary = "Optional: account email or mobile for automatic login (leave blank to use WebView login)"
            dialogMessage = "Enter your Assam Archive email address or mobile number."
            setDefaultValue("")
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password"
            summary = "Optional: account password for automatic login"
            dialogMessage = "Enter your Assam Archive password."
            setDefaultValue("")
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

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
            ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
            MODULE_XAASIPAT -> XaasipatSearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                libraryName = filters.selectedValue(FILTER_LIBRARY),
            ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
            MODULE_TEA -> CategorySearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                category = filters.selectedValue(FILTER_TEA_CATEGORY).ifEmpty { TEA_CATEGORIES.first() },
            ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
            MODULE_CINEMA -> CategorySearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                category = filters.selectedValue(FILTER_CINEMA_CATEGORY).ifEmpty { CINEMA_CATEGORIES.first() },
            ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
            else -> BookSearchRequestDto(
                searchText = searchText,
                page = pageIndex,
                pageSize = PAGE_SIZE,
                book = filters.selectedValue(FILTER_BOOK_NAME),
                author = filters.selectedValue(FILTER_AUTHOR),
                genre = filters.selectedValue(FILTER_GENRE),
            ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)
        }

        val response = client.post(
            url = "$API_BASE/user/$module/search",
            headers = headers,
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
        val details = buildList {
            add("Collection: $label")
            description?.takeIf(String::isNotBlank)?.let(::add)
            genre?.takeIf(String::isNotBlank)?.let { add("Genre: $it") }
            category?.takeIf(String::isNotBlank)?.let { add("Category: $it") }
            libraryName?.takeIf(String::isNotBlank)?.let { add("Library: $it") }
            publishedYear?.takeIf(String::isNotBlank)?.let { add("Year: $it") }
            issueNumber?.takeIf(String::isNotBlank)?.let { add("Issue: $it") }
            if (uploadedPageCount > 0) add("Pages: $uploadedPageCount")
        }
        val genres = buildList {
            add(label)
            genre?.takeIf(String::isNotBlank)?.let(::add)
            category?.takeIf(String::isNotBlank)?.let(::add)
        }.distinct()

        return SManga(
            url = "$module:$id",
            title = docName,
            author = authorName?.takeIf(String::isNotBlank),
            description = details.joinToString("\n"),
            genres = genres,
            status = SManga.Status.COMPLETED,
            thumbnailUrl = "$API_BASE/user/$module/thumbnail/$id",
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val moduleIdx = segments.indexOfFirst { it in SUPPORTED_MODULES }
        if (moduleIdx == -1) return null
        val module = segments[moduleIdx]
        val docId = segments.getOrNull(moduleIdx + 1)?.takeIf { it.all(Char::isDigit) } ?: return null
        return fetchDoc(module, docId).toSManga(module)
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
        url = "$API_BASE/user/$module/$docId",
        headers = headers,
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
                imageUrl = "$API_BASE/user/$module/$docId/page/$pageNo",
            )
        }
    }

    override suspend fun fetchFilterData(): JsonElement {
        val books = fetchBookFilterValues("BOOK_NAME")
        val authors = fetchBookFilterValues("AUTHOR")
        val genres = fetchBookFilterValues("GENRE")
        val libraries = client.get(
            url = "$API_BASE/user/xaasipat/library-name-list",
            headers = headers,
            fetch = Fetch.XHR.from("$baseUrl/archive/xaasipat"),
        ).parseAs<List<String>>().distinct().sorted()
        if (books.isEmpty() && authors.isEmpty() && genres.isEmpty() && libraries.isEmpty()) return JsonNull
        return CachedFiltersDto(books = books, authors = authors, genres = genres, libraries = libraries).toJsonElement()
    }

    private suspend fun fetchBookFilterValues(filterType: String): List<String> = client.get(
        url = "$API_BASE/user/book/filters/$filterType",
        headers = headers,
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
        private const val API_BASE = "https://assamarchive.org/api/v1"
        private const val PAGE_SIZE = 20
        private const val PREF_EMAIL = "assam_archive_email"
        private const val PREF_PASSWORD = "assam_archive_password"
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
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_JSON = "{}".toRequestBody(JSON_MEDIA_TYPE)
    }
}
