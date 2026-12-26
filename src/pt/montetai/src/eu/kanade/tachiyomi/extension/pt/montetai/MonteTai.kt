package eu.kanade.tachiyomi.extension.pt.montetai

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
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
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class MonteTai : KeiSource() {
    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds)

    override suspend fun getPopularMangaList(page: Int) = getCatalogue(page) { addQueryParameter("mt_sort", "views") }

    override suspend fun getLatestMangaList(page: Int) = getCatalogue(page) { addQueryParameter("mt_sort", "latest") }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getCatalogue(page) {
        if (query.isNotEmpty()) addQueryParameter("s", query)
        filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getCatalogue(page: Int, params: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = "$baseUrl/obras/".toHttpUrl().newBuilder()
            .apply(params)
            .addQueryParameter("mt_page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article.mtv-card").map { card ->
            val cover = card.selectFirst("img")?.absUrl("src")
            SManga(
                url = storedUrl(cover, card.selectFirst("a")!!.absUrl("href")),
                title = card.selectFirst("h3")!!.text(),
                thumbnailUrl = cover,
                status = card.selectFirst("p")?.text().toStatus(),
            )
        }
        return MangasPage(mangas, document.selectFirst(".mtv-pagination span + a") != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() !in SERIES_PATHS) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null
        val seriesUrl = baseUrl.toHttpUrl().newBuilder().addPathSegments("obra/$slug/").build()
        val document = client.get(seriesUrl, Fetch.DOCUMENT).asJsoup()
        val storedUrl = storedUrl(document.selectFirst("img.mtv-work-cover")?.absUrl("src"), seriesUrl.toString())
        return parseDetails(document, storedUrl).apply { initialized = true }
    }

    // The post id, which only the cover's address holds; the path for a series without a cover
    private fun storedUrl(cover: String?, seriesUrl: String): String = cover?.let { POST_ID_REGEX.find(it) }?.groupValues?.get(1) ?: seriesUrl.toHttpUrl().encodedPath

    // Library entries store the post id, or the series path
    override fun getMangaUrl(manga: SManga): String {
        val url = baseUrl.toHttpUrl()
        return if (manga.url.toLongOrNull() != null) {
            url.newBuilder().addQueryParameter("p", manga.url).build().toString()
        } else {
            url.resolve(manga.url)!!.toString()
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { parseDetails(document, manga.url) },
            chapters = { if (fetchChapters) getChapterList(document) else chapters },
        )
    }

    private fun parseDetails(document: Document, url: String) = SManga(
        url = url,
        title = document.selectFirst("#mtv-work-title")!!.text(),
        thumbnailUrl = document.selectFirst("img.mtv-work-cover")?.absUrl("src"),
        status = document.selectFirst(".mtv-work-copy .mtv-status")?.text().toStatus(),
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".mtv-work-synopsis-copy"))
            .build(),
        rating = SManga.Rating.of(
            document.selectFirst("[data-work-rating-average]")?.text()?.substringBefore('/')?.replace(',', '.')?.toDoubleOrNull(),
            max = 10,
            votes = document.selectFirst("[data-work-rating-count]")?.text()?.substringBefore(' ')?.toIntOrNull(),
        ),
    )

    private suspend fun getChapterList(seriesPage: Document): List<SChapter> {
        val seriesUrl = seriesPage.location().toHttpUrl()
        val pageCount = seriesPage.selectFirst("#mtv-chapters .mtv-pagination span")?.text()?.substringAfterLast(' ')?.toInt() ?: 1
        val otherPages = coroutineScope {
            (2..pageCount).map { page ->
                async {
                    val url = seriesUrl.newBuilder().addQueryParameter("mt_chapter_page", page.toString()).build()
                    client.get(url, Fetch.DOCUMENT.from(seriesUrl)).asJsoup()
                }
            }.awaitAll()
        }
        return (listOf(seriesPage) + otherPages).flatMap { it.select("a.mtv-chapter").map(::chapterFromElement) }
    }

    // Chapters keep the /manga/ paths stored before the site moved them to /obra/
    private fun chapterFromElement(element: Element) = SChapter(
        url = element.absUrl("href").toHttpUrl().newBuilder().setPathSegment(0, "manga").build().encodedPath,
        name = element.selectFirst(".mtv-chapter-title")!!.ownText(),
        dateUpload = Instant.tryParse(element.selectFirst("time")?.attr("datetime")),
    )

    override fun getChapterUrl(chapter: SChapter) = baseUrl.toHttpUrl().resolve(chapter.url)!!.newBuilder()
        .setPathSegment(0, "obra")
        .build()
        .toString()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".mtv-reader-pages img").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl/obras/", Fetch.DOCUMENT).asJsoup()
        return document.select("form.mtv-filters select").map { select ->
            SelectData(
                name = select.parent()!!.ownText(),
                param = select.attr("name"),
                options = select.select("option").map { Option(it.text(), it.attr("value")) },
            )
        }.toJsonElement()
    }

    override fun getFilterList(data: JsonElement?) = FilterList(data?.parseAs<List<SelectData>>().orEmpty().map(::SelectFilter))

    private fun String?.toStatus() = when (this) {
        "Em andamento" -> SManga.Status.ONGOING
        "Concluída" -> SManga.Status.COMPLETED
        "Cancelada" -> SManga.Status.CANCELLED
        "Em pausa", "Hiato" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    companion object {
        // Covers live under the series' post id
        private val POST_ID_REGEX = """/media/(\d+)/""".toRegex()

        // Series paths before and after the site's redesign
        private val SERIES_PATHS = setOf("obra", "manga")
    }
}
