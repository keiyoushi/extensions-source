package eu.kanade.tachiyomi.extension.all.indianmanga

import eu.kanade.tachiyomi.source.model.FilterList
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.network.rateLimit
import keiyoushi.source.KeiSource
import keiyoushi.source.model.MangasPage
import keiyoushi.source.model.Page
import keiyoushi.source.model.SChapter
import keiyoushi.source.model.SManga
import keiyoushi.source.model.SMangaUpdate
import keiyoushi.utils.asJsoup
import keiyoushi.utils.extractNextJs
import keiyoushi.utils.parseAs
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient

@Source
abstract class IndianManga : KeiSource() {

    override fun OkHttpClient.Builder.configureClient(): OkHttpClient.Builder = rateLimit(3)

    override suspend fun getPopularMangaList(page: Int): MangasPage = fetchMangaList(page = page, sort = "popular")

    override suspend fun getLatestMangaList(page: Int): MangasPage = fetchMangaList(page = page, sort = "newest")

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val offset = (page - 1) * PAGE_SIZE
        val urlBuilder = "$baseUrl/api/manga".toHttpUrl().newBuilder()
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", offset.toString())
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            urlBuilder.addQueryParameter("q", trimmed)
        }
        filters.filterIsInstance<QuerySelectFilter>().forEach { it.addToUrl(urlBuilder) }
        return parseMangaPage(urlBuilder.build(), offset)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val segments = url.pathSegments
        if (segments.firstOrNull() != "manga") return null
        val slug = segments.getOrNull(1)?.takeIf(String::isNotBlank) ?: return null
        return fetchMangaDetails(slug).apply { initialized = true }
    }

    override fun getMangaUrl(manga: SManga): String = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter): String {
        val slug = chapter.url.substringBeforeLast('/')
        val number = chapter.url.substringAfterLast('/')
        return "$baseUrl/manga/$slug/chapter/$number"
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate = SMangaUpdate(
        manga = { if (fetchDetails) fetchMangaDetails(manga.url) else manga },
        chapters = { if (fetchChapters) fetchChapterList(manga.url) else chapters },
    )

    private suspend fun fetchMangaDetails(slug: String): SManga {
        val url = "$baseUrl/api/manga".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .build()
        return client.get(url, Fetch.XHR).parseAs<MangaDto>().toSManga()
    }

    private suspend fun fetchChapterList(slug: String): List<SChapter> {
        val url = "$baseUrl/api/manga".toHttpUrl().newBuilder()
            .addPathSegment(slug)
            .addPathSegment("chapters")
            .addQueryParameter("limit", "500")
            .build()
        return client.get(url, Fetch.XHR)
            .parseAs<ChapterListResponseDto>()
            .items
            .filterNot { it.isHidden || it.isScheduled }
            .sortedByDescending { it.order }
            .map { it.toSChapter(slug) }
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val document = client.get(getChapterUrl(chapter), Fetch.DOCUMENT).asJsoup()
        val panels = document.extractNextJs<ChapterPanelsPropsDto> {
            it is JsonObject && it["panels"] is JsonArray
        }?.panels.orEmpty()
        return panels
            .sortedBy { it.panelOrder }
            .mapIndexed { index, panel ->
                val url = if (panel.imageUrl.startsWith("/")) {
                    "$baseUrl${panel.imageUrl}"
                } else {
                    panel.imageUrl
                }
                Page(index, imageUrl = url)
            }
    }

    override fun getFilterList(data: JsonElement?) = FilterList(
        SortFilter(),
        StatusFilter(),
        LanguageFilter(),
        GenreFilter(),
    )

    private suspend fun fetchMangaList(page: Int, sort: String): MangasPage {
        val offset = (page - 1) * PAGE_SIZE
        val url = "$baseUrl/api/manga".toHttpUrl().newBuilder()
            .addQueryParameter("limit", PAGE_SIZE.toString())
            .addQueryParameter("offset", offset.toString())
            .addQueryParameter("sort", sort)
            .build()
        return parseMangaPage(url, offset)
    }

    private suspend fun parseMangaPage(url: HttpUrl, offset: Int): MangasPage {
        val response = client.get(url, Fetch.XHR).parseAs<MangaListResponseDto>()
        val mangas = response.items.map { it.toSManga() }
        val hasNextPage = offset + response.items.size < response.total && response.items.isNotEmpty()
        return MangasPage(mangas, hasNextPage)
    }

    companion object {
        private const val PAGE_SIZE = 24
    }
}
