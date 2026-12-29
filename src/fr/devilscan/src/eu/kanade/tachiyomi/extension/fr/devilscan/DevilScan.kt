package eu.kanade.tachiyomi.extension.fr.devilscan

import android.content.SharedPreferences
import androidx.preference.CheckBoxPreference
import androidx.preference.PreferenceScreen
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
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document

@Source
abstract class DevilScan :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    // The site answers 429 after about 60 pages in 15 seconds, images aren't counted.
    override fun OkHttpClient.Builder.configureClient() = addInterceptor(ImageInterceptor())
        .rateLimit(3) { !it.encodedPath.startsWith("/uploads/") }

    override suspend fun getPopularMangaList(page: Int): MangasPage = seriesParse("$baseUrl/api/series?sort=popular&page=$page".toHttpUrl())

    // The API's "updated" sort is bumped by page views, but the home page data has every series with its newest
    // chapters. Sorted here because the site puts promoted series first.
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val entries = client.get("$baseUrl/api/accueil", Fetch.XHR).parseAs<HomeDto>().sorties
        return MangasPage(entries.sortedByDescending { it.lastRelease }.map { it.toSManga(baseUrl) }, false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/api/series".toHttpUrl().newBuilder().apply {
            if (query.isNotBlank()) {
                addQueryParameter("search", query)
            } else {
                filters.forEach { filter ->
                    when (filter) {
                        is SortFilter -> filter.toUriPart().takeIf { it.isNotEmpty() && it != "updated" }
                            ?.let { addQueryParameter("sort", it) }
                        is TypeFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                            ?.let { addQueryParameter("types", it) }
                        is StatusFilter ->
                            filter.state
                                .filterIsInstance<StatusCheckBox>()
                                .filter { it.state }
                                .joinToString(",") { it.value }
                                .takeIf { it.isNotEmpty() }
                                ?.let { addQueryParameter("status", it) }
                        is MinChaptersFilter -> filter.toUriPart().takeIf { it.isNotEmpty() }
                            ?.let { addQueryParameter("min_chapters", it) }
                        is PremiumOnlyFilter -> if (filter.state) addQueryParameter("premium", "1")
                        is GenreFilter ->
                            filter.state
                                .filter { it.state }
                                .joinToString(",") { it.name }
                                .takeIf { it.isNotEmpty() }
                                ?.let { addQueryParameter("genres", it) }
                        else -> {}
                    }
                }
            }
            addQueryParameter("page", page.toString())
        }.build()
        return seriesParse(url)
    }

    override val supportsFilterFetching get() = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/api/admin/genres", Fetch.XHR).parseAs<GenresDto>().toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = getDevilScanFilterList(data?.parseAs<GenresDto>()?.genres)

    private suspend fun seriesParse(url: HttpUrl): MangasPage {
        val dto = client.get(url, Fetch.XHR).parseAs<SeriesListDto>()
        val mangas = dto.series.map { it.toSManga(baseUrl) }
        return MangasPage(mangas, dto.hasMore)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments[0] != "manga") return null
        val slug = url.pathSegments.getOrNull(1)?.takeIf { it.isNotEmpty() } ?: return null
        return mangaDetailsParse(client.get("$baseUrl/manga/$slug", Fetch.DOCUMENT).asJsoup()).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val response = client.get(getMangaUrl(manga), Fetch.DOCUMENT)
        val slug = response.request.url.pathSegments.last()
        val document = response.asJsoup()

        return SMangaUpdate(mangaDetailsParse(document), chapterListParse(document, slug))
    }

    private fun mangaDetailsParse(document: Document): SManga {
        val details = document.extractNextJs<DetailsDto> { element ->
            // Other components get a smaller "serie" object
            element is JsonObject && (element["serie"] as? JsonObject)?.contains("alternativeTitles") == true
        } ?: throw Exception("Détails introuvables")

        return details.toSManga(baseUrl, document.extractNextJs<RatingDto>())
    }

    private fun chapterListParse(document: Document, slug: String): List<SChapter> {
        val showPremium = preferences.getBoolean(SHOW_PREMIUM_KEY, SHOW_PREMIUM_DEFAULT)

        return collectChapters(document)
            .distinctBy { it.numero }
            .filter { showPremium || !it.isPremium }
            .sortedByDescending { it.numero }
            .map { it.toSChapter(baseUrl, slug) }
    }

    override val supportsRelatedMangas get() = true

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        .select(".fi-suites a")
        .map {
            SManga(
                url = it.attr("href"),
                title = it.selectFirst("strong")!!.text(),
                // The original cover, as in the listings, instead of the resized one
                thumbnailUrl = baseUrl + it.selectFirst("img")!!.absUrl("src").toHttpUrl().queryParameter("url"),
            )
        }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        // Locked chapters have no reader
        val reader = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).extractNextJs<ReaderDto>() ?: return emptyList()
        if (reader.humain != null) throw Exception("Le site demande une vérification. Lisez ce chapitre dans la WebView.")

        val images = mutableListOf<String>()
        var ticket = reader.depart.billet
        var batch = reader.depart.lot
        while (true) {
            val (urls, nextTicket) = decryptBatch(batch, ticket)
            images += urls
            ticket = nextTicket ?: break
            batch = client.post("$baseUrl/api/lecture", Fetch.XHR, BatchRequestDto(ticket, w = false, n = false).toJsonRequestBody())
                .parseAs<BatchDto>().l
        }

        return images.mapIndexed { i, url -> Page(i, imageUrl = baseUrl + url) }
    }

    /**
     * Collects every chapter object found in the page's Next.js flight data. Walks the whole
     * payload tree (the predicate always returns `false`) collecting each matching object.
     *
     * Early access chapters are in a list of their own, and "avance" is only set there or on references to it.
     */
    private fun collectChapters(document: Document): List<NextChapterDto> {
        val chapters = mutableListOf<NextChapterDto>()
        document.extractNextJs<JsonElement>(
            predicate = { element ->
                if (element is JsonObject && "numero" in element && "date" in element) {
                    chapters.add(element.parseAs<NextChapterDto>())
                }
                false
            },
        )
        return chapters
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        CheckBoxPreference(screen.context).apply {
            key = SHOW_PREMIUM_KEY
            title = "Afficher les chapitres premium"
            summary = "Afficher les chapitres payants dans la liste."
            setDefaultValue(SHOW_PREMIUM_DEFAULT)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_PREMIUM_KEY = "show_premium_chapters"
        private const val SHOW_PREMIUM_DEFAULT = false
    }
}
