package eu.kanade.tachiyomi.extension.tr.dxdfansub

import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.call
import keiyoushi.network.fetch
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
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import kotlin.time.Duration.Companion.seconds

@Source
abstract class DxDFansub : KeiSource() {

    override val supportsRelatedMangas = true

    override val supportsFilterFetching = true

    override fun OkHttpClient.Builder.configureClient() = this
        .addInterceptor(PageInterceptor())
        .rateLimit(10, 15.seconds) { it.encodedPath.endsWith("/manifest") }

    override suspend fun getPopularMangaList(page: Int) = getSeries(page) { addQueryParameter("sort", "popular") }

    override suspend fun getLatestMangaList(page: Int) = getSeries(page) { addQueryParameter("sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getSeries(page) {
        if (query.isNotBlank()) addQueryParameter("search", query.trim())
        filters.filterIsInstance<ParameterFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getSeries(page: Int, parameters: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$API_URL/series".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .apply(parameters)
            .build()
        return client.get(url, Fetch.XHR).parseAs<SeriesPageDto>().toMangasPage()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = "$API_URL/series/${manga.url}"
        val series = client.get(url, Fetch.XHR).parseAs<SeriesDto>()
        return SMangaUpdate(
            manga = { series.toSManga() },
            chapters = {
                if (fetchChapters) client.get("$url/chapters", Fetch.XHR).parseAs<List<ChapterDto>>().map { it.toSChapter(series.needsLogin) } else chapters
            },
        )
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.url.replace("/", "/bolum/")}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga" || slug.isNullOrEmpty()) return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getRelatedMangaList(manga: SManga) = client
        .get("$API_URL/recommendations/series/${manga.url}/similar?limit=6", Fetch.XHR)
        .parseAs<SimilarDto>()
        .toSMangas()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val readerKey = ReaderKey()
        val request = Request.Builder()
            .url("$API_URL/chapters/${chapter.url}/manifest")
            .headers(headers)
            .header("X-Reader-Pub", readerKey.publicKey)
            .fetch(Fetch.XHR)
            .build()

        var response = client.call(request, ensureSuccess = false)
        if (response.code == 403) {
            val refusal = response.parseAs<RefusalDto>()
            val siteKey = refusal.sitekey ?: return emptyList()
            val answer = ChallengeDto(getTurnstileToken(getChapterUrl(chapter), siteKey), refusal.provider)
            client.post("$API_URL/chapters/challenge", Fetch.XHR, answer.toJsonRequestBody()).close()
            response = client.call(request)
        }
        if (!response.isSuccessful) {
            response.close()
            throw if (response.code == 401) IOException("Okumak için WebView üzerinden giriş yapın") else HttpException(response.code)
        }
        return response.parseAs<ManifestDto>().toPages(readerKey)
    }

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tur", Fetch.DOCUMENT).asJsoup()
        .select("a[href^=/tur/] h2")
        .eachText()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            StatusFilter(),
            TypeFilter(),
            data?.parseAs<List<String>>()?.let { GenreFilter(it) },
        ),
    )
}

internal const val API_URL = "https://api.dxdfansub.com/api"
