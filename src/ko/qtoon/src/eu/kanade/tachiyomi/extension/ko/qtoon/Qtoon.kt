package eu.kanade.tachiyomi.extension.ko.qtoon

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
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document

@Source
abstract class Qtoon : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(SortFilter.LATEST)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val types = (filters.firstInstanceOrNull<TypeFilter>() ?: TypeFilter()).selected
        if (query.isNotBlank()) return MangasPage(getSearchResults(query.trim(), types), false)

        val genre = (filters.firstInstanceOrNull<GenreFilter>() ?: GenreFilter()).selected
        val lists = coroutineScope {
            // The webtoons have no TL, their list would ignore it
            types.filter { it == COMIC || genre != GenreFilter.TL }
                .map { async { getMangaList(it, page, genre, filters) } }
                .awaitAll()
        }
        return MangasPage(
            // The first webtoon, the first comic, the second webtoon...
            lists.flatMap { it.mangas.withIndex() }
                .sortedBy { it.index }
                .map { it.value.toSManga() },
            lists.any { it.hasNextPage },
        )
    }

    private suspend fun getMangaList(type: String, page: Int, genre: String, filters: FilterList): MangaListDto {
        val body = FormBody.Builder()
            .add("guid", genre)
            .add("ln", ((page - 1) * PAGE_SIZE).toString())
            .add("s", (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).selected)
            .build()
        val path = if (type == WEBTOON) "toon" else "comics"
        return client.post("$baseUrl/$path/index_content.mg", headers, Fetch.XHR, body).parseAs()
    }

    // One page has them all, along with the novels
    private suspend fun getSearchResults(query: String, types: List<String>): List<SManga> {
        val url = "$baseUrl/search/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().select("#list_area li")
            .filter { it.id().take(1) in types }
            .map {
                val id = it.id().drop(1)
                SManga(
                    url = id,
                    title = it.selectFirst(".infotx_tit")!!.text(),
                    thumbnailUrl = getCoverUrl(id),
                )
            }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/toon/list.mg?tcode=${manga.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = url.queryParameter("tcode")
        if (url.topPrivateDomain() != baseUrl.toHttpUrl().topPrivateDomain() || url.pathSegments[0] != "toon" || id == null) return null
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
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst(TITLE_SELECTOR) == null) throw Exception("작품을 열 수 없습니다. WebView에서 로그인이 필요한지 확인하세요")
        return document
    }

    private fun parseDetails(document: Document, id: String): SManga {
        val title = document.selectFirst(TITLE_SELECTOR)!!
        return SManga(
            url = id,
            title = title.ownText(),
            thumbnailUrl = getCoverUrl(id),
            banner = document.selectFirst(".cartoon_img")?.absUrl("src"),
            author = document.getAuthor("글"),
            artist = document.getAuthor("그림"),
            status = when (document.selectFirst(".title_cmt")?.text()) {
                "연재중", "미완결" -> SManga.Status.ONGOING
                "완결" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            description = MarkdownDescription.Builder().description(document.selectFirst("#summary"), keepNewlines = true).build(),
            genres = title.selectFirst(".infotx_rsp")?.text()?.split(",").orEmpty(),
            stats = SManga.Stats(views = document.selectFirst(".title_infobox .infotx:has(.ico_view)")?.text()?.parseCount()),
            readingMode = if (document.selectFirst(".nav_act[href=/toon/]") != null) SManga.ReadingMode.LongStrip else null,
        )
    }

    private fun Document.getAuthor(role: String) = selectFirst(".title_infobox .infotx:containsOwn($role) .aname")?.text()?.replace("/", ", ")

    private suspend fun getChapterList(document: Document, mangaId: String): List<SChapter> {
        val variables = document.getScript().getVariables()
        val body = FormBody.Builder().add("tuid", variables.getValue("ent")).build()
        return client.post("$baseUrl/toon/list_content.mg", headers, Fetch.XHR, body).parseAs<ChapterListDto>()
            .toSChapterList(mangaId, unit = variables.getValue("section"), isLoggedIn = variables.getValue("fuid") != "0")
    }

    private fun Document.getScript() = selectFirst("script:containsData(var ent)")!!.data()

    private fun String.getVariables() = VARIABLE_REGEX.findAll(this).associate { it.groupValues[1] to it.groupValues[2] }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val variables = getMangaPage(manga).getScript().getVariables()
        val body = FormBody.Builder().add("tuid", variables.getValue("ent"))
        listOf("suid", "guid", "auid_p", "auid_w").forEach { body.add(it, variables.getValue(it)) }
        return client.post("$baseUrl/toon/summary_content.mg", headers, Fetch.XHR, body.build()).parseAs<RelatedDto>().toSMangaList()
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/toon/view.mg".toHttpUrl().newBuilder()
        .addQueryParameter("tcode", chapter.memo.getString("manga"))
        .addQueryParameter("cuid", chapter.url)
        .addQueryParameter("isview", "R")
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        if (chapter.memo.getBoolean("isPaid")) return emptyList()
        val script = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(var img_list)")?.data()
            ?: throw Exception("WebView에서 로그인하세요")
        val host = script.getVariables().getValue("img_host")
        return IMAGE_REGEX.findAll(script.substringAfter("var img_list = [").substringBefore("]"))
            .mapIndexed { index, image -> Page(index, imageUrl = "$host/${image.groupValues[1]}.jpg") }
            .toList()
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
        private const val TITLE_SELECTOR = ".title_infobox .infotx_tit"
        private val VARIABLE_REGEX = Regex("""var (\w+) = '?([^';]*)""")
        private val IMAGE_REGEX = Regex("""'([^']+)'""")
    }
}
