package eu.kanade.tachiyomi.extension.ko.toomics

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
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getBoolean
import keiyoushi.utils.getString
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ToomicsKorea : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    // The works of the day
    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("weekly", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) return MangasPage(getSearchResults(query.trim()), false)

        val list = (filters.firstInstanceOrNull<ListFilter>() ?: ListFilter()).selected
        val genre = (filters.firstInstanceOrNull<GenreFilter>() ?: GenreFilter()).selected
        val path = when {
            genre.isEmpty() -> list
            list == ListFilter.COMPLETED -> "$list/genre/$genre"
            else -> "top100/genre/$genre"
        }
        return getMangaList(path, page)
    }

    private suspend fun getMangaList(path: String, page: Int): MangasPage {
        val body = FormBody.Builder()
            .add("page", page.toString())
            .add("load_contents", "Y")
            .build()
        val mangas = client.post("$baseUrl/webtoon/$path", headers, Fetch.XHR, body).asJsoup().getMangaList(".grid__li")
        // The lists that don't come by 24 have a single page
        return MangasPage(mangas, mangas.size == PAGE_SIZE)
    }

    private fun Document.getMangaList(selector: String) = select(selector).map {
        SManga(
            url = it.selectFirst("a")!!.attr("href").getMangaId(),
            title = it.selectFirst(".toon__title")!!.text(),
            thumbnailUrl = it.selectFirst("img")?.absUrl("data-original"),
        )
    }

    // One page has them all: the titles first, then the tags. The works for adults have no link for a visitor
    private suspend fun getSearchResults(query: String): List<SManga> {
        val url = "$baseUrl/webtoon/search".toHttpUrl().newBuilder()
            .addQueryParameter("search_val", query)
            .addQueryParameter("from", "search")
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().select(".srchs__li:has(a[href^=/webtoon/bridge/])")
            .map {
                SManga(
                    url = it.selectFirst("a")!!.attr("href").getMangaId(),
                    title = it.selectFirst(".srch__title-text")!!.text(),
                    thumbnailUrl = it.selectFirst("img")?.absUrl("src"),
                )
            }
            .distinctBy { it.url }
    }

    private fun String.getMangaId() = substringAfter("/toon/").substringBefore("/")

    override fun getMangaUrl(manga: SManga): String = getMangaUrl(manga.url)

    private fun getMangaUrl(id: String) = "$baseUrl/webtoon/episode/toon/$id"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || url.pathSegments[0] != "webtoon" || "toon" !in url.pathSegments) return null
        return getMangaUpdate(SManga(url = url.encodedPath.getMangaId(), title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getMangaPage(manga.url)
        return SMangaUpdate(
            manga = { if (fetchDetails) parseDetails(document, manga.url) else manga },
            chapters = { if (fetchChapters) parseChapterList(document, manga.url) else chapters },
        )
    }

    private suspend fun getMangaPage(id: String): Document {
        // The order of the episodes changes with the series when it is not asked for
        val document = client.get("${getMangaUrl(id)}/ord/desc", Fetch.DOCUMENT).asJsoup()
        // The site sends a visitor who asks for a work for adults to its home page
        if (document.selectFirst(TITLE_SELECTOR) == null) throw Exception("작품을 열 수 없습니다. WebView에서 로그인이 필요한지 확인하세요")
        return document
    }

    private fun parseDetails(document: Document, id: String): SManga {
        val authors = document.selectFirst(".episode__author")?.text()
        val tags = document.select(".episode__tags .tag").map { it.text().removePrefix("#") }
        // "완결", "휴재" or the days, like "수요연재"
        val (states, genres) = tags.partition { it == COMPLETED || it == ON_HIATUS || it.endsWith("연재") }
        return SManga(
            url = id,
            title = document.selectFirst(TITLE_SELECTOR)!!.text(),
            thumbnailUrl = document.selectFirst(".episode__thumbnail")?.absUrl("src"),
            author = authors?.substringBefore("/"),
            artist = authors?.substringAfter("/"),
            status = when (states.firstOrNull()) {
                null -> SManga.Status.UNKNOWN
                COMPLETED -> SManga.Status.COMPLETED
                ON_HIATUS -> SManga.Status.ON_HIATUS
                else -> SManga.Status.ONGOING
            },
            contentRating = when {
                document.selectFirst("meta[property=product:category3]")?.attr("content") == "성인" -> SManga.ContentRating.Adults
                "15금" in genres -> SManga.ContentRating.Teen
                else -> null
            },
            description = MarkdownDescription.Builder().description(document.selectFirst(".episode__summary-article-content"), keepNewlines = true).build(),
            genres = genres,
            readingMode = SManga.ReadingMode.LongStrip,
        )
    }

    private fun parseChapterList(document: Document, mangaId: String): List<SChapter> {
        val mangaTitle = document.selectFirst(TITLE_SELECTOR)!!.text()
        // A trailer is a video
        val chapters = document.select(".eps__li:not(:has(.sp-icon__play))").map { parseChapter(it, mangaId, mangaTitle) }
        // Now and then the site gives two episodes the same number
        chapters.groupBy { it.url }.values.forEach { sameNumber ->
            sameNumber.asReversed().drop(1).forEachIndexed { index, chapter -> chapter.url += "-${index + 2}" }
        }
        return chapters
    }

    private fun parseChapter(element: Element, mangaId: String, mangaTitle: String): SChapter {
        val link = element.selectFirst("a")!!
        val thumbnail = element.selectFirst("img")!!.attr("data-original")
        val label = element.selectFirst(".ep__num")!!.text()
        // A visitor gets no id for a locked episode, only its number. The folder of the thumbnail has it for a prologue, an epilogue...
        val number = NUMBER_REGEX.find(label)?.groupValues?.get(1) ?: thumbnail.substringBeforeLast("/").substringAfterLast("/")
        val title = element.selectFirst(".ep__title-two")!!.text()
            .takeIf { it != mangaTitle && it != label }
            ?.removePrefix("$mangaTitle ")
            ?.removeSuffix(" $mangaTitle")
        val isFree = element.selectFirst(".episode_coin .ep__bill--free") != null
        return SChapter(
            url = number,
            name = listOfNotNull(label, title).joinToString(" - "),
            number = number.toDoubleOrNull(),
            dateUpload = DATE_FORMAT.tryParseDate(element.selectFirst(".ep__date")?.text(), ZoneId.of("Asia/Seoul")),
            thumbnail = SChapter.Thumbnail(thumbnail, 1.28),
            contentAccess = if (isFree) SChapter.ContentAccess.Open else SChapter.ContentAccess.Locked,
            memo = buildJsonObject {
                put("manga", mangaId)
                put("path", PATH_REGEX.find(link.attr("href") + link.attr("onclick"))?.value)
                put("isFree", isFree)
            },
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getMangaPage(manga.url).getMangaList(".episode__section .grid__li")

    override fun getChapterUrl(chapter: SChapter): String {
        val path = chapter.memo.getStringOrNull("path")
        return if (path != null && chapter.memo.getBoolean("isFree")) "$baseUrl$path" else getMangaUrl(chapter.memo.getString("manga"))
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // To open the page of a paid episode is to buy it. A free one may have become paid since the list was read
        val mangaId = chapter.memo.getString("manga")
        val memo = parseChapterList(getMangaPage(mangaId), mangaId).first { it.url == chapter.url }.memo
        val path = memo.getStringOrNull("path")
        if (path == null || (!memo.getBoolean("isFree") && !isOwned(mangaId, path))) return emptyList()

        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()
        // Some free episodes are for members, a visitor is sent back to the series
        if (path !in document.location()) throw Exception("WebView에서 로그인하세요")
        return document.select(".viewer__img img[src*=/upload/contents/]").mapIndexed { index, image ->
            Page(index, imageUrl = image.absUrl("src"))
        }
    }

    private suspend fun isOwned(mangaId: String, path: String): Boolean {
        val body = FormBody.Builder()
            .add("toon_idx", mangaId)
            .add("art_idx", path.substringAfter("/code/").substringBefore("/"))
            .build()
        return client.post("$baseUrl/webtoon/checkCoinUsePopup", headers, Fetch.XHR, body).parseAs<JsonObject>().getStringOrNull("ownYn") == "Y"
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        Filter.Header("검색어가 있으면 필터는 적용되지 않습니다"),
        ListFilter(),
        Filter.Header("장르를 고르면 '완결' 외에는 장르별 인기 목록이 표시됩니다"),
        GenreFilter(),
    )

    companion object {
        private const val PAGE_SIZE = 24
        private const val TITLE_SELECTOR = ".episode__title"
        private const val COMPLETED = "완결"
        private const val ON_HIATUS = "휴재"
        private val NUMBER_REGEX = Regex("""제 (\d+)화""")
        private val PATH_REGEX = Regex("""/webtoon/detail/code/\d+/ep/[\d.]+/toon/\d+""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.ROOT)
    }
}
