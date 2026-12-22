package eu.kanade.tachiyomi.extension.es.nartag

import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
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
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.attrOrNull
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import keiyoushi.utils.tryParse
import kotlinx.serialization.json.JsonElement
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.jsoup.nodes.Document
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

@Source
abstract class Rncalation :
    KeiSource(),
    ConfigurableSource {
    private val preferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = rateLimit(2, 1.seconds).addInterceptor { chain ->
        val response = chain.proceed(chain.request())
        // Without the mv_ck cookie the site serves a JS page that sets it and reloads; the cookie is saved by now, so retry once
        if (response.header("Set-Cookie")?.startsWith("mv_ck=") == true && response.peekBody(4096).string().contains("mv-verifying")) {
            response.close()
            chain.proceed(chain.request())
        } else {
            response
        }
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter()))

    override suspend fun getLatestMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList(SortFilter(state = 1)))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$baseUrl/library".toHttpUrl().newBuilder().apply {
            if (query.isNotEmpty()) addQueryParameter("q", query)
            // Parameters in the order of the site's own links; any other order is redirected
            filters.filterIsInstance<SelectFilter>().forEach { filter ->
                filter.selected?.let { addQueryParameter(filter.param, it) }
            }
            addQueryParameter("sort", sortOptions[filters.firstInstance<SortFilter>().state].second)
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        return parseMangaList(client.get(url, Fetch.DOCUMENT).asJsoup())
    }

    private fun parseMangaList(document: Document): MangasPage {
        val mangas = document.select(".lib-grid a.comic-card").mapNotNull { element ->
            val type = element.selectFirst("span.absolute.top-2.left-2")?.text()
            if (type != null && type.contains("Novel", ignoreCase = true)) {
                return@mapNotNull null
            }
            SManga(
                url = element.absUrl("href").toHttpUrl().encodedPath,
                title = element.selectFirst("p.leading-snug")!!.text(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("nav.lib-pagination > a:last-child") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.size < 2 || url.pathSegments[0] != "comics") return null
        return fetchMangaDetails(SManga(url = "/comics/${url.pathSegments[1]}", title = "")).apply { initialized = true }
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga) else chapters },
    )

    private suspend fun fetchMangaDetails(manga: SManga): SManga {
        val document = client.get(getMangaUrl(manga), Fetch.DOCUMENT).asJsoup()
        val info = document.select(".flex.items-baseline.justify-between.gap-2").associate { row ->
            row.child(0).text() to row.children().getOrNull(1)?.text()
        }
        val statusText = info["Estado"]
        return SManga(
            url = manga.url,
            title = document.selectFirst("div.comic-page-wrap h1")!!.text(),
            thumbnailUrl = document.selectFirst("div.comic-page-wrap img[fetchpriority=high]")?.absUrl("src"),
            author = info["Autor"],
            artist = info["Arte"],
            status = statusText?.lowercase()?.let {
                when {
                    "emisión" in it || "curso" in it -> SManga.Status.ONGOING
                    "completado" in it || "finalizado" in it -> SManga.Status.COMPLETED
                    "pausa" in it -> SManga.Status.ON_HIATUS
                    "cancelado" in it -> SManga.Status.CANCELLED
                    else -> null
                }
            } ?: SManga.Status.UNKNOWN,
            description = MarkdownDescription.Builder()
                .description(document.selectFirst("#comic-description"))
                .build(),
            rating = SManga.Rating.of(document.selectFirst("#global-rating-badge")?.text()?.removeSurrounding("(", ")")?.toDoubleOrNull(), max = 10),
            genres = document.select("span.inline-flex.items-center.rounded").map { it.text() }.filter { it != statusText } +
                info["Géneros"]?.split(",")?.map { it.trim() }.orEmpty(),
        )
    }

    private suspend fun fetchChapterList(manga: SManga): List<SChapter> {
        val showLocked = preferences.getBoolean(SHOW_LOCKED_PREF, false)
        val allChapters = mutableListOf<SChapter>()
        var hiddenLocked = false
        var page = 1
        do {
            val url = getMangaUrl(manga).toHttpUrl().newBuilder()
                .addPathSegment("chapters")
                .addQueryParameter("page", page.toString())
                .build()
            val response = client.get(url, Fetch.DOCUMENT)
            val currentPage = response.header("x-page")?.toIntOrNull()
            val totalPages = response.header("x-pages")?.toIntOrNull()

            val rows = response.asJsoup().select("a[data-chapter-id], button[data-chapter-id][data-cuty-unlock=1]")
            rows.forEach { row ->
                val locked = row.tagName() == "button"
                if (locked && !showLocked) {
                    hiddenLocked = true
                    return@forEach
                }
                val label = row.attrOrNull("data-chapter-label")!!
                val versionRow = row.closest("[data-chgroup-version-row]")
                allChapters += SChapter(
                    url = if (locked) {
                        getMangaUrl(manga).toHttpUrl().newBuilder()
                            .addQueryParameter("chapter", row.attr("data-chapter-id"))
                            .build()
                            .let { "${it.encodedPath}?${it.encodedQuery}" }
                    } else {
                        row.absUrl("href").toHttpUrl().encodedPath
                    },
                    name = label,
                    number = row.attr("data-chapter-num").toDoubleOrNull() ?: Double.NaN,
                    contentAccess = if (locked) SChapter.ContentAccess.Locked else SChapter.ContentAccess.Open,
                    scanlators = listOfNotNull(versionRow?.selectFirst("[data-cl-group]")?.text()),
                    dateUpload = Instant.tryParse((versionRow ?: row).selectFirst("[data-ts]")?.attr("data-ts")),
                )
            }

            if (currentPage == null || totalPages == null) break

            page++
        } while (currentPage < totalPages)

        if (allChapters.isEmpty() && hiddenLocked) {
            throw Exception("Todos los capítulos están bloqueados: activa \"Mostrar capítulos bloqueados\" en los ajustes de la fuente")
        }
        return allChapters
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter)
        val readerUrl = chapterUrl.toHttpUrl().queryParameter("chapter")?.let { chapterId ->
            val hash = client.post("$baseUrl/api/chapters/cuty/start", Fetch.XHR.from(chapterUrl), CutyStartRequest(chapterId.toInt()).toJsonRequestBody())
                .parseAs<CutyStartResponse>().hash
                ?: throw Exception("Capítulo bloqueado: desbloquéalo con el anuncio en WebView")
            baseUrl.toHttpUrl().newBuilder().addPathSegments("leer/$hash").build().toString()
        } ?: chapterUrl
        var document = client.get(readerUrl, Fetch.DOCUMENT).asJsoup()
        // The reader is now on another domain behind a 5-second countdown form; submitting it right away is accepted
        document.selectFirst("form#rk_redirect")?.let { form ->
            val body = FormBody.Builder().apply {
                form.select("input[name]").forEach { add(it.attr("name"), it.attr("value")) }
            }.build()
            document = client.post(form.absUrl("action"), Fetch.DOCUMENT.from(readerUrl), body).asJsoup()
        }
        return document.select("img.page-img, .page-wrap img").mapIndexed { index, element ->
            val imageUrl = element.absUrl("data-src").ifEmpty { element.absUrl("src") }
            Page(index, imageUrl = imageUrl)
        }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$baseUrl/library", Fetch.DOCUMENT).asJsoup()
        .select("a[href*=genre=]")
        .mapNotNull { it.absUrl("href").toHttpUrl().queryParameter("genre") }
        .distinct()
        .toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList = FilterList(
        listOfNotNull(
            SortFilter(),
            SelectFilter("Tipo", "type", typeOptions),
            SelectFilter("Estado", "status", statusOptions),
            data?.parseAs<List<String>>()?.let { SelectFilter("Géneros", "genre", it) },
        ),
    )

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = SHOW_LOCKED_PREF
            title = "Mostrar capítulos bloqueados"
            summary = "Capítulos que se desbloquean con un anuncio"
            setDefaultValue(false)
        }.also(screen::addPreference)
    }

    companion object {
        private const val SHOW_LOCKED_PREF = "show_locked_chapters"
    }
}
