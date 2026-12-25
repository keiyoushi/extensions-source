package eu.kanade.tachiyomi.extension.all.mangaplustv

import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class MangaPlusTV : KeiSource() {

    private val siteLang get() = when (lang) {
        "ja" -> "jp"
        "vi" -> "vn"
        "id" -> "ind"
        else -> lang
    }

    // The site picks the language of its lists from this header
    @Suppress("KeiBrowserManagedHeader")
    override fun Headers.Builder.configureHeaders() = set("Accept-Language", lang)

    override fun OkHttpClient.Builder.configureClient() = cookieJar(SessionlessCookieJar(network.client.cookieJar))

    override suspend fun getPopularMangaList(page: Int) = getMangaList("top-monthly", page)

    override suspend fun getLatestMangaList(page: Int) = getMangaList("latest-updates", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotEmpty()) return getMangaList("search", page) { addQueryParameter("q", query) }
        return getMangaList("advanced-search", page) { filters.filterIsInstance<UrlFilter>().forEach { it.addTo(this) } }
    }

    private suspend fun getMangaList(list: String, page: Int, addQuery: HttpUrl.Builder.() -> Unit = {}): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments(if (page == 1) "$list.html" else "$list/page-$page.html")
            .apply(addQuery)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        // A search finds series in every language, and each has a link per language
        val mangas = document.select(".story-item").mapNotNull { item ->
            val link = item.selectFirst(".sl-langs a[hreflang=$lang]") ?: return@mapNotNull null
            val (slug, id) = MANGA_URL_REGEX.find(link.absUrl("href"))!!.destructured
            SManga(
                url = id,
                title = link.attr("title").substringAfter(" \u2014 ").trim(),
                thumbnailUrl = item.selectFirst("img")!!.absUrl("src"),
                memo = slugMemo(slug),
            )
        }
        val hasNextPage = document.selectFirst("a[rel=next]") != null
        // The app stops at an empty page
        if (mangas.isEmpty() && hasNextPage) return getMangaList(list, page + 1, addQuery)
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val (slug, id, urlLang) = MANGA_URL_REGEX.find(url.encodedPath)?.destructured ?: return null
        if (urlLang != siteLang) return null
        val manga = SManga(url = id, title = "", memo = slugMemo(slug))
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    // The site finds the page by its id, and redirects from an old slug
    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.memo.slug}-${manga.url}-$siteLang"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val memo = slugMemo(MANGA_URL_REGEX.find(document.location())!!.groupValues[1])
        return SMangaUpdate(document.toSManga(manga.url, memo), document.toSChapterList(manga.url, memo))
    }

    private fun Document.toSManga(id: String, memo: JsonObject): SManga {
        fun count(icon: String) = selectFirst(".sd-stats li:has(.$icon)")?.text()?.parseCount()
        val genres = select(".sd-genres .sd-chip").eachText().filter { it != "Shueisha TV" }

        return SManga(
            url = id,
            title = selectFirst("h1")!!.text(),
            altTitles = selectFirst(".sd-other")?.text()?.split(",", "/").orEmpty(),
            thumbnailUrl = selectFirst(".sd-cover img")!!.absUrl("src"),
            status = when (selectFirst(".sd-status")?.text()) {
                "OnGoing" -> SManga.Status.ONGOING
                "Finished" -> SManga.Status.COMPLETED
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when {
                "Manhwa" in genres -> "ko"
                "Manhua" in genres -> "zh"
                "Manga" in genres -> "ja"
                else -> null
            },
            contentRating = if (selectFirst(".sd-warning") != null) SManga.ContentRating.Mature else null,
            description = selectFirst(".story-detail-info")?.toMarkdown()?.replace(PROMOTION_REGEX, "")?.trim(),
            genres = genres,
            stats = SManga.Stats(views = count("fa-eye"), likes = count("fa-thumbs-up"), followers = count("fa-heart")),
            memo = memo,
        )
    }

    private fun Document.toSChapterList(id: String, memo: JsonObject) = select(".works-chapter-item").map {
        val number = it.attr("data-n")
        SChapter(
            url = "$id-chap-$number",
            name = it.attr("title"),
            number = number.toDouble(),
            dateUpload = DATE_FORMAT.tryParseDate(it.selectFirst(".sd-chap-date")?.text()),
            memo = memo,
        )
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.memo.slug}-${chapter.url}-$siteLang.html"

    override suspend fun getPageList(chapter: SChapter) = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        .select(".story-see-content img")
        .mapIndexed { index, img -> Page(index, imageUrl = img.absUrl("src")) }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = client.get("$baseUrl/advanced-search.html", Fetch.DOCUMENT).asJsoup()
        .select(".genre-item")
        .sortedBy { it.text() }
        .associate { it.text() to it.selectFirst("span")!!.attr("data-id") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            Filter.Header("Ignored by a text search"),
            SortFilter(),
            CountryFilter(),
            StatusFilter(),
            ChapterCountFilter(),
            data?.parseAs<Map<String, String>>()?.let(::GenresFilter),
        ),
    )

    private fun slugMemo(slug: String) = buildJsonObject { put("slug", slug) }

    private val JsonObject.slug get() = this["slug"]?.stringOrNull.orEmpty()
}

/** The app's cookies without the site's session, which keeps the language it started with whatever the header says. */
private class SessionlessCookieJar(private val jar: CookieJar) : CookieJar {
    override fun loadForRequest(url: HttpUrl) = jar.loadForRequest(url).filter { it.name != SESSION_COOKIE }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = jar.saveFromResponse(url, cookies.filter { it.name != SESSION_COOKIE })
}

private const val SESSION_COOKIE = "PHPSESSID"
private val MANGA_URL_REGEX = Regex("""/manga/(.*?)-(\d+)(?:-chap-[\d.]+)?-([a-z]+)(?:\.html)?$""")
private val DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ROOT)

// Most synopses end with a sentence like: Read "Title" latest chapter on Shueisha TV
private val PROMOTION_REGEX = Regex("""\s*(?:Read |Đọc |Theo dõi |Baca |อ่านเรื่องนี้)[^\n]*?Shueisha TV[^.!\n]*[.!]?""")
