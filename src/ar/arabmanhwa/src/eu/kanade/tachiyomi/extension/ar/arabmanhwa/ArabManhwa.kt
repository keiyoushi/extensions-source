package eu.kanade.tachiyomi.extension.ar.arabmanhwa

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
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import kotlin.time.Clock
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class ArabManhwa : KeiSource() {
    override suspend fun getPopularMangaList(page: Int): MangasPage = browse(page, "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse(page, null)

    private suspend fun browse(page: Int, sort: String?): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegment("manga")
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("")
            if (sort != null) addQueryParameter("sort", sort)
        }.build()
        return parseList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) addPathSegments("page/$page")
            addPathSegment("")
            addQueryParameter("s", query)
        }.build()
        return parseList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseList(document: Document): MangasPage {
        val mangas = document.select("article.card").map { element ->
            SManga.create().apply {
                setUrlWithoutDomain(element.selectFirst("a.card__cover")!!.absUrl("href"))
                title = element.selectFirst(".card__title")!!.text()
                thumbnailUrl = element.selectFirst("img")?.absUrl("src")
            }
        }
        return MangasPage(mangas, document.selectFirst("a[rel=next]") != null)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return parseDetails(document).apply { this.url = url.encodedPath }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val knownDates = chapters.associate { it.url to it.dateUpload }
        val chapterList = document.select("a.chapter-row").map { element ->
            SChapter.create().apply {
                setUrlWithoutDomain(element.absUrl("href"))
                name = element.selectFirst(".chapter-row__l")!!.text()
                dateUpload = parseRelativeDate(element.selectFirst(".chapter-row__d")?.text().orEmpty(), knownDates[url])
            }
        }
        return SMangaUpdate(parseDetails(document), chapterList)
    }

    private fun parseDetails(document: Document) = SManga.create().apply {
        title = document.selectFirst("h1.thead__title")!!.text()
        thumbnailUrl = document.selectFirst(".thead__cover img")?.absUrl("src")
        description = document.selectFirst("#syn-body")?.text()
        genres = document.select(".tgenres a").map { it.text() }
        status = when {
            document.selectFirst(".thead__badges .badge--ongoing") != null -> SManga.Status.ONGOING
            document.selectFirst(".thead__badges .badge--completed") != null -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    // The site only shows times like "منذ 8 أشهر" (8 months ago), truncated to whole units with
    // 30-day months. Two of a unit is written in the dual form without a number ("منذ شهرين"),
    // one of a unit has neither. A date stored by an earlier refresh is kept while it still fits
    // the text, so coarse values like "8 months ago" don't move it on every refresh. The window
    // reaches 5 minutes further back as pages can come from the site's cache (s-maxage=300).
    private fun parseRelativeDate(text: String, knownDate: Long?): Long {
        val count = NUMBER_REGEX.find(text)?.value?.toLong()
        val (amount, unit) = RELATIVE_UNITS.firstNotNullOfOrNull { (words, unit) ->
            words.firstOrNull(text::contains)?.let { word -> (count ?: if (word in DUALS) 2L else 1L) to unit }
        } ?: return 0L
        val now = Clock.System.now()
        val newest = (now - unit * amount.toInt()).toEpochMilliseconds()
        val oldest = (now - unit * (amount.toInt() + 1) - PAGE_CACHE_MAX_AGE).toEpochMilliseconds()
        return knownDate?.takeIf { it in oldest..newest } ?: newest
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".reader img[data-src]")
        .mapIndexed { i, img -> Page(i, imageUrl = img.absUrl("data-src")) }

    companion object {
        private val PAGE_CACHE_MAX_AGE = 5.minutes
        private val NUMBER_REGEX = Regex("""\d+""")
        private val DUALS = setOf("دقيقتين", "ساعتين", "يومين", "أسبوعين", "شهرين", "سنتين")
        private val RELATIVE_UNITS = listOf(
            listOf("ثانية", "ثوان") to 1.seconds,
            listOf("دقيقتين", "دقيقة", "دقائق") to 1.minutes,
            listOf("ساعتين", "ساعة", "ساعات") to 1.hours,
            listOf("يومين", "يوم", "أيام") to 1.days,
            listOf("أسبوعين", "أسبوع", "أسابيع") to 7.days,
            listOf("شهرين", "شهر", "أشهر", "شهور") to 30.days,
            listOf("سنتين", "سنة", "سنوات") to 365.days,
        )
    }
}
