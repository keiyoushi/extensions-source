package eu.kanade.tachiyomi.extension.all.honeytoon

import android.content.SharedPreferences
import android.widget.Toast
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.lib.i18n.Intl
import keiyoushi.network.Fetch
import keiyoushi.network.addCookie
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.getUrlWithoutDomain
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.Serializable
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okio.IOException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Honeytoon :
    KeiSource(),
    ConfigurableSource {

    private val siteLangPath: String get() = if (lang == "pt-BR") "pt" else lang

    private val langPath: String get() = if (lang == "en") "" else "/$siteLangPath"

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val isAdultContentEnabled: Boolean
        get() = preferences.getBoolean(PREF_ADULT_KEY, false)

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor { chain ->
            if (chain.request().url.fragment == "locked") {
                throw IOException(intl["chapter_locked_warning"])
            }
            chain.proceed(chain.request())
        }
        addInterceptor(ScrambledImageInterceptor())
        addCookie { listOf("eighteen" to if (isAdultContentEnabled) "1" else "0") }
        rateLimit(3, 1.seconds)
    }

    private val intl = Intl(
        language = lang,
        baseLanguage = "en",
        availableLanguages = setOf("en", "pt-BR"),
        classLoader = this::class.java.classLoader!!,
    )

    // Popular

    override suspend fun getPopularMangaList(page: Int): MangasPage = mangaParse(client.get("$baseUrl$langPath/ranking", Fetch.DOCUMENT).asJsoup(), ".section.popular")

    // Latest

    override suspend fun getLatestMangaList(page: Int): MangasPage = mangaParse(client.get("$baseUrl$langPath/ranking", Fetch.DOCUMENT).asJsoup(), ".section.new")

    // Search

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        // Keep only this language's own comic links; an episode link resolves to its series.
        val segments = url.encodedPath.removePrefix("$langPath/").split('/')
        if (segments.getOrNull(0) != "comic" || segments.getOrNull(1).isNullOrEmpty()) return null
        val mangaUrl = "$langPath/comic/${segments[1]}"

        val document = client.get("$baseUrl$mangaUrl", Fetch.DOCUMENT).asJsoup()
        return SManga(
            url = mangaUrl,
            title = document.selectFirst("h1")!!.text(),
            // The manga page has really large cover images,
            // so covers from 'popular', 'latest' and 'search' are prioritized everywhere else.
            thumbnailUrl = document.selectFirst(".comic-book-img img, .ui-poster-rail__covers img")!!.absUrl("src"),
            initialized = true,
        ).apply { parseDetails(document) }
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val form = FormBody.Builder()
            .add("query", query)
            .build()

        val mangas = client.post("$baseUrl$langPath/api/comic/search", headers, Fetch.XHR, form).parseAs<List<SearchDto>>().map {
            SManga(
                url = it.link,
                title = Jsoup.parseBodyFragment(it.title).selectFirst("body")!!.ownText(),
                thumbnailUrl = "https://pic.honeytoon.com/${it.image}",
            )
        }

        return MangasPage(mangas, hasNextPage = false)
    }

    // Details & Chapters

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val dateFormat = dateFormat

        val chapterList = document.select(".comic-list-items > a")
            .mapIndexed { index, element ->
                val isLocked = element.hasClass("comic-list__item--lock")
                SChapter(
                    url = getUrlWithoutDomain(if (isLocked) "${document.location()}/$index#locked" else element.absUrl("href")),
                    name = element.selectFirst(".comic-list__title-desc, .ui-type-title-12-bold")!!.text(),
                    dateUpload = dateFormat.tryParseDate(element.selectFirst(".comic-list__title-date")?.text()),
                    thumbnail = SChapter.Thumbnail(element.selectFirst("img")!!.absUrl("src"), 5.0 / 3),
                    contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
                )
            }.reversed()

        return SMangaUpdate(manga.apply { parseDetails(document) }, chapterList)
    }

    private fun SManga.parseDetails(document: Document) {
        title = document.selectFirst("h1")!!.text()
        author = document.select(".comic-book__story-art a, .ui-pill--creator").joinToString { it.text() }
        status = when {
            document.selectFirst(".comic-book-content .label__item--complete, .comic-page[data-completed=1]") != null -> SManga.Status.COMPLETED
            document.selectFirst(".comic-book-content .label__item--dayofpublication, .comic-page[data-completed=0]") != null -> SManga.Status.ONGOING
            else -> SManga.Status.UNKNOWN
        }
        contentRating = if (document.selectFirst("[data-comic-eighteen=true]") != null) SManga.ContentRating.Adults else null
        rating = SManga.Rating.of(
            document.selectFirst(".comic-book__rating-stars-rating, .ui-rating-badge:not([hidden])")?.text()?.substringBefore("/")?.toDoubleOrNull(),
            max = 5,
        )
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".comic-book__desc .all-desc, #comic-story-description"))
            .build()
        genres = document.select(".comic-book-content a[href*=genre], .comic-tag, .ui-pill--genre, .ui-pill--tag").map { it.text().removePrefix("#") }
    }

    // Pages

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        return document.select(".single__item img, .comic-canvas-scramble").mapIndexed { index, element ->
            when (element.tagName()) {
                "img" -> Page(index, imageUrl = element.imgSrc())
                else -> Page(index, imageUrl = "$baseUrl/api/common/resource/sync?t=${element.attr("data-token")}")
            }
        }
    }

    private fun Element.imgSrc() = when {
        hasAttr("data-src") -> absUrl("data-src")
        else -> absUrl("src")
    }

    // Settings

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_ADULT_KEY
            title = intl["switch_adult_title"]
            summary = intl["switch_adult_summary"]
            setDefaultValue(false)
            setOnPreferenceChangeListener { _, _ ->
                Toast.makeText(screen.context, intl["switch_adult_toast"], Toast.LENGTH_LONG).show()
                true
            }
        }.also(screen::addPreference)
    }

    // Utils

    private fun mangaParse(document: Document, cssSelector: String): MangasPage {
        val mangas = document.select("$cssSelector .preview-card__link").map { element ->
            SManga(
                url = getUrlWithoutDomain(element.absUrl("href")),
                title = element.selectFirst(".preview-card__title")!!.text(),
                thumbnailUrl = element.selectFirst(".preview-card__image")!!.absUrl("src"),
            )
        }
        return MangasPage(mangas, hasNextPage = false)
    }

    private val dateFormat: DateTimeFormatter
        get() = DateTimeFormatterBuilder()
            .parseCaseInsensitive()
            .appendPattern("MMMM d , yyyy")
            .toFormatter(Locale.forLanguageTag(lang))

    @Serializable
    class SearchDto(
        val title: String,
        val image: String,
        val link: String,
    )

    companion object {
        private const val PREF_ADULT_KEY = "prefAdultKey"
    }
}
