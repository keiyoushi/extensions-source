package eu.kanade.tachiyomi.extension.th.mangablackcat

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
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
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit

@Source
abstract class MangaBlackCat : KeiSource() {

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("manga")
            .addQueryParameter("sort", "popular")
            .addQueryParameter("page", page.toString())
            .build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("latest")
            .addQueryParameter("page", page.toString())
            .build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        // The search page ignores status and genres, and sorts differently from /manga
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addPathSegment("search")
                addQueryParameter("q", query)
                filters.firstInstanceOrNull<TypeFilter>()?.selected?.let { addQueryParameter("type", it) }
                filters.firstInstanceOrNull<SearchSortFilter>()?.selected?.let { addQueryParameter("sort", it) }
            } else {
                addPathSegment("manga")
                filters.firstInstanceOrNull<StatusFilter>()?.selected?.let { addQueryParameter("status", it) }
                filters.firstInstanceOrNull<GenreFilter>()?.checkedIds?.forEach { addQueryParameter("genres[]", it) }
                filters.firstInstanceOrNull<SortFilter>()?.selected?.let { addQueryParameter("sort", it) }
            }
            addQueryParameter("page", page.toString())
        }.build()

        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseMangaList(document: Document): MangasPage {
        val manga = document.select("article.manga-card").map { it.toSManga() }
        val hasNextPage = document.selectFirst("a[rel=next]") != null

        return MangasPage(manga, hasNextPage)
    }

    private fun Element.toSManga(): SManga {
        // The h3 can carry an "UP" badge; the cover's alt is the plain title
        val image = selectFirst("img")!!
        // The card shows the first genre and the view count, separated by a middot
        val genre = selectFirst("p")?.text()?.substringBefore("·")?.trim()

        return SManga(
            url = getUrlWithoutDomain(selectFirst("a[href]")!!.absUrl("href")),
            title = image.attrOrNull("alt")!!,
            thumbnailUrl = image.absUrl("src"),
            genres = listOfNotNull(genre?.takeIf { it.isNotEmpty() }),
        )
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(mangaDetailsParse(document, manga)) {
            if (fetchChapters) chapterListParse(document) else chapters
        }
    }

    private fun mangaDetailsParse(document: Document, manga: SManga): SManga {
        // Comment threads carry their own ld+json block
        val jsonLd = document.select("script[type=application/ld+json]")
            .map { it.data() }
            .firstOrNull { "\"ComicSeries\"" in it }
            ?.parseAs<ComicSeriesDto>()

        // The aggregate rating is only in the rating-stars Livewire component's state
        val rating = document.selectFirst("[wire:snapshot*=rating-stars]")
            ?.attr("wire:snapshot")
            ?.parseAs<RatingSnapshotDto>()
            ?.data
            ?.takeIf { it.count > 0 }

        return manga.apply {
            title = document.selectFirst("article h1")!!.text()
            thumbnailUrl = document.selectFirst("article figure img")?.absUrl("src")
            // "Unknown" is the site's placeholder on series without an author
            author = jsonLd?.author?.name?.takeUnless { it == "Unknown" }
            status = when (document.asideValue("สถานะ")) {
                "กำลังอัพเดท" -> SManga.Status.ONGOING
                "จบแล้ว" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            }
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("article [x-data*=expanded] > [class*=leading-relaxed]"))
                .build()
            this.rating = SManga.Rating.of(rating?.average, max = 5, votes = rating?.count)
            stats = SManga.Stats(views = document.asideValue("ยอดวิว")?.parseCount())
            // The site lists the type (manga, manhwa, manhua) last
            genres = document.select("aside a[href*=/genre/]")
                .sortedByDescending { it.absUrl("href").toHttpUrl().pathSegments.last() in TYPE_GENRES }
                .map { it.text() }
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "manga") return null
        val slug = segments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null

        val manga = SManga(url = "/manga/$slug", title = slug)
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return mangaDetailsParse(document, manga).apply { initialized = true }
    }

    // Pages list the chapters oldest first, 20 each; page 1 links the last page
    private suspend fun chapterListParse(firstPage: Document): List<SChapter> {
        val mangaUrl = firstPage.location()
        val httpUrl = mangaUrl.toHttpUrl()
        val lastPage = firstPage.select("a[href*=page=]")
            .map { it.absUrl("href").toHttpUrl() }
            .filter { it.encodedPath == httpUrl.encodedPath }
            .mapNotNull { it.queryParameter("page")?.toIntOrNull() }
            .maxOrNull() ?: 1
        val otherPages = coroutineScope {
            (2..lastPage).map { page ->
                async {
                    val url = httpUrl.newBuilder().addQueryParameter("page", page.toString()).build()
                    client.get(url, Fetch.DOCUMENT.from(mangaUrl)).asJsoup()
                }
            }.awaitAll()
        }

        return (listOf(firstPage) + otherPages).flatMap(::parseChapters).reversed()
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select("a.chapter-card-link[data-chapter-number]").map { card ->
        SChapter(
            url = getUrlWithoutDomain(card.absUrl("href")),
            name = card.selectFirst("h4")!!.text(),
            number = card.attr("data-chapter-number").toDoubleOrNull() ?: Double.NaN,
            dateUpload = card.selectFirst("p")?.text().parseRelativeDate(),
        )
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val chapterUrl = document.location()

        return document.select(".reader-protected img[src]")
            .mapIndexed { index, img -> Page(index, url = chapterUrl, imageUrl = img.absUrl("src")) }
    }

    override fun getImageRequest(page: Page): Request = super.getImageRequest(page).newBuilder()
        .fetch(imageFetch.from(page.url))
        .build()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val url = baseUrl.toHttpUrl().newBuilder().addPathSegment("manga").build()
        return client.get(url, Fetch.DOCUMENT).asJsoup()
            .select("input[wire:model.live=selectedGenres]")
            .map { GenreDto(id = it.attr("value"), name = it.parent()!!.text()) }
            .toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        buildList {
            add(Filter.Header("ค้นหา"))
            add(TypeFilter())
            add(SearchSortFilter())
            add(Filter.Separator())
            add(Filter.Header("มังงะทั้งหมด"))
            add(SortFilter())
            add(StatusFilter())
            data?.parseAs<List<GenreDto>>()?.let { add(GenreFilter(it)) }
        },
    )

    private fun Document.asideValue(label: String): String? = select("aside dl dt")
        .firstOrNull { it.text() == label }
        ?.nextElementSibling()
        ?.textOrNull()

    // Every chapter date is relative ("3h ago", "2mos ago", "1yr ago")
    private fun String?.parseRelativeDate(): Long {
        val match = this?.let { RELATIVE_DATE_REGEX.find(it) } ?: return 0L
        val unit = when (match.groupValues[2]) {
            "s" -> ChronoUnit.SECONDS
            "m" -> ChronoUnit.MINUTES
            "h" -> ChronoUnit.HOURS
            "d" -> ChronoUnit.DAYS
            "w" -> ChronoUnit.WEEKS
            "mo", "mos" -> ChronoUnit.MONTHS
            "yr", "yrs" -> ChronoUnit.YEARS
            else -> return 0L
        }
        return ZonedDateTime.now().minus(match.groupValues[1].toLong(), unit).toInstant().toEpochMilli()
    }

    private companion object {
        val RELATIVE_DATE_REGEX = """(\d+)\s*([a-z]+)\s+ago""".toRegex()
        val TYPE_GENRES = setOf("manga", "manhwa", "manhua")
    }
}
