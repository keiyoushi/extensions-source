package eu.kanade.tachiyomi.extension.ja.pixivcomic

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.publus.PublusContent
import keiyoushi.lib.publus.PublusInterceptor
import keiyoushi.lib.publus.fetchPages
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.IOException

@Source
abstract class PixivComic :
    KeiSource(),
    ConfigurableSource {
    private val apiUrl get() = "$baseUrl/api/app"
    private val viewerUrl get() = "https://comic-store-viewer.pixiv.net/api"
    private val preferences by getPreferencesLazy()
    private val pageSize = 30

    // since there's no page option for popular manga, we use this as storage storing manga id
    private val alreadyLoadedPopularMangaIds = mutableSetOf<Int>()

    private var serialSearchHasMore = true
    private var storeSearchHasMore = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(PublusInterceptor())
        addInterceptor {
            val request = it.request()
            val response = it.proceed(request)
            if (response.code == 400 && request.url.pathSegments.last() == "master") {
                throw IOException("Log in via WebView and purchase this volume to read.")
            }
            response
        }
    }

    override fun Headers.Builder.configureHeaders() = set("X-Requested-With", "pixivcomic")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        if (page == 1) alreadyLoadedPopularMangaIds.clear()
        val count = pageSize * page
        val url = "$apiUrl/rankings/popularity".toHttpUrl().newBuilder()
            .addQueryParameter("label", "総合")
            .addQueryParameter("count", count.toString())
            .build()

        val ranking = client.get(url, Fetch.XHR).parseAs<ApiResponse<PopularResponse>>().data.ranking
        val mangas = ranking
            .filter { alreadyLoadedPopularMangaIds.add(it.id) }
            .map { it.toSManga() }

        return MangasPage(mangas, mangas.isNotEmpty() && ranking.size >= count)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = "$apiUrl/works/recent_updates/v2".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .build()
        return client.get(url, Fetch.XHR).toMangasPage()
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = coroutineScope {
        if (query.isBlank()) {
            val tag = filters.firstInstanceOrNull<TagsFilter>()?.state?.trim()?.removePrefix("#")
            val category = filters.firstInstanceOrNull<CategoryFilter>()?.selected
            val url = if (!tag.isNullOrEmpty()) {
                "$apiUrl/tags".toHttpUrl().newBuilder()
                    .addPathSegment(tag)
                    .addPathSegments("works/v2")
                    .addQueryParameter("page", page.toString())
                    .build()
            } else {
                "$apiUrl/categories".toHttpUrl().newBuilder()
                    .addPathSegment(category.orEmpty())
                    .addPathSegment("works")
                    .addQueryParameter("page", page.toString())
                    .build()
            }
            return@coroutineScope client.get(url, Fetch.XHR).toMangasPage()
        }

        if (page == 1) {
            serialSearchHasMore = true
            storeSearchHasMore = true
        }

        val serial = if (serialSearchHasMore) {
            async {
                val url = "$apiUrl/works/search/v2".toHttpUrl().newBuilder()
                    .addPathSegment(query)
                    .addQueryParameter("page", page.toString())
                    .build()
                client.get(url, Fetch.XHR).parseAs<ApiResponse<SeriesResponse>>().data
            }
        } else {
            null
        }
        val store = if (storeSearchHasMore) {
            async {
                val url = "$apiUrl/store/search/v2".toHttpUrl().newBuilder()
                    .addPathSegment(query)
                    .addQueryParameter("page", page.toString())
                    .build()
                client.get(url, Fetch.XHR).parseAs<ApiResponse<StoreSearchResponse>>().data
            }
        } else {
            null
        }

        val serialResult = serial?.await()
        val storeResult = store?.await()
        serialSearchHasMore = serialResult?.hasNextPage() ?: false
        storeSearchHasMore = storeResult?.hasNextPage() ?: false

        val mangas = serialResult?.officialWorks.orEmpty().map { it.toSManga() } + storeResult?.products.orEmpty().map { it.toSManga() }
        MangasPage(mangas, serialSearchHasMore || storeSearchHasMore)
    }

    private fun Response.toMangasPage(): MangasPage {
        val result = parseAs<ApiResponse<SeriesResponse>>()
        val mangas = result.data.officialWorks.map { it.toSManga() }
        return MangasPage(mangas, result.data.hasNextPage())
    }

    override val supportsFilterFetching = true

    override fun getFilterList(data: JsonElement?): FilterList {
        val categories = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            buildList {
                add(Filter.Header("Search query replaces the filters below!"))
                add(Filter.Header("Only one filter can be used at a time!"))
                add(TagsFilter())
                if (categories.isNotEmpty()) add(CategoryFilter(categories))
            },
        )
    }

    override suspend fun fetchFilterData() = client.get("$apiUrl/categories", Fetch.XHR).parseAs<ApiResponse<CategoryResponse>>().data.categories.map { it.name }.toJsonElement()

    override fun getMangaUrl(manga: SManga): String = if (manga.memo["store"]?.stringOrNull == "1") {
        "$baseUrl/store/products/${manga.url}"
    } else {
        "$baseUrl/works/${manga.url}"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        if (manga.memo["store"]?.stringOrNull == "1") {
            val product = try {
                fetchProduct(manga.url)
            } catch (_: Exception) {
                throw Exception("Log in via WebView and enable R-18 content at https://www.pixiv.net/settings/viewing")
            }
            return SMangaUpdate(
                product.product.toSManga(),
                product.variants
                    .filter { !hideLocked || !it.isLocked }
                    .map { it.toSChapter() },
            )
        }

        val officialWork = fetchOfficialWork(manga.url)

        return SMangaUpdate(
            manga = { if (fetchDetails) officialWork.toSManga() else manga },
            chapters = {
                if (fetchChapters) {
                    coroutineScope {
                        val episodes = async {
                            fetchEpisodes(manga.url)
                                .filter { !hideLocked || !it.isLocked }
                                .map { it.toSChapter() }
                        }
                        val volumes = async {
                            val storeProductKey = officialWork.storeProductKey
                            if (storeProductKey.isNullOrEmpty()) return@async emptyList()
                            try {
                                fetchVolumes(storeProductKey)
                                    .filter { !hideLocked || !it.isLocked }
                                    .map { it.toSChapter() }
                            } catch (_: Exception) {
                                emptyList()
                            }
                        }
                        episodes.await() + volumes.await()
                    }
                } else {
                    chapters
                }
            },
        )
    }

    private suspend fun fetchOfficialWork(mangaId: String): OfficialWork = client.get("$apiUrl/works/v5/$mangaId", Fetch.XHR).parseAs<ApiResponse<DetailsResponse>>().data.officialWork

    private suspend fun fetchEpisodes(mangaId: String): List<Episode> {
        val url = "$apiUrl/works/$mangaId/episodes/v2".toHttpUrl().newBuilder()
            .addQueryParameter("order", "desc")
            .build()
        return client.get(url, Fetch.XHR)
            .parseAs<ApiResponse<ChapterResponse>>()
            .data.episodes
            .mapNotNull { it.episode }
    }

    private suspend fun fetchVolumes(storeProductKey: String): List<Variant> {
        val url = "$apiUrl/store/products/$storeProductKey/variants/v3".toHttpUrl().newBuilder()
            .addQueryParameter("order", "desc")
            .addQueryParameter("view_type", "product_detail")
            .build()
        return client.get(url, Fetch.XHR, ensureSuccess = false)
            .parseAs<ApiResponse<VolumeResponse>>()
            .data.variants
    }

    private suspend fun fetchProduct(storeProductKey: String): ProductResponse = client.get("$apiUrl/store/products/v2/$storeProductKey", Fetch.XHR, ensureSuccess = false).parseAs<ApiResponse<ProductResponse>>().data

    override fun getChapterUrl(chapter: SChapter): String = if (chapter.url.any { it.isLetter() }) {
        "$baseUrl/store/viewers/${chapter.url}/master"
    } else {
        "$baseUrl/viewer/stories/${chapter.url}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.url.any { it.isLetter() }) {
            val authUrl = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).use { response ->
                generateSequence(response) { it.priorResponse }
                    .map { it.request.url }
                    .firstOrNull { it.queryParameter("u1") != null || it.queryParameter("u2") != null }
            }

            val cid = authUrl?.queryParameter("cid")
            val u1 = authUrl?.queryParameter("u1")
            val u2 = authUrl?.queryParameter("u2")
            val cUrl = "$viewerUrl/c".toHttpUrl().newBuilder()
                .addQueryParameter("cid", cid)
                .apply {
                    if (u1 != null) {
                        addQueryParameter("u1", u1)
                    }
                    if (u2 != null) {
                        addQueryParameter("u2", u2)
                    }
                }.build()

            val content = client.get(cUrl, Fetch.XHR).parseAs<PublusContent>()
            if (content.url.isNullOrEmpty()) {
                throw Exception("Log in via WebView and purchase this volume to read.")
            }

            return client.fetchPages(content.url!!, content.authInfo?.toAuth(), hashFilenames = false)
        }

        val salt = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).extractNextJs<PageProps>()?.salt.orEmpty()
        val (time, hash) = getTimeAndHash(salt)
        val header = headersBuilder()
            .add("X-Client-Time", time)
            .add("X-Client-Hash", hash)
            .build()
        val pages = client.get("$apiUrl/episodes/${chapter.url}/read_v4", header, Fetch.XHR)
            .parseAs<ApiResponse<ViewerResponse>>()
            .data.readingEpisode.pages
        if (pages.isNullOrEmpty()) {
            throw Exception("Log in via WebView and purchase this chapter to read.")
        }

        return pages.mapIndexed { i, page ->
            val url = page.url.toHttpUrl().newBuilder().removePathSegment(1).removePathSegment(0).build().toString()
            Page(i, imageUrl = url)
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
    }
}
