package eu.kanade.tachiyomi.extension.en.dcuniverseinfinite

import android.util.Base64
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.time.Year
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Source
abstract class DCUniverseInfinite :
    KeiSource(),
    ConfigurableSource {

    private val apiUrl get() = "$baseUrl/api"
    private val apiHost get() = baseUrl.toHttpUrl().host

    private val preferences by getPreferencesLazy()

    private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE

    override fun Headers.Builder.configureHeaders() = set("x-consumer-key", CONSUMER_KEY)

    override fun OkHttpClient.Builder.configureClient() = addCookie {
        sessionToken().takeIf { it.isNotEmpty() }?.let { listOf("session" to it) }.orEmpty()
    }.addInterceptor { chain ->
        var request = chain.request()
        if (request.url.host == apiHost && request.header("Authorization").isNullOrEmpty()) {
            val token = sessionToken()
            if (token.isNotEmpty()) {
                request = request.newBuilder().header("Authorization", "Token $token").build()
            }
        }
        val response = chain.proceed(request)
        if (response.code == 401 || response.code == 403) {
            val path = request.url.encodedPath
            if (request.url.host == apiHost && request.url.pathSegments.any { it == "rights" || it == "download" }) {
                response.close()
                throw IOException("${authErrorMessage()} [HTTP ${response.code} at $path; ${tokenState()}]")
            }
            if (request.url.host == READER_HOST) {
                response.close()
                throw IOException("Image blocked (HTTP ${response.code}). The signed image URL was rejected or expired.")
            }
        }
        response
    }.addInterceptor { decryptPage(it) }

    // Page file layout: 8-byte size, 16-byte IV, then AES/CBC/NoPadding data keyed by
    // SHA-256(bookUuid + pageNumber + jobId + format).
    private fun decryptPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val keyText = request.url.fragment
        val response = chain.proceed(request)
        if (keyText.isNullOrEmpty() || !response.isSuccessful) return response

        // body.source() returns the same stream, so the IV is read right after the size header.
        response.body.source().skip(8)
        return response.aesDecryptWithPrependedIv(keyText.sha256(), ivSize = 16, padding = false, contentType = JPEG_MEDIA_TYPE)
    }

    // Auth

    // Prefer a manually pasted token; otherwise use the HttpOnly session cookie that
    // WebView login stored.
    private fun sessionToken(): String {
        val pasted = preferences.getString(PREF_SESSION_COOKIE, "").orEmpty().trim()
        return pasted.ifEmpty { webViewSessionCookie() }
    }

    // network.client shares this source's cookie jar; using `client` here would recurse,
    // since addCookie evaluates the session while `client` is still being built.
    private fun webViewSessionCookie(): String = network.client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .firstOrNull { it.name == "session" }?.value.orEmpty()

    private fun tokenState(): String {
        val pasted = preferences.getString(PREF_SESSION_COOKIE, "").orEmpty().trim()
        return when {
            pasted.isNotEmpty() -> "using pasted session"
            webViewSessionCookie().isNotEmpty() -> "using WebView session"
            else -> "no session found"
        }
    }

    private fun authErrorMessage(): String = if (sessionToken().isEmpty()) {
        "Not logged in. Tap the WebView button on this source and sign in to " +
            "dcuniverseinfinite.com, then reopen the chapter."
    } else {
        "Your session has expired. Open WebView, sign in again, then reopen the chapter " +
            "(or paste a fresh 'session' cookie value in Settings)."
    }

    // The browser calls set_cookie before every rights check; it turns the auth
    // token into a fresh HttpOnly session cookie.
    private suspend fun refreshSessionCookie() {
        runCatching {
            client.post(
                "$apiUrl/users/set_cookie?trans=en",
                headers,
                Fetch.XHR,
                "".toRequestBody(),
                ensureSuccess = false,
            ).close()
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_SESSION_COOKIE
            title = "Session cookie (optional)"
            summary = "Usually not needed — just log in with the WebView button. " +
                "Only paste a 'session' cookie value here to override WebView login."
            setDefaultValue("")
            dialogTitle = "Session cookie value"
        }.also(screen::addPreference)
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED
            title = "Hide chapters you can't read"
            summary = "Hide issues that need a subscription your account doesn't have. " +
                "Checks each issue, so chapter lists load slower."
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    // Popular

    override suspend fun getPopularManga(page: Int): MangasPage = search(page, null, SORT_RECENTLY_UPDATED, FilterList(), trendingOnly = true)

    // Latest

    override suspend fun getLatestUpdates(page: Int): MangasPage = search(page, null, SORT_RECENTLY_UPDATED, FilterList())

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.selected ?: SORTS[0]
        return search(page, query.ifBlank { null }, sort, filters)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        val index = segments.indexOf("series")
        if (index == -1 || segments.getOrNull(index - 1) != "comics") return null
        val uuid = segments.getOrNull(index + 2) ?: return null
        return fetchSeries(uuid).toSManga(emptyList())
    }

    private suspend fun search(
        page: Int,
        query: String?,
        sort: SortOption,
        filters: FilterList,
        trendingOnly: Boolean = false,
    ): MangasPage {
        val seriesFilters = linkedMapOf<String, JsonElement>()
        filters.filterIsInstance<BrowseFilter>().forEach { filter ->
            filter.selected?.let { seriesFilters[it.key] = JsonPrimitive(it.value) }
        }
        if (trendingOnly) seriesFilters[TRENDING_KEY] = JsonPrimitive(TRENDING_VALUE)
        val from = filters.firstInstanceOrNull<YearFromFilter>()?.selectedYear
        val to = filters.firstInstanceOrNull<YearToFilter>()?.selectedYear
        if (from != null || to != null) {
            seriesFilters["first_released"] = DateRangeDto("range", from?.let { "$it-01-01" }, to?.let { "$it-12-31" }).toJsonElement()
        }
        val body = SearchRequestDto(
            page = page,
            perPage = PER_PAGE,
            documentTypes = listOf(DOC_TYPE),
            q = query?.takeIf { it.isNotBlank() },
            filters = mapOf(DOC_TYPE to seriesFilters),
            sortField = mapOf(DOC_TYPE to sort.field),
            sortDirection = mapOf(DOC_TYPE to sort.direction),
            applyTransform = true,
        )
        val result = client.post(
            "$apiUrl/search_proxy/1/search",
            headers,
            Fetch.XHR,
            body.toJsonRequestBody(),
        ).parseAs<SearchResponseDto>()
        val info = result.pageInfo
        val hasNextPage = (info?.currentPage ?: 1) < (info?.numPages ?: 1)
        return MangasPage(result.items.map { it.toSManga() }, hasNextPage)
    }

    private fun RecordDto.toSManga(): SManga = SManga.create().apply {
        url = uuid
        memo = slugMemo(slug)
        title = this@toSManga.title.orEmpty()
        description = this@toSManga.description
        thumbnail_url = baseAssetUrl?.let { "$it/box.jpg?w=600&auto=format,compress" }
    }

    // Details & chapters

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val seriesUuid = manga.url
        val series = fetchSeries(seriesUuid)
        // Series have separate book lists per type (issues, volumes, omnibus editions).
        val types = series.numBooks.keys.ifEmpty { setOf("issue") }.sortedBy { BOOK_TYPES.indexOf(it).takeIf { i -> i >= 0 } ?: BOOK_TYPES.size }
        val booksByType = if (fetchChapters) {
            types.associateWith { fetchAllBooks(seriesUuid, it) }
        } else {
            // Creator info only exists per book, so details need at least one page of books.
            types.firstOrNull()?.let { mapOf(it to fetchBooksPage(seriesUuid, it, 1).values) }.orEmpty()
        }
        val details = series.toSManga(booksByType.values.flatten())
        val chapterList = if (fetchChapters) booksByType.flatMap { (type, books) -> books.toSChapters(type) } else chapters
        return SMangaUpdate(details, chapterList)
    }

    private suspend fun fetchSeries(uuid: String): SeriesDto = client.get("$apiUrl/comics/1/series/$uuid/?trans=en", headers, Fetch.XHR).parseAs()

    private suspend fun fetchBooksPage(seriesUuid: String, type: String, page: Int): SeriesBooksDto = client.get("$apiUrl/comics/1/series/$seriesUuid/books/$type?page=$page&trans=en", headers, Fetch.XHR).parseAs()

    private suspend fun fetchAllBooks(seriesUuid: String, type: String): List<SeriesBookDto> {
        var result = fetchBooksPage(seriesUuid, type, 1)
        val books = result.values.toMutableList()
        var page = 1
        while (page < result.numPages) {
            page++
            result = fetchBooksPage(seriesUuid, type, page)
            if (result.values.isEmpty()) break
            books.addAll(result.values)
        }
        return books
    }

    private fun SeriesDto.toSManga(books: List<SeriesBookDto>): SManga = SManga.create().apply {
        url = uuid
        memo = slugMemo(slug)
        title = this@toSManga.title
        description = this@toSManga.description
        thumbnail_url = baseAssetUrl?.let { "$it/box.jpg?w=600&auto=format,compress" }
        genre = tags
            .filter { it.categories.none { c -> c.equals("Data Driven", true) } }
            .map { it.name }
            .plus(ageRating?.takeIf { it.isNotBlank() })
            .filterNotNull()
            .joinToString()
        author = books.creatorNames { it.authors }
        artist = books.creatorNames { it.pencillers }
        status = SManga.UNKNOWN
    }

    private suspend fun List<SeriesBookDto>.toSChapters(type: String): List<SChapter> {
        val indexed = mapIndexed { index, book -> book to book.toSChapter(index, type) }
        val visible = if (preferences.getBoolean(PREF_HIDE_LOCKED, false)) {
            refreshSessionCookie()
            indexed.filter { (book, _) -> canRead(book.uuid) }
        } else {
            indexed
        }
        return visible.map { it.second }.reversed()
    }

    private suspend fun canRead(bookUuid: String): Boolean = try {
        val response = fetchRights(bookUuid)
        if (response.code == 200) {
            decodeJwtPayload(response.parseAs<String>()).parseAs<RightsDto>().rights.canRead
        } else {
            response.close()
            false
        }
    } catch (_: Exception) {
        false
    }

    private fun SeriesBookDto.toSChapter(index: Int, type: String): SChapter = SChapter.create().apply {
        url = uuid
        memo = slugMemo(slug)
        name = title ?: issueNumber?.let { "Issue #$it" } ?: "Issue"
        // Collected editions have no issue number; -1 marks the number as unknown.
        chapter_number = if (type == "issue") issueNumber?.toFloatOrNull() ?: (index + 1).toFloat() else -1f
        scanlator = BOOK_TYPE_LABELS[type] ?: type.replaceFirstChar { it.uppercase() }
        date_upload = dateFormat.tryParseDate((publishDate ?: releaseDate)?.take(10), ZoneOffset.UTC)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comics/series/${manga.memo.slug()}/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comics/book/${chapter.memo.slug()}/${chapter.url}/c/reader"

    // Pages

    private suspend fun fetchRights(bookUuid: String): Response = client.get("$apiUrl/5/1/rights/comic/$bookUuid?trans=en", headers, Fetch.XHR, ensureSuccess = false)

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        refreshSessionCookie()
        val uuid = chapter.url
        val response = fetchRights(uuid)
        if (response.code != 200) {
            response.close()
            throw IOException("Rights check failed (HTTP ${response.code}). Check your login in the source's Settings.")
        }
        val jwt = response.parseAs<String>()
        val rights = decodeJwtPayload(jwt).parseAs<RightsDto>()
        if (!rights.rights.canRead) {
            val message = if (rights.userGuid.isNullOrBlank()) {
                "${authErrorMessage()} [server sees you signed out; ${tokenState()}]"
            } else {
                "This issue isn't readable on your account (it likely needs an active subscription)."
            }
            throw IOException(message)
        }

        val pageHeaders = headersBuilder().set("x-auth-jwt", jwt).build()

        // Ask for the HD page list when the issue has one; fall back to SD.
        val qualities = if (rights.rights.hdAvailable) listOf("HD", "SD") else listOf("SD")
        var quality = qualities.first()
        var manifest: DownloadDto? = null
        for (q in qualities) {
            val res = fetchDownload(1, q, pageHeaders)
            if (res.isSuccessful) {
                manifest = res.parseAs<DownloadDto>()
                quality = q
                break
            }
            res.close()
        }
        var current: DownloadDto = manifest ?: throw IOException("Could not load the page list for this issue.")

        // The full page is AES-encrypted; the fragment carries the key material for decryptPage.
        val images = mutableListOf<String>()
        var pageNum = 1
        while (true) {
            current.images.mapNotNullTo(images) { img ->
                img.signedUrl?.let { "$it#${current.uuid}${img.pageNumber}${current.jobId}${current.format}" }
            }
            if (pageNum >= current.numPages) break
            pageNum++
            current = fetchDownload(pageNum, quality, pageHeaders).parseAs<DownloadDto>()
        }
        if (images.isEmpty()) throw IOException("No pages found for this issue.")

        return images.mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    private suspend fun fetchDownload(page: Int, quality: String, headers: Headers): Response = client.get(
        "$apiUrl/comics/1/book/download/?page=$page&quality=$quality&trans=en",
        headers,
        Fetch.XHR,
        ensureSuccess = false,
    )

    // The reader's image host doesn't need the API headers.
    override fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .fetch(Fetch.IMAGE.from("$baseUrl/"))
        .build()

    // Filters

    override val supportsFilterFetching = true

    // The site's /comics page embeds its browse filter config as escaped JSON.
    override suspend fun fetchFilterData(): JsonElement {
        val html = client.get("$baseUrl/comics", headers, Fetch.DOCUMENT).body.string()
        val sections = mutableListOf<BrowseSectionDto>()
        var i = html.indexOf(BROWSE_SECTIONS_KEY)
        while (i != -1) {
            val start = html.indexOf('[', i)
            if (start == -1) break
            var depth = 0
            var end = start
            while (end < html.length) {
                when (html[end]) {
                    '[' -> depth++
                    ']' -> if (--depth == 0) break
                }
                end++
            }
            if (end >= html.length) break
            val raw = html.substring(start, end + 1).replace("\\\"", "\"").replace("\\\\", "\\")
            sections += raw.parseAs<List<BrowseSectionDto>>()
            i = html.indexOf(BROWSE_SECTIONS_KEY, end)
        }
        return sections
            .filter { it.documentType == DOC_TYPE }
            .distinctBy { it.name }
            .map { section ->
                FilterSection(
                    section.name,
                    section.browseFilters.mapNotNull { filter ->
                        // Date ranges have their own year filters.
                        val search = filter.search.singleOrNull()?.takeIf { it.filterType != "range" && it.filterValue.isNotEmpty() }
                        search?.let { FilterOption(filter.name, it.filterKey, it.filterValue) }
                    },
                )
            }
            .filter { it.options.isNotEmpty() }
            .toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        buildList {
            add(SortFilter())
            data?.parseAs<List<FilterSection>>()?.forEach { add(BrowseFilter(it.name, it.options)) }
            add(YearFromFilter())
            add(YearToFilter())
        },
    )

    private class SortOption(val name: String, val field: String, val direction: String)

    private class SortFilter : Filter.Select<String>("Sort by", SORTS.map { it.name }.toTypedArray()) {
        val selected: SortOption get() = SORTS[state]
    }

    private class BrowseFilter(
        name: String,
        private val options: List<FilterOption>,
    ) : Filter.Select<String>(name, (listOf("All") + options.map { it.name }).toTypedArray()) {
        val selected: FilterOption? get() = if (state == 0) null else options[state - 1]
    }

    private open class YearFilter(name: String) : Filter.Select<String>(name, (listOf("Any") + YEARS.map(Int::toString)).toTypedArray()) {
        val selectedYear: Int? get() = if (state == 0) null else YEARS[state - 1]
    }

    private class YearFromFilter : YearFilter("First released from")

    private class YearToFilter : YearFilter("First released to")

    // Helpers

    private fun List<SeriesBookDto>.creatorNames(select: (SeriesBookDto) -> List<CreatorDto>): String? = flatMap(select).mapNotNull { it.name }.distinct().take(5).joinToString().ifEmpty { null }

    // Same "comic" fallback the site links used before when the API returned no slug.
    private fun slugMemo(slug: String?): JsonObject = buildJsonObject { slug?.let { put(MEMO_SLUG, it) } }

    private fun JsonObject.slug(): String = this[MEMO_SLUG]?.stringOrNull ?: "comic"

    private fun decodeJwtPayload(jwt: String): String {
        val payload = jwt.split(".").getOrNull(1)
            ?: throw IOException("Invalid rights token")
        return String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))
    }

    companion object {
        private const val CONSUMER_KEY = "DA59dtVXYLxajktV"
        private const val READER_HOST = "reader.dcuniverseinfinite.com"
        private const val PER_PAGE = 20
        private const val PREF_SESSION_COOKIE = "pref_session_cookie"
        private const val PREF_HIDE_LOCKED = "pref_hide_locked"
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()

        private const val DOC_TYPE = "comicseries"
        private const val MEMO_SLUG = "slug"
        private const val BROWSE_SECTIONS_KEY = "browse_filter_sections"
        private val BOOK_TYPES = listOf("issue", "volume", "omnibus")
        private val BOOK_TYPE_LABELS = mapOf("issue" to "Issues", "volume" to "Volumes", "omnibus" to "Omnibus")
        private const val TRENDING_KEY = "data_driven_tags"
        private const val TRENDING_VALUE = "Trending"

        private val SORT_RECENTLY_UPDATED = SortOption("Recently updated", "last_released", "desc")

        private val SORTS = listOf(
            SortOption("Newest", "first_released", "desc"),
            SORT_RECENTLY_UPDATED,
            SortOption("Oldest", "first_released", "asc"),
            SortOption("Title A-Z", "title", "asc"),
            SortOption("Title Z-A", "title", "desc"),
        )

        private val YEARS = (Year.now().value downTo 1935).toList()
    }
}
