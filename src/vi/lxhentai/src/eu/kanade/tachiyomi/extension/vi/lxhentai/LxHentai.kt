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
import keiyoushi.utils.comicTypeLanguage
import keiyoushi.utils.decodeHex
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getObjectOrNull
import keiyoushi.utils.getStringOrNull
import keiyoushi.utils.getTurnstileToken
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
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
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Instant

@Source
abstract class LxHentai : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = apply {
        rateLimit(3)
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = parseMangaPage(client.get(browseMangaUrl(page, "-views"), Fetch.DOCUMENT))

    override suspend fun getLatestMangaList(page: Int): MangasPage = parseMangaPage(client.get(browseMangaUrl(page, "-updated_at"), Fetch.DOCUMENT))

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
        val mangaUrl = "/truyen/$slug"
        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return parseMangaDetails(document, mangaUrl).apply { initialized = true }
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

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = if (fetchDetails || fetchChapters) {
            client.get("$baseUrl${manga.url}", Fetch.DOCUMENT).asJsoup()
        } else {
            null
        }
        return SMangaUpdate(
            manga = {
                if (fetchDetails && document != null) parseMangaDetails(document, manga.url) else manga
            },
            chapters = {
                if (fetchChapters && document != null) {
                    parseChapterList(document, scanlatorsFrom(document))
                } else {
                    chapters
                }
            },
        )
    }

    private fun scanlatorsFrom(document: Document): List<String> = document
        .infoRowValue("Nhóm dịch:")
        ?.split(",")
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        .orEmpty()
        .distinct()

    private fun parseMangaDetails(document: Document, url: String): SManga {
        val format = document.infoRowValue("Định dạng:")
        val description = MarkdownDescription.Builder()
            .description(document.selectFirst("p:contains(Tóm tắt) ~ p"))
            .build()

        return SManga(
            url = url,
            title = document.selectFirst("div.flex.flex-row.truncate.mb-4 span.grow.text-lg.ml-1.text-ellipsis.font-semibold")!!.text(),
            thumbnailUrl = document.selectFirst("div.md\\:col-span-2 div.cover-frame > div.cover")
                ?.let { element: Element -> getThumbnailUrl(element) },
            author = document.infoRow("Tác giả:")
                ?.select("a[href*=/tac-gia/]")
                ?.joinToString { it: Element -> it.text() }
                ?.ifEmpty { null },
            artist = document.infoRow("Tác giả:")
                ?.select("a[href*=/tac-gia/]")
                ?.joinToString { it: Element -> it.text() }
                ?.ifEmpty { null },
            genres = document.infoRow("Thể loại:")
                ?.select("a[href*=/the-loai/]")
                ?.map { it: Element -> it.text() }.orEmpty(),
            altTitles = document.parseAltTitles(),
            description = description,
            status = parseStatus(document.infoRow("Tình trạng:")?.text()),
            contentRating = SManga.ContentRating.Adults,
            originalLanguage = comicTypeLanguage(format),
            stats = SManga.Stats(
                views = document.infoRowValue("Lượt xem:")?.parseCount(),
                likes = document.parseUpVotes(),
            ),
            extraInfo = listOfNotNull(
                format?.let { SManga.ExtraInfo("Định dạng", it) },
                document.infoRowValue("Nhóm dịch:")?.let { SManga.ExtraInfo("Nhóm dịch", it) },
                document.infoRowValue("Doujinshi:")?.let { SManga.ExtraInfo("Doujinshi", it) },
                document.infoRowValue("Thực hiện:")?.let { SManga.ExtraInfo("Thực hiện", it) },
                document.infoRowValue("Hoàn thiện:")?.let { SManga.ExtraInfo("Hoàn thiện", it) },
                document.parseLastUpdated()?.let { SManga.ExtraInfo("Lần cuối", it) },
            ),
        )
    }

    private fun Document.infoRow(label: String): Element? = select("div")
        .firstOrNull { row: Element -> row.selectFirst("> span.font-semibold")?.text() == label }

    private fun Document.infoRowValue(label: String): String? {
        val row = infoRow(label) ?: return null
        val container = row.selectFirst("> span:not(.font-semibold)") ?: row.selectFirst("> a") ?: return null
        val links = if (container.normalName() == "a") listOf(container) else container.select("a")
        return links.map { it.text() }
            .filter { it.isNotEmpty() }
            .joinToString()
            .ifEmpty { container.text() }
            .takeIf { it.isNotEmpty() }
    }

    private fun Document.parseAltTitles(): List<String> {
        val row = infoRow("Tên khác:") ?: return emptyList()
        val cell = row.selectFirst("> span:not(.font-semibold)") ?: return emptyList()
        val fragments = cell.select("a")
            .map { it.text() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf(cell.text()).filter { it.isNotEmpty() } }
        val titles = mutableListOf<String>()
        var current = ""
        var depth = 0
        for (fragment in fragments) {
            if (current.isNotEmpty()) {
                if (depth > 0) {
                    current += " "
                } else {
                    titles += current
                    current = ""
                }
            }
            current += fragment
            val opened = fragment.count { it == '[' || it == '(' }
            val closed = fragment.count { it == ']' || it == ')' }
            depth = (depth + opened - closed).coerceAtLeast(0)
        }
        if (current.isNotEmpty()) titles += current
        return titles.filter { it.isNotEmpty() }.distinct()
    }

    private fun Document.parseLastUpdated(): String? {
        val raw = infoRow("Lần cuối:")
            ?.selectFirst("> span.timeago[datetime]")
            ?.attr("datetime")
            ?: return null
        val instant = Instant.parseOrNull(raw) ?: return null
        return java.time.Instant.ofEpochMilli(instant.toEpochMilliseconds())
            .atZone(siteZone)
            .format(lastUpdatedFormat)
    }

    private fun Document.parseUpVotes(): Long? = select("[wire\\:initial-data]")
        .asSequence()
        .map { it.attr("wire:initial-data") }
        .firstOrNull { it.contains("vote-manga") }
        ?.let { Parser.unescapeEntities(it, false) }
        ?.let { upVoteRegex.find(it)?.groupValues?.get(1)?.toLongOrNull() }

    private fun parseStatus(rawStatus: String?): SManga.Status {
        val status = rawStatus?.lowercase() ?: return SManga.Status.UNKNOWN
        return when {
            "đang tiến hành" in status -> SManga.Status.ONGOING
            "hoàn thành" in status || "completed" in status -> SManga.Status.COMPLETED
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun parseChapterList(document: Document, scanlators: List<String>): List<SChapter> {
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
            ).apply {
                number = chapterNumberRegex.find(chapterName)?.groupValues?.get(1)?.toDoubleOrNull() ?: Double.NaN
                this.scanlators = scanlators
                stats = SChapter.Stats(
                    views = element.selectFirst("div.flex > span:not(.timeago)")?.text()?.parseCount(),
                )
            }
        }
    }

    private val chapterNumberRegex = Regex("""(?i)(?:chap(?:ter)?|chương|chuong)\s*([0-9]+(?:\.[0-9]+)?)""")

    private fun parseChapterDate(timeElement: Element?): Long = Instant.parseOrNull(timeElement?.attr("datetime").orEmpty())?.toEpochMilliseconds() ?: 0L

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
                    ?: viewer.mfKid

                val csrfToken = csrfTokenRegex.find(chapterHtml)?.groupValues?.get(1).orEmpty()
                val actionToken = getActionToken(chapterUrl, csrfToken, chapterHtml, viewer, mfKid)
                val imageUrls = fetchImageManifest(chapterUrl, component, csrfToken, actionToken, viewer)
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

    private fun extractViewerConfig(html: String): ViewerConfig? {
        var candidates = listOf(html)
        repeat(4) {
            val next = mutableListOf<String>()
            for (text in candidates) {
                parseViewerConfig(text)?.let { return it }
                next.addAll(decodeHexPayloads(text))
            }
            if (next.isEmpty()) return null
            candidates = next
        }
        return null
    }

    private fun parseViewerConfig(text: String): ViewerConfig? {
        val assignments = viewerAssignRegex.findAll(text).map { match ->
            val holder = match.groupValues[1]
            val property = match.groupValues[2].ifEmpty { match.groupValues[3] }
            "$holder.$property" to match.groupValues[4]
        }.toList()
        if (assignments.none { it.first == "__lxV.m" }) return null
        val vars = jsStringVarRegex.findAll(text).associate { match ->
            match.groupValues[1] to jsUnescape(match.groupValues[2].ifEmpty { match.groupValues[3] })
        }.toMutableMap()
        var passes = 0
        while (passes++ < 4) {
            var changed = false
            for ((name, expr) in assignments) {
                val evaluated = evalJsValue(expr, vars) ?: continue
                if (vars[name] != evaluated) {
                    vars[name] = evaluated
                    changed = true
                }
            }
            if (!changed) break
        }
        fun value(name: String): String? = vars[name] ?: assignRegex(name).find(text)?.groupValues?.get(1)?.let { evalJsValue(it, vars) }

        return ViewerConfig(
            key = value("__lxV.m") ?: return null,
            action = value("__lxV.t"),
            cData = value("__lxV.u"),
            mfKid = mfKidRegex.find(text)?.groupValues?.get(1),
            scheme = XorScheme(
                a = value("__lxP.a")?.toIntOrNull()?.takeIf { it > 0 } ?: 3,
                b = value("__lxP.b")?.toIntOrNull()?.takeIf { it >= 0 } ?: 7,
                c = value("__lxP.c")?.toIntOrNull()?.takeIf { it > 0 } ?: 31,
                d = value("__lxP.d")?.toIntOrNull()?.takeIf { it >= 0 } ?: 13,
            ),
        )
    }

    private fun assignRegex(name: String) = Regex("""\b${Regex.escape(name)}\s*=\s*([^;]+);""")

    private fun evalJsValue(expr: String, vars: Map<String, String>): String? {
        val raw = expr.trim()
        parseIntRegex.matchEntire(raw)?.let { match ->
            return evalJsValue(match.groupValues[1], vars)?.trim()?.toLongOrNull()?.toString()
        }
        arrayJoinRegex.matchEntire(raw)?.let { match ->
            return buildString {
                for (part in splitJsTopLevel(match.groupValues[1], ',')) {
                    append(evalJsValue(part, vars) ?: return null)
                }
            }
        }
        val parts = splitJsTopLevel(raw, '+')
        if (parts.size > 1) {
            return buildString {
                for (part in parts) {
                    append(evalJsValue(part, vars) ?: return null)
                }
            }
        }
        val term = raw
        return doubleQuoteRegex.matchEntire(term)?.groupValues?.get(1)?.let(::jsUnescape)
            ?: singleQuoteRegex.matchEntire(term)?.groupValues?.get(1)
            ?: reverseTermRegex.matchEntire(term)?.groupValues?.get(1)?.let { vars[it]?.reversed() }
            ?: identifierRegex.matchEntire(term)?.value?.let { vars[it] }
    }

    private fun splitJsTopLevel(expr: String, separator: Char): List<String> {
        val parts = mutableListOf<String>()
        var partStart = 0
        var quote: Char? = null
        var depth = 0
        var i = 0
        while (i < expr.length) {
            val ch = expr[i]
            if (quote != null) {
                if (ch == '\\' && i + 1 < expr.length) {
                    i += 2
                    continue
                }
                if (ch == quote) quote = null
            } else {
                when (ch) {
                    '"', '\'' -> quote = ch
                    '(', '[' -> depth++
                    ')', ']' -> depth--
                    separator -> if (depth == 0) {
                        parts += expr.substring(partStart, i)
                        partStart = i + 1
                    }
                }
            }
            i++
        }
        parts += expr.substring(partStart)
        return parts
    }

    private fun jsUnescape(value: String): String = if ('\\' in value) {
        jsEscapeRegex.replace(value) { match ->
            when (val escaped = match.groupValues[1]) {
                "n" -> "\n"
                "t" -> "\t"
                "r" -> "\r"
                else -> escaped
            }
        }
    } else {
        value
    }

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

    private fun xorB64Decode(payload: String, key: String, scheme: XorScheme): String? {
        if (payload.isEmpty() || key.isEmpty()) return null
        return try {
            val data = Base64.decode(payload, Base64.DEFAULT)
            val keyBytes = key.encodeToByteArray()
            val out = ByteArray(data.size) { i ->
                val keyByte = keyBytes[(i * scheme.a + scheme.b) % keyBytes.size].toInt() and 0xFF
                val mask = (i * scheme.c + scheme.d) and 0xFF
                ((data[i].toInt() and 0xFF) xor keyByte xor mask).toByte()
            }
            out.decodeToString()
        } catch (_: Exception) {
            null
        }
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
            return xorB64Decode(encrypted, viewer.key, viewer.scheme)
                ?.parseAs<EncryptedToken>()
                ?.at
        }

        val getResponse = client.get(tokenUrl, tokenHeaders, Fetch.XHR.from(chapterUrl), ensureSuccess = false)
        if (getResponse.isSuccessful) {
            getResponse.parseAs<TokenResponse>().resolveActionToken()?.let { return it }
        } else {
            getResponse.close()
        }

        if (siteKey.isNotEmpty()) {
            val turnstileToken = getTurnstileToken(
                url = chapterUrl,
                siteKey = siteKey,
                action = viewer.action,
                cData = viewer.cData,
            )

            val payload = TurnstilePayload(turnstileResponse = turnstileToken).toJsonRequestBody()
            val postResponse = client.post(tokenUrl, tokenHeaders, Fetch.XHR.from(chapterUrl), payload, ensureSuccess = false)
            if (postResponse.isSuccessful) {
                postResponse.parseAs<TokenResponse>().resolveActionToken()?.let { return it }
            } else {
                postResponse.close()
            }
        }

        return ""
    }

    private suspend fun fetchImageManifest(
        chapterUrl: String,
        component: LivewireInitialData,
        csrfToken: String,
        actionToken: String,
        viewer: ViewerConfig,
    ): List<String> {
        val manifestHeaders = headersBuilder()
            .set("Accept", "text/html, application/xhtml+xml")
            .set("Content-Type", "application/json")
            .set("X-Livewire", "true")
            .set("X-CSRF-TOKEN", csrfToken)
            .set("Origin", baseUrl)
            .build()

        val imageUrls = mutableListOf<String>()
        var serverMemo = component.serverMemo
        var cursor: String? = null
        repeat(20) {
            val message = LivewireMessage(
                fingerprint = component.fingerprint,
                serverMemo = serverMemo,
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

            val parsed = response.parseAs<LivewireResponse>()
            val dispatch = parsed.effects
                ?.dispatches
                ?.firstOrNull { it.event == "lx:srcs" }
                ?: return imageUrls
            parsed.serverMemo?.let { serverMemo = mergeJsonObjects(serverMemo, it) }

            val manifest = dispatch.data
                ?.data
                ?.let { xorB64Decode(it, viewer.key, viewer.scheme) }
                ?.parseAs<ImageManifest>()
                ?: return imageUrls

            val flags = manifest.f ?: dispatch.data.flags.orEmpty()
            val limit = manifest.k?.takeIf { it in 0..manifest.u.size } ?: manifest.u.size
            val chunk = manifest.u.take(limit)
            if ((manifest.m ?: 0) == 0) imageUrls.clear()

            chunk.forEachIndexed { index, url ->
                if ((flags.getOrNull(index) ?: 0) and 1 == 0) imageUrls += url
            }

            cursor = manifest.n?.takeIf { it.isNotEmpty() } ?: return imageUrls
        }

        return imageUrls
    }

    private fun mergeJsonObjects(base: JsonObject, patch: JsonObject): JsonObject = JsonObject(
        base + patch.mapValues { (key, value) ->
            val existing = base[key]
            if (existing is JsonObject && value is JsonObject) mergeJsonObjects(existing, value) else value
        },
    )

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
    private val mfKidRegex = Regex("""var\s+__lxMfkid\s*=\s*["']([^"']+)["']""")
    private val arrayStartRegex = Regex("""var\s+_\w+\s*=\s*\[""")
    private val jsStringVarRegex = Regex("""var\s+([A-Za-z_$][\w$]*)\s*=\s*(?:"((?:[^"\\]|\\.)*)"|'([^']*)')""")
    private val viewerAssignRegex = Regex(
        """(?<![\w$.])(__lx[A-Za-z0-9_]*)\s*(?:\.\s*([A-Za-z_$][\w$]*)|\[\s*['"]([A-Za-z_$][\w$]*)['"]\s*\])\s*=\s*([^;]+);""",
    )
    private val doubleQuoteRegex = Regex("""^"((?:[^"\\]|\\.)*)"$""")
    private val singleQuoteRegex = Regex("""^'([^']*)'$""")
    private val reverseTermRegex = Regex("""^([A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*)\.split\(''\)\.reverse\(\)\.join\(''\)$""")
    private val identifierRegex = Regex("""^[A-Za-z_$][\w$]*(?:\.[A-Za-z_$][\w$]*)*$""")
    private val parseIntRegex = Regex("""^parseInt\((.+),\s*\d+\)$""")
    private val arrayJoinRegex = Regex("""^\[(.*)\]\.join\(''\)$""")
    private val jsEscapeRegex = Regex("""\\(.)""")
    private val backgroundUrlRegex = Regex("""background-image:\s*url\(['"]?([^'")]+)""", RegexOption.IGNORE_CASE)
    private val genreSlugRegex = Regex("""toggleGenre\('([^']+)'\)""")
    private val upVoteRegex = Regex(""""total_up_vote":(\d+)""")
    private val lastUpdatedFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)
    private val siteZone = ZoneId.of("Asia/Ho_Chi_Minh")
}

private class ViewerConfig(
    val key: String,
    val action: String?,
    val cData: String?,
    val mfKid: String?,
    val scheme: XorScheme,
)

private class XorScheme(
    val a: Int,
    val b: Int,
    val c: Int,
    val d: Int,
)
