package eu.kanade.tachiyomi.extension.es.submanhwa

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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Submanhwa : KeiSource() {

    override val altTitlesHeading = "Nombres alternativos"

    private val dateFormat = DateTimeFormatter.ofPattern("d MMM. yyyy", Locale.ENGLISH)

    override fun Headers.Builder.configureHeaders(): Headers.Builder = add("Accept-Language", "es-PE,es;q=0.9,en-US;q=0.8,en;q=0.7")

    // /biblioteca?sort=popular has the same order but is behind a Cloudflare challenge
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("filterList")
            addQueryParameter("page", page.toString())
            addQueryParameter("sortBy", "views")
            addQueryParameter("asc", "false")
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select(".series-card").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.selectFirst("a")!!.absUrl("href")),
                title = element.selectFirst(".series-title")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("li a[rel=next]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("a.up-card").mapNotNull { element ->
            val href = element.absUrl("href").takeIf(String::isNotBlank) ?: return@mapNotNull null
            SManga(
                url = getUrlWithoutDomain(href),
                title = element.selectFirst("div.up-title")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.imgAttr(),
            )
        }
        return MangasPage(mangas, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.pathSegments.count(String::isNotBlank) < 2) return null
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseDetails(document, url.encodedPath).apply { initialized = true }
    }

    override suspend fun getSearchMangaList(
        page: Int,
        query: String,
        filters: FilterList,
    ): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("biblioteca")
            if (query.isNotEmpty()) addQueryParameter("search", query)
            filters.filterIsInstance<UriPartFilter>().forEach { filter ->
                if (filter.selected.isNotEmpty()) addQueryParameter(filter.param, filter.selected)
            }
            addQueryParameter("page", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("a.lib-card").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.absUrl("href")),
                title = element.selectFirst(".lib-title")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst(".lib-pages a[aria-label=Siguiente]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override val supportRelatedMangasBySearch = true

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(
            manga = { if (fetchDetails) parseDetails(document, manga.url) else manga },
            chapters = { if (fetchChapters) getChapterList(document) else chapters },
        )
    }

    private fun parseDetails(document: Document, url: String): SManga {
        val info = document.selectFirst(".sr-info")
        val meta = info?.selectFirst(".sr-meta")

        val stats = info?.select(".sr-stats .sr-stat")?.map { it.text() }.orEmpty()
        val altNames = info?.selectFirst(".sr-alt")?.text()?.split(ALT_DELIMITER).orEmpty()

        return SManga(
            url = url,
            title = document.selectFirst(".sr-info > h1")!!.text(),
            thumbnailUrl = document.selectFirst("img.sr-cover")?.absUrl("src"),
            description = MarkdownDescription.Builder()
                .info(*stats.toTypedArray())
                .description(document.selectFirst(".sr-summary > p")?.text())
                .build(),
            altTitles = altNames,
            status = when {
                info?.selectFirst(".ongoing") != null -> SManga.Status.ONGOING
                info?.selectFirst(".ended") != null -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            author = meta?.select("dt:contains(Autor(es)) + dd a")?.joinToString { it.text() },
            artist = meta?.select("dt:contains(Artist(s)) + dd a")?.joinToString { it.text() },
            genres = info?.select(".sr-badge.type, .sr-cat, .sr-tag")?.map { it.text() }.orEmpty(),
            originalLanguage = when (info?.selectFirst(".sr-badge.type")?.text()?.lowercase()) {
                "manga" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            },
            contentRating = info?.selectFirst(".sr-badge.type")?.text()?.let {
                when {
                    "🔞" in it -> SManga.ContentRating.Adults
                    "+15" in it -> SManga.ContentRating.Teen
                    else -> null
                }
            },
        )
    }

    private suspend fun getChapterList(document: Document): List<SChapter> {
        val mangaId = document.selectFirst("#item-rating")?.attr("data-item")
            ?: throw Exception("No se pudo encontrar el ID del manga")

        val chapterList = mutableListOf<SChapter>()
        var page = 1
        do {
            val url = "$baseUrl/lista-capitulos/serie/$mangaId?orden=desc&offset=${(page - 1) * CHAPTERS_PER_PAGE}&limit=$CHAPTERS_PER_PAGE"
            val chapterListDto = client.get(url, Fetch.XHR).parseAs<ChapterListDto>()
            val chapters = parseChapterList(Jsoup.parseBodyFragment(chapterListDto.html, baseUrl))
            if (chapters.isEmpty()) break
            chapterList.addAll(chapters)
            page++
        } while (chapterListDto.hasNext)

        return chapterList
    }

    private fun parseChapterList(html: Document): List<SChapter> = html.select("[id^=chapter-card]").map { element ->
        val a = element.selectFirst("a.lc-t")!!
        val date = element.selectFirst(".lc-d")?.ownText()
        SChapter(
            url = getUrlWithoutDomain(a.absUrl("href")),
            name = a.text(),
            dateUpload = dateFormat.tryParseDate(date?.removePrefix("🕒 ")),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("#all img").mapIndexed { idx, img ->
            Page(idx, imageUrl = img.imgAttr())
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/biblioteca", Fetch.DOCUMENT).asJsoup()
        .select("a.tag-chip")
        .mapNotNull { chip ->
            chip.absUrl("href").toHttpUrl().queryParameter("genre")?.let { chip.ownText() to it }
        }
        .distinctBy { it.second }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>().orEmpty()

        return FilterList(
            buildList {
                add(SortFilter())
                add(TypeFilter())
                add(StatusFilter())
                if (genres.isNotEmpty()) add(GenreFilter(genres))
            },
        )
    }

    private fun Element.imgAttr(): String = when {
        hasAttr("data-src") -> attr("abs:data-src")
        else -> attr("abs:src")
    }

    @Serializable
    class ChapterListDto(
        val html: String,
        @SerialName("mas") val hasNext: Boolean,
    )

    companion object {
        private val ALT_DELIMITER = Regex("""[|/•,;]""")
        private const val CHAPTERS_PER_PAGE = 50
    }
}
