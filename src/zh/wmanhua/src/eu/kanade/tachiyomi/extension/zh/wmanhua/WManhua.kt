package eu.kanade.tachiyomi.extension.zh.wmanhua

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
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class WManhua : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl/hot", Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".rank-winner, .rank-row[href], .rising-list a").map { it.toSManga() }
        return MangasPage(mangas.distinctBy { it.url }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addPathSegment("search")
                addQueryParameter("query", query)
            } else {
                addPathSegment("sort")
                filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) }
            }
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select("a.book").map { it.toSManga() },
            hasNextPage = document.selectFirst(".pager a[href]:contains(下一页)") != null,
        )
    }

    private fun Element.toSManga() = SManga(
        url = selectFirst("a")!!.attr("href").substringAfterLast('/').removeSuffix(".html"),
        title = selectFirst("h1, h3, strong")!!.text(),
        thumbnailUrl = coverUrl(),
    )

    private fun Element.coverUrl() = selectFirst("[style*=background-image]")!!.attr("style").substringAfter("'").substringBefore("'")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() !in listOf("comic", "chapter")) return null
        // A chapter address starts with the id of its series: /chapter/11042-1060871.html
        val id = url.pathSegments.getOrNull(1)?.takeWhile(Char::isDigit)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ) = SMangaUpdate(
        manga = { parseMangaDetails(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup(), manga.url) },
        chapters = {
            client.post("$baseUrl/comic/${manga.url}", Fetch.XHR.from(getMangaUrl(manga)), "".toRequestBody())
                .parseAs<ChaptersDto>().toSChapterList()
        },
    )

    private fun parseMangaDetails(document: Document, id: String): SManga {
        val profile = document.selectFirst(".comic-profile")!!
        val type = profile.info("类型")
        return SManga(
            url = id,
            title = profile.selectFirst("h1")!!.text(),
            thumbnailUrl = profile.coverUrl(),
            author = profile.info("作者"),
            status = when (profile.selectFirst("h1 + span")!!.text()) {
                "连载中" -> SManga.Status.ONGOING
                "已完结" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (type) {
                "日本漫画" -> "ja"
                "韩国漫画" -> "ko"
                "大陆漫画" -> "zh"
                "港台漫画" -> "zh-Hant"
                else -> null
            },
            description = MarkdownDescription.Builder()
                .description(profile.selectFirst(".profile-desc"), keepNewlines = true)
                .build(),
            genres = listOf(type) + profile.select(".profile-tags a").map { it.text() },
        )
    }

    private fun Element.info(label: String) = selectFirst(".profile-meta p:contains($label)")!!.ownText()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/comic/${manga.url}.html"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/chapter/${chapter.memo.getString(MANGA_ID)}-${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val script = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .selectFirst("script:containsData(imgBaseUrl)")!!.data()
        val pageCount = PAGE_COUNT_REGEX.find(script)!!.groupValues[1].toInt()
        // The folder of a chapter is its name when it has no id
        val (mangaFolder, folderId, chapterName) = FOLDER_REGEX.find(script)!!.destructured
        val folder = mangaFolder.toHttpUrl().newBuilder().addPathSegment(folderId.ifEmpty { chapterName }).build()
        return List(pageCount) { Page(it, imageUrl = "$folder/${it + 1}.webp") }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("a.book")
        .map { it.toSManga() }
        .filter { it.url != manga.url }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/sort", Fetch.DOCUMENT).asJsoup()
        .select(".filter-options a[href*=tag=]")
        .map { TagDto(it.text(), it.absUrl("href").toHttpUrl().queryParameter("tag")!!) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<TagDto>>())

    companion object {
        private val PAGE_COUNT_REGEX = Regex("""totalPages = parseInt\('(\d+)'\)""")
        private val FOLDER_REGEX = Regex("""imgBaseUrl = '(.+?)' \+ \('(.*?)' \|\| '(.*)'\)""")
    }
}
