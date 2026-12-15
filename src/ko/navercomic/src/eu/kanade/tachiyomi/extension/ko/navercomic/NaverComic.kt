package eu.kanade.tachiyomi.extension.ko.navercomic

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Clock

private val dateFormat = DateTimeFormatter.ofPattern("yy.M.d", Locale.ROOT)
private val seoulZone = ZoneId.of("Asia/Seoul")

@Source
abstract class NaverComic : KeiSource() {

    private val mType: String get() = when (name) {
        "Naver Webtoon Best Challenge" -> "bestChallenge"
        "Naver Webtoon Challenge" -> "challenge"
        else -> "webtoon"
    }

    private val isChallenge: Boolean get() = mType != "webtoon"

    private val mobileUrl get() = "https://m.${baseUrl.toHttpUrl().host}"

    // 1.4 stored absolute m.comic.naver.com URLs for entries added from popular/latest
    private fun SManga.titleId() = baseUrl.toHttpUrl().resolve(url)!!.queryParameter("titleId")!!

    private fun apiUrl(path: String, vararg query: Pair<String, Any>) = "$baseUrl/api/$path".toHttpUrl().newBuilder()
        .apply { query.forEach { (name, value) -> addQueryParameter(name, value.toString()) } }
        .build()

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/$mType/list".toHttpUrl().newBuilder()
        .addQueryParameter("titleId", manga.titleId())
        .build()
        .toString()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("m.") != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != mType) return null
        val titleId = url.queryParameter("titleId")?.takeIf { it.toIntOrNull() != null } ?: return null
        return fetchManga(titleId).apply { initialized = true }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = if (isChallenge) {
        client.get(apiUrl("$mType/list", "order" to "VIEW", "page" to page), Fetch.XHR).let(::parseMangaList)
    } else {
        client.get(weekdayUrl("ALL_READER"), Fetch.DOCUMENT).let(::parseMangaList)
    }

    private fun weekdayUrl(sort: String) = "$mobileUrl/$mType/weekday".toHttpUrl().newBuilder()
        .addQueryParameter("sort", sort)
        .build()

    private fun parseMangaList(response: Response): MangasPage {
        return if (isChallenge) {
            val apiResponse = response.parseAs<ApiMangaChallengeResponse>()
            val mangas = apiResponse.toSMangas(mType)

            val hasNextPage = apiResponse.pageInfo?.nextPage?.let { it != 0 } ?: mangas.isNotEmpty()
            MangasPage(mangas, hasNextPage)
        } else {
            val document = response.asJsoup()
            val mangas = document.select(".list_toon > [class='item ']").mapNotNull { element ->
                val url = element.selectFirst("a")?.absUrl("href") ?: return@mapNotNull null
                val title = element.selectFirst("strong")?.text() ?: return@mapNotNull null

                SManga(
                    url = getUrlWithoutDomain(url),
                    title = title,
                    thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
                    author = element.selectFirst("span.author")?.text()?.split(" / ")?.joinToString(),
                )
            }
            MangasPage(mangas, false)
        }
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = if (isChallenge) {
        client.get(apiUrl("$mType/list", "order" to "UPDATE", "page" to page), Fetch.XHR).let(::parseMangaList)
    } else {
        client.get(weekdayUrl("UPDATE"), Fetch.DOCUMENT).let(::parseMangaList)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val result = client.get(apiUrl("search/$mType", "keyword" to query, "page" to page), Fetch.XHR)
            .parseAs<ApiMangaSearchResponse>()
        return MangasPage(result.toSMangas(mType), result.hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val titleId = manga.titleId()

        return SMangaUpdate(
            manga = {
                if (fetchDetails) {
                    fetchManga(titleId).apply { url = manga.url }
                } else {
                    manga
                }
            },
            chapters = { if (fetchChapters) fetchChapterList(titleId) else chapters },
        )
    }

    private suspend fun fetchManga(titleId: String) = client.get(apiUrl("article/list/info", "titleId" to titleId), Fetch.XHR)
        .parseAs<Manga>()
        .toSManga(mType)

    private suspend fun fetchChapterList(titleId: String): List<SChapter> {
        val chapters = mutableListOf<SChapter>()
        var page = 1

        while (true) {
            val result = client.get(apiUrl("article/list", "titleId" to titleId, "page" to page), Fetch.XHR)
                .parseAs<ApiMangaChapterListResponse>()

            chapters.addAll(
                result.articleList.map { chapter ->
                    chapter.toSChapter(mType, result.titleId, ::parseChapterDate)
                },
            )

            if (!result.hasNextPage) break

            page = result.pageInfo.nextPage
        }

        return chapters
    }

    private fun parseChapterDate(date: String): Long = if (date.contains(":")) {
        Clock.System.now().toEpochMilliseconds()
    } else {
        dateFormat.tryParseDate(date, seoulZone)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()

        var urls = document.select(".wt_viewer img").map { it.absUrl("src") }
        if (urls.isEmpty()) {
            urls = document.select(".toon_view_lst img.toon_image").map {
                it.absUrl("data-src").ifEmpty { it.absUrl("src") }
            }
        }

        // One track per episode, played from the first page
        val music = document.selectFirst("audio#bgmPlayer source[src]")?.absUrl("src")?.takeIf { it.isNotEmpty() }

        return urls.mapIndexed { index, url -> Page(index, imageUrl = url, musicKey = music) }
    }
}
