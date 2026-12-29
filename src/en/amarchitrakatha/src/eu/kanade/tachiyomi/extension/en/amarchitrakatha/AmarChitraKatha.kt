package eu.kanade.tachiyomi.extension.en.amarchitrakatha

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import eu.kanade.tachiyomi.network.HttpException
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
import keiyoushi.utils.applicationContext
import keiyoushi.utils.asJsoup
import keiyoushi.utils.md5
import keiyoushi.utils.tryParse
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import java.io.File
import java.io.IOException
import kotlin.math.ceil
import kotlin.time.Clock
import kotlin.time.Duration.Companion.hours
import kotlin.time.Instant

@Source
abstract class AmarChitraKatha : KeiSource() {

    private val pdfCache by lazy {
        File(applicationContext.cacheDir, "source_$id/pdf").apply { mkdirs() }
    }
    private val pdfLock = Any()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)
        .addInterceptor(::renderPdfPage)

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
        val doc = client.get("$baseUrl/mythology/", headers, Fetch.DOCUMENT).asJsoup()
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
        val doc = client.get("$baseUrl/webcomic-sitemap.xml", headers, Fetch.XHR).asJsoup()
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
            val doc = client.get("$baseUrl/mythology/", headers, Fetch.DOCUMENT).asJsoup()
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

        val doc = client.get("$baseUrl/webcomic/${manga.url}/", headers, Fetch.DOCUMENT).asJsoup()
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
            val html = client.get("$baseUrl/webcomic/${chapter.url}/", headers, Fetch.DOCUMENT).body.string()
            PDF_REGEX.find(html)?.value?.toHttpUrl()
                ?: throw IOException("No PDF found for ${chapter.url}.")
        }

        val file = ensurePdfDownloaded(pdfUrl)
        val pages = mutableListOf<Page>()
        file.openPdf { renderer ->
            for (pageIdx in 0 until renderer.pageCount) {
                renderer.openPage(pageIdx).use { page ->
                    val ratio = page.height.toFloat() / page.width.coerceAtLeast(1)
                    if (ratio > TALL_PAGE_RATIO) {
                        val sliceHeight = (page.width * SLICE_ASPECT).toInt().coerceAtLeast(1)
                        val slices = ceil(page.height.toFloat() / sliceHeight).toInt()
                        for (s in 0 until slices) {
                            pages.add(Page(index = pages.size, imageUrl = "$pdfUrl#$pageIdx:$s/$slices"))
                        }
                    } else {
                        pages.add(Page(index = pages.size, imageUrl = "$pdfUrl#$pageIdx"))
                    }
                }
            }
        }
        return pages
    }

    private fun cachedPdf(url: HttpUrl): File = File(pdfCache, "${url.toString().md5().toHexString()}.pdf")

    private fun ensurePdfDownloaded(url: HttpUrl, chain: Interceptor.Chain? = null): File {
        val file = cachedPdf(url)
        if (!file.exists()) {
            synchronized(pdfLock) {
                if (!file.exists()) {
                    downloadPdf(url, file, chain)
                }
            }
        }
        file.setLastModified(Clock.System.now().toEpochMilliseconds())
        return file
    }

    private fun downloadPdf(url: HttpUrl, file: File, chain: Interceptor.Chain?) {
        val expired = (Clock.System.now() - PDF_LIFETIME).toEpochMilliseconds()
        pdfCache.listFiles()?.filter { it.lastModified() < expired }?.forEach(File::delete)

        val part = File(pdfCache, "${file.name}.part")
        val request = Request.Builder()
            .url(url)
            .headers(headers)
            .cacheControl(NO_STORE)
            .build()
        val response = if (chain != null) {
            chain.proceed(request)
        } else {
            client.newCall(request).execute()
        }
        response.use { resp ->
            if (!resp.isSuccessful) throw HttpException(resp.code)
            part.outputStream().use { output -> resp.body.byteStream().copyTo(output) }
        }
        part.renameTo(file)
    }

    private fun renderPdfPage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment ?: return chain.proceed(request)
        val isPdf = request.url.encodedPath.endsWith(".pdf", ignoreCase = true)
        if (!isPdf) return chain.proceed(request)

        val pagePart = fragment.substringBefore(":")
        val index = pagePart.toIntOrNull() ?: return chain.proceed(request)
        val slicePart = if (":" in fragment) fragment.substringAfter(":") else null
        val sliceIndex = slicePart?.substringBefore("/")?.toIntOrNull()
        val sliceCount = slicePart?.substringAfter("/")?.toIntOrNull()

        val pdfUrl = request.url.newBuilder().fragment(null).build()
        val pdf = ensurePdfDownloaded(pdfUrl, chain)
        val image = Buffer()
        pdf.openPdf { renderer ->
            renderer.openPage(index).use { page ->
                if (sliceIndex != null && sliceCount != null && sliceCount > 1) {
                    val scale = minOf(MAX_SCALE, MAX_WIDTH / page.width)
                    val outW = (page.width * scale).toInt().coerceAtLeast(1)
                    val sliceH = (page.width * SLICE_ASPECT).toInt().coerceAtLeast(1)
                    val startY = sliceIndex * sliceH
                    val endY = minOf(page.height, startY + sliceH)
                    val outH = ((endY - startY) * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    val matrix = Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(0f, -startY * scale)
                    }
                    page.render(bitmap, Rect(0, 0, outW, outH), matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, image.outputStream())
                    bitmap.recycle()
                } else {
                    val scale = minOf(MAX_SCALE, MAX_WIDTH / page.width)
                    val width = (page.width * scale).toInt().coerceAtLeast(1)
                    val height = (page.height * scale).toInt().coerceAtLeast(1)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, image.outputStream())
                    bitmap.recycle()
                }
            }
        }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(image.asResponseBody(JPEG, image.size))
            .build()
    }

    private fun <T> File.openPdf(block: (PdfRenderer) -> T): T = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use(block)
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
        const val MAX_WIDTH = 1500f
        const val MAX_SCALE = 2.5f
        const val TALL_PAGE_RATIO = 2.2f
        const val SLICE_ASPECT = 1.5f
        val PDF_LIFETIME = 1.hours
        val NO_STORE = CacheControl.Builder().noStore().build()
        val JPEG = "image/jpeg".toMediaType()
        val PDF_REGEX = Regex("""https://www\.amarchitrakatha\.com/wp-content/uploads/[^"'\s>#]+\.pdf""")
        val DFLIP_SOURCE_REGEX = Regex(""""source"\s*:\s*"([^"]+\.pdf)""")
    }
}
