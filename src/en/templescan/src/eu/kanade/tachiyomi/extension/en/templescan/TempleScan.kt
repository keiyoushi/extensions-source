package eu.kanade.tachiyomi.extension.en.templescan

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.cronet.cronet
import keiyoushi.network.Fetch
import keiyoushi.network.post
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import kotlin.time.Instant

@Source
abstract class TempleScan :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy {
        edit().remove("pref_rsc_keys").remove("pref_rsc_key_table").apply()
    }

    override fun OkHttpClient.Builder.configureClient() = apply {
        cronet()
    }

    private val sitePages by lazy { SitePages(baseUrl, client, { headers["User-Agent"]!! }, ::passSiteCheck) }

    private suspend fun passSiteCheck(siteKey: String) {
        val token = getTurnstileToken("$baseUrl/challenge", siteKey)
        client.post(baseUrl + SitePages.VERIFY_PATH, Fetch.XHR.from("/challenge"), TurnstileToken(token).toJsonRequestBody(), ensureSuccess = false).use {
            if (it.code == 403) throw IOException("The site refused the check, clear its cookies in WebView and try again")
            if (!it.isSuccessful) throw HttpException(it.code)
        }
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", OrderFilter.POPULAR)

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", OrderFilter.LATEST)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.trim().length == 1) throw Exception("Search query must be at least 2 characters")
        val order = filters.firstInstanceOrNull<OrderFilter>()
        // The site search ignores the filters; the cards of every status give its results their covers
        val args = CatalogArgs(
            statuses = if (query.isNotBlank()) STATUSES else filters.firstInstanceOrNull<StatusFilter>()?.selected ?: STATUSES.take(1),
            order = order?.selected,
            direction = order?.direction,
            query = query.trim().ifEmpty { null },
        )
        val catalog = sitePages.read("$baseUrl/comics", "catalog.js", args.toJsonString()).parseAs<CatalogPage>()

        val cards = catalog.cards.flatMap { it.asJsoup(baseUrl).select("a[href^=/comic/]:has(h2)") }
            .map(::cardToManga)
            .distinctBy { it.url }
        val mangas = catalog.results?.let { results ->
            val covers = cards.associate { it.url to it.thumbnailUrl }
            results.asJsoup(baseUrl).select("[role=option][href^=/comic/]").map { option ->
                // Title, alternative names, then the status and type tags
                val info = option.selectFirst("> span:last-child")!!
                val tags = info.select("> span:last-child > span")
                val url = "/comic/${option.absUrl("href").toHttpUrl().pathSegments[1]}"
                SManga(
                    url = url,
                    title = info.selectFirst("> span")!!.textOrNull()!!,
                    thumbnailUrl = covers[url],
                    status = parseStatus(tags.getOrNull(0)?.text()),
                    genres = listOfNotNull(tags.getOrNull(1)?.text()?.withoutRating()),
                )
            }
        } ?: cards

        return MangasPage(mangas, hasNextPage = false)
    }

    private fun cardToManga(link: Element): SManga {
        val card = link.parent()!!
        return SManga(
            url = "/comic/${link.absUrl("href").toHttpUrl().pathSegments[1]}",
            title = link.textOrNull()!!,
            thumbnailUrl = card.selectFirst("img")?.absUrl("src"),
            genres = listOfNotNull(card.selectFirst("> span")?.text()?.withoutRating()),
        )
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "comic") {
            return null
        }

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val mangaUrl = "/comic/$slug"
        return parseDetails(readSeries(url.resolve(mangaUrl)!!.toString()), mangaUrl).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = readSeries(getMangaUrl(manga))
        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document))
    }

    private suspend fun readSeries(url: String) = sitePages.read(url, "series.js")
        .parseAs<HtmlPage>().html
        .asJsoup(baseUrl)

    private fun parseDetails(document: Document, url: String): SManga {
        val series = document.jsonLd<ComicSeriesLd> { it.isSeries }
        val (adult, genres) = series?.genre.orEmpty().partition { it == "+18" }
        val statItems = document.select("ul[aria-label=\"Series stats\"] li")

        return SManga(
            url = url,
            title = document.selectFirst("#series-title")!!.text(),
            thumbnailUrl = series?.image,
            author = (document.info("Author") ?: series?.author?.name)
                ?.split('|')?.map(String::trim)?.filter(String::isNotEmpty)?.joinToString()?.ifEmpty { null },
            status = statItems.map { parseStatus(it.text()) }.firstOrNull { it != SManga.Status.UNKNOWN } ?: SManga.Status.UNKNOWN,
            genres = buildList {
                if (adult.isNotEmpty()) add("Adult")
                addAll(genres)
            },
            description = MarkdownDescription.Builder().description(document.selectFirst("#series-synopsis-text")).build(),
            stats = SManga.Stats(views = statItems.selectFirst("span[title$= views]")?.attrOrNull("title")?.parseCount()),
            extraInfo = listOf(
                SManga.ExtraInfo("Studio", document.info("Studio")),
                SManga.ExtraInfo("Released", document.info("Released")),
            ),
            // Commas also appear inside names; only `|` always separates them, in author names too
            altTitles = (series?.alternateName ?: document.info("Also known as"))?.split('|').orEmpty(),
        )
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val hideLocked = preferences.getBoolean(PREF_HIDE_LOCKED_CHAPTERS, true)
        return document.select("a[id^=chapter-link-]").mapNotNull { row ->
            val premium = row.selectFirst("span:matchesOwn(^Premium$)") != null
            if (hideLocked && premium) return@mapNotNull null

            // The chapter name, then its title if it has one
            val spans = row.select("div:has(> span > time) > span:not(:has(time))")
            SChapter(
                url = row.absUrl("href").toHttpUrl().encodedPath,
                name = buildString {
                    append(spans.first()!!.textOrNull()!!)
                    spans.getOrNull(1)?.textOrNull()?.let { append(": ", it) }
                },
                dateUpload = Instant.tryParse(row.selectFirst("time")?.attr("datetime")),
                contentAccess = if (premium) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = sitePages.read(getChapterUrl(chapter), "pages.js", awaitReport = true).parseAs<ReaderPage>().pages.mapIndexed { index, url ->
        if (url.toHttpUrlOrNull() == null) throw IOException("Unexpected page url from the site's reader")
        Page(index, imageUrl = url)
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED_CHAPTERS
            title = "Hide locked chapters"
            summary = "Hide early access chapters that require a subscription. If disabled, they are shown as locked but stay unreadable without a subscription."
            setDefaultValue(true)
        }.also(screen::addPreference)
    }

    private fun Document.info(label: String) = select("dl dt").firstOrNull { it.text() == label }
        ?.nextElementSibling()?.textOrNull()

    private inline fun <reified T> Document.jsonLd(predicate: (T) -> Boolean): T? = select("script[type=application/ld+json]")
        .map { it.data().parseAs<T>() }
        .firstOrNull(predicate)

    companion object {
        private const val PREF_HIDE_LOCKED_CHAPTERS = "pref_hide_locked_chapters"
    }
}
