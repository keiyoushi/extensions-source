package eu.kanade.tachiyomi.extension.th.toonjai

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
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.extractNextJsRsc
import keiyoushi.utils.firstInstanceOrNull
import keiyoushi.utils.getStringOrNull
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Toonjai : KeiSource() {

    private val rscHeaders get() = headersBuilder().set("RSC", "1").build()

    // The id changes when the site is updated, and so does the name of the script that has it
    private var imagesActionId: Pair<String, String>? = null

    override suspend fun getPopularMangaList(page: Int) = getMangaList("popular", page)

    override suspend fun getLatestMangaList(page: Int) = getMangaList("latest", page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val category = filters.firstInstanceOrNull<CategoryFilter>()?.slug.orEmpty()
        return getMangaList(if (category.isEmpty()) "latest" else "categories/$category", page, query.trim())
    }

    private suspend fun getMangaList(path: String, page: Int, query: String = ""): MangasPage {
        val url = baseUrl.toHttpUrl().newBuilder().apply {
            addPathSegments(path)
            if (query.isNotEmpty()) addQueryParameter("q", query)
            if (page > 1) addQueryParameter("page", page.toString())
        }.build()
        val rsc = getRsc(url)
        // A search without results has no item list at all
        val mangas = rsc.extractNextJsRsc<ItemsDto>()?.items.orEmpty().map { it.toSManga() }
        val hasNextPage = rsc.extractNextJsRsc<NavLinkDto> { it is JsonObject && it.getStringOrNull("aria-label") == NEXT_PAGE } != null
        return MangasPage(mangas, hasNextPage)
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val content = findContent(manga.url.substringAfterLast('/'))!!
        return SMangaUpdate(content.toSManga(), content.toSChapters())
    }

    // The page also carries the cards of related series; an unknown series is a not-found page in a 200 response
    private suspend fun findContent(slug: String) = getRsc("$baseUrl/content/$slug".toHttpUrl())
        .extractNextJsRsc<ContentDto> { it is JsonObject && it.getStringOrNull("slug") == slug && "episodes" in it }

    override suspend fun getMangasByUrl(url: HttpUrl, page: Int): MangasPage {
        val path = url.sitePath()
        if (path?.size == 2 && path[0] == "categories") {
            return getMangaList("categories/${path[1]}", page, url.queryParameter("q").orEmpty())
        }
        return super.getMangasByUrl(url, page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        val path = url.sitePath() ?: return null
        if (path.size < 2 || path[0] != "content") return null
        return findContent(path[1])?.toSManga()?.apply { initialized = true }
    }

    private fun HttpUrl.sitePath() = pathSegments.filter(String::isNotEmpty)
        .takeIf { host.removePrefix("www.") == baseUrl.toHttpUrl().host }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val chapterUrl = getChapterUrl(chapter).toHttpUrl()
        val rsc = getRsc(chapterUrl)
        val reader = rsc.extractNextJsRsc<ReaderDto>()!!
        // The pages of R and NC series come without images, the reader asks for them apart
        val images = if (reader.isRestricted) getRestrictedImages(chapterUrl, rsc, reader) else reader.images
        return images.mapIndexed { i, image -> Page(i, imageUrl = image) }
    }

    private suspend fun getRestrictedImages(chapterUrl: HttpUrl, rsc: String, reader: ReaderDto): List<String> {
        val headers = headersBuilder()
            .set("Accept", "text/x-component")
            .set("Next-Action", getImagesActionId(rsc))
            .build()
        return client.post(chapterUrl, headers, Fetch.XHR.from(chapterUrl), reader.toActionBody())
            .extractNextJs<ImagesDto>()!!.images
    }

    private suspend fun getImagesActionId(rsc: String): String {
        imagesActionId?.let { (script, id) -> if (script in rsc) return id }
        val scripts = SCRIPT_REGEX.findAll(rsc).map { it.value }.distinct().toList()
        // The reader's own script comes after the ones all pages share
        val (script, id) = scripts.asReversed().firstNotNullOf { script ->
            val code = client.get(baseUrl.toHttpUrl().resolve(script)!!, Fetch.SCRIPT).body.string()
            ACTION_ID_REGEX.find(code)?.let { script to it.groupValues[1] }
        }
        imagesActionId = script to id
        return id
    }

    override fun getFilterList(data: JsonElement?): FilterList = getFilters()

    // Server component payload of a page; without _rsc the site answers with a redirect first
    private suspend fun getRsc(url: HttpUrl): String {
        val rscUrl = url.newBuilder().addQueryParameter("_rsc", "").build()
        return client.get(rscUrl, rscHeaders, Fetch.XHR).body.string()
    }

    companion object {
        private const val NEXT_PAGE = "หน้าถัดไป"
        private val SCRIPT_REGEX = Regex("""/_next/static/chunks/[^"\\]+\.js""")
        private val ACTION_ID_REGEX = Regex("""createServerReference\)?\("(\w+)"[^)]*"getEpisodeImages"\)""")
    }
}
