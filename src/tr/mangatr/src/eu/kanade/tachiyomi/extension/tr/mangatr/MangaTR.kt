package eu.kanade.tachiyomi.extension.tr.mangatr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.TURNSTILE_AREA
import keiyoushi.utils.asJsoup
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.sha256
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.CacheControl
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

@Source
abstract class MangaTR : KeiSource() {

    override fun Headers.Builder.configureHeaders() = add("Accept-Language", "en-US,en;q=0.5")

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(::verifyChallengeInterceptor)
        addInterceptor(::canvasPageInterceptor)
        addInterceptor(DDoSGuardInterceptor(network.client))
        rateLimit(10) { it.host == IMAGE_HOST }
        rateLimit(2)
    }

    // The chapter list endpoint mislabels its response as Brotli; request an identity
    // encoding so the shared decompression interceptor doesn't choke on it.
    private val ajaxHeaders get() = headersBuilder()
        .set("X-Requested-With", "XMLHttpRequest")
        .add("Accept-Encoding", "identity")
        .build()

    @Volatile
    private var seed: Pair<String, Int>? = null

    // ============================== Popular ==============================

    // The site reads sort_type the other way round for views and last_update: ASC is most viewed / newest first
    override suspend fun getPopularManga(page: Int): MangasPage = getMangaList(page, "$baseUrl/manga-list-sayfala.html?sort=views&sort_type=ASC&page=$page&listType=pagination")

    // ============================== Latest ===============================

    override suspend fun getLatestUpdates(page: Int): MangasPage = getMangaList(page, "$baseUrl/manga-list-sayfala.html?sort=last_update&sort_type=ASC&page=$page&listType=pagination")

    // ============================== Search ===============================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = "$baseUrl/arama.html".toHttpUrl().newBuilder()
                .addQueryParameter("icerik", query)
                .addQueryParameter("page", page.toString())
                .build()
            val document = client.get(url, Fetch.DOCUMENT).asJsoup()
            val mangas = document.mangaCards("div.arama-card", ".arama-badge", "a.arama-card__title", "img.arama-card__cover")
            return MangasPage(mangas, document.hasNextPage(page))
        }

        val url = "$baseUrl/manga-list-sayfala.html".toHttpUrl().newBuilder()
            .addQueryParameter("page", page.toString())
            .addQueryParameter("listType", "pagination")

        filters.forEach { filter ->
            when (filter) {
                is SortFilter -> url.addQueryParameter("sort", filter.toUriPart())
                is SortDirectionFilter -> url.addQueryParameter("sort_type", filter.toUriPart())
                is GenreFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("tur", it) }
                is StatusFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("durum", it) }
                is TranslationStatusFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("ceviri", it) }
                is AgeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("yas", it) }
                is ContentTypeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }?.let { url.addQueryParameter("icerik", it) }
                else -> {}
            }
        }

        return getMangaList(page, url.build())
    }

    private suspend fun getMangaList(page: Int, url: HttpUrl): MangasPage {
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.mangaCards("div.media-card", ".media-card__badge", "a.media-card__title", "img.media-card__cover")
        return MangasPage(mangas, document.hasNextPage(page))
    }

    private suspend fun getMangaList(page: Int, url: String) = getMangaList(page, url.toHttpUrl())

    private fun Document.mangaCards(card: String, badge: String, title: String, cover: String): List<SManga> = select(card)
        .filterNot { it.selectFirst(badge)?.text()?.lowercase(Locale.ROOT)?.isExcludedType() == true }
        .mapNotNull { element ->
            // Skips the nameless placeholder series ("manga-.html") the site keeps for misfiled uploads
            val link = element.selectFirst(title)?.takeIf { it.text().isNotBlank() } ?: return@mapNotNull null
            SManga.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                this.title = link.text()
                thumbnail_url = element.selectFirst(cover)?.absUrl("src")
            }
        }

    private fun String.isExcludedType() = contains("novel") || contains("anime")

    private fun Document.hasNextPage(currentPage: Int) = select("a[href*=page=]").any {
        val pageNum = it.absUrl("href").toHttpUrlOrNull()?.queryParameter("page")?.toIntOrNull()
        pageNum != null && pageNum > currentPage
    }

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        SortFilter(),
        SortDirectionFilter(),
        GenreFilter(),
        StatusFilter(),
        TranslationStatusFilter(),
        AgeFilter(),
        ContentTypeFilter(),
    )

    // ============================== Details ==============================

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host && url.host != "www.${baseUrl.toHttpUrl().host}") return null
        val segment = url.pathSegments.singleOrNull() ?: return null
        // A chapter link (id-1-read-<slug>-chapter-2.html) leads to its series page
        val path = CHAPTER_URL_REGEX.matchEntire(segment)?.let { "manga-${it.groupValues[1]}.html" } ?: segment
        if (!path.startsWith("manga-") || !path.endsWith(".html")) return null

        val document = client.get("$baseUrl/$path", Fetch.DOCUMENT).asJsoup()
        return document.mangaDetails().apply {
            this.url = "/$path"
            initialized = true
        }
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(baseUrl + manga.url, Fetch.DOCUMENT).asJsoup()
        val details = if (fetchDetails) document.mangaDetails() else manga
        val chapterList = if (fetchChapters) getChapterList(document) else chapters
        return SMangaUpdate(details, chapterList)
    }

    private fun Document.mangaDetails(): SManga = SManga.create().apply {
        title = selectFirst("h1.bento-hero-title")!!.text()
        thumbnail_url = selectFirst(".poster-card__image")?.absUrl("src")

        val altNames = selectFirst("h1.bento-hero-title + div:not(.bento-hero-meta)")?.textOrNull()
        description = buildString {
            selectFirst("#manga-desc-content")?.wholeText()?.trim()?.let { append(it) }
            if (altNames != null) {
                if (isNotEmpty()) append("\n\n")
                append("Alternatif İsimler: ").append(altNames)
            }
        }

        author = infoRow("Yazar")
        artist = infoRow("Sanatçı")
        genre = select(".bento-hero-genres a").joinToString { it.text() }

        val statusText = infoRow("Durum")?.lowercase(Locale.ROOT)
        status = when {
            statusText == null -> SManga.UNKNOWN
            statusText.contains("devam") -> SManga.ONGOING
            statusText.contains("tamamlan") -> SManga.COMPLETED
            statusText.contains("bırak") || statusText.contains("iptal") -> SManga.CANCELLED
            statusText.contains("askı") -> SManga.ON_HIATUS
            else -> SManga.UNKNOWN
        }
    }

    private fun Document.infoRow(label: String): String? = selectFirst(".bento-info-row:has(.bento-info-label:contains($label)) .bento-info-value")?.textOrNull()

    // ============================= Chapters ==============================

    private suspend fun getChapterList(document: Document): List<SChapter> {
        val results = document.selectFirst("#results[data-manga]")
            ?: throw Exception("Bölüm listesi bulunamadı")
        val slug = results.attr("data-manga")
        val type = results.attr("data-tur")
        val seed = document.signatureSeed()
        val from = Fetch.XHR.from(document.location())

        val chapters = mutableListOf<SChapter>()
        val seen = HashSet<String>()
        var offset = 0
        while (true) {
            val timestamp = Clock.System.now().epochSeconds
            val form = FormBody.Builder()
                .add("manga", slug)
                .add("tur", type)
                .add("offset", offset.toString())
                .add("_t", timestamp.toString())
                .add("_sig", "${slug}_${seed}_$timestamp".sha256().toHexString())
                .build()
            val response = client.post("$baseUrl/cek/fetch_pages_manga.php", ajaxHeaders, from, form)
            // the chapter hrefs are relative, but this endpoint lives under /cek/
            val page = response.asJsoup().also { it.setBaseUri("$baseUrl/") }
            val elements = page.select("article.bento-ep-card")
            if (chapters.isEmpty() && elements.isEmpty() && page.selectFirst(".empty-state:contains(Türkçe basım)") != null) {
                throw Exception("Türkçe basımı olduğu için bu seri sitede yayımlanmıyor")
            }
            offset += elements.size
            val added = elements.map(::chapterFromElement).filter { seen.add(it.url) }
            chapters += added

            // Only the first response says whether more exist; later ones end with an empty page.
            // Stopping on a page with nothing new also guards against the offset being ignored.
            if (added.isEmpty() || page.selectFirst("#has-more-chapters")?.attr("value") == "0") break
        }

        return chapters
    }

    // The page's own script signs each chapter list request with the sum of two CSS custom
    // properties, as read through getComputedStyle; they live in the versioned site stylesheet.
    private suspend fun Document.signatureSeed(): Int {
        val cssUrl = selectFirst("link[rel=stylesheet][href*=mtr.min.css]")!!.absUrl("href")
        seed?.takeIf { it.first == cssUrl }?.let { return it.second }

        val css = client.get(cssUrl, Fetch.NONE).body.string()
        val values = SEED_REGEX.findAll(css).distinctBy { it.groupValues[1] }.toList()
        if (values.size != 2) throw Exception("Bölüm listesi imzası bulunamadı")
        return values.sumOf { it.groupValues[2].toInt() }.also { seed = cssUrl to it }
    }

    private fun chapterFromElement(element: Element): SChapter = SChapter.create().apply {
        val link = element.selectFirst("a.bento-ep-title-link")!!
        setUrlWithoutDomain(link.absUrl("href"))

        val number = link.selectFirst(".bento-ep-chapter-num")?.text()?.removeSuffix(".")
        val subtitle = element.selectFirst(".bento-ep-subtitle")?.textOrNull()
        name = listOfNotNull(number?.let { "Bölüm $it" }, subtitle).joinToString(" - ").ifEmpty { link.text() }
        chapter_number = number?.toFloatOrNull() ?: -1f
        date_upload = parseRelativeDate(element.selectFirst(".bento-ep-meta-time")?.text())
        // Green dropdown entries are the translation groups, purple ones the uploading member
        scanlator = element.select(".chapter-dropdown-content .dropdown-item-yesil")
            .map { it.text() }
            .ifEmpty { listOfNotNull(element.selectFirst(".chapter-dropdown-group-name")?.textOrNull()) }
            .distinct()
            .joinToString()
            .ifEmpty { null }
    }

    // =============================== Pages ===============================

    // The reader paints every page onto a canvas from a scrambled file on the image CDN (cut into pieces that are
    // swapped and flipped) and keeps the canvas from being read back. A WebView records the reader's own drawImage calls
    // (assets/canvas_hook.js), and the same draws are replayed here on the downloaded file. Pages get local URLs that
    // canvasPageInterceptor answers.
    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val key = chapter.url.hashCode().toUInt().toString(16)
        val reader = synchronized(readers) {
            readers[key]?.takeUnless { it.failed } ?: ChapterReader(key, baseUrl + chapter.url).also { readers[key] = it }
        }
        reader.start()

        val count = withTimeoutOrNull(COUNT_WAIT) { reader.count.await() } ?: 0
        if (count <= 0) {
            reader.failed = true
            reader.cancel()
            throw IOException(reader.error ?: NO_PAGES)
        }

        reader.pageCount = count
        return List(count) { index -> Page(index, imageUrl = "$baseUrl/$PAGE_PATH/$key/$index") }
    }

    private val readers = object : LinkedHashMap<String, ChapterReader>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ChapterReader>): Boolean = (size > MAX_READERS).also { if (it) eldest.value.cancel() }
    }

    private val pageScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    // One chapter's WebView at a time
    private val webViewLock = Mutex()

    // A webtoon page (800x15000) is ~50 MB decoded, so a tall page takes every permit
    private val compositeLimiter = Semaphore(MAX_COMPOSITES, true)

    private val canvasHookJs by lazy { asset("canvas_hook.js") }
    private val extractPagesJs by lazy { asset("extract_pages.js") }

    private fun asset(name: String) = javaClass.getResource("/assets/$name")!!.readText()

    private inner class ChapterReader(val key: String, val url: String) {
        val count = CompletableDeferred<Int>()
        val layouts = ConcurrentHashMap<Int, ReaderPage>()

        @Volatile var pageCount = 0

        @Volatile var failed = false

        @Volatile var error: String? = null

        private val waiters = ConcurrentHashMap<Int, CompletableDeferred<ReaderPage>>()
        private val renders = ConcurrentHashMap<Int, CompletableDeferred<ByteArray>>()
        private var job: Job? = null
        private var freshScrapes = 0

        val scraping get() = job?.isActive == true

        /** Starts collecting page layouts unless that is running or done; [fresh] counts toward [MAX_SCRAPES]. */
        @Synchronized
        fun start(fresh: Boolean = false): Boolean {
            if (scraping) return true
            if (pageCount > 0 && layouts.size >= pageCount) return false
            if (fresh) {
                if (freshScrapes >= MAX_SCRAPES) return false
                freshScrapes++
            } else {
                freshScrapes = 0
            }
            job = pageScope.launch { scrape(this@ChapterReader) }
            return true
        }

        fun cancel() = job?.cancel()

        fun fail(message: String) {
            error = message
            count.complete(0)
        }

        /** The lowest page a request is waiting for, so the WebView goes there first; -1 for none. */
        fun priority(): Int = waiters.keys.filter { !layouts.containsKey(it) }.minOrNull() ?: -1

        fun addLayout(page: ReaderPage) {
            if (layouts.putIfAbsent(page.index, page) != null) return
            waiters.remove(page.index)?.complete(page)
            render(page.index)
        }

        suspend fun awaitLayout(index: Int, timeout: Duration): ReaderPage? {
            layouts[index]?.let { return it }
            val waiter = waiters.computeIfAbsent(index) { CompletableDeferred() }
            layouts[index]?.let { waiter.complete(it) }
            return withTimeoutOrNull(timeout) { waiter.await() }
        }

        // Rendering starts as soon as a layout is known, so most pages are ready before they are requested
        private fun render(index: Int): CompletableDeferred<ByteArray> = renders.computeIfAbsent(index) {
            CompletableDeferred<ByteArray>().also { result -> pageScope.launch { renderPage(layouts.getValue(index), result) } }
        }

        suspend fun pageImage(index: Int): ByteArray {
            val layout = awaitLayout(index, if (scraping) PAGE_WAIT else Duration.ZERO)
                ?: if (start(fresh = true)) awaitLayout(index, PAGE_WAIT) else null
            layout ?: throw IOException(PAGE_FAILED)
            val render = render(index)
            return try {
                render.await()
            } finally {
                // The app keeps its own copy; a failed page is rendered again on the next request
                renders.remove(index, render)
            }
        }
    }

    private suspend fun scrape(reader: ChapterReader) {
        try {
            webViewLock.withLock {
                runWebView<Unit>(timeout = SCRAPE_TIMEOUT) {
                    injectAtDocumentStart(canvasHookJs, setOf(baseUrl))
                    var busy = false
                    var have = -1
                    var lastProgress = TimeSource.Monotonic.markNow()
                    var reloads = 0
                    var shown = false
                    poll(POLL_INTERVAL) {
                        if (busy) return@poll
                        busy = true
                        val known = reader.layouts.keys.joinToString(",")
                        evaluateJs("window.__mtrPriority=${reader.priority()};window.__mtrKnown=[$known];$extractPagesJs") { json ->
                            busy = false
                            val result = runCatching { json.parseAs<String>().parseAs<ScrapeResult>() }.getOrNull() ?: return@evaluateJs
                            if (result.login) {
                                reader.fail(LOGIN_REQUIRED)
                                return@evaluateJs resolve(Unit)
                            }
                            if (result.count > 0) reader.count.complete(result.count)
                            result.pages.forEach(reader::addLayout)
                            if (result.count > 0 && reader.layouts.size >= result.count) return@evaluateJs resolve(Unit)

                            if (result.count <= 0 || reader.layouts.size != have) {
                                if (shown && reader.layouts.size != have) {
                                    hideFromUser()
                                    shown = false
                                }
                                have = reader.layouts.size
                                lastProgress = TimeSource.Monotonic.markNow()
                                return@evaluateJs
                            }
                            if (lastProgress.elapsedNow() < STALL_TIMEOUT) return@evaluateJs
                            // Later batches need a Turnstile token. Most pass by themselves; when one doesn't and a
                            // reader is waiting, show the widget, else reload: a fresh load gets new batches.
                            when {
                                result.turnstile && !shown && reader.priority() >= 0 && showToUser(TURNSTILE_AREA) -> {
                                    shown = true
                                    lastProgress = TimeSource.Monotonic.markNow() + TURNSTILE_WAIT
                                }
                                reloads < MAX_RELOADS -> {
                                    reloads++
                                    lastProgress = TimeSource.Monotonic.markNow() + RELOAD_GRACE
                                    val separator = if ('?' in reader.url) "&" else "?"
                                    evaluateJs("location.replace(${JsonPrimitive("${reader.url}${separator}_r=$reloads")})")
                                }
                                // The missing pages get a fresh scrape when they are requested
                                else -> resolve(Unit)
                            }
                        }
                    }
                    loadUrl(reader.url)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // A timeout or a dead render process; the pages still missing get a fresh scrape when requested
        } finally {
            if (!reader.count.isCompleted) reader.fail(NO_PAGES)
        }
    }

    private suspend fun renderPage(page: ReaderPage, result: CompletableDeferred<ByteArray>) {
        try {
            val bytes = when (val download = downloadImage(page.url)) {
                is Download.Ok -> download.bytes
                Download.Broken -> {
                    result.complete(brokenPageImage)
                    return
                }
                Download.Failed -> throw IOException(PAGE_FAILED)
            }
            if (page.ops.isEmpty()) {
                result.complete(bytes)
                return
            }
            val permits = if (page.isTall) MAX_COMPOSITES else 1
            runInterruptible(Dispatchers.IO) {
                compositeLimiter.acquire(permits)
                try {
                    val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: throw IOException(PAGE_FAILED)
                    val bitmap = replay(page, source).also { source.recycle() }
                    try {
                        // JPEG rather than WebP: several times faster to encode, so pages show sooner
                        result.complete(ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it) }.toByteArray())
                    } finally {
                        bitmap.recycle()
                    }
                } finally {
                    compositeLimiter.release(permits)
                }
            }
        } catch (e: Exception) {
            result.completeExceptionally(e as? IOException ?: IOException(PAGE_FAILED, e))
        }
    }

    private fun replay(page: ReaderPage, source: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(page.width, page.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        canvas.drawColor(Color.WHITE)
        val paint = Paint(Paint.FILTER_BITMAP_FLAG)
        // Source rects are in the browser's decoded pixels
        val scaleX = if (page.srcWidth > 0) source.width.toFloat() / page.srcWidth else 1f
        val scaleY = if (page.srcHeight > 0) source.height.toFloat() / page.srcHeight else 1f
        for (op in page.ops) {
            if (op.size < 14) continue
            val (sx, sy, sw, sh) = op
            // The canvas transform (a, b, c, d, e, f) maps x to a*x + c*y + e and y to b*x + d*y + f
            val matrix = Matrix().apply { setValues(floatArrayOf(op[8], op[10], op[12], op[9], op[11], op[13], 0f, 0f, 1f)) }
            canvas.save()
            canvas.concat(matrix)
            canvas.drawBitmap(
                source,
                Rect((sx * scaleX).roundToInt(), (sy * scaleY).roundToInt(), ((sx + sw) * scaleX).roundToInt(), ((sy + sh) * scaleY).roundToInt()),
                RectF(op[4], op[5], op[4] + op[6], op[5] + op[7]),
                paint,
            )
            canvas.restore()
        }
        return output
    }

    // Some files are stored broken on the CDN (a 404 or an empty 200). Those get a notice page so a download can
    // finish; anything else (a timeout, a 5xx) fails the request so the app retries it.
    private suspend fun downloadImage(url: String): Download {
        var broken = 0
        repeat(IMAGE_ATTEMPTS) { attempt ->
            val cacheControl = if (attempt == 0) CacheControl.Builder().build() else CacheControl.FORCE_NETWORK
            try {
                client.get(url, imageHeaders, Fetch.IMAGE.from("$baseUrl/"), cacheControl, ensureSuccess = false).use { response ->
                    when {
                        response.code == 404 -> broken++
                        response.isSuccessful -> response.body.bytes().let { if (it.isEmpty()) broken++ else return Download.Ok(it) }
                    }
                }
            } catch (_: IOException) {}
            if (attempt < IMAGE_ATTEMPTS - 1) delay(500L * (attempt + 1))
        }
        return if (broken == IMAGE_ATTEMPTS) Download.Broken else Download.Failed
    }

    private val imageHeaders by lazy { headersBuilder().set("Referer", "$baseUrl/").build() }

    private fun canvasPageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val segments = request.url.pathSegments
        if (segments.size != 3 || segments[0] != PAGE_PATH) return chain.proceed(request)

        val reader = synchronized(readers) { readers[segments[1]] } ?: throw IOException(PAGE_FAILED)
        val image = runBlocking { reader.pageImage(segments[2].toInt()) }
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .body(image.toResponseBody(imageType(image).toMediaType()))
            .build()
    }

    private fun imageType(bytes: ByteArray) = when {
        bytes.size > 12 && bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() -> "image/webp"
        bytes.size > 4 && bytes[1] == 'P'.code.toByte() && bytes[2] == 'N'.code.toByte() -> "image/png"
        else -> "image/jpeg"
    }

    private val brokenPageImage: ByteArray by lazy {
        val bitmap = Bitmap.createBitmap(800, 1130, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.DKGRAY
            textAlign = Paint.Align.CENTER
            textSize = 40f
        }
        Canvas(bitmap).apply {
            drawColor(Color.WHITE)
            drawText("Bu sayfa kaynak sitede bozuk", 400f, 535f, paint)
            drawText("ve yüklenemiyor.", 400f, 595f, paint)
        }
        ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray().also { bitmap.recycle() }
    }

    @Serializable
    private class ScrapeResult(
        val count: Int = 0,
        val login: Boolean = false,
        val turnstile: Boolean = false,
        val pages: List<ReaderPage> = emptyList(),
    )

    /** One page as the reader drew it; [ops] are its drawImage calls, each [sx, sy, sw, sh, dx, dy, dw, dh, a, b, c, d, e, f]. */
    @Serializable
    private class ReaderPage(
        val index: Int,
        val width: Int,
        val height: Int,
        val url: String,
        val ops: List<List<Float>> = emptyList(),
        val srcWidth: Int = 0,
        val srcHeight: Int = 0,
    ) {
        val isTall get() = width > 0 && height > width * TALL_RATIO
    }

    private sealed interface Download {
        class Ok(val bytes: ByteArray) : Download
        data object Broken : Download
        data object Failed : Download
    }

    // ============================= Utilities =============================

    private fun verifyChallengeInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val response = chain.proceed(request)

        if (response.code == 200 && response.header("Content-Type")?.contains("text/html") == true) {
            val bodyString = response.peekBody(2048).string()

            if (bodyString.contains("/cek/verify.php")) {
                val challenge = CHALLENGE_REGEX.find(bodyString)?.groupValues?.get(1)
                if (challenge != null) {
                    response.close()
                    val verifyUrl = request.url.newBuilder().encodedPath("/cek/verify.php").build()
                    val verifyRequest = request.newBuilder()
                        .url(verifyUrl)
                        .post(ChallengeRequestDto(challenge).toJsonRequestBody())
                        .header("Accept", "application/json")
                        .header("Referer", request.url.toString())
                        .header("X-Requested-With", "XMLHttpRequest")
                        .fetch(Fetch.XHR)
                        .build()

                    network.client.newCall(verifyRequest).execute().close()
                    return chain.proceed(request)
                }
            }
        }
        return response
    }

    // Ages are shown compactly ("6y", "3a", "2h"); older markup spelled them out ("3 gün önce")
    private fun parseRelativeDate(dateString: String?): Long {
        val match = dateString?.lowercase(TURKISH)?.let(RELATIVE_DATE_REGEX::find) ?: return 0L
        val number = match.groupValues[1].toLong()
        val unitText = match.groupValues[2]
        val unit = when {
            unitText.startsWith("sn") || unitText.startsWith("san") -> ChronoUnit.SECONDS
            unitText == "d" || unitText.startsWith("dk") || unitText.startsWith("dak") -> ChronoUnit.MINUTES
            unitText == "s" || unitText.startsWith("sa") -> ChronoUnit.HOURS
            unitText.startsWith("g") -> ChronoUnit.DAYS
            unitText.startsWith("h") -> ChronoUnit.WEEKS
            unitText.startsWith("a") -> ChronoUnit.MONTHS
            unitText.startsWith("y") -> ChronoUnit.YEARS
            else -> return 0L
        }
        return ZonedDateTime.now().minus(number, unit).toInstant().toEpochMilli()
    }

    companion object {
        private val TURKISH = Locale.forLanguageTag("tr")
        private val RELATIVE_DATE_REGEX = Regex("""(\d+)\s*([a-zçğıöşü]+)""")
        private val CHALLENGE_REGEX = Regex("""challenge:\s*"([^"]+)"""")
        private val CHAPTER_URL_REGEX = Regex("""id-\d+-read-(.+)-chapter-[^/]+\.html""")
        private const val LOGIN_REQUIRED = "Bu bölümü okuyabilmek için WebView üzerinden üye girişi yapmanız gerekmektedir."
        private val SEED_REGEX = Regex("""--mdx-(white|black)\s*:\s*(-?\d+)""")
        private const val IMAGE_HOST = "image.mngtr.site"
        private const val IMAGE_ATTEMPTS = 3
        private const val NO_PAGES = "Sayfalar bulunamadı; site okuyucusunu değiştirmiş olabilir."
        private const val PAGE_FAILED = "Sayfa yüklenemedi; sitede geçici bir sorun ya da doğrulama olabilir. Bölümü WebView'da açıp tekrar deneyin."
        private const val PAGE_PATH = "mtr-page"
        private const val MAX_READERS = 3
        private const val MAX_SCRAPES = 2
        private const val MAX_RELOADS = 10
        private const val MAX_COMPOSITES = 3
        private const val TALL_RATIO = 3
        private const val JPEG_QUALITY = 85
        private val POLL_INTERVAL = 250.milliseconds
        private val SCRAPE_TIMEOUT = 60.seconds
        private val STALL_TIMEOUT = 5.seconds
        private val RELOAD_GRACE = 3.seconds
        private val TURNSTILE_WAIT = 60.seconds
        private val COUNT_WAIT = 2.minutes
        private val PAGE_WAIT = 45.seconds
    }
}
