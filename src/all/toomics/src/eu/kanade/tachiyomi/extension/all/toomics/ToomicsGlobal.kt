package eu.kanade.tachiyomi.extension.all.toomics

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.network.setDesktopUserAgent
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getBooleanOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.selectLast
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.ByteString.Companion.decodeBase64
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.temporal.ChronoField
import java.util.Locale

@Source
abstract class ToomicsGlobal :
    KeiSource(),
    ConfigurableSource {

    private val siteLang: String
        get() = when (lang) {
            "zh-Hans" -> "sc"
            "zh-Hant" -> "tc"
            "ko" -> "kr"
            "es", "es-419" -> "esp"
            "pt-BR" -> "por"
            else -> lang
        }

    private val rankingPath: String get() = "/$siteLang/webtoon/ranking"

    private val preferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", lang),
        classLoader = this::class.java.classLoader!!,
        createMessageFileName = { Intl.createDefaultMessageFileName(if (it == "es-419") "es" else it) },
    )

    private val dateFormat: DateTimeFormatter = when (siteLang) {
        "en" -> dateFormatter("%s d, yyyy", "Jan Feb Mar Apr May Jun Jul Aug Sep Oct Nov Dec")
        "esp" -> dateFormatter("d %s, yyyy", "En Feb Mar Abr May Jun Jul Ago Sep Oct Nov Dic")
        "it" -> dateFormatter("d %s, yyyy", "Gen Feb Mar Apr Mag Giu Lug Ago Set Ott Nov Dic")
        "de" -> dateFormatter("d. %s yyyy", "Jan Feb Mär Apr Mai Jun Jul Aug Sep Okt Nov Dez")
        "fr" -> dateFormatter("d %s. yyyy", "Jan Fév Mars Avr Mai Juin Juil Août Sept Oct Nov Déc")
        "por" -> dateFormatter("d 'de' %s 'de' yyyy", "Jan Fev Mar Abr Maio Jun Jul Ago Set Out Nov Dez")
        else -> DateTimeFormatter.ofPattern("yyyy.M.d", Locale.ROOT)
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(2) { it.host == baseUrl.toHttpUrl().host }

    // The mobile site has other markup
    override fun Headers.Builder.configureHeaders(): Headers.Builder = setDesktopUserAgent()

    private val ajaxHeaders get() = headersBuilder().set("X-Requested-With", "XMLHttpRequest").build()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(rankingPath)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList("/$siteLang/webtoon/new_comics")

    private suspend fun getMangaList(path: String): MangasPage {
        val mangas = getAdultDocument(path).select("li > div.visual a[href^=/]:has(img)").map { element ->
            SManga(
                url = seriesUrl(siteLang, element.absUrl("href").toHttpUrl().pathSegments.last().toInt()),
                title = element.selectFirst("h4.title")!!.ownText(),
                thumbnailUrl = element.selectFirst("img")!!.imageUrl(),
            )
        }
        return MangasPage(mangas, false)
    }

    /** The site starts in family mode, which leaves adult series out of its lists and closes their episodes. */
    private suspend fun getAdultDocument(path: String): Document {
        val document = client.get("$baseUrl$path", Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("a[onclick*=\"setFamilyMode('N'\"]") == null) return document

        // The site's "Yes, I'm over 18" button, kept in the session
        val url = "$baseUrl/$siteLang/index/set_display/".toHttpUrl().newBuilder()
            .addQueryParameter("display", "A")
            .addQueryParameter("return", path)
            .build()
        return client.get(url, Fetch.DOCUMENT).asJsoup()
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) {
            return getApiMangaList("get_search_data_v2", "keyword", query, page)
        }

        val tagId = filters.firstInstanceOrNull<TagFilter>()?.selected
        if (tagId != null) {
            return getApiMangaList("get_tag_list", "tagIdx", tagId, page)
        }

        return getMangaList(filters.firstInstanceOrNull<GenreFilter>()?.selected ?: rankingPath)
    }

    private suspend fun getApiMangaList(endpoint: String, key: String, value: String, page: Int): MangasPage {
        val url = "$baseUrl/$siteLang/webtoon/$endpoint".toHttpUrl().newBuilder()
            .addQueryParameter(key, value)
            .addQueryParameter("page", page.toString())
            .build()
        val hits = client.get(url, ajaxHeaders, Fetch.XHR).parseAs<SearchDto>().searchResult.hits

        return MangasPage(hits.hits.map { it.toSManga(siteLang) }, page * SEARCH_PAGE_SIZE < hits.total.value)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val segments = url.pathSegments
        // The site moved its Spanish pages to /esp
        val linkLang = if (segments[0] == "es" || segments[0] == "mx") "esp" else segments[0]
        if (url.host != baseUrl.toHttpUrl().host || linkLang != siteLang) return null
        val id = segments.getOrNull(segments.indexOf("toon") + 1)?.toIntOrNull() ?: return null

        val manga = SManga(url = seriesUrl(siteLang, id), title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(manga.apply { parseDetails(document) }, parseChapters(document))
    }

    private fun SManga.parseDetails(document: Document) {
        val header = document.selectFirst("#glo_contents section.relative:has(img[src*=thumb])")!!
        title = header.selectFirst("h2")!!.text()

        val creators = header.select("a[href*='searchtype=author']").map { it.text() }
        author = creators.firstOrNull()
        artist = creators.lastOrNull()

        val categories = header.selectFirst("h2 + div li:nth-child(2)")?.text()?.split("·").orEmpty()
        val tags = header.select("a[data-tag-name]").map { it.attr("data-tag-name") }
        genres = (categories + tags).map { it.trim() }.filter { it.isNotEmpty() }.distinct()

        // Running series name the weekday they update on
        status = if (document.selectFirst("#all-step1 h1 span") != null) SManga.Status.ONGOING else SManga.Status.COMPLETED
        contentRating = header.selectFirst("a[data-toon-adult-yn=Y]")?.let { SManga.ContentRating.Adults }
        description = MarkdownDescription.Builder()
            .description(header.selectFirst(".break-noraml.text-xs")?.text())
            .build()
        thumbnailUrl = document.selectFirst("head meta[property='og:image']")?.attr("content")
        banner = header.selectLast("img.object-cover")?.absUrl("src")
        readingMode = SManga.ReadingMode.LongStrip
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val showLocked = preferences.getBoolean(PREF_SHOW_LOCKED, false)

        return document.select("li.normal_ep").mapNotNull { element ->
            val link = element.selectFirst("a.js-episode-link")!!
            val locked = link.isLocked()
            if (locked && !showLocked) return@mapNotNull null

            val label = element.selectFirst("div.cell-num")?.text().orEmpty()
            // Locked rows may have no episode link, the ids are Base64
            val number = link.decodedAttr("data-v")
            val title = element.selectFirst("div.cell-title strong")!!.ownText()
            SChapter(
                url = "/$siteLang/webtoon/detail/code/${link.decodedAttr("data-c")}/ep/$number/toon/${link.decodedAttr("data-e")}",
                name = if (label.isEmpty()) title else "$label - $title",
                number = number.toDouble(),
                scanlators = listOf("Toomics"),
                dateUpload = dateFormat.tryParseDate(element.selectFirst("div.cell-time time")?.text()),
                thumbnail = element.selectFirst("div.thumb img")?.let { SChapter.Thumbnail(it.imageUrl(), THUMBNAIL_RATIO) },
                // coin-type1: free for everyone
                contentAccess = when {
                    locked -> SChapter.ContentAccess.Locked
                    element.selectFirst(".coin-type1") != null -> SChapter.ContentAccess.Open
                    else -> SChapter.ContentAccess.Unlocked
                },
                note = if (locked) element.selectLast("div.cell-coin :not(em)")?.ownText() else null,
                memo = buildJsonObject {
                    put(MEMO_LOCKED, locked)
                    put(MEMO_PASS, element.selectFirst("[data-event-countdown-end-date]") != null)
                },
            )
        }.reversed()
    }

    /** Episodes the account can read open directly, the others open a login, purchase or free pass popup. */
    private fun Element.isLocked() = "location.href=" !in attr("onclick")

    /** Whether the free pass that opened [chapter] has run out. */
    private suspend fun isPassExpired(chapter: SChapter): Boolean {
        val seriesId = chapter.url.substringAfterLast("/").toInt()
        val document = client.get(baseUrl + seriesUrl(siteLang, seriesId), Fetch.DOCUMENT, CacheControl.FORCE_NETWORK).asJsoup()
        return document.select("a.js-episode-link").none { !it.isLocked() && chapter.url in it.attr("onclick") }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Requesting a locked episode spends the account's free passes and coins without asking
        if (
            chapter.memo.getBooleanOrNull(MEMO_LOCKED) == true ||
            (chapter.memo.getBooleanOrNull(MEMO_PASS) == true && isPassExpired(chapter))
        ) {
            throw Exception(intl["chapter_locked"])
        }

        val document = getAdultDocument(chapter.url)
        // Signed-in accounts confirm their age once, on the account
        if (document.selectFirst("div.section_age_verif") != null) throw Exception(intl["confirm_age"])

        return document.select("div[id^=load_image_] img[data-src]")
            .mapIndexed { index, element -> Page(index, imageUrl = element.absUrl("data-src")) }
            .ifEmpty { throw Exception(intl["chapter_locked"]) }
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("#sidebar1 li")
        .map { element ->
            SManga(
                url = seriesUrl(siteLang, RELATED_ID_REGEX.find(element.selectFirst("a")!!.attr("onclick"))!!.groupValues[1].toInt()),
                title = element.selectFirst("strong.tit")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.imageUrl(),
            )
        }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val genres = getAdultDocument(rankingPath).select(".genre_list a")
            .map { Genre(it.text(), it.attr("href")) }
        val tags = client.get("$baseUrl/$siteLang/webtoon/search_v2", Fetch.DOCUMENT).asJsoup()
            .selectFirst("#aAllTagData")!!.attr("value").parseAs<List<Tag>>()
        return FilterData(genres, tags).toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val filterData = data?.parseAs<FilterData>() ?: return FilterList()
        val all = intl["filter_all"]
        return FilterList(
            Filter.Header(intl["filter_note"]),
            GenreFilter(intl["filter_genre"], all, filterData.genres),
            TagFilter(intl["filter_tag"], all, filterData.tags),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_SHOW_LOCKED
            title = intl["pref_show_locked_title"]
            summary = intl["pref_show_locked_summary"]
            setDefaultValue(false)
        }.let(screen::addPreference)
    }

    private fun Element.decodedAttr(key: String): String = attrOrNull(key)!!.decodeBase64()!!.utf8()

    private fun Element.imageUrl(): String = absUrl(if (hasAttr("data-original")) "data-original" else "src")

    /** The site shortens month names its own way: [months] takes the place of `%s` in [pattern]. */
    private fun dateFormatter(pattern: String, months: String): DateTimeFormatter {
        val (before, after) = pattern.split("%s")
        return DateTimeFormatterBuilder()
            .appendPattern(before)
            .appendText(ChronoField.MONTH_OF_YEAR, months.split(" ").mapIndexed { index, month -> index + 1L to month }.toMap())
            .appendPattern(after)
            .toFormatter(Locale.ROOT)
    }

    companion object {
        private const val PREF_SHOW_LOCKED = "pref_show_locked"
        private const val MEMO_LOCKED = "locked"
        private const val MEMO_PASS = "pass"
        private const val SEARCH_PAGE_SIZE = 20
        private const val THUMBNAIL_RATIO = 5.0 / 3
        private val RELATED_ID_REGEX = """/toon/(\d+)""".toRegex()
    }
}

/** `/search/Y` bypasses the age check and prevents redirection to the chapter. */
internal fun seriesUrl(siteLang: String, id: Int) = "/$siteLang/webtoon/episode/toon/$id/search/Y"
