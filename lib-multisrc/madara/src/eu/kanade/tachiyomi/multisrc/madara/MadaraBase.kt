package eu.kanade.tachiyomi.multisrc.madara

import android.util.Base64
import android.webkit.WebResourceResponse
import eu.kanade.tachiyomi.network.HttpException
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.WebViewTimeoutException
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.parseAs
import keiyoushi.utils.runWebView
import keiyoushi.utils.toMarkdown
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.ByteArrayInputStream
import java.io.IOException
import java.security.MessageDigest
import java.time.Instant
import java.time.LocalDate
import java.time.MonthDay
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.cancellation.CancellationException

abstract class MadaraBase : KeiSource() {

    protected open val supportsPostId = true

    enum class ChapterMode {
        MangaPage,
        AdminAjax,
        AdminAjaxGetChapters,
        MangaAjax,
        MangaAjaxPaginated,
        MangaAjaxQuery,
    }

    protected open val chapterMode get() = ChapterMode.MangaPage
    protected open val mangaSubString get() = "manga"

    // Series pages and archives under the path the home page links to, chapters under mangaSubString
    protected open val archivePathFromHome get() = false

    protected open val genreDirectory get() = "manga-genre"
    protected open val filterNonMangaItems get() = true
    protected open val sendViewCount get() = true

    protected val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "ar", "pt-BR", "es", "tr", "uk"),
        classLoader = this::class.java.classLoader!!,
    )

    protected open val statusFilterOptions = listOf(
        intl["status_filter_completed"] to "end",
        intl["status_filter_ongoing"] to "on-going",
        intl["status_filter_canceled"] to "canceled",
        intl["status_filter_on_hold"] to "on-hold",
        intl["status_filter_upcoming"] to "upcoming",
    )

    protected open val orderByFilterOptions = listOf(
        intl["order_by_filter_relevance"] to "",
        intl["order_by_filter_latest"] to "latest",
        intl["order_by_filter_az"] to "alphabet",
        intl["order_by_filter_rating"] to "rating",
        intl["order_by_filter_trending"] to "trending",
        intl["order_by_filter_views"] to "views",
        intl["order_by_filter_new"] to "new-manga",
    )

    protected open val genreConditionFilterOptions = listOf(
        intl["genre_condition_filter_or"] to "",
        intl["genre_condition_filter_and"] to "1",
    )

    protected open val adultFilterOptions = listOf(
        intl["adult_content_filter_all"] to "",
        intl["adult_content_filter_none"] to "0",
        intl["adult_content_filter_only"] to "1",
    )

    protected val xhrHeaders: Headers
        get() = headersBuilder().set("X-Requested-With", "XMLHttpRequest").build()

    override val altTitlesHeading get() = intl["alt_names_heading"].removeSuffix(":")
    override val supportsFilterFetching get() = true
    override val supportsRelatedMangas get() = true

    protected open fun archiveSelector() = "div.page-item-detail, .manga__item, .c-tabs-item__content"
    protected open fun searchCardSelector() = ".c-tabs-item__content"
    protected open val archiveUrlSelector = ".post-title a"

    // Details titles ending in the series type, "Title >> MANHWA"
    protected open val titleHasTypeSuffix = false
    protected open val mangaDetailsSelectorTitle = "div.post-title h3, div.post-title h1, #manga-title > h1"
    protected open val mangaDetailsSelectorAuthor = "div.author-content > a, div.manga-authors > a"
    protected open val mangaDetailsSelectorArtist = "div.artist-content > a"
    protected open val mangaDetailsSelectorStatus = "div.summary-content, div.summary-heading:contains(Status) + div"
    protected open val mangaDetailsSelectorDescription = "div.description-summary div.summary__content, div.summary_content div.post-content_item > h5 + div, div.summary_content div.manga-excerpt"
    protected open val mangaDetailsSelectorThumbnail = "div.summary_image img"
    protected open val mangaDetailsSelectorGenre = "div.genres-content a"
    protected open val mangaDetailsSelectorTag = "div.tags-content a"
    protected open val seriesTypeSelector = ".post-content_item:contains(Type) .summary-content"
    protected open val altNameSelector = ".post-content_item:contains(Alt) .summary-content"
    protected open val updatingRegex = Regex("Updating|Atualizando", RegexOption.IGNORE_CASE)
    protected open fun chapterListSelector() = "li.wp-manga-chapter"
    protected open val chapterNameSelector: String? = null
    protected open val chapterUrlSelector = "a"
    protected open val chapterDateSelector = "span.chapter-release-date"
    protected open val pageListParseSelector = "div.page-break, li.blocks-gallery-item, .reading-content .text-left:not(:has(.blocks-gallery-item))"
    protected open val filterGenresSelector = "div.genres"

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get("$baseUrl${archivePath()}", Fetch.DOCUMENT).asJsoup()
        return document.select(filterGenresSelector).select("a[href*='/$genreDirectory/']").mapNotNull { element ->
            val href = element.attr("abs:href").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val path = href.toHttpUrl().encodedPath
            val name = element.text().takeIf(String::isNotBlank) ?: return@mapNotNull null
            val slug = path.trimEnd('/').substringAfterLast('/').takeIf(String::isNotEmpty) ?: return@mapNotNull null
            GenreRoute(name, slug, path)
        }.distinctBy(GenreRoute::slug).toGenreJson()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val page = client.get(url, Fetch.DOCUMENT).asJsoup()
        // A chapter page carries the post id of its series
        val document = if (page.body().hasClass("reading-manga")) {
            val seriesId = page.mangaId() ?: return null
            client.get(postUrl(seriesId), Fetch.DOCUMENT.from(page.location())).asJsoup()
        } else {
            page
        }
        // Other pages, like the home page or a genre, have no series title
        if (document.selectFirst(mangaDetailsSelectorTitle)?.ownText().isNullOrBlank()) return null
        val id = if (supportsPostId) {
            document.mangaId() ?: return null
        } else {
            ""
        }
        return parseDetails(document, id, preserveUrl = null).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = memoPath(manga)
        ?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        ?: manga.url.takeIf { !it.all(Char::isDigit) }?.let { baseUrl.toHttpUrl().resolve(it)?.toString() }
        ?: postUrl(mangaId(manga) ?: manga.url).toString()

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val id = if (supportsPostId) mangaId(manga) else ""
        val path = memoPath(manga)
        val endpointCanUseMemo = chapterMode != ChapterMode.MangaPage && id != null && path != null
        val document = if (fetchChapters && !endpointCanUseMemo) getDetailsDocument(manga) else null

        fun postId(document: Document) = id ?: document.mangaId() ?: error("Missing Madara post ID")

        return SMangaUpdate(
            manga = details@{
                val detailsDocument = document ?: if (fetchDetails) getDetailsDocument(manga) else return@details manga
                parseDetails(detailsDocument, postId(detailsDocument), manga.url)
            },
            chapters = {
                if (!fetchChapters) {
                    chapters
                } else if (document != null) {
                    fetchChapters(document.location().toHttpUrl().encodedPath, postId(document), document)
                } else {
                    fetchChapters(path!!, id!!)
                }
            },
        )
    }

    private suspend fun getDetailsDocument(manga: SManga): Document = getDetailsResponse(manga).asJsoup().also(::enqueueViewCount)

    private suspend fun getDetailsResponse(manga: SManga): Response {
        var id = mangaId(manga)
        val path = memoPath(manga) ?: manga.url.takeIf { !it.all(Char::isDigit) }
        if (path != null) {
            val requestedUrl = baseUrl.toHttpUrl().resolve(path) ?: error("Invalid manga path")
            val response = client.get(requestedUrl, Fetch.DOCUMENT, ensureSuccess = false)
            if (
                response.isSuccessful &&
                (response.request.url == requestedUrl || !supportsPostId)
            ) {
                return response
            }
            val redirectedId = response.use { fallback ->
                if (id == null) fallback.asJsoup().mangaId() else null
            }
            id = id ?: redirectedId
        }
        return client.get(postUrl(id ?: error("Missing Madara post ID from redirection")), Fetch.DOCUMENT)
    }

    protected open fun parseDetails(document: Document, id: String, preserveUrl: String?): SManga {
        val mangaPath = document.location().toHttpUrl().encodedPath
        val title = document.selectFirst(mangaDetailsSelectorTitle)!!.ownText()
            .let { if (titleHasTypeSuffix) it.replace(TYPE_SUFFIX_REGEX, "") else it }
        val alternative = document.selectFirst(altNameSelector)?.ownText()?.takeIf { it != title && !isUpdating(it) }
        val genres = document.select(mangaDetailsSelectorGenre).mapNotNull { element ->
            val href = element.attr("abs:href").takeIf(String::isNotBlank) ?: return@mapNotNull null
            val path = href.toHttpUrl().encodedPath
            val slug = path.trimEnd('/').substringAfterLast('/').takeIf(String::isNotEmpty) ?: return@mapNotNull null
            GenreRoute(element.text(), slug, path)
        }
        val type = document.selectFirst(seriesTypeSelector)?.text()?.takeIf(String::isNotEmpty)
        return SManga(
            url = if (supportsPostId) preserveUrl?.takeIf { !it.all(Char::isDigit) } ?: id else mangaPath,
            title = title,
            author = document.select(mangaDetailsSelectorAuthor).eachText().filterNot(::isUpdating).joinToString().ifBlank { null },
            artist = document.select(mangaDetailsSelectorArtist).eachText().filterNot(::isUpdating).joinToString().ifBlank { null },
            description = MarkdownDescription.Builder()
                .apply { descriptionParagraphs(document).forEach(::markdown) }
                .build(),
            altTitles = listOfNotNull(alternative),
            thumbnailUrl = document.selectFirst(mangaDetailsSelectorThumbnail)?.let { processThumbnail(imageFromElement(it)) },
            status = document.select(mangaDetailsSelectorStatus).lastOrNull()?.text()?.toStatus() ?: SManga.Status.UNKNOWN,
            genres = buildList {
                addAll(genres.map(GenreRoute::name))
                addAll(document.select(mangaDetailsSelectorTag).eachText())
                type?.let(::add)
            }.distinctBy(String::lowercase),
            originalLanguage = when (type?.lowercase()) {
                "manga", "mangá", "มังงะ", "مانجا", "مانغا" -> "ja"
                "manhwa", "มังฮวา", "مانهوا" -> "ko"
                "manhua", "มังฮัว", "مانها" -> "zh"
                else -> null
            },
            memo = mangaMemo(
                path = mangaPath,
                genres = genres,
                legacyId = id.takeIf { preserveUrl?.all(Char::isDigit) == false },
            ),
        )
    }

    /** The synopsis as Markdown paragraphs: the description's `p` elements, or the whole element without any */
    protected open fun descriptionParagraphs(document: Document): List<String> {
        val element = document.selectFirst(mangaDetailsSelectorDescription) ?: return emptyList()
        return element.select("p").ifEmpty { listOf(element) }.map { it.toMarkdown() }
    }

    protected open suspend fun fetchChapters(mangaPath: String, id: String, mangaPage: Document? = null): List<SChapter> = when (chapterMode) {
        ChapterMode.MangaPage -> fetchMangaPageChapters(mangaPath, mangaPage)
        ChapterMode.AdminAjax -> fetchAdminAjaxChapters(mangaPath, id)
        ChapterMode.AdminAjaxGetChapters -> fetchAdminAjaxGetChapters(mangaPath, id)
        ChapterMode.MangaAjax -> fetchMangaAjaxChapters(mangaPath)
        ChapterMode.MangaAjaxPaginated -> fetchPaginatedChapters(mangaPath)
        ChapterMode.MangaAjaxQuery -> fetchQueryChapters(mangaPath)
    }

    private fun fetchMangaPageChapters(mangaPath: String, mangaPage: Document?): List<SChapter> = parseChapterList(mangaPage ?: error("Manga page is required for this chapter mode"), mangaPath)

    private suspend fun fetchAdminAjaxChapters(mangaPath: String, id: String): List<SChapter> {
        val body = FormBody.Builder().add("action", "manga_get_chapters").add("manga", id).build()
        return parseChapterList(client.post("$baseUrl/wp-admin/admin-ajax.php", xhrHeaders, Fetch.XHR.from(mangaPath), body).asJsoup(), mangaPath)
    }

    private suspend fun fetchAdminAjaxGetChapters(mangaPath: String, id: String): List<SChapter> {
        val body = FormBody.Builder()
            .add("action", "wp-manga-get-chapters")
            .add("manga_id", id)
            .add("offset", "0")
            .build()
        val data = client.post("$baseUrl/wp-admin/admin-ajax.php", xhrHeaders, Fetch.XHR.from(mangaPath), body)
            .parseAs<GetChaptersResponse>()
            .data
        return parseChapterList((data.html ?: throw Exception(data.message)).asJsoup(baseUrl), mangaPath)
    }

    private suspend fun fetchMangaAjaxChapters(mangaPath: String): List<SChapter> = parseChapterList(client.post(chapterAjaxUrl(mangaPath), xhrHeaders, Fetch.XHR.from(mangaPath), FormBody.Builder().build()).asJsoup(), mangaPath)

    protected open val chapterAjaxPaginatedParam = "t"

    private suspend fun fetchPaginatedChapters(mangaPath: String): List<SChapter> {
        val result = mutableListOf<SChapter>()
        var lastUrl: String? = null
        var page = 1
        while (true) {
            val response = client.post(
                "${chapterAjaxUrl(mangaPath)}?$chapterAjaxPaginatedParam=$page",
                xhrHeaders,
                Fetch.XHR.from(mangaPath),
                FormBody.Builder().build(),
                ensureSuccess = false,
            )
            if (response.code == 404) {
                response.close()
                return result
            }
            if (!response.isSuccessful) {
                val code = response.code
                response.close()
                throw HttpException(code)
            }
            val chapters = parseChapterList(response.asJsoup(), mangaPath)
            if (chapters.isEmpty() || chapters.last().url == lastUrl) break
            result += chapters
            lastUrl = chapters.last().url
            page++
        }
        return result
    }

    private suspend fun fetchQueryChapters(mangaPath: String): List<SChapter> {
        val slug = mangaPath.trimEnd('/').substringAfterLast('/')
        val body = FormBody.Builder()
            .add("manga-core", slug)
            .add("manga_ajax", "1")
            .add("maction", "get_chapters")
            .build()
        return parseChapterList(client.post("$baseUrl/index.php", xhrHeaders, Fetch.XHR.from(mangaPath), body).asJsoup(), mangaPath)
    }

    private fun chapterAjaxUrl(mangaPath: String) = "$baseUrl${mangaPath.trimEnd('/')}/ajax/chapters/"

    protected open fun Element.postId() = selectFirst("[data-post-id]")?.attr("data-post-id")

    protected open fun parseArchive(document: Document): List<SManga> = document.select(archiveSelector()).mapNotNull { element ->
        val id = if (!supportsPostId) {
            ""
        } else {
            element.attr("data-post-id").takeIf(String::isNotBlank)
                ?: element.postId()?.takeIf(String::isNotBlank)
                ?: return@mapNotNull null
        }
        archiveManga(element, id)
    }

    protected open fun archiveManga(element: Element, id: String): SManga? {
        val link = element.selectFirst(archiveUrlSelector) ?: return null
        val href = link.attr("abs:href").takeIf(String::isNotBlank) ?: return null
        val mangaPath = href.toHttpUrl().encodedPath
        return SManga(
            url = id.takeIf { it.isNotEmpty() && supportsPostId } ?: mangaPath,
            title = archiveTitle(element, link),
            thumbnailUrl = element.selectFirst("img")?.let { processThumbnail(imageFromElement(it), true) },
            memo = mangaMemo(mangaPath, emptyList()),
        )
    }

    protected open fun archiveTitle(element: Element, link: Element): String = link.text()

    protected open fun parseSearchCards(document: Document): List<SearchCard> = document.select(searchCardSelector()).mapNotNull { element ->
        val link = element.selectFirst(archiveUrlSelector) ?: return@mapNotNull null
        val href = link.attr("abs:href").takeIf(String::isNotBlank) ?: return@mapNotNull null
        SearchCard(archiveTitle(element, link), href.toHttpUrl().encodedPath, element.selectFirst("img")?.let { processThumbnail(imageFromElement(it), true) })
    }

    protected open fun parseChapterList(document: Document, mangaPath: String): List<SChapter> {
        val chapters = document.select(chapterListSelector()).mapNotNull { chapterFromElement(it, mangaPath) }
        if (chapterDatesWithoutYear) chapters.placeDatesInYears()
        return chapters
    }

    // Newest first: an older chapter whose day falls after the newer one's is from an earlier year
    private fun List<SChapter>.placeDatesInYears() {
        var newer: LocalDate? = null
        for (chapter in this) {
            if (chapter.dateUpload == 0L) continue
            var date = Instant.ofEpochMilli(chapter.dateUpload).atZone(ZoneOffset.UTC).toLocalDate()
            while (newer != null && date > newer) date = date.minusYears(1)
            chapter.dateUpload = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            newer = date
        }
    }

    protected open fun chapterFromElement(element: Element, mangaPath: String): SChapter? {
        val link = element.selectFirst(chapterUrlSelector) ?: return null
        // Locked premium chapters link to "#" until bought, which would resolve to the request URL
        if (link.attr("href").trim().let { it.startsWith("#") || it.startsWith("javascript:") }) return null
        val url = link.attr("abs:href").takeIf(String::isNotBlank) ?: return null
        val slug = url.toHttpUrl().encodedPath.trimEnd('/').substringAfterLast('/').takeIf(String::isNotEmpty) ?: return null
        return SChapter(
            url = slug,
            name = chapterNameSelector?.let { element.selectFirst(it)?.text() } ?: link.text(),
            dateUpload = parseChapterDate(
                element.selectFirst("img:not(.thumb)")?.attr("alt")?.takeIf(String::isNotBlank)
                    ?: element.selectFirst("span a")?.attr("title")?.takeIf(String::isNotBlank)
                    ?: element.selectFirst(chapterDateSelector)?.text(),
            ),
            memo = buildJsonObject { put("mangaPath", mangaPath) },
        )
    }

    override fun getChapterUrl(chapter: SChapter): String {
        if (chapter.url.contains('/')) error("Refresh the chapter list.")
        val mangaPath = chapter.memo.getStringOrNull("mangaPath")
            ?: error("Refresh the chapter list.")
        val chapterUrl = "$baseUrl${mangaPath.trimEnd('/')}/${chapter.url}/"
        if (!archivePathFromHome) return chapterUrl
        return chapterUrl.toHttpUrl().newBuilder().setPathSegment(0, mangaSubString).build().toString()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val first = fetchChapterDocument(chapterUrl)
        val document = if (first.selectFirst("#single-pager") != null) {
            client.get(chapterUrl.toHttpUrl().newBuilder().addQueryParameter("style", "list").build(), Fetch.DOCUMENT).asJsoup()
        } else {
            first
        }
        enqueueViewCount(document)
        return parsePages(document)
    }

    protected open suspend fun fetchChapterDocument(chapterUrl: String): Document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()

    /** The chapter page after its inline scripts ran, every subresource blocked, once [pageListParseSelector] matches a stable count */
    protected suspend fun renderChapterDocument(chapterUrl: String): Document {
        val html = client.get(chapterUrl, Fetch.DOCUMENT).body.string()
        val rendered = try {
            runWebView<String> {
                interceptRequest { request ->
                    if (request.url.host == null) null else WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                }
                var lastCount = 0
                poll {
                    evaluateJs("document.querySelectorAll('$pageListParseSelector').length") { result ->
                        val count = result.toInt()
                        if (count > 0 && count == lastCount) {
                            evaluateJs("document.documentElement.outerHTML") { resolve(it.parseAs()) }
                        }
                        lastCount = count
                    }
                }
                loadData(chapterUrl, html)
            }
        } catch (_: WebViewTimeoutException) {
            throw IOException(intl["pages_render_error"])
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            throw IOException(e.message, e)
        }
        return rendered.asJsoup(chapterUrl)
    }

    private fun enqueueViewCount(document: Document) {
        if (!sendViewCount) return
        val data = document.selectFirst("script#wp-manga-js-extra")
            ?.data()
            ?.substringAfter("var manga = ", "")
            ?.substringBeforeLast(';')
            ?.takeIf(String::isNotBlank)
            ?.runCatching { parseAs<MangaViewData>() }
            ?.getOrNull()
            ?: return
        if (data.enableMangaView != "1") return
        val mangaId = data.mangaId?.takeIf(String::isNotBlank) ?: return
        val chapterSlug = data.chapterSlug
        val nonce = data.nonce?.takeIf(String::isNotBlank)
        val body = FormBody.Builder()
            .add("action", "manga_views")
            .add("manga", mangaId)
            .apply {
                chapterSlug?.let { add("chapter", it) }
                nonce?.let { add("nonce", it) }
            }
            .build()
        val request = Request.Builder()
            .url("$baseUrl/wp-admin/admin-ajax.php")
            .headers(headersBuilder().set("Referer", document.location()).build())
            .post(body)
            .fetch(Fetch.XHR)
            .build()
        client.newCall(request).enqueue(
            object : Callback {
                override fun onFailure(call: Call, e: IOException) = Unit
                override fun onResponse(call: Call, response: Response) = response.close()
            },
        )
    }

    protected open fun parsePages(document: Document): List<Page> {
        val protector = document.selectFirst("#chapter-protector-data")
        if (protector == null) {
            val pages = document.select(pageListParseSelector).mapIndexedNotNull { index, element ->
                element.selectFirst("img")?.let {
                    Page(index, document.location(), imageUrl = imageFromElement(it) ?: return@mapIndexedNotNull null)
                }
            }
            // The notice WP Manga shows guests on chapters set to need an account
            if (pages.isEmpty() && document.selectFirst(".content-blocked.login-required") != null) {
                throw Exception(intl["login_required"])
            }
            return pages
        }
        val script = protector.attr("src").takeIf { it.startsWith("data:text/javascript;base64,") }
            ?.substringAfter(',')?.let { Base64.decode(it, Base64.DEFAULT).toString(Charsets.UTF_8) } ?: protector.html()
        val password = script.substringAfter("wpmangaprotectornonce='").substringBefore("';")
        val encrypted = script.substringAfter("chapter_data='").substringBefore("';").replace("\\/", "/")
        val objectData = encrypted.parseAs<ChapterProtectorData>()
        val raw = decryptChapterData(objectData, password)
        return raw.parseAs<String>().parseAs<List<String>>().mapIndexed { index, image ->
            Page(index, document.location(), image)
        }
    }

    private fun decryptChapterData(data: ChapterProtectorData, password: String): String {
        val salt = data.salt.hexBytes()
        val passwordBytes = password.toByteArray()
        val digest = MessageDigest.getInstance("MD5")
        val keyAndIv = buildList {
            var previous = ByteArray(0)
            while (sumOf(ByteArray::size) < 48) {
                previous = digest.digest(previous + passwordBytes + salt)
                add(previous)
            }
        }.reduce(ByteArray::plus)
        val cipher = Cipher.getInstance("AES/CBC/PKCS7Padding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            SecretKeySpec(keyAndIv.copyOfRange(0, 32), "AES"),
            IvParameterSpec(keyAndIv.copyOfRange(32, 48)),
        )
        return cipher.doFinal(Base64.decode(data.ciphertext, Base64.DEFAULT)).toString(Charsets.UTF_8)
    }

    override fun getImageRequest(page: Page) = super.getImageRequest(page).newBuilder().header("Referer", page.url).build()

    protected open fun imageFromElement(element: Element): String? = when {
        element.hasAttr("data-src") -> element.attr("abs:data-src")
        element.hasAttr("data-lazy-src") -> element.attr("abs:data-lazy-src")
        element.hasAttr("data-lzl-src") -> element.attr("abs:data-lzl-src")
        element.hasAttr("data-cfsrc") -> element.attr("abs:data-cfsrc")
        element.hasAttr("data-manga-src") -> element.attr("abs:data-manga-src")
        element.hasAttr("srcset") -> element.attr("abs:srcset").getSrcSetImage()
        else -> element.attr("abs:src")
    }

    protected open fun processThumbnail(url: String?, fromSearch: Boolean = false): String? = url

    // Imunify360 WebShield, which some hosts show to some IPs instead of the site
    protected fun OkHttpClient.Builder.answerWebShield(): OkHttpClient.Builder = addInterceptor(
        WebShieldInterceptor(intl["webshield_error"]) { client },
    )

    // The reader's own checks in front of series and chapter pages
    protected fun OkHttpClient.Builder.answerReaderChecks(): OkHttpClient.Builder = addInterceptor(ReaderCheckInterceptor(intl["webshield_error"]))

    @Volatile
    private var homeArchivePath: String? = null

    protected suspend fun archivePath(): String {
        if (!archivePathFromHome) return "/$mangaSubString/"
        homeArchivePath?.let { return it }
        val link = client.get(baseUrl, Fetch.DOCUMENT).asJsoup()
            .select(archiveSelector()).firstNotNullOfOrNull { it.selectFirst(archiveUrlSelector)?.attrOrNull("abs:href") }
            ?: error("Couldn't find the series list on the site's home page")
        return "/${link.toHttpUrl().pathSegments.first()}/".also { homeArchivePath = it }
    }

    /** The original upload of a WordPress resize ("cover-175x238.jpg") */
    protected fun String.withoutWordPressSize() = replace(WORDPRESS_SIZE_REGEX, "")

    protected fun String.getSrcSetImage(): String? {
        val images = split(',')
            .map { it.trim().split(WHITESPACE_REGEX, limit = 2) }
            .filter { it.isNotEmpty() && URL_REGEX.matches(it[0]) }
        val imagesWithDescriptor = images.mapNotNull { candidate ->
            candidate.getOrNull(1)?.let(IMAGE_DESCRIPTOR_REGEX::matchEntire)?.groupValues?.get(1)?.toFloatOrNull()?.let {
                candidate[0] to it
            }
        }
        return imagesWithDescriptor.maxByOrNull { it.second }?.first
            ?: images.maxOfOrNull { it.first() }
    }

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> {
        val id = mangaId(manga) ?: return emptyList()
        val genres = relatedGenres(manga)
        if (genres.isEmpty()) return emptyList()
        return getRelatedMangaList(id, genres)
    }

    protected abstract suspend fun getRelatedMangaList(id: String, genres: List<GenreRoute>): List<SManga>

    protected fun memoGenres(manga: SManga): List<GenreRoute> = manga.memo["genres"].genreRoutes()

    protected fun relatedGenres(manga: SManga): List<GenreRoute> {
        val genres = memoGenres(manga)
        val specificGenres = genres.filterNot { it.slug.lowercase() in GENERIC_GENRES }
        return specificGenres.ifEmpty { genres }.take(3)
    }

    protected open fun mangaId(manga: SManga): String? = manga.url.takeIf { it.all(Char::isDigit) }
        ?: manga.memo.getStringOrNull("id")

    // Entries refreshed while ?p= led to the home page stored "/" as their path
    protected fun memoPath(manga: SManga): String? = manga.memo.getStringOrNull("path")?.takeIf { it != "/" }

    // Some sites send a bare ?p= to the home page
    private fun postUrl(id: String): HttpUrl = "$baseUrl/".toHttpUrl().newBuilder()
        .addQueryParameter("post_type", "wp-manga")
        .addQueryParameter("p", id)
        .build()

    protected fun mangaMemo(path: String, genres: List<GenreRoute>, legacyId: String? = null): JsonObject = buildJsonObject {
        put("path", path)
        if (genres.isNotEmpty()) put("genres", genres.toGenreJson())
        legacyId?.let { put("id", it) }
    }

    protected open fun Document.mangaId(): String? = selectFirst("[id^=manga-chapters-holder]")?.attr("data-id")?.takeIf(String::isNotBlank)
        ?: selectFirst("input.rating-post-id")?.attr("value")?.takeIf(String::isNotBlank)
        ?: selectFirst("a[data-post]")?.attr("data-post")?.takeIf(String::isNotBlank)
        ?: selectFirst("link[rel=shortlink]")?.attr("abs:href")?.toHttpUrlOrNull()?.queryParameter("p")?.takeIf(String::isNotBlank)
        ?: selectFirst("#manga-reading-nav-head[data-id]")?.attr("data-id")?.takeIf(String::isNotBlank)

    protected open val completedStatus = arrayOf(
        "completed", "completo", "completado", "concluído", "concluido", "finalizado",
        "achevé", "terminé", "hoàn thành", "مكتملة", "مكتمل", "已完结", "tamamlandı",
        "đã hoàn thành", "завершено", "tamamlanan", "complété",
    )
    protected open val ongoingStatus = arrayOf(
        "ongoing", "on going", "updating", "продолжается", "em lançamento", "em andamento",
        "en cours", "ativo", "lançando", "đang tiến hành", "còn nữa", "devam ediyor",
        "in corso", "in arrivo", "مستمرة", "مستمر", "en curso", "emision", "curso",
        "en marcha", "publicandose", "publicándose", "en emision", "en emisión", "连载中", "đang làm",
        "em postagem", "devam eden", "em progresso", "atualizações semanais", "виходить",
        "đang ra",
    )
    protected open val hiatusStatus = arrayOf(
        "on hold", "hiatus", "pausado", "en espera", "durduruldu", "beklemede",
        "đang chờ", "متوقف", "en pause", "заморожено", "en attente", "tạm dừng",
    )
    protected open val cancelledStatus = arrayOf(
        "canceled",
        "cancelled",
        "cancelado",
        "iptal edildi",
        "đã hủy",
        "ملغي",
        "annulé",
    )
    protected open val droppedStatus = arrayOf("abandonné", "заброшено")

    protected fun String.toStatus(): SManga.Status = when {
        completedStatus.any { contains(it, true) } -> SManga.Status.COMPLETED
        ongoingStatus.any { contains(it, true) } -> SManga.Status.ONGOING
        hiatusStatus.any { contains(it, true) } -> SManga.Status.ON_HIATUS
        cancelledStatus.any { contains(it, true) } -> SManga.Status.CANCELLED
        droppedStatus.any { contains(it, true) } -> SManga.Status.DROPPED
        else -> SManga.Status.UNKNOWN
    }

    protected open val chapterDateFormat: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

    // Dates shown as MM/dd without a year
    protected open val chapterDatesWithoutYear = false

    protected open fun parseChapterDate(date: String?): Long {
        var value = date ?: return 0
        if (chapterDatesWithoutYear) parseMonthDay(value)?.let { return it }

        ARABIC_DUALS.forEach { (dual, replacement) ->
            if (value.contains(dual)) {
                value = value.replace(dual, replacement)
            }
        }

        val normalized = value.lowercase(Locale.ROOT)
        val today = LocalDate.now(ZoneOffset.UTC)
        if (arrayOf("today", "hoje", "hoy").any(normalized::startsWith)) {
            return today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        if (arrayOf("yesterday", "ontem", "ayer", "يوم واحد").any(normalized::startsWith)) {
            return today.minusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }
        val amount = NUMBER_REGEX.find(normalized)?.value?.toLongOrNull()
        if (amount != null) {
            val unit = when {
                YEAR_WORDS.containsMatchIn(normalized) -> ChronoUnit.YEARS
                MONTH_WORDS.containsMatchIn(normalized) -> ChronoUnit.MONTHS
                WEEK_WORDS.containsMatchIn(normalized) -> ChronoUnit.WEEKS
                DAY_WORDS.containsMatchIn(normalized) -> ChronoUnit.DAYS
                HOUR_WORDS.containsMatchIn(normalized) -> ChronoUnit.HOURS
                MINUTE_WORDS.containsMatchIn(normalized) -> ChronoUnit.MINUTES
                SECOND_WORDS.containsMatchIn(normalized) -> ChronoUnit.SECONDS
                else -> null
            }
            if (unit != null) return ZonedDateTime.now(ZoneOffset.UTC).minus(amount, unit).toInstant().toEpochMilli()
        }
        return chapterDateFormat.tryParseDate(value, ZoneOffset.UTC)
    }

    private fun parseMonthDay(date: String): Long? {
        val today = LocalDate.now(ZoneOffset.UTC)
        val match = MONTH_DAY_REGEX.matchEntire(date) ?: return null
        return MonthDay.of(match.groupValues[1].toInt(), match.groupValues[2].toInt()).atYear(today.year)
            .let { if (it.isAfter(today)) it.minusYears(1) else it }
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    protected fun isUpdating(value: String) = updatingRegex.containsMatchIn(value)

    protected class SearchCard(val title: String, val path: String, val thumbnail: String?)

    companion object {
        private val GENERIC_GENRES = setOf("manga", "manhwa", "manhua", "webtoon")
        private val URL_REGEX = Regex("""^https?://[^\s/$.?#].[^\s]*$""")
        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val IMAGE_DESCRIPTOR_REGEX = Regex("""^(\d+|\d+\.\d+)[wx]$""")
        private val NUMBER_REGEX = Regex("""\d+""")
        private val MONTH_DAY_REGEX = Regex("""(\d{2})/(\d{2})""")
        private val TYPE_SUFFIX_REGEX = Regex("""\s*>>(?:\s*\S+)?$""")
        private val WORDPRESS_SIZE_REGEX = Regex("""-\d+x\d+(?=\.\w+$)""")

        // Keywords must not be preceded by a letter, otherwise "ay" matches inside "mayıs", "may" and "days"
        private fun wordRegex(vararg words: String) = Regex("""(?<!\p{L})(?:${words.joinToString("|") { Regex.escape(it) }})""")
        private val YEAR_WORDS = wordRegex("year", "año", "ano", "năm", "yıl", "سنة", "سنوات")
        private val MONTH_WORDS = wordRegex("month", "mes", "tháng", "ay", "شهر", "أشهر", "شهور")
        private val WEEK_WORDS = wordRegex("week", "semana", "tuần", "hafta", "أسبوع", "أسابيع")
        private val DAY_WORDS = wordRegex("day", "día", "dia", "jour", "hari", "gün", "ngày", "giorni", "أيام", "天")
        private val HOUR_WORDS = wordRegex("hour", "hora", "heure", "jam", "saat", "giờ", "ore", "ساعة", "ساعات", "小时")
        private val MINUTE_WORDS = wordRegex("minute", "minuto", "min", "menit", "dakika", "phút", "دقيقة", "دقائق")
        private val SECOND_WORDS = wordRegex("second", "segundo", "sec", "detik", "saniye", "giây", "ثانية", "ثوان")

        private val ARABIC_DUALS = mapOf(
            "ثانيتين" to "2 ثوان",
            "دقيقتين" to "2 دقائق",
            "ساعتين" to "2 ساعات",
            "يومين" to "2 أيام",
            "أسبوعين" to "2 أسابيع",
            "شهرين" to "2 أشهر",
            "سنتين" to "2 سنوات",
        )

        private fun String.hexBytes() = chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }
}
