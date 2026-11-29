package eu.kanade.tachiyomi.extension.vi.hentaivnreal

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter

@Source
abstract class HentaiVNReal : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    // ============================== Popular ===============================

    override suspend fun getPopularManga(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(SortFilter(6)),
    )

    // ============================== Latest ================================

    override suspend fun getLatestUpdates(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(SortFilter(1)),
    )

    // ============================== Search ================================

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query)
            if (page > 1) addQueryParameter("page", page.toString())

            filters.forEach { filter ->
                when (filter) {
                    is GenreFilter -> filter.state.forEach { genre ->
                        when (genre.state) {
                            Filter.TriState.STATE_INCLUDE -> addQueryParameter("include", genre.slug)
                            Filter.TriState.STATE_EXCLUDE -> addQueryParameter("exclude", genre.slug)
                        }
                    }

                    is StatusFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                        ?.let { addQueryParameter("status", it) }

                    is SortFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                        ?.let { addQueryParameter("sort", it) }

                    is TypeFilter -> addQueryParameter("type", filter.toUriPart())

                    else -> {}
                }
            }
        }.build()

        return mangaListParse(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/the-loai", Fetch.DOCUMENT).asJsoup()
        .select("a[href^=/the-loai/]")
        .mapNotNull { element ->
            val slug = element.attr("href")
                .removePrefix("/the-loai/")
                .trim('/')
                .takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            val name = element.text().takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            GenreOption(name, slug)
        }
        .distinctBy { it.slug }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // ============================== Lists =================================

    private fun mangaListParse(document: Document): MangasPage {
        val mangas = document.select(".item-list li.item").map { element ->
            SManga.create().apply {
                val link = element.selectFirst(".box-cover a, .box-description a")!!
                setUrlWithoutDomain(link.absUrl("href"))
                title = element.selectFirst(".box-description p a")?.text()
                    ?: link.attr("title").ifEmpty { link.text() }
                thumbnail_url = element.selectFirst("img")?.let(::imageElement)
            }
        }

        val hasNextPage = document.selectFirst("ul.pagination a:contains(Next)") != null
        return MangasPage(mangas, hasNextPage)
    }

    // ============================== Details ===============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") {
            return null
        }

        val mangaPath = "/truyen/${url.pathSegments.getOrNull(1) ?: return null}"

        val manga = SManga.create().apply { setUrlWithoutDomain(mangaPath) }
        return fetchMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
            .apply { initialized = true }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = mangaDetailsParse(document, manga),
            chapters = chapterListParse(document),
        )
    }

    private fun mangaDetailsParse(document: Document, manga: SManga): SManga = SManga.create().apply {
        setUrlWithoutDomain(manga.url)
        val info = document.selectFirst(".page-info") ?: document
        title = info.selectFirst("h1")!!.text()
        author = info.selectFirst("p:has(.info:contains(Tác giả)) a")?.text()

        val otherNames = info.selectFirst("p:has(.info:contains(Tên Khác))")
            ?.selectFirst("span:not(.info)")
            ?.text()
        val synopsis = info.selectFirst("p:has(.info:contains(Nội dung))")
            ?.nextElementSibling()
            ?.wholeText()
            ?.trim()
        description = buildString {
            otherNames?.takeIf { it.isNotBlank() }?.let { append("Tên khác: ", it) }
            synopsis?.takeIf { it.isNotBlank() }?.let {
                if (isNotEmpty()) append("\n")
                append(it)
            }
        }.ifEmpty { null }

        genre = info.select("p:has(.info:contains(Thể Loại)) a.tag")
            .joinToString { it.text() }

        val statusText = info.selectFirst("p:has(.info:contains(Tình Trạng))")
            ?.text()
            ?.lowercase()
        status = when {
            statusText == null -> SManga.UNKNOWN
            "hoàn thành" in statusText -> SManga.COMPLETED
            "đang tiến hành" in statusText -> SManga.ONGOING
            else -> SManga.UNKNOWN
        }

        thumbnail_url = document.selectFirst(".page-ava img")?.let(::imageElement)
    }

    // ============================== Related ===============================

    override val supportsRelatedMangas get() = true

    override suspend fun fetchRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val container = document.selectFirst(".right-info")
            ?: document.selectFirst(".detail-mobile-related")
            ?: return emptyList()

        val related = mutableListOf<SManga>()
        listOf("Truyện cùng tác giả", "Có thể bạn thích").forEach { heading ->
            container.selectFirst(".page-same:has(.bar-title-blue:contains($heading))")
                ?.select("li")
                ?.mapTo(related) { item -> relatedMangaParse(item) }
        }

        return related
            .filterNot { it.url == manga.url }
            .distinctBy { it.url }
    }

    private fun relatedMangaParse(item: Element): SManga = SManga.create().apply {
        val link = item.selectFirst("a[href^=/truyen/]")!!
        setUrlWithoutDomain(link.absUrl("href"))
        title = item.selectFirst(".des-same b")?.text() ?: link.text()
        thumbnail_url = item.selectFirst(".img-same div[style*=url]")
            ?.attr("style")
            ?.let { backgroundUrlRegex.find(it)?.groupValues?.get(2) }
    }

    // ============================== Chapters ==============================

    private fun chapterListParse(document: Document): List<SChapter> = document.select("table.listing tr").mapNotNull { row ->
        val link = row.selectFirst("td a") ?: return@mapNotNull null
        SChapter.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            name = link.text()
            date_upload = dateFormat.tryParseDate(row.select("td:last-child").text())
        }
    }

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("div[class*=xem_anhtruyen] img").mapIndexed { index, img ->
            Page(index, imageUrl = imageElement(img))
        }
    }

    private fun imageElement(element: Element): String? = element.attr("abs:data-src").takeIf { it.isNotBlank() }
        ?: element.attr("abs:src")

    private val dateFormat = DateTimeFormatter.ofPattern("dd/MM/yyyy")
    private val backgroundUrlRegex = Regex("""url\((['"]?)([^'")\s]+)\1""")
}
