package eu.kanade.tachiyomi.multisrc.balcony

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Rect
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getLongOrNull
import keiyoushi.utils.getObjectOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.xor
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.buffer
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.minutes
import kotlin.time.TimeMark
import kotlin.time.TimeSource

abstract class Balcony :
    KeiSource(),
    ConfigurableSource {

    protected abstract val balconyId: String

    protected open val coverType get() = "MAIN"

    protected open val hasNewSort get() = true

    protected open val hasManga get() = false

    protected open val imageKey: ByteArray? get() = null

    // Titles that can't be read here: the tab that lists them and how to tell them on a card
    protected open val hiddenTab: String? get() = null

    protected open fun isHidden(alias: String) = false

    private val preferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "de", "es", "fr", "ja", "ko", "th", "zh"),
        classLoader = this::class.java.classLoader!!,
    )

    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    private val apiUrl get() = "$baseUrl/api/balcony-api-v2"

    private val apiHeaders: Headers
        get() = headersBuilder()
            .set("x-balcony-id", balconyId)
            .set("x-platform", "WEB")
            .build()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2) { it.host == baseUrlHost }
        .addInterceptor(::refreshInterceptor)
        .addInterceptor(::imageInterceptor)

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, "POPULAR")

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page, "LATEST")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) return search(page, query)
        return browse(
            page,
            filters.firstInstance<SortFilter>().value,
            filters.firstInstanceOrNull<TypeFilter>()?.value ?: TypeFilter.WEBTOON,
            filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty(),
            filters.firstInstance<FreeFilter>().state,
            filters.firstInstance<ScheduleFilter>().value,
        )
    }

    // The site's tabs list every series id in order, then load the cards of one page
    private suspend fun browse(
        page: Int,
        sort: String,
        type: String = TypeFilter.WEBTOON,
        genres: List<String> = emptyList(),
        freeOnly: Boolean = false,
        schedule: String? = null,
    ): MangasPage {
        val tabs = listOfNotNull(
            "genre/$type?sort=$sort" + if (genres.isEmpty()) "" else "&groupGenres=${genres.joinToString(",")}",
            if (freeOnly) "free/${type.lowercase()}" else null,
            if (schedule != null) "schedule/comic?groupMenu=$schedule" else null,
        )
        // The API sends no cache headers: later pages reuse the lists page 1 stored
        val cache = if (page == 1) CacheControl.FORCE_NETWORK else LIST_CACHE
        val ids = coroutineScope {
            val hidden = async { hiddenTab?.let { getTab(it, LIST_CACHE) }.orEmpty().toSet() }
            tabs.map { async { getTab(it, cache) } }.awaitAll()
                .reduce { ids, tab -> (ids intersect tab.toSet()).toList() }
                .minus(hidden.await())
        }
        val pageIds = ids.drop((page - 1) * PAGE_SIZE).take(PAGE_SIZE)
        if (pageIds.isEmpty()) return MangasPage(emptyList(), false)
        val body = DetailsBodyDto(pageIds.joinToString(","), coverType, type).toJsonRequestBody()
        val cards = client.post("$apiUrl/contents/tab/details", apiHeaders, Fetch.XHR, body)
            .parseAs<ApiResultDto<List<ListItemDto>>>().data
        // The tab misses some hidden titles. A page of nothing else keeps them: an empty one would end the list
        val visible = cards.filterNot { isHidden(it.alias) }.ifEmpty { cards }
        return MangasPage(visible.map { it.toSManga() }, page * PAGE_SIZE < ids.size)
    }

    private suspend fun getTab(tab: String, cache: CacheControl): List<Long> = client.get("$apiUrl/contents/tab/$tab", apiHeaders, Fetch.XHR, cache)
        .parseAs<ApiResultDto<List<Long>>>().data

    private var searchCursor: String? = null

    private suspend fun search(page: Int, query: String): MangasPage {
        if (page == 1) searchCursor = null
        while (true) {
            val url = "$apiUrl/search/all".toHttpUrl().newBuilder()
                .addQueryParameter("searchText", query)
                .addQueryParameter("isIncludeAdult", "true")
                .addQueryParameter("size", PAGE_SIZE.toString())
                .addQueryParameter("isCheckDevice", "true")
                .addQueryParameter("contentsThumbnailType", coverType)
                .addQueryParameter("sort", "POPULAR")
                // Past the first page only the cursor counts. It comes percent-encoded and goes back as is
                .addQueryParameter("page", if (searchCursor == null) "0" else "1")
                .apply { searchCursor?.let { addEncodedQueryParameter("nextPagination", it) } }
                .build()
            val result = client.get(url, apiHeaders, Fetch.XHR).parseAs<ApiResultDto<SearchDto>>().data
            searchCursor = result.nextPagination
            val comics = result.contents.filterNot { it.isNovel || isHidden(it.alias) }
            if (comics.isNotEmpty() || !result.hasNext) return MangasPage(comics.map { it.toSManga() }, result.hasNext)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        if (url.host.removePrefix("www.") != baseUrlHost.removePrefix("www.") || segments.size < 2 || segments[0] !in setOf("detail", "viewer")) return null
        return getMangaUpdate(SManga(url = segments[1], title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val content = apiContent(manga.url)
        return SMangaUpdate(content.toSManga(coverType, intl["schedule"])) {
            if (!fetchChapters) return@SMangaUpdate chapters
            content.toSChapterList(unlockedEpisodes(manga), preferences.getBoolean(PREF_SHOW_PAID, false))
        }
    }

    private suspend fun apiContent(alias: String): ContentDto = client.get("$apiUrl/contents/$alias?isNotLoginAdult=true", apiHeaders, Fetch.XHR)
        .parseAs<ApiResultDto<ContentDto?>>().data
        ?.takeUnless { it.isNovel }
        ?: throw Exception(intl["series_unavailable"])

    // The series page is rendered with the session of the WebView login, so bought episodes show as such
    private suspend fun unlockedEpisodes(manga: SManga): Set<String> {
        if (session().isEmpty()) return emptySet()
        val content = client.get(getMangaUrl(manga), Fetch.DOCUMENT, cacheControl = CacheControl.FORCE_NETWORK)
            .extractNextJs<DetailPageDto> { it is JsonObject && "ssrDetail" in it }?.ssrDetail
            ?: throw Exception(intl["series_unavailable"])
        return content.episodes.filterNot { it.isPaid }.map { it.alias }.toSet()
    }

    // Empty for a visitor
    private suspend fun session(): JsonObject = client.get("$baseUrl/api/auth/session", Fetch.XHR, CacheControl.FORCE_NETWORK).parseAs()

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = manga.memo.getLongOrNull(MEMO_ID) ?: apiContent(manga.url).id
        val url = "$apiUrl/contents/related-contents/$id?isIncludeAdult=true&contentsThumbnailType=$coverType"
        return client.get(url, apiHeaders, Fetch.XHR).parseAs<ApiResultDto<List<ListItemDto>>>().data
            .filterNot { it.isNovel || isHidden(it.alias) }
            .map { it.toSManga() }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/detail/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/viewer/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val episode = episode(chapter.url)
        val key = if (episode.isScramble) episodeKey(chapter.url, episode.images.first().line) else null
        return episode.images.mapIndexed { index, image ->
            val layout = when {
                episode.isEncryptedImage && imageKey != null -> listOf(ENCRYPTED)
                key != null -> listOf(image.height) + image.getOrder(key)
                else -> emptyList()
            }
            Page(index, imageUrl = image.imagePath + "#" + (listOf(chapter.url) + layout).joinToString(","))
        }
    }

    private suspend fun episode(chapter: String): EpisodeDto {
        client.get("$apiUrl/contents/viewer/$chapter?isNotLoginAdult=true", apiHeaders, Fetch.XHR, CacheControl.FORCE_NETWORK)
            .parseAs<ApiResultDto<EpisodeDto?>>().data
            ?.let { return it }
        // Locked, unless the session of the WebView login has it
        val data = client.get("$baseUrl/viewer/$chapter", Fetch.DOCUMENT, cacheControl = CacheControl.FORCE_NETWORK)
            .extractNextJs<ViewerPageDto>()?.episodeData
        data?.result?.let { return it }
        throw Exception(
            when (data?.error?.code) {
                "NOT_LOGIN_USER" -> intl["login_required"]
                "UNAUTHORIZED_CONTENTS" -> intl["purchase_required"]
                else -> intl["episode_unavailable"]
            },
        )
    }

    private suspend fun episodeKey(chapter: String, line: String?): ByteArray {
        val token = session().getObjectOrNull("user")?.getObjectOrNull("accessToken")?.getStringOrNull("token")
        val headers = apiHeaders.newBuilder().apply { if (token != null) set("Authorization", "Bearer $token") }.build()
        return client.post("$apiUrl/contents/images/$chapter", headers, Fetch.XHR, KeyBodyDto(line).toJsonRequestBody())
            .parseAs<ApiResultDto<String>>().data
            .encodeToByteArray()
    }

    private val refreshLock = Mutex()

    private class RefreshedUrls(val chapter: String, val urls: Map<String, String>, val at: TimeMark)

    private var refreshed: RefreshedUrls? = null

    // Signed image urls expire after two to five minutes; a failed page gets its url from a fresh page list
    private fun freshImageUrl(chapter: String, path: String): String = runBlocking {
        refreshLock.withLock {
            val urls = refreshed?.takeIf { it.chapter == chapter && it.at.elapsedNow() < REFRESH_REUSE }?.urls
                ?: episode(chapter).images.associate { it.imagePath.toHttpUrl().encodedPath to it.imagePath }
                    .also { refreshed = RefreshedUrls(chapter, it, TimeSource.Monotonic.markNow()) }
            urls[path] ?: throw IOException(intl["episode_unavailable"])
        }
    }

    private fun refreshInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val fragment = request.url.fragment
        if (response.code != 403 || fragment == null) return response
        response.close()
        val url = try {
            freshImageUrl(fragment.substringBefore(","), request.url.encodedPath)
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        return chain.proceed(request.newBuilder().url("$url#$fragment").build())
    }

    private fun imageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        val layout = request.url.fragment.orEmpty().split(",").drop(1)
        if (layout.isEmpty() || !response.isSuccessful) return response
        val body = if (layout.first() == ENCRYPTED) {
            response.body.source().xor(imageKey!!).buffer().asResponseBody()
        } else {
            response.body.arrange(layout.map { it.toInt() })
        }
        return response.newBuilder().body(body).build()
    }

    private fun ResponseBody.arrange(layout: List<Int>): ResponseBody {
        val image = use { BitmapFactory.decodeStream(it.byteStream()) } ?: throw IOException("Failed to decode the image")
        val page = Bitmap.createBitmap(image.width, layout.first(), Bitmap.Config.ARGB_8888)
        val canvas = Canvas(page)
        val width = image.width / GRID_SIZE
        val height = image.height / GRID_SIZE
        fun getPiece(index: Int): Rect {
            val left = index % GRID_SIZE * width
            val top = index / GRID_SIZE * height
            return Rect(left, top, left + width, top + height)
        }
        layout.drop(1).forEachIndexed { index, place -> canvas.drawBitmap(image, getPiece(index), getPiece(place), null) }

        val buffer = Buffer().also { page.compress(Bitmap.CompressFormat.JPEG, 90, it.outputStream()) }
        image.recycle()
        page.recycle()
        return buffer.asResponseBody("image/jpeg".toMediaType(), buffer.size)
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/tag/genre/v2?contentsType=COMIC&isIncludeAdult=true", apiHeaders, Fetch.XHR)
        .parseAs<ApiResultDto<List<GenreDto>>>().data
        // "etc" groups the genres listed after it and isn't one the genre tab accepts
        .filter { it.id != null }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(intl["sort"], listOfNotNull(intl["sort_popular"], intl["sort_latest"], if (hasNewSort) intl["sort_new"] else null).toTypedArray()),
            if (hasManga) TypeFilter(intl["type"], arrayOf(intl["type_webtoon"], intl["type_manga"])) else null,
            FreeFilter(intl["free_only"]),
            ScheduleFilter(intl),
            data?.parseAs<List<GenreDto>>()?.let { genres ->
                GenreFilter(intl["genre"], genres.map { GenreCheckBox(it.name, it.internalName) })
            },
        ),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_PAID
            title = intl["show_paid_title"]
            summary = intl["show_paid_summary"]
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        // Novels and hidden titles can fill whole pages of 30, the site's size
        private const val PAGE_SIZE = 100
        private const val GRID_SIZE = 4
        private const val ENCRYPTED = "encrypted"
        private val REFRESH_REUSE = 1.minutes
        private val LIST_CACHE = CacheControl.Builder().maxStale(10, TimeUnit.MINUTES).build()
        private const val PREF_SHOW_PAID = "show_paid"
    }
}
