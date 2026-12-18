package eu.kanade.tachiyomi.extension.all.seanime

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.UnmeteredSource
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
import keiyoushi.utils.JSON_MEDIA_TYPE
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.long
import keiyoushi.utils.parseAs
import keiyoushi.utils.sha256
import keiyoushi.utils.string
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException

@Source
abstract class Seanime :
    KeiSource(),
    ConfigurableSource,
    UnmeteredSource {

    override val supportsLatest = false

    override val supportsRelatedMangas = true

    private val preferences by getPreferencesLazy()

    private val password get() = preferences.getString(PREF_PASSWORD, "")!!

    // The site's client sends the password's SHA-256, never the password itself
    private val token get() = password.takeIf { it.isNotEmpty() }?.sha256()?.toHexString()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::localPageIntercept)
        .addInterceptor(::authIntercept)
        .dns(Dns.SYSTEM) // DNS over HTTPS can't resolve LAN hosts

    private val localPageLock = Any()

    private var heldLocalChapter: String? = null

    // The server holds the pages of the last local chapter listed only, and finds a page by its file name alone,
    // so a page of another chapter needs its chapter listed again first. Local requests carry their chapter in the fragment.
    private fun localPageIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val chapter = request.url.fragment?.takeIf { request.url.isServer() } ?: return chain.proceed(request)

        synchronized(localPageLock) {
            if (request.method == "POST") {
                heldLocalChapter = null
                return chain.proceed(request).also { if (it.isSuccessful) heldLocalChapter = chapter }
            }
            if (chapter != heldLocalChapter) chain.listLocalPages(chapter)
            val response = chain.proceed(request)
            if (response.code != 500) return response

            // Listed again elsewhere, by the site or another reader
            response.close()
            chain.listLocalPages(chapter)
            return chain.proceed(request)
        }
    }

    private fun Interceptor.Chain.listLocalPages(chapter: String) {
        heldLocalChapter = null
        val request = Request.Builder()
            .url(serverUrl(PAGES_PATH))
            .headers(headers)
            .post(chapter.toRequestBody(JSON_MEDIA_TYPE))
            .fetch(Fetch.XHR)
            .build()
        proceed(request).use { if (it.isSuccessful) heldLocalChapter = chapter }
    }

    private fun HttpUrl.isServer() = baseUrl.toHttpUrl().let { host == it.host && port == it.port }

    private fun authIntercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.isServer()) return chain.proceed(request)

        val token = token
        val response = try {
            chain.proceed(if (token != null) request.newBuilder().header(TOKEN_HEADER, token).build() else request)
        } catch (e: IOException) {
            if (e !is ConnectException && e !is UnknownHostException) throw e
            throw IOException("Can't reach Seanime at $baseUrl, check the server address in the extension settings", e)
        }
        if (response.code != 401) return response

        response.close()
        throw IOException(if (token == null) "Set your Seanime password in the extension settings" else "Wrong Seanime password, check it in the extension settings")
    }

    private fun serverUrl(path: String) = baseUrl.toHttpUrl().newBuilder().addPathSegments(path).build()

    private suspend inline fun <reified T> apiGet(path: String): T = client.get(serverUrl(path), Fetch.XHR, ensureSuccess = false).parseResult<T>().value

    private suspend inline fun <reified T, reified B> apiPost(url: HttpUrl, body: B): ResultDto<T> = client.post(url, Fetch.XHR, body.toJsonRequestBody(), ensureSuccess = false).parseResult()

    // An older server has no route for what the extension asks
    private inline fun <reified T> Response.parseResult(): ResultDto<T> {
        if (code == 404) {
            close()
            throw Exception("Update Seanime to 3.10 or newer")
        }
        return parseAs()
    }

    override suspend fun getPopularMangaList(page: Int) = getLibrary(LIBRARY, "", emptyList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        filters.firstInstanceOrNull<ListFilter>()?.value?.let { return getLibrary(it, query, filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty()) }

        val search = query.trim().ifEmpty { null }
        val sort = filters.firstInstanceOrNull<SortFilter>()?.value ?: SORT_SCORE
        val status = filters.firstInstanceOrNull<StatusFilter>()?.value
        val body = ListQueryDto(
            page = page,
            perPage = PAGE_SIZE,
            search = search,
            sort = listOfNotNull(search?.let { SORT_MATCH }, sort),
            // The site leaves out upcoming manga when sorting by release date
            status = when {
                sort != SORT_RELEASE -> status?.let(::listOf)
                status != null -> listOf(status).filter { it != STATUS_UPCOMING }
                else -> listOf("FINISHED", "RELEASING")
            },
            genres = filters.firstInstanceOrNull<GenreFilter>()?.selected?.ifEmpty { null },
            tags = filters.firstInstanceOrNull<TagFilter>()?.selected?.ifEmpty { null },
            year = filters.firstInstanceOrNull<YearFilter>()?.value?.toInt(),
            countryOfOrigin = filters.firstInstanceOrNull<CountryFilter>()?.value,
            format = filters.firstInstanceOrNull<FormatFilter>()?.value,
            isAdult = filters.firstInstanceOrNull<AdultFilter>()?.state == true,
        )
        // The server sends no adult manga while its adult content setting is off
        if (body.isAdult && !apiGet<StatusDto>("api/v1/status").adultContent) throw Exception("Turn on adult content in Seanime's AniList settings")
        val result = apiPost<ListPageDto, ListQueryDto>(serverUrl("api/v1/manga/anilist/list"), body).value
        return MangasPage(result.media.map { it.toSManga() }, result.hasNextPage)
    }

    // The library's lists in the site's order
    private suspend fun getLibrary(list: String, query: String, genres: List<String>): MangasPage {
        val terms = query.trim()
        val media = apiGet<CollectionDto>("api/v1/manga/collection").lists.orEmpty()
            .filter { list == LIBRARY || it.status == list }
            .flatMap { it.entries.orEmpty() }
            .map { it.media }
            .distinctBy { it.id }
            .filter { media -> media.titles.any { it.contains(terms, ignoreCase = true) } }
            .filter { media -> media.genres.orEmpty().containsAll(genres) }
        return MangasPage(media.map { it.toSManga() }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = when {
            url.host == ANILIST_HOST && url.pathSegments.firstOrNull() == "manga" -> url.pathSegments.getOrNull(1)
            url.isServer() && url.encodedPath.trim('/') == ENTRY_PATH -> url.queryParameter("id")
            else -> null
        }?.toLongOrNull() ?: return null
        return getEntry(id).toSMangaDetails()
    }

    override fun getMangaUrl(manga: SManga) = entryUrl(manga.url)

    // The provider's own page; local and downloaded chapters have none, so they open the entry
    override fun getChapterUrl(chapter: SChapter) = chapter.memo[MEMO_URL]?.stringOrNull ?: entryUrl(chapter.memo[MEMO_MEDIA_ID]!!.long.toString())

    private fun entryUrl(id: String) = serverUrl(ENTRY_PATH).newBuilder().addQueryParameter("id", id).toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { if (fetchDetails) getEntry(manga.url.toLong()).toSMangaDetails() else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url.toLong()) else chapters },
    )

    private suspend fun getEntry(id: Long) = apiGet<EntryDto>("api/v1/manga/entry/$id").media

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = apiGet<EntryDetailsDto>("api/v1/manga/entry/${manga.url}/details").related
        .distinctBy { it.id }
        .map { it.toSManga() }

    // The provider the site's reader opens for this entry, with the chapter filters saved for it there
    private suspend fun getChapterList(mediaId: Long): List<SChapter> = coroutineScope {
        val providers = async { apiGet<List<ProviderDto>>("api/v1/extensions/list/manga-provider").sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }) }
        val status = async { apiGet<StatusDto>("api/v1/status") }
        val preference = async { apiGet<PreferencesDto>("api/v1/manga/preferences").entries?.get(mediaId.toString()) }

        val installed = providers.await()
        val provider = installed.find { it.id == preference.await()?.provider }
            ?: installed.find { it.id == status.await().defaultProvider }
            ?: installed.firstOrNull { it.id != LOCAL_PROVIDER }
            ?: installed.firstOrNull()
            ?: throw Exception("Install a manga provider in Seanime")
        val filter = preference.await()?.filters?.get(provider.id)
        val language = filter?.language?.takeIf { provider.multiLanguage && it.isNotEmpty() }
        val scanlator = filter?.scanlators?.firstOrNull()?.takeIf { provider.multiScanlator && it.isNotEmpty() }

        getChapters(mediaId, provider.id)
            .filter { (language == null || it.language == language) && (scanlator == null || it.scanlator == scanlator) }
            .map { chapter ->
                // Several languages in one list are told apart by their code, as the site's language column does
                val label = listOfNotNull(chapter.scanlator, chapter.language?.takeIf { provider.multiLanguage && language == null })
                    .joinToString(" · ")
                    .ifEmpty { null }
                chapter.toSChapter(mediaId, provider.id, label)
            }
            .reversed()
    }

    private suspend fun getChapters(mediaId: Long, provider: String) = apiPost<ChapterContainerDto, ChaptersQueryDto>(serverUrl("api/v1/manga/chapters"), ChaptersQueryDto(mediaId, provider))
        .value.chapters.orEmpty()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val query = PagesQueryDto(chapter.memo[MEMO_MEDIA_ID]!!.long, chapter.memo[MEMO_PROVIDER]!!.string, chapter.url)
        val localChapter = if (query.provider == LOCAL_PROVIDER) query.toJsonString() else null
        val pagesUrl = serverUrl(PAGES_PATH).newBuilder().fragment(localChapter).build()
        val container = apiPost<PageContainerDto, PagesQueryDto>(pagesUrl, query).let { result ->
            // The server finds a chapter only in a chapter list it holds, and drops those after a week
            if (result.error != CHAPTERS_NOT_LOADED) return@let result.value
            getChapters(query.mediaId, query.provider)
            apiPost<PageContainerDto, PagesQueryDto>(pagesUrl, query).value
        }

        return container.pages.orEmpty().mapIndexed { index, page ->
            val imageUrl = when {
                page.url.startsWith(LOCAL_PAGE_PREFIX) -> serverUrl(LOCAL_PAGE_PATH).newBuilder().addPathSegment(page.url).fragment(localChapter).toString()
                container.isDownloaded -> serverUrl("manga-downloads").newBuilder().addPathSegments(page.url).toString()
                page.headers.isNullOrEmpty() -> page.url
                else -> page.url.toHttpUrl().newBuilder().fragment(page.headers.toJsonString()).toString()
            }
            Page(index, imageUrl = imageUrl)
        }
    }

    // A provider's image carries the headers its site wants in the url's fragment
    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        if (request.url.isServer()) return request
        val headers = request.url.fragment?.parseAs<Map<String, String>>() ?: return request
        return request.newBuilder()
            .apply { headers.forEach { (name, value) -> header(name, value) } }
            .build()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        ListFilter(),
        SortFilter(),
        FormatFilter(),
        StatusFilter(),
        CountryFilter(),
        YearFilter(),
        AdultFilter(),
        GenreFilter(),
        TagHint(),
        TagFilter(),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = PREF_PASSWORD
            title = "Password"
            dialogTitle = title
            summary = summaryOf(password)
            setOnBindEditTextListener { it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD }
            setOnPreferenceChangeListener { _, newValue ->
                summary = summaryOf(newValue as String)
                true
            }
        }.also(screen::addPreference)
    }

    private fun summaryOf(password: String) = if (password.isEmpty()) "Not set" else "•".repeat(password.length)
}

private const val TOKEN_HEADER = "X-Seanime-Token"

private const val PAGE_SIZE = 48

private const val SORT_MATCH = "SEARCH_MATCH"

private const val LOCAL_PROVIDER = "local-manga"
private const val LOCAL_PAGE_PREFIX = "{{manga-local-assets}}"
private const val LOCAL_PAGE_PATH = "api/v1/manga/local-page"
private const val PAGES_PATH = "api/v1/manga/pages"
private const val CHAPTERS_NOT_LOADED = "no manga chapters found"

private const val ANILIST_HOST = "anilist.co"

private const val ENTRY_PATH = "manga/entry"

private const val PREF_PASSWORD = "password"
