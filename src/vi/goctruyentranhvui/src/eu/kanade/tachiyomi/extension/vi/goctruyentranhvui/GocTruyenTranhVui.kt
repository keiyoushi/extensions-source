package eu.kanade.tachiyomi.extension.vi.goctruyentranhvui

import android.text.InputType
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.getLocalStorage
import keiyoushi.utils.getPreferences
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import kotlin.text.isNotBlank
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

@Source
abstract class GocTruyenTranhVui :
    KeiSource(),
    ConfigurableSource {
    private val apiUrl get() = "$baseUrl/api/v2"

    private val preferences = getPreferences()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        addInterceptor(::authInterceptor)
        rateLimit(1, 2.seconds) {
            it.host == baseUrl.toHttpUrl().host && it.encodedPath.startsWith("/api/")
        }
    }

    private val xhrHeaders: Headers
        get() = headersBuilder()
            .set("X-Requested-With", "XMLHttpRequest")
            .build()

    private fun authInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()

        if (!request.url.encodedPath.startsWith("/api/")) {
            return chain.proceed(request)
        }

        val token = tokenCache

        return chain.proceed(
            request.newBuilder().apply {
                header("X-Requested-With", "XMLHttpRequest")

                token?.let {
                    header("Authorization", it)
                }
            }.build(),
        )
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(
            SortByList(getSortByList()).apply {
                state[0].state = true
            },
        ),
    )

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(
            SortByList(getSortByList()).apply {
                state[3].state = true
            },
        ),
    )

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        getToken()
        val url = apiUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("search")
            addQueryParameter("p", (page - 1).toString())
            if (query.isNotEmpty()) addQueryParameter("searchValue", query)
            for (filter in filters) {
                if (filter is FilterGroup) {
                    for (checkbox in filter.state) {
                        if (checkbox.state) addQueryParameter(filter.query, checkbox.id)
                    }
                }
            }
        }.build()

        return parseMangaPage(client.get(url, xhrHeaders, Fetch.XHR))
    }

    private fun parseMangaPage(response: Response): MangasPage {
        val res = response.parseAs<ResultDto<ListingDto>>()
        val result = res.result ?: throw Exception(res.errorMessage ?: "Lỗi tải danh sách")
        val hasNextPage = result.next
        return MangasPage(result.data.map { it.toSManga(baseUrl) }, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrlOrNull()?.host) return null
        if (url.pathSegments.size < 2 || url.pathSegments[0] != "truyen") return null
        return try {
            parseMangaDetails(client.get(url, Fetch.DOCUMENT).asJsoup(), url).apply {
                initialized = true
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null
        }
    }

    // =========================== Manga Details ============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = {
            if (fetchDetails) {
                client.get(getMangaUrl(manga).toHttpUrl(), Fetch.DOCUMENT).use { response ->
                    parseMangaDetails(response.asJsoup(), response.request.url, manga.url)
                }
            } else {
                manga
            }
        },
        chapters = {
            if (fetchChapters) parseChapterList(manga) else chapters
        },
    )

    private fun parseMangaDetails(document: Document, requestUrl: HttpUrl, existingUrl: String? = null): SManga {
        val title = document.select(".v-card-title").text()
        val genres = document.select(".group-content > .v-chip-link").map { it.text() }
        val thumbnailUrl = document.selectFirst("img.image")?.absUrl("src")
        val status = parseStatus(document.selectFirst(".information-section .row:contains(Trạng thái) span")?.text())
        val author = document.selectFirst(".information-section .row:contains(Tác giả) span")?.text()
        val description = MarkdownDescription.Builder()
            .description(document.selectFirst(".v-card-text"))
            .build()
        val altTitles = document.select(".information-section .other-name")
            .flatMap { it.text().split('/', '|') }
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.equals(title.trim(), ignoreCase = true) }
            .distinct()

        val script = document.select("script").firstOrNull { it.data().contains("const comic = {") }?.data()
        val id = script?.let { COMIC_ID_REGEX.find(it)?.groupValues?.get(1) }
            ?: document.selectFirst("#comic-id-comment")?.attr("value")
            ?: throw Exception("Không tìm thấy ID truyện")
        val nameEn = script?.let { COMIC_NAME_EN_REGEX.find(it)?.groupValues?.get(1) }
            ?: requestUrl.pathSegments.getOrNull(1)
            ?: throw Exception("Không tìm thấy Slug truyện")

        val ratingScore = ratingRegex.find(document.selectFirst(".rating")?.text().orEmpty())
            ?.groupValues
            ?.get(1)
            ?.replace(',', '.')
            ?.toDoubleOrNull()
        val ratingVotes = document.statByTitle("Lượt đánh giá")

        return SManga(
            url = existingUrl ?: "$id:$nameEn",
            title = title,
            thumbnailUrl = thumbnailUrl,
            author = author?.takeUnless { it.isBlank() || it.equals("Updating", ignoreCase = true) },
            status = status,
            description = description,
            genres = genres,
            altTitles = altTitles,
            rating = SManga.Rating.of(ratingScore, 5, ratingVotes),
            stats = SManga.Stats(
                views = document.statByTitle("Lượt xem"),
                followers = document.statByTitle("Lượt theo dõi"),
            ),
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
        )
    }

    private fun Document.statByTitle(title: String): Long? = selectFirst(".icon-group [title='$title'] .text-caption")
        ?.text()
        ?.parseCount()

    private val ratingRegex = Regex("""([0-9]+(?:[.,][0-9]+)?)\s*/\s*5""")

    private suspend fun parseChapterList(manga: SManga): List<SChapter> {
        val mangaId = manga.url.substringBefore(':')
        val slug = manga.url.substringAfter(':')
        val result = client.get("$baseUrl/api/comic/$mangaId/chapter?limit=-1", xhrHeaders, Fetch.XHR)
            .parseAs<ResultDto<ChapterListDto>>()

        val chapters = result.result?.chapters ?: throw Exception(result.errorMessage ?: "Phiên làm việc đã hết hạn, vui lòng tải lại.")

        return chapters.map { it.toSChapter(slug) }
    }

    private fun parseStatus(status: String?) = when {
        status == null -> SManga.Status.UNKNOWN
        status.contains("Đang thực hiện", ignoreCase = true) -> SManga.Status.ONGOING
        status.contains("Hoàn thành", ignoreCase = true) -> SManga.Status.COMPLETED
        else -> SManga.Status.UNKNOWN
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/truyen/${manga.url.substringAfter(':')}"

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = chapter.url
        val slug = url.substringAfter("/truyen/").substringBefore("/chuong-")
        val numberChapter = url.substringAfter("/chuong-").substringBefore("#")
        val script = javaClass.getResource("/assets/reader.js")!!.readText()
        val imageUrls = runWebView(timeout = 30.seconds) {
            userAgent = headers["User-Agent"]!!

            var lastUrls = emptyList<String>()
            var lastPageHeight = 0
            var lastProbeCount = 0
            var stableCount = 0
            var pollAttempts = 0

            poll(250.milliseconds) {
                pollAttempts++
                evaluateJs(script) { jsonResult ->
                    val res = jsonResult.parseAs<WebViewResultDto>()

                    if (res.needLogin) {
                        reject(Exception("Để đọc chương này bạn cần đăng nhập trong WebView!"))
                    } else if (res.urls.isNotEmpty()) {
                        if (res.urls == lastUrls && res.pageHeight == lastPageHeight) {
                            stableCount++
                            if (stableCount >= 10) {
                                if (res.urls.size != lastProbeCount) {
                                    lastProbeCount = res.urls.size
                                    stableCount = 0
                                    // The site queues each image batch only after another scroll event near the end.
                                    evaluateJs("window.scrollBy(0, -Math.max(window.innerHeight * 4, 1))") {}
                                } else if (res.done || stableCount >= 20) {
                                    resolve(res.urls)
                                }
                            }
                        } else {
                            lastUrls = res.urls
                            lastPageHeight = res.pageHeight
                            stableCount = 0
                        }
                    } else {
                        lastUrls = res.urls
                        lastPageHeight = res.pageHeight
                        stableCount = 0
                    }

                    if (res.urls.isEmpty() && pollAttempts >= 48) {
                        reject(Exception("Không thể giải mã dữ liệu từ WebView!"))
                    }
                }
            }

            loadUrl("$baseUrl/truyen/$slug/chuong-$numberChapter")
        }

        return imageUrls.mapIndexed { i, imgUrl ->
            Page(i, imageUrl = if (imgUrl.startsWith("/image/")) baseUrl + imgUrl else imgUrl)
        }
    }

    private var tokenCache: String? = null
    private var tokenChecked = false

    private suspend fun getToken(): String? {
        if (tokenChecked) return tokenCache

        preferences.getString(CUSTOM_TOKEN, null)
            ?.takeIf(String::isNotBlank)
            ?.also {
                tokenCache = it
                tokenChecked = true
                return it
            }

        tokenCache = runCatching { getLocalStorage(baseUrl, "Authorization") }.onFailure {
            if (it is CancellationException) {
                currentCoroutineContext().ensureActive()
            }
        }.getOrNull()
            ?.takeIf(String::isNotBlank)
        tokenChecked = true
        return tokenCache
    }

    // ============================== Filters ===============================
    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        getToken()
        return client.get("$baseUrl/api/category", xhrHeaders, Fetch.XHR).parseAs()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data
            ?.parseAs<ResultDto<List<CategoryDto>>>()
            ?.result
            .orEmpty()
            .map(CategoryDto::toOption)

        val filters = mutableListOf(
            StatusList(getStatusList()),
            SortByList(getSortByList()),
        )

        if (genres.isNotEmpty()) {
            filters += GenreList(genres)
        }

        return FilterList(filters)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = CUSTOM_TOKEN
            title = "Authorization Token"
            summary = "Enter token manually"
            dialogTitle = "Authorization Token"
            setOnBindEditTextListener {
                it.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            }
            setOnPreferenceChangeListener { _, newValue ->
                val token = newValue as String
                tokenCache = token.takeIf(String::isNotBlank)
                tokenChecked = true
                true
            }
        }.also(screen::addPreference)
    }

    companion object {
        private const val CUSTOM_TOKEN = "custom_token"
        private val COMIC_ID_REGEX = Regex("""id:\s*"([^"]+)"""")
        private val COMIC_NAME_EN_REGEX = Regex("""nameEn:\s*`([^`]+)`""")
    }
}
