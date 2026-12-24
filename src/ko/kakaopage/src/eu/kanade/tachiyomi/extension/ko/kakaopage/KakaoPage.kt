package eu.kanade.tachiyomi.extension.ko.kakaopage

import android.util.Base64
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.aesGcm
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getLongOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.TimeMark
import kotlin.time.TimeSource

@Source
abstract class KakaoPage : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::loadImage)

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, ListFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, ListFilter.LATEST)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotBlank()) {
        getMangaList(
            page,
            "api/v2/search/series",
            "keyword" to query.trim(),
            "is_complete" to (filters.firstInstanceOrNull<CompletedFilter>()?.state == true).toString(),
            "sort_type" to (filters.firstInstanceOrNull<SortFilter>()?.selected ?: "ACCURACY"),
            "size" to "25",
        )
    } else {
        getMangaList(
            page,
            filters.firstInstanceOrNull<ListFilter>()?.selected ?: ListFilter.POPULAR,
            filters.firstInstanceOrNull<GenreFilter>()?.selected ?: "0",
        )
    }

    private suspend fun getMangaList(page: Int, list: ListOption, genre: String = "0"): MangasPage = getMangaList(page, "view/${list.path}", "subcategory_uid" to genre, *list.params)

    private suspend fun getMangaList(page: Int, path: String, vararg params: Pair<String, String>): MangasPage {
        val url = "$API_URL/$path".toHttpUrl().newBuilder()
            .addQueryParameter("category_uid", WEBTOON.toString())
            .addQueryParameter("page", (page - 1).toString())
        params.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return getResult<MangaListDto>(url.build().toString()).toMangasPage()
    }

    private suspend inline fun <reified T> getResult(url: String): T = client.get(url, Fetch.XHR).parseAs<ResultDto<T>>().get()

    private suspend fun getAbout(seriesId: String) = getResult<AboutDto>("$API_URL/api/v1/content/about?series_id=$seriesId")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/content/${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "content") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.toLongOrNull() != null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) getChapterList(manga.url) else chapters },
    )

    private suspend fun getMangaDetails(id: String): SManga = coroutineScope {
        val about = async { getAbout(id) }
        val overview = getResult<OverviewDto>("$API_URL/api/v1/content/overview?series_id=$id").content
        // A link may lead to a novel
        check(overview.isWebtoon) { "웹툰만 지원합니다" }
        overview.toSManga(about.await())
    }

    private suspend fun getChapterList(id: String): List<SChapter> = getResult<ChapterListDto>("$API_URL/api/v2/content/product/list?series_id=$id&cursor_index=0&window_size=9999").toSChapters(id)

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = coroutineScope {
        val about = async { getAbout(manga.url) }
        val recommendations = getResult<RecommendationsDto>("$API_URL/api/v2/content/recommend?series_id=${manga.url}")
        (about.await().editions + recommendations.series)
            .filter { it.isWebtoon }
            .map { it.toSManga() }
            .distinctBy { it.url }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/content/${chapter.memo.getString("series")}/viewer/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val opensAt = chapter.memo.getLongOrNull("opensAt")
        if (opensAt == null || opensAt > Clock.System.now().toEpochMilliseconds()) return emptyList()
        return getImages(chapter.memo.getString("series"), chapter.url).mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    private suspend fun getImages(seriesId: String, chapterId: String): List<String> = client.get("$API_URL/api/v1/viewer/data?series_id=$seriesId&product_id=$chapterId", Fetch.XHR)
        .parseAs<ViewerDto>()
        .images()
        .mapIndexed { index, image -> "${image.url}#$seriesId,$chapterId,$index,${image.key}" }

    private fun loadImage(chain: Interceptor.Chain): Response {
        var request = chain.request()
        val (seriesId, chapterId, index) = request.url.fragment?.split(",") ?: return chain.proceed(request)
        var response = chain.proceed(request)
        if (response.code == 410) {
            response.close()
            request = request.newBuilder().url(renewedImages(seriesId, chapterId)[index.toInt()]).build()
            response = chain.proceed(request)
        }
        if (!response.isSuccessful) return response

        val key = Base64.decode(request.url.fragment!!.substringAfterLast(","), Base64.URL_SAFE)
        val data = response.body.bytes()
        val image = aesGcm(key, data.copyOf(IV_SIZE)).doFinal(data, IV_SIZE, data.size - IV_SIZE)
        return response.newBuilder().body(image.toResponseBody(response.body.contentType())).build()
    }

    private var renewed: RenewedImages? = null

    @Synchronized
    private fun renewedImages(seriesId: String, chapterId: String): List<String> {
        renewed?.takeIf { it.chapterId == chapterId && it.time.elapsedNow() < 1.hours }?.let { return it.images }
        val images = try {
            runBlocking { getImages(seriesId, chapterId) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
        renewed = RenewedImages(chapterId, TimeSource.Monotonic.markNow(), images)
        return images
    }

    private class RenewedImages(val chapterId: String, val time: TimeMark, val images: List<String>)

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = getResult<GenreListDto>("$API_URL/view/v1/landing/genre?category_uid=$WEBTOON")
        .genres
        .map { it.name to it.param }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            ListFilter(),
            data?.parseAs<List<Pair<String, String>>>()?.let { GenreFilter(it) },
            Filter.Separator(),
            SortFilter(),
            CompletedFilter(),
        ),
    )

    companion object {
        private const val API_URL = "https://bff-page.kakao.com/api/gateway"
        private const val IV_SIZE = 12
    }
}
