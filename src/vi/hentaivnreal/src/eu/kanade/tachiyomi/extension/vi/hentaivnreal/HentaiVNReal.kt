package eu.kanade.tachiyomi.extension.vi.hentaivnreal

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter

@Source
abstract class HentaiVNReal : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(
        page,
        "",
        FilterList(SortFilter(6)),
    )

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(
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
        val mangas = document.select(".item-list li.item").mapNotNull { element ->
            val link = element.selectFirst(".box-cover a, .box-description a") ?: return@mapNotNull null
            val title = element.selectFirst(".box-description p a")?.text()
                ?: link.attr("title").ifEmpty { link.text() }
            SManga(
                url = link.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null,
                title = title,
                thumbnailUrl = element.selectFirst("img")?.let(::imageElement),
            )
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

        val manga = SManga(url = mangaPath, title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
            .apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) mangaDetailsParse(document, manga) else manga
            },
            chapters = {
                if (fetchChapters && document != null) {
                    chapterListParse(document, scanlators(document))
                } else {
                    chapters
                }
            },
        )
    }

    private fun scanlators(document: Document): List<String> = document
        .selectFirst(".page-info p:has(.info:contains(Nhóm dịch))")
        ?.select("a.info-link")
        ?.mapNotNull { it.text().takeIf(String::isNotEmpty) }
        .orEmpty()
        .distinct()

    private fun mangaDetailsParse(document: Document, manga: SManga): SManga {
        val info = document.selectFirst(".page-info") ?: document
        val title = info.selectFirst("h1")!!.text()
        val genres = info.select("p:has(.info:contains(Thể Loại)) a.tag")
            .map { it.text() }
            .filter { it.isNotEmpty() }
        val otherNames = info.selectFirst("p:has(.info:contains(Tên Khác))")
            ?.selectFirst("span:not(.info)")
            ?.text()
        val synopsis = info.selectFirst("p:has(.info:contains(Nội dung))")
            ?.nextElementSibling()
            ?.wholeText()
            ?.trim()
        val statusText = info.selectFirst("p:has(.info:contains(Tình Trạng))")
            ?.text()
            ?.lowercase()
        return SManga(
            url = manga.url,
            title = title,
            altTitles = listOfNotNull(otherNames),
            thumbnailUrl = document.selectFirst(".page-ava img")?.let(::imageElement),
            author = info.selectFirst("p:has(.info:contains(Tác giả)) a")?.text(),
            description = MarkdownDescription.Builder()
                .description(synopsis)
                .build(),
            genres = genres,
            originalLanguage = genres.firstNotNullOfOrNull { comicTypeLanguage(it) },
            contentRating = SManga.ContentRating.Adults,
            status = when {
                statusText == null -> SManga.Status.UNKNOWN
                "hoàn thành" in statusText -> SManga.Status.COMPLETED
                "đang tiến hành" in statusText -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            stats = SManga.Stats(
                views = info.selectFirst("p:has(.info:contains(Lượt xem)) > span:not(.info):not(.bookmark)")
                    ?.text()
                    ?.parseCount(),
            ),
            extraInfo = listOfNotNull(
                scanlators(document).takeIf { it.isNotEmpty() }
                    ?.let { SManga.ExtraInfo("Nhóm dịch", it) },
            ),
        )
    }

    // ============================== Related ===============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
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

    private fun relatedMangaParse(item: Element): SManga {
        val link = item.selectFirst("a[href^=/truyen/]")!!
        return SManga(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            title = item.selectFirst(".des-same b")?.text() ?: link.text(),
            thumbnailUrl = item.selectFirst(".img-same div[style*=url]")
                ?.attr("style")
                ?.let { backgroundUrlRegex.find(it)?.groupValues?.get(2) },
        )
    }

    // ============================== Chapters ==============================

    private fun chapterListParse(document: Document, scanlators: List<String>): List<SChapter> = document.select("table.listing tr").mapNotNull { row ->
        val link = row.selectFirst("td a") ?: return@mapNotNull null
        val chapterName = link.text()
        SChapter(
            url = link.absUrl("href").toHttpUrlOrNull()?.encodedPath ?: return@mapNotNull null,
            name = chapterName,
            number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN,
            scanlators = scanlators,
            dateUpload = dateFormat.tryParseDate(row.select("td:last-child").text()),
        )
    }

    private val chapterNumberRegex = Regex("""(?i)(?:chap|chương|chuong)\s*([0-9]+(?:\.[0-9]+)?)""")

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
