@file:Suppress("ktlint:standard:package-name")

package eu.kanade.tachiyomi.extension.`as`.duassamarchive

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException

@Source
abstract class DuAssamArchive :
    KeiSource(),
    ConfigurableSource {

    override val supportsLatest = false

    override val supportsFilterFetching = true

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val email get() = preferences.getString(PREF_EMAIL, "").orEmpty().trim()
    private val password get() = preferences.getString(PREF_PASSWORD, "").orEmpty()

    private val loginLock = Any()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::authIntercept)

    private fun authIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.encodedPath.contains("/auth/login")) {
            return chain.proceed(request)
        }

        val response = chain.proceed(request)
        val redirectedToLogin = response.request.url.encodedPath.contains("/auth/login")
        if (!redirectedToLogin) return response

        if (email.isBlank() || password.isBlank()) {
            response.close()
            throw IOException("Login required. Sign in via WebView or set Email & Password in extension settings.")
        }

        response.close()
        login(chain)
        val retry = chain.proceed(request)
        if (retry.request.url.encodedPath.contains("/auth/login")) {
            retry.close()
            throw IOException("Login failed. Check your Email & Password in extension settings or sign in via WebView.")
        }
        return retry
    }

    private fun login(chain: Interceptor.Chain) {
        synchronized(loginLock) {
            val form = FormBody.Builder()
                .add("username", email)
                .add("password", password)
                .build()
            val req = Request.Builder()
                .url("$baseUrl/auth/login")
                .headers(headers)
                .post(form)
                .build()
            chain.proceed(req).close()
        }
    }

    override fun getHomeUrl(): String = "$baseUrl/auth/login"

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_EMAIL
            title = "Email"
            summary = "Optional: account email for automatic login (leave blank to use WebView login)"
            setDefaultValue("")
            dialogTitle = title
            dialogMessage = "Enter your DU Assam Archive email address."
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            }
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password"
            summary = "Optional: account password for automatic login"
            setDefaultValue("")
            dialogTitle = title
            dialogMessage = "Enter your DU Assam Archive password."
            setOnBindEditTextListener { editText ->
                editText.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val collection = filters.firstInstanceOrNull<CollectionFilter>()?.selectedValue ?: "all"
        val groups = filters.filterIsInstance<ArchiveFilterGroup>()
        val bookFilters = groups.filter { it.docType == TYPE_BOOK }.toFilterInputs()
        val msFilters = groups.filter { it.docType == TYPE_MANUSCRIPT }.toFilterInputs()

        val searchText = query.trim()
        val pageIndex = page - 1

        return when (collection) {
            TYPE_BOOK -> fetchCollection(TYPE_BOOK, searchText, bookFilters, pageIndex)
            TYPE_MANUSCRIPT -> fetchCollection(TYPE_MANUSCRIPT, searchText, msFilters, pageIndex)
            else -> {
                val hasBookFilters = bookFilters.isNotEmpty()
                val hasMsFilters = msFilters.isNotEmpty()
                val books = if (!hasMsFilters || hasBookFilters) {
                    fetchCollection(TYPE_BOOK, searchText, bookFilters, pageIndex)
                } else {
                    MangasPage(emptyList(), hasNextPage = false)
                }
                val manuscripts = if (!hasBookFilters || hasMsFilters) {
                    fetchCollection(TYPE_MANUSCRIPT, searchText, msFilters, pageIndex)
                } else {
                    MangasPage(emptyList(), hasNextPage = false)
                }
                MangasPage(
                    mangas = books.mangas + manuscripts.mangas,
                    hasNextPage = books.hasNextPage || manuscripts.hasNextPage,
                )
            }
        }
    }

    private fun List<ArchiveFilterGroup>.toFilterInputs(): List<FilterInputDto> = flatMap { group ->
        group.state.filter { it.state }.map { cb ->
            FilterInputDto(filterName = group.filterName, filterValue = cb.name)
        }
    }

    private suspend fun fetchCollection(
        docType: String,
        searchText: String,
        filterInputs: List<FilterInputDto>,
        pageIndex: Int,
    ): MangasPage {
        val body = FetchRecordsRequestDto(
            searchText = searchText,
            filterList = filterInputs,
            page = pageIndex,
        ).toJsonString().toRequestBody(JSON_MEDIA_TYPE)

        val response = client.post(
            url = "$baseUrl/user/$docType/fetch-records",
            headers = headers,
            body = body,
            fetch = Fetch.XHR.from("$baseUrl/user/$docType"),
        ).parseAs<FetchRecordsResponseDto>()

        val mangas = response.data.map { it.toSManga(docType) }
        val loaded = (response.page + 1) * response.pageSize
        return MangasPage(mangas, hasNextPage = loaded < response.recordsFiltered)
    }

    private fun ArchiveDocDto.toSManga(docType: String): SManga {
        val authorValue = (writer ?: authorName)?.takeIf(String::isNotBlank)
        val details = buildList {
            add("Collection: ${if (docType == TYPE_BOOK) "Book" else "Manuscript"}")
            language?.takeIf(String::isNotBlank)?.let { add("Language: $it") }
            genre?.takeIf(String::isNotBlank)?.let { add("Genre: $it") }
            material?.takeIf(String::isNotBlank)?.let { add("Material: $it") }
            script?.takeIf(String::isNotBlank)?.let { add("Script: $it") }
        }
        val genres = buildList {
            add(if (docType == TYPE_BOOK) "Book" else "Manuscript")
            genre?.takeIf(String::isNotBlank)?.let(::add)
            material?.takeIf(String::isNotBlank)?.let(::add)
            script?.takeIf(String::isNotBlank)?.let(::add)
        }.distinct()

        return SManga(
            url = "$docType:$id",
            title = docName,
            author = authorValue,
            description = details.joinToString("\n"),
            genres = genres,
            status = SManga.Status.COMPLETED,
            thumbnailUrl = "$baseUrl/user/$docType/cover-img?docId=$id",
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val path = url.encodedPath
        val docType = when {
            path.contains("/user/book/") -> TYPE_BOOK
            path.contains("/user/manuscript/") -> TYPE_MANUSCRIPT
            else -> return null
        }
        val docId = url.queryParameter("docId") ?: return null
        return SManga(
            url = "$docType:$docId",
            title = "${if (docType == TYPE_BOOK) "Book" else "Manuscript"} #$docId",
            thumbnailUrl = "$baseUrl/user/$docType/cover-img?docId=$docId",
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val (docType, docId) = parseMangaKey(manga.url)
        val totalPages = if (fetchDetails || fetchChapters) {
            fetchTotalPages(docType, docId)
        } else {
            0
        }

        return SMangaUpdate(
            manga = { manga },
            chapters = {
                if (!fetchChapters) {
                    chapters
                } else {
                    val label = if (totalPages > 0) "Read ($totalPages pages)" else "Read Document"
                    listOf(
                        SChapter(
                            url = manga.url,
                            name = label,
                            number = 1.0,
                        ),
                    )
                }
            },
        )
    }

    override fun getMangaUrl(manga: SManga): String {
        val (docType, docId) = parseMangaKey(manga.url)
        return "$baseUrl/user/$docType/reader?docId=$docId&pageNo=1"
    }

    override fun getChapterUrl(chapter: SChapter): String {
        val (docType, docId) = parseMangaKey(chapter.url)
        return "$baseUrl/user/$docType/reader?docId=$docId&pageNo=1"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (docType, docId) = parseMangaKey(chapter.url)
        val totalPages = fetchTotalPages(docType, docId)
        if (totalPages <= 0) {
            throw IOException("Could not determine page count for $docType #$docId.")
        }
        return (1..totalPages).map { pageNo ->
            Page(
                index = pageNo - 1,
                imageUrl = "$baseUrl/user/$docType/reader/page?docId=$docId&pageNo=$pageNo",
            )
        }
    }

    private suspend fun fetchTotalPages(docType: String, docId: String): Int {
        val html = client.get("$baseUrl/user/$docType/reader?docId=$docId&pageNo=1", headers, Fetch.DOCUMENT)
            .body.string()
        return TOTAL_PAGES_REGEX.find(html)?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    override suspend fun fetchFilterData(): JsonElement {
        val bookFilters = fetchPageFilterList(TYPE_BOOK)
        val msFilters = fetchPageFilterList(TYPE_MANUSCRIPT)
        if (bookFilters.isEmpty() && msFilters.isEmpty()) return JsonNull
        return CachedFiltersDto(book = bookFilters, manuscript = msFilters).toJsonElement()
    }

    private suspend fun fetchPageFilterList(docType: String): List<RawFilterGroupDto> {
        val html = client.get("$baseUrl/user/$docType", headers, Fetch.DOCUMENT).body.string()
        val match = FILTER_LIST_REGEX.find(html)?.groupValues?.get(1) ?: return emptyList()
        return match.parseAs<List<RawFilterGroupDto>>()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val cached = data?.parseAs<CachedFiltersDto>()
        val filters = buildList<Filter<*>> {
            add(CollectionFilter())
            cached?.book.orEmpty().forEach { group ->
                val label = "Book ${group.filterName.replaceFirstChar(Char::uppercase)}"
                add(ArchiveFilterGroup(label, group.filterName, TYPE_BOOK, group.filterValues))
            }
            cached?.manuscript.orEmpty().forEach { group ->
                val label = "Manuscript ${group.filterName.replaceFirstChar(Char::uppercase)}"
                add(ArchiveFilterGroup(label, group.filterName, TYPE_MANUSCRIPT, group.filterValues))
            }
        }
        return FilterList(filters)
    }

    private fun parseMangaKey(key: String): Pair<String, String> {
        val parts = key.split(":", limit = 2)
        if (parts.size != 2) throw IOException("Invalid document key: $key")
        return parts[0] to parts[1]
    }

    companion object {
        private const val TYPE_BOOK = "book"
        private const val TYPE_MANUSCRIPT = "manuscript"
        private const val PREF_EMAIL = "du_archive_email"
        private const val PREF_PASSWORD = "du_archive_password"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
        private val TOTAL_PAGES_REGEX = Regex("""const\s+totalPages\s*=\s*(\d+)""")
        private val FILTER_LIST_REGEX = Regex("""const\s+filterList\s*=\s*(\[.*?]);""", RegexOption.DOT_MATCHES_ALL)
    }
}
