package eu.kanade.tachiyomi.extension.zh.dingmanhua

import android.net.Uri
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class DingManhua : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList("$baseUrl/hot".toHttpUrl())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("$baseUrl/new?page=$page".toHttpUrl())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
        if (query.isNotBlank()) {
            url.addPathSegment("search").addQueryParameter("query", query.trim())
        } else {
            url.addPathSegment("sort")
            filters.filterIsInstance<SelectFilter>().forEach { url.addQueryParameter(it.key, it.selected) }
        }
        return getMangaList(url.addQueryParameter("page", page.toString()).build())
    }

    private suspend fun getMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".manga-card, .update-item, .all-rank-winner, .all-rank-row, .rank-row").map { card ->
            val cover = card.selectFirst("img")!!
            SManga(
                url = card.selectFirst("a")!!.absUrl("href").toHttpUrl().pathSegments.last().removeSuffix(".html"),
                title = cover.attr("alt"),
                thumbnailUrl = cover.attr("data-src"),
            )
        }
        return MangasPage(mangas.distinctBy { it.url }, document.selectFirst("a.pagination-btn[href]:contains(下一页)") != null)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic/${manga.url}.html"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val id = MANGA_ID.find(url.encodedPath)?.groupValues?.get(1) ?: return null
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
        val document = client.get("$baseUrl/comic/$id.html", Fetch.DOCUMENT).asJsoup()
        val category = document.selectFirst(".breadcrumb a[href*=category]")?.text()
        return SManga(
            url = id,
            title = document.selectFirst("#mangaTitle")!!.text(),
            thumbnailUrl = document.selectFirst("#mangaCover")?.attr("src"),
            author = document.selectFirst("#mangaAuthor")?.text(),
            status = when (document.selectFirst(".meta-status span:not(.meta-label)")?.text()) {
                "连载中" -> SManga.Status.ONGOING
                "已完结" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (category) {
                "日本漫画" -> "ja"
                "韩国漫画" -> "ko"
                "大陆漫画", "港台漫画" -> "zh"
                else -> null
            },
            description = MarkdownDescription.Builder().description(document.selectFirst("#mangaDescription"), keepNewlines = true).build(),
            genres = listOfNotNull(category) + document.select("#mangaTags .tag").eachText(),
        )
    }

    private suspend fun getChapterList(id: String): List<SChapter> = client.post("$baseUrl/comic/$id", Fetch.XHR, FormBody.Builder().build())
        .parseAs<ChapterListDto>()
        .toSChapters()

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/chapter/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val script = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(var pasd)")!!.data()
        val count = PAGE_COUNT.find(script)!!.groupValues[1].toInt()
        // Older folders have the name of the chapter, with characters such as "?" or "%"
        val folder = Uri.encode(PAGE_FOLDER.find(script)!!.groupValues[1], ":/")
        return List(count) { Page(it, imageUrl = "$folder${it + 1}.webp") }
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/sort", Fetch.DOCUMENT).asJsoup()
        return listOf("分类" to "category", "标签" to "tag").map { (name, key) ->
            Triple(name, key, document.select("#${key}Options a").map { it.text() to it.absUrl("href").toHttpUrl().queryParameter(key)!! })
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val groups = data?.parseAs<List<Triple<String, String, List<Pair<String, String>>>>>().orEmpty()
        return FilterList(
            listOf(Filter.Header("关键词搜索时不使用筛选")) + groups.map { (name, key, options) -> SelectFilter(name, key, options) },
        )
    }

    companion object {
        private val MANGA_ID = """^/(?:comic|chapter)/(\d+)""".toRegex()
        private val PAGE_COUNT = """var num ?=eval\("(\d+)"\)""".toRegex()
        private val PAGE_FOLDER = """var pasd = "(.+)"""".toRegex()
    }
}
