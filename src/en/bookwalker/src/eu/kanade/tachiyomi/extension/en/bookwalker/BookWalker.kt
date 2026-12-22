package eu.kanade.tachiyomi.extension.en.bookwalker

import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.e4p.E4PInterceptor
import keiyoushi.lib.e4p.E4PManifestReader
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseAsProto
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toRequestBodyProto
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Source
abstract class BookWalker :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    private val useLatestThumbnail get() = preferences.getBoolean(PREF_LATEST_THUMBNAIL, false)

    // Last renewed chapter, so its other pages reuse the token
    private var renewal: Renewal? = null

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::renewExpiredToken)
        addInterceptor(E4PInterceptor())
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = search(page, sort = SortDto(SORT_POPULAR))

    override suspend fun getLatestMangaList(page: Int): MangasPage = search(page, sort = SortDto(SORT_NEWEST))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = search(
        page,
        query = query,
        sort = filters.firstInstanceOrNull<SortFilter>()?.sort ?: SortDto(SORT_RELEVANCE),
        filters = listOfNotNull(filters.firstInstanceOrNull<GenreFilter>()?.toFilterDto()),
    )

    private suspend fun search(
        page: Int,
        query: String? = null,
        sort: SortDto,
        filters: List<FilterDto> = emptyList(),
    ): MangasPage {
        val body = SearchRequestDto(
            limitOffset = LimitOffsetDto(PAGE_SIZE, PAGE_SIZE * (page - 1)),
            query = query,
            sort = sort,
            formats = listOf(FORMAT_MANGA),
            filters = filters,
            searchDomain = SearchDomainDto(),
        )
        val response = client.post(api("CollectionService/SearchV2"), Fetch.XHR, body.toProtoBody())
            .parseAsProto<SearchResponseDto>()
        val count = response.countInfo
        return MangasPage(
            response.results.items.map { it.series.toSManga(LISTING_THUMBNAIL_SIZE) },
            count.totalCount > count.offset + count.limit,
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "series") return null
        val id = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga.create().apply { this.url = "/series/$id/" }
        return fetchDetails(manga).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchDetails(manga) else manga },
        chapters = { if (fetchChapters) fetchChapters(manga) else chapters },
    )

    private suspend fun fetchDetails(manga: SManga): SManga = coroutineScope {
        val volumes = async { if (useLatestThumbnail) fetchChildren(manga, CHILDREN_VOLUMES) else emptyList() }
        val details = client.post(api("ContentService/Details"), Fetch.XHR, IdRequestDto(manga.seriesId).toProtoBody())
            .parseAsProto<DetailsResponseDto>()
        details.toSManga(DETAILS_THUMBNAIL_SIZE, baseUrl).apply {
            volumes.await().mapNotNull { it.thumbnail }.lastOrNull()?.let {
                thumbnailUrl = it.imageUrl(DETAILS_THUMBNAIL_SIZE)
            }
        }
    }

    private suspend fun fetchChapters(manga: SManga): List<SChapter> = coroutineScope {
        val volumes = async { fetchChildren(manga, CHILDREN_VOLUMES) }
        val chapters = async { fetchChildren(manga, CHILDREN_CHAPTERS) }
        volumes.await().toSChapters(isVolume = true) + chapters.await().toSChapters(isVolume = false)
    }

    private suspend fun fetchChildren(manga: SManga, type: Int): List<ChildDto> = client.post(
        api("ContentService/Children"),
        Fetch.XHR,
        ChildrenRequestDto(manga.seriesId, type).toProtoBody(),
    ).parseAsProto<ChildrenResponseDto>().items

    private fun List<ChildDto>.toSChapters(isVolume: Boolean): List<SChapter> {
        val shown = preferences.getString(PREF_SHOWN_CHAPTERS, SHOW_OBTAINABLE)!!
        return mapNotNull { child ->
            val suffix = when {
                !child.release.isAvailable -> return@mapNotNull null
                !child.release.isReleased -> if (shown == SHOW_ALL) " $PREORDER_ICON" else return@mapNotNull null
                child.isOwned -> ""
                child.price == 0 -> " $FREE_ICON"
                shown == SHOW_OWNED -> return@mapNotNull null
                else -> " $PURCHASE_ICON"
            }
            SChapter.create().apply {
                url = "/read/${child.readId.removePrefix("PRD_")}/${child.slug}"
                name = child.title + suffix
                child.number.number.toDoubleOrNull()?.let { number = it }
                if (isVolume) volume = child.number.number.toIntOrNull()
                dateUpload = child.release.date.seconds * 1000
            }
        }.asReversed()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val readId = chapterUrl.toHttpUrl().pathSegments[1]
        val response = client.post(api("ReadService/Open"), Fetch.XHR, OpenRequestDto("PRD_$readId").toProtoBody(), ensureSuccess = false)
        if (!response.isSuccessful) {
            response.close()
            if (response.code == 400) throw Exception(LOGIN_MESSAGE)
            throw HttpException(response.code)
        }
        val details = response.parseAsProto<OpenResponseDto>().details
        val manifestUrl = details.manifestUrl.toHttpUrl()
        val reader = E4PManifestReader(client, headers)
        val pages = when (details.mimeType) {
            "application/vnd.e4p.prpb+deflate+vnd.e4p.qst" -> reader.extractPagesFromEncryptedManifest(manifestUrl)
            "application/vnd.e4p.prpb" -> reader.extractPagesFromUnencryptedManifest(manifestUrl)
            else -> throw Exception("Unknown manifest type ${details.mimeType}")
        }
        return pages.map { Page(it.index, url = chapterUrl, imageUrl = it.imageUrl) }
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .tag(ReadId::class.java, page.url.toHttpUrlOrNull()?.let { ReadId(it.pathSegments[1]) })
        .build()

    // Page urls carry a delivery token that expires after two hours
    private fun renewExpiredToken(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val readId = request.tag(ReadId::class.java) ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (response.code != 410) return response
        response.close()

        val manifestUrl = freshManifestUrl(chain, readId.value)
        val url = request.url.newBuilder().apply {
            manifestUrl.queryParameterNames.forEach { setQueryParameter(it, manifestUrl.queryParameter(it)) }
        }.build()
        return chain.proceed(request.newBuilder().url(url).build())
    }

    @Synchronized
    private fun freshManifestUrl(chain: Interceptor.Chain, readId: String): HttpUrl {
        renewal?.let {
            if (it.readId == readId && Clock.System.now() - it.time < RENEWAL_REUSE) return it.manifestUrl
        }
        val request = Request.Builder()
            .url(api("ReadService/Open"))
            .headers(headers)
            .post(OpenRequestDto("PRD_$readId").toProtoBody())
            .fetch(Fetch.XHR)
            .build()
        val manifestUrl = chain.proceed(request).use { response ->
            if (response.code == 400) throw IOException(LOGIN_MESSAGE)
            if (!response.isSuccessful) throw IOException("HTTP error ${response.code}")
            response.parseAsProto<OpenResponseDto>().details.manifestUrl.toHttpUrl()
        }
        renewal = Renewal(readId, manifestUrl, Clock.System.now())
        return manifestUrl
    }

    private class ReadId(val value: String)

    private class Renewal(val readId: String, val manifestUrl: HttpUrl, val time: Instant)

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.post(
        api("ContentService/SearchHeader"),
        Fetch.XHR,
        ByteArray(0).toRequestBody(PROTO_MEDIA_TYPE),
    ).parseAsProto<SearchHeaderResponseDto>().genres.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<FilterOptionsDto>() ?: return FilterList(SortFilter())
        return FilterList(
            SortFilter(),
            GenreFilter(genres.filterType, genres.options),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_LATEST_THUMBNAIL
            title = "Use latest volume cover for thumbnail"
            summary = "This does not affect browsing or series that don't have any volumes."
            setDefaultValue(false)
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = PREF_SHOWN_CHAPTERS
            title = "Shown chapters"
            entries = arrayOf("Owned and free", "Obtainable", "All, including pre-orders")
            entryValues = arrayOf(SHOW_OWNED, SHOW_OBTAINABLE, SHOW_ALL)
            summary = "%s"
            setDefaultValue(SHOW_OBTAINABLE)
        }.also(screen::addPreference)
    }

    private fun api(method: String) = "$baseUrl/api/kyon/kyon.v1.$method"

    private val SManga.seriesId get() = "CNT_" + getMangaUrl(this).toHttpUrl().pathSegments[1]

    // The API expects application/proto rather than application/protobuf
    private inline fun <reified T : Any> T.toProtoBody(): RequestBody = toRequestBodyProto(PROTO_MEDIA_TYPE)

    companion object {
        private const val PAGE_SIZE = 60
        private const val LOGIN_MESSAGE = "Log in via WebView and buy this chapter to read it"
        private val RENEWAL_REUSE = 1.hours
        private const val LISTING_THUMBNAIL_SIZE = 720
        private const val DETAILS_THUMBNAIL_SIZE = 1200

        private const val FORMAT_MANGA = 1
        private const val CHILDREN_VOLUMES = 1
        private const val CHILDREN_CHAPTERS = 2

        private const val PURCHASE_ICON = "💵"
        private const val PREORDER_ICON = "🕑"
        private const val FREE_ICON = "🎁"

        private const val PREF_LATEST_THUMBNAIL = "useLatestThumbnail"
        private const val PREF_SHOWN_CHAPTERS = "filterChapters"
        private const val SHOW_OWNED = "owned"
        private const val SHOW_OBTAINABLE = "obtainable"
        private const val SHOW_ALL = "all"

        private val PROTO_MEDIA_TYPE = "application/proto".toMediaType()
    }
}
