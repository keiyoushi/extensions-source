package eu.kanade.tachiyomi.extension.all.koakuma

import androidx.preference.EditTextPreference
import androidx.preference.MultiSelectListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.MirrorPreferences
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.languageTag
import keiyoushi.utils.toMangaLanguage
import keiyoushi.utils.tryParse
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URLEncoder
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class Koakuma :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    private val shortTitles get() = preferences.getBoolean(PREF_SHORT_TITLES, false)

    private val languages get() = preferences.getStringSet(PREF_LANGUAGES, emptySet())!!

    private val excludedTags get() = preferences.getString(PREF_EXCLUDED_TAGS, "")!!.commaList()

    // the age confirmation and image quality the site keeps in this cookie
    private val prefsCookie: String
        get() {
            val prefs = if (preferences.getBoolean(PREF_ORIGINAL, false)) """{"adult":true,"original":true}""" else """{"adult":true}"""
            return Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT).encode(prefs.encodeToByteArray())
        }

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(AnubisInterceptor())
        addInterceptor(::retryAfter)
        addCookie { listOf("__Host-prefs" to prefsCookie) }
        // the site's limits: one new search per 3 seconds, 120 reads per minute
        rateLimit(1, 3.seconds) { it.queryParameter("q") != null && it.queryParameter("page") == null }
        rateLimit(2) { it.host == baseUrl.toHttpUrl().host }
    }

    // the site answers a search that comes too soon after the last one with 429 and a Retry-After
    private fun retryAfter(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (response.code != 429) return response
        val seconds = response.header("Retry-After")?.toLongOrNull()?.takeIf { it <= MAX_RETRY_SECONDS } ?: return response
        response.close()
        Thread.sleep(seconds.seconds.inWholeMilliseconds)
        return chain.proceed(chain.request())
    }

    override suspend fun fetchBaseUrls(client: OkHttpClient): List<String> = client.get(HUB_URL, Fetch.DOCUMENT).asJsoup()
        .select("li .domain")
        .map { "https://${it.text()}" }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(POPULAR_SORT)))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(NEWEST_SORT)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val entryName = filters.firstInstanceOrNull<SaveSearchFilter>()?.state?.trim().orEmpty()
        if (entryName.isEmpty()) return searchDocument(searchUrl(page, query, filters)).toMangasPage()

        // the whole search as one entry, see getSavedSearchUpdate
        val url = searchUrl(1, query, filters)
        val entry = SManga(
            url = url.toString().removePrefix("$baseUrl/"),
            title = entryName,
            thumbnailUrl = searchDocument(url).selectFirst("article[data-gallery-card] figure img")?.absUrl("src"),
        )
        return MangasPage(listOf(entry), false)
    }

    private fun searchUrl(page: Int, query: String, filters: FilterList): HttpUrl {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.value ?: "best"
        val terms = buildList {
            if (query.isNotEmpty()) add(query.toSearchTerm())
            filters.filterIsInstance<KeywordFilter>().forEach { addAll(it.terms) }
        }
        val popular = sort.startsWith("popular:")
        if (popular && terms.isNotEmpty()) throw Exception("Choose another sort to search")

        return baseUrl.toHttpUrl().newBuilder().apply {
            if (popular) {
                addPathSegment("popular")
                sort.substringAfter(':').takeIf { it.isNotEmpty() }?.let { addQueryParameter("window", it) }
            } else {
                addPathSegment("browse")
                val q = terms + excludedTags.map { "-tag:\"$it\"" }
                // written as the site writes it, which it redirects other forms to
                if (q.isNotEmpty()) addEncodedQueryParameter("q", URLEncoder.encode(q.joinToString(" "), Charsets.UTF_8.name()).replace("%3A", ":").replace("%24", "$"))
                // the site redirects its default sort away: best for words, newest for tags alone or no query
                val words = query.isNotEmpty() && query.toSearchTerm() == query && query.replace(QUOTED_REGEX, "\"\"").split(' ').any { ':' !in it }
                if (sort != (if (words) "best" else "newest") && (q.isNotEmpty() || sort != "best")) addQueryParameter("sort", sort)
            }
            filters.filterIsInstance<BitmaskFilter>().forEach { filter ->
                filter.value?.let { addQueryParameter(filter.param, it) }
            }
            // popular and latest have no filters, so they take the languages from the settings
            val languageFilter = filters.firstInstanceOrNull<LanguageFilter>() ?: LanguageFilter(languages)
            languageFilter.value?.let { addEncodedQueryParameter("lang", it) }
            addPage(page)
        }.build()
    }

    private suspend fun searchDocument(url: HttpUrl): Document {
        val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)
        val document = response.asJsoup()
        // a query the site can't read
        if (response.code == 400) document.selectFirst("[data-alert-message]")?.let { throw Exception(it.text()) }
        if (!response.isSuccessful) throw HttpException(response.code)
        return document
    }

    // a genre tapped in the details, e.g. "glasses ♀"
    private fun String.toSearchTerm(): String {
        val namespace = GENRE_SUFFIXES.entries.firstOrNull { (_, suffix) -> suffix.isNotEmpty() && endsWith(suffix) } ?: return this
        return "${namespace.key}:\"${removeSuffix(namespace.value).trim()}$\""
    }

    private fun HttpUrl.Builder.addPage(page: Int) = apply {
        if (page > 1) addQueryParameter("page", page.toString())
    }

    private fun Document.toMangasPage() = MangasPage(
        select("article[data-gallery-card]").mapNotNull { it.toSManga() },
        selectFirst("a[rel=next]") != null,
    )

    private fun Element.toSManga(): SManga? {
        val link = selectFirst("figure a[title]") ?: return null
        return SManga(
            url = link.absUrl("href").toHttpUrl().pathSegments[1],
            title = link.attr("title").let { if (shortTitles) it.shortenTitle() else it },
            thumbnailUrl = selectFirst("figure img")?.absUrl("src"),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val hosts = (fetchableBaseUrl as MirrorPreferences).mirrors.map { it.second.toHttpUrl().host } + HUB_URL.toHttpUrl().host
        val segments = url.pathSegments
        if (url.host !in hosts || segments.getOrNull(0) != "g") return null
        val id = segments.getOrNull(1)?.toIntOrNull() ?: return null
        // the old site's `/g/<id>/<key>` redirects to the gallery's new id; its ids alone mean other galleries
        val key = segments.getOrNull(2)?.takeIf { it != "read" }
        if (key == null && url.host == HUB_URL.toHttpUrl().host) return null
        val galleryUrl = baseUrl.toHttpUrl().newBuilder()
            .addPathSegment("g")
            .addPathSegment(id.toString())
            .apply { key?.let(::addPathSegment) }
            .build()
        val response = client.get(galleryUrl, Fetch.DOCUMENT)
        val galleryId = response.request.url.pathSegments[1]
        return response.asJsoup().toDetails(galleryId)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (manga.isSavedSearch) return getSavedSearchUpdate(manga, chapters, fetchDetails, fetchChapters)
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapter = SChapter(
            url = manga.url,
            name = "Chapter",
            dateUpload = Instant.tryParse(document.selectFirst("#gallery-head time[datetime]")?.attr("datetime")),
        )
        return SMangaUpdate(document.toDetails(manga.url), listOf(chapter))
    }

    private fun Document.toDetails(id: String): SManga {
        val head = selectFirst("#gallery-head")!!
        val tags = select("#gallery-tags ul[data-namespace]").associate { list ->
            list.attr("data-namespace") to list.select("a[title]").map { it.attr("title").substringAfter(':') }
        }
        val category = head.selectFirst("a[href^=/categories/]")?.text()
        val rating = selectFirst("#gallery-box [data-rating-summary]")

        val description = MarkdownDescription.Builder()
            .info(
                category,
                head.selectFirst("div:has(> span:containsOwn(Partition)) > span:last-child")?.text(),
                head.selectFirst("div[title$=pages]")?.text(),
            )
            .build()

        val title = selectFirst("#gallery-title")!!.text()
        return SManga(
            url = id,
            title = if (shortTitles) title.shortenTitle() else title,
            thumbnailUrl = selectFirst("section[aria-labelledby=gallery-title] > header figure img")?.absUrl("src"),
            author = (tags["group"] ?: tags["artist"])?.joinToString(),
            artist = tags["artist"]?.joinToString(),
            status = SManga.Status.COMPLETED,
            description = description,
            rating = SManga.Rating.of(
                rating?.ownText()?.substringBefore(' ')?.toDoubleOrNull(),
                max = 5,
                votes = rating?.selectFirst("span")?.text()?.substringBefore(' ')?.filter(Char::isDigit)?.toIntOrNull(),
            ),
            altTitles = listOfNotNull(selectFirst("#gallery-title + div[lang] span")?.text()),
            language = tags["language"].orEmpty().mapNotNull { languageTag(it) }.toMangaLanguage(),
            stats = SManga.Stats(likes = selectFirst("#gallery-box dd[data-stat=favorites]")?.attr("title")?.filter(Char::isDigit)?.toLongOrNull()),
            extraInfo = tags.filterKeys { it !in GENRE_SUFFIXES }.map { (namespace, names) -> SManga.ExtraInfo(namespace.replaceFirstChar(Char::uppercase), names) } +
                listOf(
                    SManga.ExtraInfo("Published", head.selectFirst("time[datetime]")?.attr("datetime")?.substringBefore('T')),
                    SManga.ExtraInfo("Uploaded by", selectFirst("#gallery-box dt:containsOwn(Uploader) + dd")?.text()),
                ),
            genres = listOfNotNull(category) + GENRE_SUFFIXES.flatMap { (namespace, suffix) ->
                tags[namespace].orEmpty().map { it + suffix }
            },
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
            initialized = true,
        )
    }

    // a saved search is an entry whose chapters are its galleries, the first result first
    private fun getSavedSearchUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val url = getMangaUrl(manga).toHttpUrl()
        // both callbacks start from page 1 and older apps run them concurrently, so it's fetched once and shared
        val page1Lock = Mutex()
        var page1: Document? = null
        suspend fun firstPage() = page1Lock.withLock {
            page1 ?: searchDocument(url.newBuilder().addPage(1).build()).also { page1 = it }
        }
        return SMangaUpdate(
            manga = { if (fetchDetails) savedSearchDetails(manga, url, firstPage()) else manga },
            chapters = { if (fetchChapters) savedSearchChapters(manga, url, firstPage()) else chapters },
        )
    }

    // the cards carry no tags, so the entry takes its artists and tags from the first gallery
    private suspend fun savedSearchDetails(manga: SManga, url: HttpUrl, firstPage: Document): SManga {
        val link = firstPage.selectFirst("article[data-gallery-card] figure a[title]")
        val id = link?.absUrl("href")?.toHttpUrl()?.pathSegments?.get(1)
        val details = id?.let { client.get("$baseUrl/g/$it", Fetch.DOCUMENT).asJsoup().toDetails(it) }
            ?: SManga(url = manga.url, title = manga.title, initialized = true)
        return details.apply {
            this.url = manga.url
            title = manga.title
            thumbnailUrl = link?.selectFirst("img")?.absUrl("src")
            description = MarkdownDescription.Builder().apply {
                url.searchFields().forEach { (label, values) -> field(label, values) }
            }.build()
            // the first gallery's, not the search's
            altTitles = emptyList()
            rating = null
            stats = SManga.Stats()
            extraInfo = emptyList()
            status = SManga.Status.ONGOING
            updateStrategy = UpdateStrategy.ALWAYS_UPDATE
        }
    }

    private suspend fun savedSearchChapters(manga: SManga, url: HttpUrl, firstPage: Document): List<SChapter> {
        val cards = firstPage.select("article[data-gallery-card]").toMutableList()
        var document = firstPage
        var page = 1
        while (document.selectFirst("a[rel=next]") != null) {
            if (page == MAX_SAVED_PAGES) throw Exception("Over $MAX_SAVED_PAGES pages of results, narrow the search")
            document = searchDocument(url.newBuilder().addPage(++page).build())
            cards += document.select("article[data-gallery-card]")
        }
        val chapters = cards.mapNotNull { card ->
            val link = card.selectFirst("figure a[title]") ?: return@mapNotNull null
            val cover = link.selectFirst("img")
            val title = link.attr("title")
            SChapter(
                url = link.absUrl("href").toHttpUrl().pathSegments[1],
                name = if (shortTitles) title.shortenTitle() else title,
                number = title.titleNumber(),
                dateUpload = Instant.tryParse(card.selectFirst("time[datetime]")?.attr("datetime")),
                thumbnail = cover?.let {
                    val ratio = (it.attr("width").toDoubleOrNull() ?: 1.0) / (it.attr("height").toDoubleOrNull() ?: 1.0)
                    SChapter.Thumbnail(it.absUrl("src"), ratio)
                },
            )
        }
        // the site sorts titles as text, which puts "Ch. 10" before "Ch. 2"
        val ordered = when (url.queryParameter("sort")) {
            "title" -> chapters.sortedBy { it.name.titleOrder() }
            "title-desc" -> chapters.sortedByDescending { it.name.titleOrder() }
            else -> chapters
        }
        // numbers of their own only help when every gallery has one; otherwise they are the position in this order
        val numbered = ordered.none { it.number?.isNaN() == true }
        ordered.forEachIndexed { index, chapter ->
            if (!numbered) chapter.number = index + 1.0
            // apps drop the entry's title from the start of chapter names, which would leave this one empty or bare punctuation
            if (chapter.name.startsWith(manga.title) && chapter.name.drop(manga.title.length).none(Char::isLetterOrDigit)) {
                chapter.name = "${manga.title} ${index + 1}"
            }
        }
        return ordered.reversed()
    }

    /** The number the gallery's title gives it, e.g. `Ch. 3`, `#3`, `Vol. 2`, or a number at its end. */
    private fun String.titleNumber(): Double {
        val match = TITLE_NUMBER_REGEX.findAll(replace(BRACKETS_REGEX, " ")).lastOrNull() ?: return Double.NaN
        return match.groupValues.drop(1).firstOrNull { it.isNotEmpty() }?.toDoubleOrNull() ?: Double.NaN
    }

    /** Orders titles with their numbers as numbers, so `Ch. 2` comes before `Ch. 10`. */
    private fun String.titleOrder() = replace(BRACKETS_REGEX, " ").lowercase().replace(DIGITS_REGEX) { it.value.padStart(10, '0') }

    override val supportsRelatedMangas get() = true

    // a saved search's page holds its own galleries, which are its chapters
    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = if (manga.isSavedSearch) {
        emptyList()
    } else {
        client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
            .select("article[data-gallery-card]")
            .mapNotNull { it.toSManga() }
    }

    // galleries are kept by id, saved searches by their url
    private val SManga.isSavedSearch get() = url.firstOrNull()?.isDigit() != true

    override fun getMangaUrl(manga: SManga) = if (manga.isSavedSearch) "$baseUrl/${manga.url}" else "$baseUrl/g/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/g/${chapter.url}/read/1"

    override suspend fun getPageList(chapter: SChapter): List<Page> = readerDocument(getChapterUrl(chapter))
        .select("a[data-reader-preview][data-src]")
        .mapIndexed { index, element -> Page(index, imageUrl = element.absUrl("data-src")) }

    private val clearanceMutex = Mutex()

    // the reader asks for a Turnstile once a day
    private suspend fun readerDocument(url: String): Document = clearanceMutex.withLock {
        val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = false)
        val document = response.asJsoup()
        val form = document.selectFirst("form[action=/clearance]")
        if (form == null) {
            if (!response.isSuccessful) throw HttpException(response.code)
            return document
        }
        val token = getTurnstileToken(url, form.selectFirst("[data-sitekey]")!!.attr("data-sitekey"))
        val body = FormBody.Builder().apply {
            form.select("input[type=hidden]").forEach { add(it.attr("name"), it.attr("value")) }
            add("cf-turnstile-response", token)
        }.build()
        client.post(form.absUrl("action"), Fetch.DOCUMENT.from(url), body).asJsoup()
    }

    override fun getFilterList(data: JsonElement?) = getFilters(languages)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_ORIGINAL
            title = "Original image quality"
            setDefaultValue(false)
        }.also(screen::addPreference)

        MultiSelectListPreference(screen.context).apply {
            key = PREF_LANGUAGES
            title = "Languages"
            entries = LANGUAGES.map { it.first }.toTypedArray()
            entryValues = LANGUAGES.map { it.second }.toTypedArray()
            setDefaultValue(emptySet<String>())
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = PREF_EXCLUDED_TAGS
            title = "Excluded tags"
            summary = "Separate with commas"
        }.also(screen::addPreference)

        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHORT_TITLES
            title = "Remove bracketed info from titles"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    private fun String.shortenTitle() = replace(BRACKETS_REGEX, "").trim().ifEmpty { this }

    companion object {
        private const val HUB_URL = "https://niyaniya.moe"
        private const val MAX_SAVED_PAGES = 20
        private const val MAX_RETRY_SECONDS = 10L
        private const val PREF_ORIGINAL = "pref_original_quality"
        private const val PREF_SHORT_TITLES = "pref_short_titles"
        private const val PREF_LANGUAGES = "pref_languages"
        private const val PREF_EXCLUDED_TAGS = "pref_excluded_tags"
        private val QUOTED_REGEX = Regex(""""[^"]*"""")
        private val BRACKETS_REGEX = Regex("""(\[[^]]*]|[({][^)}]*[)}])""")
        private val DIGITS_REGEX = Regex("""\d+""")
        private val TITLE_NUMBER_REGEX = Regex(
            """(?:\b(?:ch(?:apter)?|vol(?:ume)?|part|ep(?:isode)?)\.?\s*|#)(\d+(?:\.\d+)?)|(\d+(?:\.\d+)?)\s*$""",
            RegexOption.IGNORE_CASE,
        )

        // the namespaces that become genres, with the mark the site gives them
        private val GENRE_SUFFIXES = mapOf("female" to " ♀", "male" to " ♂", "mixed" to "", "tag" to "", "other" to "")
    }
}
