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
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException

@Source
abstract class PixivComic :
    KeiSource(),
    ConfigurableSource {
    private val apiUrl get() = "$baseUrl/api/app"
    private val viewerUrl get() = "https://comic-store-viewer.${baseUrl.toHttpUrl().topPrivateDomain()}/api"
    private val preferences by getPreferencesLazy()
    private val pageSize = 30

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(PublusInterceptor())
        addInterceptor(GridShuffleInterceptor())
        addInterceptor {
            val request = it.request()
            val response = it.proceed(request)
            if (response.code == 400 && request.url.pathSegments.last() == "master") {
                throw IOException("WebViewでログインし、この巻を購入してください。")
            }
            response
        }
    }

    override fun Headers.Builder.configureHeaders() = set("X-Requested-With", "pixivcomic")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val count = pageSize * page
        val url = "$apiUrl/rankings/popularity".toHttpUrl().newBuilder()
            .addQueryParameter("label", "総合")
            .addQueryParameter("count", count.toString())
            .build()

        val ranking = client.get(url, Fetch.XHR).parseAs<ApiResponse<PopularResponse>>().data.ranking
        return MangasPage(ranking.map { it.toSManga() }, ranking.size >= count)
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

        val serial = async {
            val url = "$apiUrl/works/search/v2".toHttpUrl().newBuilder()
                .addPathSegment(query)
                .addQueryParameter("page", page.toString())
                .build()
            client.get(url, Fetch.XHR).parseAs<ApiResponse<SeriesResponse>>().data
        }
        val store = async {
            val url = "$apiUrl/store/search/v2".toHttpUrl().newBuilder()
                .addPathSegment(query)
                .addQueryParameter("page", page.toString())
                .build()
            client.get(url, Fetch.XHR).parseAs<ApiResponse<StoreSearchResponse>>().data
        }
        val serialResult = serial.await()
        val storeResult = store.await()

        val mangas = serialResult.officialWorks.map { it.toSManga() } + storeResult.products.map { it.toSManga() }
        MangasPage(mangas, serialResult.hasNextPage() || storeResult.hasNextPage())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        val manga = when {
            segments[0] == "works" -> fetchOfficialWork(segments.getOrNull(1)?.takeIf { it.isNotEmpty() && it.all(Char::isDigit) } ?: return null).toSManga()
            segments[0] == "store" && segments.getOrNull(1) == "products" -> fetchProduct(segments.getOrNull(2) ?: return null).product.toSManga()
            else -> return null
        }
        return manga.apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = if (manga.isStoreProduct) {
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
        if (manga.isStoreProduct) {
            val product = try {
                fetchProduct(manga.url)
            } catch (_: Exception) {
                throw Exception("WebViewでログインし、pixivの設定でR-18作品の表示を有効にしてください。")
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

    override fun getChapterUrl(chapter: SChapter): String = if (chapter.isStoreVolume) {
        "$baseUrl/store/viewers/${chapter.url}/master"
    } else {
        "$baseUrl/viewer/stories/${chapter.url}"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.isStoreVolume) {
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
                throw Exception("WebViewでログインし、この巻を購入してください。")
            }

            return client.fetchPages(content.url!!, content.authInfo?.toAuth(), hashFilenames = false)
        }

        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val salt = document.extractNextJs<PageProps>()!!.salt
        val (time, hash) = getTimeAndHash(salt)
        val header = headersBuilder()
            .set("X-Client-Time", time)
            .set("X-Client-Hash", hash)
            .build()
        val pages = client.get("$apiUrl/episodes/${chapter.url}/read_v4", header, Fetch.XHR)
            .parseAs<ApiResponse<ViewerResponse>>()
            .data.readingEpisode.pages
        if (pages.isNullOrEmpty()) {
            throw Exception("WebViewでログインし、この話を購入してください。")
        }

        val shuffleSalt = if (pages.any { it.key != null }) fetchShuffleSalt(document) else null
        return pages.mapIndexed { i, page ->
            val url = page.url.toHttpUrl().newBuilder()
                .apply { if (page.key != null) fragment("${page.gridSize}:${page.key}:$shuffleSalt") }
                .build()
            Page(i, imageUrl = url.toString())
        }
    }

    // Reader chunks are immutable, served from the HTTP cache after the first read
    private suspend fun fetchShuffleSalt(document: Document): String {
        val scripts = document.select("script[src*=/_next/static/chunks/]").map { it.absUrl("src") }
        for (script in scripts.asReversed()) {
            val code = client.get(script, Fetch.SCRIPT.from(document.location()), cacheControl = CacheControl.Builder().build()).body.string()
            SHUFFLE_SALT_REGEX.find(code)?.let { return it.groupValues[1] }
        }
        throw Exception("ビューアーの仕様が変更されました。拡張機能を更新してください。")
    }

    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val shuffle = GridShuffleInterceptor.parseFragment(request.url) ?: return request
        return request.newBuilder()
            .header(GridShuffleInterceptor.KEY_HEADER, shuffle.key)
            .fetch(Fetch.XHR)
            .build()
    }

    override val supportsFilterFetching = true

    override fun getFilterList(data: JsonElement?): FilterList {
        val categories = data?.parseAs<List<String>>().orEmpty()
        return FilterList(
            buildList {
                add(Filter.Header("キーワード検索時はフィルターが無視されます"))
                add(Filter.Header("フィルターは一度に1つのみ使用できます"))
                add(TagsFilter())
                if (categories.isNotEmpty()) add(CategoryFilter(categories))
            },
        )
    }

    override suspend fun fetchFilterData() = client.get("$apiUrl/categories", Fetch.XHR).parseAs<ApiResponse<CategoryResponse>>().data.categories.map { it.name }.toJsonElement()

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "ロックされた話を非表示"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private val SManga.isStoreProduct get() = memo["store"]?.stringOrNull == "1"

    private val SChapter.isStoreVolume get() = url.any { it.isLetter() }

    private fun Response.toMangasPage(): MangasPage {
        val result = parseAs<ApiResponse<SeriesResponse>>()
        val mangas = result.data.officialWorks.map { it.toSManga() }
        return MangasPage(mangas, result.data.hasNextPage())
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private val SHUFFLE_SALT_REGEX = Regex("""gridsize,"([^"]+)",[\w$]+\.key""")
    }
}
