package eu.kanade.tachiyomi.extension.en.weebcentral

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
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
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.toTrackers
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class WeebCentral :
    KeiSource(),
    ConfigurableSource {
    private val baseUrlHost get() = baseUrl.toHttpUrl().host

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        rateLimit(1, 2.seconds) { it.host == baseUrlHost }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", defaultFilterList(SortFilter("Popularity")))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", defaultFilterList(SortFilter("Latest Updates")))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/search/data".toHttpUrl().newBuilder().apply {
            addQueryParameter("text", query.replace(excludedSearchCharacters, " ").trim())
            filters.filterIsInstance<UriFilter>().forEach {
                it.addToUri(this)
            }
            addQueryParameter("limit", FETCH_LIMIT.toString())
            addQueryParameter("offset", ((page - 1) * FETCH_LIMIT).toString())
            addQueryParameter("display_mode", "Full Display")
        }.build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("article > section > a").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.absUrl("href")),
                title = cleanTitleIfNeeded(element.selectFirst("div:not([class]):last-child")!!.text()),
                thumbnailUrl = element.sourceImg(),
            )
        }
        val hasNextPage = document.selectFirst("button") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrlHost || url.pathSegments.size < 3) {
            return null
        }

        val manga = SManga(url = "/series/${url.pathSegments[1]}/${url.pathSegments[2]}", title = "")

        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false)
            .manga()
            .apply {
                initialized = true
            }
    }

    override fun getFilterList(data: JsonElement?): FilterList = defaultFilterList(SortFilter())

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) getMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) getChapterList(manga) else chapters },
    )

    private suspend fun getMangaDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val (sidebar, main) = document.select("section[x-data] > section")
        val externalLinks = document.select("li:has(strong:contains(Track)) span[data-tip] > a").map { tracker ->
            SManga.ExternalLink(tracker.parent()!!.attr("data-tip"), tracker.absUrl("href"))
        }
        val relatedSeries = main.select("li:has(strong:contains(Related Series)) li:has(a)").map { series ->
            series.text() to series.selectFirst("a")?.absUrl("href")
        }

        return SManga(
            url = getUrlWithoutDomain(document.location()),
            title = cleanTitleIfNeeded(main.selectFirst("h1")!!.text()),
            altTitles = main.select("li:has(strong:contains(Associated Name)) li").map { it.text() },
            thumbnailUrl = sidebar.sourceImg(),
            author = sidebar.select("ul > li:has(strong:contains(Author)) > span > a").joinToString { it.text() }.ifEmpty { null },
            status = sidebar.selectFirst("ul > li:has(strong:contains(Status)) > a").parseStatus(),
            originalLanguage = comicTypeLanguage(sidebar.selectFirst("ul > li:has(strong:contains(Type)) a")?.text()),
            description = MarkdownDescription.Builder()
                .description(main.selectFirst("li:has(strong:contains(Description)) > p"))
                .links(relatedSeries, label = "Related")
                .build(),
            genres = sidebar.select("ul > li:has(strong:contains(Tag),strong:contains(Type)) a").map { it.text() },
            externalLinks = externalLinks,
            trackers = externalLinks.map { it.url }.toTrackers(),
        )
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        val currentId = document.location().toHttpUrl().pathSegments[1]
        val coverTemplate = document.sourceImg()

        val relatedSeries = document.select("li:has(strong:contains(Related Series)) li > a").map { element ->
            val seriesUrl = element.absUrl("href")
            SManga(
                url = getUrlWithoutDomain(seriesUrl),
                title = cleanTitleIfNeeded(element.text()),
                thumbnailUrl = coverTemplate?.replace(currentId, seriesUrl.toHttpUrl().pathSegments[1]),
            )
        }

        val recommendations = document.select("section:has(> h2 strong:contains(Recommendations)) li.glide__slide > a").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.absUrl("href")),
                title = cleanTitleIfNeeded(element.selectFirst("div.truncate")!!.text()),
                thumbnailUrl = element.sourceImg(),
            )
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
        val seriesId = getMangaUrl(manga).toHttpUrl().pathSegments[1]
        val url = "$baseUrl/series/$seriesId/full-chapter-list"

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()

        // Descending
        val chapters = document.select("div[x-data] > a")
        val names = chapters.map { it.selectFirst("span.flex > span")!!.text() }
        val useIndexing = names.any { seasonRegex.containsMatchIn(it) }
        return chapters.mapIndexed { index, element ->
            val isOfficial = element.select("img").any { it.attr("src").lowercase().contains("official") }
            SChapter(
                url = getUrlWithoutDomain(element.absUrl("href")),
                name = names[index],
                number = if (useIndexing) (chapters.size - index).toDouble() else Double.NaN,
                scanlators = listOf(if (isOfficial) "Official" else "Unknown"),
                dateUpload = Instant.tryParse(element.selectFirst("time[datetime]")?.attr("datetime")),
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val url = getChapterUrl(chapter).toHttpUrl().newBuilder()
            .addPathSegment("images")
            .addQueryParameter("is_prev", "False")
            .addQueryParameter("reading_style", "long_strip")
            .build()

        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return document.select("section[x-data~=scroll] > img").mapIndexed { index, element ->
            Page(index, imageUrl = element.absUrl("src"))
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_CLEAN_TITLE
            title = "Clean title"
            summary = "Removes extra brackets or parentheses in title"
            setDefaultValue(PREF_CLEAN_TITLE_DEFAULT)
        }.let(screen::addPreference)
    }

    private val cleanTitle: Boolean
        get() = preferences.getBoolean(PREF_CLEAN_TITLE, PREF_CLEAN_TITLE_DEFAULT)

    private fun cleanTitleIfNeeded(title: String): String = if (cleanTitle) title.replace(BRACKET_REGEX, "").trim() else title.trim()

    private fun Element.sourceImg(): String? = selectFirst("source")?.attr("srcset")?.replace("small", "normal")
        ?: selectFirst("img")?.absUrl("src")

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

        private val excludedSearchCharacters = Regex("[!#:(),-]")

        private val seasonRegex = Regex("""\b(Season|S)\s*\d+""", RegexOption.IGNORE_CASE)

        private val BRACKET_REGEX = Regex("""(\([^()]*\)|\[[^\[\]]*])\s*$""")

        private const val PREF_CLEAN_TITLE = "pref_clean_title"
        private const val PREF_CLEAN_TITLE_DEFAULT = false
    }
}
