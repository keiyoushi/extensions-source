package eu.kanade.tachiyomi.extension.en.mangakatana

import android.content.SharedPreferences
import androidx.preference.ListPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.network.HttpException
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.MarkdownDescription
import keiyoushi.utils.asJsoup
import keiyoushi.utils.firstInstance
import keiyoushi.utils.getPreferencesLazy
import keiyoushi.utils.tryParseDate
import kotlinx.coroutines.delay
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.asResponseBody
import org.jsoup.nodes.Document
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.time.Duration.Companion.seconds

@Source
abstract class MangaKatana :
    KeiSource(),
    ConfigurableSource {

    private val preferences: SharedPreferences by getPreferencesLazy()

    override fun OkHttpClient.Builder.configureClient() = addNetworkInterceptor { chain ->
        val originalResponse = chain.proceed(chain.request())
        if (originalResponse.headers("Content-Type").contains("application/octet-stream")) {
            val orgBody = originalResponse.body.source()
            val extension = chain.request().url.pathSegments.last().substringAfterLast(".")
            val newBody = orgBody.asResponseBody("image/$extension".toMediaType())
            originalResponse.newBuilder()
                .body(newBody)
                .build()
        } else {
            originalResponse
        }
    }

    private val imageArrayNameRegex = Regex("""data-src['"],\s*(\w+)""")
    private val imageUrlRegex = Regex("""'([^']*)'""")

    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val document = fetchDocument("$baseUrl/manga/page/$page".toHttpUrl())
        return mangasPageFromDocument(document)
    }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val document = fetchDocument("$baseUrl/page/$page".toHttpUrl())
        return mangasPageFromDocument(document)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = if (query.isNotEmpty()) {
            val type = filters.firstInstance<TypeFilter>()
            "$baseUrl/page/$page".toHttpUrl().newBuilder()
                .addQueryParameter("search", query)
                .addQueryParameter("search_by", type.toUriPart())
                .build()
        } else {
            "$baseUrl/manga/page/$page".toHttpUrl().newBuilder().apply {
                addQueryParameter("filter", "1")
                filters.forEach { filter ->
                    when (filter) {
                        is GenreList -> {
                            val included = filter.state.filter { it.isIncluded() }
                            val excluded = filter.state.filter { it.isExcluded() }
                            if (included.isNotEmpty()) addQueryParameter("include", included.joinToString("_") { it.id })
                            if (excluded.isNotEmpty()) addQueryParameter("exclude", excluded.joinToString("_") { it.id })
                        }

                        is GenreInclusionMode -> addQueryParameter("include_mode", filter.toUriPart())

                        is SortFilter -> addQueryParameter("order", filter.toUriPart())

                        is StatusFilter -> filter.toUriPart()?.let { addQueryParameter("status", it) }

                        is ChaptersFilter -> {
                            val chapters = filter.state.trim()
                            when (chapters) {
                                "-1" -> addQueryParameter("chapters", "e1")
                                "" -> addQueryParameter("chapters", "1")
                                else -> addQueryParameter("chapters", chapters)
                            }
                        }

                        else -> {}
                    }
                }
            }
                .build()
        }

        // A search without results answers 404 with an empty list
        val document = fetchDocument(url, acceptNotFound = true)
        val documentUrl = document.location().toHttpUrl()
        val pathSegments = documentUrl.pathSegments
        // A search with a single result redirects to that manga
        return if (pathSegments[0] == "manga" && pathSegments.getOrNull(1) !in listOf(null, "page")) {
            val manga = mangaDetailsFromDocument(document, documentUrl.encodedPath).apply { initialized = true }
            MangasPage(listOf(manga), false)
        } else {
            mangasPageFromDocument(document)
        }
    }

    private fun mangasPageFromDocument(document: Document): MangasPage {
        val mangas = document.select("div#book_list > div.item").map { element ->
            val link = element.selectFirst("div.text > h3 > a")!!
            SManga(
                url = link.absUrl("href").toHttpUrl().encodedPath,
                title = link.ownText(),
                thumbnailUrl = element.selectFirst("img")?.absUrl("src"),
            )
        }
        val hasNextPage = document.selectFirst("a.next.page-numbers") != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = fetchDocument(getMangaUrl(manga).toHttpUrl())
        return SMangaUpdate(mangaDetailsFromDocument(document, manga.url), chapterListFromDocument(document))
    }

    private fun mangaDetailsFromDocument(document: Document, url: String) = SManga(
        url = url,
        title = document.selectFirst("h1.heading")!!.text(),
        author = document.select(".author").eachText().joinToString().ifEmpty { null },
        description = MarkdownDescription.Builder()
            .description(document.selectFirst(".summary > p"))
            .altTitles(document.selectFirst(".alt_name")?.text()?.split(" ; ").orEmpty())
            .build(),
        status = parseStatus(document.selectFirst(".value.status")?.text()),
        genres = document.select(".genres > a").eachText(),
        thumbnailUrl = parseThumbnail(document),
    )

    private fun parseThumbnail(document: Document) = document.selectFirst("div.media div.cover img")?.absUrl("src")

    private fun parseStatus(status: String?) = when (status?.lowercase()) {
        "ongoing" -> SManga.Status.ONGOING
        "completed" -> SManga.Status.COMPLETED
        "cancelled" -> SManga.Status.CANCELLED
        "hiatus" -> SManga.Status.ON_HIATUS
        else -> SManga.Status.UNKNOWN
    }

    private fun chapterListFromDocument(document: Document): List<SChapter> = document.select("tr:has(.chapter)").map { element ->
        val link = element.selectFirst("a")!!
        SChapter(
            url = link.absUrl("href").toHttpUrl().encodedPath,
            name = link.text(),
            dateUpload = dateFormat.tryParseDate(element.selectFirst(".update_time")?.text()),
        )
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.firstOrNull() != "manga" || url.pathSegments.size < 2) return null
        val mangaUrl = "/manga/${url.pathSegments[1]}"
        val document = fetchDocument((baseUrl + mangaUrl).toHttpUrl())
        return mangaDetailsFromDocument(document, mangaUrl).apply { initialized = true }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val server = preferences.getString(SERVER_PREF, "")!!
        val url = getChapterUrl(chapter).toHttpUrl().newBuilder()
            .apply { if (server.isNotEmpty()) addQueryParameter("sv", server) }
            .build()
        val document = fetchDocument(url)
        val imageScript = document.selectFirst("script:containsData(data-src)")?.data()
            ?: return emptyList()
        val imageArrayName = imageArrayNameRegex.find(imageScript)?.groupValues?.get(1)
            ?: return emptyList()
        val imageArrayRegex = Regex("""var $imageArrayName=\[([^\[]*)]""")

        return imageArrayRegex.find(imageScript)?.groupValues?.get(1)?.let {
            imageUrlRegex.findAll(it).asIterable().mapIndexed { index, match ->
                Page(index, imageUrl = match.groupValues[1])
            }
        } ?: emptyList()
    }

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        val serverPref = ListPreference(screen.context).apply {
            key = SERVER_PREF
            title = "Server preference"
            entries = arrayOf("Server 1", "Server 2", "Server 3")
            entryValues = arrayOf("", "mk", "3")
            setDefaultValue("")
            summary = "%s"
        }

        screen.addPreference(serverPref)
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        Filter.Header("NOTE: Other filters ignored if using text search!"),
        TypeFilter(),
        Filter.Separator(),
        GenreList(),
        GenreInclusionMode(),
        SortFilter(),
        StatusFilter(),
        Filter.Separator(),
        Filter.Header("Input -1 to search for only oneshots"),
        ChaptersFilter(),
    )

    // The site intermittently answers a page with an empty 200
    private suspend fun fetchDocument(url: HttpUrl, acceptNotFound: Boolean = false): Document {
        var retries = 0
        while (true) {
            val response = client.get(url, Fetch.DOCUMENT, ensureSuccess = !acceptNotFound)
            if (response.code >= 400 && response.code != 404) {
                response.close()
                throw HttpException(response.code)
            }
            val document = response.asJsoup()
            if (document.body().childrenSize() > 0) return document
            if (retries++ == 3) throw Exception("The site sent an empty page, try again later")
            delay(3.seconds)
        }
    }

    companion object {
        private val dateFormat = DateTimeFormatter.ofPattern("MMM-dd-yyyy", Locale.US)
        private const val SERVER_PREF = "server_preference"
    }
}
