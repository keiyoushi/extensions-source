package eu.kanade.tachiyomi.extension.id.komikdex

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
import keiyoushi.utils.getString
import keiyoushi.utils.parseAs
import keiyoushi.utils.toJsonElement
import kotlinx.serialization.json.JsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl

@Source
abstract class KomikDex : KeiSource() {

    private val apiUrl get() = "$baseUrl/api"

    // The ranking has no pages, only a limit
    override suspend fun getPopularMangaList(page: Int): MangasPage {
        val ranking = client.get("$apiUrl/manga/popular?limit=100", Fetch.XHR).parseAs<DataDto<List<RankedMangaDto>>>().data
        return MangasPage(ranking.map { it.manga.toSManga() }, hasNextPage = false)
    }

    override suspend fun getLatestMangaList(page: Int) = getSearchMangaList(page, "", getFilterList(data = null))

    override suspend fun getSearchMangaList(page: Int, query: String, filters: FilterList): MangasPage {
        val url = "$apiUrl/manga".toHttpUrl().newBuilder().apply {
            addQueryParameter("page", page.toString())
            addQueryParameter("limit", "24")
            if (query.isNotBlank()) addQueryParameter("search", query.trim())
            filters.filterIsInstance<UrlFilter>().forEach { it.addToUrl(this) }
        }.build()
        return client.get(url, Fetch.XHR).parseAs<DataDto<MangaListDto>>().data.toMangasPage()
    }

    override suspend fun getMangaByUrl(url: HttpUrl): SManga? {
        if (url.host != baseUrl.toHttpUrl().host || url.pathSegments.first() != "manga") return null
        val id = url.pathSegments.getOrNull(1)?.ifEmpty { null } ?: return null
        return getMangaUpdate(SManga(url = id, title = ""), emptyList(), fetchDetails = true, fetchChapters = false).manga()
    }

    override suspend fun getMangaUpdate(
        manga: SManga,
        chapters: List<SChapter>,
        fetchDetails: Boolean,
        fetchChapters: Boolean,
    ): SMangaUpdate {
        val details = client.get("$apiUrl/manga/${manga.url}", Fetch.XHR).parseAs<DataDto<MangaDto>>().data
        return SMangaUpdate(details.toSManga(), details.toSChapterList())
    }

    override fun getMangaUrl(manga: SManga) = "$baseUrl/manga/${manga.url}"

    override fun getChapterUrl(chapter: SChapter) = "$baseUrl/manga/${chapter.memo.getString(MANGA_ID)}/${chapter.url}"

    override val supportsRelatedMangas = true

    override suspend fun getRelatedMangaList(manga: SManga) = client.get("$apiUrl/manga/${manga.url}/similar?limit=12", Fetch.XHR)
        .parseAs<DataDto<List<MangaDto>>>().data
        .map { it.toSManga() }

    override suspend fun getPageList(chapter: SChapter): List<Page> = client.get("$apiUrl/chapters/${chapter.url}", Fetch.XHR)
        .parseAs<DataDto<PagesDto>>().data
        .toPageList()

    override val supportsFilterFetching = true

    override suspend fun fetchFilterData(): JsonElement = client.get("$apiUrl/manga/genres", Fetch.XHR)
        .parseAs<DataDto<List<NameDto>>>().data
        .map { it.name }
        .toJsonElement()

    override fun getFilterList(data: JsonElement?) = FilterList(
        listOfNotNull(
            SortFilter(),
            statusFilter(),
            data?.parseAs<List<String>>()?.let(::genreFilter),
        ),
    )
}
