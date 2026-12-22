package eu.kanade.tachiyomi.extension.id.holotoon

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.util.Base64
import java.util.Calendar

@Source
abstract class Holotoon : KeiSource() {
    // Client hint Chrome sends with its User-Agent, required on /read/
    override fun Headers.Builder.configureHeaders() = apply {
        CHROME_VERSION_REGEX.find(get("User-Agent").orEmpty())?.let {
            val version = it.groupValues[1]
            set("Sec-CH-UA", "\"Chromium\";v=\"$version\", \"Google Chrome\";v=\"$version\", \"Not.A/Brand\";v=\"99\"")
        }
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::passAgeGate)
        .addInterceptor(::passReaderGuard)

    // Adult titles redirect to an age form, its consent cookie is signed so the form has to be posted
    private fun passAgeGate(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (response.request.url.encodedPath != "/age-gate") return response
        response.close()

        val consent = FormBody.Builder().add("redirect", request.url.encodedPath).build()
        return chain.proceed(
            request.newBuilder()
                .url("$baseUrl/api/age-consent")
                .post(consent)
                .fetch(Fetch.DOCUMENT.from(response.request.url))
                .build(),
        )
    }

    // Guards passed so far, so requests that hit the guard together pass it once
    @Volatile
    private var guardsPassed = 0

    // Comic and chapter pages answer with a proof of work page until the guard is passed
    private fun passReaderGuard(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val passedBefore = guardsPassed
        val response = chain.proceed(request)
        if (request.url.host != baseUrl.toHttpUrl().host || GUARD_PATH !in response.peekBody(PEEK_SIZE).string()) return response
        response.close()

        synchronized(this) {
            if (guardsPassed == passedBefore) {
                releaseGuard(chain, request)
                guardsPassed++
            }
        }
        return chain.proceed(request)
    }

    private fun releaseGuard(chain: Interceptor.Chain, request: Request) {
        val release = request.newBuilder().url("$baseUrl$GUARD_PATH").fetch(Fetch.XHR.from(request.url))
        val guard = chain.proceed(release.get().build()).use {
            if (it.code == 429) throw IOException("Terlalu banyak permintaan, coba lagi nanti")
            it.parseAs<ChallengeDto>()
        }
        val challenge = guard.challenge
        val answer = GuardRelease(challenge, solveChallenge(challenge.seed, challenge.difficulty), guard.puzzle.solve())
        chain.proceed(release.post(answer.toJsonRequestBody()).build()).use {
            if (!it.isSuccessful) throw IOException("Verifikasi browser gagal, coba lagi")
        }
    }

    private fun solveChallenge(seed: String, difficulty: Int): String = generateSequence(0L) { it + 1 }
        .first { nonce -> "$seed$nonce".sha256().leadingZeroBits() >= difficulty }
        .toString()

    private fun ByteArray.leadingZeroBits(): Int {
        val index = indexOfFirst { it != 0.toByte() }
        if (index == -1) return size * 8
        return index * 8 + Integer.numberOfLeadingZeros(this[index].toInt() and 0xFF) - 24
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getBrowsePage(page = page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getBrowsePage(page = page, sort = "latest")

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val sort = filters.filterIsInstance<SortFilter>().firstOrNull()?.value ?: "latest"
        val type = filters.filterIsInstance<TypeFilter>().firstOrNull()?.value.orEmpty()
        val status = filters.filterIsInstance<StatusFilter>().firstOrNull()?.value.orEmpty()
        val genre = filters.filterIsInstance<GenreFilter>().firstOrNull()?.value.orEmpty()

        return getBrowsePage(
            page = page,
            sort = sort,
            query = query,
            type = type,
            status = status,
            genre = genre,
        )
    }

    private suspend fun getBrowsePage(
        page: Int,
        sort: String,
        query: String = "",
        type: String = "",
        status: String = "",
        genre: String = "",
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("browse")
            addQueryParameter("sort", sort)
            addQueryParameter("media", "comic")
            if (query.isNotBlank()) addQueryParameter("q", query)
            if (type.isNotBlank()) addQueryParameter("type", type)
            if (status.isNotBlank()) addQueryParameter("status", status)
            if (genre.isNotBlank()) addQueryParameter("genre", genre)
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return parseMangasPage(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    private fun parseMangasPage(document: Document, page: Int): MangasPage {
        val seen = hashSetOf<String>()

        // Hidden decoy grids with fake slugs sit outside the real grid view
        val mangas = document.select("#browse-grid-view a[href^='/comic/']").mapNotNull { card ->
            val pathSegments = baseUrl.toHttpUrl().resolve(card.attr("href"))?.pathSegments.orEmpty()
            if (pathSegments.getOrNull(0) != "comic" || pathSegments.getOrNull(1).isNullOrBlank()) {
                return@mapNotNull null
            }
            val path = "/" + pathSegments.filter(String::isNotBlank).joinToString("/")
            val title = card.selectFirst("h3")?.text()?.trim().orEmpty()
            if (title.isBlank() || !seen.add(path)) return@mapNotNull null

            SManga.create().apply {
                this.title = title
                setUrlWithoutDomain(path)
                thumbnailUrl = card.selectFirst("img")
                    ?.let { it.absUrl("data-src").ifBlank { it.absUrl("src") } }
                    ?.takeIf(String::isNotBlank)
            }
        }

        val hasNextPage = document.select("a[href*='page=']")
            .any { it.attr("href").contains("page=${page + 1}") }

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val path = normalizeMangaPath(manga.url)
        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = parseDetails(document, path),
            chapters = parseChapters(document),
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl${normalizeMangaPath(manga.url)}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl${normalizeChapterPath(chapter.url)}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val path = normalizeMangaPath(url.encodedPath)
        if (!path.startsWith("/comic/")) return null
        return parseDetails(client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup(), path)
    }

    private fun parseDetails(document: Document, path: String): SManga {
        val titleElement = document.selectFirst("h1")
        val title = titleElement?.text()?.trim().orEmpty()
        val detailsRoot = findDetailsRoot(titleElement)
        val metadata = detailsRoot?.text().orEmpty()

        val synopsis = document.selectFirst("[data-synopsis-id-cls]")
            ?.let { document.getElementById(it.attr("data-synopsis-id-cls")) }
        val description = MarkdownDescription.Builder()
            .description(synopsis?.attr("data-sr")?.ifEmpty { null }?.let { String(Base64.getDecoder().decode(it)) })
            .description(synopsis?.takeUnless { it.hasAttr("data-sr") }, keepNewlines = true)
            .field("Judul alternatif", document.selectFirst("p:has(> span:containsOwn(Judul alternatif))")?.ownText())
            .build()

        val genreElements = detailsRoot?.select("a[href*='genre=']").orEmpty()

        return SManga.create().apply {
            setUrlWithoutDomain(path)
            this.title = title
            author = AUTHOR_REGEX.find(metadata)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)
            artist = ARTIST_REGEX.find(metadata)?.groupValues?.getOrNull(1)?.trim()?.takeIf(String::isNotBlank)
            genres = genreElements.map { it.text() }.filter(String::isNotBlank).distinct()
            this.description = description
            status = parseStatus(detailsRoot ?: document)
            thumbnailUrl = document.select("img")
                .firstOrNull { it.attr("alt").trim().equals(title, ignoreCase = true) }
                ?.absUrl("src")
                ?.takeIf(String::isNotBlank)
        }
    }

    private fun findDetailsRoot(titleElement: Element?): Element? {
        var element = titleElement?.parent()
        repeat(6) {
            if (element == null) return null
            if (element!!.select("a[href*='genre=']").isNotEmpty()) return element
            element = element!!.parent()
        }
        return titleElement?.parent()
    }

    private fun parseStatus(root: Element): SManga.Status {
        val value = root.select("span")
            .asSequence()
            .map { it.text().trim().lowercase() }
            .firstOrNull { it in STATUS_VALUES }

        return when (value) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "hiatus" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.CANCELLED
            else -> SManga.Status.UNKNOWN
        }
    }

    // Row class and number attribute are randomized per response and named on this element, decoy rows use neither
    private fun parseChapters(document: Document): List<SChapter> {
        val rowNames = document.selectFirst("[data-chapter-row-cls]")!!
        val numberAttr = rowNames.attr("data-row-search-attr")

        // A fake newest chapter with a dead link hides in an inert template
        return document.getElementsByClass(rowNames.attr("data-chapter-row-cls"))
            .filter { it.closest("template") == null }
            .map { row ->
                SChapter(
                    url = getUrlWithoutDomain(row.absUrl("href")),
                    name = row.child(0).select("span").map { it.text().removePrefix("—").trim() }
                        .filter(String::isNotBlank)
                        .joinToString(" - "),
                    chapterNumber = CHAPTER_NUMBER_REGEX.find(row.attr(numberAttr))?.value?.toFloatOrNull() ?: -1f,
                    dateUpload = parseRelativeDate(row.select("span").last()?.text()),
                )
            }
    }

    private var passToken: String? = null

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val chapterId = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("[data-page-wrap]")!!
            .closest("[data-chapter-id]")!!
            .attr("data-chapter-id")
        val fetch = Fetch.XHR.from(chapterUrl)
        suspend fun pageTokens(body: PageTokensRequest) = client.post("$baseUrl/api/reader/page-tokens", fetch, body.toJsonRequestBody())
            .parseAs<PageTokensDto>()

        var response = pageTokens(PageTokensRequest(chapterId, passToken = passToken))
        response.challenge?.let { challenge ->
            response = pageTokens(
                PageTokensRequest(
                    chapterId = chapterId,
                    challenge = challenge,
                    nonce = solveChallenge(challenge.seed, challenge.difficulty),
                    proof = response.puzzle!!.solve(),
                ),
            )
        }
        response.passToken?.let { passToken = it }

        return response.pageTokens!!.toSortedMap().values.mapIndexed { index, token ->
            Page(index, imageUrl = token.url)
        }
    }

    private fun normalizeMangaPath(url: String): String {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: url.substringBefore('?').substringBefore('#')
        val withLeadingSlash = if (path.startsWith('/')) path else "/$path"
        return when {
            withLeadingSlash.startsWith("/komik/") -> withLeadingSlash.replaceFirst("/komik/", "/comic/")
            else -> withLeadingSlash
        }.trimEnd('/')
    }

    private fun normalizeChapterPath(url: String): String {
        val path = url.toHttpUrlOrNull()?.encodedPath ?: url.substringBefore('?').substringBefore('#')
        val withLeadingSlash = if (path.startsWith('/')) path else "/$path"
        if (!withLeadingSlash.startsWith("/komik/")) return withLeadingSlash.trimEnd('/')

        val parts = withLeadingSlash.trim('/').split('/')
        return if (parts.size >= 3) {
            "/read/${parts[1]}/${parts.drop(2).joinToString("/")}".trimEnd('/')
        } else {
            withLeadingSlash.trimEnd('/')
        }
    }

    private fun parseRelativeDate(text: String?): Long {
        if (text.isNullOrBlank()) return 0L
        val normalized = text.trim().lowercase()
        if (normalized == "baru saja" || normalized == "just now") return System.currentTimeMillis()

        val amount = NUMBER_REGEX.find(normalized)?.value?.toIntOrNull() ?: return 0L
        val calendar = Calendar.getInstance()

        when {
            "detik" in normalized || "second" in normalized -> calendar.add(Calendar.SECOND, -amount)
            "menit" in normalized || "minute" in normalized -> calendar.add(Calendar.MINUTE, -amount)
            "jam" in normalized || "hour" in normalized -> calendar.add(Calendar.HOUR, -amount)
            "hari" in normalized || "day" in normalized -> calendar.add(Calendar.DAY_OF_MONTH, -amount)
            "minggu" in normalized || "week" in normalized -> calendar.add(Calendar.WEEK_OF_YEAR, -amount)
            "bulan" in normalized || "month" in normalized -> calendar.add(Calendar.MONTH, -amount)
            "tahun" in normalized || "year" in normalized -> calendar.add(Calendar.YEAR, -amount)
            else -> return 0L
        }

        return calendar.timeInMillis
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        return document.select("select[name=genre] option").mapNotNull { option ->
            val value = option.attr("value").trim()
            val name = option.text().trim()
            if (value.isBlank() || name.isBlank()) return@mapNotNull null
            name to value
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>().orEmpty()

        return FilterList(
            buildList {
                add(SortFilter())
                add(TypeFilter())
                add(StatusFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    companion object {
        private val AUTHOR_REGEX = Regex("Author:\\s*(.*?)\\s+Artist:", RegexOption.IGNORE_CASE)
        private val ARTIST_REGEX = Regex("Artist:\\s*(.*?)\\s+(?:Year:|Views:|Uploaded by:)", RegexOption.IGNORE_CASE)
        private val CHAPTER_NUMBER_REGEX = Regex("\\d+(?:\\.\\d+)?")
        private val NUMBER_REGEX = Regex("\\d+")
        private val CHROME_VERSION_REGEX = Regex("""Chrome/(\d+)""")
        private val STATUS_VALUES = setOf("ongoing", "completed", "hiatus", "dropped")
        private const val GUARD_PATH = "/api/reader-guard/release"
        private const val PEEK_SIZE = 4096L
    }
}
