package eu.kanade.tachiyomi.extension.tr.piescans

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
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
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class Piescans : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(ImageInterceptor())
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", getFilters())

    // The home page's latest updates are paged by this call of its widget
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val body = FormBody.Builder()
            .add("action", "kitmanga_load_chapters_page")
            .add("page", page.toString())
            .add("per_page", "15")
            .add("style", "classic")
            .build()
        val data = client.post("$baseUrl/wp-admin/admin-ajax.php", body = body, fetch = Fetch.XHR).parseAs<LatestDto>().data
        val mangas = Jsoup.parseBodyFragment(data.html, baseUrl).select("div.chapter-box").map { box ->
            val link = box.selectFirst(".title a")!!
            SManga(
                url = link.path(),
                title = link.text(),
                thumbnailUrl = box.selectFirst(".poster img")?.fullSize(),
            )
        }
        return MangasPage(mangas, page < data.maxPages)
    }

    // Every series is listed by an empty search
    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page > 1) addPathSegments("page/$page/")
            addQueryParameter("s", query.trim())
            filters.filterIsInstance<UriPartFilter>().forEach { filter ->
                val (name, value) = filter.queryParameter
                value?.let { addQueryParameter(name, it) }
            }
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("div.series-cover-card a.cover-card-link").map { link ->
            SManga(
                url = link.path(),
                title = link.attrOrNull("title")!!,
                thumbnailUrl = link.selectFirst("img")?.fullSize(),
            )
        }
        return MangasPage(mangas, document.selectFirst(".kitmanga-pagenavi .naviright a") != null)
    }

    // Details and chapters are on the same page
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document))
    }

    private fun parseDetails(document: Document, path: String): SManga {
        val type = document.selectFirst(".kmk-badge--type")?.text()?.substringBefore('·')?.trim()
        return SManga(
            url = path,
            title = document.selectFirst("h1.kmk-title")!!.ownText(),
            thumbnailUrl = document.selectFirst(".kmk-poster img")?.fullSize(),
            genres = (listOfNotNull(type) + document.select(".kmk-pills a.kmk-pill").map { it.text() }).distinct(),
            originalLanguage = when (type?.lowercase()) {
                "manga" -> "ja"
                "manhwa" -> "ko"
                "manhua" -> "zh"
                else -> null
            },
            status = document.selectFirst(".kmk-badges .series-status-badge")?.let {
                when {
                    it.hasClass("status-publishing") -> SManga.Status.ONGOING
                    it.hasClass("status-finished") -> SManga.Status.COMPLETED
                    it.hasClass("status-on-hiatus") -> SManga.Status.ON_HIATUS
                    it.hasClass("status-discontinued") -> SManga.Status.CANCELLED
                    else -> null
                }
            } ?: SManga.Status.UNKNOWN,
            altTitles = listOfNotNull(document.selectFirst(".kmk-alt")?.text()),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#kmk-summary-text"))
                .build(),
        )
    }

    private fun parseChapters(document: Document): List<SChapter> = document.select("li[data-chapter-id] > a[href]").map { link ->
        SChapter(
            url = link.path(),
            name = link.selectFirst("[data-chapter-title]")!!.text(),
            dateUpload = DATE_FORMAT.tryParseDate(link.selectFirst(".chapter-date")?.text(), ZONE),
        )
    }

    // Chapter pages sit at the site's root and link to their series
    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) return null
        val path = url.pathSegments.filter(String::isNotEmpty)
        val seriesPath = when {
            path.size == 2 && path[0] == "manga" -> "/manga/${path[1]}/"
            path.size == 1 -> client.get(url, Fetch.DOCUMENT).asJsoup()
                .selectFirst("div.chapter-buttons a[href*=/manga/]")
                ?.path()
                ?: return null
            else -> return null
        }
        return parseDetails(client.get(baseUrl.toHttpUrl().resolve(seriesPath)!!, Fetch.DOCUMENT).asJsoup(), seriesPath)
            .apply { initialized = true }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select("div.chapter-images div.chapter-item img")
        .mapIndexed { i, img ->
            val url = img.absUrl("src")
            val tiles = img.attrOrNull("data-kis")
            val imageUrl = if (tiles == null) {
                url
            } else {
                val scramble = ScrambleDto(
                    cols = img.attr("data-kis-cols").toInt(),
                    tileWidth = img.attr("data-kis-tw").toInt(),
                    tileHeight = img.attr("data-kis-th").toInt(),
                    // Dot-separated base-36 tile positions
                    tiles = tiles.split('.').map { it.toInt(36) },
                )
                url.toHttpUrl().newBuilder().fragment(scramble.toJsonString()).toString()
            }
            Page(i, imageUrl = imageUrl)
        }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    private fun Element.path() = absUrl("href").toHttpUrl().encodedPath

    // WordPress thumbnails end with their size: the original has none
    private fun Element.fullSize() = absUrl("src").replace(SIZE_REGEX, "")

    companion object {
        private val SIZE_REGEX = Regex("""-\d+x\d+(?=\.\w+(?:\?|$))""")
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.forLanguageTag("tr"))
        private val ZONE = ZoneId.of("Europe/Istanbul")
    }
}
