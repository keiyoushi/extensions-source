package eu.kanade.tachiyomi.extension.en.webnex

import android.content.SharedPreferences
import android.webkit.WebResourceResponse
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.WebViewScope
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.languageTag
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.runWebView
import keiyoushi.utils.runWebViewBlocking
import keiyoushi.utils.textOrNull
import keiyoushi.utils.tryParse
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant

@Source
abstract class Webnex :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = addInterceptor(::scriptPageInterceptor)

    // Script-only page: sets a cookie for the client it was sent to, then reloads
    private fun scriptPageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)
        if (!response.isScriptPage()) return response
        val html = response.body.string()
        try {
            runWebViewBlocking<Unit>(chain.call()) { runScripts(response.request.url, html) }
        } catch (e: Exception) {
            throw e as? IOException ?: IOException("Open in WebView, then try again", e)
        }
        val retry = chain.proceed(request)
        if (retry.isScriptPage()) {
            retry.close()
            throw IOException("Open in WebView, then try again")
        }
        return retry
    }

    // The site's real pages load /_next/ assets from their head
    private fun Response.isScriptPage() = isSuccessful && body.contentType()?.subtype == "html" && "/_next/" !in peekBody(16 * 1024).string()

    // Runs a page's inline scripts without any network, for the cookies they set
    private fun WebViewScope<Unit>.runScripts(url: HttpUrl, html: String) {
        userAgent = headers["User-Agent"]!!
        interceptRequest { WebResourceResponse("text/plain", "UTF-8", ByteArray(0).inputStream()) }
        // Read back, so the cookies are stored before the next request
        onPageFinished { evaluateJs("document.cookie") { resolve(Unit) } }
        loadData(url.toString(), html)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter("coverage"), RatingFilter(preferences.rating)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getCards(
        baseUrl.toHttpUrl().newBuilder().addQueryParameter("latest", page.toString()).build(),
        "section.latest-section",
    )

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/browse".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) addQueryParameter("q", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return getCards(url)
    }

    private suspend fun getCards(url: HttpUrl, section: String = ""): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asDocument()
        val mangas = document.select("$section li.card-item a.card-link").map { element ->
            SManga(
                url = element.absUrl("href").toHttpUrl().pathSegments[1],
                title = element.selectFirst(".card-title")!!.text(),
                thumbnailUrl = element.selectFirst("img.cover-img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("a[aria-label=Next page]") != null

        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        if (url.host != baseUrl.toHttpUrl().host) return MangasPage(emptyList(), false)
        return when (url.pathSegments[0]) {
            "browse" -> getCards(url.newBuilder().setQueryParameter("page", page.toString()).build())
            "groups" -> getCards(
                url.newBuilder().query(null)
                    .addQueryParameter("tab", "series")
                    .addQueryParameter("page", page.toString())
                    .build(),
            )
            else -> super.getMangasByUrl(url, page)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = when (url.pathSegments[0]) {
            "manga" -> url.pathSegments.getOrNull(1) ?: return null
            "read" -> client.get(url.newBuilder().query(null).build(), Fetch.DOCUMENT).asJsoup().readerProps()
                ?.series?.href?.let { baseUrl.toHttpUrl().resolve(it)!!.pathSegments[1] } ?: return null
            else -> return null
        }

        return getMangaUpdate(
            manga = SManga(url = slug, title = ""),
            chapters = emptyList(),
            fetchDetails = true,
            fetchChapters = false,
        ).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asDocument()
        return SMangaUpdate(
            manga = { parseDetails(document, manga.url) },
            chapters = {
                if (!fetchChapters) {
                    chapters
                } else {
                    val lastPage = document.select(".pagination-page a[href$=#chapters]").mapNotNull { it.text().toIntOrNull() }.maxOrNull() ?: 1
                    val mangaUrl = getMangaUrl(manga).toHttpUrl()
                    val otherPages = coroutineScope {
                        (2..lastPage).map { page ->
                            async { client.get(mangaUrl.newBuilder().addQueryParameter("page", page.toString()).build(), Fetch.DOCUMENT).asDocument() }
                        }.awaitAll()
                    }

                    // Dropdown uploads only have a relative time, so keep the date estimated when they were first seen.
                    val knownDates = chapters.associate { it.url to it.dateUpload }
                    (listOf(document) + otherPages).flatMap { parseChapters(it, knownDates) }
                }
            },
        )
    }

    private fun parseDetails(document: Document, slug: String): SManga {
        val kind = document.selectFirst(".series-badges a[href*=kind=]")?.text()
        // Original language and content rating, a safe series has no rating
        val facts = document.select(".series-badges > li.series-badge:not(:has(.dot))").map { it.text() }
        val (ratings, languages) = facts.partition { it in CONTENT_RATINGS }
        // Every genre and tag, including those behind the tag cloud's "+N more"
        val tags = document.extractNextJs<TagsDto> { it is JsonObject && "genres" in it && "tags" in it }
        val links = document.select(".tracker-row a").associate { it.attr("title") to it.absUrl("href") }

        return SManga(
            url = slug,
            title = document.selectFirst("h1.series-title")?.text() ?: throw Exception("Series not found"),
            altTitles = document.select(".series-alt-name").map { it.text() },
            thumbnailUrl = document.selectFirst(".series-top-cover img")?.absUrl("src"),
            author = document.select(".series-credits a[href*=author=]").joinToString { it.text() }.ifEmpty { null },
            artist = document.select(".series-credits a[href*=artist=]").joinToString { it.text() }.ifEmpty { null },
            status = when (document.selectFirst(".series-badges li:has(.dot)")?.text()?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                "completed" -> SManga.Status.COMPLETED
                "hiatus" -> SManga.Status.ON_HIATUS
                "cancelled" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            // "Chinese (Hong Kong)" is one of the site's languages
            originalLanguage = languages.firstOrNull()?.let { languageTag(it.substringBefore(" (")) } ?: comicTypeLanguage(kind),
            contentRating = CONTENT_RATINGS[ratings.firstOrNull()],
            rating = SManga.Rating.of(document.selectFirst(".cover-score strong")?.text()?.toDoubleOrNull(), max = 10),
            description = MarkdownDescription.Builder().apply {
                document.select(".series-desc p").forEach { description(it) }
            }.build(),
            genres = (listOfNotNull(kind) + document.select(".series-badges a[href*=demographic=]").map { it.text() } + tags?.genres.orEmpty() + tags?.tags.orEmpty()).distinct(),
            externalLinks = links.map { (label, url) -> SManga.ExternalLink(label, url) },
            extraInfo = listOf(
                SManga.ExtraInfo("Year", document.selectFirst(".series-badges a[href*=from=]")?.text()),
                SManga.ExtraInfo("Content rating", ratings.firstOrNull()),
            ),
            trackers = parseTrackers(links),
            stats = SManga.Stats(views = document.selectFirst(".series-stats span[title*=view]")?.attr("title")?.parseCount()?.takeIf { it > 0 }),
        )
    }

    private fun parseTrackers(links: Map<String, String>): SManga.Trackers {
        fun id(label: String) = links[label]?.toHttpUrlOrNull()?.pathSegments?.last()
        return SManga.Trackers(
            aniList = id("AniList"),
            comick = id("Comick"),
            mangaBaka = id("MangaBaka"),
            // Current ids are 7 characters in base 36, the site also links others
            mangaUpdates = id("MangaUpdates")?.takeIf { it.length == 7 }?.toLongOrNull(36)?.toString(),
            myAnimeList = id("MyAnimeList"),
        )
    }

    // Each row is one chapter: the upload the site picked, plus the other groups' uploads in its dropdown.
    private fun parseChapters(document: Document, knownDates: Map<String, Long>): List<SChapter> {
        val hiddenGroups = commaList(PREF_HIDDEN_GROUPS)
        val preferredGroups = commaList(PREF_PREFERRED_GROUPS)
        val onePerChapter = preferences.getString(PREF_CHAPTER_LIST, ONE_PER_GROUP) == ONE_PER_CHAPTER

        // Hidden rows are decoys the site's own page never shows
        return document.select("li.ch-row:not([aria-hidden=true]):not([style*=display:none])").flatMap { element ->
            val link = element.selectFirst("a.ch-link")!!
            val number = link.selectFirst(".ch-num")!!.ownText()
            val chapterName = link.selectFirst(".ch-title")?.let { "Chapter $number: ${it.text()}" } ?: "Chapter $number"
            val chapterNumber = number.toDoubleOrNull() ?: Double.NaN

            val picked = Upload(
                SChapter(
                    url = link.absUrl("href").toHttpUrl().pathSegments[1],
                    name = chapterName,
                    number = chapterNumber,
                    // Rows with a single upload use .ch-source, rows with several put the group in a dropdown trigger.
                    scanlators = listOfNotNull(element.selectFirst(".ch-source, .ch-source-name")?.textOrNull()),
                    dateUpload = Instant.tryParse(element.selectFirst("time.ch-time")?.attr("datetime")),
                    stats = SChapter.Stats(likes = element.selectFirst(".ch-likes")?.attr("title")?.parseCount()),
                ),
                warning = false,
            )
            val others = element.select(".ch-sources-menu a.ch-sources-item").map { item ->
                val slug = item.absUrl("href").toHttpUrl().pathSegments[1]
                Upload(
                    SChapter(
                        url = slug,
                        name = chapterName,
                        number = chapterNumber,
                        scanlators = listOfNotNull(item.selectFirst(".ch-sources-name")?.textOrNull()),
                        dateUpload = knownDates[slug]?.takeIf { it != 0L } ?: item.selectFirst(".ch-sources-time")?.text().parseTimeAgo(),
                        stats = SChapter.Stats(likes = item.selectFirst(".ch-sources-likes")?.attr("aria-label")?.parseCount()),
                    ),
                    // The site's warning dot, drawn only on the dropdown's other uploads
                    warning = item.selectFirst(".dot-warn") != null,
                )
            }

            val uploads = (listOf(picked) + others).filterNot { upload -> hiddenGroups.any(upload::isFrom) }
            if (!onePerChapter) return@flatMap uploads.map { it.chapter }

            // First is the site's Best source
            val preferred = preferredGroups.firstNotNullOfOrNull { group -> uploads.find { !it.warning && it.isFrom(group) } }
            listOfNotNull((preferred ?: uploads.firstOrNull { !it.warning } ?: uploads.firstOrNull())?.chapter)
        }
    }

    private class Upload(val chapter: SChapter, val warning: Boolean) {
        fun isFrom(group: String) = chapter.scanlators.any { group.equals(it, ignoreCase = true) }
    }

    // Inverts the site's timeAgo(): "4w ago" means 4 weeks up to the 30 days where "1mo" takes over, so take the middle.
    private fun String?.parseTimeAgo(): Long {
        if (this == "just now") return Clock.System.now().toEpochMilliseconds()
        val match = TIME_AGO_REGEX.matchEntire(this ?: return 0L) ?: return 0L
        val index = TIME_AGO_UNITS.indexOfFirst { it.first == match.groupValues[2] }
        val unit = TIME_AGO_UNITS[index].second
        val count = match.groupValues[1].toInt()
        val upper = minOf(unit * (count + 1), TIME_AGO_UNITS.getOrNull(index - 1)?.second ?: Duration.INFINITE)
        return (Clock.System.now() - (unit * count + upper) / 2).toEpochMilliseconds()
    }

    private fun Document.readerProps() = extractNextJs<ReaderPropsDto> { it is JsonObject && "chapter" in it && "series" in it }

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/read/${chapter.url}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val base = baseUrl.toHttpUrl()
        val script = javaClass.getResource("/assets/pages.js")!!.readText()
        val reader = runWebView<ReaderDto> {
            userAgent = headers["User-Agent"]!!
            interceptRequest { request ->
                val url = request.url
                val response = when {
                    url.host != base.host || url.getQueryParameter("_rsc") != null -> null
                    request.requestHeaders["Accept"].orEmpty().startsWith("image/") -> null
                    else -> proxyRequest(request, client) { if (url.lastPathSegment == "open") fetch(Fetch.SCRIPT) }
                }
                if (request.isForMainFrame && response != null && response.statusCode >= 400) throw HttpException(response.statusCode)
                response ?: WebResourceResponse("text/plain", "UTF-8", ByteArray(0).inputStream())
            }
            poll(100.milliseconds) {
                evaluateJs("($script)()") { result -> result.parseAs<ReaderDto?>()?.let(::resolve) }
            }
            loadUrl(getChapterUrl(chapter))
        }
        val pages = reader.pages ?: throw Exception(reader.error)

        // Relative /api/image/ paths or absolute CDN urls
        return pages.mapIndexed { index, url -> Page(index, imageUrl = base.resolve(url)!!.toString()) }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        KindFilter(),
        StatusFilter(),
        DemographicFilter(),
        LanguageFilter(),
        RatingFilter(preferences.rating),
        ChaptersFilter(),
        MatchFilter(),
        GenreFilter(),
        FormatFilter(),
        ThemeFilter(),
        TagsFilter(),
        NumberFilter("Year from", "from"),
        NumberFilter("Year to", "to"),
        TextFilter("Author", "author"),
        TextFilter("Artist", "artist"),
        TextFilter("Studio", "studio"),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        ListPreference(screen.context).apply {
            key = PREF_RATING
            title = "Content rating"
            summary = "Used for popular and search. The Content rating filter overrides it.\nCurrent: %s"
            entries = RATING_OPTIONS.map { it.first }.toTypedArray()
            entryValues = RATING_OPTIONS.map { it.second }.toTypedArray()
            setDefaultValue("")
        }.let(screen::addPreference)

        val preferredGroups = EditTextPreference(screen.context).apply {
            key = PREF_PREFERRED_GROUPS
            title = "Preferred groups"
            summary = "Group names, comma-separated. One per chapter shows the first listed group that has an upload without the site's warning mark, " +
                "otherwise the site's Best source"
            dialogTitle = "Preferred groups"
            setDefaultValue("")
            setEnabled(preferences.getString(PREF_CHAPTER_LIST, ONE_PER_GROUP) == ONE_PER_CHAPTER)
        }

        ListPreference(screen.context).apply {
            key = PREF_CHAPTER_LIST
            title = "Chapter list"
            entries = arrayOf("One per group, like the site's list", "One per chapter, the site's Best source")
            entryValues = arrayOf(ONE_PER_GROUP, ONE_PER_CHAPTER)
            summary = "%s"
            setDefaultValue(ONE_PER_GROUP)
            setOnPreferenceChangeListener { _, newValue ->
                preferredGroups.setEnabled(newValue == ONE_PER_CHAPTER)
                true
            }
        }.let(screen::addPreference)

        screen.addPreference(preferredGroups)

        EditTextPreference(screen.context).apply {
            key = PREF_HIDDEN_GROUPS
            title = "Hidden groups"
            summary = "Group names, comma-separated. Their uploads are left out of the chapter list"
            dialogTitle = "Hidden groups"
            setDefaultValue("")
        }.let(screen::addPreference)
    }

    private fun commaList(key: String) = preferences.getString(key, "").orEmpty().split(',').map(String::trim).filter(String::isNotEmpty)

    private val SharedPreferences.rating
        get() = getString(PREF_RATING, "")!!

    // Next.js streams late parts of the page as hidden chunks that client JS moves into <template> placeholders.
    private fun Response.asDocument(): Document = asJsoup().apply {
        select("div[hidden][id^=S:]").forEach { chunk ->
            val placeholder = getElementById("P:${chunk.id().removePrefix("S:")}") ?: return@forEach
            placeholder.parent()!!.insertChildren(placeholder.siblingIndex(), chunk.childNodes())
            placeholder.remove()
            chunk.remove()
        }
    }

    companion object {
        private const val PREF_RATING = "pref_rating"
        private const val PREF_CHAPTER_LIST = "pref_chapter_list"
        private const val PREF_PREFERRED_GROUPS = "pref_preferred_groups"
        private const val PREF_HIDDEN_GROUPS = "pref_hidden_groups"

        private const val ONE_PER_GROUP = "group"
        private const val ONE_PER_CHAPTER = "chapter"

        private val CONTENT_RATINGS = mapOf(
            "Suggestive" to SManga.ContentRating.Teen,
            "Erotica" to SManga.ContentRating.Mature,
            "Pornographic" to SManga.ContentRating.Adults,
        )

        private val TIME_AGO_REGEX = Regex("""(\d+)(mo|y|w|d|h|m) ago""")

        // Largest first, as the site's timeAgo() checks them.
        private val TIME_AGO_UNITS = listOf("y" to 365.days, "mo" to 30.days, "w" to 7.days, "d" to 1.days, "h" to 1.hours, "m" to 1.minutes)
    }
}
