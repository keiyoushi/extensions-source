package eu.kanade.tachiyomi.extension.ru.rutoki

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale

@Source
abstract class Rutoki :
    KeiSource(),
    ConfigurableSource {
    override val altTitlesHeading = "Другие названия"

    private val preferences by getPreferencesLazy()

    private val sessionMutex = Mutex()

    @Volatile
    private var sessionToken: String? = null

    override val supportsRelatedMangas = true

    override fun OkHttpClient.Builder.configureClient() = apply {
        // The site's certificate chains to GlobalSign Root R46
        trustExtraRoot(Rutoki::class.java.getResourceAsStream("/assets/globalsign-root-r46.pem")!!)
        addInterceptor(TextLayerInterceptor({ "$baseUrl/fonts/Font.ttf" }, id))
        addInterceptor(ImageHostInterceptor())
        rateLimit(2) { it.host == baseUrl.toHttpUrl().host }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        val mangas = POPULAR_SECTIONS.flatMap { section ->
            document.select("#$section a.c-c-m-lp-manga[href]").map { it.cardToSManga() }
        }
        // Cards are per chapter update, so a series can appear more than once
        return MangasPage(mangas.distinctBy { it.url }, false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = latestPage(page, TypeFilter().value)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isEmpty()) return latestPage(page, filters.firstInstance<TypeFilter>().value)

        val genres = filters.firstInstanceOrNull<GenreFilter>()
        val items = sitePost(
            "s.php",
            { Cipher.searchBody(it, query, genres?.included.orEmpty(), genres?.excluded.orEmpty()) },
            { token, response -> Cipher.decodeSearch(token, response) },
        )?.parseAs<SearchResponse>()?.items.orEmpty()
        return MangasPage(items.map { it.toSManga() }, false)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga") return null
        val slug = SLUG.find(url.pathSegments.getOrNull(1).orEmpty())?.value ?: return null
        return mangaDocument(slug).toSManga(slug).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = mangaDocument(manga.url)
        return SMangaUpdate(document.toSManga(manga.url), document.toChapters(manga.url))
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = mangaDocument(manga.url)
        .select("#c-c-mm-similar-list a.c-c-m-lp-manga[href]")
        .map { it.cardToSManga() }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/manga/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        repeat(2) {
            val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
            // Subscription chapters redirect to the series page
            if (document.location().toHttpUrl().pathSegments.last() != chapter.url) return emptyList()
            val token = Cipher.readerToken(document.selectFirst("#xftgmd")!!.attr("data-kyhwme"))
            val response = client.post("$baseUrl/re/e.php", Fetch.XHR.from(chapterUrl), Cipher.readerBody(token)).body.string()
            if (response == STALE_SESSION) return@repeat

            val reader = Cipher.decodeReader(token, response).parseAs<ReaderResponse>()
            return reader.pages.parseAs<List<ReaderPage>>().mapIndexed { index, page ->
                val image = "${reader.imageBase}/$index.jpeg".toHttpUrl().newBuilder()
                    .apply { if (page.textAreas.isNotEmpty()) fragment(page.textAreas.toJsonString()) }
                    .toString()
                Page(index, imageUrl = image)
            }
        }
        throw Exception("Сессия сайта устарела, попробуйте ещё раз")
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
        .select(".sp-m-l-c-g-g-label[data-g]")
        .filter { it.text() !in UNNAMED_GENRES }
        .map { GenreDto(it.attr("data-g").toInt(), it.text()) }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(TypeFilter(), data?.parseAs<List<GenreDto>>()?.let(::GenreFilter)),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = "Показывать главы по подписке"
            summary = "Отмечены 🔒"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private suspend fun latestPage(page: Int, type: String): MangasPage {
        val items = sitePost(
            "m.php",
            { Cipher.latestBody(it, (page - 1) * LATEST_PAGE_SIZE, type) },
            { token, response -> Cipher.decodeLatest(token, response) },
        )?.parseAs<LatestResponse>()?.items.orEmpty()
        return MangasPage(items.map { it.toSManga() }.distinctBy { it.url }, items.size == LATEST_PAGE_SIZE)
    }

    /** Posts to one of the site's `/re/` endpoints with the session token; null when the site found nothing */
    private suspend fun sitePost(
        endpoint: String,
        body: (String) -> FormBody,
        decode: (String, String) -> String,
    ): String? {
        repeat(2) {
            val token = sessionMutex.withLock {
                sessionToken ?: newSessionToken().also { sessionToken = it }
            }
            val response = client.post("$baseUrl/re/$endpoint", Fetch.XHR.from("/"), body(token)).body.string()
            when (response) {
                STALE_SESSION -> sessionMutex.withLock { if (sessionToken == token) sessionToken = null }
                CAPTCHA -> throw Exception("Сайт просит пройти проверку: откройте его в WebView")
                EMPTY -> return null
                else -> return decode(token, response)
            }
        }
        throw Exception("Сессия сайта устарела, попробуйте ещё раз")
    }

    private suspend fun newSessionToken(): String {
        val blob = client.get(baseUrl, Fetch.DOCUMENT).asJsoup().selectFirst("#jwprqzo")?.attr("data-kyhwme")
            ?: throw Exception("Не удалось получить сессию сайта")
        return Cipher.sessionToken(blob)
    }

    private suspend fun mangaDocument(slug: String): Document = client.get("$baseUrl/manga/$slug", Fetch.DOCUMENT).asJsoup()

    private fun Element.cardToSManga() = SManga(
        url = SLUG.find(absUrl("href").toHttpUrl().pathSegments.last())!!.value,
        title = selectFirst(".c-c-m-lp-m-title")!!.attr("title"),
        thumbnailUrl = selectFirst("img")?.absUrl("src"),
    )

    private fun Document.toSManga(slug: String): SManga {
        val info = selectFirst("#c-c-mm-i-right")!!
        val names = info.selectFirst("#c-c-mm-i-r-name")!!.text().split(" • ")
        val votes = info.selectFirst("#c-c-mm-i-r-r-votes")?.text()?.filter(Char::isDigit)
        return SManga(
            url = slug,
            title = names.first(),
            thumbnailUrl = selectFirst("#c-c-mm-i-l-image img")?.absUrl("src"),
            genres = (
                listOfNotNull(info.selectFirst(".c-c-mm-manga-type-badge span")?.text()) +
                    info.select(".c-c-m-lu-m-i-genres > div").map { it.text() }
                ),
            originalLanguage = when (info.selectFirst(".c-c-mm-manga-type-badge span")?.text()) {
                "Манга" -> "ja"
                "Манхва" -> "ko"
                "Маньхуа" -> "zh"
                else -> null
            },
            altTitles = (names.drop(1) + scriptNames()).distinct(),
            rating = SManga.Rating.of(info.selectFirst("#c-c-mm-i-r-r-score")?.text()?.toDoubleOrNull(), max = 10, votes = votes?.toIntOrNull()),
            description = MarkdownDescription.Builder()
                .info(info.infoRow("Выпуск:"))
                .description(selectFirst("#c-c-mm-d-desc"))
                .build(),
        )
    }

    /** English and original titles, which an inline script fills in with backslash-escaped strings */
    private fun Document.scriptNames(): List<String> = select("script:not([src])").flatMap { script ->
        SCRIPT_NAME.findAll(script.data()).map { ESCAPE.replace(it.groupValues[1]) { escaped -> escaped.groupValues[1] } }
    }.filter { it.isNotEmpty() }

    private fun Element.infoRow(label: String): String? = children()
        .firstOrNull { it.childrenSize() == 2 && it.child(0).text() == label }
        ?.child(1)?.text()

    /** Series with an official source list it in a second tab, its chapter urls marked `n` instead of `c` */
    private fun Document.toChapters(slug: String): List<SChapter> {
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)
        val tabs = select("#c-c-mm-c-tabs [data-tab]").associate { it.attr("data-tab") to it.text() }
        return CHAPTER_LISTS.flatMap { (tab, list, marker) ->
            select("$list .c-c-mm-c-l-l-line:not(.c-c-mm-c-l-l-header)").mapNotNull { line ->
                val number = line.selectFirst("span[title=Глава]")!!.text()
                val locked = line.hasClass("c-c-mm-c-locked")
                if (locked && !showLocked) return@mapNotNull null
                // Locked rows have no link; this is the url the site redirects from
                SChapter(
                    url = line.selectFirst("a[href]")?.absUrl("href")?.toHttpUrl()?.pathSegments?.last()
                        ?: "$slug$marker${number.replace('.', '-')}",
                    name = if (locked) "🔒 Глава $number" else "Глава $number",
                    dateUpload = line.selectFirst("span[title=Загружена]")?.text().toDate(),
                    scanlators = listOfNotNull(tabs[tab]),
                ) to number.toFloatOrNull()
            }
        }.sortedByDescending { it.second }.map { it.first }
    }

    private fun String?.toDate(): Long = when (this) {
        "Сегодня" -> LocalDate.now(SITE_ZONE).atStartOfDay(SITE_ZONE).toInstant().toEpochMilli()
        "Вчера" -> LocalDate.now(SITE_ZONE).minusDays(1).atStartOfDay(SITE_ZONE).toInstant().toEpochMilli()
        else -> DATE_FORMAT.tryParseDate(this, SITE_ZONE)
    }

    companion object {
        private const val PREF_SHOW_LOCKED = "show_locked"
        private const val LATEST_PAGE_SIZE = 40
        private const val STALE_SESSION = "ca"
        private const val CAPTCHA = "captcha"
        private const val EMPTY = "[]"
        private val UNNAMED_GENRES = setOf("", "#")

        private val POPULAR_SECTIONS = listOf("c-c-m-last-first", "c-c-m-last-first-manga", "c-c-m-last-first-manhua")
        private val CHAPTER_LISTS = listOf(
            Triple("our", "#c-c-mm-c-l-lines", 'c'),
            Triple("official", "#c-c-mm-oc-l-lines", 'n'),
        )
        private val SCRIPT_NAME = Regex("""getElementById\('c-c-mm-i-r-(?:eng-name|original)'\)\.textContent="((?:[^"\\]|\\.)*)"""")
        private val ESCAPE = Regex("""\\(.)""")
        private val SLUG = Regex("""^[a-z]+\d+""")
        private val SITE_ZONE = ZoneId.of("Europe/Moscow")
        private val DATE_FORMAT = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("d MMMM yyyy")
            .toFormatter(Locale.forLanguageTag("ru"))
    }
}
