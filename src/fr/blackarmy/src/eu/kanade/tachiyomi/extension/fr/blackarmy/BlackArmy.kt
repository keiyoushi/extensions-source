package eu.kanade.tachiyomi.extension.fr.blackarmy

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.parseCount
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.tryParseDate
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Source
abstract class BlackArmy :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getRadar(page) {
        addQueryParameter("r_sort", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getRadar(page) {
        addQueryParameter("r_sort", "latest")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getRadar(page) {
        // Titles are written with a typographic apostrophe
        if (query.isNotEmpty()) addQueryParameter("r_search", query.replace('\'', '’'))
        filters.filterIsInstance<SelectFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getRadar(page: Int, block: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments(if (page == 1) "radar/" else "radar/page/$page/")
            .apply(block)
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select(".radar-card").map {
            SManga(
                url = it.selectFirst("a.radar-cover-wrap")!!.absUrl("href").toHttpUrl().pathSegments[1],
                title = it.selectFirst(".radar-manga-title")!!.text(),
                thumbnailUrl = it.selectFirst(".radar-cover-wrap img")?.absUrl("src")?.replace(THUMBNAIL_SIZE_REGEX, ""),
            )
        }

        return MangasPage(mangas, document.selectFirst(".radar-pagination a.next") != null)
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}/"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/?p=${chapter.url}"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val mangaUrl = when {
            url.pathSegments[0] == "manga" -> url
            url.pathSegments[0] == "chapitre" || url.queryParameter("p") != null -> client.get(url, Fetch.DOCUMENT).asJsoup().selectFirst("a.nav-manga-title")!!.absUrl("href").toHttpUrl()
            else -> return null
        }
        val slug = mangaUrl.pathSegments.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null

        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document))
    }

    private fun parseDetails(document: Document, slug: String): SManga {
        val type = document.selectFirst(".badge-type-main")?.text()
        val facts = document.select(".serie-meta-grid .meta-group")
            .associate { it.selectFirst(".meta-label")?.text() to it.selectFirst(".meta-value")?.text() }

        return SManga(
            url = slug,
            title = document.selectFirst("h1.serie-title")!!.text(),
            altTitles = document.select(".serie-alt-title").map { it.text() },
            thumbnailUrl = document.selectFirst("meta[property=og:image]")?.absUrl("content"),
            author = facts["Auteur"]?.takeIf { it != UNKNOWN_NAME },
            artist = facts["Artiste"]?.takeIf { it != UNKNOWN_NAME },
            status = when (document.selectFirst(".stat-item:has(.fa-clock)")?.text()) {
                "En cours" -> SManga.Status.ONGOING
                "Terminé" -> SManga.Status.COMPLETED
                "Hiatus" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = when (type) {
                "Manga" -> "ja"
                "Manhwa" -> "ko"
                "Manhua" -> "zh"
                else -> null
            },
            rating = document.selectFirst("#global-rating")?.text()?.let(::parseRating),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#synopsis-content"))
                .build(),
            genres = (listOfNotNull(type) + document.select(".genre-link").map { it.text() }).distinct(),
            extraInfo = listOf(SManga.ExtraInfo("Sortie", facts["Sortie"])),
            stats = SManga.Stats(views = document.selectFirst(".stat-item:has(.fa-eye)")?.text()?.parseCount()),
        )
    }

    private fun parseRating(text: String): SManga.Rating? {
        val (value, votes) = RATING_REGEX.find(text)?.destructured ?: return null
        if (votes == "0") return null

        return SManga.Rating.of(value.toDouble(), max = 5, votes = votes.toInt())
    }

    private fun parseChapters(document: Document): List<SChapter> {
        val showLocked = preferences.getBoolean(SHOW_LOCKED_PREF, false)

        return document.select("a.chapter-card").mapNotNull {
            val isLocked = it.selectFirst(".chapter-vip-badge") != null
            if (isLocked && !showLocked) return@mapNotNull null

            SChapter(
                url = it.absUrl("href").toHttpUrl().queryParameter("p")!!,
                name = it.selectFirst(".chapter-card-title")!!.ownText(),
                dateUpload = DATE_FORMAT.tryParseDate(it.selectFirst(".chapter-card-date")?.text(), SITE_ZONE),
                contentAccess = if (isLocked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
            )
        }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val script = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().selectFirst("script:containsData(check_chapter)")!!.data()
        val body = FormBody.Builder()
            .add("action", "check_chapter")
            .add("chapitre_id", chapter.url)
            .add("nonce", NONCE_REGEX.find(script)!!.groupValues[1])
            .build()
        val reader = client.post("$baseUrl/wp-admin/admin-ajax.php", Fetch.XHR.from(chapterUrl), body).parseAs<ReaderResponseDto>().data
        if (reader.locked) throw Exception("Chapitre réservé aux VIP (déclassification dans : ${reader.unlockDate}). Connectez-vous via WebView si vous êtes VIP")

        return reader.images.mapIndexed { index, image -> Page(index, imageUrl = image) }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/radar/", Fetch.DOCUMENT).asJsoup()
        // Text novels, listed without chapters
        .select("select[name=r_genre] option:not([value=''], [value=novel])")
        .map { it.text() to it.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>()

        return FilterList(listOfNotNull(SortFilter(), StatusFilter(), genres?.let(::GenreFilter)))
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "Afficher les chapitres VIP"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_LOCKED_PREF = "show_locked"
        private const val UNKNOWN_NAME = "Inconnu"

        private val THUMBNAIL_SIZE_REGEX = Regex("""-\d+x\d+(?=\.\w+$)""")
        private val RATING_REGEX = Regex("""([\d.]+)/5 \((\d+)\)""")
        private val NONCE_REGEX = Regex("""'check_chapter'.*?'nonce', '(\w+)'""", RegexOption.DOT_MATCHES_ALL)
        private val DATE_FORMAT = DateTimeFormatter.ofPattern("MMMM d, yyyy", Locale.FRENCH)
        private val SITE_ZONE = ZoneId.of("Europe/Paris")
    }
}
