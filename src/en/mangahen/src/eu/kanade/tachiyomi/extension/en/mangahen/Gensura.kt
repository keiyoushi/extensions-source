package eu.kanade.tachiyomi.extension.en.mangahen

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SManga.Status.COMPLETED
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseCount
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Response
import org.jsoup.nodes.Element

@Source
abstract class Gensura :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val advSearchURL get() = "$baseUrl/advanced-search"

    private var tagsList: Map<String, String> = emptyMap()

    // Popular
    override suspend fun getPopularMangaList(page: Int): MangasPage = client.get("$advSearchURL/?search=1&type=0&sort=1&page=$page", Fetch.XHR).toMangasPage()

    private fun Response.toMangasPage(): MangasPage {
        val doc = asJsoup()

        val mangas = doc.select("a[href^=/manga/]").map(::popularMangaFromElement)

        val hasNextPage = doc.select("a[href*=page]").any { it.text().isBlank() }

        return MangasPage(mangas, hasNextPage)
    }

    private fun popularMangaFromElement(element: Element): SManga = SManga.create().apply {
        title = element.selectFirst("h2")!!.ownText()
        setUrlWithoutDomain(element.absUrl("href"))
        thumbnailUrl = element.selectFirst("img")!!.absUrl("src")
    }

    // Latest
    override suspend fun getLatestMangaList(page: Int): MangasPage = client.get("$advSearchURL/?search=1&type=0&sort=2&page=$page", Fetch.XHR).toMangasPage()

    // Search

    private suspend fun tagsList(): Map<String, String> {
        if (tagsList.isEmpty()) {
            tagsList = client.get("$advSearchURL/", Fetch.DOCUMENT).asJsoup().select("li[onclick=updateTag(this)]")
                .associate { it.ownText().lowercase() to it.attr("data-value") }
        }
        return tagsList
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val includeTags = mutableListOf<String>()
        val excludeTags = mutableListOf<String>()

        val tagsList = tagsList()
        // Without the trailing slash the site ignores all search parameters
        val url = "$advSearchURL/".toHttpUrl().newBuilder().apply {
            filters.forEach {
                when (it) {
                    is SortFilter -> addQueryParameter("sort", it.getValue())

                    is TypeFilter -> addQueryParameter("type", it.getValue())

                    is TextFilter -> {
                        if (it.state.isNotEmpty()) {
                            it.state.split(",").filter(String::isNotBlank).map { tag ->
                                val trimmed = tag.trim().lowercase()
                                if (trimmed.startsWith('-')) {
                                    tagsList[trimmed.removePrefix("-").trim()]?.let { tagInfo ->
                                        excludeTags.add(tagInfo)
                                    }
                                } else {
                                    tagsList[trimmed]?.let { tagInfo ->
                                        includeTags.add(tagInfo)
                                    }
                                }
                            }
                        }
                    }

                    else -> {}
                }
            }

            addQueryParameter("name", query)

            addQueryParameter("search", "1")
            if (includeTags.isNotEmpty()) addQueryParameter("include_tags", includeTags.joinToString(","))
            if (excludeTags.isNotEmpty()) addQueryParameter("exclude_tags", excludeTags.joinToString(","))
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()

        return client.get(url, Fetch.XHR).toMangasPage()
    }

    // Details

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val availableChapters = document.selectFirst("div.gap-1 > ul")
        val details = if (fetchDetails) mangaDetails(manga) else manga

        fun createChapter(chapNum: Double = -1.0, chapUrl: String = "", chapTitle: String = ""): SChapter {
            val titles = document.selectFirst("h1.font-semibold")!!.text().split(" | ")
            val titleText = chapTitle.ifEmpty { titles[0] }
            val numberValue = if (chapNum == -1.0) 1.0 else chapNum
            return SChapter(
                url = getUrlWithoutDomain(chapUrl.ifEmpty { manga.url }),
                name = if (showAllChapters()) "${if (numberValue % 1.0 == 0.0) numberValue.toInt() else numberValue} - $titleText" else "Chapter",
                number = numberValue,
            )
        }

        val allChapters = mutableListOf<SChapter>()

        if (availableChapters == null || !showAllChapters()) {
            allChapters.add(createChapter())
        } else if (fetchChapters) {
            for (element: Element in availableChapters.select("li")) {
                val chapInfo = element.selectFirst("a")!!
                val regexInfo = chap_info_regex.find(chapInfo.text())!!
                val chapNum = regexInfo.groupValues[1].toDouble()
                val chapTitle = regexInfo.groupValues[2]
                val chapUrl = chapInfo.absUrl("href")
                allChapters.add(createChapter(chapNum, chapUrl, chapTitle))
            }
        } else {
            return SMangaUpdate(details, chapters)
        }

        allChapters.sortByDescending { it.number!! }

        return SMangaUpdate(details, allChapters)
    }

    private suspend fun mangaDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SManga.create().apply {
            val authors = document.select("a[href*=/circles/]").eachText().joinToString()
            val artists = document.select("a[href*=/authors/]").eachText().joinToString()
            val titles = document.select("h1.font-semibold").text().split(" | ")
            val altit = document.select("h2.text-lg.font-medium").text()
            val mainSeries = document.select("h2.text-primary").text()
            title = titles[0]
            author = authors.ifEmpty { artists }
            artist = artists
            genres = document.select("a[href*=/tags/]").eachText()
            altTitles = listOfNotNull(titles.getOrNull(1), altit)
            extraInfo = listOf(
                SManga.ExtraInfo("Categories", document.select("a[href*=/categories/]").eachText()),
                SManga.ExtraInfo("Parodies", document.select("a[href*=/parodies/]").eachText()),
                SManga.ExtraInfo("Circles", document.select("a[href*=/circles/]").eachText()),
                SManga.ExtraInfo("Main Series", mainSeries.takeIf { showAllChapters() }),
            )
            description = document.select("tr:contains(page)").text()
            stats = SManga.Stats(views = document.select("tr:contains(view)").text().substringAfterLast(' ').parseCount())
            thumbnailUrl = document.selectFirst("img[src*=thumbnail].w-96")?.absUrl("src")
            status = COMPLETED
        }
    }

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val images = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup().select("img[src*=images]:not(img[src*=thumbnail]).w-full, img[data-src*=images]")
        return images.mapIndexed { index, img ->
            val image = img.absUrl("src").ifEmpty { img.absUrl("data-src") }
            Page(index, imageUrl = image.replace(Regex("-t(?=\\.)"), ""))
        }
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    private fun showAllChapters() = preferences.getBoolean(PREF_SHOW_ALL_CHAPTERS, true)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_ALL_CHAPTERS
            title = "Show All Chapters"
            summary = "Display every chapter shown in a manga's page"
            setDefaultValue(true)
        }.let(screen::addPreference)
    }

    companion object {
        private val chap_info_regex = Regex("""^#?([\d.]+)\s+(.+)$""")
        private const val PREF_SHOW_ALL_CHAPTERS = "pref_show_all_chapters"
    }
}
