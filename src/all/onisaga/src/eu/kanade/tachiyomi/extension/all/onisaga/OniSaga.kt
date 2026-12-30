package eu.kanade.tachiyomi.extension.all.onisaga

import android.util.LruCache
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.head
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import kotlin.time.Clock

@Source
abstract class OniSaga :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang.substringBefore('-'),
        baseLanguage = "en",
        availableLanguages = setOf("en", "es", "fr", "ja", "pt"),
        classLoader = this::class.java.classLoader!!,
    )

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::interceptPages)

    // Sources of other languages may have stated the age already, so the listings leave adult titles out themselves
    private val defaultRatings get() = if (showAdult) null else NON_ADULT_RATINGS

    private val baseHttpUrl get() = baseUrl.toHttpUrl()

    private val siteLanguage get() = lang.takeIf { it != "all" }

    // The API pages with signed cursors: the one for the next page of each listing
    private val cursors = LruCache<String, String>(8)

    override val supportsLatest = false

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, BrowseInput(PAGE_SIZE, ratings = defaultRatings, languages = siteLanguage?.let(::listOf)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val yearFrom = filters.firstInstance<YearFromFilter>().year
        val yearTo = filters.firstInstance<YearToFilter>().year
        val input = BrowseInput(
            limit = PAGE_SIZE,
            query = query.trim().ifEmpty { null },
            genres = filters.firstInstance<GenreFilter>().terms,
            themes = filters.firstInstance<ThemeFilter>().terms,
            tags = filters.firstInstance<TagFilter>().terms,
            origin = filters.firstInstance<TypeFilter>().checked,
            form = filters.firstInstance<FormatFilter>().checked,
            status = filters.firstInstance<StatusFilter>().checked,
            demographic = filters.firstInstance<DemographicFilter>().checked,
            ratings = filters.firstInstance<RatingFilter>().checked ?: defaultRatings,
            year = if (yearFrom != null || yearTo != null) YearRange(yearFrom, yearTo) else null,
            languages = siteLanguage?.let(::listOf),
            sort = filters.firstInstance<SortFilter>().value,
        )
        return browse(page, input)
    }

    private suspend fun browse(page: Int, input: BrowseInput): MangasPage {
        val listing = input.toJsonString()
        if (page > 1) input.cursor = cursors[listing]!!
        val result = rpc<BrowseInput, BrowseDto>("catalog/browse", input)
        result.nextCursor?.let { cursors.put(listing, it) }
        return MangasPage(result.items.map { it.toSManga(baseHttpUrl) }, result.nextCursor != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseHttpUrl.host) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val path = when (url.pathSegments[0]) {
            "title", "read" -> "/title/$slug"
            "manga" -> "/manga/$slug"
            else -> return null
        }
        return getMangaUpdate(SManga(url = path, title = slug), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val title = titleView(titleSlug(manga), siteLanguage)
        return SMangaUpdate(
            manga = { title.toSManga(baseHttpUrl, intl) },
            chapters = { if (fetchChapters) chapterList(title) else chapters },
        )
    }

    private suspend fun titleView(slug: String, language: String?, stream: String? = null, cursor: String? = null): TitleDto = try {
        rpc("account/titleView", TitleInput(slug, language, stream, chapters = "all", order = "desc", cursor = cursor))
    } catch (e: HttpException) {
        if (e.code == 404 && !showAdult) throw Exception(intl["adult_title_hidden"])
        throw e
    }

    private suspend fun chapterList(title: TitleDto): List<SChapter> = coroutineScope {
        val languages = siteLanguage?.let(::listOf) ?: title.model.options.languages.map { it.language }.distinct()
        languages.map { language -> async { languageChapters(title, language) } }.awaitAll().flatten()
            .sortedByDescending { it.first }.map { it.second }
    }

    // Each chapter with its place in the story, which orders the languages of the "all" source among each other
    private suspend fun languageChapters(title: TitleDto, language: String): List<Pair<Double, SChapter>> {
        val scope = title.model.scope
        // Some languages are only, or almost only, in another numbering of the title ("stream")
        val stream = title.model.options.languages.filter { it.language == language }
            .maxByOrNull { it.readableUnits }?.streamId ?: return emptyList()

        val chapters = mutableListOf<Pair<Double, SChapter>>()
        var page = if (scope.language == language && scope.streamId == stream) title else titleView(title.slug, language, stream)
        while (true) {
            val rows = (page.model.list ?: throw Exception(intl["chapters_unavailable"])).rows
            val groupNames = page.model.options.groups.associate { it.id to it.name }
            rows.items.flatMapTo(chapters) { chapter ->
                chapter.toSChapters(page.slug, groupNames, showLanguage = siteLanguage == null).map { chapter.storyOrder to it }
            }
            page = titleView(page.slug, language, stream, rows.nextCursor ?: break)
        }
        return chapters
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Chapters from before the site's move to /read/<title>/<release> are gone: a refresh lists the new ones
        check(chapter.url.count { it == '/' } == 3) { intl["refresh_chapter_list"] }
        val (slug, releaseId) = chapter.url.removePrefix("/read/").split('/')
        var view = readerView(slug, releaseId)
        // The title was renamed
        view.slug?.let { view = readerView(it, releaseId) }
        val pages = view.bootstrap?.pages
            ?: throw Exception(intl[if (showAdult) "refresh_chapter_list" else "adult_title_hidden"])
        return pages.mapIndexed { index, page ->
            Page(index, imageUrl = baseHttpUrl.resolve(page.url).toString())
        }
    }

    private suspend fun readerView(slug: String, releaseId: String): ReaderDto = rpc("account/readerView", ReleaseInput(slug, releaseId))

    private fun interceptPages(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.startsWith("/api/media/")) return chain.proceed(request)

        // Without a new url the expired one goes out, so the app sees a Cloudflare challenge on it
        val url = if (request.url.isExpired) signedPage(chain, request.url) ?: request.url else request.url
        val page = request.newBuilder().url(url).build()
        val response = chain.proceed(page)
        if (response.code != 404) return response
        // The site's reader asks once more for a page that isn't found, and often gets it
        response.close()
        return chain.proceed(page)
    }

    // Page urls are signed for up to half an hour ("e"), while the app keeps a chapter's page list for longer
    private val HttpUrl.isExpired get() = queryParameter("e")!!.toLong() <= Clock.System.now().epochSeconds

    // The last chapter with expired urls: its new ones by page id
    private var signedPages = emptyMap<String, HttpUrl>()

    @Synchronized
    private fun signedPage(chain: Interceptor.Chain, expired: HttpUrl): HttpUrl? {
        val assetId = expired.pathSegments.last()
        signedPages[assetId]?.takeUnless { it.isExpired }?.let { return it }

        val releaseId = expired.queryParameter("r")!!
        val request = Request.Builder()
            .url("$baseUrl/api/rpc/reader/bootstrap")
            .headers(headers)
            .post(RpcBody(BootstrapInput(releaseId)).toJsonRequestBody())
            .fetch(Fetch.XHR)
            .build()
        signedPages = chain.proceed(request).use { response ->
            if (!response.isSuccessful) return null
            response.parseAs<RpcBody<BootstrapDto>>().json.pages.associate { it.assetId to baseHttpUrl.resolve(it.url)!! }
        }
        return signedPages[assetId]
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(defaultRatings)

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val title: TitleDto = rpc("account/titleView", TitleInput(titleSlug(manga), tab = "related"))
        return (title.model.detail.relations + title.model.related?.items.orEmpty())
            // Relations come without a rating
            .filter { it.slug != title.slug && (showAdult || it.contentRating in NON_ADULT_RATINGS) }
            .map { it.toSManga(baseHttpUrl) }
            .distinctBy { it.url }
    }

    private suspend fun titleSlug(manga: SManga): String {
        if (manga.url.startsWith("/title/")) return manga.url.substringAfter("/title/")
        // Entries saved from the previous site are under /manga/<old slug>, which redirects to the title's new slug
        val response = client.newBuilder().followRedirects(false).build()
            .head(getMangaUrl(manga), ensureSuccess = false)
        val location = response.use { it.header("Location") ?: throw HttpException(it.code) }
        return baseHttpUrl.resolve(location)!!.pathSegments[1]
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_ADULT_PREF
            title = intl["pref_show_adult_title"]
            summary = intl["pref_show_adult_summary"]
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    private val showAdult get() = preferences.getBoolean(SHOW_ADULT_PREF, true)

    private suspend inline fun <reified I, reified O> rpc(method: String, input: I): O {
        if (showAdult) confirmAge()
        return client.post("$baseUrl/api/rpc/$method", Fetch.XHR, RpcBody(input).toJsonRequestBody())
            .parseAs<RpcBody<O>>().json
    }

    // The statement the site asks guests for before showing titles rated for adults; it keeps it in a cookie for 180 days
    private suspend fun confirmAge() {
        if (client.cookieJar.loadForRequest(baseHttpUrl).any { it.name == AGE_COOKIE }) return
        val form = FormBody.Builder()
            .add("action", "confirm")
            .add("next", "/")
            .build()
        client.newBuilder().followRedirects(false).build()
            .post("$baseUrl/api/age-confirmation", Fetch.DOCUMENT, form, ensureSuccess = false)
            .close()
    }

    companion object {
        private const val PAGE_SIZE = 42
        private const val AGE_COOKIE = "__Host-onisaga.age_confirmed"
        private const val SHOW_ADULT_PREF = "show_adult"
        private val NON_ADULT_RATINGS = listOf("safe", "suggestive")
    }
}
