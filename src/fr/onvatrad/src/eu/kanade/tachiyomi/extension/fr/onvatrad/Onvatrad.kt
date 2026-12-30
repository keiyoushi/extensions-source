package eu.kanade.tachiyomi.extension.fr.onvatrad

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.applicationContext
import keiyoushi.utils.cryptoJsDecrypt
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonString
import keiyoushi.zip.range
import keiyoushi.zip.zipDirectory
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ByteString.Companion.encodeUtf8
import okio.FileSystem
import okio.Path.Companion.toOkioPath
import okio.buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.io.File
import java.io.IOException
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.hours

@Source
abstract class Onvatrad : KeiSource() {

    private val pdfCache by lazy { File(applicationContext.cacheDir, "onvatrad_files") }

    private val pdfLock = Mutex()

    // No whole-call limit: a chapter file can be several MB (the read timeout still stops a stalled download)
    private val pdfClient by lazy { client.newBuilder().callTimeout(Duration.ZERO).build() }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor(::servePage).addInterceptor(ZipInterceptor())

    override suspend fun getPopularMangaList(page: Int) = list(page, "date", ALL_SECTIONS, null)

    override suspend fun getLatestMangaList(page: Int) = list(page, "modified", ALL_SECTIONS, null)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val section = filters.firstInstanceOrNull<SectionFilter>()?.category
        val status = filters.firstInstanceOrNull<StatusFilter>()?.category
        // categories is an OR list, so pair the two filters: the status sections (10/11) sit under Pornhwa (4),
        // never under the vertical mangas (13)
        val categories = when {
            status != null && section != "13" -> status
            section != null -> section
            else -> ALL_SECTIONS
        }
        return list(page, "date", categories, query.trim().ifBlank { null })
    }

    override fun getFilterList(data: JsonElement?) = FilterList(SectionFilter(), StatusFilter())

    private suspend fun list(page: Int, orderBy: String, categories: String, search: String?): MangasPage {
        val url = postsUrl {
            addQueryParameter("categories", categories)
            addQueryParameter("tags_exclude", EXCLUDED_TAGS.joinToString(","))
            addQueryParameter("per_page", PER_PAGE.toString())
            addQueryParameter("page", page.toString())
            addQueryParameter("orderby", orderBy)
            if (search != null) addQueryParameter("search", search)
        }
        val response = client.get(url, Fetch.XHR)
        val lastPage = response.headers["X-WP-TotalPages"]?.toIntOrNull() ?: page
        val mangas = response.parseAs<List<PostDto>>()
            .filter { it.isAllowed && it.isReadable() }
            .map { it.toSManga() }
        return MangasPage(mangas, hasNextPage = page < lastPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // getMangaUrl gives /?p=<id>, the site's own links end with the slug
        val id = url.queryParameter("p")
        val post = if (id != null) {
            fetchPost("include", id)
        } else {
            url.pathSegments.lastOrNull { it.isNotEmpty() }?.let { fetchPost("slug", it) }
        }
        return post?.takeIf { it.isAllowed && it.isReadable() }?.toSManga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val post = fetchPost("include", manga.url)
        // The same check guards a card opened by link or reopened from the library
        if (post == null || !post.isAllowed) return SMangaUpdate(manga, emptyList())

        val document = Jsoup.parseBodyFragment(post.content.rendered, baseUrl)
        val index = pipiUrl(document)?.let { loadIndex(it) }
        val details = post.toSManga().apply {
            description = MarkdownDescription.Builder().description(synopsis(document) ?: index?.synopsis).build()
            if (post.baseStatus == SManga.Status.UNKNOWN && FIN_MARKER.containsMatchIn(document.text())) {
                status = SManga.Status.COMPLETED
            }
        }
        // The source lists chapters oldest first
        val chapters = (index?.chapters ?: directChapters(document)).reversed()
        return SMangaUpdate(details, chapters)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/?p=${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String = READER_URL.newBuilder()
        .addQueryParameter("chapitre", chapter.url)
        .build().toString()

    private fun PostDto.isReadable(): Boolean {
        val document = Jsoup.parseBodyFragment(content.rendered, baseUrl)
        return pipiUrl(document) != null || directChapters(document).isNotEmpty()
    }

    private fun synopsis(document: Document): String? = document.select("p")
        .firstOrNull { it.text().contains("Synopsis", ignoreCase = true) }
        ?.text()?.substringAfter("Synopsis", "")?.trimStart(' ', ':', '-')?.trim()
        ?.takeIf { it.length > 10 }

    private class PipiIndex(val synopsis: String?, val chapters: List<SChapter>)

    private fun pipiUrl(document: Document): HttpUrl? = document.select("a[href]")
        .firstNotNullOfOrNull { anchor ->
            val url = anchor.attr("href").toHttpUrlOrNull() ?: return@firstNotNullOfOrNull null
            if (url.host == READER_HOST || url.host in SKIP_HOSTS) return@firstNotNullOfOrNull null
            val isPipi = anchor.text().contains("FICHIER .PIPI", ignoreCase = true) ||
                url.pathSegments.lastOrNull()?.endsWith(".pipi", ignoreCase = true) == true
            if (isPipi) rewrite(url) else null
        }

    // A few posts link their chapters to the reader instead of giving a list
    private fun directChapters(document: Document): List<SChapter> = document.select("a[href]")
        .mapNotNull { anchor ->
            val url = anchor.attr("href").toHttpUrlOrNull() ?: return@mapNotNull null
            if (url.host != READER_HOST) return@mapNotNull null
            val target = url.queryParameter("chapitre")?.toHttpUrlOrNull() ?: return@mapNotNull null
            if (target.pathSegments.lastOrNull()?.endsWith(".pipi", ignoreCase = true) == true) return@mapNotNull null
            val name = anchor.textOrNull() ?: return@mapNotNull null
            rewrite(target)?.let { SChapter(url = it.toString(), name = name) }
        }

    private suspend fun loadIndex(url: HttpUrl): PipiIndex? {
        val raw = client.get(url, Fetch.NONE).body.string().trim()
        val text = when {
            raw.startsWith(SALTED_PREFIX) -> raw.cryptoJsDecrypt(PASSPHRASE)
            SEPARATOR in raw -> raw
            else -> return null
        }
        if (SEPARATOR !in text) return null

        // Some files are CRLF; a trailing \r left on a url makes OkHttp reject it
        val lines = text.split(LINE_BREAK).map { it.trim() }.filter { it.isNotEmpty() }
        val synopsis = lines[0].split(SEPARATOR).getOrNull(1)?.trim()?.takeIf { it.isNotBlank() }
        val chapters = lines.drop(1).mapNotNull { line ->
            val parts = line.split(SEPARATOR)
            val fileUrl = parts.getOrNull(1)?.trim()?.toHttpUrlOrNull()?.let(::rewrite) ?: return@mapNotNull null
            val name = parts[0].trim().ifBlank { return@mapNotNull null }
            SChapter(url = fileUrl.toString(), name = name)
        }
        return PipiIndex(synopsis, chapters)
    }

    private fun rewrite(url: HttpUrl): HttpUrl? = when {
        url.host.endsWith("dropbox.com") -> url.newBuilder()
            .host("dl.dropboxusercontent.com")
            .setQueryParameter("dl", "1")
            .build()
        url.host == "drive.google.com" && url.pathSegments.firstOrNull() == "file" ->
            "https://drive.google.com/uc".toHttpUrl().newBuilder()
                .addQueryParameter("export", "download")
                .addQueryParameter("id", url.pathSegments.getOrNull(2) ?: return null)
                .build()
        else -> url
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val fileUrl = chapter.url.toHttpUrl()
        val magic = client.get(fileUrl, headers.newBuilder().set("Range", "bytes=0-3").build(), Fetch.NONE)
            .use { it.body.source().readByteString(4) }
        return when (magic) {
            PDF_MAGIC -> pdfPages(fileUrl)
            ZIP_MAGIC -> zipPages(fileUrl)
            // An error page came instead of the file
            else -> emptyList()
        }
    }

    private suspend fun pdfPages(fileUrl: HttpUrl): List<Page> {
        val file = downloadedFile(fileUrl)
        val pageCount = file.openPdf { it.pageCount }
        val ranges = jpegRanges(file, pageCount)
        return if (ranges != null) {
            // Every page is a single embedded JPEG: serve its bytes straight from the file, at native resolution
            ranges.mapIndexed { i, (offset, length) -> Page(i, url = fileUrl.withFragment("jpeg=$offset-$length")) }
        } else {
            List(pageCount) { Page(it, url = fileUrl.withFragment("pdf=$it")) }
        }
    }

    // Mihon keeps a chapter's page list, so the file may be gone when the chapter is opened again
    override suspend fun getImageUrl(page: Page): String {
        downloadedFile(page.url.toHttpUrl())
        return page.url
    }

    // Each image's location in the archive travels in the URL fragment, for ZipInterceptor to range-fetch
    private suspend fun zipPages(fileUrl: HttpUrl): List<Page> = client.zipDirectory(fileUrl.toString()).entries
        .filter { it.name.substringAfterLast('.').lowercase() in IMAGE_EXTENSIONS }
        .sortedBy { it.name }
        .mapIndexed { i, entry ->
            val image = ZipImage(entry.name, entry.localHeaderOffset, entry.compressedSize, entry.method, entry.localHeaderAllowance)
            Page(i, imageUrl = fileUrl.withFragment(ZIP_MODE + image.toJsonString()))
        }

    // Mihon resumes a stopped download with a Range of its own unless the request already has one
    override fun getImageRequest(page: Page): Request {
        val request = super.getImageRequest(page)
        val image = request.url.zipImage() ?: return request
        return request.newBuilder().range(image.dataRange()).build()
    }

    // Offset and length of each page's embedded JPEG, in page order (object order equals page order on this
    // site), for a plaintext classic-xref PDF; null for anything else, which PdfRenderer then handles
    private fun jpegRanges(file: File, pageCount: Int): List<Pair<Long, Int>>? = FileSystem.SYSTEM.openReadOnly(file.toOkioPath()).use { pdf ->
        val fileSize = pdf.size()

        // One byte per character, so positions in the text are positions in the file
        fun read(offset: Long, size: Long): String {
            if (offset < 0 || offset >= fileSize) return ""
            return pdf.source(offset).buffer().use {
                it.readString(minOf(size, fileSize - offset), Charsets.ISO_8859_1)
            }
        }

        val tableOffset = STARTXREF.find(read(maxOf(0L, fileSize - 1024), 1024L))?.groupValues?.get(1)?.toLong() ?: return null
        val table = read(tableOffset, fileSize)
        if (!table.startsWith("xref") || "/Encrypt" in table) return null
        XREF_ENTRY.findAll(table).mapNotNull { entry ->
            val offset = entry.groupValues[1].toLong()
            // An image object is its dictionary, then the JPEG, which starts with FF D8
            val header = read(offset, 1024L).substringBefore("endobj").substringBefore("\u00FF\u00D8", "")
            if ("/DCTDecode" !in header) return@mapNotNull null
            IMAGE_LENGTH.find(header)?.let { offset + header.length to it.groupValues[1].toInt() }
        }.toList().takeIf { it.size == pageCount }
    }

    private fun servePage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val fragment = request.url.fragment ?: return chain.proceed(request)
        val mode = PAGE_MODES.firstOrNull { fragment.startsWith(it) } ?: return chain.proceed(request)

        val file = cacheFileFor(request.url).takeIf { it.exists() }
            ?: throw IOException("Open the chapter again to download it")
        file.setLastModified(Clock.System.now().toEpochMilliseconds())

        val value = fragment.removePrefix(mode)
        val body = Buffer()
        when (mode) {
            "jpeg=" -> {
                val (offset, length) = value.split("-").map { it.toLong() }
                FileSystem.SYSTEM.openReadOnly(file.toOkioPath()).use { pdf ->
                    pdf.source(offset).use { body.write(it, length) }
                }
            }
            else -> renderPdfPage(file, value.toInt(), body)
        }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(body.asResponseBody())
            .build()
    }

    private fun renderPdfPage(file: File, index: Int, out: Buffer) {
        file.openPdf { renderer ->
            renderer.openPage(index).use { page ->
                val scale = minOf(MAX_SCALE, MAX_WIDTH / page.width)
                val bitmap = Bitmap.createBitmap((page.width * scale).toInt(), (page.height * scale).toInt(), Bitmap.Config.ARGB_8888)
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out.outputStream())
                bitmap.recycle()
            }
        }
    }

    private fun cacheFileFor(url: HttpUrl): File {
        val key = url.newBuilder().fragment(null).build().toString().encodeUtf8().md5().hex()
        return File(pdfCache, key)
    }

    private suspend fun downloadedFile(url: HttpUrl): File {
        val file = cacheFileFor(url)
        if (!file.exists()) {
            pdfLock.withLock { if (!file.exists()) download(url.newBuilder().fragment(null).build(), file) }
        }
        file.setLastModified(Clock.System.now().toEpochMilliseconds())
        return file
    }

    private suspend fun download(url: HttpUrl, file: File) {
        val expired = (Clock.System.now() - CACHE_LIFETIME).toEpochMilliseconds()
        pdfCache.listFiles()?.filter { it.lastModified() < expired }?.forEach { it.delete() }

        // The system can empty the app's cache at any time, folders included
        pdfCache.mkdirs()
        val part = File(pdfCache, "${file.name}.part")
        pdfClient.get(url, Fetch.NONE, NO_STORE).use { response ->
            part.outputStream().use { output -> response.body.byteStream().copyTo(output) }
        }
        part.renameTo(file)
    }

    private fun <T> File.openPdf(block: (PdfRenderer) -> T): T = ParcelFileDescriptor.open(this, ParcelFileDescriptor.MODE_READ_ONLY)
        .use { PdfRenderer(it).use(block) }

    private fun postsUrl(block: HttpUrl.Builder.() -> Unit): HttpUrl = "$baseUrl/wp-json/wp/v2/posts".toHttpUrl().newBuilder()
        .addQueryParameter("_embed", "1")
        .apply(block)
        .build()

    private suspend fun fetchPost(by: String, value: String): PostDto? = client.get(postsUrl { addQueryParameter(by, value) }, Fetch.XHR)
        .parseAs<List<PostDto>>()
        .firstOrNull()

    private fun HttpUrl.withFragment(fragment: String) = newBuilder().fragment(fragment).build().toString()

    private companion object {
        const val ALL_SECTIONS = "4,13"
        const val PER_PAGE = 24
        const val PASSPHRASE = "var i = 14226-11420334e10"
        const val SALTED_PREFIX = "U2FsdGVk"
        const val SEPARATOR = "%%%-%%%"
        const val READER_HOST = "lirecomic.top"
        const val MAX_WIDTH = 1500f
        const val MAX_SCALE = 2.5f

        val READER_URL = "https://lirecomic.top/".toHttpUrl()
        val PAGE_MODES = listOf("jpeg=", "pdf=")
        val SKIP_HOSTS = setOf("www.clictune.com", "clictune.com", "passemoi.link", "ouo.io", "shorty.cfd", "webtoons.space")
        val IMAGE_EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "gif")

        val CACHE_LIFETIME = 1.hours
        val NO_STORE = CacheControl.Builder().noStore().build()
        val PDF_MAGIC = "%PDF".encodeUtf8()
        val ZIP_MAGIC = "PK\u0003\u0004".encodeUtf8()

        val LINE_BREAK = Regex("""\r?\n""")
        val STARTXREF = Regex("""startxref\s+(\d+)""")
        val XREF_ENTRY = Regex("""(\d{10}) \d{5} n""")

        // Direct length only; a "123 0 R" reference points the stream elsewhere, so leave it to the renderer
        val IMAGE_LENGTH = Regex("""/Length\s+(\d+)\b(?!\s+\d+\s+R)""")
        val FIN_MARKER = Regex("""\(\s*fin\s*\)""", RegexOption.IGNORE_CASE)
    }
}
