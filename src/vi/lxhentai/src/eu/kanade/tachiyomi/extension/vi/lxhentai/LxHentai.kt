package eu.kanade.tachiyomi.extension.vi.lxhentai

import android.util.Base64
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.DEFAULT_CACHE_CONTROL
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.decodeHex
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.get
import keiyoushi.utils.getObjectOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.xor
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import kotlin.time.Instant

@Source
abstract class LxHentai : KeiSource() {
    override val altTitlesHeading = "Tên khác"

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    // ============================== Popular ===============================

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get(browseMangaUrl(page, "-views"), Fetch.DOCUMENT))

    // ============================== Latest ================================

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get(browseMangaUrl(page, "-updated_at"), Fetch.DOCUMENT))

    // ============================== Search ================================

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val sort = filters.firstInstanceOrNull<SortFilter>()?.toUriPart() ?: "-updated_at"
        val searchType = filters.firstInstanceOrNull<SearchTypeFilter>()?.toUriPart() ?: "name"
        val statuses = filters.firstInstanceOrNull<StatusFilter>()?.selectedValues().orEmpty()
        val includedGenres = filters.firstInstanceOrNull<GenreFilter>()?.includedValues().orEmpty()
        val excludedGenres = filters.firstInstanceOrNull<GenreFilter>()?.excludedValues().orEmpty()

        val url = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sort)
            .addQueryParameter("page", page.toString())
            .apply {
                if (query.isNotBlank()) {
                    addQueryParameter("filter[$searchType]", query)
                }
                if (statuses.isNotEmpty()) {
                    addQueryParameter("filter[status]", statuses.joinToString(","))
                }
                if (includedGenres.isNotEmpty()) {
                    addQueryParameter("filter[accept_genres]", includedGenres.joinToString(","))
                }
                if (excludedGenres.isNotEmpty()) {
                    addQueryParameter("filter[reject_genres]", excludedGenres.joinToString(","))
                }
            }
            .build()
        return parseMangaPage(client.get(url, Fetch.DOCUMENT))
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "truyen") return null

        val slug = url.pathSegments.getOrNull(1) ?: return null
        val manga = SManga(url = "/truyen/$slug", title = "")
        return getMangaUpdate(manga, emptyList(), true, false).manga()
    }

    private fun browseMangaUrl(page: Int, sortBy: String): HttpUrl = "$baseUrl/tim-kiem".toHttpUrl().newBuilder()
        .addQueryParameter("sort", sortBy)
        .addQueryParameter("page", page.toString())
        .addQueryParameter("filter[status]", "ongoing,completed,paused")
        .build()

    private fun parseMangaPage(response: Response): MangasPage {
        val document = response.asJsoup()
        val currentPage = response.request.url.queryParameter("page")?.toIntOrNull() ?: 1
        val mangaList = document.select("div.manga-vertical")
            .map { element: Element -> mangaFromElement(element) }
        val hasNextPage = document.select("a#pagination[data-page]")
            .asSequence()
            .mapNotNull { element: Element -> element.attr("data-page").toIntOrNull() }
            .any { page: Int -> page > currentPage }

        return MangasPage(mangaList, hasNextPage)
    }

    private fun mangaFromElement(element: Element): SManga {
        val titleElement = element.selectFirst("a.text-ellipsis[href^=/truyen/]")!!
        val coverElement = element.selectFirst("div.cover")

        return SManga(
            url = titleElement.attr("href"),
            title = titleElement.text(),
            thumbnailUrl = coverElement?.let { element: Element -> getThumbnailUrl(element) },
        )
    }

    private fun getThumbnailUrl(element: Element): String? = element.absUrl("data-bg")
        .ifEmpty { parseBackgroundUrl(element.attr("style")).orEmpty() }
        .ifBlank { null }

    // ============================== Details ===============================

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = parseMangaDetails(document, manga),
            chapters = parseChapterList(document),
        )
    }

    private fun parseMangaDetails(document: Document, manga: SManga): SManga {
        val altNames = document.infoRow("Tên khác:")
            ?.select("a, span:not(.font-semibold)")
            ?.map { it.text() }
            .orEmpty()

        val summary = document.select("p:contains(Tóm tắt) ~ p").joinToString("\n") { it.wholeText() }
        val description = MarkdownDescription.Builder()
            .description(summary)
            .build()

        return SManga(
            url = manga.url,
            title = document.selectFirst("div.flex.flex-row.truncate.mb-4 span.grow.text-lg.ml-1.text-ellipsis.font-semibold")!!.text(),
            thumbnailUrl = document.selectFirst("div.md\\:col-span-2 div.cover-frame > div.cover")
                ?.let { element: Element -> getThumbnailUrl(element) },
            author = document.infoRow("Tác giả:")
                ?.select("a[href*=/tac-gia/]")
                ?.joinToString { it: Element -> it.text() }
                ?.ifEmpty { null },
            genres = document.infoRow("Thể loại:")
                ?.select("a[href*=/the-loai/]")
                ?.map { it: Element -> it.text() }.orEmpty(),
            altTitles = altNames,
            description = description,
            status = parseStatus(document.infoRow("Tình trạng:")?.text()),
        )
    }

    private fun Document.infoRow(label: String): Element? = select("div")
        .firstOrNull { row: Element -> row.selectFirst("> span.font-semibold")?.text() == label }

    private fun parseStatus(rawStatus: String?): SManga.Status {
        val status = rawStatus?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang tiến hành" in status -> SManga.Status.ONGOING
            "hoàn thành" in status || "completed" in status -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    // ============================= Chapters ===============================

    private fun parseChapterList(document: Document): List<SChapter> {
        val chapterElements = document.select("ul.overflow-y-auto a[href^=/truyen/]:has(span.timeago)")
            .ifEmpty { document.select("a[href^=/truyen/]:has(span.timeago)") }

        return chapterElements.mapNotNull { element: Element ->
            val chapterName = element.selectFirst("span.text-ellipsis")?.text()
                ?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null

            SChapter(
                url = element.attr("href"),
                name = chapterName,
                dateUpload = parseChapterDate(element.selectFirst("span.timeago")),
            )
        }
    }

    private fun parseChapterDate(timeElement: Element?): Long = Instant.parseOrNull(timeElement?.attr("datetime").orEmpty())?.toEpochMilliseconds() ?: 0L

    // ============================== Pages =================================

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = "$baseUrl${chapter.url}"

        var lastError: Exception? = null
        repeat(2) {
            try {
                val chapterHtml = client.get(chapterUrl, Fetch.DOCUMENT).body.string()

                val viewer = extractViewerConfig(chapterHtml)
                    ?: throw Exception("Không giải mã được viewer")
                val component = findViewerComponent(chapterHtml)
                    ?: throw Exception("Không tìm thấy component ảnh")
                val mfKid = component.serverMemo.getObjectOrNull("data")?.getStringOrNull("manifestKid")

                val csrfToken = csrfTokenRegex.find(chapterHtml)?.groupValues?.get(1).orEmpty()
                val actionToken = getActionToken(chapterUrl, csrfToken, chapterHtml, viewer, mfKid)
                val imageUrls = fetchImageManifest(chapterUrl, component, csrfToken, actionToken, viewer.mfKey)
                if (imageUrls.isEmpty()) return@repeat

                val pageUrl = "$chapterUrl#$actionToken"

                return imageUrls.mapIndexed { index: Int, imageUrl: String ->
                    Page(index, url = pageUrl, imageUrl = imageUrl)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
            }
        }

        throw lastError ?: Exception("Không tải được danh sách trang")
    }

    /** Finds the `chapter-viewer-images` `wire:initial-data` JSON by regex —
     * avoids a Jsoup DOM build on ~1 MB pages. */
    private fun findViewerComponent(html: String): LivewireInitialData? = wireInitialDataRegex.findAll(html)
        .mapNotNull { match ->
            try {
                decodeHtmlEntities(match.groupValues[1]).parseAs<LivewireInitialData>()
            } catch (_: Exception) {
                null
            }
        }
        .firstOrNull { component ->
            component.fingerprint.getStringOrNull("name") == "chapter-viewer-images"
        }

    private fun decodeHtmlEntities(text: String): String = Parser.unescapeEntities(text, false)

    /** Extracts the viewer keys nested inside hex-encoded JS layers
     * (`var _x = ["hex", ...]`). Walks up to 4 layers; 2 are used today.
     * `__lxMfkey` is returned with `\/` unescaped; the Turnstile action/nonce
     * are required for the viewer unlock token. */
    private fun extractViewerConfig(html: String): ViewerConfig? {
        var candidates = listOf(html)
        repeat(4) {
            val next = mutableListOf<String>()
            for (text in candidates) {
                mfKeyRegex.find(text)?.let { match ->
                    return ViewerConfig(
                        mfKey = match.groupValues[1].replace("\\/", "/"),
                        turnstileAction = tsActionRegex.find(text)?.groupValues?.get(1),
                        turnstileCData = tsNonceRegex.find(text)?.groupValues?.get(1),
                    )
                }
                next.addAll(decodeHexPayloads(text))
            }
            if (next.isEmpty()) return null
            candidates = next
        }
        return null
    }

    /** Finds `var _x = ["hex", ...]` arrays, decodes each to a JS layer.
     * indexOf scanning is used instead of regex over array contents. */
    private fun decodeHexPayloads(text: String): List<String> {
        val layers = mutableListOf<String>()
        var offset = 0
        while (true) {
            val start = arrayStartRegex.find(text, offset)?.let { it.range.last + 1 } ?: break
            val end = text.indexOf(']', start)
            if (end < 0) break
            offset = end + 1
            val hex = extractHex(text, start, end) ?: continue
            decodeHexPayload(hex)?.let(layers::add)
        }
        return layers
    }

    /** Reads `"hex", ...` elements between [start] and [end] as one hex string.
     * Returns null at the first non-hex character. */
    private fun extractHex(text: String, start: Int, end: Int): String? {
        // Hex entries are ~50 chars; decoys pack one long blob — bail early.
        val firstQuote = text.indexOf('"', start)
        if (firstQuote < 0 || firstQuote >= end) return null
        val secondQuote = text.indexOf('"', firstQuote + 1)
        if (secondQuote < 0 || secondQuote >= end) return null
        if (secondQuote - firstQuote - 1 > 512) return null

        val hex = buildString(end - start) {
            for (i in start until end) {
                when (text[i]) {
                    in '0'..'9', in 'a'..'f', in 'A'..'F' -> append(text[i])
                    '"', ',', ' ', '\t', '\n', '\r' -> Unit
                    else -> return null
                }
            }
        }
        return hex.takeIf { it.length >= 66 }
    }

    private fun decodeHexPayload(hex: String): String? {
        if (hex.length < 66 || hex.length % 2 != 0) return null
        val bytes = try {
            hex.decodeHex()
        } catch (_: Exception) {
            return null
        }
        val out = ByteArray(bytes.size - 32)
        for (i in out.indices) {
            out[i] = (bytes[i + 32].toInt() xor bytes[i % 32].toInt()).toByte()
        }
        return out.decodeToString().takeIf { it.isNotBlank() }
    }

    private fun xorB64Decode(payload: String, key: String): String? = try {
        Base64.decode(payload, Base64.DEFAULT).xor(key.encodeToByteArray()).decodeToString()
    } catch (_: Exception) {
        null
    }

    private suspend fun getActionToken(
        chapterUrl: String,
        csrfToken: String,
        chapterHtml: String,
        viewer: ViewerConfig,
        mfKid: String?,
    ): String {
        val siteKey = recaptchaRegex.find(chapterHtml)?.groupValues?.get(1).orEmpty()
            .ifEmpty { cachedActionTokenSiteKey.orEmpty() }
            .also { if (it.isNotEmpty()) cachedActionTokenSiteKey = it }

        val tokenHeaders = headersBuilder()
            .set("Accept", "application/json")
            .set("Content-Type", "application/json")
            .set("X-CSRF-TOKEN", csrfToken)
            .set("Origin", baseUrl)
            .build()

        val tokenUrl = buildString {
            append("$baseUrl/get_token")
            if (!mfKid.isNullOrEmpty()) {
                append("?kid=", mfKid)
            }
        }

        fun TokenResponse.resolveActionToken(): String? {
            actionToken?.takeIf { it.isNotEmpty() }?.let { return it }
            val encrypted = e ?: return null
            return xorB64Decode(encrypted, viewer.mfKey)
                ?.parseAs<EncryptedToken>()
                ?.at
        }

        val getResponse = client.get(tokenUrl, tokenHeaders, Fetch.XHR.from(chapterUrl), ensureSuccess = false)
        if (getResponse.isSuccessful) {
            val data = getResponse.parseAs<TokenResponse>()
            if (!data.isBot) {
                data.resolveActionToken()?.let { return it }
            }
        } else {
            getResponse.close()
        }

        if (siteKey.isNotEmpty()) {
            // The server validates the token against the action and cData nonce
            // embedded in the viewer prelude.
            val turnstileToken = getTurnstileToken(
                url = chapterUrl,
                siteKey = siteKey,
                action = viewer.turnstileAction,
                cData = viewer.turnstileCData,
            )

            val payload = TurnstilePayload(turnstileResponse = turnstileToken).toJsonRequestBody()
            val postResponse = client.post(tokenUrl, tokenHeaders, Fetch.XHR.from(chapterUrl), payload, ensureSuccess = false)
            if (postResponse.isSuccessful) {
                val data = postResponse.parseAs<TokenResponse>()
                if (!data.isBot) {
                    data.resolveActionToken()?.let { return it }
                }
            } else {
                postResponse.close()
            }
        }

        return ""
    }

    private suspend fun fetchImageManifest(chapterUrl: String, component: LivewireInitialData, csrfToken: String, actionToken: String, mfKey: String): List<String> {
        val manifestHeaders = headersBuilder()
            .set("Accept", "text/html, application/xhtml+xml")
            .set("Content-Type", "application/json")
            .set("X-Livewire", "true")
            .set("X-CSRF-TOKEN", csrfToken)
            .set("Origin", baseUrl)
            .build()

        val imageUrls = mutableListOf<String>()
        var cursor: String? = null
        repeat(20) {
            val message = LivewireMessage(
                fingerprint = component.fingerprint,
                serverMemo = component.serverMemo,
                updates = listOf(
                    LivewireUpdate(
                        type = "fireEvent",
                        payload = LivewireUpdatePayload(
                            id = (1..7).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }.joinToString(""),
                            event = "lxViewerImagesUnlock",
                            params = listOf(
                                JsonPrimitive(actionToken),
                                cursor?.let { JsonPrimitive(it) } ?: JsonNull,
                                JsonPrimitive("v2"),
                            ),
                        ),
                    ),
                ),
            )

            val response = client.post(
                "$baseUrl/livewire/message/chapter-viewer-images",
                manifestHeaders,
                Fetch.XHR.from(chapterUrl),
                message.toJsonRequestBody(),
            )

            val dispatch = response.parseAs<LivewireResponse>()
                .effects
                ?.dispatches
                ?.firstOrNull { it.event == "lx:srcs" }
                ?: return imageUrls

            val manifest = dispatch.data
                ?.data
                ?.let { xorB64Decode(it, mfKey) }
                ?.parseAs<ImageManifest>()
                ?: return imageUrls

            val chunk = manifest.u.take(manifest.k ?: manifest.u.size)
            if (manifest.m != 1) imageUrls.clear()

            chunk.forEachIndexed { index, url ->
                if ((manifest.f.getOrNull(index) ?: 0) and 1 == 0) imageUrls += url
            }

            cursor = manifest.n?.takeIf { it.isNotEmpty() } ?: return imageUrls
        }

        return imageUrls
    }

    override fun getImageRequest(page: Page): Request {
        val imageUrl = page.imageUrl ?: throw Exception("Không tìm thấy URL ảnh")
        val chapterUrl = page.url.substringBefore('#')
        val actionToken = page.url.substringAfter('#', "")
        return Request.Builder()
            .url(imageUrl)
            .headers(imageHeaders(actionToken))
            .fetch(Fetch.IMAGE.from(chapterUrl))
            .cacheControl(DEFAULT_CACHE_CONTROL)
            .build()
    }

    private fun imageHeaders(actionToken: String) = super.headersBuilder()
        .set("Origin", baseUrl)
        .set("Token", actionToken.ifEmpty { "x" })
        .build()

    // ============================== Filters ===============================

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/tim-kiem", Fetch.DOCUMENT).asJsoup()
        .select("label")
        .mapNotNull { element ->
            val slug = genreSlugRegex.matchEntire(element.attr("@click"))
                ?.groupValues
                ?.get(1)
                ?: return@mapNotNull null
            val genreName = element.text().takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            GenreOption(genreName, slug)
        }
        .distinctBy { it.slug }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<List<GenreOption>>())

    // ============================== Helpers ===============================

    private fun parseBackgroundUrl(styleValue: String?): String? {
        if (styleValue.isNullOrBlank()) return null

        val rawUrl = backgroundUrlRegex.find(styleValue)?.groupValues?.get(1) ?: return null
        return rawUrl.toHttpUrlOrNull()?.toString()
            ?: "$baseUrl${rawUrl.takeIf { it.startsWith("/") } ?: "/$rawUrl"}"
    }

    private var cachedActionTokenSiteKey: String? = null

    private val csrfTokenRegex = Regex("""var\s+csrf_token\s*=\s*'([^']+)'""")
    private val wireInitialDataRegex = Regex("""wire:initial-data="((?:[^"\\]|\\.)*)"""")
    private val recaptchaRegex = Regex("""var\s+recaptcha\s*=\s*'([^']+)'""")
    private val mfKeyRegex = Regex("""__lxMfkey\s*=\s*"([^"]+)"""")
    private val tsActionRegex = Regex("""__lxTsAction\s*=\s*"([^"]+)"""")
    private val tsNonceRegex = Regex("""__lxTsNonce\s*=\s*"([^"]+)"""")
    private val arrayStartRegex = Regex("""var\s+_\w+\s*=\s*\[""")
    private val backgroundUrlRegex = Regex("""background-image:\s*url\(['"]?([^'")]+)""", RegexOption.IGNORE_CASE)
    private val genreSlugRegex = Regex("""toggleGenre\('([^']+)'\)""")
}

private class ViewerConfig(
    val mfKey: String,
    val turnstileAction: String?,
    val turnstileCData: String?,
)
