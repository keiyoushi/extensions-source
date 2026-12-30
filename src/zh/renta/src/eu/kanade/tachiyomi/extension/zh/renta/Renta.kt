package eu.kanade.tachiyomi.extension.zh.renta

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.Dispatcher
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import org.jsoup.nodes.Document

@Source
abstract class Renta :
    KeiSource(),
    ConfigurableSource {

    override val supportsRelatedMangas = true

    override val supportsFilterFetching = true

    private val preferences by getPreferencesLazy()

    private val showLocked get() = preferences.getBoolean(SHOW_LOCKED_PREF, false)

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(SignedImageInterceptor(::getImageUrls))
    }

    // With its own request slots: page images waiting for new links hold the reader host's
    private val readerClient by lazy { client.newBuilder().dispatcher(Dispatcher()).build() }

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, BEST_SELLING)

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page, NEWEST)

    // With locked volumes hidden, only series that have something to read
    private suspend fun browse(page: Int, sort: Map<String, String>) = search(
        SearchRequest(
            page = page - 1,
            sort = listOf(sort),
            prices = if (showLocked) emptyList() else listOf(FREE),
        ),
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = search(
        SearchRequest(
            page = page - 1,
            sort = listOf(filters.firstInstance<SortFilter>().value),
            query = query,
            prices = filters.firstInstance<PriceFilter>().selected,
            statuses = filters.firstInstance<StatusFilter>().selected,
            categories = filters.firstInstanceOrNull<CategoryFilter>()?.selected.orEmpty(),
            publisher = filters.firstInstanceOrNull<PublisherFilter>()?.value.orEmpty(),
            tags = filters.filterIsInstance<TagFilter>().flatMap { it.selected },
            adult = filters.firstInstance<AgeFilter>().selected.ifEmpty { AGES },
            // The site lists its vertical comics by this title prefix
            name = if (filters.firstInstance<VerticalFilter>().state) "直條式漫畫" else "",
        ),
    )

    private suspend fun search(request: SearchRequest): MangasPage {
        val response = postSearch(request.toJsonRequestBody()).parseAs<SearchResponse>()
        return MangasPage(response.records.map { it.toSManga(coverUrl) }, response.hasNextPage)
    }

    private suspend fun postSearch(body: RequestBody) = client.post("https://bff.$domain/search", Fetch.XHR, body)

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        val type = when (segments.firstOrNull()) {
            "item" -> "item"
            "title", "read", "smpl" -> "title"
            else -> return null
        }
        val id = segments.drop(1).firstOrNull { it != "comments" } ?: return null
        val document = client.get("$baseUrl/$type/$id", Fetch.DOCUMENT).asJsoup()
        return parseManga(document, document.volumes()).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/item/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val ownedIds = document.selectFirst("#price-place")!!.attr("data-price-result").parseAs<PriceResult>().ownedIds
        val volumes = document.volumes()
        val chapterList = volumes
            .filter { !it.isDiscontinued || it.id in ownedIds }
            .map { it.toSChapter(coverUrl, isOwned = it.id in ownedIds) }
            .filter { showLocked || it.contentAccess != SChapter.ContentAccess.Locked }
            .reversed()
        return SMangaUpdate(parseManga(document, volumes), chapterList)
    }

    private fun parseManga(document: Document, volumes: List<Volume>): SManga {
        // The series page's own tid; a volume page has that volume's instead
        val coverId = (volumes.firstOrNull { !it.isDiscontinued } ?: volumes.first()).id
        return document.islands("TitleAndInfo").first().parseAs<SeriesInfo>()
            .toSManga("$coverUrl/$coverId.jpg", volumes.first().detail)
    }

    private fun Document.volumes() = islands("TitleList2").first().parseAs<VolumeList>().volumes

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .islands("ItemList")
        .flatMap { it.parseAs<ItemList>().items }
        .filter { it.rank == null }
        .map { it.toSManga(coverUrl) }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/title/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val access = Access.valueOf(chapter.memo.getString("access"))
        if (access == Access.NONE) return emptyList()
        return getImageUrls(chapter.url, access)
            .mapIndexed { index, url -> Page(index, imageUrl = "$url#${chapter.url}/$access") }
    }

    private suspend fun getImageUrls(id: String, access: Access): List<String> {
        val readerUrl = "https://re-reader.$domain"
        val fetch = Fetch.XHR.from("$readerUrl/viewer/$id")
        val token = when (access) {
            Access.FREE -> readerToken("$readerUrl/auth/free-token/$id", headers, fetch)
            Access.OWNED -> {
                val login = client.get("$baseUrl/api/gateway/token.php", fetch).parseAs<AccessToken>().accessToken
                    ?: throw Exception("請先在 WebView 登入")
                readerToken("$readerUrl/auth/token/$id", bearer(login), fetch)
            }
            Access.SAMPLE, Access.NONE -> null
        }
        val manifestUrl = readerUrl.toHttpUrl().newBuilder()
            .addPathSegment("epub")
            .apply { if (token == null) addPathSegment("sample") }
            .addPathSegment(id)
            .addQueryParameter("caps", "avif,webp,jpeg")
            .build()
        return readerClient.get(manifestUrl, token?.let(::bearer) ?: headers, fetch).parseAs<Manifest>().pages.map { it.src }
    }

    // Refused once a free campaign or a rental has ended
    private suspend fun readerToken(url: String, headers: Headers, fetch: Fetch) = try {
        readerClient.get(url, headers, fetch).body.string()
    } catch (e: HttpException) {
        throw if (e.code == 403) Exception("此卷已無法閱讀，請重新整理章節列表並清除章節快取") else e
    }

    private fun bearer(token: String) = headersBuilder().set("Authorization", "Bearer $token").build()

    override suspend fun fetchFilterData(): JsonElement = postSearch(
        FilterRequest(listOf(CATEGORIES, PUBLISHERS, TAGS) + TAG_GROUPS.keys).toJsonRequestBody(),
    ).parseAs<FilterResponse>().aggregations.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = data?.parseAs<List<Aggregation>>().orEmpty()
            .associate { it.field to it.options }
        val tagGroups = TAG_GROUPS.mapNotNull { (field, name) -> options[field]?.let { TagFilter(name, it) } }
        val otherTags = options[TAGS]?.minus(TAG_GROUPS.keys.flatMap { options[it].orEmpty() }.toSet())
        return FilterList(
            listOfNotNull<Filter<*>>(
                SortFilter(),
                PriceFilter(freeOnly = !showLocked),
                StatusFilter(),
                AgeFilter(),
                VerticalFilter(),
                options[CATEGORIES]?.let(::CategoryFilter),
                options[PUBLISHERS]?.let(::PublisherFilter),
                otherTags?.let { TagFilter("標籤", it) },
            ) + tagGroups,
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "顯示付費卷"
            summary = "未購買的卷只能試閱"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private val coverUrl get() = "https://cover.$domain"

    private val domain get() = baseUrl.toHttpUrl().topPrivateDomain()!!

    companion object {
        private const val SHOW_LOCKED_PREF = "show_locked"
        private const val CATEGORIES = "category_name"
        private const val PUBLISHERS = "brand_name"
        private const val TAGS = "tags"
        private val TAG_GROUPS = mapOf(
            "tags_人物角色設定" to "人物角色設定",
            "tags_職業屬性" to "職業屬性",
            "tags_特殊" to "特殊",
        )
    }
}
