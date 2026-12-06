package eu.kanade.tachiyomi.extension.en.dcuniverseinfinite

import android.util.Base64
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.aesDecryptWithPrependedIv
import keiyoushi.utils.firstInstanceOrNull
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
import java.time.Instant
import java.time.OffsetDateTime
import java.time.Year
import java.time.format.DateTimeFormatter

@Source
abstract class DCUniverseInfinite : KeiSource() {

    private val apiUrl get() = "$baseUrl/api"
    private val apiHost get() = baseUrl.toHttpUrl().host

    private val dateFormat = DateTimeFormatter.ISO_LOCAL_DATE

    override fun Headers.Builder.configureHeaders() = set("x-consumer-key", CONSUMER_KEY)

    override fun OkHttpClient.Builder.configureClient() = addInterceptor { chain ->
        var request = chain.request()
        if (request.url.host == apiHost && request.header("Authorization").isNullOrEmpty()) {
            val token = sessionToken()
            if (token.isNotEmpty()) {
                request = request.newBuilder().header("Authorization", "Token $token").build()
            }
        }
        val response = chain.proceed(request)
        // Only the session and rights calls mean a bad login; a refused HD download must reach getPageList's SD fallback.
        if ((response.code == 401 || response.code == 403) && request.url.host == apiHost && request.url.pathSegments.any { it in AUTH_PATHS }) {
            response.close()
            throw IOException(authErrorMessage())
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

    // The API also wants the WebView login's HttpOnly session cookie as an Authorization token.
    private fun sessionToken(): String = client.cookieJar.loadForRequest(baseUrl.toHttpUrl())
        .firstOrNull { it.name == "session" }?.value.orEmpty()

    private fun authErrorMessage(): String = if (sessionToken().isEmpty()) {
        "Not logged in. Tap the WebView button on this source and sign in to " +
            "dcuniverseinfinite.com, then reopen the chapter."
    } else {
        "Your session has expired. Open WebView, sign in again, then reopen the chapter."
    }

    // The browser calls set_cookie before every rights check; it turns the auth
    // token into a fresh HttpOnly session cookie.
    private suspend fun refreshSessionCookie() {
        if (sessionToken().isEmpty()) return
        client.post("$apiUrl/users/set_cookie?trans=en", headers, Fetch.XHR, "".toRequestBody()).close()
    }

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage = search(page, null, SORT_RECENTLY_UPDATED, FilterList(), trendingOnly = true)

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage = search(page, null, SORT_RECENTLY_UPDATED, FilterList())

    // Search

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val selected = filters.firstInstanceOrNull<SortFilter>()?.selected ?: SORTS[0]
        // Relevance needs search text to rank against; without it, fall back to newest.
        val sort = if (selected.field == null && query.isBlank()) SORT_NEWEST else selected
        return search(page, query.ifBlank { null }, sort, filters)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        // /comics/series/<slug>/<uuid> or /comics/book/<slug>/<uuid>/...; an issue link opens its series.
        val segments = url.pathSegments
        val index = segments.indexOf("comics")
        if (index == -1) return null
        val uuid = segments.getOrNull(index + 3) ?: return null
        val seriesUuid = when (segments.getOrNull(index + 1)) {
            "series" -> uuid
            "book" -> client.get("$apiUrl/comics/1/book/$uuid/?trans=en", headers, Fetch.XHR).parseAs<BookDto>().seriesUuid
            else -> return null
        }
        return fetchSeries(seriesUuid).toSManga(emptyList())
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
            // Without sort fields, search ranks results by relevance.
            sortField = sort.field?.let { mapOf(DOC_TYPE to it) },
            sortDirection = sort.direction?.let { mapOf(DOC_TYPE to it) },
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
        thumbnailUrl = baseAssetUrl?.let { "$it/box.jpg?w=600&auto=format,compress" }
    }

    // Details & chapters

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val seriesUuid = manga.url
        val series = fetchSeries(seriesUuid)
        // Series have separate book lists per type (issues, volumes, omnibus editions); num_books always lists every type.
        val types = series.numBooks.filterValues { it > 0 }.keys.sortedBy { BOOK_TYPES.indexOf(it).takeIf { i -> i >= 0 } ?: BOOK_TYPES.size }
        val booksByType = if (fetchChapters) {
            types.associateWith { fetchAllBooks(seriesUuid, it) }
        } else {
            // Creator info only exists per book, so details need at least one page of books.
            types.firstOrNull()?.let { mapOf(it to fetchBooksPage(seriesUuid, it, 1).values) }.orEmpty()
        }
        val details = series.toSManga(booksByType.values.flatten())
        // Collected editions go above the issues; at the bottom the reader treats them as the oldest books, so Resume opened them first.
        val chapterList = if (fetchChapters) {
            val userTier = fetchUserTier()
            types.reversed().flatMap { booksByType.getValue(it).toSChapters(it, series.title, userTier) }
        } else {
            chapters
        }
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
        thumbnailUrl = baseAssetUrl?.let { "$it/box.jpg?w=600&auto=format,compress" }
        genre = tags.orEmpty()
            .filter { it.categories.orEmpty().none { c -> c.equals("Data Driven", true) } }
            .map { it.name }
            .plus(ageRating?.takeIf { it.isNotBlank() })
            // DC GO! comics are tagged "Vertical"; "Long Strip" lets apps pick the long-strip reader for them.
            .plus("Long Strip".takeIf { tags.orEmpty().any { it.name == "Vertical" } })
            .filterNotNull()
            .joinToString()
        author = books.creatorNames { it.authors }
        artist = books.creatorNames { it.pencillers }
        status = SManga.Status.UNKNOWN
    }

    private fun List<SeriesBookDto>.toSChapters(type: String, seriesTitle: String, userTier: Tier?): List<SChapter> {
        val chapters = map { it.toSChapter(type, seriesTitle, userTier) }
        if (type != "issue") return chapters.reversed()
        // The API doesn't return issues in number order, so sort the numbered run by number. Specials
        // (annuals, one-shots) have their own #1, so they go after the last issue released before them.
        val (numbered, specials) = chapters.partition { it.chapterNumber >= 0 }
        val ordered = numbered.sortedBy { it.chapterNumber }.toMutableList()
        specials.sortedBy { it.dateUpload }.forEach { special ->
            ordered.add(ordered.indexOfLast { it.dateUpload <= special.dateUpload } + 1, special)
        }
        return ordered.reversed()
    }

    private fun SeriesBookDto.toSChapter(type: String, seriesTitle: String, userTier: Tier?): SChapter = SChapter.create().apply {
        url = uuid
        memo = slugMemo(slug)
        name = title ?: issueNumber?.let { "Issue #$it" } ?: "Issue"
        // Main-run issues are titled "<series> #5"; specials ("<series> 2025 Annual #1", "<series>: Ark M #1")
        // and collected editions get -2: unknown, and the app shouldn't parse one from the name ("2025" in
        // "2025 Annual #1" showed as a 2011-chapter gap).
        val isMainIssue = type == "issue" && title?.removePrefix(seriesTitle)?.trimStart()?.startsWith("#") != false
        chapterNumber = issueNumber?.takeIf { isMainIssue }?.let { ISSUE_NUMBER_REGEX.find(it)?.value?.toFloat() } ?: -2f
        val typeLabel = BOOK_TYPE_LABELS[type] ?: type.replaceFirstChar { it.uppercase() }
        scanlator = typeLabel
        // Lock books that need a higher tier than the account has; logged out, every book needs at least a free account.
        if (userTier == null || requiredTier() > userTier) name = "🔒 $name"
        // The print date is what the website shows; publish_date is when the book went up on the service and jumps on re-uploads.
        // Calendar dates: parsing them in the device's zone keeps them from showing a day early.
        dateUpload = dateFormat.tryParseDate((printRelease ?: publishDate ?: releaseDate)?.take(10))
    }

    // program_schedule lists who can read a book and when: "registered" lets in any free account;
    // a window limited to a plan (e.g. "ultra") is Ultra early access until the standard window opens.
    private fun SeriesBookDto.requiredTier(): Tier {
        if (!exclusiveToPlans.isNullOrEmpty()) return Tier.ULTRA
        val now = Instant.now()
        val open = programSchedule.orEmpty().filter { it.isOpen(now) }
        return when {
            open.any { window -> window.type.any { it == "registered" || it == "anonymous" } } -> Tier.FREE
            open.isNotEmpty() && open.all { it.plan.isNotEmpty() } -> Tier.ULTRA
            else -> Tier.STANDARD
        }
    }

    // The app reads the account's plan from these claims; logged out, plan is null and user_type "anonymous".
    private suspend fun fetchUserTier(): Tier? {
        val premium = client.get("$apiUrl/claims", headers, Fetch.XHR).parseAs<ClaimsDto>().data.premium
        val plan = premium.plan?.lowercase()
        return when {
            plan == null -> if (premium.userType == "anonymous") null else Tier.FREE
            "ultra" in plan -> Tier.ULTRA
            plan == "free" -> Tier.FREE
            else -> Tier.STANDARD
        }
    }

    private fun ScheduleDto.isOpen(now: Instant): Boolean = startTime?.let { OffsetDateTime.parse(it).toInstant() <= now } != false &&
        endTime?.let { OffsetDateTime.parse(it).toInstant() > now } != false

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comics/series/${manga.memo.slug()}/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comics/book/${chapter.memo.slug()}/${chapter.url}/c/reader"

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        refreshSessionCookie()
        val jwt = client.get("$apiUrl/5/1/rights/comic/${chapter.url}?trans=en", headers, Fetch.XHR).parseAs<String>()
        val rights = decodeJwtPayload(jwt).parseAs<RightsDto>()
        if (!rights.rights.canRead) {
            val message = if (rights.userGuid.isNullOrBlank()) {
                authErrorMessage()
            } else {
                "This issue isn't readable on your account (it likely needs an active subscription)."
            }
            throw IOException(message)
        }

        val pageHeaders = headersBuilder().set("x-auth-jwt", jwt).build()

        // Ask for the HD page list when the issue has one; fall back to SD.
        val hd = if (rights.rights.hdAvailable == true) fetchDownload(1, "HD", pageHeaders, ensureSuccess = false) else null
        if (hd != null && !hd.isSuccessful) hd.close()
        val hdPage = hd?.takeIf { it.isSuccessful }
        val quality = if (hdPage != null) "HD" else "SD"
        var current = (hdPage ?: fetchDownload(1, quality, pageHeaders)).parseAs<DownloadDto>()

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

        return images.mapIndexed { i, url -> Page(i, imageUrl = url) }
    }

    private suspend fun fetchDownload(page: Int, quality: String, headers: Headers, ensureSuccess: Boolean = true): Response = client.get(
        "$apiUrl/comics/1/book/download/?page=$page&quality=$quality&trans=en",
        headers,
        Fetch.XHR,
        ensureSuccess = ensureSuccess,
    )

    // The reader's image host doesn't need the API headers.
    override fun getImageRequest(page: Page): Request = Request.Builder()
        .url(page.imageUrl!!)
        .fetch(Fetch.IMAGE.from("$baseUrl/"))
        .build()

    // Filters

    override val supportsFilterFetching = true

    // Same browse config the app's Comics tab loads.
    override suspend fun fetchFilterData(): JsonElement {
        val browse = client.get("$apiUrl/5/2/homepage/browsecomics_v3?trans=en", headers, Fetch.XHR).parseAs<BrowseResponseDto>()
        return browse.collectionItems.first().item.metadata.filterSets.values
            .flatMap { it.browseFilterSections }
            .filter { it.documentType == DOC_TYPE }
            .distinctBy { it.name }
            .map { section ->
                FilterSection(
                    section.name,
                    section.browseFilters.mapNotNull { filter ->
                        // Date ranges have their own year filters.
                        val search = filter.search.singleOrNull()?.takeIf { it.filterType != "range" }
                        search?.filterValue?.takeIf { it.isNotEmpty() }?.let { FilterOption(filter.name, search.filterKey, it) }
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

    private enum class Tier { FREE, STANDARD, ULTRA }

    private class SortOption(val name: String, val field: String?, val direction: String?)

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

    private fun decodeJwtPayload(jwt: String): String = String(Base64.decode(jwt.split(".")[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))

    companion object {
        private const val CONSUMER_KEY = "DA59dtVXYLxajktV"
        private const val PER_PAGE = 20
        private val AUTH_PATHS = setOf("rights", "set_cookie")
        private val JPEG_MEDIA_TYPE = "image/jpeg".toMediaType()

        private const val DOC_TYPE = "comicseries"
        private const val MEMO_SLUG = "slug"
        private val ISSUE_NUMBER_REGEX = Regex("""\d+(\.\d+)?""")
        private val BOOK_TYPES = listOf("issue", "volume", "omnibus")
        private val BOOK_TYPE_LABELS = mapOf("issue" to "Issues", "volume" to "Volumes", "omnibus" to "Omnibus")
        private const val TRENDING_KEY = "data_driven_tags"
        private const val TRENDING_VALUE = "Trending"

        private val SORT_RECENTLY_UPDATED = SortOption("Recently updated", "last_released", "desc")

        private val SORT_NEWEST = SortOption("Newest", "first_released", "desc")

        private val SORTS = listOf(
            SortOption("Relevance", null, null),
            SORT_NEWEST,
            SORT_RECENTLY_UPDATED,
            SortOption("Oldest", "first_released", "asc"),
            SortOption("Title A-Z", "title", "asc"),
            SortOption("Title Z-A", "title", "desc"),
        )

        private val YEARS = (Year.now().value downTo 1935).toList()
    }
}
