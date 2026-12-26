package eu.kanade.tachiyomi.extension.ja.dokiraw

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZonedDateTime

@Source
abstract class Dokiraw : KeiSource() {

    // Old domains redirect to the current one
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(
        client.get(baseUrl, Fetch.DOCUMENT).use { it.request.url.toString() },
    )

    override suspend fun getPopularMangaList(page: Int) = getMangaList("hot", page, perPage = 36)

    override suspend fun getLatestMangaList(page: Int) = getMangaList("search/manga", page) {
        addQueryParameter("status", "-1")
        addQueryParameter("sort", "15")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangaList("search/manga", page) {
        if (query.isNotBlank()) addQueryParameter("keyword", query)
        filters.firstInstanceOrNull<GenreFilter>()?.let { filter ->
            if (filter.state != 0) addQueryParameter("genre", filter.values[filter.state])
        }
    }

    private suspend fun getMangaList(
        path: String,
        page: Int,
        perPage: Int = 20,
        parameters: HttpUrl.Builder.() -> Unit = {},
    ): MangasPage {
        val url = "$baseUrl/$path".toHttpUrl().newBuilder()
            .apply(parameters)
            .addQueryParameter("page", page.toString())
            .build()
        val mangas = client.get(url, Fetch.DOCUMENT).asJsoup()
            .select("div[class*=manga-item_item]")
            .map { card ->
                SManga(
                    url = getUrlWithoutDomain(card.selectFirst("a")!!.absUrl("href")),
                    title = card.selectFirst("h3")!!.text(),
                    thumbnailUrl = card.selectFirst("img")?.absUrl("data-original"),
                )
            }
        // The site links to a next page even when it is empty
        return MangasPage(mangas, mangas.size == perPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "manga" || slug.isNullOrEmpty()) return null
        val manga = SManga(url = "/manga/$slug", title = "")
        return client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().toSManga(manga.url)
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = document.toSManga(manga.url),
            chapters = document.toChapters(),
        )
    }

    private fun Document.toSManga(url: String) = SManga(
        url = url,
        title = selectFirst("div[class*=manga-detail_boxInfo] h1")!!.text(),
        altTitles = selectFirst("tr:contains(代替名) td:last-child")?.text()?.split(",").orEmpty(),
        thumbnailUrl = selectFirst("img[src*=cover]")?.absUrl("src"),
        status = when (selectFirst("div[class*=manga-detail_boxInfo] > div")!!.text()) {
            "連載中" -> SManga.Status.ONGOING
            "完結" -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        },
        description = MarkdownDescription.Builder()
            .description(select("div.work-break p").last())
            .build(),
        genres = select("tr:contains(ジャンル) a[href*=genre]").eachText(),
    )

    private fun Document.toChapters() = select("a:has(div[class*=manga-detail_chapter])").map { link ->
        val (name, date) = link.select("span")
        SChapter(
            url = getUrlWithoutDomain(link.absUrl("href")),
            name = name.text(),
            dateUpload = parseDate(date.text()),
        )
    }

    // "3 週間前"
    private fun parseDate(date: String): Long {
        val amount = date.substringBefore(' ').toLongOrNull() ?: return 0L
        val now = ZonedDateTime.now()
        val uploaded = when {
            "秒" in date -> now.minusSeconds(amount)
            "分" in date -> now.minusMinutes(amount)
            "時間" in date -> now.minusHours(amount)
            "日" in date -> now.minusDays(amount)
            "週間" in date -> now.minusWeeks(amount)
            "月" in date -> now.minusMonths(amount)
            "年" in date -> now.minusYears(amount)
            else -> return 0L
        }
        return uploaded.toInstant().toEpochMilli()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("div.page-chapter img")
        .mapIndexed { i, img -> Page(i, imageUrl = img.absUrl("data-cdn")) }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("Search by Genre"),
        GenreFilter(),
    )
}
