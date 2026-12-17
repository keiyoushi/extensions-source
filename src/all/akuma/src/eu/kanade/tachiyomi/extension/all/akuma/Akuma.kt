package eu.kanade.tachiyomi.extension.all.akuma

import android.content.SharedPreferences
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.post
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.source.model.UpdateStrategy
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.languageTag
import keiyoushi.utils.parseAs
import keiyoushi.utils.toMangaLanguage
import keiyoushi.utils.tryParseDateTime
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.Headers
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.jsoup.nodes.Document
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class Akuma :
    KeiSource(),
    ConfigurableSource {

    override val altTitlesHeading = "Full titles"

    private val akumaLang: String
        get() = when (lang) {
            "en" -> "english"
            "id" -> "indonesian"
            "jv" -> "javanese"
            "ca" -> "catalan"
            "ceb" -> "cebuano"
            "cs" -> "czech"
            "da" -> "danish"
            "de" -> "german"
            "et" -> "estonian"
            "es" -> "spanish"
            "eo" -> "esperanto"
            "fr" -> "french"
            "it" -> "italian"
            "hi" -> "hindi"
            "hu" -> "hungarian"
            "nl" -> "dutch"
            "pl" -> "polish"
            "pt" -> "portuguese"
            "vi" -> "vietnamese"
            "tr" -> "turkish"
            "ru" -> "russian"
            "uk" -> "ukrainian"
            "ar" -> "arabic"
            "ko" -> "korean"
            "zh" -> "chinese"
            "ja" -> "japanese"
            else -> lang
        }

    override val supportsLatest = false

    private var nextHash: String? = null

    private var storedToken: String? = null

    private val ddosGuardIntercept = DDosGuardInterceptor(network.client)

    private val dateFormat = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT)

    override fun OkHttpClient.Builder.configureClient() = apply {
        addInterceptor(ddosGuardIntercept)
        // The site refuses searches less than 2 seconds apart
        rateLimit(1, 2.seconds) { it.queryParameter("q") != null }
        rateLimit(2)
    }

    private val preferences: SharedPreferences by getPreferencesLazy()

    private val displayFullTitle: Boolean get() = preferences.getBoolean(PREF_TITLE, false)

    private val shortenTitleRegex = Regex("""(\[[^]]*]|[({][^)}]*[)}])""")

    private fun displayTitle(fullTitle: String): String {
        val title = fullTitle.replace("\"", "")
        return if (displayFullTitle) title else title.replace(shortenTitleRegex, "").trim().ifEmpty { title }
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = PREF_TITLE
            title = "Display manga title as full title"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    override suspend fun getPopularMangaList(page: Int) = getSearchMangaList(page, "", FilterList())

    override suspend fun getLatestMangaList(page: Int) = throw UnsupportedOperationException()

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val finalQuery = mutableListOf<String>()

        if (query.isNotBlank()) {
            finalQuery.add(query.trim())
        }
        if (lang != "all") {
            finalQuery.add("language:$akumaLang$")
        }
        filters.forEach { filter ->
            when (filter) {
                is TextFilter -> {
                    filter.state.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach {
                        val exclude = if (it.startsWith("-")) "-" else ""
                        finalQuery.add("$exclude${filter.tag}:\"${it.removePrefix("-").trim()}\"")
                    }
                }

                is OptionFilter -> {
                    if (filter.state > 0) finalQuery.add("opt:${filter.getValue()}")
                }

                is CategoryFilter -> {
                    filter.state.forEach {
                        when {
                            it.isIncluded() -> finalQuery.add("category:\"${it.name}\"")
                            it.isExcluded() -> finalQuery.add("-category:\"${it.name}\"")
                        }
                    }
                }

                else -> {}
            }
        }

        val url = baseUrl.toHttpUrl().newBuilder().apply {
            if (page == 1) {
                nextHash = null
            } else {
                addQueryParameter("cursor", nextHash)
            }

            setQueryParameter("q", finalQuery.joinToString(" "))
        }.build()

        val response = try {
            searchRequest(url)
        } catch (e: HttpException) {
            if (e.code != 419) throw e
            storedToken = null
            searchRequest(url)
        }

        return parseSearch(response)
    }

    // The site's view switch, which answers with the listing in thumbnail view
    private suspend fun searchRequest(url: HttpUrl): Response {
        val payload = FormBody.Builder()
            .add("view", "3")
            .build()

        return client.post(url, ajaxHeaders(getToken()), Fetch.XHR, payload)
    }

    private suspend fun getToken(): String = storedToken
        ?: client.get(baseUrl, Fetch.DOCUMENT).asJsoup().csrfToken().also { storedToken = it }

    private fun Document.csrfToken(): String = selectFirst("head meta[name=csrf-token]")!!.attr("content")

    private fun ajaxHeaders(token: String): Headers = headersBuilder()
        .set("X-CSRF-TOKEN", token)
        .set("X-Requested-With", "XMLHttpRequest")
        .build()

    private fun parseSearch(response: Response): MangasPage {
        val document = response.asJsoup()

        if (document.text().contains("Max keywords of 3 exceeded.")) {
            throw Exception("Login required for more than 3 filters")
        } else if (document.text().contains("Max keywords of 8 exceeded.")) {
            throw Exception("Only max of 8 filters are allowed")
        }

        val mangas = document.select(".post-loop li").map { element ->
            SManga(
                url = element.selectFirst("a[href*=/g/]")!!.absUrl("href").toHttpUrl().encodedPath,
                title = displayTitle(element.selectFirst(".overlay-title")!!.text()),
                thumbnailUrl = element.selectFirst("img")?.attrOrNull("abs:src"),
            )
        }

        val nextUrl = document.selectFirst(".page-item a[rel=next]")?.absUrl("href")

        nextHash = nextUrl?.toHttpUrl()?.queryParameter("cursor")

        return MangasPage(mangas, !nextHash.isNullOrEmpty())
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "g") return null
        val id = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        val mangaUrl = "/g/$id"
        return mangaDetailsParse(client.get(baseUrl.toHttpUrl().resolve(mangaUrl)!!, Fetch.DOCUMENT).asJsoup(), mangaUrl).apply {
            initialized = true
        }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        return SMangaUpdate(
            manga = mangaDetailsParse(document, manga.url),
            chapters = chapterListParse(document, manga.url),
        )
    }

    private fun mangaDetailsParse(document: Document, url: String): SManga {
        val fullTitle = document.selectFirst(".entry-title")!!.text()
        val males = document.select(".male~.value").map { "${it.text()} ♂" }
        val females = document.select(".female~.value").map { "${it.text()} ♀" }
        val others = document.select(".other~.value").map { "${it.text()} ◊" }
        val languages = document.select(".language~.value").eachText()

        return SManga(
            url = url,
            title = displayTitle(fullTitle),
            thumbnailUrl = document.selectFirst(".img-thumbnail")?.attrOrNull("abs:src"),
            author = document.select(".group~.value").eachText().joinToString().ifEmpty { null },
            artist = document.select(".artist~.value").eachText().joinToString().ifEmpty { null },
            genres = (males + females + others),
            description = MarkdownDescription.Builder()
                .field("Language", languages)
                .field("Category", document.selectFirst(".info-list .value")?.text())
                .build(),
            altTitles = listOfNotNull(fullTitle, document.selectFirst(".entry-title + span")?.text()),
            language = if (lang == "all") {
                languages.mapNotNull { languageTag(it) }.toMangaLanguage()
            } else {
                null
            },
            extraInfo = listOf(
                SManga.ExtraInfo("Pages", document.selectFirst(".pages .value")?.text()),
                SManga.ExtraInfo("Upload Date", document.selectFirst(".date .value > time")?.text()?.let { "$it UTC" }),
                SManga.ExtraInfo("Parodies", document.select(".parody~.value").eachText()),
                SManga.ExtraInfo("Characters", document.select(".character~.value").eachText()),
            ),
            updateStrategy = UpdateStrategy.ONLY_FETCH_ONCE,
        )
    }

    private fun chapterListParse(document: Document, mangaUrl: String): List<SChapter> = listOf(
        SChapter(
            url = "$mangaUrl/1",
            name = "Chapter",
            chapterNumber = 1f,
            dateUpload = dateFormat.tryParseDateTime(document.selectFirst(".date .value > time")?.attr("datetime"), ZoneOffset.UTC),
        ),
    )

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup()
        val script = document.selectFirst("script:containsData(img_prt)")!!.data()
        val readerUrl = readerUrlRegex.find(script)!!.groupValues[1]
        val imageBase = imageBaseRegex.find(script)!!.groupValues[1]

        // img_lst holds only the first pages; rdr_ajx answers with every file name
        val images = client.post(readerUrl, ajaxHeaders(document.csrfToken()), Fetch.XHR.from(chapterUrl), EMPTY_BODY)
            .parseAs<List<String>>()

        return images.mapIndexed { index, name -> Page(index, imageUrl = "$imageBase/$name") }
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    companion object {
        private const val PREF_TITLE = "pref_title"
        private val EMPTY_BODY = ByteArray(0).toRequestBody()
        private val readerUrlRegex = Regex("""\brdr_ajx\s*=\s*"([^"]+)"""")
        private val imageBaseRegex = Regex("""\bimg_prt\s*=\s*"([^"]+)"""")
    }
}
