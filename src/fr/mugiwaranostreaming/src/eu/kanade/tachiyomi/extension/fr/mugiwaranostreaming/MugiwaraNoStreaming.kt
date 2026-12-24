package eu.kanade.tachiyomi.extension.fr.mugiwaranostreaming

import eu.kanade.tachiyomi.source.model.Filter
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
import keiyoushi.utils.int
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import keiyoushi.utils.toJsonRequestBody
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import org.jsoup.parser.Parser

@Source
abstract class MugiwaraNoStreaming : KeiSource() {

    // The API answers 429 over 300 requests a minute
    override fun OkHttpClient.Builder.configureClient() = rateLimit(4) { it.encodedPath.startsWith("/api/") }
        .addNetworkInterceptor(::cacheSitemap)

    // Every list reads the sitemap, which is sent with a max-age of 0
    private fun cacheSitemap(chain: Interceptor.Chain): Response {
        val response = chain.proceed(chain.request())
        if (!response.isSuccessful || chain.request().url.encodedPath != "/sitemap.xml") return response
        return response.newBuilder().header("Cache-Control", "max-age=600").build()
    }

    override suspend fun getPopularMangaList(page: Int) = getMangaList(page) { put("orderBy", "note") }

    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val scans = getApi<RecentlyAdded>("recently-added").items.filter { it.isScan }
        return MangasPage(scans.map { it.toSManga() }.distinctBy { it.url }, hasNextPage = false)
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        if (query.isBlank()) return getMangaList(page) { filters.filterIsInstance<JsonFilter>().forEach { it.addTo(this) } }
        return MangasPage(getApi<SearchResults>("search", "q" to query).results.toSMangas(), hasNextPage = false)
    }

    private suspend fun getMangaList(page: Int, options: JsonObjectBuilder.() -> Unit): MangasPage {
        val catalogue = getCatalogue {
            put("page", page)
            put("itemsPerPage", 50)
            options()
        }
        return MangasPage(catalogue.animes.toSMangas(), catalogue.pagination.hasNext)
    }

    private suspend fun getCatalogue(options: JsonObjectBuilder.() -> Unit = {}): Catalogue {
        val body = buildJsonObject {
            put("filteredAvailability", listOf("Scans").toJsonElement())
            options()
        }.toJsonRequestBody()
        return client.post("$baseUrl/api/catalogue-filters", Fetch.XHR, body).parseAs()
    }

    private suspend inline fun <reified T> getApi(path: String, vararg parameters: Pair<String, String>): T {
        val url = "$baseUrl/api/$path".toHttpUrl().newBuilder()
        parameters.forEach { (name, value) -> url.addQueryParameter(name, value) }
        return client.get(url.build(), Fetch.XHR).parseAs()
    }

    // A work has a page for each of its scans: the original ones, a sequel, a colored edition... Only the sitemap has them all.
    private suspend fun List<Work>.toSMangas(): List<SManga> {
        val versions = client.get("$baseUrl/sitemap.xml", Fetch.DOCUMENT).asJsoup(Parser.xmlParser()).select("loc")
            .map { it.text().toHttpUrl().pathSegments }
            .filter { it.getOrNull(2) == "scans" }
            .groupBy({ it[1] }, { it[3] })
        return flatMap { work -> versions[work.slug].orEmpty().map { work.toSManga(it) } }
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val (slug, version) = WORK_PATH_REGEX.find(url.encodedPath)?.destructured ?: return null
        val manga = SManga(url = "$slug/scans/${version.ifEmpty { "original" }}", title = "")
        return getMangaUpdate(manga, emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = getApi<List<RelatedWork>>("related-animes", "anime" to manga.url.substringBefore("/"))
        .map { it.toWork() }.toSMangas()

    override fun getMangaUrl(manga: SManga) = "$baseUrl/catalogue/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val (slug, _, version) = manga.url.split("/")
        return SMangaUpdate(
            manga = { if (fetchDetails) getWork(slug).toSManga(version) else manga },
            chapters = { if (fetchChapters) getChapterList(slug, version) else chapters },
        )
    }

    private suspend fun getWork(slug: String) = client.get("$baseUrl/catalogue/$slug", Fetch.DOCUMENT).extractNextJs<WorkDetails>()!!

    private suspend fun getChapterList(slug: String, version: String): List<SChapter> {
        val scans = getScans(slug, version)
        val folders = getFolders(scans).keys
        return (folders + getDirectFolders(slug, version, scans, folders)).sortedDescending()
            .map { scans.toSChapter("$slug/scans/$version/$it", it) }
    }

    private suspend fun getScans(slug: String, version: String) = client.get("$baseUrl/catalogue/$slug/scans/$version", Fetch.DOCUMENT)
        .extractNextJs<WorkOptions> { it is JsonObject && "SCANS_OPTIONS" in it }!!
        .scans!!.version(version)

    private suspend fun getFolders(scans: Scans): Map<Int, Folder> {
        val name = scans.name ?: return scans.folders
        val strips = getFolders(name)
        // The same pages, one by one. For a few works they are by volume while the strips are by chapter.
        val pages = getFolders("$name pp")
        return if (pages.size > strips.size / 2) strips + pages else strips
    }

    // {"1": 57, "02": 61} or {"error": "..."}
    private suspend fun getFolders(name: String) = getApi<JsonObject>("taille-proxy", "slug" to name).mapNotNull { (folder, pageCount) ->
        folder.toIntOrNull()?.let { it to Folder("$name/$folder/{1}.jpg", pageCount.int) }
    }.toMap()

    // The newest chapters of a few works come from another source until they have a folder
    private suspend fun getDirectFolders(slug: String, version: String, scans: Scans, folders: Set<Int>): List<Int> {
        if (!scans.isDirect) return emptyList()
        val numbers = getApi<DirectChapters>("scans-direct", "anime" to slug, "version" to version).numbers
        val lastFolder = folders.max()
        return (lastFolder + 1..lastFolder + numbers.size).filter { scans.numberOf(it) in numbers }
    }

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/catalogue/${chapter.url.substringBeforeLast("/")}"

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, _, version, folder) = chapter.url.split("/")
        val scans = getScans(slug, version)
        val paths = getFolders(scans)[folder.toInt()]?.pagePaths
            ?: getApi<DirectPages>("scans-direct", "anime" to slug, "version" to version, "chapitre" to "${scans.numberOf(folder.toInt())}").pages
        return paths.mapIndexed { index, path -> Page(index, imageUrl = "https://scans.mugiwara-no-streaming.com/$path") }
    }

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData() = getCatalogue().filters.toJsonElement()

    override fun getFilterList(data: JsonElement?): FilterList {
        val options = data?.parseAs<FilterOptions>() ?: return FilterList(SortFilter())
        return FilterList(
            Filter.Header("Les filtres sont ignorés avec une recherche"),
            SortFilter(),
            OptionsFilter("Type", "filteredTypes", options.types),
            OptionsFilter("Genres", "filteredCategories", options.categories),
            // No scans in these two
            OptionsFilter("Thèmes", "filteredThemes", options.themes - setOf("Shotacon", "Viol")),
        )
    }
}

private val WORK_PATH_REGEX = Regex("""^/catalogue/([^/]+)(?:/scans/([^/]+))?""")
