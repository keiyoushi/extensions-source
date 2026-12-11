package eu.kanade.tachiyomi.extension.en.ebookrenta

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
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
import keiyoushi.utils.string
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class EbookRenta :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(ImageInterceptor())
        addCookie(listOf("r_gate" to "1", "rbc" to "1002"))
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 1 }))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter().apply { state = 2 }))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/ext/search/".toHttpUrl().newBuilder().apply {
            addQueryParameter("word", query)
            addQueryParameter("include_adult", "1")
            addQueryParameter("per_page", PAGE_SIZE.toString())
            addQueryParameter("page", page.toString())
            addQueryParameter("sort", filters.firstInstance<SortFilter>().value)
            filters.firstInstanceOrNull<GenreFilter>()?.value?.let { addQueryParameter("genre_main", it) }
            if (filters.firstInstanceOrNull<CompletedFilter>()?.state == true) addQueryParameter("is_completed", "1")
        }.build()

        val data = client.get(url, Fetch.XHR).parseAs<SearchResponse>()
        return MangasPage(data.items.map { it.toSManga(imageHost) }, page * PAGE_SIZE < data.total)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.size < 2 || segments[0] != "item") return null
        val manga = SManga.create().apply { this.url = segments[1] }
        return parseDetails(client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()).apply {
            this.url = manga.url
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val hideLocked = preferences.getBoolean(HIDE_LOCKED_PREF_KEY, false)
        val chapterList = document.select("li.prd-card")
            .map(::parseChapter)
            .filter { !(hideLocked && it.second) }
            .map { it.first }
            .reversed()
        return SMangaUpdate(parseDetails(document), chapterList)
    }

    private fun parseDetails(document: Document) = SManga.create().apply {
        title = document.selectFirst("h1.series-summary__title")!!.text()
        author = document.select(".series-summary__author-list a").takeIf { it.isNotEmpty() }?.joinToString { it.text() }
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".series_description p"))
            .build()
        genre = document.select(".series-summary__genre a").takeIf { it.isNotEmpty() }?.joinToString { it.text().replace('_', ' ') }
        status = when (document.selectFirst(".series-summary__badge--complete")?.attr("data-complete")) {
            "1" -> SManga.Status.COMPLETED
            "0" -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        thumbnailUrl = document.selectFirst("img.series-cover__img")?.absUrl("data-src")
    }

    // Returns the chapter and whether it is locked.
    private fun parseChapter(card: Element): Pair<SChapter, Boolean> {
        fun flag(name: String) = card.selectFirst("[data-$name]")?.attr("data-$name") == "1"
        val isLocked = !flag("free") && !flag("menfree") && !flag("read")
        val isPreview = isLocked && flag("sml")
        val ser = card.selectFirst("a[href*=/read/?ser=]")!!.absUrl("href").toHttpUrl().queryParameter("ser")!!
        val chapter = SChapter.create().apply {
            url = ser
            name = when {
                !isLocked -> ""
                isPreview -> "🔒 (Preview) "
                else -> "🔒 "
            } + card.selectFirst(".prd-card__title")!!.text()
            dateUpload = DATE_FORMAT.tryParseDate(card.selectFirst("time[data-unidate]")?.attr("data-unidate"), DATE_ZONE)
            memo = buildJsonObject { put("type", if (isPreview) "smpl" else "read") }
        }
        return chapter to isLocked
    }

    private val imageHost get() = "https://img.${baseUrl.toHttpUrl().host.removePrefix("www.")}"

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/item/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments("read/")
            addQueryParameter("ser", chapter.url)
            if (chapter.memo["type"]?.string == "smpl") addQueryParameter("smpl", "1")
        }.build()
        return url.toString()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // A chapter the user cannot read redirects to the login page, which has no viewer script.
        val script = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
            .selectFirst("script:containsData(eKey)")?.data()
            ?: return emptyList()

        val urlBase = URL_BASE_REGEX.find(script)!!.groupValues[1].replace("\\/", "/")
        val key = KEY_REGEX.find(script)!!.groupValues[1]
        val maxPage = MAX_PAGE_REGEX.find(script)!!.groupValues[1].toInt()
        return (1..maxPage).map {
            Page(it - 1, imageUrl = "$urlBase${it.toString().padStart(4, '0')}.bin#$key")
        }
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        GenreFilter(),
        CompletedFilter(),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = HIDE_LOCKED_PREF_KEY
            title = "Hide Locked Chapters"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val HIDE_LOCKED_PREF_KEY = "hide_locked"
        private const val PAGE_SIZE = 60
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT)
        private val DATE_ZONE = ZoneId.of("America/New_York")

        // The viewer script also keeps a commented-out `var url_base = "<URL_BASE>"` template
        private val URL_BASE_REGEX = Regex("""\bvar url_base = "(https?:[^"]+)"""")
        private val KEY_REGEX = Regex("""\beKey = "([0-9a-f]+)"""")
        private val MAX_PAGE_REGEX = Regex("""\bmax_page = parseInt\((\d+)\)""")
    }
}
