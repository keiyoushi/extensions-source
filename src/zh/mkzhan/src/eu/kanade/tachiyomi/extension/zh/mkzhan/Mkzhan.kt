package eu.kanade.tachiyomi.extension.zh.mkzhan

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.setDesktopUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getBoolean
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.select.Elements
import kotlin.math.roundToLong

@Source
abstract class Mkzhan : KeiSource() {

    // Android agents are redirected to a betting site
    override fun Headers.Builder.configureHeaders() = setDesktopUserAgent()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(page, "filter", mapOf("order" to "1"))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(page, "filter", mapOf("order" to "2"))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = if (query.isNotBlank()) {
        getMangaList(page, "keyword", mapOf("keyword" to query.trim()))
    } else {
        getMangaList(page, "filter", filters.filterIsInstance<SelectFilter>().mapNotNull { it.selected }.toMap())
    }

    private suspend fun getMangaList(page: Int, route: String, parameters: Map<String, String>): MangasPage {
        val url = "$API_URL/search/$route/".toHttpUrl().newBuilder()
            .addQueryParameter("page_num", page.toString())
            .addQueryParameter("page_size", PAGE_SIZE.toString())
        parameters.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return client.get(url.build(), Fetch.XHR).parseAs<MangaListDto>().toMangasPage(page * PAGE_SIZE)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain()) return null
        val id = url.pathSegments.first().takeIf { it.toIntOrNull() != null } ?: return null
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

    private suspend fun getMangaDetails(id: String): SManga {
        val document = client.get("$baseUrl/$id/", Fetch.DOCUMENT).asJsoup()
        val info = document.selectFirst(".de-info__box")!!
        fun fact(label: String) = info.selectFirst(".comic-status .text:contains($label) b")?.text()
        // 0 while nobody has rated the series
        val score = info.selectFirst(".rate-handle")?.attr("data-score")?.toIntOrNull()?.takeIf { it > 0 }
        return SManga(
            url = id,
            title = info.selectFirst(".comic-title")!!.text(),
            thumbnailUrl = info.selectFirst(".de-info__cover img")?.attr("data-src")?.substringBefore("!"),
            author = info.selectFirst(".comic-author .name")?.text(),
            status = when (document.selectFirst(".de-chapter__title span")?.text()) {
                "连载" -> SManga.Status.ONGOING
                "完结" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            rating = SManga.Rating.of(score, 100, info.selectFirst(".rate-count .num")?.text()?.toIntOrNull()),
            description = MarkdownDescription.Builder().description(info.selectFirst(".intro-total"), keepNewlines = true).build(),
            genres = fact("题材")?.split(" ").orEmpty(),
            stats = SManga.Stats(views = fact("人气")?.toCount(), followers = fact("收藏")?.toCount()),
        )
    }

    // "1234", "79.55万" or "52.42亿"
    private fun String.toCount(): Long? {
        val unit = when (last()) {
            '万' -> 10_000
            '亿' -> 100_000_000
            else -> 1
        }
        return trimEnd('万', '亿').toDoubleOrNull()?.let { (it * unit).roundToLong() }
    }

    private suspend fun getChapterList(id: String): List<SChapter> = client.get("$API_URL/chapter/v1/?comic_id=$id", Fetch.XHR)
        .parseAs<ChapterListDto>()
        .toSChapters(id)

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/${chapter.memo.getString("comic")}/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBoolean("locked")) return emptyList()

        val url = "$API_URL/chapter/content/v1/".toHttpUrl().newBuilder()
            .addQueryParameter("comic_id", chapter.memo.getString("comic"))
            .addQueryParameter("chapter_id", chapter.url)
            .addQueryParameter("format", "1")
            .addQueryParameter("quality", "1")
            .addQueryParameter("type", "1")
            .build()
        return client.get(url, Fetch.XHR).parseAs<PageListDto>().toPages()
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/category/", Fetch.DOCUMENT).asJsoup()
        val sorts = "排序" to document.select(".cate-container__title a").toOptions()
        val groups = document.select(".cate-col").map { group ->
            group.selectFirst(".cate-title")!!.text().removeSuffix("：") to group.select("a").toOptions()
        }
        return (listOf(sorts) + groups).toJsonElement()
    }

    // The link of an option has its parameter, that of "all" has none or the page number
    private fun Elements.toOptions(): List<Option> = map { option ->
        val url = option.absUrl("href").toHttpUrl()
        option.text() to url.queryParameterNames.firstOrNull { it != "page" }?.let { it to url.queryParameter(it)!! }
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val groups = data?.parseAs<List<Pair<String, List<Option>>>>().orEmpty()
        return FilterList(listOf(Filter.Header("关键词搜索时不使用筛选")) + groups.map { (name, options) -> SelectFilter(name, options) })
    }

    companion object {
        private const val API_URL = "https://comic.mkzcdn.com"
        private const val PAGE_SIZE = 30
    }
}
