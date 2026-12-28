package eu.kanade.tachiyomi.extension.en.culturecomics

import eu.kanade.tachiyomi.source.online.HttpSource
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.ownTextOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParseDate
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class CultureComicsParser(val client: OkHttpClient, val baseUrl: String) {
    context(httpSource: HttpSource)
    suspend fun getLatestMangaList(page: Int): MangasPage {
        val doc = (client.get(baseUrl, Fetch.DOCUMENT).asJsoup())
        return MangasPage(
            doc.select(".cc-recent-section .owl-carousel .item").map {
                return@map SManga(
                    url = it.selectFirst(".product__item a")!!.absUrl("href").toHttpUrl().pathSegments[2],
                    title = it.selectFirst("h6")!!.text(),
                    thumbnailUrl = it.selectFirst("img")?.absUrl("src"),

                )
            },
            false,
        )
    }

    context(httpSource: HttpSource)
    suspend fun getPopularMangaList(page: Int): MangasPage = parseList(client.get("$baseUrl/app/popular", Fetch.DOCUMENT).asJsoup())

    context(httpSource: HttpSource)
    suspend fun getSearchMangaList(query: String): MangasPage {
        val url = "$baseUrl/search/".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .build()
        return parseSearch(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    context(httpSource: HttpSource)
    suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val id = when (url.pathSegments.getOrNull(1)) {
            "comic" -> url.pathSegments.getOrNull(2)
            // The site's share buttons link to the chapter, not the comic
            "chapter" -> parseViewerMangaId(client.get(url, Fetch.DOCUMENT).asJsoup())
            else -> null
        }
        // Skips /app/comic/library and /app/comic/genre/<id>
        if (id?.toIntOrNull() == null) return null

        return parseDetails(client.get(getMangaUrl(id), Fetch.DOCUMENT).asJsoup(), id)
    }

    context(httpSource: HttpSource)
    suspend fun getMangaUpdate(manga: SManga): SMangaUpdate {
        val doc = client.get(getMangaUrl(manga.url), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(parseDetails(doc, manga.url), parseChapters(doc))
    }

    context(httpSource: HttpSource)
    suspend fun getPageList(chapter: SChapter): List<Page> = parsePages(client.get(getChapterUrl(chapter.url), Fetch.DOCUMENT).asJsoup())

    fun getMangaUrl(id: String) = "$baseUrl/app/comic/$id/"

    fun getChapterUrl(id: String) = "$baseUrl/app/chapter/$id/viewer"

    internal fun parseSearch(doc: Document): MangasPage = MangasPage(
        doc.select("a:has(.fruite-img)").map {
            SManga(
                url = it.absUrl("href").toHttpUrl().pathSegments[2],
                title = it.selectFirst("h4")!!.text(),
                thumbnailUrl = it.selectFirst("img")?.absUrl("src"),
            )
        },
        false,
    )

    internal fun parseDetails(doc: Document, id: String): SManga {
        val page = doc.selectFirst(".cc-comic-page")!!
        fun meta(label: String) = page.selectFirst(".cc-meta-grid .cc-meta:has(strong:containsOwn($label))")

        return SManga(
            url = id,
            title = page.selectFirst(".cc-comic-title")!!.text(),
            thumbnailUrl = page.selectFirst("img.cc-cover")?.absUrl("src"),
            author = page.selectFirst(".cc-author a")?.text(),
            status = when (meta("Status")?.ownText()?.lowercase()) {
                "ongoing" -> SManga.Status.ONGOING
                else -> SManga.Status.UNKNOWN
            },
            description = page.selectFirst(".cc-description")?.toMarkdown(keepNewlines = true),
            genres = listOfNotNull(meta("Genre")?.ownTextOrNull()),
            rating = SManga.Rating.of(meta("Rating")?.ownText()?.toDoubleOrNull(), 10),
            stats = SManga.Stats(views = meta("Views")?.ownText()?.parseCount()),
            extraInfo = listOf(SManga.ExtraInfo("Collaborators", meta("Collaborators")?.select("a")?.eachText().orEmpty())),
        )
    }

    internal fun parseChapters(doc: Document): List<SChapter> = doc.select("a.cc-chapter").map {
        val info = it.selectFirst("small")?.text().orEmpty()
        SChapter(
            url = it.absUrl("href").toHttpUrl().pathSegments[2],
            name = it.selectFirst("span")!!.text(),
            dateUpload = dateFormat.tryParseDate(info.substringAfterLast("|").trim()),
            stats = SChapter.Stats(views = info.substringBefore("|").parseCount()),
        )
    }.asReversed()

    internal fun parseViewerMangaId(doc: Document): String? = doc.selectFirst("a.cc-reader-series")
        ?.absUrl("href")?.toHttpUrl()?.pathSegments?.get(2)

    // Read as JSON because the site escapes characters in the paths, such as "-" as \u002D
    internal fun parsePages(doc: Document): List<Page> = doc.selectFirst("script:containsData(var comicImages)")!!.data()
        .substringAfter("var comicImages = ")
        .substringBefore(";")
        .parseAs<List<String>>()
        .mapIndexed { index, path -> Page(index, imageUrl = baseUrl.toHttpUrl().resolve(path)!!.toString()) }

    internal fun parseList(doc: Document): MangasPage = MangasPage(
        doc.select(".cc-catalog-page .cc-catalog-card").map {
            SManga(
                url = it.selectFirst("a")!!.absUrl("href").toHttpUrl().pathSegments[2],
                title = it.selectFirst("h3 a")!!.text(),
                thumbnailUrl = it.selectFirst("img")?.absUrl("src"),
                genres = listOfNotNull(it.selectFirst(".cc-card-genre")?.textOrNull()),
            )
        },
        false,
    )
}

private val dateFormat = DateTimeFormatter.ofPattern("MMM dd, yyyy", Locale.ENGLISH).withZone(ZoneId.of("Africa/Blantyre"))
