package eu.kanade.tachiyomi.extension.pt.mangaonline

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
import keiyoushi.utils.parseCount
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Element
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MangaOnline : KeiSource() {

    // WordPress builds the pages on each request, the images are static files
    override fun OkHttpClient.Builder.configureClient() = rateLimit(3, 1.seconds) { !it.encodedPath.startsWith("/wp-content/") }

    // The site always lists by latest chapter, whatever order is asked for
    override val supportsLatest = false

    override suspend fun getPopularMangaList(page: Int) = getMangasPage(listUrl(page, "manga").build())

    override suspend fun getLatestMangaList(page: Int): MangasPage = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList) = getMangasPage(listUrl(page).addQueryParameter("s", query.trim()).build())

    private suspend fun getMangasPage(url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".manga-card-modern, .manga-card").map { card ->
            SManga(
                url = getUrlWithoutDomain(card.selectFirst("a")!!.absUrl("href")),
                title = card.selectFirst("h3")!!.text(),
                thumbnailUrl = card.selectFirst("img")?.originalUrl(),
            )
        }
        return MangasPage(mangas, mangas.isNotEmpty() && document.selectFirst("a.next.page-numbers") != null)
    }

    // The site shows resized covers, the file without the size suffix is the original
    private fun Element.originalUrl() = absUrl("src").replace(COVER_SIZE_REGEX, "")

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty)
        if (url.host != baseUrl.toHttpUrl().host || slug == null) return null

        return when (url.pathSegments[0]) {
            "manga" -> getManga("/manga/$slug/")
            "capitulo" -> {
                // A chapter page links to its series
                val document = client.get(url, Fetch.DOCUMENT).asJsoup()
                val series = document.selectFirst("a.back-to-manga")!!.absUrl("href").toHttpUrl()
                getManga(series.encodedPath)
            }
            else -> null
        }
    }

    // A genre URL lists its series; single-manga URLs route through getMangaByUrl
    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val slug = url.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty)
        if (url.host == baseUrl.toHttpUrl().host && slug != null && url.pathSegments[0] == "genre") {
            return getMangasPage(listUrl(page, "genre", slug).build())
        }
        return super.getMangasByUrl(url, page)
    }

    private suspend fun getManga(path: String): SManga {
        val manga = SManga(url = path, title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getMangasPage(getMangaUrl(manga).toHttpUrl()).mangas

    // Details and chapters come from the same page
    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = SManga(
            url = manga.url,
            title = document.selectFirst("h1.manga-title")!!.ownText(),
            thumbnailUrl = document.selectFirst("img.manga-cover-image")?.originalUrl(),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".synopsis-content"))
                .build(),
            // The imported series also carry numeric terms among their genres
            genres = document.select(".manga-tag").map { it.text() }.filterNot { it.all(Char::isDigit) },
            status = when (document.selectFirst(".manga-meta-item:has(.meta-label:contains(Status)) .meta-value")?.text()?.lowercase()) {
                "em andamento" -> SManga.Status.ONGOING
                "completo" -> SManga.Status.COMPLETED
                "hiato" -> SManga.Status.ON_HIATUS
                "cancelado" -> SManga.Status.CANCELLED
                else -> SManga.Status.UNKNOWN
            },
            stats = SManga.Stats(views = document.selectFirst(".manga-views")!!.text().parseCount()),
        )

        val chapterList = document.select(".chapters-list li.chapter-item").map {
            SChapter(
                url = getUrlWithoutDomain(it.selectFirst("a.chapter-link")!!.absUrl("href")),
                name = it.selectFirst(".chapter-number")!!.text(),
                dateUpload = parseDate(it.selectFirst(".chapter-date")!!.text()),
            )
        }
        return SMangaUpdate(details, chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select("img.chapter-image").mapIndexed { index, img ->
            Page(index, imageUrl = img.absUrl("src"))
        }
    }

    // Lists are at /<segments>/, then /<segments>/page/<n>/
    private fun listUrl(page: Int, vararg segments: String): HttpUrl.Builder = baseUrl.toHttpUrl().newBuilder().apply {
        segments.forEach { addPathSegment(it) }
        if (page > 1) addPathSegment("page").addPathSegment(page.toString())
        addPathSegment("")
    }

    // "há 2 semanas"
    private fun parseDate(date: String): Long {
        val amount = date.filter(Char::isDigit).toIntOrNull() ?: 0
        val unit = when {
            "minuto" in date -> 1.minutes
            "hora" in date -> 1.hours
            "dia" in date -> 1.days
            "semana" in date -> 7.days
            "mês" in date || "meses" in date -> 30.days
            "ano" in date -> 365.days
            else -> Duration.ZERO
        }
        return (Clock.System.now() - unit * amount).toEpochMilliseconds()
    }

    companion object {
        private val COVER_SIZE_REGEX = Regex("""-\d+x\d+(?=\.\w+$)""")
    }
}
