package eu.kanade.tachiyomi.extension.en.yaoihub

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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Yaoihub : KeiSource() {

    override fun OkHttpClient.Builder.configureClient() = rateLimit(1, 2.seconds) { !it.encodedPath.startsWith("/uploads/") }

    override suspend fun getPopularMangaList(page: Int): MangasPage = browse("popular", page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = browse("updated", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getPopularMangaList(page)
        val url = "$baseUrl/search".toHttpUrl().newBuilder()
            .addQueryParameter("q", query.trim())
            .addQueryParameter("page", page.toString())
            .build()
        return mangasPage(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    private suspend fun browse(sort: String, page: Int): MangasPage {
        val url = "$baseUrl/manga".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("page", page.toString())
            .build()
        return mangasPage(client.get(url, Fetch.DOCUMENT).asJsoup(), page)
    }

    private fun mangasPage(document: Document, page: Int): MangasPage {
        val mangas = document.select("a[href^=/read/]:has(h3)").map { it.toSManga() }
        val hasNextPage = document.select("a[href*=page=]").any {
            it.absUrl("href").toHttpUrlOrNull()?.queryParameter("page") == (page + 1).toString()
        }
        return MangasPage(mangas, hasNextPage)
    }

    private fun Element.toSManga() = SManga(
        url = attr("href").substringAfter("/read/"),
        title = selectFirst("h3")!!.text(),
        // Covers go through a resizer, "/img/<width>/", over the originals in "/uploads/"
        thumbnailUrl = selectFirst("img")?.absUrl("src")?.replace(RESIZER_REGEX, "/uploads/"),
    )

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") !in HOSTS) return null
        if (url.pathSegments.getOrNull(0) !in listOf("read", "manga")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return client.get("$baseUrl/read/$slug", Fetch.DOCUMENT).asJsoup().toSManga(slug).apply { initialized = true }
    }

    // Entries saved before the site left Madara hold /manga/<slug>/ and /manga/<slug>/<chapter>/
    private fun mangaSlug(manga: SManga) = manga.url.trimEnd('/').substringAfterLast('/')

    private fun chapterPath(chapter: SChapter) = chapter.url.trim('/').split('/').takeLast(2).joinToString("/")

    override fun getMangaUrl(manga: SManga) = "$baseUrl/read/${mangaSlug(manga)}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/read/${chapterPath(chapter)}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val slug = mangaSlug(manga)
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val chapterList = document.extractNextJs<ChapterListDto>()!!.chapters.asReversed().map { it.toSChapter(slug) }
        return SMangaUpdate(document.toSManga(slug), chapterList)
    }

    private fun Document.toSManga(slug: String): SManga {
        val series = selectFirst("script[type=application/ld+json]")!!.data().parseAs<SeriesDto>()
        // Type, status and age rating
        val badges = selectFirst("main h1:not(.sr-only)")!!.previousElementSibling()!!
        val labels = badges.select("span").eachText()
        return series.toSManga(slug).apply {
            genres = listOfNotNull(badges.selectFirst("a")?.text()) + genres
            status = labels.firstNotNullOfOrNull(STATUSES::get) ?: SManga.Status.UNKNOWN
            contentRating = SManga.ContentRating.Adults.takeIf { "+18" in labels }
            stats = SManga.Stats(views = count("Views"), likes = count("Favorites"), followers = count("Followers"))
        }
    }

    private fun Document.count(label: String) = selectFirst("dt:contains($label) + dd")?.text()?.parseCount()

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.extractNextJs<ReaderChapterDto>()!!.images.mapIndexed { index, image ->
            Page(index, imageUrl = image.url)
        }
    }

    companion object {
        private val HOSTS = listOf("yaoihub.me", "yaoihub.io", "yaoihub.org")
        private val RESIZER_REGEX = Regex("""/img/\d+/""")
        private val STATUSES = mapOf(
            "Ongoing" to SManga.Status.ONGOING,
            "Completed" to SManga.Status.COMPLETED,
            "On hiatus" to SManga.Status.ON_HIATUS,
            "Cancelled" to SManga.Status.CANCELLED,
        )
    }
}
