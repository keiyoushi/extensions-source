package eu.kanade.tachiyomi.extension.pt.spectralx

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
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import kotlin.time.Instant

@Source
abstract class SpectralX :
    KeiSource(),
    ConfigurableSource {

    private val preferences by getPreferencesLazy()

    override suspend fun getPopularMangaList(page: Int): MangasPage = getLibrary(page) {
        addQueryParameter("sort", "popular")
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage = getLibrary(page) {
        addQueryParameter("sort", "lancamento")
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage = getLibrary(page) {
        // Titles are written with a typographic apostrophe
        if (query.isNotEmpty()) addQueryParameter("q", query.replace('\'', '’'))
        filters.filterIsInstance<QueryFilter>().forEach { it.addTo(this) }
    }

    private suspend fun getLibrary(page: Int, block: HttpUrl.Builder.() -> Unit): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder()
            .addPathSegments("biblioteca/")
            .apply(block)
            .addQueryParameter("page", page.toString())
            .build()
        val document = client.get(url, Fetch.DOCUMENT).asJsoup()
        val mangas = document.select("a.cat-obra").map { it.toSManga(".cat-nome") }

        return MangasPage(mangas, document.selectFirst("a[rel=next]") != null)
    }

    private fun Element.toSManga(titleSelector: String) = SManga(
        url = absUrl("href").toHttpUrl().pathSegments[1],
        title = selectFirst(titleSelector)!!.text(),
        thumbnailUrl = coverUrl(),
    )

    private fun Element.coverUrl() = selectFirst("img:not([src*=placeholder_cover])")?.absUrl("src")

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}/"

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/reader/manga/${chapter.url}/"

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.dropWhile { it != "manga" }.getOrNull(1)?.takeIf(String::isNotEmpty) ?: return null

        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()

        return SMangaUpdate(parseDetails(document, manga.url), parseChapters(document, manga.url))
    }

    private fun parseDetails(document: Document, slug: String): SManga {
        val title = document.selectFirst("h1.ob-titulo")!!.text()
        val facts = document.select(".ob-ficha dt").associate { it.text() to it.nextElementSibling()?.text() }
        val type = facts["Tipo"]

        return SManga(
            url = slug,
            title = title,
            altTitles = document.select(".ob-alternativos li").map { it.text() }.filter { it != title },
            thumbnailUrl = document.selectFirst(".ob-moldura")?.coverUrl(),
            author = facts["Autor"],
            artist = facts["Artista"],
            status = when (facts["Status"]) {
                "Em Andamento" -> SManga.Status.ONGOING
                "Completo" -> SManga.Status.COMPLETED
                "Hiato" -> SManga.Status.ON_HIATUS
                else -> SManga.Status.UNKNOWN
            },
            originalLanguage = if (type == "Pornhwa" || type == "Manhwa") "ko" else null,
            contentRating = SManga.ContentRating.Adults,
            rating = SManga.Rating.of(
                value = document.selectFirst("[data-nota-media]")?.text()?.replace(',', '.')?.toDoubleOrNull(),
                max = 5,
                votes = document.selectFirst("[data-nota-votos]")?.text()?.parseCount(),
            ),
            description = MarkdownDescription.Builder()
                .description(document.selectFirst(".ob-sinopse"), keepNewlines = true)
                .build(),
            genres = (listOfNotNull(type) + document.select(".ob-genero").map { it.text() }).distinct(),
            extraInfo = listOf(SManga.ExtraInfo("Lançamento", facts["Lançamento"])),
            stats = SManga.Stats(
                views = facts["Visualizações"]?.parseCount(),
                followers = facts["Favoritos"]?.parseCount(),
            ),
        )
    }

    private fun parseChapters(document: Document, slug: String): List<SChapter> {
        val showLocked = preferences.getBoolean(SHOW_LOCKED_PREF, false)

        return document.select("a.ob-cap")
            .filter { showLocked || !it.hasAttr("data-trava") }
            .map {
                val number = it.attr("data-numero")

                SChapter(
                    url = "$slug/$number",
                    name = it.selectFirst(".chapter-number")!!.text(),
                    number = number.toDouble(),
                    dateUpload = Instant.tryParse(it.selectFirst("time")?.attr("datetime")),
                    contentAccess = if (it.hasAttr("data-trava")) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
                    stats = SChapter.Stats(views = it.selectFirst(".ob-cap-meta span[title]")?.attr("title")?.parseCount()),
                )
            }
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select("a.obra")
        .map { it.toSManga(".obra-titulo") }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val document = client.get(chapterUrl, Fetch.DOCUMENT).asJsoup().let {
            // Chapters redirect to the series page until the session confirms the 18+ notice
            val notice = it.selectFirst("[data-portao]")
            if (notice != null) confirmAge(notice, chapterUrl) else it
        }

        return document.select(".lt-img").mapIndexed { index, image ->
            Page(index, imageUrl = image.absUrl("data-src"))
        }
    }

    // Redirects back to the page it is sent from
    private suspend fun confirmAge(notice: Element, chapterUrl: String): Document {
        val csrfHeaders = headersBuilder().set("X-CSRFToken", notice.attr("data-csrf")).build()

        return client.post(notice.absUrl("data-confirmar"), csrfHeaders, Fetch.XHR.from(chapterUrl), FormBody.Builder().build()).asJsoup()
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/biblioteca/", Fetch.DOCUMENT).asJsoup()
        .select("[data-genero]")
        .map { it.text() to it.selectFirst("input[name=genre]")!!.attr("value") }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val genres = data?.parseAs<List<Pair<String, String>>>()

        return FilterList(
            listOfNotNull(
                SortFilter(),
                FormatFilter(),
                StatusFilter(),
                NewChapterFilter(),
                RatingFilter(),
                LetterFilter(),
                TextFilter("Autor", "autor"),
                TextFilter("Artista", "artista"),
                TextFilter("Ano, de", "ano_de"),
                TextFilter("Ano, até", "ano_ate"),
                TextFilter("Capítulos, mínimo", "cap_min"),
                TextFilter("Capítulos, máximo", "cap_max"),
                genres?.let { GenreModeFilter() },
                genres?.let(::GenreFilter),
            ),
        )
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "Mostrar capítulos VIP"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_LOCKED_PREF = "show_locked"
    }
}
