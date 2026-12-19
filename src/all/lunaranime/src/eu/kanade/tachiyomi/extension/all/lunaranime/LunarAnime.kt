package eu.kanade.tachiyomi.extension.all.lunaranime

import android.util.Base64
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.time.Clock

@Source
abstract class LunarAnime :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_AUTO_UNLOCK
            title = "Auto-unlock with ad points"
            summary = "Earn free ad points and unlock points-locked chapters automatically"
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    override fun OkHttpClient.Builder.configureClient() = this
        .addInterceptor(::authorize)
        .addInterceptor(VeilInterceptor(CDN_HOST))
        .rateLimit(2) { it.host == API_HOST }
        .rateLimit(4) { it.host == CDN_HOST }

    private fun authorize(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val token = client.cookieJar.loadForRequest(request.url).firstOrNull { it.name == AUTHORIZATION }?.value
        if (request.url.host != API_HOST || token == null) return chain.proceed(request)
        return chain.proceed(request.newBuilder().header(AUTHORIZATION, token).build())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", SortFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = API_URL.toHttpUrl().newBuilder().apply {
            addPathSegments("api/manga/recent")
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "30")

            if (lang != "all") {
                addQueryParameter("language", lang)
            }
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<LunarRecentResponse>()
        return MangasPage(
            mangas = result.mangas.filter { it.slug.isNotEmpty() }.map { it.toSManga() },
            hasNextPage = (result.page * result.limit) < result.totalCount,
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = API_URL.toHttpUrl().newBuilder().apply {
            addPathSegments("api/manga/search")
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "30")
            if (query.isNotBlank()) {
                addQueryParameter("query", query)
            }

            if (lang != "all") {
                addQueryParameter("language", lang)
            }

            filters.forEach { filter ->
                when (filter) {
                    is SortFilter -> {
                        addQueryParameter("sort", filter.toUriPart())
                        addQueryParameter("order", if (filter.state?.ascending == true) "asc" else "desc")
                    }
                    is StatusFilter -> filter.toUriPart()?.let { addQueryParameter("status", it) }
                    is TypeFilter -> filter.toUriPart()?.let { addQueryParameter("country", it) }
                    is FormatFilter -> filter.toUriPart()?.let { addQueryParameter("format", it) }
                    is ContentFilter -> filter.toUriPart()?.let { addQueryParameter("content", it) }
                    is LanguageFilter -> filter.toUriPart()?.let { addQueryParameter("language", it) }
                    is YearFilter -> filter.state.toIntOrNull()?.let { addQueryParameter("year", it.toString()) }
                    is GenreFilter -> {
                        filter.included.takeIf { it.isNotEmpty() }?.let { addQueryParameter("genres", it.joinToString(",")) }
                        filter.excluded.takeIf { it.isNotEmpty() }?.let { addQueryParameter("exclude_genres", it.joinToString(",")) }
                    }
                    else -> {}
                }
            }
        }.build()

        val result = client.get(url, Fetch.XHR).parseAs<LunarSearchResponse>()
        return MangasPage(
            // The site lists blank placeholder rows
            mangas = result.manga.filter { it.slug.isNotEmpty() }.map { it.toSManga() },
            hasNextPage = result.page < result.totalPages,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != "manga") return null

        val manga = SManga.create().apply { this.url = "/manga/${segments[1]}" }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = manga.url.substringAfterLast("/")

        return SMangaUpdate(
            manga = { if (fetchDetails) fetchMangaDetails(slug) else manga },
            chapters = { if (fetchChapters) fetchChapterList(slug) else chapters },
        )
    }

    private suspend fun fetchMangaDetails(slug: String): SManga {
        val url = API_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/manga/title")
            .addPathSegment(slug)
            .build()

        return client.get(url, Fetch.XHR).parseAs<LunarMangaResponse>().manga.toSManga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val url = API_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/manga")
            .addPathSegment(manga.url.substringAfterLast("/"))
            .addPathSegment("similar")
            .addQueryParameter("limit", "18")
            .build()
        return client.get(url, Fetch.XHR).parseAs<LunarSimilarResponse>().data.map { it.toSManga() }
    }

    override fun getChapterUrl(chapter: SChapter): String = (baseUrl + chapter.url).toHttpUrl().newBuilder()
        .query(null)
        .build()
        .toString()

    private suspend fun fetchChapterList(slug: String): List<SChapter> {
        val passwordUrl = API_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/manga/password/info")
            .addPathSegment(slug)
            .build()
        val requestUrl = API_URL.toHttpUrl().newBuilder()
            .addPathSegments("api/manga")
            .addPathSegment(slug)
            .build()
        val (passwordInfo, result) = coroutineScope {
            val passwordInfo = async { client.get(passwordUrl, Fetch.XHR).parseAs<LunarPasswordInfoResponse>() }
            val result = async { client.get(requestUrl, Fetch.XHR).parseAs<LunarChapterListResponse>() }
            passwordInfo.await() to result.await()
        }

        return result.data.filter {
            lang == "all" || it.language == lang
        }.map { chapter ->
            val isLocked = passwordInfo.hasSeriesPassword ||
                passwordInfo.chapterPasswords.any {
                    it.chapterNumber == chapter.chapter && (it.language == null || it.language == chapter.language)
                }
            chapter.toSChapter(slug, isLocked, showLanguage = lang == "all")
        }.reversed()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = (baseUrl + chapter.url).toHttpUrl()
        val lock = readChapter(chapterUrl).let { it.lock ?: return it.pages }
        val price = lock.price ?: 0
        if (!autoUnlock) {
            val balance = lock.balance?.let { ", balance $it" }.orEmpty()
            error(
                "This chapter is unlocked with ad points (price $price$balance). " +
                    "Turn on \"Auto-unlock with ad points\" in the extension settings, or unlock it in WebView.",
            )
        }
        val (slug, chapterNumber) = chapterUrl.pathSegments.takeLast(2)
        unlock(slug, chapterNumber, chapterUrl.language, price, lock.balance ?: 0)
        return readChapter(chapterUrl).pages.ifEmpty { error("Unlocked, but the chapter did not load. Open it in WebView.") }
    }

    // The pages, none when they are out of reach, or the lock to open with points
    private class Reading(val pages: List<Page>, val lock: LunarLock? = null)

    private val readerMutex = Mutex()

    private var readerTab: ReaderTab? = null

    private suspend fun readChapter(url: HttpUrl): Reading = readerMutex.withLock {
        val tab = readerTab?.takeUnless { it.closed } ?: ReaderTab(client, baseUrl, headers["User-Agent"]!!, API_HOST, READER_PATHS).also { readerTab = it }
        tab.visit(url.toString()) { readPages(url.language) }
    }

    private val HttpUrl.language get() = queryParameter("lang") ?: "en"

    private suspend fun ReaderTab.Visit.readPages(language: String): Reading {
        var keys: PageKeys? = null
        while (true) {
            val answer = next()
            when {
                answer.url.host != API_HOST -> {
                    if (answer.code >= 400) throw HttpException(answer.code)
                    keys = readKeys(answer.body.asJsoup(baseUrl))
                }
                answer.url.encodedPath.startsWith(ACCOUNT_PATH) -> if (answer.body.parseAs<LunarAccountOnly>().isAccountOnly) error(LOGIN_MESSAGE)
                answer.code == 200 -> readList(answer, keys ?: error(SITE_CHANGED), language)?.let { return Reading(it) }
                else -> readRefusal(answer)?.let { return it }
            }
        }
    }

    // With the address of the script each one was read from
    private var keysReader: Pair<String, PageKeysReader>? = null

    private var listCodec: Pair<String, PageListCodec>? = null

    private suspend fun readKeys(page: Document): PageKeys? {
        val scripts = page.select("script[src]").map { it.absUrl("src") }
        keysReader = keysReader?.takeIf { it.first in scripts }
        listCodec = listCodec?.takeIf { it.first in scripts }
        for (script in scripts) {
            if (keysReader != null && listCodec != null) break
            val text = client.get(script, Fetch.SCRIPT).use { it.body.string() }
            PageKeysReader.from(text)?.let { keysReader = script to it }
            PageListCodec.from(text)?.let { listCodec = script to it }
        }
        val (_, reader) = keysReader ?: return null
        return page.extractNextJs<JsonObject> { reader.read(it) != null }?.let(reader::read)
    }

    // Null when the page is about to ask for its list again
    private fun readList(answer: ReaderTab.Answer, keys: PageKeys, language: String): List<Page>? {
        val (_, codec) = listCodec ?: error(SITE_CHANGED)
        val list = codec.open(answer.url.pathSegments.last(), answer.body, keys)
        if (list.isComingSoon) return emptyList()
        if (list.isRenewed) return null
        if (!list.isChapter) error("The site did not send the pages of this chapter, try again later")
        // The page falls back to English when the chapter is gone in its language
        if (list.language != language) return emptyList()
        val apiUrl = API_URL.toHttpUrl()
        return list.pages.mapIndexed { index, page ->
            val veil = page.veil?.let { apiUrl.resolve(it) }
            Page(index, imageUrl = apiUrl.resolve(page.url)!!.newBuilder().fragment(veil?.toString()).build().toString())
        }
    }

    // Null when the page is about to ask again
    private fun readRefusal(answer: ReaderTab.Answer): Reading? {
        if (answer.code == 404) error(LOGIN_MESSAGE)
        if (answer.code != 403) throw HttpException(answer.code)
        val refusal = answer.body.parseAs<LunarRefusal>()
        return when {
            refusal.pointsLock != null -> Reading(emptyList(), refusal.pointsLock)
            refusal.needsAccount -> error(LOGIN_MESSAGE)
            refusal.needsPassword -> error("This chapter needs a password, enter it in WebView")
            refusal.isTokenRefused -> null
            refusal.message != null -> error(refusal.message)
            else -> Reading(emptyList())
        }
    }

    private suspend fun unlock(slug: String, chapter: String, language: String, price: Int, balance: Int) {
        var points = balance
        var attempts = 0
        while (points < price) {
            if (attempts++ >= MAX_EARN_ATTEMPTS) error("Not enough ad points yet ($points of $price). Try again shortly.")
            val earned = earnPoints()
            if (earned == null || earned <= points) error("Could not earn ad points right now ($points of $price). Try again shortly.")
            points = earned
        }

        val buyUrl = API_URL.toHttpUrl().newBuilder().addPathSegments("api/points-lock/buy").build()
        val body = LunarBuyBody("manga", slug, chapter, language).toJsonRequestBody()
        val result = client.post(buyUrl, Fetch.XHR, body, ensureSuccess = false).parseAs<LunarBuyResponse>()
        if (!result.success) error(result.error ?: "Could not unlock this chapter")
    }

    private suspend fun earnPoints(): Int? {
        val grantUrl = baseUrl.toHttpUrl().newBuilder().addPathSegments("px/q").addQueryParameter("p", "1").build()
        val report = "$AD_ZONE:${Clock.System.now().toEpochMilliseconds()}".toRequestBody(TEXT_MEDIA_TYPE)
        val grant = client.post(grantUrl, Fetch.XHR, report, ensureSuccess = false).use { response ->
            if (!response.isSuccessful) return null
            decodeGrant(response.body.string())
        } ?: return null

        val heartbeatUrl = API_URL.toHttpUrl().newBuilder().addPathSegments("api/presence/heartbeat").build()
        val banked = client.post(heartbeatUrl, Fetch.XHR, LunarHeartbeatBody(grant).toJsonRequestBody(), ensureSuccess = false).use { it.code }
        if (banked == 401) error(LOGIN_MESSAGE)
        if (banked !in 200..299) return null

        val pointsUrl = API_URL.toHttpUrl().newBuilder().addPathSegments("api/ads/points").build()
        return client.get(pointsUrl, Fetch.XHR).parseAs<LunarAdPoints>().points
    }

    private fun decodeGrant(raw: String): String? {
        val bytes = Base64.decode(raw.trim(), Base64.DEFAULT)
        if (bytes.size < 4) return null
        val decoded = CharArray(bytes.size) { i ->
            val key = if (i < 4) 0 else bytes[(i - 4) % 4].toInt() and 0xFF
            ((bytes[i].toInt() and 0xFF) xor key).toChar()
        }
        return GRANT_REGEX.find(String(decoded))?.value
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val url = API_URL.toHttpUrl().newBuilder().addPathSegments("api/manga/search/facets").build()
        return client.get(url, Fetch.XHR).parseAs<JsonElement>()
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        buildList {
            add(SortFilter())
            add(StatusFilter())
            add(TypeFilter())
            add(FormatFilter())
            add(ContentFilter())
            if (lang == "all") add(LanguageFilter())
            add(YearFilter())
            data?.parseAs<LunarFacetsDto>()?.tags?.takeIf { it.isNotEmpty() }?.let { tags -> add(GenreFilter(tags.map { it.name })) }
        },
    )

    companion object {
        private const val API_HOST = "api.lunarx.cz"
        private const val API_URL = "https://$API_HOST"
        private const val LOGIN_MESSAGE = "Log in via WebView to read chapters"
        private const val CDN_HOST = "vault.lunarx.cz"
        private const val SITE_CHANGED = "The site changed its reader, the extension needs an update"
        private const val ACCOUNT_PATH = "/api/studio/account-only/manga/"
        private val READER_PATHS = listOf(ACCOUNT_PATH, "/api/manga/r/")
        private const val AD_ZONE = 11766012
        private val TEXT_MEDIA_TYPE = "text/plain".toMediaType()

        private const val AUTHORIZATION = "Authorization"
        private const val PREF_AUTO_UNLOCK = "auto_unlock_points"
        private const val MAX_EARN_ATTEMPTS = 3
        private val GRANT_REGEX = Regex("""[0-9]{13}\.[A-Za-z0-9_-]{16}\.[A-Za-z0-9_-]{43}""")
    }

    private val autoUnlock get() = preferences.getBoolean(PREF_AUTO_UNLOCK, false)
}
