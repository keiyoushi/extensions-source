package eu.kanade.tachiyomi.extension.ko.mootoon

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
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class MooToon : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val types = (filters.firstInstanceOrNull<TypeFilter>() ?: TypeFilter()).selected
        if (query.isNotBlank()) return MangasPage(getSearchResults(query.trim()).filter { it.type in types }.map { it.toSManga() }, false)

        val genre = filters.firstInstanceOrNull<GenreFilter>()?.selected
        val lists = coroutineScope {
            types.filter { genre == null || it in genre }
                .map { async { getMangaList(it, page, genre?.get(it), filters) } }
                .awaitAll()
        }
        return MangasPage(
            // The first webtoon, the first comic, the second webtoon...
            lists.flatMap { it.withIndex() }
                .sortedBy { it.index }
                .map { it.value.toSManga() },
            // The webtoons' own "remain" is always true
            lists.any { it.size == PAGE_SIZE },
        )
    }

    private suspend fun getMangaList(type: String, page: Int, genre: String?, filters: FilterList): List<MangaDto> {
        val body = FormBody.Builder()
            .add("guid", genre ?: "0")
            .add("s", (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).selected)
            .add("ln", ((page - 1) * PAGE_SIZE).toString())
            .build()
        val path = if (type == WEBTOON) "mtoon/genre_content2.mg" else "mmanhwa/genre_content.mg"
        return client.post("$baseUrl/$path", headers, Fetch.XHR, body).parseAs<MangaListDto>().mangas
    }

    // One page has them all, along with the novels, the books and the films of the store
    private suspend fun getSearchResults(query: String): List<MangaDto> {
        val url = "$baseUrl/comic/hdsch.mg".toHttpUrl().newBuilder()
            .addQueryParameter("hdsch", query)
            .build()
        val script = client.get(url, headers, Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(var data)")!!.data()
        return RESULTS_REGEX.find(script)!!.groupValues[1].parseAs()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/comic/moo_list.mg?tcode=${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = url.queryParameter("tcode")
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || url.pathSegments[0] != "comic" || id == null) return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getMangaPage(manga)
        return SMangaUpdate(
            manga = { if (fetchDetails) parseDetails(document, manga.url) else manga },
            chapters = { if (fetchChapters) getChapterList(document, manga.url) else chapters },
        )
    }

    private suspend fun getMangaPage(manga: SManga): Document {
        val document = client.get(getMangaUrl(manga), headers, Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(TITLE_SELECTOR) == null) throw Exception("작품을 열 수 없습니다. WebView에서 로그인이 필요한지 확인하세요")
        return document
    }

    private fun parseDetails(document: Document, id: String): SManga {
        val (author, artist) = document.select(".top_detail .author a").map { it.text().replace("/", ", ") }
        val description = document.selectFirst("script:containsData(function more_des)")?.data()?.let(DESCRIPTION_REGEX::find)?.groupValues?.get(1)
        return SManga(
            url = id,
            title = document.selectFirst(TITLE_SELECTOR)!!.text(),
            thumbnailUrl = getCoverUrl(id),
            banner = document.selectFirst(".top_detail .thumnail img")?.absUrl("src"),
            author = author,
            artist = artist,
            status = when (document.select("h2.ctitlebar, .episode .tit").text().substringAfterLast("-").trim()) {
                "연재", "미완결" -> SManga.Status.ONGOING
                "완결" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            rating = SManga.Rating.of(document.getStat("별점")?.toDoubleOrNull(), 10),
            description = MarkdownDescription.Builder().description(description?.asJsoup(baseUrl)?.body()).build(),
            genres = document.selectFirst("meta[name=keywords]")?.attr("content")?.substringAfterLast(",")?.split("/").orEmpty(),
            stats = SManga.Stats(views = document.getStat("조회수")?.parseCount(), followers = document.getStat("관심수")?.parseCount()),
            readingMode = if (document.selectFirst("input[name=type]")?.attr("value") == WEBTOON) SManga.ReadingMode.LongStrip else null,
        )
    }

    private fun Document.getStat(label: String) = selectFirst(".top_detail dt:contains($label) + dd")?.text()

    private suspend fun getChapterList(document: Document, mangaId: String): List<SChapter> {
        val key = KEY_REGEX.find(document.selectFirst("script:containsData(str_tuid)")!!.data())!!.groupValues[1]
        val body = FormBody.Builder()
            .add("tuid", key)
            .add("tcode", mangaId)
            .add("isview", "R")
            .build()
        val items = client.post("$baseUrl/comic/moo_list_chapter_content.mg", headers, Fetch.XHR, body).asJsoup()
            .select("#list_chap2_d li[onclick]")
        val names = items.map { NAME_REGEX.matchEntire(it.selectFirst(".mview_title")!!.text())!!.destructured }
        // The name of nearly every chapter is the title of the series
        val seriesTitles = setOf(document.selectFirst(TITLE_SELECTOR)!!.text(), names.map { (_, _, name) -> name }.distinct().singleOrNull())
        val isLoggedIn = document.selectFirst(".ft_desc a[href^=/fam/login.mg]") == null

        return items.zip(names) { item, (number, unit, name) ->
            val price = item.selectFirst(".btn_tli")!!.text()
            SChapter(
                url = ID_REGEX.find(item.attr("onclick"))!!.groupValues[1].replace("%3D", "="),
                name = if (name in seriesTitles) "$number$unit" else "$number$unit - $name",
                volume = if (unit == VOLUME) number.toInt() else null,
                number = if (unit == VOLUME) null else number.toDouble(),
                thumbnail = SChapter.Thumbnail(item.selectFirst("img")!!.absUrl("data-src"), 1.0),
                contentAccess = when {
                    price == "무료" || (price == "로그인무료" && isLoggedIn) -> SChapter.ContentAccess.Open
                    price == "로그인무료" || price.endsWith("코인") -> SChapter.ContentAccess.Locked
                    else -> SChapter.ContentAccess.Unlocked
                },
                memo = buildJsonObject {
                    put("manga", mangaId)
                    put("isPaid", price.endsWith("코인"))
                },
            )
        }.asReversed()
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getMangaPage(manga)
        .select("#list_popular_conts li, #list_genre_conts li")
        .mapNotNull { item ->
            val id = item.selectFirst("a[href*=/comic/]")?.absUrl("href")?.toHttpUrl()?.queryParameter("tcode") ?: return@mapNotNull null
            SManga(
                url = id,
                title = item.selectFirst(".work_title")!!.text(),
                thumbnailUrl = getCoverUrl(id),
            )
        }
        .distinctBy { it.url }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/comic/moo_view.mg".toHttpUrl().newBuilder()
        .addQueryParameter("tcode", chapter.memo.getString("manga"))
        .addQueryParameter("cuid", chapter.url)
        .addQueryParameter("isview", "R")
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBoolean("isPaid")) return emptyList()
        return client.get(getChapterUrl(chapter), headers, Fetch.DOCUMENT).asJsoup()
            .select("img[data-original]")
            .ifEmpty { throw Exception("WebView에서 로그인하세요") }
            .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("data-original")) }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        TypeFilter(),
        Filter.Separator(),
        Filter.Header("검색어가 있으면 아래 필터는 적용되지 않습니다"),
        SortFilter(),
        GenreFilter(),
    )

    companion object {
        private const val PAGE_SIZE = 30
        private const val VOLUME = "권"
        private const val TITLE_SELECTOR = ".top_detail .tit"
        private val RESULTS_REGEX = Regex("""var data = (\[.*])""")
        private val DESCRIPTION_REGEX = Regex("""innerHTML\s*=\s*'([^']*)'""")
        private val KEY_REGEX = Regex("""str_tuid\s*=\s*"([^"]+)"""")
        private val NAME_REGEX = Regex("""(\d+)(\D)-(.*)""")
        private val ID_REGEX = Regex("""f_view\('([^']+)'""")
    }
}
