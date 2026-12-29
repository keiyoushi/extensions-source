package eu.kanade.tachiyomi.extension.vi.manhuavn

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
import keiyoushi.utils.firstInstance
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class ManhuaVN : KeiSource() {

    // The domain is numbered, this address redirects to the current one
    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = listOf(
        client.get("https://manhuavn.top", Fetch.DOCUMENT).use { it.request.url.toString() },
    )

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList(page, sort = "1")

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaList(page, sort = "2")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) {
            return fetchMangaList(
                page = page,
                sort = filters.firstInstance<SortFilter>().value,
                status = filters.firstInstance<StatusFilter>().value,
                genres = filters.firstInstanceOrNull<GenreFilter>()?.selected.orEmpty(),
            )
        }
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment(query.trim().replace('-', '_').replace(' ', '-'))
            .addPathSegments("P$page/tim-kiem.html")
            .build()
        return fetchMangaList(url)
    }

    private suspend fun fetchMangaList(
        page: Int,
        sort: String,
        status: String = "0",
        genres: List<String> = emptyList(),
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("danhsach/P$page/index.html")
            .addQueryParameter("status", status)
            .addQueryParameter("sort", sort)
        if (genres.isNotEmpty()) url.addQueryParameter("spec", genres.joinToString("_"))
        return fetchMangaList(url.build())
    }

    private suspend fun fetchMangaList(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select("li.story_item").map(::mangaFromElement),
            hasNextPage = document.selectFirst("ul.pager li.active + li") != null,
        )
    }

    private fun mangaFromElement(element: Element): SManga {
        val link = element.selectFirst("a.story_title")!!
        return SManga(
            url = link.attr("href").removeSurrounding("/", "-0.html"),
            title = link.text(),
            thumbnailUrl = element.selectFirst("a.story_img")!!.attr("style").substringAfter('"').substringBefore('"'),
        )
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/${manga.url}-0.html"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.filterNot(Char::isDigit) != baseUrl.toHttpUrl().host.filterNot(Char::isDigit)) return null
        val slug = SERIES_PATH.matchEntire(url.encodedPath)?.groupValues?.get(1) ?: return null
        return parseDetails(slug, client.get("$baseUrl/$slug-0.html", Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseDetails(manga.url, document),
            chapters = { if (fetchChapters) fetchChapterList(document) else chapters },
        )
    }

    private fun parseDetails(url: String, document: Document): SManga {
        val info = document.selectFirst("ul.list-info")!!
        val genres = info.select("a[href^=/the-loai/]").eachText()
        val votes = info.selectFirst("[itemprop=ratingCount]")!!.text().toInt()
        return SManga(
            url = url,
            title = document.selectFirst("h1.title")!!.text(),
            thumbnailUrl = document.selectFirst(".wrap-content-image img")?.absUrl("src"),
            author = info.select("a[href^=/tac-gia/]").eachText().joinToString().ifEmpty { null },
            status = when {
                info.selectFirst(".contiep") != null -> SManga.Status.ONGOING
                info.selectFirst(".daketthuc") != null -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = if ("Hàn Quốc" in genres) "ko" else null,
            // Every series starts with one vote of 2.5
            rating = if (votes > 1) {
                SManga.Rating.of(info.selectFirst("[itemprop=ratingValue]")!!.text().toDouble(), max = 5, votes = votes)
            } else {
                null
            },
            description = MarkdownDescription.Builder()
                .description(info.selectFirst("li:has(> h2)")?.apply { select("h2, .story-facts").remove() })
                .build(),
            genres = genres,
            extraInfo = listOf(SManga.ExtraInfo("Nhóm dịch", info.select("a.nhomdich-tags").eachText())),
            stats = SManga.Stats(
                views = info.selectFirst("view")?.text()?.toLong(),
                followers = info.selectFirst("#numbertheodoi")?.text()?.toLong(),
            ),
        )
    }

    private suspend fun fetchChapterList(document: Document): List<SChapter> {
        val id = document.selectFirst("script:containsData(setuprate)")!!.data().substringAfter('\'').substringBefore('\'')
        val rows = client.post(
            "$baseUrl/Service.asmx/getListChapterOfStory",
            Fetch.XHR.from(document.location()),
            ChapterListRequest(id).toJsonRequestBody(),
        ).parseAs<ChapterListDto>().html.asJsoup(baseUrl)
        // Some series can only be read on the site's app, but not all of their chapters are marked
        val isAppOnly = document.selectFirst("#lst-chapter a[href$=/taiapp.html]") != null
        return rows.select("a[href^=/doc-truyen/]").map { link ->
            SChapter(
                url = link.attr("href").removeSurrounding("/doc-truyen/", ".html"),
                name = link.text(),
                contentAccess = if (isAppOnly || link.selectFirst(".fa-mobile") != null) {
                    SChapter.ContentAccess.Locked
                } else {
                    SChapter.ContentAccess.Open
                },
            )
        }.apply {
            // Chapters have no date, only the series has the one of its last update
            firstOrNull()?.dateUpload = document.selectFirst("script[type=application/ld+json]")!!.data().parseAs<SeriesDto>().updated
        }
    }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/doc-truyen/${chapter.url}.html"

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".page-chapter img")
        .mapIndexed { index, image -> Page(index, imageUrl = image.absUrl("data-original")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/danhsach/P1/index.html", Fetch.DOCUMENT).asJsoup()
        .select("a[onclick^=addtheloaisearch]")
        .associate { it.text() to it.attr("onclick").substringAfter('\'').substringBefore('\'') }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            Filter.Header("Tìm theo tên sẽ bỏ qua các bộ lọc"),
            SortFilter(),
            StatusFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenreFilter),
        ),
    )

    companion object {
        private val SERIES_PATH = Regex("""/(?:doc-truyen/)?([^/]+?)-(?:0|chapter[^/]*)\.html""")
    }
}
