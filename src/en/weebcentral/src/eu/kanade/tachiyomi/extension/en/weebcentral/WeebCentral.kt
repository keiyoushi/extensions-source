package eu.kanade.tachiyomi.extension.en.weebcentral

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.nodes.Element
import kotlin.text.replace
import kotlin.text.trim
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class WeebCentral :
    KeiSource(),
    ConfigurableSource {
    private val baseUrlHost by lazy { baseUrl.toHttpUrl().host }

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(1, 2.seconds) { it.host == baseUrlHost }
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", defaultFilterList(SortFilter("Popularity")))

    // =============================== Latest ===============================

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", defaultFilterList(SortFilter("Latest Updates")))

    // =============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val filterList = filters.ifEmpty { getFilterList() }
        val url = "$baseUrl/search/data".toHttpUrl().newBuilder().apply {
            addQueryParameter("text", query.replace(excludedSearchCharacters, " ").trim())
            filterList.filterIsInstance<UriFilter>().forEach {
                it.addToUri(this)
            }
            addQueryParameter("limit", FETCH_LIMIT.toString())
            addQueryParameter("offset", ((page - 1) * FETCH_LIMIT).toString())
            addQueryParameter("display_mode", "Full Display")
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article > section > a").map { element ->
            SManga.create().apply {
                thumbnailUrl = element.sourceImg()
                title = cleanTitleIfNeeded(element.selectFirst("div:not([class]):last-child")!!.text())
                setUrlWithoutDomain(element.attr("abs:href"))
            }
        }
        val hasNextPage = document.selectFirst("button") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrlHost || url.pathSegments.size < 3) {
            return null
        }

        val manga = SManga.create().apply {
            this.url = "/series/${url.pathSegments[1]}/${url.pathSegments[2]}"
        }

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply {
                initialized = true
            }
    }

    // =============================== Filters ==============================

    override fun getFilterList(data: JsonElement?): FilterList = defaultFilterList(SortFilter())

    // =========================== Manga Updates ============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val (manga, chapters) = coroutineScope {
            val mangaD = async { if (fetchDetails) getMangaDetails(manga) else manga }
            val chaptersD = async { if (fetchChapters) getChapterList(manga) else chapters }
            mangaD.await() to chaptersD.await()
        }

        return SMangaUpdate(manga, chapters)
    }

    private suspend fun getMangaDetails(manga: SManga): SManga {
        val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()

        return SManga.create().apply {
            with(document.select("section[x-data] > section")[0]) {
                thumbnailUrl = sourceImg()
                author = select("ul > li:has(strong:contains(Author)) > span > a").joinToString { it.text() }
                genres = select("ul > li:has(strong:contains(Tag),strong:contains(Type)) a").map { it.text() }
                status = selectFirst("ul > li:has(strong:contains(Status)) > a").parseStatus()
            }

            with(document.select("section[x-data] > section")[1]) {
                title = cleanTitleIfNeeded(selectFirst("h1")!!.text())

                description = buildString {
                    selectFirst("li:has(strong:contains(Description)) > p")?.text()?.let {
                        append(it.replace("NOTE: ", "\n\nNOTE: "))
                    }

                    val relatedSeries = select("li:has(strong:contains(Related Series)) li")
                    if (relatedSeries.isNotEmpty()) {
                        append("\n\nRelated Series(s):")
                        relatedSeries.forEach { series ->
                            val link = series.selectFirst("a")!!
                            val relation = series.selectFirst("span")?.text().orEmpty()
                            append("\n- [${link.text()}](${link.attr("abs:href")}) $relation".trimEnd())
                        }
                    }

                    val alternateTitles = select("li:has(strong:contains(Associated Name)) li")
                    if (alternateTitles.isNotEmpty()) {
                        append("\n\nAssociated Name(s):")
                        alternateTitles.forEach { append("\n- ${it.text()}") }
                    }

                    val trackers = document.select("li:has(strong:contains(Track)) span[data-tip] > a")
                    if (trackers.isNotEmpty()) {
                        append("\n\nTracker(s):")
                        trackers.forEach { tracker ->
                            val name = tracker.parent()!!.attr("data-tip")
                            append("\n- [$name](${tracker.attr("abs:href")})")
                        }
                    }
                }
            }

            setUrlWithoutDomain(document.location())
        }
    }

    // =========================== Related Manga ============================

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()

        val currentId = document.location().toHttpUrl().pathSegments[1]
        val coverTemplate = document.sourceImg()

        val relatedSeries = document.select("li:has(strong:contains(Related Series)) li > a").map { element ->
            SManga.create().apply {
                val seriesId = element.attr("abs:href").toHttpUrl().pathSegments[1]
                title = cleanTitleIfNeeded(element.text())
                thumbnailUrl = coverTemplate?.replace(currentId, seriesId)
                setUrlWithoutDomain(element.attr("abs:href"))
            }
        }

        val recommendations = document.select("section:has(> h2 strong:contains(Recommendations)) li.glide__slide > a").map { element ->
            SManga.create().apply {
                thumbnailUrl = element.sourceImg()
                title = cleanTitleIfNeeded(element.selectFirst("div.truncate")!!.text())
                setUrlWithoutDomain(element.attr("abs:href"))
            }
        }

        return relatedSeries + recommendations
    }

    private fun Element?.parseStatus(): SManga.Status = when (this?.text()?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "complete" -> SManga.Status.COMPLETED
        "hiatus" -> SManga.Status.ON_HIATUS
        "canceled" -> SManga.Status.CANCELLED
        else -> SManga.Status.UNKNOWN
    }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val seriesId = (baseUrl + manga.url).toHttpUrl().pathSegments[1]
        val url = "$baseUrl/series/$seriesId/full-chapter-list"

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        // Descending
        val chapters = document.select("div[x-data] > a")
        val names = chapters.map { it.selectFirst("span.flex > span")!!.text() }
        val useIndexing = names.any { seasonRegex.containsMatchIn(it) }
        return chapters.mapIndexed { index, element ->
            SChapter.create().apply {
                name = names[index]
                setUrlWithoutDomain(element.attr("abs:href"))
                element.selectFirst("time[datetime]")?.also {
                    dateUpload = Instant.parseOrNull(it.attr("datetime"))?.toEpochMilliseconds() ?: 0L
                }
                if (useIndexing) chapterNumber = (chapters.size - index).toFloat()

                val isOfficial = element.select("img").any { it.attr("src").lowercase().contains("official") }
                scanlators = listOf(if (isOfficial) "Official" else "Unknown")
            }
        }
    }

    // =============================== Pages ================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val newUrl = (baseUrl + chapter.url)
            .toHttpUrlOrNull()
            ?.newBuilder()
            ?.addPathSegment("images")
            ?.addQueryParameter("is_prev", "False")
            ?.addQueryParameter("reading_style", "long_strip")
            ?.build()
            ?.toString()
            ?: (baseUrl + chapter.url)

        val document = client.get(newUrl, Fetch.DOCUMENT).asJsoup()
        return document.select("section[x-data~=scroll] > img").mapIndexed { index, element ->
            Page(index, imageUrl = element.attr("abs:src"))
        }
    }

    override fun getImageRequest(page: Page): Request {
        val imgHeaders = headersBuilder().apply {
            add("Host", page.imageUrl!!.toHttpUrl().host)
        }.build()

        return Request.Builder()
            .url(page.imageUrl!!)
            .headers(imgHeaders)
            .cacheControl(DEFAULT_CACHE_CONTROL)
            .build()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_CLEAN_TITLE
            title = "Clean title"
            summary = "Removes extra brackets or parentheses in title"
            setDefaultValue(PREF_CLEAN_TITLE_DEFAULT)
        }.let(screen::addPreference)
    }

    // ============================= Utilities ==============================

    private val cleanTitle: Boolean
        get() = preferences.getBoolean(PREF_CLEAN_TITLE, PREF_CLEAN_TITLE_DEFAULT)

    private fun cleanTitleIfNeeded(title: String): String = if (cleanTitle) title.replace(BRACKET_REGEX, "").trim() else title.trim()

    private fun Element.sourceImg(): String? = selectFirst("source")?.attr("srcset")?.replace("small", "normal")
        ?: selectFirst("img")?.attr("abs:src")

    private fun defaultFilterList(sortFilter: SortFilter): FilterList = FilterList(
        sortFilter,
        SortOrderFilter(),
        OfficialTranslationFilter(),
        AnimeAdaptationFilter(),
        AdultContentFilter(),
        AuthorFilter(),
        StatusFilter(),
        TypeFilter(),
        TagFilter(),
    )

    companion object {
        // The related "&limit=" query parameter of the api is currently non functional
        // and always returns 32 entries per request
        const val FETCH_LIMIT = 32

        private val excludedSearchCharacters = "[!#:(),-]".toRegex()

        private val seasonRegex = Regex("""\b(Season|S)\s*\d+""", RegexOption.IGNORE_CASE)

        private val BRACKET_REGEX = Regex("""(\([^()]*\)|\[[^\[\]]*])\s*$""")

        private const val PREF_CLEAN_TITLE = "pref_clean_title"
        private const val PREF_CLEAN_TITLE_DEFAULT = false
    }
}
