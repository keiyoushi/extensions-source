package eu.kanade.tachiyomi.multisrc.foolslide

import androidx.preference.CheckBoxPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.selectLast
import keiyoushi.utils.tryParseDate
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import java.util.Locale

abstract class FoolSlide :
    KeiSource(),
    ConfigurableSource {

    protected open val urlModifier = ""

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl$urlModifier/directory/$page/", Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select(popularMangaSelector()).map(::popularMangaFromElement),
            hasNextPage = document.selectFirst(popularMangaNextPageSelector()) != null,
        )
    }

    open fun popularMangaSelector() = "div.group"

    open fun popularMangaFromElement(element: Element): SManga = mangaFromElement(element).apply {
        thumbnailUrl = element.selectFirst("img")?.let(::coverUrl)
    }

    open fun popularMangaNextPageSelector() = "div.next"

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = client.get("$baseUrl$urlModifier/latest/$page/", Fetch.DOCUMENT).asJsoup()
        return MangasPage(
            mangas = document.select(latestUpdatesSelector()).map(::latestUpdatesFromElement),
            hasNextPage = document.selectFirst(latestUpdatesNextPageSelector()) != null,
        )
    }

    open fun latestUpdatesSelector() = "div.group"

    open fun latestUpdatesFromElement(element: Element): SManga = mangaFromElement(element)

    open fun latestUpdatesNextPageSelector() = "div.next"

    // All the results come on one page
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val form = FormBody.Builder().add("search", query).build()
        val document = client.post("$baseUrl$urlModifier/search/", Fetch.DOCUMENT, form).asJsoup()
        return MangasPage(document.select(searchMangaSelector()).map(::searchMangaFromElement), hasNextPage = false)
    }

    open fun searchMangaSelector() = "div.group"

    open fun searchMangaFromElement(element: Element): SManga = mangaFromElement(element)

    private fun mangaFromElement(element: Element): SManga {
        val link = element.selectFirst("a[title]")!!
        return SManga(url = getUrlWithoutDomain(link.absUrl("href")), title = link.text())
    }

    private fun coverUrl(image: Element): String = image.absUrl("src").replace("/thumb_", "/")

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), adultHeaders, Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = { if (fetchDetails) mangaDetailsParse(document).apply { url = manga.url } else manga },
            chapters = { document.select(chapterListSelector()).map(::chapterFromElement) },
        )
    }

    protected open val mangaDetailsInfoSelector = "div.info"

    open suspend fun mangaDetailsParse(document: Document): SManga {
        val info = document.selectFirst(mangaDetailsInfoSelector)
        val facts = info?.select("b").orEmpty().associate { label ->
            val value = (label.nextSibling() as? TextNode)?.wholeText.orEmpty()
            label.text().lowercase(Locale.ROOT) to value.trim().removePrefix(":").trim()
        }
        fun fact(vararg names: String) = facts.entries
            .firstOrNull { (label, value) -> value.isNotEmpty() && names.any { it in label } }
            ?.value
        return SManga(
            url = getUrlWithoutDomain(document.location()),
            title = document.title().substringBeforeLast(" :: "),
            thumbnailUrl = getDetailsThumbnail(document),
            author = fact("author", "autore"),
            artist = fact("artist"),
            description = MarkdownDescription.Builder()
                .description(fact("synopsis", "description", "descripción", "trama"))
                .build(),
            stats = SManga.Stats(views = info?.let(::viewCount)),
        )
    }

    // Some readers count the views of their series and chapters
    private fun viewCount(element: Element): Long? = VIEWS_REGEX.find(element.text())?.groupValues?.get(1)?.parseCount()

    // If there's no image on the details page, get the first page of the first chapter
    private suspend fun getDetailsThumbnail(document: Document): String? {
        document.selectFirst("div.thumbnail img, table.thumb img")?.let { return coverUrl(it) }
        val chapter = document.selectLast(chapterListSelector())?.selectFirst(chapterUrlSelector) ?: return null
        val reader = client.get(chapter.absUrl("href"), adultHeaders, Fetch.DOCUMENT).asJsoup()
        return pageListParse(reader).firstOrNull()?.imageUrl
    }

    protected val preferences by getPreferencesLazy()

    protected open val allowAdult: Boolean
        get() = preferences.getBoolean("adult", true)

    protected val adultHeaders: Headers get() = headersBuilder().add("Adult", "true").build()

    override fun OkHttpClient.Builder.configureClient() = sendAdultForm()

    protected fun OkHttpClient.Builder.sendAdultForm(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        if (request.header("Adult") != "true") return@addInterceptor chain.proceed(request)
        val newRequest = request.newBuilder().removeHeader("Adult")
        if (allowAdult) {
            newRequest.header("Origin", baseUrl).post(FormBody.Builder().add("adult", "true").build())
        }
        chain.proceed(newRequest.build())
    }

    open fun chapterListSelector() = "div.group div.element, div.list div.element"

    protected open val chapterDateSelector = "div.meta_r"

    protected open val chapterUrlSelector = "a[title]"

    open fun chapterFromElement(element: Element): SChapter {
        val link = element.selectFirst(chapterUrlSelector)!!
        val release = element.selectFirst(chapterDateSelector)!!
        val url = getUrlWithoutDomain(link.absUrl("href"))
        val numbers = CHAPTER_PATH.find(url)?.groupValues
        return SChapter(
            url = url,
            name = link.text(),
            volume = numbers?.let { it[1].toInt() }?.takeIf { it > 0 },
            // One-shots and prologues are chapter 0, only their name tells them apart
            number = numbers?.let { "${it[2]}.${it[3].ifEmpty { "0" }}".toDouble() }?.takeIf { it > 0 } ?: Double.NaN,
            scanlators = release.select("a").eachText(),
            dateUpload = parseChapterDate(release.ownText().substringAfter(", ")),
            stats = SChapter.Stats(views = viewCount(element)),
        )
    }

    protected fun parseChapterDate(date: String): Long {
        val text = date.lowercase(Locale.ROOT)
        val today = ZonedDateTime.now().truncatedTo(ChronoUnit.DAYS)
        val day = when {
            text.endsWith(" ago") -> parseRelativeDate(text)
            text.startsWith("yesterday") -> today.minusDays(1)
            text.startsWith("today") -> today
            text.startsWith("tomorrow") -> today.plusDays(1)
            else -> null
        }
        if (day != null) return day.toInstant().toEpochMilli()
        val dateOnly = date.replace(ORDINAL_SUFFIX, "")
        return DATE_FORMATS.firstNotNullOfOrNull { format -> format.tryParseDate(dateOnly).takeIf { it > 0 } } ?: 0L
    }

    /**
     * Parses dates in this form:
     * `11 days ago`
     */
    private fun parseRelativeDate(date: String): ZonedDateTime? {
        val (number, name) = RELATIVE_DATE.matchEntire(date)?.destructured ?: return null
        val unit = when (name) {
            "year", "yr" -> ChronoUnit.YEARS
            "month" -> ChronoUnit.MONTHS
            "week", "wk" -> ChronoUnit.WEEKS
            "day" -> ChronoUnit.DAYS
            "hour", "hr" -> ChronoUnit.HOURS
            "minute", "min" -> ChronoUnit.MINUTES
            else -> ChronoUnit.SECONDS
        }
        return ZonedDateTime.now().minus(number.toLong(), unit)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = pageListParse(client.get(getChapterUrl(chapter), adultHeaders, Fetch.DOCUMENT).asJsoup())

    open fun pageListParse(document: Document): List<Page> {
        val pages = document.selectFirst("script:containsData(var pages = )")!!.data()
            .substringAfter("var pages = ")
            .substringBefore("];")
        val reader = document.location().toHttpUrl()
        return "$pages]".parseAs<List<PageDto>>().mapIndexed { index, page ->
            Page(index, imageUrl = reader.resolve(page.url)!!.toString())
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        CheckBoxPreference(screen.context).apply {
            key = "adult"
            title = "Show adult content"
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    companion object {
        // "/read/<series>/<language>/<volume>/<chapter>/", then the part of a split chapter
        private val CHAPTER_PATH = Regex("""/read/[^/]+/[^/]+/(\d+)/(\d+)/(?:(\d+)/)?""")
        private val VIEWS_REGEX = Regex("""(?:Readings|Lecturas): (\d+)""")
        private val RELATIVE_DATE = Regex("""(\d+) (year|yr|month|week|wk|day|hour|hr|minute|min|second|sec)s? ago""")
        private val ORDINAL_SUFFIX = Regex("""(?<=\d)(?:st|nd|rd|th)\b""")
        private val DATE_FORMATS = listOf(
            DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.US),
            DateTimeFormatter.ofPattern("d MMMM, yyyy", Locale.US),
            DateTimeFormatterBuilder().appendPattern("d MMMM")
                .parseDefaulting(ChronoField.YEAR, LocalDate.now().year.toLong())
                .toFormatter(Locale.US),
        )
    }
}
