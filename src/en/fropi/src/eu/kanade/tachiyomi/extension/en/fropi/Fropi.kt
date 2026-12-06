package eu.kanade.tachiyomi.extension.en.fropi

import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import keiyoushi.annotation.Source
import keiyoushi.network.Fetch
import keiyoushi.network.get
import keiyoushi.source.KeiSource
import keiyoushi.source.SMangaUpdate
import keiyoushi.utils.parseAs
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class Fropi : KeiSource() {

    private val apiBase = "https://api.fropi.net/v1"

    override val supportsLatest = true

    // Covers and page images are hotlink-protected on the relay-core CDN: they need a fropi.net Referer.
    override val imageFetch: Fetch get() = Fetch.IMAGE.from("$baseUrl/")

    override fun getFilterList(data: kotlinx.serialization.json.JsonElement?): FilterList = FropiFilters.getFilterList()

    override suspend fun getPopularManga(page: Int): MangasPage = fetchSeries(listOf("sort" to "popularity", "limit" to PAGE_SIZE.toString()), page)

    override suspend fun getLatestUpdates(page: Int): MangasPage = fetchSeries(listOf("sort" to "latest", "limit" to PAGE_SIZE.toString()), page)

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val params = buildList {
            add("limit" to PAGE_SIZE.toString())
            if (query.isNotBlank()) add("q" to query)
            addAll(FropiFilters.buildQuery(filters))
        }
        return fetchSeries(params, page)
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host) return null
        val slug = url.pathSegments.getOrNull(1) ?: return null
        val detailUrl = "$apiBase/series/$slug".toHttpUrl()
        return client.get(detailUrl, Fetch.XHR).parseAs<SeriesDto>().toSManga()
    }

    override suspend fun fetchMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val detail = if (fetchDetails) getMangaDetails(manga) else manga
        val chapterList = if (fetchChapters) getChapterList(manga) else chapters
        return SMangaUpdate(manga = detail, chapters = chapterList)
    }

    override suspend fun getPageList(chapter: SChapter): List<Page> {
        val (slug, id) = chapter.url.split("/", limit = 2)
        val url = "$apiBase/series/$slug/chapters/$id".toHttpUrl()
        return client.get(url, Fetch.XHR).parseAs<ChapterDetailDto>().pages
            .mapIndexed { index, page -> Page(index, imageUrl = page.url) }
    }

    // The API pages with an opaque cursor, not a page number, so reach page N by following
    // nextCursor from the first page. hasNextPage reflects whether a further cursor exists.
    private suspend fun fetchSeries(params: List<Pair<String, String>>, page: Int): MangasPage {
        var cursor: String? = null
        for (current in 1 until page) {
            val builder = "$apiBase/series".toHttpUrl().newBuilder()
            params.forEach { builder.addQueryParameter(it.first, it.second) }
            cursor?.let { builder.addQueryParameter("cursor", it) }
            cursor = client.get(builder.build(), Fetch.XHR).parseAs<SeriesListDto>().nextCursor
                ?: return MangasPage(emptyList(), false)
        }
        val builder = "$apiBase/series".toHttpUrl().newBuilder()
        params.forEach { builder.addQueryParameter(it.first, it.second) }
        cursor?.let { builder.addQueryParameter("cursor", it) }
        val dto = client.get(builder.build(), Fetch.XHR).parseAs<SeriesListDto>()
        return MangasPage(dto.items.map { it.toSManga() }, dto.nextCursor != null)
    }

    private suspend fun getMangaDetails(manga: SManga): SManga {
        val url = "$apiBase/series/${manga.url}".toHttpUrl()
        return client.get(url, Fetch.XHR).parseAs<SeriesDto>().toSManga()
    }

    private suspend fun getChapterList(manga: SManga): List<SChapter> {
        val base = "$apiBase/series/${manga.url}/chapters".toHttpUrl()
        val all = mutableListOf<ChapterDto>()
        var cursor: String? = null
        while (true) {
            val builder = base.newBuilder().addQueryParameter("limit", PAGE_SIZE.toString())
            cursor?.let { builder.addQueryParameter("cursor", it) }
            val dto = client.get(builder.build(), Fetch.XHR).parseAs<ChapterListDto>()
            all += dto.items
            cursor = dto.nextCursor ?: break
        }
        return all.map { it.toSChapter(manga.url) }
    }

    companion object {
        private const val PAGE_SIZE = 50
    }
}
