package eu.kanade.tachiyomi.extension.en.amarchitrakatha

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.pdf.PdfReader
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.tryParse
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException
import kotlin.time.Instant

@Source
abstract class AmarChitraKatha : KeiSource() {

    private val pdfReader = PdfReader(this) { url ->
        client.get(url, Fetch.XHR, NO_STORE)
    }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(pdfReader)

    override fun getHomeUrl(): String = "$baseUrl/webcomic/"

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val entries = buildList {
            fetchComicOfTheMonth()?.let(::add)
            addAll(fetchSitemapEntries())
        }
        return MangasPage(entries.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val entries = buildList {
            fetchComicOfTheMonth()?.let(::add)
            addAll(fetchSitemapEntries().sortedByDescending { it.lastmod })
        }
        return MangasPage(entries.map { it.toSManga() }, hasNextPage = false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val trimmed = query.trim().lowercase()
        val entries = buildList {
            fetchComicOfTheMonth()?.let(::add)
            addAll(fetchSitemapEntries())
        }
        val filtered = if (trimmed.isEmpty()) {
            entries
        } else {
            entries.filter { it.title.lowercase().contains(trimmed) || it.key.lowercase().contains(trimmed) }
        }
        return MangasPage(filtered.map { it.toSManga() }, hasNextPage = false)
    }

    private suspend fun fetchComicOfTheMonth(): ComicEntry? {
        val doc = client.get("$baseUrl/mythology/", Fetch.DOCUMENT).asJsoup()
        val content = doc.selectFirst(".book_content") ?: return null
        val title = content.selectFirst(".book_Title, .title")?.text()?.takeIf(String::isNotBlank) ?: return null
        val thumb = content.selectFirst("._df_button")?.attr("thumb")
            ?.replace("http://", "https://")
            ?.takeIf(String::isNotBlank)
        val scriptText = content.select("script").joinToString("\n") { it.data() }
        val pdf = DFLIP_SOURCE_REGEX.find(scriptText)?.groupValues?.get(1)
            ?.replace("\\/", "/")
            ?.replace("http://", "https://")
            ?: return null
        return ComicEntry(
            key = COTM_KEY,
            title = title,
            coverUrl = thumb,
            lastmod = 0L,
            pdfUrl = pdf,
        )
    }

    private suspend fun fetchSitemapEntries(): List<ComicEntry> {
        val doc = client.get("$baseUrl/webcomic-sitemap.xml", Fetch.XHR).asJsoup()
        val rootPath = "$baseUrl/webcomic/"
        return doc.select("url").mapNotNull { el ->
            val loc = el.selectFirst("loc")?.text() ?: return@mapNotNull null
            if (loc == rootPath || !loc.startsWith(rootPath)) return@mapNotNull null
            val slug = loc.removePrefix(rootPath).trimEnd('/')
            if (slug.isBlank()) return@mapNotNull null
            val title = slug.split("-")
                .joinToString(" ") { word -> word.replaceFirstChar(Char::uppercase) }
            val cover = el.selectFirst("image\\:loc, loc + image\\:image image\\:loc")?.text()
            val lastmod = el.selectFirst("lastmod")?.text()?.let { Instant.tryParse(it) } ?: 0L
            ComicEntry(key = slug, title = title, coverUrl = cover, lastmod = lastmod)
        }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter(String::isNotBlank)
        if (segments.size < 2 || segments[0] != "webcomic") return null
        val slug = segments[1]
        val title = slug.split("-").joinToString(" ") { it.replaceFirstChar(Char::uppercase) }
        return SManga(url = slug, title = title)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        if (manga.url == COTM_KEY) {
            val doc = client.get("$baseUrl/mythology/", Fetch.DOCUMENT).asJsoup()
            val content = doc.selectFirst(".book_content")
            val title = content?.selectFirst(".book_Title, .title")?.text()?.takeIf(String::isNotBlank) ?: manga.title
            val description = content?.selectFirst(".subtitle")?.text()?.takeIf(String::isNotBlank)
            val thumbnail = content?.selectFirst("._df_button")?.attr("thumb")
                ?.replace("http://", "https://")
                ?.takeIf(String::isNotBlank)
                ?: manga.thumbnailUrl
            val readTime = doc.selectFirst(".articleReadTime")?.text()?.takeIf(String::isNotBlank)
            val fullDesc = listOfNotNull(description, readTime).joinToString("\n\n").ifBlank { null }

            return SMangaUpdate(
                manga = {
                    SManga(
                        url = COTM_KEY,
                        title = title,
                        description = fullDesc,
                        genres = listOf("Comic of the Month"),
                        status = SManga.Status.COMPLETED,
                        thumbnailUrl = thumbnail,
                    )
                },
                chapters = {
                    listOf(
                        SChapter(
                            url = COTM_KEY,
                            name = "Read Comic",
                            number = 1.0,
                        ),
                    )
                },
            )
        }

        val doc = client.get("$baseUrl/webcomic/${manga.url}/", Fetch.DOCUMENT).asJsoup()
        val title = doc.selectFirst("meta[property=og:title]")?.attr("content")
            ?.substringBefore(" - Amar Chitra Katha")
            ?.substringBefore(" | Amar Chitra Katha")
            ?.takeIf(String::isNotBlank)
            ?: manga.title
        val metaDescription = doc.selectFirst("meta[property=og:description]")?.attr("content")
            ?.takeIf(String::isNotBlank)
        val dateText = doc.select("main p").map { it.text() }
            .firstOrNull { it.startsWith("-") && it.length > 4 }
            ?.removePrefix("-")
            ?.trim()
        val description = listOfNotNull(
            metaDescription,
            dateText?.let { "Published: $it" },
        ).joinToString("\n\n").ifBlank { null }
        val thumbnail = doc.selectFirst("meta[property=og:image]")?.attr("content")
            ?.takeIf(String::isNotBlank)
            ?: manga.thumbnailUrl
        val published = doc.selectFirst("meta[property=article:published_time]")?.attr("content")
            ?.let { Instant.tryParse(it) } ?: 0L

        return SMangaUpdate(
            manga = {
                SManga(
                    url = manga.url,
                    title = title,
                    description = description,
                    genres = listOf("Webcomic"),
                    status = SManga.Status.COMPLETED,
                    thumbnailUrl = thumbnail,
                )
            },
            chapters = {
                listOf(
                    SChapter(
                        url = manga.url,
                        name = "Read Comic",
                        number = 1.0,
                        dateUpload = published,
                    ),
                )
            },
        )
    }

    override fun getMangaUrl(manga: SManga): String = if (manga.url == COTM_KEY) {
        "$baseUrl/mythology/"
    } else {
        "$baseUrl/webcomic/${manga.url}/"
    }

    override fun getChapterUrl(chapter: SChapter): String = if (chapter.url == COTM_KEY) {
        "$baseUrl/mythology/"
    } else {
        "$baseUrl/webcomic/${chapter.url}/"
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val pdfUrl = if (chapter.url == COTM_KEY) {
            fetchComicOfTheMonth()?.pdfUrl?.toHttpUrl()
                ?: throw IOException("No Comic of the Month PDF found.")
        } else {
            val html = client.get("$baseUrl/webcomic/${chapter.url}/", Fetch.DOCUMENT).body.string()
            PDF_REGEX.find(html)?.value?.toHttpUrl()
                ?: throw IOException("No PDF found for ${chapter.url}.")
        }
        return pdfReader.getPageList(pdfUrl)
    }

    private class ComicEntry(
        val key: String,
        val title: String,
        val coverUrl: String?,
        val lastmod: Long,
        val pdfUrl: String? = null,
    ) {
        fun toSManga() = SManga(
            url = key,
            title = title,
            thumbnailUrl = coverUrl,
        )
    }

    private companion object {
        const val COTM_KEY = "comic-of-the-month"
        val NO_STORE = CacheControl.Builder().noStore().build()
        val PDF_REGEX = Regex("""https://www\.amarchitrakatha\.com/wp-content/uploads/[^"'\s>#]+\.pdf""")
        val DFLIP_SOURCE_REGEX = Regex(""""source"\s*:\s*"([^"]+\.pdf)""")
    }
}
