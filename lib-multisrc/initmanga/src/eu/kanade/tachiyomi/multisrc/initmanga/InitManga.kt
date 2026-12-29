package eu.kanade.tachiyomi.multisrc.initmanga

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.aesCbc
import keiyoushi.utils.aesDecrypt
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.decodeHex
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.stringOrNull
import keiyoushi.utils.textOrNull
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParseDateTime
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Response
import okio.Buffer
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.select.Elements
import java.io.IOException
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlin.io.encoding.Base64
import kotlin.time.Duration.Companion.milliseconds

abstract class InitManga :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "tr", "vi"),
        classLoader = this::class.java.classLoader!!,
    )

    protected open val mangaUrlDirectory = "seri"

    protected open val popularUrlSlug = mangaUrlDirectory

    protected open val latestUrlSlug = "son-guncellemeler"

    protected open val authorLabel = "Yazar"

    protected open val artistLabel = "İllüstratör"

    protected open val chapterPrefix = "Bölüm"

    protected open val genreFilterName = "Kategoriler"

    protected open val allGenresLabel = "Tümü"

    protected open val siteZone: ZoneId = ZoneId.of("Europe/Istanbul")

    protected fun OkHttpClient.Builder.addImageDecryptInterceptor(): OkHttpClient.Builder = addInterceptor(::decryptImage)

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addImageDecryptInterceptor()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getMangaList(siteUrl(popularUrlSlug), page)

    override suspend fun getLatestMangaList(page: Int): MangasPage = getMangaList(siteUrl(latestUrlSlug), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isNotBlank()) {
            val url = siteUrl("wp-json/initlise/v1/search")
                .addQueryParameter("term", query)
                .addQueryParameter("page", page.toString())
                .build()
            val results = client.get(url, Fetch.XHR).parseAs<List<SearchDto>>()
            // Search also returns other post types (stickers); the endpoint has no type filter
            val mangas = results.filter { it.postType == "manga" }.map { it.toSManga() }
            return MangasPage(mangas, results.size == SEARCH_PAGE_SIZE)
        }

        val genrePath = filters.firstInstanceOrNull<GenreFilter>()?.path
        val url = if (genrePath != null) {
            baseUrl.toHttpUrl().resolve(genrePath)!!.newBuilder()
        } else {
            siteUrl(mangaUrlDirectory)
        }
        return getMangaList(url, page)
    }

    protected fun siteUrl(path: String): HttpUrl.Builder = baseUrl.toHttpUrl().newBuilder().addPathSegments(path)

    protected suspend fun getMangaList(url: HttpUrl.Builder, page: Int): MangasPage {
        if (page > 1) url.addPathSegment("page").addPathSegment(page.toString())
        val document = client.get(url.addPathSegment("").build(), Fetch.DOCUMENT).asJsoup()

        val mangas = document.select("div.manga-card, div.manga-item-grid > div.uk-panel, div.manga-item-details").map { card ->
            SManga.create().apply {
                val link = card.selectFirst("h2 a, h3 a")!!
                setUrlWithoutDomain(link.absUrl("href"))
                title = link.text()
                thumbnailUrl = card.selectFirst("img")?.imgAttr()
            }
        }
        val hasNextPage = document.selectFirst("ul.uk-pagination li:not(.uk-disabled) a:has([uk-pagination-next])") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments.filter { it.isNotEmpty() }
        if (segments.size < 2 || segments[0] != mangaUrlDirectory) return null

        val mangaUrl = siteUrl(mangaUrlDirectory).addPathSegment(segments[1]).addPathSegment("").build()
        return client.get(mangaUrl, Fetch.DOCUMENT).asJsoup().toSManga("/$mangaUrlDirectory/${segments[1]}/").apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val mangaUrl = getMangaUrl(manga)
        val postId = manga.memo[POST_ID_MEMO]?.stringOrNull
            ?: return client.get(mangaUrl, Fetch.DOCUMENT).asJsoup().let { document ->
                SMangaUpdate(document.toSManga(manga.url)) {
                    if (fetchChapters) getChapterListById(document.postId(), mangaUrl) else chapters
                }
            }
        return SMangaUpdate(
            manga = { if (fetchDetails) client.get(mangaUrl, Fetch.DOCUMENT).asJsoup().toSManga(manga.url) else manga },
            chapters = { if (fetchChapters) getChapterListById(postId, mangaUrl) else chapters },
        )
    }

    private fun Document.toSManga(url: String): SManga {
        val postId = postId()
        return SManga(
            url = url,
            title = selectFirst("h1")!!.text(),
            thumbnailUrl = selectFirst("meta[property=og:image]")?.attrOrNull("content")
                ?: selectFirst("a.story-cover img")?.imgAttr(),
            author = infoValue(authorLabel),
            artist = infoValue(artistLabel),
            status = parseStatus(this),
            description = MarkdownDescription.Builder()
                .description(selectFirst("div#manga-description"))
                .build(),
            altTitles = selectFirst("span#comic-othername")?.text()?.split("; ", ", ", " | ", " / ").orEmpty(),
            genres = select("div#genre-tags a:not(.uk-disabled)").map { it.text() },
        ).apply { memo = buildJsonObject { put(POST_ID_MEMO, postId) } }
    }

    private fun Document.postId() = POST_ID_REGEX.find(body().className())!!.groupValues[1]

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("div.manga-item-slider")
        .map { card ->
            SManga.create().apply {
                setUrlWithoutDomain(card.selectFirst("a[href]")!!.absUrl("href"))
                title = card.selectFirst("h3")!!.text()
                thumbnailUrl = card.selectFirst("img")?.imgAttr()
            }
        }

    private fun Document.infoValue(label: String): String? = selectFirst("div.manga-info-details")
        ?.textNodes()
        ?.firstOrNull { it.wholeText.trim() == "$label:" }
        ?.nextElementSibling()
        ?.textOrNull()

    // Ribbon class key, else the same key from the JSON-LD, else the label
    private fun parseStatus(document: Document): SManga.Status {
        val key = document.selectFirst("div.story-cover-wrap span.manga-status-ribbon")
            ?.classNames()?.firstOrNull { it.startsWith("ribbon-") }?.removePrefix("ribbon-")
            ?: document.select("script[type=application/ld+json]").firstNotNullOfOrNull { LD_STATUS_REGEX.find(it.data())?.groupValues?.get(1) }
            ?: document.selectFirst("#manga-status")?.text()?.lowercase()?.replace(' ', '_')
        return when (key) {
            "ongoing", "caught_up" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "season_end", "source_hiatus" -> SManga.Status.ON_HIATUS
            "dropped" -> SManga.Status.DROPPED
            else -> SManga.Status.UNKNOWN
        }
    }

    private suspend fun getChapterListById(mangaId: String, mangaUrl: String): List<SChapter> {
        val mangaPath = mangaUrl.toHttpUrl().encodedPath.trimEnd('/')
        val hideLocked = preferences.getBoolean(PREF_HIDE_LOCKED_KEY, PREF_HIDE_LOCKED_DEFAULT)

        val firstPage = getChapterPage(mangaId, 1)
        val otherPages = coroutineScope {
            (2..firstPage.totalPages).map { async { getChapterPage(mangaId, it) } }.awaitAll()
        }

        return (listOf(firstPage) + otherPages).flatMap { it.items }.mapNotNull { chapter ->
            val isLocked = chapter.lockType != "none" && !chapter.isPurchased
            if (hideLocked && isLocked) return@mapNotNull null

            val title = chapter.title?.trim().orEmpty()
            SChapter.create().apply {
                setUrlWithoutDomain("$mangaPath/${chapter.slug.trim('/')}/")
                number = chapter.number
                name = if (title.lowercase().let { it.startsWith("bölüm") || it.startsWith("chapter") }) {
                    title
                } else {
                    buildString {
                        append("$chapterPrefix ${chapter.number.toString().removeSuffix(".0")}")
                        if (title.isNotEmpty()) append(" - $title")
                    }
                }
                contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open
                dateUpload = chapterDateFormat.tryParseDateTime(chapter.createdAt, siteZone)
            }
        }
    }

    private suspend fun getChapterPage(mangaId: String, page: Int): ChapterListDto {
        val url = siteUrl("wp-json/initmanga/v1/chapters")
            .addQueryParameter("manga_id", mangaId)
            .addQueryParameter("per_page", "50")
            .addQueryParameter("paged", page.toString())
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        if (document.selectFirst("div.lock-card") != null) return emptyList()

        val scripts = document.scriptContents()
        document.selectFirst("div.imip-protected-gallery")?.let { return getProtectedPages(it, scripts, chapterUrl) }

        val payload = scripts.firstOrNull { "\"ciphertext\"" in it }?.objectLiteral()?.parseAs<EncryptedPayloadDto>()
            ?: return document.select("div#chapter-content > img, div#chapter-content canvas[data-enc]").toPages()
        val initMangaData = scripts.first { "\"decryption_key\"" in it }.objectLiteral().parseAs<InitMangaDataDto>()
        val key = if (payload.salt != null) {
            passphraseKey(initMangaData.decryptionKey, payload.salt)
        } else {
            fetchChapterKey(payload, initMangaData.nonce, chapterUrl)
        }
        val content = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(payload.ciphertext)
            .aesDecrypt(aesCbc(key, payload.initVector.decodeHex()))
            .decodeToString()

        return Jsoup.parseBodyFragment(content, baseUrl).select("img, canvas[data-enc]").toPages()
    }

    private suspend fun getProtectedPages(gallery: Element, scripts: List<String>, chapterUrl: String): List<Page> {
        val vault = scripts.first { "admin-ajax" in it && "\"nonce\"" in it }.objectLiteral().parseAs<ImageVaultDto>()
        val chapterId = gallery.attr("data-cid")
        val body = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("action", "imip_gate_unlock")
            .addFormDataPart("cid", chapterId)
            .addFormDataPart("nonce", vault.nonce)
            .addFormDataPart("tok", vault.tok)
            .addFormDataPart("p", ImageProtector.proof(vault.tok, chapterId))
            .addFormDataPart("e", gallery.attrOrNull("data-e") ?: "0")
            .addFormDataPart("g", gallery.attr("data-g"))
            .build()
        val gate = client.post(vault.url, Fetch.XHR.from(chapterUrl), body).parseAs<ImageKeyResponseDto>().data
        val (key, imageUrls) = ImageProtector.unlock(gate, vault.tok, chapterId)

        return imageUrls.mapIndexed { i, url ->
            Page(i, imageUrl = url.toHttpUrl().newBuilder().fragment("$IMAGE_KEY_FRAGMENT$key").build().toString())
        }
    }

    private fun decryptImage(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val key = request.url.fragment?.takeIf { it.startsWith(IMAGE_KEY_FRAGMENT) }?.removePrefix(IMAGE_KEY_FRAGMENT)
            ?: return chain.proceed(request)
        val response = chain.proceed(request)
        if (!response.isSuccessful) return response

        // The real image header sits at the end of the file, so the whole body is needed
        val data = response.body.use { body -> Buffer().apply { writeAll(body.source()) } }
        val image = ImageProtector.decrypt(data, key, response.body.contentType()) ?: throw IOException(intl["image_decrypt_failed"])
        return response.newBuilder().body(image).build()
    }

    // Reader data is in inline scripts or base64 data: scripts
    private fun Document.scriptContents(): List<String> = select("script").map { script ->
        script.attr("src").substringAfter("base64,", "").takeIf { it.isNotEmpty() }
            ?.let { Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(it).decodeToString() }
            ?: script.data()
    }

    private fun String.objectLiteral(): String = substring(indexOf('{'), lastIndexOf('}') + 1)

    private fun passphraseKey(decryptionKey: String, salt: String): ByteArray {
        val passphrase = Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(decryptionKey).decodeToString()
        val spec = PBEKeySpec(passphrase.toCharArray(), salt.decodeHex(), 999, 256)
        return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA512").generateSecret(spec).encoded
    }

    private suspend fun fetchChapterKey(payload: EncryptedPayloadDto, nonce: String?, chapterUrl: String): ByteArray {
        var response = postChapterKey(payload, nonce, chapterUrl)
        // Site reader resends with the token after its "Load chapter" button, which takes clicks 300 ms after it shows
        val token = response.data?.token
        if (response.code == "imc_challenge_required" && token != null) {
            delay(500.milliseconds)
            response = postChapterKey(payload, nonce, chapterUrl, token)
        }
        val key = response.key ?: throw Exception(
            when (response.code) {
                "imc_rate_limited" -> intl["rate_limited"]
                else -> intl["open_in_webview"] + response.code?.let { " ($it)" }.orEmpty()
            },
        )
        return key.decodeHex()
    }

    private suspend fun postChapterKey(
        payload: EncryptedPayloadDto,
        nonce: String?,
        chapterUrl: String,
        challengeToken: String = "",
    ): ChapterKeyResponseDto {
        val keyHeaders = headersBuilder().apply {
            if (!nonce.isNullOrEmpty()) set("X-WP-Nonce", nonce)
        }.build()
        val body = ChapterKeyRequestDto(
            chapterId = payload.chapterId!!,
            epoch = payload.epoch!!,
            grant = payload.grant!!,
            // Site's headless check report for a clean browser
            verdict = "pass",
            score = 0,
            codes = emptyList(),
            challengeToken = challengeToken,
        ).toJsonRequestBody()
        val response = client.post(
            siteUrl("wp-json/initmanga/v1/chapter-key").build(),
            keyHeaders,
            Fetch.XHR.from(chapterUrl),
            body,
            ensureSuccess = false,
        )
        if (response.body.contentType()?.subtype != "json") {
            response.close()
            throw HttpException(response.code)
        }
        val result = response.parseAs<ChapterKeyResponseDto>()
        // Site reader retries without the nonce when it has expired
        if (nonce.isNullOrEmpty() || result.code != "rest_cookie_invalid_nonce") return result
        return postChapterKey(payload, nonce = null, chapterUrl, challengeToken)
    }

    private fun Elements.toPages(): List<Page> = mapNotNull { element ->
        when (element.tagName()) {
            // Site's initMangaResolveImgSrc
            "canvas" -> Base64.Mime.withPadding(Base64.PaddingOption.PRESENT_OPTIONAL).decode(element.attr("data-enc")).reversedArray().decodeToString()
            else -> element.imgAttr()
        }
    }.mapIndexed { i, imageUrl -> Page(i, imageUrl = imageUrl) }

    private fun Element.imgAttr(): String? = sequenceOf("data-original-src", "data-src", "src")
        .map { absUrl(it) }
        .firstOrNull { it.isNotEmpty() && !it.startsWith("data:") }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement {
        val document = client.get(siteUrl(mangaUrlDirectory).addPathSegment("").build(), Fetch.DOCUMENT).asJsoup()
        return document.select("ul.uk-list.uk-text-small a")
            .map { GenreData(it.ownText(), it.absUrl("href").toHttpUrl().encodedPath) }
            .toJsonElement()
    }

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<GenreData>>().orEmpty()
        if (genres.isEmpty()) return FilterList()
        val options = listOf(allGenresLabel to null) + genres.map { it.name to it.path }
        return FilterList(GenreFilter(genreFilterName, options))
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_HIDE_LOCKED_KEY
            title = intl["pref_hide_locked"]
            setDefaultValue(PREF_HIDE_LOCKED_DEFAULT)
        }.also(screen::addPreference)
    }

    companion object {
        private const val PREF_HIDE_LOCKED_KEY = "pref_hide_locked_chapters"
        private const val PREF_HIDE_LOCKED_DEFAULT = false
        private const val SEARCH_PAGE_SIZE = 10
        private const val POST_ID_MEMO = "postId"
        private const val IMAGE_KEY_FRAGMENT = "imip="
        private val POST_ID_REGEX = Regex("""postid-(\d+)""")
        private val LD_STATUS_REGEX = Regex(""""name":"status","value":"([a-z_]+)"""")
        private val chapterDateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT)
    }
}
