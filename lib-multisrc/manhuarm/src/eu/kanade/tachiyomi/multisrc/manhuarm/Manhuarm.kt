package eu.kanade.tachiyomi.multisrc.manhuarm

import android.util.LruCache
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.multisrc.manhuarm.interceptors.ComposedImageInterceptor
import eu.kanade.tachiyomi.multisrc.manhuarm.interceptors.TranslationInterceptor
import eu.kanade.tachiyomi.multisrc.manhuarm.translator.TranslatorEngine
import eu.kanade.tachiyomi.multisrc.manhuarm.translator.bing.BingTranslator
import eu.kanade.tachiyomi.multisrc.manhuarm.translator.google.GoogleTranslator
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.lib.i18n.Intl
import keiyoushi.lib.i18n.Intl.Companion.createDefaultMessageFileName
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
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.toJsonString
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonElement
import okhttp3.CacheControl
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.encodeUtf8
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.io.IOException
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

abstract class Manhuarm :
    KeiSource(),
    ConfigurableSource {

    private val languageDefaults: Language
        get() = when (lang) {
            "ar" -> Language(lang, disableFontSettings = true)
            "fr", "id" -> Language(lang, supportNativeTranslation = true)
            "pt-BR" -> Language(lang, "pt", supportNativeTranslation = true)
            else -> Language(lang)
        }

    private val preferences by getPreferencesLazy()

    private val fontSize get() = preferences.getString(FONT_SIZE_PREF, DEFAULT_FONT_SIZE)!!.toInt()
    private val dialogBoxScale get() = preferences.getString(DIALOG_BOX_SCALE_PREF, languageDefaults.dialogBoxScale.toString())!!.toFloat()
    private val fontName get() = preferences.getString(FONT_NAME_PREF, languageDefaults.fontName)!!
    private val disableWordBreak get() = preferences.getBoolean(DISABLE_WORD_BREAK_PREF, languageDefaults.disableWordBreak)
    private val disableTranslator get() = preferences.getBoolean(DISABLE_TRANSLATOR_PREF, languageDefaults.disableTranslator)
    private val translateSynopsis get() = preferences.getBoolean(TRANSLATE_SYNOPSIS_PREF, languageDefaults.translateSynopsis)
    private val customUserAgent get() = preferences.getString(CUSTOM_UA_PREF, "")!!.trim()

    private val settings: Language
        get() = languageDefaults.copy(
            fontSize = fontSize,
            fontName = fontName,
            dialogBoxScale = dialogBoxScale,
            disableWordBreak = disableWordBreak,
            disableTranslator = disableTranslator,
            translateSynopsis = translateSynopsis,
            disableFontSettings = fontName == DEVICE_FONT,
        )

    private val bingTranslator by lazy { BingTranslator(client) { headers } }
    private val googleTranslator by lazy { GoogleTranslator(client) { headers } }

    private val translator: TranslatorEngine
        get() = when (preferences.getString(TRANSLATOR_PROVIDER_PREF, TRANSLATORS.first())) {
            "Google" -> googleTranslator
            else -> bingTranslator
        }

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = connectTimeout(1.minutes)
        .readTimeout(2.minutes)
        .addInterceptor(TranslationInterceptor({ settings }, { translator }))
        .addInterceptor(ComposedImageInterceptor { settings })
        .addInterceptor(::pageInterceptor)
        .rateLimit(3, 2.seconds) { it.host == BingTranslator.HOST || it.host == GoogleTranslator.HOST }
        .rateLimit(2)

    override fun Headers.Builder.configureHeaders(): Headers.Builder = apply {
        customUserAgent.takeIf(String::isNotEmpty)?.let { set("User-Agent", it) }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = archive(page, "trending")

    override suspend fun getLatestMangaList(page: Int): MangasPage = archive(page, "latest")

    private suspend fun archive(page: Int, sort: String): MangasPage {
        val path = if (page == 1) "/manga/" else "/manga/page/$page/"
        val document = client.get("$baseUrl$path?sort=$sort", Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.parseMangaList(), document.selectFirst("a.next") != null)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addQueryParameter("s", query)
            addQueryParameter("post_type", "wp-manga")
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
            if (page > 1) addQueryParameter("pg", page.toString())
        }.build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        return MangasPage(document.parseMangaList(), document.selectFirst("a.mrm-pager__btn[rel=next]") != null)
    }

    override fun getFilterList(data: JsonElement?) = getFilters()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.takeIf { it.size >= 2 && it[0] == "manga" }?.get(1)?.takeIf(String::isNotEmpty) ?: return null
        val manga = SManga.create().apply { this.url = "/manga/$slug/" }
        return client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup().parseDetails().apply { this.url = manga.url }
    }

    private fun Document.parseMangaList(): List<SManga> = select(".mrm-results__grid .mrm-r-item").map { element ->
        val link = element.selectFirst("a.mrm-r-item__link")!!
        SManga.create().apply {
            setUrlWithoutDomain(link.absUrl("href"))
            title = element.selectFirst(".mrm-r-item__title")?.text() ?: link.attr("title")
            thumbnailUrl = element.selectFirst(".mrm-r-item__art img")?.imageUrl()
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val details = document.parseDetails().apply { url = manga.url }

        val language = settings
        if (fetchDetails && language.translateSynopsis && language.target != language.origin) {
            details.description = details.description?.let { translator.translate(language.origin, language.target, it) }
        }

        val chapterList = document.select("li.wp-manga-chapter").map { element ->
            val link = element.selectFirst("a")!!
            SChapter.create().apply {
                setUrlWithoutDomain(link.absUrl("href"))
                name = link.text()
                dateUpload = parseChapterDate(element.selectFirst(".chapter-release-date")?.text())
            }
        }.filter { language.target == language.origin || it.dateUpload > TRANSLATION_AVAILABILITY }

        return SMangaUpdate(details, chapterList)
    }

    private fun Document.parseDetails() = SManga.create().apply {
        title = selectFirst("h1.mrm-hero__title")!!.text()
        thumbnailUrl = selectFirst(".mrm-hero__cover img")?.imageUrl()
        author = select(".author-content a").eachText().joinToString().ifEmpty { null }
        artist = select(".artist-content a").eachText().joinToString().ifEmpty { null }
        val type = summaryContent("Type")
        genres = buildList {
            addAll(select(".mrm-genres__list a").eachText())
            addAll(select(".tags-content a").eachText())
            type?.let(::add)
        }.distinctBy(String::lowercase)
        originalLanguage = when (type?.lowercase()) {
            "manga" -> "ja"
            "manhwa" -> "ko"
            "manhua" -> "zh"
            else -> null
        }
        description = MarkdownDescription.Builder()
            .description(selectFirst(".summary__content"))
            .build()
        altTitles = selectFirst("#mrm-hero-alt-text")?.text()?.split(ALT_TITLE_SEPARATOR).orEmpty()
        status = when (summaryContent("Status")?.lowercase()) {
            "ongoing" -> SManga.Status.ONGOING
            "completed" -> SManga.Status.COMPLETED
            "canceled" -> SManga.Status.CANCELLED
            "on hold" -> SManga.Status.ON_HIATUS
            else -> SManga.Status.UNKNOWN
        }
    }

    private fun Document.summaryContent(heading: String): String? = select(".post-content_item")
        .firstOrNull { it.selectFirst(".summary-heading")?.text() == heading }
        ?.selectFirst(".summary-content")?.text()

    private fun parseChapterDate(date: String?): Long {
        val value = date?.lowercase() ?: return 0L
        if (value.endsWith(" ago")) {
            val amount = value.substringBefore(" ").toLongOrNull() ?: return 0L
            val unit = when {
                "min" in value -> ChronoUnit.MINUTES
                "hour" in value -> ChronoUnit.HOURS
                "day" in value -> ChronoUnit.DAYS
                "week" in value -> ChronoUnit.WEEKS
                "month" in value -> ChronoUnit.MONTHS
                "year" in value -> ChronoUnit.YEARS
                else -> ChronoUnit.SECONDS
            }
            return ZonedDateTime.now(ZoneOffset.UTC).minus(amount, unit).toInstant().toEpochMilli()
        }
        return DATE_FORMAT.tryParseDate(date)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val session = sessionMutex.withLock { openChapter(chapterUrl) }
        val language = settings
        return session.pages.mapIndexed { index, page ->
            val dialogues = session.dialogues[page.token].orEmpty().filter { it.getTextBy(language).isNotBlank() }
            // Off the site's host, so a reopen from pageInterceptor never waits behind the page loads it blocks
            val imageUrl = HttpUrl.Builder()
                .scheme("https")
                .host(PAGE_HOST)
                .fragment(PageFragment(chapterUrl, index, dialogues).toJsonString())
                .build()
            Page(index, imageUrl = imageUrl.toString())
        }
    }

    private class ChapterSession(
        val chapterUrl: String,
        val keys: ReaderKeys,
        val pages: List<ManifestEntryDto>,
        val dialogues: Map<String, List<Dialog>>,
    ) {
        private val openedAt = TimeSource.Monotonic.markNow()
        val isExpired get() = openedAt.elapsedNow() > SESSION_LIFETIME

        fun imageRequest(request: Request, index: Int): Request {
            val page = pages[index]
            return request.newBuilder()
                .url(keys.endpoint)
                .headers(keys.imageHeaders(request.headers, page))
                .post(ImageRequestDto("img", page.ticket).toJsonRequestBody())
                .fetch(Fetch.XHR.from(chapterUrl))
                .build()
        }

        fun image(response: Response, index: Int): Response {
            if (!response.isSuccessful) return response
            val image = keys.decryptImage(response.body.bytes(), pages[index])
            return response.newBuilder()
                .body(image.asResponseBody(image.imageType()?.toMediaType(), image.size))
                .build()
        }
    }

    private val sessionMutex = Mutex()
    private val chapterSessions = LruCache<String, ChapterSession>(3)

    // Caller holds sessionMutex
    private suspend fun openChapter(chapterUrl: String): ChapterSession {
        // The reader's parameters in the page are single-use
        val document = client.get(chapterUrl, Fetch.DOCUMENT, cacheControl = CacheControl.FORCE_NETWORK).asJsoup()
        val keys = ReaderKeys.from(document)
        val data = client.post(keys.endpoint, keys.initHeaders(headers), Fetch.XHR.from(chapterUrl), keys.initRequest.toJsonRequestBody())
            .parseAs<SealedDto>()
            .let(keys::decryptInit)
        val offset = keys.boxOffset
        val session = ChapterSession(
            chapterUrl = chapterUrl,
            keys = keys,
            pages = data.pages.sortedBy { it.index },
            dialogues = data.ocr.associate { page -> page.token to page.boxes.map { it.toDialog(offset) } },
        )
        chapterSessions.put(chapterUrl, session)
        return session
    }

    // The chapter's live session for pageInterceptor, reopened when expired or rejected
    private suspend fun chapterSession(chapterUrl: String, rejected: ChapterSession? = null): ChapterSession = sessionMutex.withLock {
        chapterSessions[chapterUrl]?.takeIf { it !== rejected && !it.isExpired } ?: openChapter(chapterUrl)
    }

    // Page image: the page's ticket posted with the chapter's keys, decrypted and unshuffled
    private fun pageInterceptor(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != PAGE_HOST) return chain.proceed(request)
        return try {
            val page = request.url.pageFragment()!!
            val session = runBlocking { chapterSession(page.chapter) }
            val response = chain.proceed(session.imageRequest(request, page.index))
            if (response.code != 403) return session.image(response, page.index)
            response.close()
            val reopened = runBlocking { chapterSession(page.chapter, rejected = session) }
            reopened.image(chain.proceed(reopened.imageRequest(request, page.index)), page.index)
        } catch (e: Exception) {
            throw e as? IOException ?: IOException(e.message, e)
        }
    }

    protected fun Element.imageUrl(): String? {
        val key = listOf("data-src", "data-lazy-src", "src").firstOrNull { attr(it).isNotBlank() } ?: return null
        val value = attr(key).trim()
        return when {
            value.startsWith("data:") -> null
            value.startsWith("http") -> value
            else -> absUrl(key)
        }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val language = languageDefaults
        val i18n = Intl(
            language = language.lang,
            baseLanguage = "en",
            availableLanguages = setOf("en", "es", "fr", "id", "it", "pt-BR"),
            classLoader = this::class.java.classLoader!!,
            createMessageFileName = { createDefaultMessageFileName("manhuarm_$it") },
        )

        // Some libreoffice font sizes
        val sizes = arrayOf(
            "12", "13", "14",
            "15", "16", "18",
            "20", "21", "22",
            "24", "26", "28",
            "32", "36", "40",
            "42", "44", "48",
            "54", "60", "72",
            "80", "88", "96",
        )

        val scale = (0..10).map { 1f + it / 10f }

        val fonts = arrayOf(
            i18n["font_name_device_title"] to DEVICE_FONT,
            "Anime Ace" to "animeace2_regular",
            "Comic Neue" to "comic_neue_bold",
            "Coming Soon" to "coming_soon_regular",
        )

        fun ListPreference.toastOnChange(message: (String) -> String) {
            setOnPreferenceChangeListener { _, newValue ->
                val entry = entries[findIndexOfValue(newValue as String)] as String
                Toast.makeText(screen.context, message(entry), Toast.LENGTH_LONG).show()
                true
            }
        }

        ListPreference(screen.context).apply {
            key = FONT_SIZE_PREF
            title = i18n["font_size_title"]
            entries = sizes.map {
                "${it}pt" + if (it == DEFAULT_FONT_SIZE) " - ${i18n["default_font_size"]}" else ""
            }.toTypedArray()
            entryValues = sizes
            summary = "${i18n["font_size_summary"]}\n\t* %s"
            setDefaultValue(DEFAULT_FONT_SIZE)
            toastOnChange { i18n["font_size_message"].format(it) }
        }.also(screen::addPreference)

        ListPreference(screen.context).apply {
            key = DIALOG_BOX_SCALE_PREF
            title = i18n["dialog_box_scale_title"]
            entries = scale.map {
                "${it}x" + if (it == 1f) " - ${i18n["dialog_box_scale_default"]}" else ""
            }.toTypedArray()
            entryValues = scale.map(Float::toString).toTypedArray()
            summary = "${i18n["dialog_box_scale_summary"]}\n\t* %s"
            setDefaultValue(language.dialogBoxScale.toString())
            toastOnChange { i18n["dialog_box_scale_message"].format(it) }
        }.also(screen::addPreference)

        if (!language.disableFontSettings) {
            ListPreference(screen.context).apply {
                key = FONT_NAME_PREF
                title = i18n["font_name_title"]
                entries = fonts.map {
                    it.first + if (it.second == language.fontName) " - ${i18n["default_font_name"]}" else ""
                }.toTypedArray()
                entryValues = fonts.map { it.second }.toTypedArray()
                summary = "${i18n["font_name_summary"]}\n\t* %s"
                setDefaultValue(language.fontName)
                toastOnChange { i18n["font_name_message"].format(it) }
            }.also(screen::addPreference)
        }

        SwitchPreferenceCompat(screen.context).apply {
            key = DISABLE_WORD_BREAK_PREF
            title = "⚠ ${i18n["disable_word_break_title"]}"
            summary = i18n["disable_word_break_summary"]
            setDefaultValue(language.disableWordBreak)
        }.also(screen::addPreference)

        EditTextPreference(screen.context).apply {
            key = CUSTOM_UA_PREF
            title = i18n["custom_user_agent_title"]
            summary = i18n["custom_user_agent_message"]
            setDefaultValue("")
        }.also(screen::addPreference)

        if (language.target == language.origin) {
            return
        }

        if (language.supportNativeTranslation) {
            SwitchPreferenceCompat(screen.context).apply {
                key = DISABLE_TRANSLATOR_PREF
                title = "⚠ ${i18n["disable_translator_title"]}"
                summary = i18n["disable_translator_summary"]
                setDefaultValue(language.disableTranslator)
            }.also(screen::addPreference)
        }

        SwitchPreferenceCompat(screen.context).apply {
            key = TRANSLATE_SYNOPSIS_PREF
            title = i18n["translate_synopsis_title"]
            summary = i18n["translate_synopsis_summary"]
            setDefaultValue(language.translateSynopsis)
        }.also(screen::addPreference)

        if (!disableTranslator || translateSynopsis) {
            ListPreference(screen.context).apply {
                key = TRANSLATOR_PROVIDER_PREF
                title = i18n["translate_dialog_box_title"]
                entries = TRANSLATORS
                entryValues = TRANSLATORS
                summary = "${i18n["translate_dialog_box_summary"]}\n\t* %s"
                setDefaultValue(TRANSLATORS.first())
                toastOnChange { "${i18n["translate_dialog_box_toast"]} '$it'" }
            }.also(screen::addPreference)
        }
    }

    companion object {
        private const val PAGE_HOST = "manhuarm.invalid"

        // The reader's parameters last 900 s
        private val SESSION_LIFETIME = 14.minutes

        // Manhuarm separates them with " / ", Manga MTL with " | "
        private val ALT_TITLE_SEPARATOR = Regex(""" [/|] """)

        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.ENGLISH)

        // Machine translations are only available for chapters released after 2025-09-09
        private const val TRANSLATION_AVAILABILITY = 1757376000000L

        private val TRANSLATORS = arrayOf("Bing", "Google")

        const val DEVICE_FONT = "device:"
        private const val FONT_SIZE_PREF = "fontSizePref"
        private const val FONT_NAME_PREF = "fontNamePref"
        private const val DIALOG_BOX_SCALE_PREF = "dialogBoxScalePref"
        private const val DISABLE_WORD_BREAK_PREF = "disableWordBreakPref"
        private const val DISABLE_TRANSLATOR_PREF = "disableTranslatorPref"
        private const val TRANSLATE_SYNOPSIS_PREF = "translateSynopsisPref"
        private const val TRANSLATOR_PROVIDER_PREF = "translatorProviderPref"
        private const val CUSTOM_UA_PREF = "customUserAgentPref"
        private const val DEFAULT_FONT_SIZE = "28"
    }
}

private val JPEG_MAGIC = "ffd8ff".decodeHex()
private val PNG_MAGIC = "89504e47".decodeHex()
private val GIF_MAGIC = "GIF8".encodeUtf8()
private val RIFF_MAGIC = "RIFF".encodeUtf8()
private val WEBP_MAGIC = "WEBP".encodeUtf8()
private val AVIF_MAGIC = "ftypavif".encodeUtf8()

private fun Buffer.imageType(): String? = when {
    rangeEquals(0, JPEG_MAGIC) -> "image/jpeg"
    rangeEquals(0, PNG_MAGIC) -> "image/png"
    rangeEquals(0, GIF_MAGIC) -> "image/gif"
    rangeEquals(0, RIFF_MAGIC) && rangeEquals(8, WEBP_MAGIC) -> "image/webp"
    rangeEquals(4, AVIF_MAGIC) -> "image/avif"
    else -> null
}
