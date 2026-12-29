package eu.kanade.tachiyomi.extension.tr.saficizgi

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@Source
abstract class SafiCizgi : KeiSource() {

    override val supportsFilterFetching get() = true

    override val supportsRelatedMangas get() = true

    // The links of the last pages asked for, by the address the app keeps for each page
    private var machinePageLinks = emptyMap<String, String>()

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = addInterceptor { chain ->
        val request = chain.request()
        if (request.url.encodedPath.startsWith(MANIFEST_PATH)) openMachinePage(chain, request) else chain.proceed(request)
    }

    // The site gives the links of 16 pages at a time. They work for 8 minutes, and only until another reading session opens.
    @Synchronized
    private fun openMachinePage(chain: Interceptor.Chain, request: Request): Response {
        fun openLink(link: String) = chain.proceed(request.newBuilder().url(request.url.resolve(link)!!).build())

        val pageUrl = request.url.toString()
        machinePageLinks[pageUrl]?.let { link ->
            val response = openLink(link)
            if (response.isSuccessful) return response
            response.close()
        }
        val chapterId = request.url.pathSegments.last()
        val manifestRequest = request.newBuilder().fetch(Fetch.XHR).build()
        chain.proceed(manifestRequest.newBuilder().url("$baseUrl/api/reader/session?chapterId=$chapterId").build()).close()
        val manifest = chain.proceed(manifestRequest)
        if (!manifest.isSuccessful) return manifest
        machinePageLinks = manifest.parseAs<ManifestDto>().getLinks(baseUrl, chapterId)
        return openLink(machinePageLinks.getValue(pageUrl))
    }

    override suspend fun getPopularMangaList(page: Int): MangasPage = getSearchMangaList(page, "", FilterList())

    // The home page lists the last chapters, and this other page those of the machine translations
    override suspend fun getLatestMangaList(page: Int): MangasPage {
        val url = if (page == 1) baseUrl else "$baseUrl/makine"
        val mangas = client.get(url, Fetch.DOCUMENT).asJsoup().select("a[href^=/seri/]:has(img)").map { it.toSManga() }
        return MangasPage(mangas, hasNextPage = page == 1)
    }

    private fun Element.toSManga(): SManga {
        val image = selectFirst("img")!!
        val imageUrl = image.absUrl("src").toHttpUrl()
        return SManga(
            url = absUrl("href").toHttpUrl().pathSegments[1],
            title = image.attr("alt").trim(),
            thumbnailUrl = imageUrl.queryParameter("url")?.let(imageUrl::resolve)?.toString(),
        )
    }

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val conditions = buildList {
            add("is_active = true")
            if (query.isNotBlank()) {
                val pattern = query.trim().replace(WILDCARD_REGEX, "_")
                add(listOf("title_turkish", "title_romaji", "title_english").joinToString(" || ", "(", ")") { "$it ~ \"%$pattern%\"" })
            }
            filters.filterIsInstance<ConditionFilter>().forEach { addAll(it.conditions) }
        }
        val url = getApiUrl("manga")
            .addQueryParameter("page", page.toString())
            .addQueryParameter("perPage", "60")
            .addQueryParameter("filter", conditions.joinToString(" && "))
            .addQueryParameter("sort", (filters.firstInstanceOrNull<SortFilter>() ?: SortFilter()).value)
            .build()
        return client.get(url, Fetch.XHR).parseAs<MangaListDto>().toMangasPage(baseUrl)
    }

    private fun getApiUrl(collection: String) = "$baseUrl/api/pb/api/collections/$collection/records".toHttpUrl().newBuilder()

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host.removePrefix("www.") != baseUrl.toHttpUrl().host) return null
        if (url.pathSegments[0] != "seri" && url.pathSegments[0] != "oku") return null
        val slug = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = slug, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/seri/${manga.url}"

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val document = getSeriesPage(manga.url)
        val series = document.extractNextJs<MangaDto>()!!
        return SMangaUpdate(series.toSManga(baseUrl), document.extractNextJs<ChapterListDto>()!!.toSChapters(series.teamName))
    }

    private suspend fun getSeriesPage(slug: String): Document = client.get("$baseUrl/seri/$slug", Fetch.DOCUMENT).asJsoup()

    override suspend fun getRelatedMangaList(manga: SManga): List<SManga> = getSeriesPage(manga.url).extractNextJs<RelatedDto>()?.toSMangas(baseUrl).orEmpty()

    override fun getChapterUrl(chapter: SChapter): String = "$baseUrl/oku/${chapter.memo.getString("slug")}/${chapter.memo.getString("number")}"

    override suspend fun getPageList(chapter: SChapter): List<Page> = getSeriesPage(chapter.memo.getString("slug"))
        .extractNextJs<ChapterListDto>()!!.toPages(baseUrl, chapter.url)

    override suspend fun fetchFilterData(): JsonElement {
        val url = getApiUrl("genres")
            .addQueryParameter("perPage", "1000")
            .addQueryParameter("sort", "name")
            .build()
        return client.get(url, Fetch.XHR).parseAs()
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters(data?.parseAs<GenreListDto>()?.toGenres().orEmpty())

    companion object {
        // The API reads _ as any character, and only ignores the case of unaccented letters: the first letter of a word can differ
        private val WILDCARD_REGEX = Regex("""(?<!\S)[çğıiöşüÇĞIİÖŞÜ]|['’"\\]""")
    }
}
