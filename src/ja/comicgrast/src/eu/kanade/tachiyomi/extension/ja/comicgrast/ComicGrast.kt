package eu.kanade.tachiyomi.extension.ja.comicgrast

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class ComicGrast : KeiSource() {
    override val supportsLatest = false

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor())

    override suspend fun getPopularMangaList(page: Int): MangasPage = client.get("$baseUrl/comic/serial/$page", Fetch.DOCUMENT).asJsoup().parseMangaList()

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/comic/search/$page".toHttpUrl().newBuilder()
            .addQueryParameter("type", "0")
            .addQueryParameter("word", query)
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup().parseMangaList()
    }

    private fun Document.parseMangaList(): MangasPage {
        val mangas = select("ul.comicList > li").map { element ->
            SManga.create().apply {
                title = element.select("dl > dt > p.line-clamp.n2").text()
                setUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href"))
                thumbnailUrl = element.selectFirst("img")?.absUrl("data-src")
            }
        }
        val hasNextPage = selectFirst(".pageList li.next") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val details = SManga.create().apply {
            url = manga.url
            title = document.selectFirst(".comicTit")!!.text()
            description = document.selectFirst(".comicStory .txtAcd_text_inner")?.text()
            author = document.select(".credit li").joinToString { it.text() }
            genre = document.select(".topCategoryTag ul li a").joinToString { it.text().removePrefix("#") }
            thumbnailUrl = document.selectFirst(".serialMainImage")?.absUrl("src") ?: manga.thumbnailUrl
        }

        val chapterList = document.select(".comicSerialList article a").mapNotNull { element ->
            val chapterUrl = element.absUrl("href").takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            SChapter.create().apply {
                setUrlWithoutDomain(chapterUrl)
                name = element.select(".storyTitle").text()
                dateUpload = dateFormat.tryParseDate(element.select(".update").text().replace(" 更新", ""), ZoneId.of("Asia/Tokyo"))
            }
        }

        return SMangaUpdate(details, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val scriptData = document.selectFirst("#comic-data")?.data()
            ?: throw Exception("Comic data not found")

        val comicData = scriptData.parseAs<ComicData>()
        val contentUrl = "$baseUrl/img/serial-comic/${comicData.serialComicId}/${comicData.storyNumber}/content"
        val indexPages = client.get("$contentUrl/index.json", Fetch.XHR).parseAs<List<ComicPage>>()

        return indexPages.mapIndexed { i, page ->
            val url = "$contentUrl/${page.name}".toHttpUrl().newBuilder()
                .addQueryParameter("seed", page.seed)
                .addQueryParameter("size", page.size.toString())
                .build()
                .toString()
            Page(i, imageUrl = url)
        }
    }
}
