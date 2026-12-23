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
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.selectLast
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.util.Base64
import java.util.Calendar
import kotlin.time.Duration.Companion.minutes

@Source
abstract class Holotoon : KeiSource() {
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::passAgeGate)
        .addInterceptor(::passReaderGuard)
        .addInterceptor(::passVisitorCheck)
        .callTimeout(5.minutes)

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

    private val readerGuard = SiteCheck()

    private fun passReaderGuard(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val passedBefore = readerGuard.timesPassed
        val response = chain.proceed(request)
        if (request.url.host != baseUrl.toHttpUrl().host || GUARD_PATH !in response.peekBody(PEEK_SIZE).string()) return response
        response.close()

        readerGuard.pass(chain.call(), passedBefore) {
            val release = request.newBuilder().url("$baseUrl$GUARD_PATH").fetch(Fetch.XHR.from(request.url))
            val challenge = chain.proceed(release.get().build()).use {
                if (it.code == 429) throw IOException("Terlalu banyak permintaan, coba lagi nanti")
                it.parseAs<ChallengeDto>()
            }
            val answer = challenge.solve(request.url.toString())
            chain.proceed(release.post(answer.toJsonRequestBody()).build()).use {
                if (!it.isSuccessful) throw IOException("Verifikasi browser gagal, coba lagi")
            }
        }
        return chain.proceed(request)
    }

    private val visitorCheck = SiteCheck()

    private fun passVisitorCheck(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val passedBefore = visitorCheck.timesPassed
        val response = chain.proceed(request)
        val checkUrl = response.request.url
        if (checkUrl.encodedPath != "/verify-visitor") return response
        val siteKey = response.asJsoup().selectFirst("#visitor-gate-root")!!.attr("data-site-key")

        visitorCheck.pass(chain.call(), passedBefore) {
            val token = getTurnstileToken(checkUrl.toString(), siteKey, action = "visitor-gate")
            val verification = request.newBuilder()
                .url("$baseUrl/api/visitor-verification")
                .post(VisitorVerification(token, request.url.encodedPath).toJsonRequestBody())
                .fetch(Fetch.XHR.from(checkUrl))
                .build()
            chain.proceed(verification).use {
                if (!it.isSuccessful) throw IOException("Verifikasi kunjungan gagal, coba lagi")
                it.parseAs<VisitorVerificationDto>().readerPass?.let { pass -> readerPass = pass }
            }
        }
        return chain.proceed(request)
    }

    private var readerPass: String?
        get() = preferences.getString(READER_PASS_PREF, null)
        set(value) = preferences.edit().putString(READER_PASS_PREF, value).apply()

    private suspend fun ChallengeDto.solve(url: String, chapterId: String? = null) = ChallengeAnswer(
        challenge = challenge,
        nonce = proofOfWork(challenge.seed, challenge.difficulty),
        proof = readPuzzle(puzzle, baseUrl),
        turnstile = turnstile?.let { getTurnstileToken(url, it.siteKey, action = it.action, cData = challenge.id) },
        chapterId = chapterId,
        // Sent in place of the Turnstile token
        readerPass = readerPass.takeIf { turnstile == null },
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = getBrowsePage(page, "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = getBrowsePage(page, "latest")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getBrowsePage(page, "latest", query, filters)

    private suspend fun getBrowsePage(page: Int, sort: String, query: String = "", filters: FilterList = FilterList()): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            addQueryParameter("sort", sort)
            addQueryParameter("media", "comic")
            if (query.isNotEmpty()) addQueryParameter("q", query)
            filters.filterIsInstance<SelectFilter>().forEach { filter ->
                filter.value?.let { setQueryParameter(filter.param, it) }
            }
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val hiddenClasses = document.hiddenClasses()

        val mangas = document.selectFirst("#browse-grid-view")!!.select("a[href^=/comic/]")
            .filter { it.isShown(hiddenClasses) }
            .map { card ->
                SManga(
                    url = getUrlWithoutDomain(card.absUrl("href")),
                    title = card.selectFirst("h3")!!.text(),
                    thumbnailUrl = card.selectFirst("img")?.let { it.attrOrNull("abs:data-src") ?: it.attrOrNull("abs:src") },
                )
            }
        val hasNextPage = document.selectFirst("a[href$='&page=${page + 1}']") != null

        return MangasPage(mangas, hasNextPage)
    }

    // Entries saved before the site's move start with /komik/
    override fun getMangaUrl(manga: SManga): String = baseUrl + manga.url.removeSuffix("/").replaceFirst("/komik/", "/comic/")

    override fun getChapterUrl(chapter: SChapter): String = baseUrl + chapter.url.removeSuffix("/").replaceFirst("/komik/", "/read/")

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = parseDetails(document, manga.url),
            chapters = parseChapters(document),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] !in listOf("comic", "komik")) return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        val path = "/comic/$slug"
        return parseDetails(client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup(), path).apply { initialized = true }
    }

    private fun parseDetails(document: Document, path: String): SManga {
        val hiddenClasses = document.hiddenClasses()
        val titleElement = document.select("h1").first { it.isShown(hiddenClasses) }
        val details = titleElement.parent()!!
        val title = titleElement.text()
        val badges = details.select("> div:first-child > span").map { it.text().lowercase() }
        val synopsis = document.selectFirst("[data-synopsis-id-cls]")
            ?.let { document.getElementById(it.attr("data-synopsis-id-cls")) }

        return SManga(
            url = path,
            title = title,
            altTitles = listOfNotNull(document.selectFirst("p:has(> span:containsOwn(Judul alternatif))")?.ownTextOrNull()),
            thumbnailUrl = document.select("img[alt]")
                .firstOrNull { it.attr("alt") == title && it.isShown(hiddenClasses) }
                ?.attrOrNull("abs:src"),
            author = details.selectFirst("span:containsOwn(Author:) > span")?.textOrNull(),
            artist = details.selectFirst("span:containsOwn(Artist:) > span")?.textOrNull(),
            status = badges.firstNotNullOfOrNull(STATUSES::get) ?: SManga.Status.UNKNOWN,
            originalLanguage = badges.firstNotNullOfOrNull(ORIGINAL_LANGUAGES::get),
            genres = details.select("a[href*=genre=]").filter { it.isShown(hiddenClasses) }.map { it.text() },
            description = MarkdownDescription.Builder()
                .description(synopsis?.attrOrNull("data-sr")?.let { String(Base64.getDecoder().decode(it)) })
                .description(synopsis?.takeUnless { it.hasAttr("data-sr") }, keepNewlines = true)
                .build(),
            stats = SManga.Stats(views = details.selectFirst("span:containsOwn(Views:) > span")?.text()?.parseCount()),
            extraInfo = listOfNotNull(
                details.selectFirst("span:containsOwn(Year:) > span")?.let { SManga.ExtraInfo("Tahun", it.text()) },
            ),
        )
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val hiddenClasses = document.hiddenClasses()
        val rowNames = document.selectFirst("[data-chapter-row-cls]")!!
        val numberAttr = rowNames.attr("data-row-search-attr")

        return document.getElementsByClass(rowNames.attr("data-chapter-row-cls"))
            .filter { it.isShown(hiddenClasses) }
            .map { row ->
                SChapter(
                    url = getUrlWithoutDomain(row.absUrl("href")),
                    name = row.child(0).select("span").map { it.text().removePrefix("—").trim() }
                        .filter { it.isNotEmpty() }
                        .joinToString(" - "),
                    number = CHAPTER_NUMBER_REGEX.find(row.attr(numberAttr))?.value?.toDouble() ?: Double.NaN,
                    dateUpload = parseRelativeDate(row.selectLast("span")?.text()),
                )
            }
    }

    private fun Element.isShown(hiddenClasses: Set<String>): Boolean = closest(HIDDEN_SELECTOR) == null &&
        (listOf(this) + parents()).none { it.classNames().any(hiddenClasses::contains) }

    private fun Document.hiddenClasses(): Set<String> = select("style").flatMap { style ->
        HIDDEN_RULE_REGEX.findAll(style.data()).map { it.groupValues[1] }
    }.toSet()

    private val pageTokensMutex = Mutex()

    private var passToken: String? = null

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val chapterId = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
            .selectFirst("[data-page-wrap]")!!
            .closest("[data-chapter-id]")!!
            .attr("data-chapter-id")

        val pageTokens = pageTokensMutex.withLock {
            val url = "$baseUrl/api/reader/page-tokens"
            val fetch = Fetch.XHR.from(chapterUrl)
            var response = client.post(url, fetch, PageTokensRequest(chapterId, passToken, readerPass).toJsonRequestBody()).parseAs<JsonObject>()
            if ("challenge" in response) {
                val answer = response.parseAs<ChallengeDto>().solve(chapterUrl, chapterId)
                response = client.post(url, fetch, answer.toJsonRequestBody()).parseAs<JsonObject>()
            }
            response.parseAs<PageTokensDto>().also { tokens ->
                tokens.passToken?.let { passToken = it }
                tokens.readerPass?.let { readerPass = it }
            }
        }

        return pageTokens.pageTokens.toSortedMap().values.mapIndexed { index, token ->
            Page(index, imageUrl = token.url)
        }
    }

    private fun parseRelativeDate(text: String?): Long {
        val normalized = text?.lowercase() ?: return 0L
        val amount = NUMBER_REGEX.find(normalized)?.value?.toInt() ?: return 0L
        val field = when {
            "detik" in normalized -> Calendar.SECOND
            "menit" in normalized -> Calendar.MINUTE
            "jam" in normalized -> Calendar.HOUR
            "hari" in normalized -> Calendar.DAY_OF_MONTH
            "minggu" in normalized -> Calendar.WEEK_OF_YEAR
            "bulan" in normalized -> Calendar.MONTH
            "tahun" in normalized -> Calendar.YEAR
            else -> return 0L
        }
        return Calendar.getInstance().apply { add(field, -amount) }.timeInMillis
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/browse", Fetch.DOCUMENT).asJsoup()
        .select("select[name=genre] option[value~=.]")
        .map { it.text() to it.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>()

        return FilterList(
            listOfNotNull(
                SortFilter(),
                TypeFilter(),
                StatusFilter(),
                genres?.let(::GenreFilter),
            ),
        )
    }

    companion object {
        private const val GUARD_PATH = "/api/reader-guard/release"
        private const val PEEK_SIZE = 64L * 1024
        private const val READER_PASS_PREF = "reader_pass"
        private const val HIDDEN_STYLE = """display\s*:\s*none|visibility\s*:\s*hidden"""
        private const val HIDDEN_SELECTOR = "template, [hidden], [aria-hidden=true], [style~=$HIDDEN_STYLE], [style~=-9999px]"
        private val HIDDEN_RULE_REGEX = Regex("""\.([\w-]+)\s*\{[^}]*(?:$HIDDEN_STYLE)""")
        private val CHAPTER_NUMBER_REGEX = Regex("""\d+(?:\.\d+)?""")
        private val NUMBER_REGEX = Regex("""\d+""")
        private val ORIGINAL_LANGUAGES = mapOf("manga" to "ja", "manhwa" to "ko", "manhua" to "zh")
        private val STATUSES = mapOf(
            "ongoing" to SManga.Status.ONGOING,
            "completed" to SManga.Status.COMPLETED,
            "hiatus" to SManga.Status.ON_HIATUS,
            "dropped" to SManga.Status.DROPPED,
        )
    }
}
