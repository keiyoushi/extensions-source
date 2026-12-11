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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParse
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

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

    private fun Element.toSManga() = SManga.create().apply {
        url = attr("href").substringAfter("/read/")
        title = selectFirst("h3")!!.text()
        // Covers go through Next.js's resizer; its `url` parameter is the original file
        thumbnailUrl = selectFirst("img")?.absUrl("src")?.toHttpUrlOrNull()?.queryParameter("url")
            ?.let { baseUrl.toHttpUrl().resolve(it).toString() }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") !in HOSTS) return null
        if (url.pathSegments.getOrNull(0) !in listOf("read", "manga")) return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val manga = SManga.create().apply { this.url = slug }
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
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

    private fun Document.toSManga(slug: String) = SManga.create().apply {
        val series = selectFirst("script[type=application/ld+json]")!!.data().parseAs<SeriesDto>()
        val badges = selectFirst("main h1:not(.sr-only)")?.previousElementSibling()
        url = slug
        title = series.name
        thumbnailUrl = series.image
        genre = (listOfNotNull(badges?.selectFirst("a")?.text()) + series.genre).joinToString().ifEmpty { null }
        status = badges?.select("span")?.firstNotNullOfOrNull { STATUSES[it.text()] } ?: SManga.Status.UNKNOWN
        description = MarkdownDescription.Builder()
            .description(series.description)
            .altTitles(series.alternateName)
            .build()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.extractNextJs<ReaderChapterDto>()!!.images.mapIndexed { index, image ->
            Page(index, imageUrl = image.url)
        }
    }

    companion object {
        private val HOSTS = listOf("yaoihub.io", "yaoihub.org")
        private val STATUSES = mapOf(
            "Ongoing" to SManga.Status.ONGOING,
            "Completed" to SManga.Status.COMPLETED,
            "On hiatus" to SManga.Status.ON_HIATUS,
            "Cancelled" to SManga.Status.CANCELLED,
        )
    }
}

private fun ChapterDto.toSChapter(mangaSlug: String) = SChapter.create().apply {
    val chapterNumber = number.toString().removeSuffix(".0")
    url = "$mangaSlug/$slug"
    name = listOfNotNull("Chapter $chapterNumber", title).joinToString(" - ")
    this.chapterNumber = number
    dateUpload = Instant.tryParse(publishedAt)
}
